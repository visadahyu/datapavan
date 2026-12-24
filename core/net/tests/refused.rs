//! What an app sends over UDP where it goes nowhere, through the whole engine: a pair of datagram sockets stands in for the
//! tunnel (ADR 0044, "Android is asked again"). A refused stream asks Android whose it is as often as a carried one, by the
//! answer kept from its last refusal; nothing ever leaves by that answer, and it refuses nothing for longer once the user
//! gives the app a way. A tool that fails is tried, and Android asked for it, once a pause.

mod common;

use common::{Settings, proxy, udp_echo};
use datapavan_net::engine::{Addresses, Configured, Limits, TunnelSetting};
use datapavan_net::standins::is_stand_in;
use datapavan_net::wireguard::config::Config as Wireguard;
use datapavan_net::{Chain, Config, Engine, Platform, dns, packet};
use std::collections::{HashMap, HashSet};
use std::net::{IpAddr, SocketAddr};
use std::os::fd::{OwnedFd, RawFd};
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::{Arc, Mutex, PoisonError};
use std::time::{Duration, Instant};
use tokio::net::{TcpListener, TcpStream, UdpSocket, UnixDatagram};

type Outcome = Result<(), Box<dyn std::error::Error>>;

const TOOL: u32 = 10_200;
const APP: u32 = 10_300;
const OTHER: u32 = 10_400;
const PORT: u16 = 40_000;
/// The places of counters in `Engine::counters`.
const UDP_FLOWS: usize = 1;
/// A short silence before Android is asked again, and the most a stream lasts by one answer.
const REASK: Duration = Duration::from_millis(200);
const WINDOW: Duration = Duration::from_secs(6);

/// Android as a table of the tunnel's ports and their apps, with when it was asked about one of them, and how often about
/// the tool's own port.
#[derive(Default)]
struct Owners {
    held: Mutex<HashMap<u16, u32>>,
    asked: Mutex<Vec<Instant>>,
    of_the_tool: AtomicUsize,
}

fn locked<T>(mutex: &Mutex<T>) -> std::sync::MutexGuard<'_, T> {
    mutex.lock().unwrap_or_else(PoisonError::into_inner)
}

impl Owners {
    fn set(&self, port: u16, uid: Option<u32>) {
        let mut held = locked(&self.held);
        match uid {
            Some(uid) => held.insert(port, uid),
            None => held.remove(&port),
        };
    }

    fn asked(&self) -> usize {
        locked(&self.asked).len()
    }
}

impl Platform for Owners {
    fn owner(&self, _: u8, local: SocketAddr, _: SocketAddr) -> Option<u32> {
        if local.ip().is_loopback() {
            self.of_the_tool.fetch_add(1, Ordering::Relaxed);
            return Some(TOOL);
        }
        locked(&self.asked).push(Instant::now());
        locked(&self.held).get(&local.port()).copied()
    }

    fn protect(&self, _: RawFd) -> bool {
        true
    }

    fn log(&self, _: &[u8]) {}
}

/// The engine, its Android, and the app's end of its tunnel.
struct Lab {
    engine: Engine,
    android: Arc<Owners>,
    tunnel: UnixDatagram,
    v4: bool,
}

/// What became of a datagram.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum Told {
    /// The server's echo came back.
    Heard,
    /// An error came back: it went nowhere.
    Refused,
}

impl Lab {
    fn new() -> Result<Self, Box<dyn std::error::Error>> {
        let (engine_end, app_end) = std::os::unix::net::UnixDatagram::pair()?;
        engine_end.set_nonblocking(true)?;
        app_end.set_nonblocking(true)?;
        let android = Arc::new(Owners::default());
        let engine = Engine::start(
            OwnedFd::from(engine_end),
            Config {
                limits: Limits {
                    udp_reask: REASK,
                    ..Limits::default()
                },
                mtu: 1500,
                keep_flows: 64,
                addresses: Addresses::COMMON,
            },
            Arc::clone(&android) as Arc<dyn Platform>,
            None,
        )?;
        Ok(Self {
            engine,
            android,
            tunnel: UnixDatagram::from_std(app_end)?,
            v4: true,
        })
    }

    /// The user sends `apps` through the tool at `at`, its UDP on or off.
    fn chain(&self, at: SocketAddr, apps: &[u32], udp: bool) {
        self.engine.chain(Some(Chain {
            proxy: at,
            credentials: None,
            tool: TOOL,
            apps: Some(HashSet::from_iter(apps.iter().copied())),
            udp,
            log_destinations: false,
        }));
    }

    /// The app sends one datagram to `to`.
    async fn sent(&self, to: SocketAddr) -> Outcome {
        let ip: IpAddr = if self.v4 {
            Addresses::COMMON.tun4.into()
        } else {
            Addresses::COMMON.tun6.into()
        };
        let datagram =
            packet::udp(SocketAddr::new(ip, PORT), to, b"to the server").ok_or("a datagram")?;
        self.tunnel.send(&datagram).await?;
        Ok(())
    }

    /// The app sends one datagram to `to`, and waits for what becomes of it.
    async fn sends(&self, to: SocketAddr) -> Result<Told, Box<dyn std::error::Error>> {
        self.sent(to).await?;
        let mut buffer = vec![0u8; 2_048];
        let answer = self.tunnel.recv(&mut buffer);
        let length = tokio::time::timeout(Duration::from_secs(10), answer).await??;
        let heard = packet::parse(&buffer[..length]).is_ok();
        Ok(if heard { Told::Heard } else { Told::Refused })
    }

    /// The stand-in that the app on `port` is given for `clinic.example`.
    async fn looks_up(&self, port: u16) -> Result<IpAddr, Box<dyn std::error::Error>> {
        let mut query = vec![0, 7, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0];
        query.extend_from_slice(b"\x06clinic\x07example\x00\x00\x01\x00\x01");
        let from = SocketAddr::from((Addresses::COMMON.tun4, port));
        let to = SocketAddr::from((Addresses::COMMON.dns4, 53));
        let datagram = packet::udp(from, to, &query).ok_or("a lookup")?;
        self.tunnel.send(&datagram).await?;
        let mut buffer = vec![0u8; 2_048];
        let answer = self.tunnel.recv(&mut buffer);
        let length = tokio::time::timeout(Duration::from_secs(10), answer).await??;
        let parsed = packet::parse(&buffer[..length]).map_err(|_| "an error came back")?;
        let payload = packet::udp_payload(&buffer[..length], &parsed).ok_or("no payload")?;
        let read = dns::response(payload).ok_or("not an answer")?;
        let (ip, _) = *read.addresses.first().ok_or("no address")?;
        assert!(is_stand_in(ip), "{ip}");
        Ok(ip)
    }

    /// The app sends to `to` every 20 ms for `lasts`, each datagram refused with an error; how often it paused for half of
    /// [`REASK`] or more, as a busy machine makes it, each of which may cost a question.
    async fn refused_for(
        &self,
        to: SocketAddr,
        lasts: Duration,
    ) -> Result<(u64, usize), Box<dyn std::error::Error>> {
        let (began, mut last) = (Instant::now(), Instant::now());
        let (mut sent, mut pauses) = (0, 0);
        while began.elapsed() < lasts {
            pauses += usize::from(last.elapsed() >= REASK / 2);
            last = Instant::now();
            assert_eq!(self.sends(to).await?, Told::Refused, "datagram {sent}");
            sent += 1;
            tokio::time::sleep(Duration::from_millis(20)).await;
        }
        Ok((sent, pauses))
    }
}

/// A server nobody reaches: an address of a network for documentation, which only a leak would send to.
fn far(v4: bool) -> SocketAddr {
    if v4 {
        SocketAddr::from(([203, 0, 113, 7], 9_000))
    } else {
        SocketAddr::from(([0x2001, 0xdb8, 0, 0, 0, 0, 0, 7], 9_000))
    }
}

/// A `WireGuard` configuration whose server nobody runs.
fn configured(id: u32) -> Result<Configured, Box<dyn std::error::Error>> {
    let key = |letter: &str| format!("{}=", letter.repeat(43));
    let text = format!(
        "[Interface]\nPrivateKey = {}\nAddress = 10.77.0.2/32\nDNS = 10.77.0.1\n[Peer]\nPublicKey = {}\n\
         AllowedIPs = 0.0.0.0/0\nEndpoint = 127.0.0.1:9\n",
        key("E"),
        key("I"),
    );
    Ok(Configured {
        id,
        config: Arc::new(Wireguard::parse(text.as_bytes()).map_err(|e| e.to_string())?),
        local_network: false,
    })
}

/// A stream that goes nowhere, over IPv4 and IPv6, through a tool whose UDP is off and through a configuration that is not
/// set: one question, and one more once thirty times the pause have passed since; each datagram has its own error and its
/// own record, as before. A pause asks again.
#[tokio::test(flavor = "current_thread")]
async fn a_refused_stream_asks_as_often_as_a_carried_one() -> Outcome {
    let mut streams = Vec::new();
    for v4 in [true, false] {
        for tunnelled in [false, true] {
            let mut lab = Lab::new()?;
            lab.v4 = v4;
            lab.android.set(PORT, Some(APP));
            if tunnelled {
                lab.engine.tunnels(&TunnelSetting {
                    routes: HashMap::from([(APP, 1)]),
                    ..TunnelSetting::default()
                });
            } else {
                lab.chain(SocketAddr::from(([127, 0, 0, 1], 9)), &[APP], false);
            }
            streams.push((lab, format!("IPv4: {v4}, by a tunnel: {tunnelled}")));
        }
    }
    let stream = |(lab, which): (Lab, String)| async move {
        let to = far(lab.v4);
        let (sent, pauses) = lab.refused_for(to, WINDOW + Duration::from_secs(1)).await?;
        let asked = lab.android.asked();
        println!("{which}: {asked} questions for {sent} datagrams, {pauses} pauses");
        assert!(asked >= 2, "{which}: asked no more: {asked}");
        assert!(asked <= 2 + pauses, "{which}: {asked}, {pauses} pauses");
        assert_eq!(lab.engine.counters()[UDP_FLOWS], sent, "{which}");
        tokio::time::sleep(REASK).await;
        assert_eq!(lab.sends(to).await?, Told::Refused, "{which}");
        assert_eq!(lab.android.asked(), asked + 1, "{which}: after a pause");
        Outcome::Ok(())
    };
    let [one, two, three, four] = <[_; 4]>::try_from(streams).map_err(|_| "four streams")?;
    let done = tokio::join!(stream(one), stream(two), stream(three), stream(four));
    done.0.and(done.1).and(done.2).and(done.3)
}

/// The user gives the app a way: the next datagram of a stream refused until then goes there, once Android was asked since
/// it came. So with the tool's UDP turned on, with the app sent directly, and with its configuration taken away.
#[tokio::test(flavor = "current_thread")]
async fn a_way_given_to_the_app_holds_from_its_next_datagram() -> Outcome {
    let echo = udp_echo().await?;
    let tool = proxy(Settings::default()).await?;
    for way in ["the tool", "directly", "no configuration"] {
        let lab = Lab::new()?;
        lab.android.set(PORT, Some(APP));
        if way == "no configuration" {
            lab.engine.tunnels(&TunnelSetting {
                routes: HashMap::from([(APP, 1)]),
                ..TunnelSetting::default()
            });
        } else {
            lab.chain(tool.address, &[APP], false);
        }
        lab.refused_for(echo, REASK * 2).await?;
        let asked = lab.android.asked();
        match way {
            "the tool" => lab.chain(tool.address, &[APP], true),
            "directly" => lab.chain(tool.address, &[OTHER], false),
            _ => lab.engine.tunnels(&TunnelSetting::default()),
        }
        assert_eq!(lab.sends(echo).await?, Told::Heard, "{way}");
        assert_eq!(lab.android.asked(), asked + 1, "{way}: asked for it");
        assert_eq!(lab.sends(echo).await?, Told::Heard, "{way}");
        assert_eq!(lab.android.asked(), asked + 1, "{way}: carried since");
    }
    Ok(())
}

/// The configuration of a refused app is set: its next datagram goes into that tunnel, whose flow stands by an answer Android
/// gave since the datagram came (ADR 0044, "A port an app lets go"), and the stream goes on there without another question.
#[tokio::test(flavor = "current_thread")]
async fn a_configuration_set_for_the_app_takes_its_next_datagram() -> Outcome {
    let lab = Lab::new()?;
    lab.android.set(PORT, Some(APP));
    let routes = |tunnels| TunnelSetting {
        tunnels,
        routes: HashMap::from([(APP, 1)]),
        ..TunnelSetting::default()
    };
    lab.engine.tunnels(&routes(Vec::new()));
    lab.refused_for(far(true), REASK * 2).await?;
    let asked = lab.android.asked();
    let records = lab.engine.counters()[UDP_FLOWS];
    lab.engine.tunnels(&routes(vec![configured(1)?]));
    let flows = || -> usize { lab.engine.tunnel_states().iter().map(|s| s.flows).sum() };
    let (mut pauses, mut last) = (0, Instant::now());
    for sent in 0..10 {
        pauses += usize::from(last.elapsed() >= REASK / 2);
        last = Instant::now();
        lab.sent(far(true)).await?;
        let until = Instant::now() + Duration::from_secs(10);
        while flows() == 0 {
            assert!(Instant::now() < until, "no flow in its tunnel");
            tokio::time::sleep(Duration::from_millis(5)).await;
        }
        assert_eq!(flows(), 1, "datagram {sent}");
        tokio::time::sleep(Duration::from_millis(20)).await;
    }
    let since = lab.android.asked() - asked;
    assert!((1..=1 + pauses).contains(&since), "{since}, {pauses}");
    assert_eq!(lab.engine.counters()[UDP_FLOWS], records + 1, "one record");
    let mut buffer = [0u8; 2_048];
    assert!(lab.tunnel.try_recv(&mut buffer).is_err(), "an error came");
    Ok(())
}

/// A tool with its UDP on that fails, one that stopped and one that answers and refuses UDP: a stream through it is refused
/// datagram by datagram, each with its own error and record, but Android is asked whose it is, and whose the tool's port is,
/// once each pause at most, not for each. Once the user sets the tool anew, it is used from the next datagram.
#[tokio::test(flavor = "current_thread")]
async fn a_tool_that_fails_is_tried_once_a_pause() -> Outcome {
    const PAUSES: u32 = 10;
    let echo = udp_echo().await?;
    let tool = proxy(Settings::default()).await?;
    let refusing = proxy(Settings {
        fail_with: Some(7),
        ..Settings::default()
    })
    .await?;
    for (which, at) in [
        ("stopped", SocketAddr::from(([127, 0, 0, 1], 9))),
        ("refusing UDP", refusing.address),
    ] {
        let lab = Lab::new()?;
        lab.android.set(PORT, Some(APP));
        lab.chain(at, &[APP], true);
        let (sent, pauses) = lab.refused_for(echo, REASK * PAUSES).await?;
        let asked = lab.android.asked();
        let of_the_tool = lab.android.of_the_tool.load(Ordering::Relaxed);
        println!("{which}: {asked} and {of_the_tool} questions for {sent}, {pauses} pauses");
        let most = PAUSES as usize + 1;
        assert!((2..=most).contains(&asked), "{which}: {asked}");
        assert_eq!(
            of_the_tool,
            if at.port() == 9 { 0 } else { asked },
            "{which}"
        );
        assert_eq!(lab.engine.counters()[UDP_FLOWS], sent, "{which}");
        lab.chain(tool.address, &[APP], true);
        assert_eq!(lab.sends(echo).await?, Told::Heard, "{which}: set anew");
        assert_eq!(lab.android.asked(), asked + 1, "{which}: asked for it");
    }
    Ok(())
}

/// A tool that stopped and listens again on its port by itself, which nothing tells the engine: the stream goes there within
/// about a pause, once Android was asked for it.
#[tokio::test(flavor = "current_thread")]
async fn a_tool_that_comes_back_is_used_within_a_pause() -> Outcome {
    let echo = udp_echo().await?;
    let tool = proxy(Settings::default()).await?;
    let port = TcpListener::bind("127.0.0.1:0").await?;
    let at = port.local_addr()?;
    drop(port);
    let lab = Lab::new()?;
    lab.android.set(PORT, Some(APP));
    lab.chain(at, &[APP], true);
    lab.refused_for(echo, REASK * 2).await?;
    let back = TcpListener::bind(at).await?;
    let since = Instant::now();
    tokio::spawn(async move {
        while let Ok((mut client, _)) = back.accept().await {
            tokio::spawn(async move {
                let mut tool = TcpStream::connect(tool.address).await?;
                tokio::io::copy_bidirectional(&mut client, &mut tool).await
            });
        }
    });
    let mut last = Duration::ZERO;
    loop {
        let (sent, asked) = (since.elapsed(), lab.android.asked());
        if lab.sends(echo).await? == Told::Heard {
            assert_eq!(lab.android.asked(), asked + 1, "asked for it");
            break;
        }
        last = sent;
        assert!(sent < REASK * 10, "still refused");
        tokio::time::sleep(Duration::from_millis(20)).await;
    }
    assert!(last < REASK * 2, "refused {last:?} after it was back");
    Ok(())
}

/// An app sent through the tool has another such app's stand-in (ADR 0038): what it sends there over UDP goes nowhere, each
/// datagram with its own error and record. The tool hears nothing of it, and Android is asked whose it is once a pause at
/// most. The stand-in the app is given for the same name itself is carried at once, by the same socket.
#[tokio::test(flavor = "current_thread")]
async fn a_stream_to_another_apps_stand_in_is_refused_and_asked_about_once_a_pause() -> Outcome {
    const PAUSES: u32 = 10;
    const OTHERS_PORT: u16 = PORT + 1;
    let echo = udp_echo().await?;
    let tool = proxy(Settings {
        names: HashMap::from([("clinic.example".into(), echo.ip())]),
        ..Settings::default()
    })
    .await?;
    let lab = Lab::new()?;
    lab.android.set(PORT, Some(APP));
    lab.android.set(OTHERS_PORT, Some(OTHER));
    lab.chain(tool.address, &[APP, OTHER], true);
    let others = SocketAddr::new(lab.looks_up(OTHERS_PORT).await?, echo.port());
    let before = lab.android.asked();
    let (sent, pauses) = lab.refused_for(others, REASK * PAUSES).await?;
    let asked = lab.android.asked() - before;
    println!("{asked} questions for {sent} datagrams, {pauses} pauses");
    assert!((2..=PAUSES as usize + 1).contains(&asked), "{asked}");
    assert_eq!(tool.commands(), [0u8; 0], "the tool was asked");
    let own = SocketAddr::new(lab.looks_up(PORT).await?, echo.port());
    assert_ne!(own, others);
    assert_eq!(lab.sends(own).await?, Told::Heard);
    assert_eq!(lab.sends(others).await?, Told::Refused);
    Ok(())
}

/// The port passed to another app, which goes nowhere, as the app before was given a way: nothing of the other app's leaves
/// by the answer kept about the one before, directly or into its tunnel.
#[tokio::test(flavor = "current_thread")]
async fn nothing_leaves_by_a_kept_answer() -> Outcome {
    let server = UdpSocket::bind("127.0.0.1:0").await?;
    let to = server.local_addr()?;
    let nobody = SocketAddr::from(([127, 0, 0, 1], 9));
    for tunnelled in [false, true] {
        let lab = Lab::new()?;
        lab.android.set(PORT, Some(APP));
        let routes = |tunnels| TunnelSetting {
            tunnels,
            routes: HashMap::from([(APP, 1), (OTHER, 2)]),
            ..TunnelSetting::default()
        };
        if tunnelled {
            lab.engine.tunnels(&routes(Vec::new()));
        } else {
            lab.chain(nobody, &[APP, OTHER], false);
        }
        lab.refused_for(to, REASK * 2).await?;
        lab.android.set(PORT, Some(OTHER));
        if tunnelled {
            lab.engine.tunnels(&routes(vec![configured(1)?]));
        } else {
            lab.chain(nobody, &[OTHER], false);
        }
        for _ in 0..3 {
            assert_eq!(lab.sends(to).await?, Told::Refused, "tunnel: {tunnelled}");
        }
        assert!(
            lab.engine
                .tunnel_states()
                .iter()
                .all(|state| state.flows == 0),
            "a flow in the app before's tunnel"
        );
        let mut buffer = [0u8; 64];
        assert!(server.try_recv_from(&mut buffer).is_err(), "it left");
    }
    Ok(())
}

/// The port passed to an app that has a way, with no pause between: it may be refused by the answer kept about the app
/// before, for at most thirty times the pause since Android was asked; after a pause it never is.
#[tokio::test(flavor = "current_thread")]
async fn a_kept_answer_ends_thirty_pauses_after_its_question() -> Outcome {
    let echo = udp_echo().await?;
    for pause in [false, true] {
        let lab = Lab::new()?;
        lab.android.set(PORT, Some(APP));
        lab.chain(SocketAddr::from(([127, 0, 0, 1], 9)), &[APP], false);
        lab.refused_for(echo, REASK * 2).await?;
        let question = *locked(&lab.android.asked).last().ok_or("a question")?;
        lab.android.set(PORT, Some(OTHER));
        if pause {
            tokio::time::sleep(REASK).await;
            assert_eq!(lab.sends(echo).await?, Told::Heard, "after a pause");
            continue;
        }
        let mut last = None;
        loop {
            // Before the engine has it, so that a busy machine moves nothing over the bound.
            let sent = question.elapsed();
            match lab.sends(echo).await? {
                Told::Heard => break,
                Told::Refused => last = Some(sent),
            }
            assert!(sent < 2 * WINDOW, "still refused");
            tokio::time::sleep(Duration::from_millis(20)).await;
        }
        assert!(last.is_some_and(|last| last < WINDOW), "{last:?}");
    }
    Ok(())
}

/// No answer that names no app is kept: a socket Android could not name for a moment goes its app's way with its next
/// datagram.
#[tokio::test(flavor = "current_thread")]
async fn an_app_android_names_again_goes_its_way_at_once() -> Outcome {
    let echo = udp_echo().await?;
    let tool = proxy(Settings::default()).await?;
    let lab = Lab::new()?;
    lab.chain(tool.address, &[APP], true);
    assert_eq!(lab.sends(echo).await?, Told::Refused, "it has no name");
    lab.android.set(PORT, Some(APP));
    assert_eq!(lab.sends(echo).await?, Told::Heard);
    Ok(())
}
