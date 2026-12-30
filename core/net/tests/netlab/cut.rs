//! An app whose internet the user cut (ADR 0067), on Linux's own TCP stack: the servers of the lab are the witnesses that
//! nothing of it reached them, no handshake either, and the kernel's own count of connections begun that none was tried.

use super::*;
use datapavan_net::engine::{Clock, Configured, SystemClock};
use datapavan_net::local::Transport;
use datapavan_net::wireguard::config::Config as Wireguard;
use datapavan_net::{
    AppRoute, ChainSetting, CutApp, CutSetting, Outcome as FlowOutcome, ProxySetting,
    TunnelSetting, answers,
};
use std::sync::atomic::{AtomicI64, AtomicU64, AtomicUsize};

/// Ports that the phone names Android's own resolver for, no app, and two apps installed since the network part last said
/// which there are.
const RESOLVERS_PORT: u16 = 22_000;
const NAMELESS_PORT: u16 = 23_000;
const NEW_PORT: u16 = 24_000;
const NEWER_PORT: u16 = 25_000;
const RESOLVER: u32 = 1_051;
const NEW_APP: u32 = 10_700;
const NEWER_APP: u32 = 10_701;
const WIFI: u8 = 1;
const MOBILE: u8 = 2;
const IN_USE: u8 = 4;
/// The handles of two networks.
const HOME: i64 = 0x64_0000_0001;
const STREET: i64 = 0x65_0000_0001;
/// How soon what ends at once has ended, on a busy machine.
const AT_ONCE: Duration = Duration::from_millis(900);

/// The network beneath the VPN, as Android has it now.
static BENEATH: AtomicI64 = AtomicI64::new(HOME);
/// How often Android was asked whose a flow is, and how often to protect a socket without binding it; the networks it was
/// asked to bind one to.
static ASKED: AtomicUsize = AtomicUsize::new(0);
static UNBOUND: AtomicUsize = AtomicUsize::new(0);
static BOUND: Mutex<Vec<i64>> = Mutex::new(Vec::new());
/// How long the phone says that [`APP`] may go on, in milliseconds, how long it takes to say so, and how often it was asked.
static LEFT: AtomicU64 = AtomicU64::new(0);
static TAKES: AtomicU64 = AtomicU64::new(0);
static USED: AtomicUsize = AtomicUsize::new(0);
/// The engine, for the phone's answer about an app installed since.
static ENGINE: OnceLock<Arc<Engine>> = OnceLock::new();

/// Android as this module plays it.
struct Phone;

impl Platform for Phone {
    fn owner(&self, protocol: u8, local: SocketAddr, remote: SocketAddr) -> Option<u32> {
        ASKED.fetch_add(1, Ordering::Relaxed);
        match local.port() {
            RESOLVERS_PORT..NAMELESS_PORT => Some(RESOLVER),
            NAMELESS_PORT..NEW_PORT => None,
            NEW_PORT..NEWER_PORT => Some(NEW_APP),
            NEWER_PORT..26_000 => Some(NEWER_APP),
            _ => Lab.owner(protocol, local, remote),
        }
    }

    fn protect(&self, _: RawFd) -> bool {
        UNBOUND.fetch_add(1, Ordering::Relaxed);
        true
    }

    fn protect_on(&self, _: RawFd, network: i64) -> bool {
        BOUND
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .push(network);
        network == BENEATH.load(Ordering::Relaxed)
    }

    fn log(&self, _: &[u8]) {}

    /// As the network part answers: the new app's choice, kept by package, is handed before its route.
    fn route_of_app(&self, uid: u32) -> Option<AppRoute> {
        if uid == NEW_APP {
            ENGINE.get()?.cut(cut(&[APP, NEW_APP], WIFI | MOBILE));
        }
        Some(AppRoute::Direct)
    }

    fn in_use(&self, uid: u32) -> Duration {
        assert_eq!(uid, APP);
        USED.fetch_add(1, Ordering::Relaxed);
        std::thread::sleep(Duration::from_millis(TAKES.load(Ordering::Relaxed)));
        Duration::from_millis(LEFT.load(Ordering::Relaxed))
    }
}

/// `apps` cut by `kinds`, at home on Wi-Fi.
fn cut(apps: &[u32], kinds: u8) -> CutSetting {
    CutSetting {
        apps: apps
            .iter()
            .map(|&uid| CutApp {
                uid,
                kinds,
                until: 0,
            })
            .collect(),
        unnamed: true,
        paced: false,
        transport: Transport::Wifi,
        network: HOME,
    }
}

/// The same on mobile data.
fn on_the_street(setting: CutSetting) -> CutSetting {
    CutSetting {
        transport: Transport::Cellular,
        network: STREET,
        ..setting
    }
}

/// Runs `body` in the lab with an engine that has `setting` before its first packet, as the network part hands it before the
/// tunnel is set up.
fn phone<F, Fut>(name: &str, setting: CutSetting, body: F) -> Outcome
where
    F: FnOnce(Arc<Engine>) -> Fut,
    Fut: Future<Output = Outcome>,
{
    if let Some(outcome) = in_namespace(name, &[]) {
        return outcome;
    }
    let set = ChainSetting {
        chain: None,
        uncached_answers: false,
        tunnels: TunnelSetting::default(),
        dns: None,
        proxies: ProxySetting::default(),
        blocking: BlockSetting::default(),
        beneath: None,
        cut: setting,
    };
    let engine = Arc::new(Engine::start_with(
        io::stdin().as_fd().try_clone_to_owned()?,
        lab_config(&Limits::default()),
        Arc::new(Phone),
        None,
        (None, Some(set)),
    )?);
    let _ = ENGINE.set(Arc::clone(&engine));
    tokio::runtime::Builder::new_current_thread()
        .enable_all()
        .build()?
        .block_on(body(Arc::clone(&engine)))
        .map_err(|error| format!("{error}\n  flows {:?}", engine.flows()).into())
}

/// A server that echoes, and what it saw.
#[derive(Default)]
struct Witness {
    accepted: AtomicUsize,
    heard: Mutex<Vec<u8>>,
    /// How each connection that is over ended: `None` for a clean close.
    ended: Mutex<Vec<Option<io::ErrorKind>>>,
}

impl Witness {
    fn accepted(&self) -> usize {
        self.accepted.load(Ordering::Relaxed)
    }

    fn heard(&self) -> Vec<u8> {
        self.heard
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .clone()
    }

    fn ended(&self) -> Vec<Option<io::ErrorKind>> {
        self.ended
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .clone()
    }
}

/// A witness over TCP at `at`, which echoes, and says `late` on each connection once `say` is woken.
async fn witness(
    at: (Ipv4Addr, u16),
    say: Arc<tokio::sync::Notify>,
) -> io::Result<(SocketAddr, Arc<Witness>)> {
    let listener = TcpListener::bind(at).await?;
    let at = listener.local_addr()?;
    let witness = Arc::new(Witness::default());
    let seen = Arc::clone(&witness);
    tokio::spawn(async move {
        while let Ok((mut connection, _)) = listener.accept().await {
            let (seen, say) = (Arc::clone(&seen), Arc::clone(&say));
            seen.accepted.fetch_add(1, Ordering::Relaxed);
            tokio::spawn(async move {
                let mut buffer = [0u8; 256];
                let ended = loop {
                    tokio::select! {
                        read = connection.read(&mut buffer) => match read {
                            Ok(0) => break None,
                            Ok(n) => {
                                seen.heard
                                    .lock()
                                    .unwrap_or_else(PoisonError::into_inner)
                                    .extend_from_slice(&buffer[..n]);
                                let _ = connection.write_all(&buffer[..n]).await;
                            }
                            Err(error) => break Some(error.kind()),
                        },
                        () = say.notified() => {
                            let _ = connection.write_all(b"late").await;
                        }
                    }
                };
                seen.ended
                    .lock()
                    .unwrap_or_else(PoisonError::into_inner)
                    .push(ended);
            });
        }
    });
    Ok((at, witness))
}

/// What a witness over UDP heard, and from whom.
type HeardFrom = Arc<Mutex<Vec<(SocketAddr, Vec<u8>)>>>;

/// A witness over UDP at `at`, which echoes, and at port 53 gives a lookup [`SERVER`]'s address.
async fn datagrams(at: (Ipv4Addr, u16)) -> io::Result<(SocketAddr, Arc<UdpSocket>, HeardFrom)> {
    let socket = Arc::new(UdpSocket::bind(at).await?);
    let at = socket.local_addr()?;
    let heard = HeardFrom::default();
    let (reads, noted) = (Arc::clone(&socket), Arc::clone(&heard));
    tokio::spawn(async move {
        let mut buffer = [0u8; 512];
        while let Ok((n, from)) = reads.recv_from(&mut buffer).await {
            noted
                .lock()
                .unwrap_or_else(PoisonError::into_inner)
                .push((from, buffer[..n].to_vec()));
            let mut answer = buffer[..n].to_vec();
            if at.port() == 53 && n >= 12 {
                answer[2..4].copy_from_slice(&[0x81, 0x80]);
                answer[7] = 1;
                answer.extend_from_slice(&[0xc0, 12, 0, 1, 0, 1, 0, 0, 1, 0x2c, 0, 4]);
                answer.extend_from_slice(&SERVER.octets());
            }
            let _ = reads.send_to(&answer, from).await;
        }
    });
    Ok((at, socket, heard))
}

fn heard_by(heard: &HeardFrom) -> Vec<(SocketAddr, Vec<u8>)> {
    heard.lock().unwrap_or_else(PoisonError::into_inner).clone()
}

/// A connection of the app whose port is `port` (0: the first app) to `to`, as it ends.
async fn tries(
    port: u16,
    to: SocketAddr,
) -> Result<io::Result<TcpStream>, Box<dyn std::error::Error>> {
    let socket = TcpSocket::new_v4()?;
    socket.set_reuseaddr(true)?;
    socket.bind(SocketAddr::from((Addresses::COMMON.tun4, port)))?;
    Ok(timeout(Duration::from_secs(20), socket.connect(to))
        .await
        .map_err(|_| format!("no end to a connection from {port} to {to}"))?)
}

/// What becomes of a datagram of `port`'s app to `to`: the answer, or the error its connected socket reports. The runtime
/// goes on meanwhile, with the servers on it.
async fn sends(port: u16, to: SocketAddr, said: &[u8]) -> Result<io::Result<Vec<u8>>, String> {
    let said = said.to_vec();
    tokio::task::spawn_blocking(move || {
        let app = std::net::UdpSocket::bind((Addresses::COMMON.tun4, port))?;
        app.connect(to)?;
        app.set_read_timeout(Some(STEP))?;
        app.send(&said)?;
        let mut buffer = [0u8; 512];
        let n = app.recv(&mut buffer)?;
        Ok(buffer[..n].to_vec())
    })
    .await
    .map_err(|e| e.to_string())
}

/// Whether what an app sent met "refused": a reset, or for a datagram "port unreachable" (another unreachable is another
/// error to its socket).
fn met_refusal<T>(met: &io::Result<T>) -> bool {
    matches!(met, Err(error) if error.kind() == io::ErrorKind::ConnectionRefused)
}

/// The empty answer to `query`.
fn empty(query: &[u8]) -> Vec<u8> {
    answers::question(query)
        .and_then(|question| answers::blocked(query, &question))
        .unwrap_or_default()
}

/// `query` sent over TCP on `connection`, and its answer.
async fn asks_over_tcp(
    connection: &mut TcpStream,
    query: &[u8],
) -> Result<Vec<u8>, Box<dyn std::error::Error>> {
    let length = u16::try_from(query.len())?.to_be_bytes();
    connection.write_all(&[&length[..], query].concat()).await?;
    let mut length = [0u8; 2];
    within("an answer's length", connection.read_exact(&mut length)).await?;
    let mut answer = vec![0u8; usize::from(u16::from_be_bytes(length))];
    within("an answer", connection.read_exact(&mut answer)).await?;
    Ok(answer)
}

/// Decision 2 (a), (b), (c), (f): the choice handed before the engine starts holds for its first packet. No connection of
/// the cut app is begun for it, however late Android says whose it is, nor any datagram sent; it is told so at once, by a
/// reset and by "port unreachable". The app beside it goes out as before. Each try is counted and recorded as refused.
#[test]
#[ignore = "needs an unprivileged network namespace; scripts/check.sh rust runs it"]
fn nothing_of_a_cut_app_leaves() -> Outcome {
    phone(
        "cut::nothing_of_a_cut_app_leaves",
        cut(&[APP], WIFI | MOBILE),
        |engine| async move {
            let (server, seen) = witness((SERVER, 0), Arc::default()).await?;
            let (echo, _, heard) = datagrams((SERVER, 0)).await?;
            let before = active_opens()?;
            let began = Instant::now();
            assert!(met_refusal(&tries(0, server).await?), "refused");
            assert!(began.elapsed() < AT_ONCE, "{:?}", began.elapsed());
            assert!(met_refusal(&tries(SLOW_PORTS.start, server).await?));
            assert_eq!(active_opens()? - before, 2, "the app's own two alone");
            for turn in 0..2 {
                let met = sends(0, echo, b"cut").await?;
                assert!(met_refusal(&met), "{turn}: {met:?}");
            }
            assert_eq!(seen.accepted(), 0);
            assert_eq!(heard_by(&heard), []);
            assert_eq!(engine.cut_tries(), [(APP, 0, 4)]);
            let flows = engine.flows();
            assert_eq!(flows.len(), 4);
            for flow in flows {
                assert_eq!((flow.uid, flow.outcome), (Some(APP), FlowOutcome::Cut));
            }

            let mut beside = second_app_connect(server, SECOND_PORTS.start).await?;
            assert_eq!(exchange(&mut beside, b"beside it").await?, b"beside it");
            let answer = sends(SECOND_PORTS.start, echo, b"beside it").await?;
            assert_eq!(answer?, b"beside it");
            assert_eq!((seen.accepted(), heard_by(&heard).len()), (1, 1));
            Ok(())
        },
    )
}

/// Decision 2 (c), (e): a cut app's lookups get the empty answer over UDP and TCP, whatever the name and before the engine's
/// cache of another app's answer, and the network's resolver hears nothing of them, nor of what is no lookup, nor at another
/// port. What has no name is answered so too. An app beside it, and Android's own resolver, which asks for every app, are
/// answered as before.
#[test]
#[ignore = "needs an unprivileged network namespace; scripts/check.sh rust runs it"]
fn no_lookup_of_a_cut_app_leaves() -> Outcome {
    phone(
        "cut::no_lookup_of_a_cut_app_leaves",
        cut(&[APP], WIFI | MOBILE),
        |engine| async move {
            let (_, _, heard) = datagrams((OTHER, 53)).await?;
            let (_, over_tcp) = witness((OTHER, 53), Arc::default()).await?;
            let (_, dot) = witness((OTHER, 853), Arc::default()).await?;
            engine.network_changed(Some(IpAddr::V4(OTHER)), false);
            engine.uncache_answers(true);
            let dns = SocketAddr::from((Addresses::COMMON.dns4, 53));
            let (query, none) = (query_example(), empty(&query_example()));
            assert_ne!(none, []);
            // The app beside it asks first, and the engine keeps its answer, as it does while answers go uncached.
            let given = |answer: Vec<u8>| answer.ends_with(&SERVER.octets());
            assert!(given(sends(SECOND_PORTS.start, dns, &query).await??));
            for turn in 0..2 {
                assert_eq!(sends(0, dns, &query).await??, none, "{turn}");
            }
            assert_eq!(sends(NAMELESS_PORT, dns, &query).await??, none);
            assert!(given(sends(RESOLVERS_PORT, dns, &query).await??));
            assert!(met_refusal(&sends(0, dns, b"no lookup at all").await?));
            let elsewhere = SocketAddr::new(dns.ip(), 853);
            assert!(met_refusal(&sends(0, elsewhere, &query).await?));
            assert_eq!(heard_by(&heard).len(), 1, "the first alone");

            let mut beside = second_app_connect(dns, SECOND_PORTS.start).await?;
            assert_eq!(asks_over_tcp(&mut beside, &query).await?, query);
            assert_eq!(over_tcp.accepted(), 1);
            let mut connection = app_connect(dns).await?;
            for turn in 0..2 {
                assert_eq!(
                    asks_over_tcp(&mut connection, &query).await?,
                    none,
                    "{turn}"
                );
            }
            assert!(met_refusal(&tries(0, elsewhere).await?));
            assert_eq!((over_tcp.accepted(), dot.accepted()), (1, 0));
            assert_eq!(engine.cut_tries(), [(APP, 4, 3), (u32::MAX, 1, 0)]);
            Ok(())
        },
    )
}

/// Decision 2 (a), through the tool and through a tunnel: the tool is asked for nothing, and nothing enters the tunnel.
#[test]
#[ignore = "needs an unprivileged network namespace; scripts/check.sh rust runs it"]
fn a_cut_app_goes_into_no_tool_and_no_tunnel() -> Outcome {
    phone(
        "cut::a_cut_app_goes_into_no_tool_and_no_tunnel",
        cut(&[APP], WIFI | MOBILE),
        |engine| async move {
            const TUNNEL_UP: usize = 52;
            const TUNNEL_HANDSHAKES: usize = 59;
            let (server, seen) = witness((SERVER, 0), Arc::default()).await?;
            let (echo, _, heard) = datagrams((SERVER, 0)).await?;
            let tool = proxy(Settings::default()).await?;
            let (dns, query) = (
                SocketAddr::from((Addresses::COMMON.dns4, 53)),
                query_example(),
            );
            let refused_all = async |way: &str| -> Outcome {
                assert!(met_refusal(&tries(0, server).await?), "{way}");
                assert!(met_refusal(&sends(0, echo, b"cut").await?), "{way}");
                assert_eq!(sends(0, dns, &query).await??, empty(&query), "{way}");
                let mut connection = app_connect(dns).await?;
                let answer = asks_over_tcp(&mut connection, &query).await?;
                assert_eq!(answer, empty(&query), "{way}");
                Ok(())
            };
            engine.chain(Some(lab_chain(tool.address)));
            refused_all("the tool").await?;
            assert_eq!(tool.commands(), [0u8; 0]);
            engine.chain(None);
            let key = |letter: &str| format!("{}=", letter.repeat(43));
            let text = format!(
                "[Interface]\nPrivateKey = {}\nAddress = 10.77.0.2/32\nDNS = 10.77.0.1\n[Peer]\nPublicKey = {}\n\
                 AllowedIPs = 0.0.0.0/0\nEndpoint = {OTHER}:9\n",
                key("E"),
                key("I"),
            );
            engine.tunnels(&TunnelSetting {
                tunnels: vec![Configured {
                    id: 1,
                    config: Arc::new(Wireguard::parse(text.as_bytes()).map_err(|e| e.to_string())?),
                    local_network: false,
                }],
                routes: HashMap::from([(APP, 1)]),
                ..TunnelSetting::default()
            });
            refused_all("a tunnel").await?;
            // An echo of nobody's goes into the default tunnel otherwise.
            let pinger = app_pinger(4_242)?;
            ping(&pinger, SERVER, 1, b"whose").await?;
            no_pong(&pinger).await?;
            let counters = engine.counters();
            assert_eq!((counters[TUNNEL_UP], counters[TUNNEL_HANDSHAKES]), (0, 0));
            assert_eq!(counters[ECHO_REFUSED], 1);
            let flows: usize = engine.tunnel_states().iter().map(|s| s.flows).sum();
            assert_eq!((flows, seen.accepted(), heard_by(&heard).len()), (0, 0, 0));
            Ok(())
        },
    )
}

/// Decision 2 (d): as the user cuts an app, what it has open ends at once, idle or not, with a reset to the app and to its
/// server; a datagram its server sends after does not come in, and its own next one is refused. The app beside it goes on.
#[test]
#[ignore = "needs an unprivileged network namespace; scripts/check.sh rust runs it"]
fn what_is_open_ends_as_its_app_is_cut() -> Outcome {
    phone(
        "cut::what_is_open_ends_as_its_app_is_cut",
        CutSetting::default(),
        |engine| async move {
            let (server, seen) = witness((SERVER, 0), Arc::default()).await?;
            let (echo, socket, heard) = datagrams((SERVER, 0)).await?;
            let mut idle = app_connect(server).await?;
            assert_eq!(exchange(&mut idle, b"before").await?, b"before");
            let mut never_used = app_connect(server).await?;
            let mut beside = second_app_connect(server, SECOND_PORTS.start).await?;
            let app = app_socket().await?;
            app.send_to(b"before", echo).await?;
            assert_eq!(app_receive(&app).await?.0, b"before");
            let mapped = heard_by(&heard)[0].0;
            assert_eq!(seen.accepted(), 3);
            // One whose server reads nothing, so that what the app sent last still waits in the engine's socket.
            let deaf = TcpListener::bind((SERVER, 0)).await?;
            let mut stuffed = app_connect(deaf.local_addr()?).await?;
            let (_unread, _) = deaf.accept().await?;
            let much = vec![7u8; 1 << 20];
            while timeout(Duration::from_millis(300), stuffed.write_all(&much))
                .await
                .is_ok()
            {}

            let began = Instant::now();
            engine.cut(cut(&[APP], WIFI | MOBILE));
            for connection in [&mut idle, &mut never_used, &mut stuffed] {
                let (read, end) = read_to_end_or_error(connection).await?;
                assert_eq!((read, end), (vec![], Some(io::ErrorKind::ConnectionReset)));
            }
            tokio::time::sleep(Duration::from_millis(50)).await;
            assert_eq!(seen.ended(), [Some(io::ErrorKind::ConnectionReset); 2]);
            assert!(began.elapsed() < AT_ONCE, "{:?}", began.elapsed());

            socket.send_to(b"after", mapped).await?;
            let mut buffer = [0u8; 16];
            let came = timeout(Duration::from_millis(300), app.recv_from(&mut buffer)).await;
            assert!(!matches!(came, Ok(Ok(_))), "{came:?}");
            app.send_to(b"after", echo).await?;
            tokio::time::sleep(Duration::from_millis(100)).await;
            assert_eq!(heard_by(&heard).len(), 1, "nothing after");
            assert_eq!(exchange(&mut beside, b"goes on").await?, b"goes on");
            assert_eq!(seen.ended().len(), 2);
            Ok(())
        },
    )
}

/// Decision 4: an app cut on mobile data alone goes out on Wi-Fi; as the phone leaves it for mobile data its connections end,
/// idle ones too, and its next ones and its lookups are refused, until the phone is back. The app beside it goes on.
#[test]
#[ignore = "needs an unprivileged network namespace; scripts/check.sh rust runs it"]
fn a_change_to_mobile_data_ends_what_is_cut_there() -> Outcome {
    phone(
        "cut::a_change_to_mobile_data_ends_what_is_cut_there",
        cut(&[APP], MOBILE),
        |engine| async move {
            let (server, seen) = witness((SERVER, 0), Arc::default()).await?;
            let mut connection = app_connect(server).await?;
            assert_eq!(exchange(&mut connection, b"at home").await?, b"at home");
            let mut beside = second_app_connect(server, SECOND_PORTS.start).await?;
            assert!(!met_refusal(&tries(NAMELESS_PORT, server).await?));

            BENEATH.store(STREET, Ordering::Relaxed);
            engine.cut(on_the_street(cut(&[APP], MOBILE)));
            let (read, end) = read_to_end_or_error(&mut connection).await?;
            assert_eq!((read, end), (vec![], Some(io::ErrorKind::ConnectionReset)));
            assert!(met_refusal(&tries(0, server).await?));
            assert!(met_refusal(&tries(NAMELESS_PORT + 1, server).await?));
            let dns = SocketAddr::from((Addresses::COMMON.dns4, 53));
            let query = query_example();
            assert_eq!(sends(0, dns, &query).await??, empty(&query));
            assert_eq!(exchange(&mut beside, b"goes on").await?, b"goes on");
            assert_eq!(seen.accepted(), 3);

            BENEATH.store(HOME, Ordering::Relaxed);
            engine.cut(cut(&[APP], MOBILE));
            let mut connection = app_connect(server).await?;
            assert_eq!(exchange(&mut connection, b"back").await?, b"back");
            Ok(())
        },
    )
}

/// Decision 2 (d): where an hour's allowance ran out nothing wakes, and what is open ends at its next byte or datagram,
/// either way, which does not pass.
#[test]
#[ignore = "needs an unprivileged network namespace; scripts/check.sh rust runs it"]
fn what_is_open_ends_at_its_next_byte_once_the_hour_is_over() -> Outcome {
    let mut allowed = cut(&[APP], WIFI | MOBILE);
    let over = SystemClock.since_boot() + Duration::from_secs(4);
    allowed.apps[0].until = u64::try_from(over.as_millis())?;
    phone(
        "cut::what_is_open_ends_at_its_next_byte_once_the_hour_is_over",
        allowed,
        |engine| async move {
            let say = Arc::new(tokio::sync::Notify::new());
            let (server, seen) = witness((SERVER, 0), Arc::default()).await?;
            let (speaker, _) = witness((SERVER, 0), Arc::clone(&say)).await?;
            let (echo, socket, heard) = datagrams((SERVER, 0)).await?;
            // A resolver that gives no answer, so that the flow of lookups stays open.
            let deaf = std::net::UdpSocket::bind((OTHER, 53))?;
            deaf.set_nonblocking(true)?;
            engine.network_changed(Some(IpAddr::V4(OTHER)), false);
            let dns = SocketAddr::from((Addresses::COMMON.dns4, 53));
            let looks_up = app_socket().await?;
            let mut writes = app_connect(server).await?;
            assert_eq!(exchange(&mut writes, b"before").await?, b"before");
            let mut listens = app_connect(speaker).await?;
            assert_eq!(exchange(&mut listens, b"before").await?, b"before");
            let (one, two) = (app_socket().await?, app_socket().await?);
            for app in [&one, &two] {
                app.send_to(b"before", echo).await?;
                assert_eq!(app_receive(app).await?.0, b"before");
            }
            let mapped = heard_by(&heard)[1].0;
            assert!(SystemClock.since_boot() < over, "too slow for its hour");
            // One lookup after another from one socket, with no pause in which Android would be asked again.
            let mut asked = 0;
            while SystemClock.since_boot() < over + Duration::from_millis(500) {
                asked += usize::from(SystemClock.since_boot() < over);
                looks_up.send_to(&query_example(), dns).await?;
                tokio::time::sleep(Duration::from_millis(50)).await;
            }
            assert_eq!(seen.ended(), [], "nothing woke");
            assert_eq!(app_receive(&looks_up).await?.0, empty(&query_example()));
            let mut buffer = [0u8; 512];
            let mut leave = 0;
            while deaf.recv_from(&mut buffer).is_ok() {
                leave += 1;
            }
            assert!(leave > 1 && leave <= asked, "{leave} left of {asked}");

            writes.write_all(b"after").await?;
            say.notify_waiters();
            for connection in [&mut writes, &mut listens] {
                let (read, end) = read_to_end_or_error(connection).await?;
                assert_eq!((read, end), (vec![], Some(io::ErrorKind::ConnectionReset)));
            }
            one.send_to(b"after", echo).await?;
            socket.send_to(b"after", mapped).await?;
            let mut buffer = [0u8; 16];
            let came = timeout(Duration::from_millis(300), two.recv_from(&mut buffer)).await;
            assert!(came.is_err(), "{came:?}");
            assert_eq!(seen.heard(), b"before");
            assert_eq!(heard_by(&heard).len(), 2);
            assert!(met_refusal(&tries(0, server).await?));
            Ok(())
        },
    )
}

/// Decision 3: an app that is let through while it is in use alone. Not in use, nothing of it leaves, no handshake either. In use, its
/// connection and its lookup wait for the phone's word, which takes its time, and go. Its open flows were quiet past the time:
/// over TCP the first bytes either way are held and pass once the phone said "in use"; over UDP the app's datagram too, from the
/// port it had, and only what comes from outside meanwhile is let fall, and its mapping stays. Once the phone says "no",
/// the next byte or datagram ends each. The app beside it is never asked about.
#[test]
#[ignore = "needs an unprivileged network namespace; scripts/check.sh rust runs it"]
fn an_app_kept_to_its_use_goes_on_while_it_is_in_use() -> Outcome {
    phone(
        "cut::an_app_kept_to_its_use_goes_on_while_it_is_in_use",
        cut(&[APP], IN_USE),
        |engine| async move {
            let say = Arc::new(tokio::sync::Notify::new());
            let (server, seen) = witness((SERVER, 0), Arc::default()).await?;
            let (speaker, _) = witness((SERVER, 0), Arc::clone(&say)).await?;
            let (echo, socket, heard) = datagrams((SERVER, 0)).await?;
            let (_, _, looked_up) = datagrams((OTHER, 53)).await?;
            engine.network_changed(Some(IpAddr::V4(OTHER)), false);
            let dns = SocketAddr::from((Addresses::COMMON.dns4, 53));
            let quiet = Duration::from_millis(1_200);

            let mut beside = second_app_connect(server, SECOND_PORTS.start).await?;
            assert_eq!(exchange(&mut beside, b"beside").await?, b"beside");
            assert_eq!(USED.load(Ordering::Relaxed), 0);
            let before = active_opens()?;
            assert!(met_refusal(&tries(0, server).await?));
            assert!(met_refusal(&sends(0, echo, b"unused").await?));
            let answer = sends(0, dns, &query_example()).await??;
            assert_eq!(answer, empty(&query_example()));
            assert_eq!(active_opens()? - before, 1, "the app's own alone");
            assert_eq!((seen.accepted(), heard_by(&heard).len()), (1, 0));
            assert_eq!(heard_by(&looked_up).len(), 0);
            assert!(USED.load(Ordering::Relaxed) >= 3);

            // The user opens it; Android's record comes late.
            LEFT.store(1_000, Ordering::Relaxed);
            TAKES.store(400, Ordering::Relaxed);
            let opens =
                tokio::spawn(async move { app_connect(server).await.map_err(|e| e.to_string()) });
            tokio::time::sleep(Duration::from_millis(250)).await;
            assert_eq!(seen.accepted(), 1, "not before the phone's word");
            let mut writes = opens.await??;
            TAKES.store(0, Ordering::Relaxed);
            assert_eq!(exchange(&mut writes, b"one").await?, b"one");
            assert_ne!(
                sends(0, dns, &query_example()).await??,
                empty(&query_example())
            );
            let mut listens = app_connect(speaker).await?;
            assert_eq!(exchange(&mut listens, b"one").await?, b"one");
            let (up, down) = (app_socket().await?, app_socket().await?);
            for app in [&up, &down] {
                app.send_to(b"one", echo).await?;
                assert_eq!(app_receive(app).await?.0, b"one");
            }
            let ports: Vec<SocketAddr> = heard_by(&heard).iter().map(|(from, _)| *from).collect();

            // Quiet past its time, and still in use.
            tokio::time::sleep(quiet).await;
            TAKES.store(200, Ordering::Relaxed);
            assert_eq!(exchange(&mut writes, b"two").await?, b"two");
            tokio::time::sleep(quiet).await;
            say.notify_waiters();
            let mut said = [0u8; 4];
            within("what the server said", listens.read_exact(&mut said)).await?;
            assert_eq!(&said, b"late");
            tokio::time::sleep(quiet).await;
            up.send_to(b"two", echo).await?;
            assert_eq!(app_receive(&up).await?.0, b"two");
            assert_eq!(heard_by(&heard).last(), Some(&(ports[0], b"two".to_vec())));
            tokio::time::sleep(quiet).await;
            socket.send_to(b"falls", ports[1]).await?;
            tokio::time::sleep(Duration::from_millis(400)).await;
            socket.send_to(b"passes", ports[1]).await?;
            assert_eq!(app_receive(&down).await?.0, b"passes");

            // The user has left it.
            LEFT.store(0, Ordering::Relaxed);
            tokio::time::sleep(quiet).await;
            let before = (seen.heard(), heard_by(&heard).len());
            assert_eq!(seen.ended(), [], "nothing woke");
            writes.write_all(b"three").await?;
            say.notify_waiters();
            for connection in [&mut writes, &mut listens] {
                let (read, end) = read_to_end_or_error(connection).await?;
                assert_eq!((read, end), (vec![], Some(io::ErrorKind::ConnectionReset)));
            }
            up.send_to(b"three", echo).await?;
            socket.send_to(b"three", ports[1]).await?;
            let mut buffer = [0u8; 16];
            let came = timeout(Duration::from_millis(600), down.recv_from(&mut buffer)).await;
            assert!(came.is_err(), "{came:?}");
            assert_eq!((seen.heard(), heard_by(&heard).len()), before);
            assert_eq!(exchange(&mut beside, b"beside").await?, b"beside");
            Ok(())
        },
    )
}

/// Decision 4: what leaves directly of an app cut on one kind of network is bound to the network it was judged for, so that
/// nothing of it leaves by another in the moment before the engine hears of the change. The app beside it is not bound.
#[test]
#[ignore = "needs an unprivileged network namespace; scripts/check.sh rust runs it"]
fn an_app_cut_on_another_network_is_bound_to_this_one() -> Outcome {
    phone(
        "cut::an_app_cut_on_another_network_is_bound_to_this_one",
        cut(&[APP], MOBILE),
        |engine| async move {
            let (server, seen) = witness((SERVER, 0), Arc::default()).await?;
            let (echo, _, heard) = datagrams((SERVER, 0)).await?;
            let (_, _, looked_up) = datagrams((OTHER, 53)).await?;
            engine.network_changed(Some(IpAddr::V4(OTHER)), false);
            let dns = SocketAddr::from((Addresses::COMMON.dns4, 53));
            let bound = || BOUND.lock().unwrap_or_else(PoisonError::into_inner).clone();
            let mut beside = second_app_connect(server, SECOND_PORTS.start).await?;
            assert_eq!(exchange(&mut beside, b"beside").await?, b"beside");
            assert_eq!((bound(), UNBOUND.load(Ordering::Relaxed)), (vec![], 1));
            let mut connection = app_connect(server).await?;
            assert_eq!(exchange(&mut connection, b"bound").await?, b"bound");
            assert_eq!(sends(0, echo, b"bound").await??, b"bound");
            sends(0, dns, &query_example()).await??;
            assert_eq!(
                (bound(), UNBOUND.load(Ordering::Relaxed)),
                (vec![HOME; 3], 1)
            );

            // Android has gone on to another network, and the engine has not been told.
            BENEATH.store(STREET, Ordering::Relaxed);
            let before = active_opens()?;
            assert!(tries(0, server).await?.is_err());
            assert_eq!(active_opens()? - before, 1, "the app's own alone");
            let app = app_socket().await?;
            app.send_to(b"late", echo).await?;
            app.send_to(&query_example(), dns).await?;
            tokio::time::sleep(Duration::from_millis(200)).await;
            assert_eq!((seen.accepted(), heard_by(&heard).len()), (2, 1));
            assert_eq!(heard_by(&looked_up).len(), 1);
            assert!(
                second_app_connect(server, SECOND_PORTS.start + 1)
                    .await
                    .is_ok()
            );
            Ok(())
        },
    )
}

/// Decision 4, for what was open before the choice: a mapping's socket is of no network, and would go on by another as Android changes to
/// it. The app's next datagram opens one that is bound; and once Android has gone on, nothing of it leaves.
#[test]
#[ignore = "needs an unprivileged network namespace; scripts/check.sh rust runs it"]
fn a_mapping_older_than_the_choice_does_not_go_on_unbound() -> Outcome {
    phone(
        "cut::a_mapping_older_than_the_choice_does_not_go_on_unbound",
        CutSetting::default(),
        |engine| async move {
            let (echo, socket, heard) = datagrams((SERVER, 0)).await?;
            let app = app_socket().await?;
            let says = async |said: &[u8]| {
                app.send_to(said, echo).await?;
                Ok::<_, Box<dyn std::error::Error>>(app_receive(&app).await?.0 == said)
            };
            assert!(says(b"before").await?);
            let bound = || BOUND.lock().unwrap_or_else(PoisonError::into_inner).clone();
            assert_eq!(bound(), []);
            engine.cut(cut(&[APP], MOBILE));
            let mapped = heard_by(&heard)[0].0;
            socket.send_to(b"to the old one", mapped).await?;
            let mut buffer = [0u8; 32];
            let came = timeout(Duration::from_millis(200), app.recv_from(&mut buffer)).await;
            assert!(came.is_err(), "{came:?}");
            assert!(says(b"after").await?);
            assert_eq!(bound(), [HOME]);
            assert_ne!(heard_by(&heard)[1].0, mapped);
            // Handed again: the mapping that is bound goes on.
            let mut hour = cut(&[APP], MOBILE);
            hour.apps[0].until = 1_000;
            engine.cut(hour);
            assert!(says(b"on").await?);
            assert_eq!(bound(), [HOME]);
            Ok(())
        },
    )
}

/// How many connections to a server that never answers are being dialled now, but for the apps' own.
fn dialled() -> Result<usize, Box<dyn std::error::Error>> {
    let word = |at: Ipv4Addr| format!("{:08X}", u32::from_ne_bytes(at.octets()));
    Ok(std::fs::read_to_string("/proc/net/tcp")?
        .lines()
        .skip(1)
        .filter(|line| {
            let fields: Vec<&str> = line.split_whitespace().collect();
            let from = |n: usize| fields.get(n).and_then(|f| f.split(':').next());
            fields.get(3) == Some(&"02")
                && from(2) == Some(&word(SILENT))
                && from(1) != Some(&word(Addresses::COMMON.tun4))
        })
        .count())
}

/// Decision 2 (d): a connection whose server has not answered yet is given up as its app is cut, by the first cut there is
/// or a later one: no SYN is sent for it again, and the app is refused at once.
#[test]
#[ignore = "needs an unprivileged network namespace; scripts/check.sh rust runs it"]
fn a_connection_being_dialled_ends_as_its_app_is_cut() -> Outcome {
    phone(
        "cut::a_connection_being_dialled_ends_as_its_app_is_cut",
        CutSetting::default(),
        |engine| async move {
            for (turn, before) in [CutSetting::default(), cut(&[SECOND_APP], WIFI)]
                .into_iter()
                .enumerate()
            {
                engine.cut(before);
                let port = 80 + u16::try_from(turn)?;
                let silent = SocketAddr::from((SILENT, port));
                let waiting = tokio::spawn(async move {
                    let met = tries(0, silent).await.map_err(|e| e.to_string());
                    met.map(|met| met_refusal(&met))
                });
                tokio::time::sleep(Duration::from_millis(300)).await;
                assert_eq!(dialled()?, 1, "{turn}");
                let began = Instant::now();
                engine.cut(cut(&[APP, SECOND_APP], WIFI | MOBILE));
                assert!(waiting.await??, "{turn}: refused");
                assert!(began.elapsed() < AT_ONCE, "{:?}", began.elapsed());
                assert_eq!(dialled()?, 0, "{turn}");
            }
            assert_eq!(engine.cut_tries(), [(APP, 0, 1)], "since it was cut last");
            Ok(())
        },
    )
}

/// Decision 2 (d), where Android has not said yet whose a connection is that began beside the question, no app having been
/// cut: once it says so, the connection is given up, or refused where its server had answered already.
#[test]
#[ignore = "needs an unprivileged network namespace; scripts/check.sh rust runs it"]
fn a_connection_not_named_yet_ends_as_its_app_is_cut() -> Outcome {
    phone(
        "cut::a_connection_not_named_yet_ends_as_its_app_is_cut",
        CutSetting::default(),
        |engine| async move {
            let (server, seen) = witness((SERVER, 0), Arc::default()).await?;
            for (port, to) in [(0, SocketAddr::from((SILENT, 80))), (1, server)] {
                engine.cut(CutSetting::default());
                let waiting = tokio::spawn(async move {
                    let met = tries(SLOW_PORTS.start + port, to).await;
                    met.map(|met| met_refusal(&met)).map_err(|e| e.to_string())
                });
                tokio::time::sleep(SLOW_ANSWER / 3).await;
                let began = Instant::now();
                engine.cut(cut(&[APP], WIFI | MOBILE));
                assert!(waiting.await??, "{to}: refused");
                assert!(began.elapsed() < AT_ONCE, "{to}: {:?}", began.elapsed());
                assert_eq!(engine.cut_tries(), [(APP, 0, 1)], "{to}");
                assert_eq!(dialled()?, 0, "{to}");
            }
            assert_eq!((seen.accepted(), seen.heard()), (1, vec![]));
            Ok(())
        },
    )
}

/// Decision 2 (f): an engine that goes on from the one before, on a tunnel set up again, has its choices before its first
/// packet, also where the network part hands nothing with it.
#[test]
#[ignore = "needs an unprivileged network namespace; scripts/check.sh rust runs it"]
fn the_next_engine_keeps_the_cut() -> Outcome {
    lab_engines("cut::the_next_engine_keeps_the_cut", |tunnels| async move {
        let (server, seen) = witness((SERVER, 0), Arc::default()).await?;
        let first = tunnels.start(None)?;
        let mut connection = app_connect(server).await?;
        assert_eq!(exchange(&mut connection, b"before").await?, b"before");
        first.cut(cut(&[APP], WIFI | MOBILE));
        let _second = tunnels.start(Some(first.hand_over()))?;
        assert!(met_refusal(&tries(0, server).await?));
        assert_eq!(seen.accepted(), 1);
        Ok(())
    })
}

/// Decision 2 (e): while an app is cut, what Android names no app for goes nowhere, connections, datagrams and pings alike,
/// counted apart; and it goes out where the user lets it through, or once Android is no longer asked, which the setting says
/// alike. The cut app stays cut.
#[test]
#[ignore = "needs an unprivileged network namespace; scripts/check.sh rust runs it"]
fn what_has_no_name_goes_nowhere_while_an_app_is_cut() -> Outcome {
    phone(
        "cut::what_has_no_name_goes_nowhere_while_an_app_is_cut",
        cut(&[APP], WIFI),
        |engine| async move {
            let (server, seen) = witness((SERVER, 0), Arc::default()).await?;
            let (echo, _, heard) = datagrams((SERVER, 0)).await?;
            let before = active_opens()?;
            assert!(met_refusal(&tries(NAMELESS_PORT, server).await?));
            assert_eq!(active_opens()? - before, 1);
            assert!(met_refusal(&sends(NAMELESS_PORT, echo, b"whose").await?));
            let pinger = app_pinger(4_242)?;
            ping(&pinger, SERVER, 1, b"whose").await?;
            no_pong(&pinger).await?;
            assert_eq!((seen.accepted(), heard_by(&heard).len()), (0, 0));
            assert_eq!(engine.counters()[ECHO_CARRIED], 0);
            assert_eq!(engine.cut_tries(), [(u32::MAX, 0, 3)]);

            engine.cut(CutSetting {
                unnamed: false,
                ..cut(&[APP], WIFI)
            });
            let mut let_through = tries(NAMELESS_PORT + 1, server).await??;
            assert_eq!(exchange(&mut let_through, b"through").await?, b"through");
            let answer = sends(NAMELESS_PORT, echo, b"through").await?;
            assert_eq!(answer?, b"through");
            ping(&pinger, SERVER, 2, b"through").await?;
            assert_eq!(pong(&pinger).await?.1, 2);
            assert!(met_refusal(&tries(0, server).await?));
            Ok(())
        },
    )
}

/// Decision 2 (b): an app installed since the network part last said which there are, as one installed again with a new UID,
/// waits for its answer. The network part hands its choice first, and nothing of it leaves; another one goes where it says.
#[test]
#[ignore = "needs an unprivileged network namespace; scripts/check.sh rust runs it"]
fn an_app_installed_again_is_cut_from_its_first_connection() -> Outcome {
    phone(
        "cut::an_app_installed_again_is_cut_from_its_first_connection",
        cut(&[APP], WIFI | MOBILE),
        |engine| async move {
            engine.tunnels(&TunnelSetting {
                known: Some(Arc::new(HashSet::from([APP, SECOND_APP]))),
                ..TunnelSetting::default()
            });
            let (server, seen) = witness((SERVER, 0), Arc::default()).await?;
            let before = active_opens()?;
            assert!(met_refusal(&tries(NEW_PORT, server).await?));
            assert_eq!(active_opens()? - before, 1, "the app's own alone");
            let mut newer = tries(NEWER_PORT, server).await??;
            assert_eq!(exchange(&mut newer, b"another").await?, b"another");
            assert_eq!(seen.accepted(), 1);
            assert_eq!(engine.cut_tries(), [(NEW_APP, 0, 1)]);
            Ok(())
        },
    )
}

/// Decision 2 (g), on a phone where each question costs a descriptor: an app that connects again as soon as it is refused is
/// refused later and later, each try one question however often its kernel sends the SYN again; and the one that waits goes
/// out as soon as the user lets the app through.
#[test]
#[ignore = "needs an unprivileged network namespace; scripts/check.sh rust runs it"]
fn an_app_in_a_loop_asks_less_and_less_where_questions_are_few() -> Outcome {
    let mut paced = cut(&[APP], WIFI | MOBILE);
    paced.paced = true;
    phone(
        "cut::an_app_in_a_loop_asks_less_and_less_where_questions_are_few",
        paced,
        |engine| async move {
            let (server, seen) = witness((SERVER, 0), Arc::default()).await?;
            let began = Instant::now();
            for wait in [0, 250, 500, 1_000, 2_000] {
                let turn = Instant::now();
                assert!(met_refusal(&tries(0, server).await?));
                let took = turn.elapsed();
                assert!(took >= Duration::from_millis(wait), "{wait}: {took:?}");
                assert!(took < Duration::from_millis(wait) + AT_ONCE, "{took:?}");
            }
            assert!(began.elapsed() >= Duration::from_millis(3_750));
            assert_eq!(ASKED.load(Ordering::Relaxed), 5);
            let waiting = tokio::spawn(async move {
                let met = tries(0, server).await.map_err(|e| e.to_string());
                met.map(|met| met.is_ok())
            });
            tokio::time::sleep(Duration::from_millis(1_500)).await;
            assert_eq!(seen.accepted(), 0);
            let turn = Instant::now();
            engine.cut(CutSetting::default());
            assert!(waiting.await??, "let through");
            assert!(turn.elapsed() < AT_ONCE, "{:?}", turn.elapsed());
            assert_eq!(ASKED.load(Ordering::Relaxed), 6);
            Ok(())
        },
    )
}

/// Decision 3 (a) over UDP: an app that is kept to its use and goes on sending from one socket, as a call does, whose user left it
/// and came back, is heard at once. Android is not asked anew whose such a socket is, so that the phone must be asked of its use
/// where the way is chosen: the review of 30 December measured 26 seconds without.
#[test]
#[ignore = "needs an unprivileged network namespace; scripts/check.sh rust runs it"]
fn a_stream_over_udp_goes_on_as_soon_as_its_user_comes_back() -> Outcome {
    phone(
        "cut::a_stream_over_udp_goes_on_as_soon_as_its_user_comes_back",
        cut(&[APP], IN_USE),
        |engine| async move {
            let _ = &engine;
            let (echo, _socket, heard) = datagrams((SERVER, 0)).await?;
            let app = app_socket().await?;
            for _ in 0..12 {
                app.send_to(b"away", echo).await?;
                tokio::time::sleep(Duration::from_millis(250)).await;
            }
            assert_eq!(heard_by(&heard).len(), 0);
            LEFT.store(30_000, Ordering::Relaxed);
            let back = Instant::now();
            while heard_by(&heard).is_empty() {
                assert!(back.elapsed() < AT_ONCE * 2, "{:?}", back.elapsed());
                app.send_to(b"back", echo).await?;
                tokio::time::sleep(Duration::from_millis(250)).await;
            }
            Ok(())
        },
    )
}

/// While the phone takes its time over an app that is kept to its use and opens many connections at once, they take the places of
/// its own share alone: another app connects at once.
#[test]
#[ignore = "needs an unprivileged network namespace; scripts/check.sh rust runs it"]
fn connections_that_wait_for_the_phones_answer_take_no_others_place() -> Outcome {
    phone(
        "cut::connections_that_wait_for_the_phones_answer_take_no_others_place",
        cut(&[APP], IN_USE),
        |engine| async move {
            let _ = &engine;
            let (server, _seen) = witness((SERVER, 0), Arc::default()).await?;
            TAKES.store(3_000, Ordering::Relaxed);
            let waiting: Vec<_> = (0..200)
                .map(|_| tokio::spawn(async move { app_connect(server).await.is_ok() }))
                .collect();
            tokio::time::sleep(Duration::from_millis(500)).await;
            let began = Instant::now();
            let other = second_app_connect(server, SECOND_PORTS.start);
            timeout(Duration::from_secs(10), other).await??;
            assert!(began.elapsed() < AT_ONCE, "{:?}", began.elapsed());
            for one in waiting {
                one.abort();
            }
            Ok(())
        },
    )
}
