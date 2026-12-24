//! Tests of a TCP port an app lets go and Android hands to another (ADR 0044, "A port an app lets go"), through the
//! engine's own loop: a connection whose app closed its socket while its server was awaited, and the next app's SYN on
//! the same two ends. Android's answers and the engine's sockets come when a test lets them, so that each order of the
//! two connections' steps is one the test chose. The kernel's part, two real sockets on one port, is the network lab's
//! (`core/net/tests/netlab.rs`).

use super::tests::shared_with;
use super::*;
use crate::nat::{Owned, Way};
use std::collections::{BTreeMap, HashMap};
use std::net::Ipv4Addr;
use std::sync::Condvar;
use tokio::io::AsyncReadExt;
use tokio::net::{TcpListener, TcpStream, UnixDatagram};

/// The app that lets the port go, the one that is given it, and a third.
const GIVES: u32 = 10_700;
const TAKES: u32 = 10_800;
const OTHER: u32 = 10_900;
/// The sequence numbers of their SYNs.
const FIRST: u32 = 7_000;
const NEXT: u32 = 8_000;
const PORT: u16 = 40_000;
const LISTENER: u16 = 4_000;
/// The app of the user's tool.
const TOOL: u32 = 10_200;
/// How long a state is awaited: a bound for a machine that is busy, never reached by one that is not.
const PATIENCE: Duration = Duration::from_secs(20);

/// Android, whose answers and protected sockets wait for the test: each question and each socket has its number, from 1.
#[derive(Default)]
struct Android {
    state: Mutex<Waits>,
    changed: Condvar,
}

#[derive(Default)]
struct Waits {
    asked: usize,
    answers: BTreeMap<usize, u32>,
    /// Whom it names where no answer was set, by the app's port.
    names: HashMap<u16, u32>,
    protected: usize,
    /// How many sockets it protects without waiting; the next ones wait.
    protects: usize,
    /// The test is over: nothing waits any more.
    over: bool,
}

impl Android {
    fn change(&self, change: impl FnOnce(&mut Waits)) {
        change(&mut lock(&self.state));
        self.changed.notify_all();
    }

    /// The answer to every question about `port`'s socket that has none of its own.
    fn names(&self, port: u16, uid: u32) {
        self.change(|waits| {
            waits.names.insert(port, uid);
        });
    }

    /// The answer to the question of this number.
    fn answers(&self, question: usize, uid: u32) {
        self.change(|waits| {
            waits.answers.insert(question, uid);
        });
    }

    /// Lets the sockets up to this number go on.
    fn protects(&self, sockets: usize) {
        self.change(|waits| waits.protects = sockets);
    }

    fn asked(&self) -> usize {
        lock(&self.state).asked
    }

    /// How many sockets were given to it to protect.
    fn protected(&self) -> usize {
        lock(&self.state).protected
    }

    fn wait<T>(&self, mut ready: impl FnMut(&Waits) -> Option<T>) -> Option<T> {
        let mut waits = lock(&self.state);
        let until = Instant::now() + 2 * PATIENCE;
        loop {
            if let Some(done) = ready(&waits) {
                return Some(done);
            }
            if waits.over {
                return None;
            }
            let left = until.checked_duration_since(Instant::now())?;
            waits = self
                .changed
                .wait_timeout(waits, left)
                .map_or_else(|e| e.into_inner().0, |(waits, _)| waits);
        }
    }
}

impl Platform for Android {
    fn owner(&self, _: u8, local: SocketAddr, _: SocketAddr) -> Option<u32> {
        let question = {
            let mut waits = lock(&self.state);
            waits.asked += 1;
            waits.asked
        };
        self.wait(|waits| {
            let named = waits.answers.get(&question);
            named.or_else(|| waits.names.get(&local.port())).copied()
        })
    }

    fn protect(&self, _: std::os::fd::RawFd) -> bool {
        let socket = {
            let mut waits = lock(&self.state);
            waits.protected += 1;
            waits.protected
        };
        self.wait(|waits| (socket <= waits.protects).then_some(()))
            .is_some()
    }

    fn log(&self, _: &[u8]) {}
}

/// The engine's loop with that Android, and the app's end of its tunnel.
struct Lab {
    state: Loop,
    android: Arc<Android>,
    app: UnixDatagram,
    _moving: watch::Sender<u64>,
}

impl Drop for Lab {
    fn drop(&mut self) {
        self.android.change(|waits| waits.over = true);
    }
}

impl Lab {
    /// `routed` sets a chain for a third app, so that every connection waits for Android's answer before anything leaves.
    fn new(nat: Nat, routed: bool) -> io::Result<Self> {
        let android = Arc::new(Android::default());
        let shared = Arc::new(shared_with(Arc::clone(&android) as Arc<dyn Platform>));
        shared.listener4.bound(LISTENER);
        let (engine_end, app_end) = std::os::unix::net::UnixDatagram::pair()?;
        engine_end.set_nonblocking(true)?;
        app_end.set_nonblocking(true)?;
        let (moving, changes) = watch::channel(0);
        let limits = shared.limits;
        let state = Loop {
            tun: Arc::new(Tun::new(OwnedFd::from(engine_end))?),
            shared,
            nat: Arc::new(Mutex::new(nat)),
            pending: Arc::default(),
            udp: Arc::default(),
            echoes: Echoes::probe(),
            fragments: Mutex::new(Reassembler::new(fragments::Bounds {
                datagrams: limits.fragment_datagrams,
                bytes: limits.fragment_bytes,
                wait: limits.fragment_wait,
            })),
            changes,
        };
        let lab = Self {
            state,
            android,
            app: UnixDatagram::from_std(app_end)?,
            _moving: moving,
        };
        if routed {
            lab.go_by_the_tool(&[OTHER], SocketAddr::from(([127, 0, 0, 1], 9)));
        }
        Ok(lab)
    }

    /// The user sends the apps `uids`, and no other, through the tool, whose port is `at`.
    fn go_by_the_tool(&self, uids: &[u32], at: SocketAddr) {
        self.android.names(at.port(), TOOL);
        *lock(&self.state.shared.chain) = Some(Arc::new(Chain {
            proxy: at,
            credentials: None,
            tool: TOOL,
            apps: Some(uids.iter().copied().collect()),
            udp: true,
            log_destinations: false,
        }));
    }

    /// The app's end on `port`.
    fn end(&self, port: u16) -> SocketAddr {
        SocketAddr::from((self.state.shared.addresses.tun4, port))
    }

    /// A segment of the app on `port` to `server`, without a payload.
    async fn sends(&self, port: u16, server: SocketAddr, (flags, sequence): (u8, u32)) {
        let Some(mut bytes) = packet::tcp_reset(self.end(port), server, sequence, None) else {
            unreachable!("a segment")
        };
        bytes[20 + 13] = flags;
        let Ok(parsed) = packet::parse(&bytes) else {
            unreachable!("a segment")
        };
        self.state.tcp(&mut bytes, &parsed).await;
    }

    /// The next `n` segments the engine writes, and any that follow within a quarter of a second: each one's flags and
    /// sequence number.
    async fn written(&self, n: usize) -> Vec<(u8, u32)> {
        let mut written = Vec::new();
        let mut buffer = vec![0u8; 2_048];
        loop {
            let wait = if written.len() < n {
                PATIENCE
            } else {
                Duration::from_millis(250)
            };
            let Ok(Ok(length)) = tokio::time::timeout(wait, self.app.recv(&mut buffer)).await
            else {
                return written;
            };
            let Ok(parsed) = packet::parse(&buffer[..length]) else {
                written.push((0, 0));
                continue;
            };
            written.push((
                packet::tcp_flags(&buffer[..length], &parsed),
                packet::tcp_sequence(&buffer[..length], &parsed),
            ));
        }
    }

    /// Lets the engine's tasks run until `ready`.
    async fn until(&self, what: &str, ready: impl Fn(&Self) -> bool) {
        let began = Instant::now();
        while !ready(self) {
            assert!(began.elapsed() < PATIENCE, "never came: {what}");
            tokio::time::sleep(Duration::from_millis(5)).await;
        }
    }

    /// Until Android named `uid` the app of a connection that waits for its server, and `sockets` were given to it to
    /// protect.
    async fn waits(&self, uid: u32, sockets: usize) {
        self.until("Android's answer, and a socket", |lab| {
            lab.state.shared.tcp_shares.held(Some(uid)).0 > 0 && lab.android.protected() == sockets
        })
        .await;
    }

    /// Until `n` connections' servers have accepted, each waiting for the listener.
    async fn opened(&self, n: usize) {
        self.until("the server accepted", |lab| lab.waiting() == n)
            .await;
    }

    /// Lets the tasks run for a while, where a test says that something does not happen.
    async fn settles(&self) {
        tokio::time::sleep(Duration::from_millis(100)).await;
    }

    /// How many SYNs were dropped for want of a place.
    fn dropped(&self) -> u64 {
        self.state
            .shared
            .counters
            .tcp_refused
            .load(Ordering::Relaxed)
    }

    /// The flows recorded, by their app, with whether each is still open in the log.
    fn flows(&self) -> Vec<(Option<u32>, bool)> {
        let live = lock(&self.state.shared.live);
        let flows = lock(&self.state.shared.flows);
        flows
            .iter()
            .map(|flow| (flow.uid, live.contains_key(&flow.id)))
            .collect()
    }

    fn waiting(&self) -> usize {
        lock(&self.state.pending).len()
    }
}

/// A server on the loopback.
async fn server() -> io::Result<(TcpListener, SocketAddr)> {
    let listener = TcpListener::bind((Ipv4Addr::LOCALHOST, 0)).await?;
    let at = listener.local_addr()?;
    Ok((listener, at))
}

async fn accepted(listener: &TcpListener) -> io::Result<TcpStream> {
    let accepted = tokio::time::timeout(PATIENCE, listener.accept()).await??;
    Ok(accepted.0)
}

/// Whether the engine resets its connection to the server, awaited.
async fn is_reset(end: &mut TcpStream) -> bool {
    let read = tokio::time::timeout(PATIENCE, end.read(&mut [0u8; 1])).await;
    matches!(read, Ok(Err(e)) if e.kind() == io::ErrorKind::ConnectionReset)
}

/// Whether the engine leaves its connection to the server alone, for half a second.
async fn stays(end: &mut TcpStream) -> bool {
    let wait = Duration::from_millis(500);
    tokio::time::timeout(wait, end.read(&mut [0u8; 1]))
        .await
        .is_err()
}

/// A SYN sent again carries the number of the first: one question to Android, one connection to the server, and the
/// listener gets the SYN again once the server has accepted.
#[tokio::test(flavor = "current_thread")]
async fn a_syn_sent_again_is_one_connection() -> io::Result<()> {
    let lab = Lab::new(Nat::default(), false)?;
    let (listener, server) = server().await?;
    lab.android.names(PORT, GIVES);
    for _ in 0..3 {
        lab.sends(PORT, server, (packet::SYN, FIRST)).await;
        lab.settles().await;
    }
    lab.waits(GIVES, 1).await;
    assert_eq!(
        lab.written(0).await,
        [],
        "nothing before its server accepted"
    );
    lab.android.protects(1);
    let mut end = accepted(&listener).await?;
    lab.opened(1).await;
    lab.sends(PORT, server, (packet::SYN, FIRST)).await;
    assert_eq!(lab.written(2).await, [(packet::SYN, FIRST); 2]);
    assert_eq!(lab.android.asked(), 1);
    assert_eq!(lab.flows(), [(Some(GIVES), true)]);
    assert!(stays(&mut end).await);
    Ok(())
}

/// The app closed its socket while its server was awaited, and another connects on the same ends: each has its own
/// connection, by its own app's name. The first one's, answered later, is recorded and ended, its server reset; nothing of
/// it reaches the ends, which are the other's now.
#[tokio::test(flavor = "current_thread")]
async fn the_next_apps_connection_is_its_own_and_the_one_before_an_orphan() -> io::Result<()> {
    for routed in [false, true] {
        let lab = Lab::new(Nat::default(), routed)?;
        let (listener, server) = server().await?;
        lab.android.answers(1, GIVES);
        lab.sends(PORT, server, (packet::SYN, FIRST)).await;
        lab.waits(GIVES, 1).await;
        lab.android.answers(2, TAKES);
        lab.sends(PORT, server, (packet::SYN, NEXT)).await;
        lab.waits(TAKES, 2).await;
        assert_eq!(lab.android.asked(), 2, "asked for each");

        lab.android.protects(1);
        let mut orphan = accepted(&listener).await?;
        assert!(
            is_reset(&mut orphan).await,
            "the first one's server was left"
        );
        assert_eq!(lab.flows(), [(Some(GIVES), false)], "routed: {routed}");
        assert_eq!(lab.waiting(), 0);
        assert_eq!(lab.written(0).await, [], "an answer to the next one's ends");

        lab.android.protects(2);
        let mut own = accepted(&listener).await?;
        assert_eq!(lab.written(1).await, [(packet::SYN, NEXT)]);
        assert_eq!(lab.waiting(), 1);
        assert_eq!(lab.flows(), [(Some(GIVES), false), (Some(TAKES), true)]);
        assert!(stays(&mut own).await);
    }
    Ok(())
}

/// Android says who holds the port when it is asked. An answer about the first connection that comes once the next app
/// holds the port names that app: the connection is recorded under no app where something of it left the phone beside
/// the question, and not at all where nothing did.
#[tokio::test(flavor = "current_thread")]
async fn an_answer_that_comes_late_never_gives_the_next_app_the_connection_before() -> io::Result<()>
{
    for (routed, recorded) in [
        (false, vec![(None, false), (Some(TAKES), true)]),
        (true, vec![(Some(TAKES), true)]),
    ] {
        let lab = Lab::new(Nat::default(), routed)?;
        let (listener, server) = server().await?;
        lab.sends(PORT, server, (packet::SYN, FIRST)).await;
        lab.until("the first question", |lab| lab.android.asked() == 1)
            .await;
        lab.sends(PORT, server, (packet::SYN, NEXT)).await;
        lab.until("the second question", |lab| lab.android.asked() == 2)
            .await;
        lab.android.protects(2);
        lab.android.answers(1, TAKES);
        lab.settles().await;
        lab.android.answers(2, TAKES);
        let mut ends = vec![accepted(&listener).await?];
        if !routed {
            ends.push(accepted(&listener).await?);
        }
        lab.until("both are done", |lab| lab.flows().len() == recorded.len())
            .await;
        let mut flows = lab.flows();
        flows.sort_unstable();
        assert_eq!(flows, recorded, "routed: {routed}");
        let mut open = 0;
        for end in &mut ends {
            open += usize::from(stays(end).await);
        }
        assert_eq!(open, 1, "routed: {routed}");
        assert_eq!(lab.written(1).await, [(packet::SYN, NEXT)]);
        let nobodys = lab.state.shared.tcp_shares.held(None);
        assert_eq!(nobodys, (0, 0), "places left behind");
    }
    Ok(())
}

/// While the network has a proxy of its own, a connection that gave way before Android had named its app takes none of the
/// proxy's steps: nobody waits for them.
#[tokio::test(flavor = "current_thread")]
async fn a_connection_that_gave_way_never_goes_on_to_the_networks_proxy() -> io::Result<()> {
    use super::beneath::tests::{OPENED, Proxy, Reply, set_with};
    let lab = Lab::new(Nat::default(), false)?;
    let proxy = Proxy::new(Reply::Bytes(OPENED)).await?;
    set_with(&lab.state.shared, proxy.at, "", true);
    lab.android.protects(9);
    let server = SocketAddr::from(([198, 51, 100, 7], 443));
    lab.sends(PORT, server, (packet::SYN, FIRST)).await;
    lab.until("the first question", |lab| lab.android.asked() == 1)
        .await;
    lab.sends(PORT, server, (packet::SYN, NEXT)).await;
    lab.until("the second question", |lab| lab.android.asked() == 2)
        .await;
    lab.android.answers(1, TAKES);
    lab.until("the first one's end", |lab| lab.flows().len() == 1)
        .await;
    assert_eq!(lab.flows(), [(None, false)]);
    assert_eq!(proxy.accepted(), 0, "a step for nobody");
    lab.android.answers(2, TAKES);
    assert_eq!(lab.written(1).await, [(packet::SYN, NEXT)]);
    assert_eq!(lab.flows(), [(None, false), (Some(TAKES), true)]);
    assert_eq!(proxy.accepted(), 1);
    Ok(())
}

/// A connection whose server refuses it once the next app's took its place, and even its fake port: it frees nothing of
/// that one, and tells its ends nothing.
#[tokio::test(flavor = "current_thread")]
async fn an_orphan_that_fails_frees_nothing_of_the_next_connection() -> io::Result<()> {
    let lab = Lab::new(Nat::with_ports(20_000, 20_000), false)?;
    // Nobody listens there, and nobody else is given it.
    let holds = tokio::net::TcpSocket::new_v4()?;
    holds.bind(SocketAddr::from((Ipv4Addr::LOCALHOST, 0)))?;
    let server = holds.local_addr()?;
    lab.android.answers(1, GIVES);
    lab.sends(PORT, server, (packet::SYN, FIRST)).await;
    lab.waits(GIVES, 1).await;
    lab.android.answers(2, TAKES);
    lab.sends(PORT, server, (packet::SYN, NEXT)).await;
    lab.waits(TAKES, 2).await;
    lab.android.protects(1);
    lab.until("the first one failed", |lab| lab.flows().len() == 1)
        .await;
    assert_eq!(lab.written(0).await, []);
    assert_eq!(lock(&lab.state.nat).len(), 1, "the next one's entry");
    lab.android.protects(2);
    lab.until("the next one failed", |lab| lab.flows().len() == 2)
        .await;
    let refused = packet::RST | packet::ACK;
    assert_eq!(lab.written(1).await, [(refused, 0)], "its own refusal");
    assert!(lock(&lab.state.nat).is_empty());
    Ok(())
}

/// An app that opens and closes on one port, its server silent, holds its own share of the places and no more: each
/// connection keeps its place until its server is given up, so that the next is dropped once the share is full, and
/// another app still has room.
#[tokio::test(flavor = "current_thread")]
async fn an_app_that_opens_and_closes_in_a_loop_fills_its_own_share_alone() -> io::Result<()> {
    let lab = Lab::new(Nat::default(), true)?;
    let (_listener, server) = server().await?;
    let share = lab.state.shared.limits.tcp_share;
    let shares = &lab.state.shared.tcp_shares;
    lab.android.names(PORT, GIVES);
    lab.android.names(PORT + 1, TAKES);
    for i in 1..=share + 8 {
        let first = FIRST + u32::try_from(i).unwrap_or(0);
        lab.sends(PORT, server, (packet::SYN, first)).await;
        // A place taken, or the SYN dropped, for each.
        let done = |lab: &Lab| {
            let dropped = usize::try_from(lab.dropped()).unwrap_or(usize::MAX);
            lab.state.shared.tcp_shares.held(Some(GIVES)).0 + dropped == i
        };
        lab.until("Android's answer", done).await;
    }
    assert_eq!(shares.held(Some(GIVES)), (share, share));
    lab.sends(PORT + 1, server, (packet::SYN, FIRST)).await;
    lab.until("the other app's place", |lab| {
        lab.state.shared.tcp_shares.held(Some(TAKES)).0 == 1
    })
    .await;
    Ok(())
}

/// Before the relay has a connection, only a kernel's answer to the listener's SYN-ACK, a reset without an acknowledgement
/// numbered one past the SYN, says that its app is gone: its server is reset at once, its flow ended, and the reset still
/// reaches the listener. An app's own reset, and a kernel's to a later segment, leave it to the relay, which has yet to
/// read what the app sent.
#[tokio::test(flavor = "current_thread")]
async fn only_the_answer_to_the_syn_ack_ends_a_connection_before_the_relay() -> io::Result<()> {
    let lab = Lab::new(Nat::default(), false)?;
    let (listener, server) = server().await?;
    lab.android.names(PORT, GIVES);
    lab.android.protects(1);
    lab.sends(PORT, server, (packet::SYN, FIRST)).await;
    let mut end = accepted(&listener).await?;
    assert_eq!(lab.written(1).await, [(packet::SYN, FIRST)]);
    let own = packet::RST | packet::ACK;
    for other in [(own, FIRST + 1), (own, FIRST + 6), (packet::RST, FIRST + 6)] {
        lab.sends(PORT, server, other).await;
        assert_eq!(lab.written(1).await, [other], "it goes on");
        assert_eq!(lab.waiting(), 1, "{other:?} ended it");
    }
    lab.sends(PORT, server, (packet::RST, FIRST + 1)).await;
    assert_eq!(lab.written(1).await, [(packet::RST, FIRST + 1)]);
    assert_eq!(lab.waiting(), 0);
    assert!(is_reset(&mut end).await, "the server was left");
    assert_eq!(lab.flows(), [(Some(GIVES), false)]);
    assert!(lock(&lab.state.nat).is_empty());
    Ok(())
}

/// Another socket's SYN on the ends of a connection whose server has accepted: Android is asked first, once. The same app
/// by the same way keeps its connection, and the SYN goes on in it; another app, or the same one now sent another way,
/// begins one of its own, and the old one's server is reset.
#[tokio::test(flavor = "current_thread")]
async fn an_answered_connection_gives_way_only_by_androids_answer() -> io::Result<()> {
    for (named, moved, stays_as_it_is) in [
        (GIVES, false, true),
        (TAKES, false, false),
        (GIVES, true, false),
    ] {
        let lab = Lab::new(Nat::default(), false)?;
        let (listener, server) = server().await?;
        lab.android.protects(9);
        lab.android.answers(1, GIVES);
        lab.sends(PORT, server, (packet::SYN, FIRST)).await;
        let mut end = accepted(&listener).await?;
        assert_eq!(lab.written(1).await, [(packet::SYN, FIRST)]);
        if moved {
            // Nobody answers at the tool's port here.
            lab.go_by_the_tool(&[GIVES], SocketAddr::from(([127, 0, 0, 1], 9)));
        }
        for _ in 0..3 {
            lab.sends(PORT, server, (packet::SYN, NEXT)).await;
        }
        lab.until("asked", |lab| lab.android.asked() == 2).await;
        lab.settles().await;
        assert_eq!(lab.android.asked(), 2, "one question at a time");
        assert_eq!(lab.waiting(), 1, "it stays until Android answered");
        assert_eq!(lab.written(0).await, []);
        lab.android.names(PORT, named);
        if stays_as_it_is {
            assert_eq!(lab.written(1).await, [(packet::SYN, NEXT)]);
            assert_eq!(lab.waiting(), 1);
            assert!(stays(&mut end).await);
            assert_eq!(lab.flows(), [(Some(GIVES), true)]);
        } else {
            assert!(is_reset(&mut end).await, "the old one's server was left");
            assert!(lab.flows().contains(&(Some(GIVES), false)));
            lab.until("the next one's flow", |lab| lab.flows().len() == 2)
                .await;
            assert_eq!(lab.flows()[1], (Some(named), !moved));
        }
    }
    Ok(())
}

/// A connection through the tool is kept as one through the tool: another socket's SYN on its ends, which Android says are
/// its app's still, leaves it as it is.
#[tokio::test(flavor = "current_thread")]
async fn a_connection_through_the_tool_stays_while_its_app_holds_the_ends() -> io::Result<()> {
    let lab = Lab::new(Nat::default(), false)?;
    let tool = super::chain::port::port(true).await;
    lab.go_by_the_tool(&[GIVES], tool.address);
    lab.android.names(PORT, GIVES);
    lab.android.protects(9);
    let server = SocketAddr::from(([198, 51, 100, 7], 443));
    lab.sends(PORT, server, (packet::SYN, FIRST)).await;
    assert_eq!(lab.written(1).await, [(packet::SYN, FIRST)]);
    lab.sends(PORT, server, (packet::SYN, NEXT)).await;
    assert_eq!(lab.written(1).await, [(packet::SYN, NEXT)]);
    assert_eq!(lab.flows(), [(Some(GIVES), true)]);
    assert_eq!(tool.accepted.load(Ordering::SeqCst), 1);
    Ok(())
}

/// Two apps go through the tool, and one is given the port the other let go. A SYN of its own there to the other's stand-in
/// (ADR 0038) takes nothing over: it is refused as one to a stand-in the map does not hold, the tool is asked nothing for
/// it, and its flow has no name; while the other's server is awaited, and once that has accepted.
#[tokio::test(flavor = "current_thread")]
async fn the_next_app_reaches_no_stand_in_of_the_app_before() -> io::Result<()> {
    for accepts in [false, true] {
        let lab = Lab::new(Nat::default(), false)?;
        let tool = super::chain::port::port(accepts).await;
        lab.go_by_the_tool(&[GIVES, TAKES], tool.address);
        lab.android.protects(9);
        lab.android.names(PORT, GIVES);
        let shared = &lab.state.shared;
        let stand_in = lock(&shared.stand_ins).address_for("clinic.example", Some(GIVES));
        let server = SocketAddr::from((stand_in, 443));
        lab.sends(PORT, server, (packet::SYN, FIRST)).await;
        lab.until("the tool's port", |_| {
            tool.accepted.load(Ordering::SeqCst) == 1
        })
        .await;
        if accepts {
            assert_eq!(lab.written(1).await, [(packet::SYN, FIRST)]);
        }
        lab.android.names(PORT, TAKES);
        lab.sends(PORT, server, (packet::SYN, NEXT)).await;
        let refused = (packet::RST | packet::ACK, 0);
        assert_eq!(lab.written(1).await, [refused], "accepts: {accepts}");
        assert_eq!(tool.accepted.load(Ordering::SeqCst), 1, "asked again");
        assert_eq!(shared.counters.snapshot()[STAND_INS_ANOTHERS..], [1, 0]);
        let flows = lock(&shared.flows);
        let mut named = flows
            .iter()
            .map(|flow| (flow.uid, flow.name.is_some(), flow.outcome));
        let next = (Some(TAKES), false, Outcome::Refused);
        if accepts {
            assert_eq!(named.next(), Some((Some(GIVES), true, Outcome::Opened)));
        }
        assert_eq!(named.next(), Some(next), "accepts: {accepts}");
        assert_eq!(named.next(), None);
    }
    Ok(())
}

/// An app's reset on a connection the relay has marks it as over at once, whatever the relay's own task does: until then
/// any SYN is the engine's own socket's to answer, and from then on the next one is asked about.
#[tokio::test(flavor = "current_thread")]
async fn an_apps_reset_has_the_next_syn_on_a_relayed_connection_asked_about() -> io::Result<()> {
    let lab = Lab::new(Nat::default(), false)?;
    let (listener, server) = server().await?;
    lab.android.names(PORT, GIVES);
    lab.android.protects(9);
    lab.sends(PORT, server, (packet::SYN, FIRST)).await;
    let _end = accepted(&listener).await?;
    assert_eq!(lab.written(1).await, [(packet::SYN, FIRST)]);
    let ends = (lab.end(PORT), server);
    let Lookup::Open { port, .. } =
        lock(&lab.state.nat).lookup(ends.0, ends.1, None, Instant::now())
    else {
        unreachable!("not open")
    };
    lock(&lab.state.nat).relayed(port);
    lab.sends(PORT, server, (packet::SYN, NEXT)).await;
    assert_eq!(lab.written(1).await, [(packet::SYN, NEXT)]);
    assert_eq!(lab.android.asked(), 1, "the engine's own socket's");
    let reset = (packet::RST | packet::ACK, FIRST + 9);
    lab.sends(PORT, server, reset).await;
    assert_eq!(lab.written(1).await, [reset]);
    lab.android.names(PORT, TAKES);
    lab.sends(PORT, server, (packet::SYN, NEXT)).await;
    let _own = accepted(&listener).await?;
    assert_eq!(lab.written(1).await, [(packet::SYN, NEXT)]);
    assert!(lab.flows().contains(&(Some(TAKES), true)));
    Ok(())
}

/// An answer that comes once the connection asked about has ended, and a third socket's began on the ends: the second
/// one's SYN, older than that, changes nothing of it, whether it waits for its server or is open, and the next SYN there is
/// asked about.
#[tokio::test(flavor = "current_thread")]
async fn a_late_answer_leaves_a_third_sockets_connection_as_it_is() -> io::Result<()> {
    const THIRD: u32 = 9_000;
    for open in [false, true] {
        let lab = Lab::new(Nat::default(), false)?;
        let (listener, server) = server().await?;
        lab.android.answers(1, GIVES);
        lab.android.protects(1);
        lab.sends(PORT, server, (packet::SYN, FIRST)).await;
        let _first = accepted(&listener).await?;
        assert_eq!(lab.written(1).await, [(packet::SYN, FIRST)]);
        lab.sends(PORT, server, (packet::SYN, NEXT)).await;
        lab.until("the second question", |lab| lab.android.asked() == 2)
            .await;
        // The first one's end, and the third socket's SYN.
        lab.sends(PORT, server, (packet::RST, FIRST + 1)).await;
        assert_eq!(lab.written(1).await, [(packet::RST, FIRST + 1)]);
        lab.android.answers(3, OTHER);
        lab.sends(PORT, server, (packet::SYN, THIRD)).await;
        lab.waits(OTHER, 2).await;
        if open {
            lab.android.protects(2);
            assert_eq!(lab.written(1).await, [(packet::SYN, THIRD)]);
        }
        lab.android.answers(2, OTHER);
        lab.settles().await;
        lab.android.protects(9);
        if !open {
            assert_eq!(lab.written(1).await, [(packet::SYN, THIRD)], "replaced");
        }
        assert_eq!(lab.waiting(), 1);
        assert_eq!(lab.android.asked(), 3);
        // The port changes hands once more.
        lab.android.names(PORT, TAKES);
        lab.sends(PORT, server, (packet::SYN, NEXT)).await;
        assert_eq!(lab.written(1).await, [(packet::SYN, NEXT)], "open: {open}");
        assert!(lab.flows().contains(&(Some(TAKES), true)));
    }
    Ok(())
}

/// The listener a connection was rewritten to is gone, as after the tunnel was set up again, before the relay had the
/// connection or once it is over: the same app's next SYN on its ends begins a connection of its own, by the listener now.
/// It is not left without an answer, and never goes to the old listener's port, which another app may hold.
#[tokio::test(flavor = "current_thread")]
async fn a_syn_on_a_connection_of_a_lost_listener_begins_its_own() -> io::Result<()> {
    for over in [false, true] {
        let lab = Lab::new(Nat::default(), false)?;
        let (listener, server) = server().await?;
        lab.android.names(PORT, GIVES);
        lab.android.protects(9);
        lab.sends(PORT, server, (packet::SYN, FIRST)).await;
        let mut end = accepted(&listener).await?;
        assert_eq!(lab.written(1).await, [(packet::SYN, FIRST)]);
        if over {
            let mut nat = lock(&lab.state.nat);
            let lookup = nat.lookup(lab.end(PORT), server, None, Instant::now());
            let Lookup::Open { port, .. } = lookup else {
                unreachable!("not open")
            };
            nat.relayed(port);
            nat.reset_by_app(port);
        }
        lab.state.shared.listener4.lost();
        lab.state.shared.listener4.bound(LISTENER + 1);
        lab.sends(PORT, server, (packet::SYN, NEXT)).await;
        let mut syn = vec![0u8; 2_048];
        let length = tokio::time::timeout(PATIENCE, lab.app.recv(&mut syn)).await??;
        let Ok(parsed) = packet::parse(&syn[..length]) else {
            unreachable!("no segment")
        };
        assert_eq!(packet::tcp_sequence(&syn, &parsed), NEXT);
        assert_eq!(parsed.destination.port(), LISTENER + 1, "over: {over}");
        assert_eq!(lab.android.asked(), 3, "about the SYN, and its own");
        if !over {
            assert!(is_reset(&mut end).await, "the old one's server was left");
            assert_eq!(lab.flows(), [(Some(GIVES), false), (Some(GIVES), true)]);
            assert_eq!(lab.waiting(), 1);
        }
    }
    Ok(())
}

/// Questions about new SYNs on the ends of connections that are over take the places of the connections that wait: no more
/// are out at once than those, a SYN beyond them is dropped, and the same one sent again later is asked about.
#[tokio::test(flavor = "current_thread")]
async fn questions_about_taken_ends_are_bounded_as_the_connections_that_wait() -> io::Result<()> {
    let lab = Lab::new(Nat::default(), false)?;
    let (_listener, server) = server().await?;
    let cap = lab.state.shared.limits.tcp_waiting;
    let ports: Vec<u16> = (20_000..).take(cap + 20).collect();
    for &port in &ports {
        let mut nat = lock(&lab.state.nat);
        let ends = (lab.end(port), server);
        let lookup = nat.lookup(ends.0, ends.1, Some(FIRST), Instant::now());
        let Lookup::New(ticket) = lookup else {
            unreachable!("no fake port")
        };
        let owned = Owned {
            uid: Some(GIVES),
            way: Way::Direct,
        };
        nat.open(ticket, lab.state.shared.listener4.now(), owned);
        nat.relayed(ticket.port);
        nat.ended(ticket);
    }
    for &port in &ports {
        lab.sends(port, server, (packet::SYN, NEXT)).await;
    }
    lab.until("the questions", |lab| lab.android.asked() == cap)
        .await;
    lab.settles().await;
    assert_eq!(lab.android.asked(), cap);
    assert_eq!(lab.dropped(), 20);
    // Android answers: the same app, so that each SYN goes on, and each place is given back.
    for &port in &ports {
        lab.android.names(port, GIVES);
    }
    assert_eq!(lab.written(cap).await.len(), cap);
    assert_eq!(lab.state.shared.tcp_waiting.load(Ordering::Acquire), 0);
    let last = ports[cap + 19];
    lab.sends(last, server, (packet::SYN, NEXT)).await;
    assert_eq!(lab.written(1).await, [(packet::SYN, NEXT)]);
    assert_eq!(lab.android.asked(), cap + 1);
    Ok(())
}

/// What the tunnel carried, as Android may have counted it (BH4, `counted`): what was placed, and each app's bytes, received
/// and sent. A SYN or a reset here is 40 bytes, with no payload, so that its least and its most are one.
fn counted(lab: &Lab) -> (u64, Vec<(Option<u32>, u64, u64)>) {
    let counted = lab.state.shared.counted.now();
    (counted.placed, counted.apps)
}

/// BH4: the kernel counted each app's own SYN for it. So does the engine: the orphan's for the app that let the port go, the
/// next one's for its own; and under no app what was asked about too late to be told whose it was, or not at all where
/// nothing of it left the phone.
#[tokio::test(flavor = "current_thread")]
async fn the_syns_of_two_apps_on_one_port_are_each_apps_own_in_the_count() -> io::Result<()> {
    let lab = Lab::new(Nat::default(), false)?;
    let (listener, at) = server().await?;
    lab.android.answers(1, GIVES);
    lab.sends(PORT, at, (packet::SYN, FIRST)).await;
    lab.waits(GIVES, 1).await;
    lab.android.answers(2, TAKES);
    lab.sends(PORT, at, (packet::SYN, NEXT)).await;
    lab.waits(TAKES, 2).await;
    lab.android.protects(1);
    let mut orphan = accepted(&listener).await?;
    assert!(is_reset(&mut orphan).await);
    assert_eq!(counted(&lab), (40, vec![(Some(GIVES), 0, 40)]));
    let at_the_tunnel = lock(&lab.state.shared.wire).len();
    assert_eq!(at_the_tunnel, 0, "the orphan's packets have no place there");
    let logged: Vec<_> = lock(&lab.state.shared.pending_log)
        .iter()
        .map(|record| match record {
            Record::Segment { bytes, .. } => *bytes,
            Record::Lookups { .. } => [1; 4],
        })
        .collect();
    assert_eq!(logged, [[0; 4]], "nor any byte in its record");
    lab.android.protects(2);
    let _own = accepted(&listener).await?;
    assert_eq!(lab.written(1).await, [(packet::SYN, NEXT)]);
    let each = vec![(Some(GIVES), 0, 40), (Some(TAKES), 0, 40)];
    assert_eq!(counted(&lab), (80, each));

    for (routed, whose) in [
        (false, vec![(None, 0, 40), (Some(TAKES), 0, 40)]),
        (true, vec![(Some(TAKES), 0, 40)]),
    ] {
        let lab = Lab::new(Nat::default(), routed)?;
        let (listener, at) = server().await?;
        for (n, first) in [(1, FIRST), (2, NEXT)] {
            lab.sends(PORT, at, (packet::SYN, first)).await;
            lab.until("the question", |lab| lab.android.asked() == n)
                .await;
        }
        lab.android.protects(2);
        lab.android.names(PORT, TAKES);
        let _ends = accepted(&listener).await?;
        assert_eq!(lab.written(1).await, [(packet::SYN, NEXT)]);
        lab.until("both are done", |lab| lab.flows().len() == whose.len())
            .await;
        let placed = 40 * whose.len() as u64;
        assert_eq!(counted(&lab), (placed, whose), "routed: {routed}");
    }
    Ok(())
}

/// BH4: a SYN of another socket's that Android says is the same app's goes on in the connection, and is counted with it; one
/// of another app's is that app's, with what it is answered, though it was sent on the other's ends.
#[tokio::test(flavor = "current_thread")]
async fn a_syn_on_an_open_connection_is_counted_for_the_app_that_sent_it() -> io::Result<()> {
    let lab = Lab::new(Nat::default(), false)?;
    let (listener, at) = server().await?;
    lab.android.protects(9);
    lab.android.names(PORT, GIVES);
    lab.sends(PORT, at, (packet::SYN, FIRST)).await;
    let _first = accepted(&listener).await?;
    assert_eq!(lab.written(1).await, [(packet::SYN, FIRST)]);
    lab.sends(PORT, at, (packet::SYN, NEXT)).await;
    assert_eq!(lab.written(1).await, [(packet::SYN, NEXT)]);
    assert_eq!(counted(&lab), (80, vec![(Some(GIVES), 0, 80)]));
    // The port is another app's now, and its server refuses.
    lab.android.names(PORT, TAKES);
    drop(listener);
    lab.sends(PORT, at, (packet::SYN, NEXT + 1)).await;
    let refused = packet::RST | packet::ACK;
    assert_eq!(lab.written(1).await, [(refused, 0)]);
    let each = vec![(Some(GIVES), 0, 80), (Some(TAKES), 40, 40)];
    assert_eq!(counted(&lab), (120, each));
    Ok(())
}
