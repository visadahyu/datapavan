//! Chaining (W6) through the whole engine: a pair of datagram sockets stands in for the tunnel, the
//! small proxy of `common` for the user's tool. Chained apps' UDP goes through the tool's relay, the
//! other apps' directly; chained apps' lookups get stand-in addresses, and the name behind one goes to
//! the tool; other questions go to the resolver through the tool and come back with a time to live of
//! 0, sharing one kept connection, which is opened again when the resolver closes it; a stopped tool
//! gets the app an ICMP error and sends nothing directly. An app socket's datagrams to every
//! destination share one `UDP ASSOCIATE`, and each answer is matched to its destination by the
//! address its header gives, with the direct path's filtering (ADR 0044, decision 2).

mod common;

use common::{Headers, Settings, proxy, same_port, udp_echo, udp_echo_beside};
use datapavan_net::engine::{Addresses, Limits};
use datapavan_net::{Chain, ChainSetting, Config, Engine, Platform, dns, packet};
use std::collections::HashSet;
use std::io;
use std::net::{IpAddr, Ipv4Addr, SocketAddr};
use std::os::fd::{OwnedFd, RawFd};
use std::sync::Arc;
use std::time::Duration;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, UdpSocket, UnixDatagram};
use tokio::sync::{Barrier, oneshot};

type Outcome = Result<(), Box<dyn std::error::Error>>;

const TOOL: u32 = 10_200;
const CHAINED: u32 = 10_300;
const DIRECT: u32 = 10_400;
/// The app's ports inside the tunnel: the chained app's, then the direct app's.
const CHAINED_PORT: u16 = 40_000;
/// A port Android names no app for.
const NOBODYS_PORT: u16 = 41_999;
const DIRECT_PORT: u16 = 40_001;
/// The places of counters in `Engine::counters`.
const UDP_FLOWS: usize = 1;
const UDP_MAPPINGS: usize = 24;
const UDP_FILTERED: usize = 25;
const UDP_UNMATCHED: usize = 26;
const UDP_CAME_IN_CAPPED: usize = 27;
const UDP_RELAY_ELSEWHERE: usize = 28;
const UDP_AMBIGUOUS: usize = 29;
const UDP_LATE: usize = 30;
const UDP_EVICTED: usize = 32;
const UDP_IDENTIFIED: usize = 47;
const UDP_UNIDENTIFIED: usize = 48;

/// The ports the tests' tools listen on, as [`chain`] hands them to the engine.
static TOOL_PORTS: std::sync::Mutex<Vec<u16>> = std::sync::Mutex::new(Vec::new());

/// Whether Android names the tool as the owner of a connection whose own end is `local` (W9, the threat model's fixes,
/// C1): only the tool's listening end on the loopback, never the engine's end of the same connection, so that an
/// engine that asked the other way round would be refused here (the review's E10).
fn tool_end(local: SocketAddr) -> bool {
    local.ip().is_loopback()
        && TOOL_PORTS
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner)
            .contains(&local.port())
}

/// Android names the app by its port inside the tunnel.
struct ByPort;

impl Platform for ByPort {
    fn owner(&self, _: u8, local: SocketAddr, _: SocketAddr) -> Option<u32> {
        // The test proxy on the loopback is the tool's (W9, the threat model's fixes, C1).
        if tool_end(local) {
            return Some(TOOL);
        }
        match local.port() {
            CHAINED_PORT => Some(CHAINED),
            DIRECT_PORT => Some(DIRECT),
            _ => None,
        }
    }

    fn protect(&self, _: RawFd) -> bool {
        true
    }

    fn log(&self, _: &[u8]) {}
}

/// The engine on a datagram pair, with `chain` on, and the app's end of the pair.
fn engine(chain: Chain) -> io::Result<(Engine, UnixDatagram)> {
    engine_at(chain, Addresses::COMMON)
}

/// As [`engine`], with the tunnel's addresses `addresses`.
fn engine_at(chain: Chain, addresses: Addresses) -> io::Result<(Engine, UnixDatagram)> {
    started(chain, addresses, &Limits::default(), Arc::new(ByPort))
}

/// As [`engine`], with `limits`, and `platform` for Android.
fn engine_with(
    chain: Chain,
    limits: &Limits,
    platform: Arc<dyn Platform>,
) -> io::Result<(Engine, UnixDatagram)> {
    started(chain, Addresses::COMMON, limits, platform)
}

fn started(
    chain: Chain,
    addresses: Addresses,
    limits: &Limits,
    platform: Arc<dyn Platform>,
) -> io::Result<(Engine, UnixDatagram)> {
    let (engine_end, app_end) = std::os::unix::net::UnixDatagram::pair()?;
    engine_end.set_nonblocking(true)?;
    app_end.set_nonblocking(true)?;
    let engine = Engine::start(
        OwnedFd::from(engine_end),
        Config {
            limits: *limits,
            mtu: 1500,
            keep_flows: 64,
            addresses,
        },
        platform,
        None,
    )?;
    engine.chain(Some(chain));
    Ok((engine, UnixDatagram::from_std(app_end)?))
}

/// A new tunnel, a new pair, for an engine that goes on from `previous`, as the network part's Kotlin side sets
/// the tunnel up again: the engine before stops and hands over ([`Engine::hand_over`]), with no chain
/// set on the new one.
fn set_up_again(previous: Engine) -> io::Result<(Engine, UnixDatagram)> {
    set_up_again_with(previous, None)
}

/// As [`set_up_again`], with `setting`, the chain the network part set while no engine ran, as during the swap.
fn set_up_again_with(
    previous: Engine,
    setting: Option<ChainSetting>,
) -> io::Result<(Engine, UnixDatagram)> {
    let (engine_end, app_end) = std::os::unix::net::UnixDatagram::pair()?;
    engine_end.set_nonblocking(true)?;
    app_end.set_nonblocking(true)?;
    let engine = Engine::start_with(
        OwnedFd::from(engine_end),
        Config {
            limits: Limits::default(),
            mtu: 1500,
            keep_flows: 64,
            addresses: Addresses::COMMON,
        },
        Arc::new(ByPort),
        None,
        (Some(previous.hand_over()), setting),
    )?;
    Ok((engine, UnixDatagram::from_std(app_end)?))
}

fn chain(proxy: SocketAddr) -> Chain {
    TOOL_PORTS
        .lock()
        .unwrap_or_else(std::sync::PoisonError::into_inner)
        .push(proxy.port());
    Chain {
        proxy,
        credentials: None,
        tool: TOOL,
        apps: Some(HashSet::from([CHAINED])),
        udp: true,
        log_destinations: false,
    }
}

fn app(port: u16) -> SocketAddr {
    SocketAddr::from((Addresses::COMMON.tun4, port))
}

async fn send(tunnel: &UnixDatagram, from: SocketAddr, to: SocketAddr, payload: &[u8]) -> Outcome {
    let datagram = packet::udp(from, to, payload).ok_or("a datagram")?;
    tunnel.send(&datagram).await?;
    Ok(())
}

/// The next packet to the app: its source and payload, or `None` for anything but UDP (an ICMP error).
async fn receive(
    tunnel: &UnixDatagram,
) -> Result<Option<(SocketAddr, Vec<u8>)>, Box<dyn std::error::Error>> {
    let mut buffer = vec![0u8; 65_535];
    let n = tokio::time::timeout(Duration::from_secs(5), tunnel.recv(&mut buffer)).await??;
    let Ok(parsed) = packet::parse(&buffer[..n]) else {
        return Ok(None);
    };
    Ok(packet::udp_payload(&buffer[..n], &parsed).map(|p| (parsed.source, p.to_vec())))
}

fn query(name: &[u8], kind: u16) -> Vec<u8> {
    let mut q = vec![0x51, 0x52, 0x01, 0x00, 0, 1, 0, 0, 0, 0, 0, 0];
    q.extend_from_slice(name);
    q.extend_from_slice(&kind.to_be_bytes());
    q.extend_from_slice(&[0, 1]);
    q
}

#[tokio::test(flavor = "current_thread")]
async fn chained_udp_goes_through_the_tool_and_the_rest_directly() -> Outcome {
    let echo = udp_echo().await?;
    let tool = proxy(Settings::default()).await?;
    let (_engine, tunnel) = engine(chain(tool.address))?;

    send(&tunnel, app(CHAINED_PORT), echo, b"chained").await?;
    let answer = receive(&tunnel).await?.ok_or("a datagram")?;
    assert_eq!(answer, (echo, b"chained".to_vec()));
    assert_eq!(tool.commands(), [3], "one UDP ASSOCIATE");

    send(&tunnel, app(DIRECT_PORT), echo, b"direct").await?;
    let answer = receive(&tunnel).await?.ok_or("a datagram")?;
    assert_eq!(answer, (echo, b"direct".to_vec()));
    assert_eq!(tool.commands(), [3], "the direct app did not use the tool");
    Ok(())
}

/// Once Android is no longer asked whose a flow is (ADR 0066, decision 5), the network part hands the chain with `u32::MAX`
/// among its apps: a flow of no named app goes through the tool as a chained app's, its lookup gets a stand-in, and while the
/// tool does not answer, or carries no UDP, it gets an error and nothing of it leaves directly. Without that entry it goes
/// nowhere, as before.
#[tokio::test(flavor = "current_thread")]
async fn unnamed_flows_go_through_the_tool_or_nowhere() -> Outcome {
    let unnamed = |mut chain: Chain| {
        chain.apps = Some(HashSet::from([CHAINED, u32::MAX]));
        chain
    };
    let echo = udp_echo().await?;
    let mut settings = Settings::default();
    settings.names.insert("echo.test".into(), echo.ip());
    let tool = proxy(settings).await?;
    let (_engine, tunnel) = engine(unnamed(chain(tool.address)))?;
    send(&tunnel, app(NOBODYS_PORT), echo, b"nobody's").await?;
    let answer = receive(&tunnel).await?.ok_or("a datagram")?;
    assert_eq!(answer, (echo, b"nobody's".to_vec()));
    assert_eq!(tool.commands(), [3], "through the tool");
    let dns = SocketAddr::from((Addresses::COMMON.dns4, 53));
    let asked = query(b"\x04echo\x04test\x00", 1);
    send(&tunnel, app(NOBODYS_PORT), dns, &asked).await?;
    let (_, answer) = receive(&tunnel).await?.ok_or("an answer")?;
    let read = dns::response(&answer).ok_or("a response")?;
    assert!(
        matches!(read.addresses[..], [(ip, 0)] if datapavan_net::standins::is_stand_in(ip)),
        "not one stand-in: {:?}",
        read.addresses
    );

    let nothing_more = async |tunnel: &UnixDatagram| {
        let mut buffer = [0u8; 2048];
        tokio::time::timeout(Duration::from_millis(500), tunnel.recv(&mut buffer))
            .await
            .is_err()
    };
    // A tool that stopped, one that carries no UDP, and a chain that does not take them.
    let held = tokio::net::TcpSocket::new_v4()?;
    held.bind(SocketAddr::from((Ipv4Addr::LOCALHOST, 0)))?;
    let mut without_udp = unnamed(chain(tool.address));
    without_udp.udp = false;
    for (chain, why) in [
        (unnamed(chain(held.local_addr()?)), "the tool stopped"),
        (without_udp, "the tool carries no UDP"),
        (chain(tool.address), "not handed to the tool"),
    ] {
        let (_engine, tunnel) = engine(chain)?;
        send(&tunnel, app(NOBODYS_PORT), echo, b"waits").await?;
        assert_eq!(
            receive(&tunnel).await?,
            None,
            "{why}: an ICMP error, no echo"
        );
        assert!(nothing_more(&tunnel).await, "{why}: nothing directly");
    }
    Ok(())
}

#[tokio::test(flavor = "current_thread")]
async fn a_chained_lookup_gets_a_stand_in_whose_name_goes_to_the_tool() -> Outcome {
    let echo = udp_echo().await?;
    let mut settings = Settings::default();
    settings.names.insert("echo.test".into(), echo.ip());
    let tool = proxy(settings).await?;
    let (_engine, tunnel) = engine(chain(tool.address))?;

    let dns = SocketAddr::from((Addresses::COMMON.dns4, 53));
    send(
        &tunnel,
        app(CHAINED_PORT),
        dns,
        &query(b"\x04echo\x04test\x00", 1),
    )
    .await?;
    let (from, answer) = receive(&tunnel).await?.ok_or("an answer")?;
    assert_eq!(from, dns);
    let read = dns::response(&answer).ok_or("a response")?;
    let [(IpAddr::V4(stand_in), 0)] = read.addresses[..] else {
        return Err(format!(
            "not one stand-in with a time to live of 0: {:?}",
            read.addresses
        )
        .into());
    };
    assert!(datapavan_net::standins::is_stand_in(stand_in.into()));

    send(
        &tunnel,
        app(CHAINED_PORT),
        SocketAddr::from((stand_in, echo.port())),
        b"by name",
    )
    .await?;
    let (from, payload) = receive(&tunnel).await?.ok_or("a datagram")?;
    assert_eq!(
        (from, payload.as_slice()),
        (SocketAddr::from((stand_in, echo.port())), &b"by name"[..])
    );
    assert_eq!(tool.commands(), [3]);

    // The direct app cannot use a stand-in.
    send(
        &tunnel,
        app(DIRECT_PORT),
        SocketAddr::from((stand_in, echo.port())),
        b"no",
    )
    .await?;
    assert_eq!(receive(&tunnel).await?, None, "an ICMP error");
    Ok(())
}

/// Two apps sent through the tool, end to end: the name one looked up is no other's. The other's reverse lookup of its
/// stand-in is answered as that of one never given, and its datagram there is refused and asks the tool for nothing; when it
/// looks the name up itself, it gets a stand-in of its own, which tells it nothing of the first, its name and its server's
/// answer.
#[tokio::test(flavor = "current_thread")]
async fn a_name_one_chained_app_looked_up_is_not_told_to_another() -> Outcome {
    const PRYING_PORT: u16 = 50_100;
    let echo = udp_echo().await?;
    let mut settings = Settings::default();
    settings.names.insert("echo.test".into(), echo.ip());
    let tool = proxy(settings).await?;
    let owners = Arc::new(Owners::default());
    owners.set(CHAINED_PORT, Some(CHAINED));
    owners.set(PRYING_PORT, Some(CHAINED + 1));
    let mut both = chain(tool.address);
    both.apps = Some(HashSet::from([CHAINED, CHAINED + 1]));
    let (engine, tunnel) = engine_with(both, &Limits::default(), owners)?;
    let given = stand_in(&tunnel, b"\x04echo\x04test\x00").await?;
    let at = SocketAddr::from((given, echo.port()));

    let dns = SocketAddr::from((Addresses::COMMON.dns4, 53));
    let answered =
        async |port: u16, address: Ipv4Addr| -> Result<Vec<u8>, Box<dyn std::error::Error>> {
            let mut name = Vec::new();
            for octet in address.octets().iter().rev() {
                let label = octet.to_string();
                name.push(u8::try_from(label.len())?);
                name.extend_from_slice(label.as_bytes());
            }
            name.extend_from_slice(b"\x07in-addr\x04arpa\x00");
            let asked = query(&name, 12);
            send(&tunnel, app(port), dns, &asked).await?;
            let (_, answer) = receive(&tunnel).await?.ok_or("an answer")?;
            // The code and the counts, then the records after the question.
            Ok([&answer[2..12], &answer[asked.len()..]].concat())
        };
    let name = b"\x04echo\x04test\x00";
    assert!(answered(CHAINED_PORT, given).await?.ends_with(name));
    let never = answered(PRYING_PORT, Ipv4Addr::new(198, 18, 0, 0)).await?;
    assert_eq!(answered(PRYING_PORT, given).await?, never);

    send(&tunnel, app(PRYING_PORT), at, b"whose?").await?;
    assert_eq!(receive(&tunnel).await?, None, "an ICMP error");
    assert_eq!(tool.commands(), [], "nothing asked of the tool");

    let asked = query(name, 1);
    send(&tunnel, app(PRYING_PORT), dns, &asked).await?;
    let (_, answer) = receive(&tunnel).await?.ok_or("an answer")?;
    let read = dns::response(&answer).ok_or("a response")?;
    let [(IpAddr::V4(own), 0)] = read.addresses[..] else {
        return Err(format!("not one stand-in: {:?}", read.addresses).into());
    };
    assert_ne!(own, given);
    assert!(answered(PRYING_PORT, own).await?.ends_with(name));
    assert_eq!(
        answered(PRYING_PORT, given).await?,
        never,
        "still another's"
    );
    let at = SocketAddr::from((own, echo.port()));
    send(&tunnel, app(PRYING_PORT), at, b"its own").await?;
    let echoed = receive(&tunnel).await?.ok_or("a datagram")?;
    assert_eq!(echoed, (at, b"its own".to_vec()));
    let refused = datapavan_net::engine::STAND_INS_ANOTHERS;
    assert_eq!(engine.counters()[refused..=refused + 1], [1, 0]);
    Ok(())
}

/// With the spare addresses (ADR 0041), the tunnel's DNS server is the spare one: a chained app's lookup
/// to it gets its stand-in, answered from that address.
#[tokio::test(flavor = "current_thread")]
async fn the_spare_addresses_carry_the_tunnels_lookups() -> Outcome {
    let tool = proxy(Settings::default()).await?;
    let (_engine, tunnel) = engine_at(chain(tool.address), Addresses::SPARE)?;
    let dns = SocketAddr::from((Addresses::SPARE.dns4, 53));
    let from_app = SocketAddr::from((Addresses::SPARE.tun4, CHAINED_PORT));
    send(&tunnel, from_app, dns, &query(b"\x04echo\x04test\x00", 1)).await?;
    let (from, answer) = receive(&tunnel).await?.ok_or("an answer")?;
    assert_eq!(from, dns);
    let read = dns::response(&answer).ok_or("a response")?;
    assert!(
        matches!(read.addresses[..], [(IpAddr::V4(_), 0)]),
        "not one stand-in: {:?}",
        read.addresses
    );
    Ok(())
}

#[tokio::test(flavor = "current_thread")]
async fn other_questions_go_to_the_resolver_through_the_tool() -> Outcome {
    // A resolver here, reached when the tool is asked for Quad9.
    let resolver = TcpListener::bind("127.0.0.1:0").await?;
    let resolver_address = resolver.local_addr()?;
    let asked = Arc::new(std::sync::atomic::AtomicUsize::new(0));
    let counted = Arc::clone(&asked);
    tokio::spawn(async move {
        while let Ok((mut stream, _)) = resolver.accept().await {
            counted.fetch_add(1, std::sync::atomic::Ordering::Relaxed);
            let mut length = [0u8; 2];
            if stream.read_exact(&mut length).await.is_err() {
                continue;
            }
            let mut question = vec![0u8; usize::from(u16::from_be_bytes(length))];
            if stream.read_exact(&mut question).await.is_err() {
                continue;
            }
            // The question's ID and question, one TXT record of 300 s.
            let mut answer = question[..2].to_vec();
            answer.extend_from_slice(&[0x81, 0x80, 0, 1, 0, 1, 0, 0, 0, 0]);
            answer.extend_from_slice(&question[12..]);
            answer.extend_from_slice(&[0xc0, 12, 0, 16, 0, 1, 0, 0, 1, 44, 0, 6, 5]);
            answer.extend_from_slice(b"hello");
            let mut framed = u16::try_from(answer.len())
                .unwrap_or(0)
                .to_be_bytes()
                .to_vec();
            framed.extend_from_slice(&answer);
            let _ = stream.write_all(&framed).await;
        }
    });
    let mut settings = Settings::default();
    settings
        .remap
        .insert(SocketAddr::from(([9, 9, 9, 10], 53)), resolver_address);
    let tool = proxy(settings).await?;
    let (_engine, tunnel) = engine(chain(tool.address))?;

    let dns = SocketAddr::from((Addresses::COMMON.dns4, 53));
    send(
        &tunnel,
        app(CHAINED_PORT),
        dns,
        &query(b"\x07example\x03com\x00", 16),
    )
    .await?;
    let (_, answer) = receive(&tunnel).await?.ok_or("an answer")?;
    assert_eq!(answer[..4], [0x51, 0x52, 0x81, 0x80]);
    assert_eq!(answer[6..8], [0, 1], "one record");
    assert!(answer.ends_with(&[
        0, 16, 0, 1, 0, 0, 0, 0, 0, 6, 5, b'h', b'e', b'l', b'l', b'o'
    ]));
    assert_eq!(tool.commands(), [1], "one CONNECT, to the resolver");
    // Asked again within the record's 300 s, from another port: the network part answers from what it kept.
    send(
        &tunnel,
        app(CHAINED_PORT),
        dns,
        &query(b"\x07example\x03com\x00", 16),
    )
    .await?;
    let (_, again) = receive(&tunnel).await?.ok_or("an answer")?;
    assert_eq!(
        again, answer,
        "the same answer, again with a time to live of 0"
    );
    assert_eq!(
        asked.load(std::sync::atomic::Ordering::Relaxed),
        1,
        "the resolver was asked once"
    );
    assert_eq!(tool.commands(), [1]);
    Ok(())
}

/// The next DNS message on a DNS over TCP connection.
async fn read_message(stream: &mut tokio::net::TcpStream) -> io::Result<Vec<u8>> {
    let mut length = [0u8; 2];
    stream.read_exact(&mut length).await?;
    let mut message = vec![0u8; usize::from(u16::from_be_bytes(length))];
    stream.read_exact(&mut message).await?;
    Ok(message)
}

/// The answer to a TXT question of one label and a domain: one record holding that label, framed.
fn txt_answer(question: &[u8]) -> Vec<u8> {
    let label = usize::from(question[12]);
    let mut answer = question[..2].to_vec();
    answer.extend_from_slice(&[0x81, 0x80, 0, 1, 0, 1, 0, 0, 0, 0]);
    answer.extend_from_slice(&question[12..]);
    let size = |n: usize| u8::try_from(n).unwrap_or(0);
    answer.extend_from_slice(&[0xc0, 12, 0, 16, 0, 1, 0, 0, 1, 44, 0, size(label + 1)]);
    answer.push(size(label));
    answer.extend_from_slice(&question[13..13 + label]);
    let mut framed = u16::try_from(answer.len())
        .unwrap_or(0)
        .to_be_bytes()
        .to_vec();
    framed.extend_from_slice(&answer);
    framed
}

#[tokio::test(flavor = "current_thread")]
async fn questions_share_one_kept_connection_to_the_resolver() -> Outcome {
    // A resolver here that holds the first two questions on a connection and answers them in reverse
    // order, then answers each as it comes; it counts its connections and notes the IDs it is asked
    // under.
    let resolver = TcpListener::bind("127.0.0.1:0").await?;
    let resolver_address = resolver.local_addr()?;
    let connections = Arc::new(std::sync::atomic::AtomicUsize::new(0));
    let ids = Arc::new(std::sync::Mutex::new(Vec::<u16>::new()));
    let (counted, noted) = (Arc::clone(&connections), Arc::clone(&ids));
    tokio::spawn(async move {
        while let Ok((mut stream, _)) = resolver.accept().await {
            counted.fetch_add(1, std::sync::atomic::Ordering::Relaxed);
            let noted = Arc::clone(&noted);
            tokio::spawn(async move {
                let mut held = Vec::new();
                let mut answered = 0;
                while let Ok(question) = read_message(&mut stream).await {
                    noted
                        .lock()
                        .unwrap_or_else(std::sync::PoisonError::into_inner)
                        .push(u16::from_be_bytes([question[0], question[1]]));
                    held.push(question);
                    if answered == 0 && held.len() < 2 {
                        continue;
                    }
                    for question in held.drain(..).rev() {
                        answered += 1;
                        if stream.write_all(&txt_answer(&question)).await.is_err() {
                            return;
                        }
                    }
                }
            });
        }
    });
    let mut settings = Settings::default();
    settings
        .remap
        .insert(SocketAddr::from(([9, 9, 9, 10], 53)), resolver_address);
    let tool = proxy(settings).await?;
    let (_engine, tunnel) = engine(chain(tool.address))?;
    let dns = SocketAddr::from((Addresses::COMMON.dns4, 53));

    // Two questions at once, under the same ID, as two apps may ask.
    send(
        &tunnel,
        app(CHAINED_PORT),
        dns,
        &query(b"\x01a\x04test\x00", 16),
    )
    .await?;
    send(
        &tunnel,
        app(CHAINED_PORT),
        dns,
        &query(b"\x01b\x04test\x00", 16),
    )
    .await?;
    let mut answers = Vec::new();
    for _ in 0..2 {
        let (_, answer) = receive(&tunnel).await?.ok_or("an answer")?;
        answers.push(answer);
    }
    answers.sort_by_key(|answer| answer[13]);
    for (answer, label) in answers.iter().zip(*b"ab") {
        assert_eq!(answer[..4], [0x51, 0x52, 0x81, 0x80], "the app's own ID");
        assert_eq!(answer[13], label, "the answer to its own question");
        assert!(answer.ends_with(&[1, label]), "its own record");
    }
    // A third question, after the first two were answered: the same connection.
    send(
        &tunnel,
        app(CHAINED_PORT),
        dns,
        &query(b"\x01c\x04test\x00", 16),
    )
    .await?;
    let (_, third) = receive(&tunnel).await?.ok_or("an answer")?;
    assert!(third.ends_with(&[1, b'c']));
    assert_eq!(tool.commands(), [1], "one CONNECT, to the resolver");
    assert_eq!(
        connections.load(std::sync::atomic::Ordering::Relaxed),
        1,
        "one connection for the three questions"
    );
    let ids = ids
        .lock()
        .unwrap_or_else(std::sync::PoisonError::into_inner)
        .clone();
    assert_eq!(ids.len(), 3);
    assert!(
        ids[0] != ids[1] && !ids.contains(&0x5152),
        "each question under an ID of the connection's own: {ids:?}"
    );
    Ok(())
}

#[tokio::test(flavor = "current_thread")]
async fn a_connection_the_resolver_closed_is_opened_again() -> Outcome {
    // A resolver here that answers one question on each connection and closes it.
    let resolver = TcpListener::bind("127.0.0.1:0").await?;
    let resolver_address = resolver.local_addr()?;
    tokio::spawn(async move {
        while let Ok((mut stream, _)) = resolver.accept().await {
            if let Ok(question) = read_message(&mut stream).await {
                let _ = stream.write_all(&txt_answer(&question)).await;
            }
        }
    });
    let mut settings = Settings::default();
    settings
        .remap
        .insert(SocketAddr::from(([9, 9, 9, 10], 53)), resolver_address);
    let tool = proxy(settings).await?;
    let (_engine, tunnel) = engine(chain(tool.address))?;
    let dns = SocketAddr::from((Addresses::COMMON.dns4, 53));
    for (name, label) in [
        (&b"\x01a\x04test\x00"[..], b'a'),
        (b"\x01b\x04test\x00", b'b'),
    ] {
        send(&tunnel, app(CHAINED_PORT), dns, &query(name, 16)).await?;
        let (_, answer) = receive(&tunnel).await?.ok_or("an answer")?;
        assert_eq!(answer[3] & 0x0f, 0, "an answer, not a failure");
        assert!(answer.ends_with(&[1, label]));
    }
    assert_eq!(tool.commands(), [1, 1], "a new connection for the second");
    Ok(())
}

#[tokio::test(flavor = "current_thread")]
async fn a_stopped_tool_gets_the_app_an_error_and_sends_nothing_directly() -> Outcome {
    let echo = udp_echo().await?;
    // A port nobody listens on: the tool stopped. It stays bound, so that another test's proxy, in the
    // same process, cannot take it meanwhile.
    let held = tokio::net::TcpSocket::new_v4()?;
    held.bind(SocketAddr::from((Ipv4Addr::LOCALHOST, 0)))?;
    let stopped = held.local_addr()?;
    let (_engine, tunnel) = engine(chain(stopped))?;
    send(&tunnel, app(CHAINED_PORT), echo, b"waits").await?;
    assert_eq!(receive(&tunnel).await?, None, "an ICMP error, no echo");
    // Had the datagram gone directly, the echo would come now.
    let mut buffer = [0u8; 2048];
    let later = tokio::time::timeout(Duration::from_millis(500), tunnel.recv(&mut buffer)).await;
    assert!(later.is_err(), "nothing more reaches the app");
    Ok(())
}

/// The stand-in a chained app's lookup of `name` (in DNS's form) gets.
async fn stand_in(
    tunnel: &UnixDatagram,
    name: &[u8],
) -> Result<Ipv4Addr, Box<dyn std::error::Error>> {
    let dns = SocketAddr::from((Addresses::COMMON.dns4, 53));
    send(tunnel, app(CHAINED_PORT), dns, &query(name, 1)).await?;
    let (_, answer) = receive(tunnel).await?.ok_or("an answer")?;
    let read = dns::response(&answer).ok_or("a response")?;
    match read.addresses[..] {
        [(IpAddr::V4(stand_in), 0)] => Ok(stand_in),
        _ => Err(format!("not one stand-in: {:?}", read.addresses).into()),
    }
}

/// ADR 0044, unit 12 (re-review, major 1): a stand-in a chained app was given before the tunnel was
/// set up again still names its name after: the engine hands the next its stand-ins with its chain, so
/// the app's datagram to it goes through the tool by that name, from the new engine's first packet.
#[tokio::test(flavor = "current_thread")]
async fn a_stand_in_keeps_its_name_when_the_tunnel_is_set_up_again() -> Outcome {
    let echo = udp_echo().await?;
    let mut settings = Settings::default();
    settings.names.insert("echo.test".into(), echo.ip());
    let tool = proxy(settings).await?;
    let (first, tunnel) = engine(chain(tool.address))?;
    let stand_in = stand_in(&tunnel, b"\x04echo\x04test\x00").await?;
    let (_second, tunnel) = set_up_again(first)?;
    echoed(
        &tunnel,
        SocketAddr::from((stand_in, echo.port())),
        b"by name",
    )
    .await?;
    assert_eq!(tool.commands(), [3], "one association, on the new tunnel");
    Ok(())
}

/// ADR 0044, unit 12 (fourth check, minor 1): a chain the network part set while no engine ran, as when one lands
/// during the swap, is the new engine's, over the older one the engine before handed over: the chained
/// app's first datagram goes to the new tool's proxy, and the old one sees nothing more.
#[tokio::test(flavor = "current_thread")]
async fn a_chain_set_during_the_swap_is_the_new_engines() -> Outcome {
    let echo = udp_echo().await?;
    let old_tool = proxy(Settings::default()).await?;
    let new_tool = proxy(Settings::default()).await?;
    let (first, tunnel) = engine(chain(old_tool.address))?;
    echoed(&tunnel, echo, b"before").await?;
    assert_eq!(old_tool.commands(), [3]);
    let setting = ChainSetting {
        chain: Some(chain(new_tool.address)),
        uncached_answers: true,
        tunnels: datapavan_net::TunnelSetting::default(),
        dns: None,
        proxies: datapavan_net::ProxySetting::default(),
        blocking: datapavan_net::BlockSetting::default(),
        beneath: None,
        cut: datapavan_net::CutSetting::default(),
    };
    let (_second, tunnel) = set_up_again_with(first, Some(setting))?;
    echoed(&tunnel, echo, b"after").await?;
    assert_eq!(new_tool.commands(), [3], "not through the tool set last");
    assert_eq!(old_tool.commands(), [3]);
    Ok(())
}

/// The chained app sends `said` to `to`, and its echo comes back from there.
async fn echoed(tunnel: &UnixDatagram, to: SocketAddr, said: &[u8]) -> Outcome {
    send(tunnel, app(CHAINED_PORT), to, said).await?;
    let answer = receive(tunnel).await?.ok_or("a datagram")?;
    assert_eq!(answer, (to, said.to_vec()));
    Ok(())
}

/// ADR 0044, decision 2: one app socket's datagrams to two destinations go over one `UDP ASSOCIATE`,
/// each with a header that names its own, and each answer comes back from its own destination.
#[tokio::test(flavor = "current_thread")]
async fn one_app_socket_reaches_two_destinations_over_one_association() -> Outcome {
    let (first, second) = (udp_echo().await?, udp_echo().await?);
    let tool = proxy(Settings::default()).await?;
    let (engine, tunnel) = engine(chain(tool.address))?;
    echoed(&tunnel, first, b"to the first").await?;
    echoed(&tunnel, second, b"to the second").await?;
    echoed(&tunnel, first, b"to the first again").await?;
    assert_eq!(tool.commands(), [3], "one UDP ASSOCIATE");
    let counters = engine.counters();
    assert_eq!(
        (counters[UDP_MAPPINGS], counters[UDP_FLOWS]),
        (1, 2),
        "one mapping, two flows"
    );
    Ok(())
}

/// Address-dependent filtering through the tool: an answer whose header names an address the app never
/// sent to is dropped and counted, not given to the app as if from its destination.
#[tokio::test(flavor = "current_thread")]
async fn an_answer_from_an_address_the_app_never_sent_to_is_dropped() -> Outcome {
    let server = UdpSocket::bind("127.0.0.1:0").await?;
    let stranger = UdpSocket::bind("127.0.0.2:0").await?;
    let at = server.local_addr()?;
    tokio::spawn(async move {
        let mut buffer = [0u8; 64];
        if let Ok((_, relay)) = server.recv_from(&mut buffer).await {
            // To the tool's relay, which names each sender in its header.
            let _ = stranger.send_to(b"from a stranger", relay).await;
            tokio::time::sleep(Duration::from_millis(100)).await;
            let _ = server.send_to(b"from the server", relay).await;
        }
    });
    let tool = proxy(Settings::default()).await?;
    let (engine, tunnel) = engine(chain(tool.address))?;
    send(&tunnel, app(CHAINED_PORT), at, b"hello").await?;
    // Sent first: had it got through, the app would read it first.
    let answer = receive(&tunnel).await?.ok_or("a datagram")?;
    assert_eq!(answer, (at, b"from the server".to_vec()));
    assert_eq!(engine.counters()[UDP_FILTERED], 1);
    Ok(())
}

/// An answer from another port of an address the app sent to opens a flow of its own, that came in,
/// from that port; what the app sends back goes there over the same association.
#[tokio::test(flavor = "current_thread")]
async fn another_port_of_a_destination_opens_a_flow_that_came_in() -> Outcome {
    let server = UdpSocket::bind("127.0.0.1:0").await?;
    let other_port = UdpSocket::bind("127.0.0.1:0").await?;
    let (at, other) = (server.local_addr()?, other_port.local_addr()?);
    let (tell, heard) = oneshot::channel();
    tokio::spawn(async move {
        let mut buffer = [0u8; 64];
        if let Ok((_, relay)) = server.recv_from(&mut buffer).await {
            let _ = other_port.send_to(b"from another port", relay).await;
            if let Ok((n, _)) = other_port.recv_from(&mut buffer).await {
                let _ = tell.send(buffer[..n].to_vec());
            }
        }
    });
    let tool = proxy(Settings::default()).await?;
    let (engine, tunnel) = engine(chain(tool.address))?;
    send(&tunnel, app(CHAINED_PORT), at, b"hello").await?;
    let answer = receive(&tunnel).await?.ok_or("a datagram")?;
    assert_eq!(answer, (other, b"from another port".to_vec()));
    send(&tunnel, app(CHAINED_PORT), other, b"back").await?;
    let back = tokio::time::timeout(Duration::from_secs(5), heard).await??;
    assert_eq!(back, b"back");
    assert_eq!(tool.commands(), [3], "one UDP ASSOCIATE");
    let destinations: Vec<_> = engine
        .flows()
        .iter()
        .filter(|flow| flow.protocol == packet::UDP)
        .map(|flow| flow.destination)
        .collect();
    assert_eq!(destinations, [at, other], "the port that came in is a flow");
    assert_eq!(engine.counters()[UDP_FILTERED], 0);
    Ok(())
}

/// ADR 0044, decision 2: the tool resolves a stand-in's name itself, so its relay answers from the real
/// address. The answer reaches the app from the stand-in, which is bound to that address, and the same
/// socket's datagrams to an address share its association.
#[tokio::test(flavor = "current_thread")]
async fn a_stand_in_gets_the_answer_from_the_real_address() -> Outcome {
    let (named, by_address) = (udp_echo().await?, udp_echo().await?);
    let mut settings = Settings::default();
    settings.names.insert("echo.test".into(), named.ip());
    let tool = proxy(settings).await?;
    let (engine, tunnel) = engine(chain(tool.address))?;
    let stand_in = SocketAddr::from((
        stand_in(&tunnel, b"\x04echo\x04test\x00").await?,
        named.port(),
    ));
    echoed(&tunnel, stand_in, b"by name").await?;
    echoed(&tunnel, by_address, b"by address").await?;
    echoed(&tunnel, stand_in, b"by name again").await?;
    assert_eq!(tool.commands(), [3], "one UDP ASSOCIATE");
    let counters = engine.counters();
    assert_eq!(
        [
            counters[UDP_MAPPINGS],
            counters[UDP_FILTERED],
            counters[UDP_UNMATCHED]
        ],
        [1, 0, 0]
    );
    Ok(())
}

/// Two servers on one port, at 127.0.0.1 and 127.0.0.2, each echoing every datagram, the first only
/// once both were asked, so that both stand-ins wait when the first answers come.
async fn two_echoes_on_one_port() -> io::Result<u16> {
    let (first, second) = same_port().await?;
    let port = first.local_addr()?.port();
    let both = Arc::new(Barrier::new(2));
    for server in [first, second] {
        let both = Arc::clone(&both);
        tokio::spawn(async move {
            let mut buffer = [0u8; 64];
            let mut waited = false;
            while let Ok((n, relay)) = server.recv_from(&mut buffer).await {
                if !std::mem::replace(&mut waited, true) {
                    both.wait().await;
                }
                let _ = server.send_to(&buffer[..n], relay).await;
            }
        });
    }
    Ok(port)
}

/// The tool's settings for two names, `a.test` and `b.test`, reaching the two servers on `port` of
/// [`two_echoes_on_one_port`]: by their own addresses, or in IPv6, by addresses the relay remaps to them
/// and names the answers by.
fn two_names(port: u16, ipv6: bool) -> Settings {
    let mut settings = Settings::default();
    for (name, here, far) in [
        ("a.test", Ipv4Addr::LOCALHOST, "2001:db8::a"),
        ("b.test", Ipv4Addr::new(127, 0, 0, 2), "2001:db8::b"),
    ] {
        if ipv6 {
            let far: IpAddr = far.parse().unwrap_or(IpAddr::V4(Ipv4Addr::UNSPECIFIED));
            settings.names.insert(name.into(), far);
            settings
                .remap
                .insert(SocketAddr::new(far, port), SocketAddr::from((here, port)));
        } else {
            settings.names.insert(name.into(), IpAddr::V4(here));
        }
    }
    settings
}

/// What reaches the app until it has `count` datagrams, in whatever order they came.
async fn received(
    tunnel: &UnixDatagram,
    count: usize,
) -> Result<HashSet<(SocketAddr, Vec<u8>)>, Box<dyn std::error::Error>> {
    let mut seen = HashSet::new();
    while seen.len() < count {
        seen.insert(receive(tunnel).await?.ok_or("a datagram")?);
    }
    Ok(seen)
}

const OWN_RELAYS: usize = 49;
const OWN_REFUSED: usize = 50;

/// ADR 0044, unit 9b: two stand-ins without identifiers on one port at once. The second's datagram
/// would share the port the first waits on, where the address alone could not tell their answers
/// apart, so it leaves by a `UDP ASSOCIATE` of its own: the tool sees a second one, and each stand-in
/// gets its own answer, from addresses the tool reached in IPv4 and in IPv6. Silent for `udp_idle`
/// while the first goes on, the second's flow ends, and its association with it. Before unit 9b both
/// answers were dropped.
#[tokio::test(flavor = "current_thread")]
async fn a_stand_in_without_identifiers_beside_a_waiting_one_gets_an_association_of_its_own()
-> Outcome {
    for ipv6 in [false, true] {
        let port = two_echoes_on_one_port().await?;
        let tool = proxy(two_names(port, ipv6)).await?;
        let limits = Limits {
            udp_idle: Duration::from_secs(1),
            ..Limits::default()
        };
        let (engine, tunnel) = engine_with(chain(tool.address), &limits, Arc::new(ByPort))?;
        let a = SocketAddr::from((stand_in(&tunnel, b"\x01a\x04test\x00").await?, port));
        let b = SocketAddr::from((stand_in(&tunnel, b"\x01b\x04test\x00").await?, port));
        // The second only once the first waits: both would otherwise wait for the mapping, and either
        // could be the first to leave by it.
        send(&tunnel, app(CHAINED_PORT), a, b"to a").await?;
        until_a_flow_to(&engine, a).await?;
        send(&tunnel, app(CHAINED_PORT), b, b"to b").await?;
        let both = HashSet::from([(a, b"to a".to_vec()), (b, b"to b".to_vec())]);
        assert_eq!(received(&tunnel, 2).await?, both, "IPv6: {ipv6}");
        assert_eq!(tool.commands(), [3, 3], "a second association");
        let counters = engine.counters();
        assert_eq!(
            (
                counters[OWN_RELAYS],
                counters[OWN_REFUSED],
                counters[UDP_UNMATCHED]
            ),
            (1, 0, 0)
        );
        // The first goes on; the second, silent, ends with its association.
        let until = std::time::Instant::now() + Duration::from_secs(4);
        while tool.open_relays() > 1 {
            if std::time::Instant::now() > until {
                return Err(format!(
                    "the second association is still open: {}",
                    tool.open_relays()
                )
                .into());
            }
            echoed(&tunnel, a, b"a goes on").await?;
            tokio::time::sleep(Duration::from_millis(200)).await;
        }
        echoed(&tunnel, a, b"a still").await?;
        assert_eq!(tool.open_relays(), 1);
    }
    Ok(())
}

/// A stand-in whose datagram carries an identifier, beside one without that waits on its port, gets
/// an association of its own too; two that carry identifiers share the mapping's. The scripted relay
/// sees each association's datagrams from its own address at the network part.
#[tokio::test(flavor = "current_thread")]
async fn only_a_stand_in_beside_one_without_identifiers_gets_an_association_of_its_own() -> Outcome
{
    let ((stun_a, a_answer), (stun_b, b_answer)) = (binding(0xa1), binding(0xb2));
    for (first, second, own) in [
        (&b"plain"[..], &stun_b[..], true),
        (&stun_a[..], &stun_b[..], false),
    ] {
        let (stand_ins, engine_ats, (engine, tunnel, relay, _, _script)) = asked_through(
            &[
                (b"\x01a\x04test\x00", first),
                (b"\x01b\x04test\x00", second),
            ],
            3_478,
        )
        .await?;
        assert_eq!(
            engine_ats[0] != engine_ats[1],
            own,
            "an association of its own: {own}"
        );
        let (far_a, far_b) = far_pairs(3_478)[0];
        let a_says = if own {
            b"plain answer".to_vec()
        } else {
            a_answer.clone()
        };
        relay
            .send_to(&relayed(header_by_address(far_b), &b_answer), engine_ats[1])
            .await?;
        relay
            .send_to(&relayed(header_by_address(far_a), &a_says), engine_ats[0])
            .await?;
        let both = HashSet::from([(stand_ins[0], a_says), (stand_ins[1], b_answer.clone())]);
        assert_eq!(received(&tunnel, 2).await?, both);
        assert_eq!(engine.counters()[OWN_RELAYS], u64::from(own));
    }
    Ok(())
}

/// The caps on associations of a stand-in's own: an app's share, `Limits::udp_own_share` (8, a quarter of
/// the engine's), and `Limits::udp_own_relays` for the engine (fix round 6: a cap of 8 for each mapping
/// went, the share reaching it first). A stand-in without identifiers beyond either waits beside the first
/// on the mapping's association, under unit 9's floor: an answer there from an address the app never saw is
/// dropped and counted, as either's, while those on the associations opened reach their own stand-ins.
#[tokio::test(flavor = "current_thread")]
async fn beyond_the_caps_a_stand_in_waits_beside_the_other_under_the_floor() -> Outcome {
    for (cap, share, names) in [(32, 8, 10usize), (1, 8, 3), (32, 2, 4)] {
        let (proxy, relay, mut script) = scripted().await?;
        let limits = Limits {
            udp_own_relays: cap,
            udp_own_share: share,
            ..Limits::default()
        };
        let (engine, tunnel) = engine_with(chain(proxy), &limits, Arc::new(ByPort))?;
        let mut stand_ins = Vec::new();
        for n in 0..names {
            let mut wire = vec![2, b'n', b'0' + u8::try_from(n)?];
            wire.extend_from_slice(b"\x04test\x00");
            stand_ins.push(SocketAddr::from((stand_in(&tunnel, &wire).await?, 4_000)));
        }
        let mut engine_ats = Vec::new();
        for to in &stand_ins {
            send(&tunnel, app(CHAINED_PORT), *to, b"no identifier").await?;
            engine_ats.push(heard_from_engine(&mut script).await?);
        }
        let opened = names - 2;
        let counters = engine.counters();
        assert_eq!(
            (counters[OWN_RELAYS], counters[OWN_REFUSED]),
            (u64::try_from(opened)?, 1),
            "cap {cap}, share {share}"
        );
        let last = engine_ats[names - 1];
        assert_eq!(last, engine_ats[0], "the last waits beside the first");
        // The floor on the mapping's association; each association of its own its stand-in's.
        for (n, at) in engine_ats.iter().enumerate().take(names - 1) {
            let far = SocketAddr::from(([198, 51, 100, 20 + u8::try_from(n)?], 4_000));
            relay
                .send_to(&relayed(header_by_address(far), &[u8::try_from(n)?]), *at)
                .await?;
        }
        let expected: HashSet<_> = (1..names - 1)
            .map(|n| (stand_ins[n], vec![u8::try_from(n).unwrap_or(0)]))
            .collect();
        assert_eq!(
            received(&tunnel, names - 2).await?,
            expected,
            "cap {cap}, share {share}"
        );
        assert!(silent(&tunnel).await, "the floor's answer reached the app");
        assert_eq!(
            engine.counters()[UDP_UNMATCHED],
            1,
            "cap {cap}, share {share}"
        );
    }
    Ok(())
}

/// An association of a stand-in's own takes a place in its app's share of the budget, as a mapping
/// does (ADR 0044, decision 3), and never ends its own mapping to make room: with one place, the
/// mapping's, a second stand-in without identifiers is refused one and waits beside the first, under
/// unit 9's floor.
#[tokio::test(flavor = "current_thread")]
async fn with_no_place_in_the_budget_a_stand_in_waits_beside_the_other() -> Outcome {
    // The mapping quiet for `udp_quiet` before the second stand-in's datagram, which would let it end
    // to make room, were it not the one the app sends by.
    for quiet in [None, Some(Duration::from_millis(100))] {
        let (proxy, relay, mut script) = scripted().await?;
        let limits = Limits {
            udp_mappings: 1,
            udp_share: 1,
            udp_quiet: quiet.unwrap_or(Limits::default().udp_quiet),
            ..Limits::default()
        };
        let (engine, tunnel) = engine_with(chain(proxy), &limits, Arc::new(ByPort))?;
        let a = SocketAddr::from((stand_in(&tunnel, b"\x01a\x04test\x00").await?, 4_000));
        let b = SocketAddr::from((stand_in(&tunnel, b"\x01b\x04test\x00").await?, 4_000));
        let mut engine_ats = Vec::new();
        for to in [a, b] {
            send(&tunnel, app(CHAINED_PORT), to, b"no identifier").await?;
            engine_ats.push(heard_from_engine(&mut script).await?);
            if let Some(quiet) = quiet {
                tokio::time::sleep(quiet * 2).await;
            }
        }
        assert_eq!(
            engine_ats[0], engine_ats[1],
            "one association, quiet: {quiet:?}"
        );
        let far = SocketAddr::from(([198, 51, 100, 20], 4_000));
        relay
            .send_to(&relayed(header_by_address(far), b"either's"), engine_ats[0])
            .await?;
        assert!(
            silent(&tunnel).await,
            "an answer reached the app under a name"
        );
        let counters = engine.counters();
        assert_eq!(
            (
                counters[OWN_RELAYS],
                counters[OWN_REFUSED],
                counters[UDP_UNMATCHED],
                counters[UDP_EVICTED]
            ),
            (0, 1, 1, 0),
            "quiet: {quiet:?}"
        );
    }
    Ok(())
}

/// Xray and sing-box give back the name for answers from where the association's first destination
/// resolved to: a stand-in alone on its own association is that first one, and its answers then come by
/// name, which matches them on its association as on the mapping's.
#[tokio::test(flavor = "current_thread")]
async fn an_association_of_its_own_whose_relay_names_the_name_works() -> Outcome {
    let port = two_echoes_on_one_port().await?;
    let mut settings = two_names(port, false);
    settings.headers = Headers::Name;
    let tool = proxy(settings).await?;
    let (engine, tunnel) = engine(chain(tool.address))?;
    let a = SocketAddr::from((stand_in(&tunnel, b"\x01a\x04test\x00").await?, port));
    let b = SocketAddr::from((stand_in(&tunnel, b"\x01b\x04test\x00").await?, port));
    send(&tunnel, app(CHAINED_PORT), a, b"to a").await?;
    until_a_flow_to(&engine, a).await?;
    send(&tunnel, app(CHAINED_PORT), b, b"to b").await?;
    let both = HashSet::from([(a, b"to a".to_vec()), (b, b"to b".to_vec())]);
    assert_eq!(received(&tunnel, 2).await?, both);
    echoed(&tunnel, b, b"b again").await?;
    assert_eq!(tool.commands(), [3, 3]);
    let counters = engine.counters();
    assert_eq!((counters[OWN_RELAYS], counters[UDP_FILTERED]), (1, 0));
    Ok(())
}

/// What unit 9 holds for a mapping's association holds for an association of a stand-in's own: when
/// the chain is set again with another tool, the mapping ends at its next datagram, and both of the
/// first tool's relays close, the stand-in's own among them; the datagram goes through the new tool.
#[tokio::test(flavor = "current_thread")]
async fn an_association_of_its_own_ends_with_its_mapping_when_the_chain_changes() -> Outcome {
    let port = two_echoes_on_one_port().await?;
    let first = proxy(two_names(port, false)).await?;
    let second = proxy(two_names(port, false)).await?;
    let (engine, tunnel) = engine(chain(first.address))?;
    let a = SocketAddr::from((stand_in(&tunnel, b"\x01a\x04test\x00").await?, port));
    let b = SocketAddr::from((stand_in(&tunnel, b"\x01b\x04test\x00").await?, port));
    send(&tunnel, app(CHAINED_PORT), a, b"to a").await?;
    until_a_flow_to(&engine, a).await?;
    send(&tunnel, app(CHAINED_PORT), b, b"to b").await?;
    received(&tunnel, 2).await?;
    assert_eq!(first.open_relays(), 2);
    engine.chain(Some(chain(second.address)));
    echoed(&tunnel, b, b"through the new tool").await?;
    let until = std::time::Instant::now() + Duration::from_secs(2);
    while first.open_relays() > 0 {
        if std::time::Instant::now() > until {
            return Err(format!(
                "the first tool's relays still open: {}",
                first.open_relays()
            )
            .into());
        }
        tokio::time::sleep(Duration::from_millis(20)).await;
    }
    assert_eq!(second.commands(), [3]);
    Ok(())
}

/// ADR 0044, decision 1: a mapping ends when the chain changes. Set again with the same tool, the chain
/// keeps a chained app's relay; with another tool, the app's next datagram goes through that one; with
/// none, directly.
#[tokio::test(flavor = "current_thread")]
async fn a_new_chain_moves_a_mapping_only_when_its_way_changes() -> Outcome {
    let echo = udp_echo().await?;
    let (first, second) = (
        proxy(Settings::default()).await?,
        proxy(Settings::default()).await?,
    );
    let (engine, tunnel) = engine(chain(first.address))?;
    echoed(&tunnel, echo, b"one").await?;
    engine.chain(Some(chain(first.address)));
    echoed(&tunnel, echo, b"two").await?;
    assert_eq!(first.commands(), [3], "the same tool kept its relay");
    engine.chain(Some(chain(second.address)));
    echoed(&tunnel, echo, b"three").await?;
    assert_eq!(
        (first.commands(), second.commands()),
        (vec![3], vec![3]),
        "the other tool's relay"
    );
    engine.chain(None);
    echoed(&tunnel, echo, b"four").await?;
    assert_eq!(second.commands(), [3], "directly");
    assert_eq!(engine.counters()[UDP_MAPPINGS], 3);
    Ok(())
}

/// What the server at a socket heard: each sender and payload.
type Heard = Arc<std::sync::Mutex<Vec<(SocketAddr, Vec<u8>)>>>;

/// Everything heard, so far.
fn heard_so_far(heard: &Heard) -> Vec<(SocketAddr, Vec<u8>)> {
    heard
        .lock()
        .unwrap_or_else(std::sync::PoisonError::into_inner)
        .clone()
}

/// What reaches the app until the tunnel stays silent for half a second.
async fn everything(tunnel: &UnixDatagram) -> Vec<(SocketAddr, Vec<u8>)> {
    let mut seen = Vec::new();
    let mut buffer = vec![0u8; 65_535];
    while let Ok(Ok(n)) =
        tokio::time::timeout(Duration::from_millis(500), tunnel.recv(&mut buffer)).await
    {
        if let Ok(parsed) = packet::parse(&buffer[..n])
            && let Some(payload) = packet::udp_payload(&buffer[..n], &parsed)
        {
            seen.push((parsed.source, payload.to_vec()));
        }
    }
    seen
}

/// Nothing more reaches the app for half a second.
async fn silent(tunnel: &UnixDatagram) -> bool {
    let mut buffer = [0u8; 2048];
    tokio::time::timeout(Duration::from_millis(500), tunnel.recv(&mut buffer))
        .await
        .is_err()
}

/// A DNS response to `query` under the ID `id`, with no records.
fn dns_response(query: &[u8], id: u16) -> Vec<u8> {
    let mut response = query.to_vec();
    response[..2].copy_from_slice(&id.to_be_bytes());
    response[2..4].copy_from_slice(&[0x81, 0x80]);
    response
}

/// Two names the tool resolves to one address and port, asked one after the other: once the first is
/// bound to that address, an answer from it while the second waits could be either name's. It is
/// dropped and counted, never given to the app under the first name (review of unit 9, finding 1).
#[tokio::test(flavor = "current_thread")]
async fn a_second_name_at_a_bound_address_is_not_answered_as_the_first() -> Outcome {
    let echo = udp_echo().await?;
    let mut settings = Settings::default();
    settings.names.insert("a.test".into(), echo.ip());
    settings.names.insert("b.test".into(), echo.ip());
    let tool = proxy(settings).await?;
    let (engine, tunnel) = engine(chain(tool.address))?;
    let a = SocketAddr::from((stand_in(&tunnel, b"\x01a\x04test\x00").await?, echo.port()));
    let b = SocketAddr::from((stand_in(&tunnel, b"\x01b\x04test\x00").await?, echo.port()));
    echoed(&tunnel, a, b"to a").await?;
    send(&tunnel, app(CHAINED_PORT), b, b"to b").await?;
    assert!(silent(&tunnel).await, "b's answer reached the app as a's");
    assert_eq!(engine.counters()[UDP_UNMATCHED], 1);
    Ok(())
}

/// On port 53, a stand-in is bound only by a DNS response to a query the app sent it: a stranger that
/// answers first, with something else or under another ID, takes nothing, and feeds the network part no names
/// (review of unit 9, finding 2). Since unit 9b, such answers are counted as carrying none of the
/// stand-in's identifiers, where unit 9 counted them as filtered.
#[tokio::test(flavor = "current_thread")]
async fn a_stranger_cannot_take_a_stand_in_on_port_53() -> Outcome {
    let resolver = UdpSocket::bind("127.0.0.1:0").await?;
    let stranger = UdpSocket::bind("127.0.0.2:0").await?;
    let named = SocketAddr::from(([192, 0, 2, 53], 53));
    let elsewhere = SocketAddr::from(([198, 51, 100, 66], 53));
    let mut settings = Settings::default();
    settings.names.insert("dns.test".into(), named.ip());
    // The relay reaches the resolver and the stranger here, and names them as if on port 53.
    settings.remap.insert(named, resolver.local_addr()?);
    settings.remap.insert(elsewhere, stranger.local_addr()?);
    tokio::spawn(async move {
        let mut buffer = [0u8; 512];
        if let Ok((n, relay)) = resolver.recv_from(&mut buffer).await {
            let query = buffer[..n].to_vec();
            let _ = stranger.send_to(b"not a response", relay).await;
            let _ = stranger.send_to(&dns_response(&query, 0x9999), relay).await;
            tokio::time::sleep(Duration::from_millis(100)).await;
            let _ = resolver.send_to(&dns_response(&query, 0x5152), relay).await;
        }
    });
    let tool = proxy(settings).await?;
    let (engine, tunnel) = engine(chain(tool.address))?;
    let at = SocketAddr::from((stand_in(&tunnel, b"\x03dns\x04test\x00").await?, 53));
    let asked = query(b"\x07example\x03com\x00", 16);
    send(&tunnel, app(CHAINED_PORT), at, &asked).await?;
    let answer = receive(&tunnel).await?.ok_or("a datagram")?;
    assert_eq!(answer, (at, dns_response(&asked, 0x5152)));
    let counters = engine.counters();
    assert_eq!((counters[UDP_FILTERED], counters[UDP_UNIDENTIFIED]), (0, 2));
    Ok(())
}

/// Another port of an address the app sent to comes in as that address's, even on the port a stand-in
/// waits on: it does not take the stand-in, whose own answer then binds it (review of unit 9, finding
/// 2).
#[tokio::test(flavor = "current_thread")]
async fn another_port_of_a_destination_is_not_a_stand_ins_first_answer() -> Outcome {
    let destination = udp_echo().await?;
    let (beside, named) = same_port().await?;
    let port = named.local_addr()?.port();
    let other_port = beside.local_addr()?;
    tokio::spawn(async move {
        let mut buffer = [0u8; 64];
        if let Ok((n, relay)) = named.recv_from(&mut buffer).await {
            let _ = beside.send_to(b"from the destination", relay).await;
            tokio::time::sleep(Duration::from_millis(100)).await;
            let _ = named.send_to(&buffer[..n], relay).await;
        }
    });
    let mut settings = Settings::default();
    settings
        .names
        .insert("a.test".into(), IpAddr::V4(Ipv4Addr::new(127, 0, 0, 2)));
    let tool = proxy(settings).await?;
    let (_engine, tunnel) = engine(chain(tool.address))?;
    echoed(&tunnel, destination, b"to the destination").await?;
    let a = SocketAddr::from((stand_in(&tunnel, b"\x01a\x04test\x00").await?, port));
    send(&tunnel, app(CHAINED_PORT), a, b"to a").await?;
    let first = receive(&tunnel).await?.ok_or("a datagram")?;
    assert_eq!(first, (other_port, b"from the destination".to_vec()));
    let second = receive(&tunnel).await?.ok_or("a datagram")?;
    assert_eq!(second, (a, b"to a".to_vec()));
    Ok(())
}

/// Through the tool and directly alike, a mapping lets in at most 64 other ports of an address its app
/// sent to: what comes from more is dropped and counted (review of unit 9, finding 3).
#[tokio::test(flavor = "current_thread")]
async fn a_mapping_lets_in_at_most_64_other_ports() -> Outcome {
    let tool = proxy(Settings::default()).await?;
    let (engine, tunnel) = engine(chain(tool.address))?;
    for (round, from) in [(1, app(CHAINED_PORT)), (2, app(DIRECT_PORT))] {
        let server = UdpSocket::bind("127.0.0.1:0").await?;
        let at = server.local_addr()?;
        let mut ports = Vec::new();
        for _ in 0..70 {
            ports.push(UdpSocket::bind("127.0.0.1:0").await?);
        }
        tokio::spawn(async move {
            let mut buffer = [0u8; 64];
            if let Ok((_, mapped)) = server.recv_from(&mut buffer).await {
                for port in &ports {
                    let _ = port.send_to(b"another port", mapped).await;
                }
            }
        });
        send(&tunnel, from, at, b"hello").await?;
        let seen = everything(&tunnel).await;
        assert_eq!(seen.len(), 64, "round {round}: ports let in");
        assert_eq!(engine.counters()[UDP_CAME_IN_CAPPED], 6 * round);
    }
    Ok(())
}

/// A direct app's mapping, then a chain that takes the app: its next datagram goes through the tool
/// (the review of unit 9's experiment, kept).
#[tokio::test(flavor = "current_thread")]
async fn a_direct_mapping_moves_into_the_tool_when_the_chain_takes_its_app() -> Outcome {
    let echo = udp_echo().await?;
    let tool = proxy(Settings::default()).await?;
    let (engine, tunnel) = engine(chain(tool.address))?;
    send(&tunnel, app(DIRECT_PORT), echo, b"one").await?;
    receive(&tunnel).await?.ok_or("a datagram")?;
    assert_eq!(tool.commands(), Vec::<u8>::new());
    let mut both = chain(tool.address);
    both.apps = Some(HashSet::from([CHAINED, DIRECT]));
    engine.chain(Some(both));
    send(&tunnel, app(DIRECT_PORT), echo, b"two").await?;
    let answer = receive(&tunnel).await?.ok_or("a datagram")?;
    assert_eq!(answer, (echo, b"two".to_vec()));
    assert_eq!(tool.commands(), [3], "through the tool now");
    Ok(())
}

/// As [`ByPort`], with a protect that takes 300 ms, as a busy Binder may.
struct SlowProtect;

impl Platform for SlowProtect {
    fn owner(&self, protocol: u8, local: SocketAddr, remote: SocketAddr) -> Option<u32> {
        // The test proxy on the loopback is the tool's (W9, the threat model's fixes, C1).
        if tool_end(local) {
            return Some(TOOL);
        }
        ByPort.owner(protocol, local, remote)
    }

    fn protect(&self, _: RawFd) -> bool {
        std::thread::sleep(Duration::from_millis(300));
        true
    }

    fn log(&self, _: &[u8]) {}
}

/// The chain takes a direct app while its first mapping opens: what the app sent after that leaves
/// through the tool, not directly (review of unit 9, finding 4).
#[tokio::test(flavor = "current_thread")]
async fn what_is_sent_once_the_chain_takes_an_app_goes_through_the_tool() -> Outcome {
    let server = UdpSocket::bind("127.0.0.1:0").await?;
    let at = server.local_addr()?;
    let heard: Heard = Arc::default();
    let noted = Arc::clone(&heard);
    tokio::spawn(async move {
        let mut buffer = [0u8; 256];
        while let Ok((n, from)) = server.recv_from(&mut buffer).await {
            noted
                .lock()
                .unwrap_or_else(std::sync::PoisonError::into_inner)
                .push((from, buffer[..n].to_vec()));
        }
    });
    let tool = proxy(Settings::default()).await?;
    let (engine, tunnel) = engine_with(
        chain(tool.address),
        &Limits::default(),
        Arc::new(SlowProtect),
    )?;
    send(&tunnel, app(DIRECT_PORT), at, b"before the chain").await?;
    tokio::time::sleep(Duration::from_millis(50)).await;
    let mut both = chain(tool.address);
    both.apps = Some(HashSet::from([CHAINED, DIRECT]));
    engine.chain(Some(both));
    send(&tunnel, app(DIRECT_PORT), at, b"after the chain").await?;
    tokio::time::sleep(Duration::from_millis(800)).await;
    let after: Vec<_> = heard_so_far(&heard)
        .into_iter()
        .filter(|(_, payload)| payload == b"after the chain")
        .map(|(from, _)| from)
        .collect();
    assert_eq!(after.len(), 1, "heard {after:?}");
    assert!(
        tool.relays().contains(&after[0]),
        "from {}, not the tool's relay {:?}",
        after[0],
        tool.relays()
    );
    Ok(())
}

/// A tool that offers its UDP relay elsewhere than on the phone or at its proxy's address would take
/// the app's datagrams, with their destinations in the header, across the network beneath: its UDP is
/// refused, as a tool's without UDP, and counted (review of unit 9, finding 5).
#[tokio::test(flavor = "current_thread")]
async fn a_relay_elsewhere_is_refused() -> Outcome {
    let echo = udp_echo().await?;
    let settings = Settings {
        relay_at: Some(IpAddr::V4(Ipv4Addr::new(192, 0, 2, 1))),
        ..Settings::default()
    };
    let tool = proxy(settings).await?;
    let (engine, tunnel) = engine(chain(tool.address))?;
    send(&tunnel, app(CHAINED_PORT), echo, b"stays").await?;
    assert_eq!(receive(&tunnel).await?, None, "an ICMP error");
    assert_eq!(engine.counters()[UDP_RELAY_ELSEWHERE], 1);
    Ok(())
}

/// A stand-in waits on the port the app asked: an answer from an address the app never saw, on another
/// port, does not bind it.
#[tokio::test(flavor = "current_thread")]
async fn an_answer_on_another_port_does_not_bind_a_stand_in() -> Outcome {
    let server = UdpSocket::bind("127.0.0.1:0").await?;
    let port = server.local_addr()?.port();
    let elsewhere = UdpSocket::bind("127.0.0.2:0").await?;
    tokio::spawn(async move {
        let mut buffer = [0u8; 64];
        if let Ok((n, relay)) = server.recv_from(&mut buffer).await {
            let _ = elsewhere.send_to(b"another port", relay).await;
            tokio::time::sleep(Duration::from_millis(100)).await;
            let _ = server.send_to(&buffer[..n], relay).await;
        }
    });
    let mut settings = Settings::default();
    settings
        .names
        .insert("echo.test".into(), IpAddr::V4(Ipv4Addr::LOCALHOST));
    let tool = proxy(settings).await?;
    let (engine, tunnel) = engine(chain(tool.address))?;
    let at = SocketAddr::from((stand_in(&tunnel, b"\x04echo\x04test\x00").await?, port));
    send(&tunnel, app(CHAINED_PORT), at, b"hello").await?;
    let answer = receive(&tunnel).await?.ok_or("a datagram")?;
    assert_eq!(answer, (at, b"hello".to_vec()));
    assert_eq!(engine.counters()[UDP_FILTERED], 1);
    Ok(())
}

/// A relay that gives back the name each datagram was sent to: its answers reach the app from that
/// name's stand-in.
#[tokio::test(flavor = "current_thread")]
async fn a_relay_that_names_the_name_is_matched_by_it() -> Outcome {
    let echo = udp_echo().await?;
    let mut settings = Settings::default();
    settings.names.insert("echo.test".into(), echo.ip());
    settings.headers = Headers::Name;
    let tool = proxy(settings).await?;
    let (engine, tunnel) = engine(chain(tool.address))?;
    let at = SocketAddr::from((
        stand_in(&tunnel, b"\x04echo\x04test\x00").await?,
        echo.port(),
    ));
    echoed(&tunnel, at, b"by name").await?;
    echoed(&tunnel, at, b"by name again").await?;
    let counters = engine.counters();
    assert_eq!([counters[UDP_FILTERED], counters[UDP_UNMATCHED]], [0, 0]);
    Ok(())
}

/// A relay that names an IPv4 sender as an IPv4-mapped IPv6 address names the address the app sent to.
#[tokio::test(flavor = "current_thread")]
async fn a_relay_that_names_ipv4_as_ipv6_is_understood() -> Outcome {
    let echo = udp_echo().await?;
    let settings = Settings {
        headers: Headers::Mapped,
        ..Settings::default()
    };
    let tool = proxy(settings).await?;
    let (engine, tunnel) = engine(chain(tool.address))?;
    echoed(&tunnel, echo, b"as IPv6").await?;
    assert_eq!(engine.counters()[UDP_FILTERED], 0);
    Ok(())
}

/// Two destinations opened at once wait for one relay; when the tool never answers, the one waiting
/// fails with the one that asked, at once, instead of asking the silent tool again.
#[tokio::test(flavor = "current_thread")]
async fn destinations_that_wait_for_a_relay_fail_with_it() -> Outcome {
    let silent_tool = TcpListener::bind("127.0.0.1:0").await?;
    let address = silent_tool.local_addr()?;
    let accepted = Arc::new(std::sync::atomic::AtomicUsize::new(0));
    let counted = Arc::clone(&accepted);
    tokio::spawn(async move {
        let mut held = Vec::new();
        while let Ok((connection, _)) = silent_tool.accept().await {
            counted.fetch_add(1, std::sync::atomic::Ordering::Relaxed);
            held.push(connection);
        }
    });
    let limits = Limits {
        connect_timeout: Duration::from_secs(1),
        ..Limits::default()
    };
    let (_engine, tunnel) = engine_with(chain(address), &limits, Arc::new(ByPort))?;
    let (first, second) = (udp_echo().await?, udp_echo().await?);
    let started = tokio::time::Instant::now();
    send(&tunnel, app(CHAINED_PORT), first, b"one").await?;
    send(&tunnel, app(CHAINED_PORT), second, b"two").await?;
    assert_eq!(receive(&tunnel).await?, None, "an ICMP error");
    assert_eq!(receive(&tunnel).await?, None, "another");
    assert!(
        started.elapsed() < Duration::from_millis(1_800),
        "the second waited {:?}",
        started.elapsed()
    );
    assert_eq!(accepted.load(std::sync::atomic::Ordering::Relaxed), 1);
    Ok(())
}

/// A tool that ends its relay ends the mapping: the app's next datagram asks for another.
#[tokio::test(flavor = "current_thread")]
async fn a_tool_that_ends_its_relay_is_asked_for_another() -> Outcome {
    let echo = udp_echo().await?;
    let tool = proxy(Settings::default()).await?;
    let (engine, tunnel) = engine(chain(tool.address))?;
    echoed(&tunnel, echo, b"one").await?;
    tool.close_relays();
    tokio::time::sleep(Duration::from_millis(200)).await;
    echoed(&tunnel, echo, b"two").await?;
    assert_eq!(tool.commands(), [3, 3]);
    assert_eq!(engine.counters()[UDP_MAPPINGS], 2);
    Ok(())
}

/// A fragment and a header cut short, from the tool's relay, reach no destination and are counted.
#[tokio::test(flavor = "current_thread")]
async fn bad_headers_from_the_relay_are_dropped_and_counted() -> Outcome {
    let echo = udp_echo().await?;
    let settings = Settings {
        bad_headers_first: true,
        ..Settings::default()
    };
    let tool = proxy(settings).await?;
    let (engine, tunnel) = engine(chain(tool.address))?;
    echoed(&tunnel, echo, b"after two bad ones").await?;
    assert_eq!(engine.counters()[UDP_UNMATCHED], 2);
    Ok(())
}

/// Another port of an address that a stand-in was bound to and that the app then sent to itself comes
/// in from that address, not from the stand-in (review of unit 9, finding 5).
#[tokio::test(flavor = "current_thread")]
async fn another_port_comes_in_from_the_address_the_app_sent_to() -> Outcome {
    let named = udp_echo().await?;
    let destination = UdpSocket::bind((named.ip(), 0)).await?;
    let beside = UdpSocket::bind((named.ip(), 0)).await?;
    let (at, other_port) = (destination.local_addr()?, beside.local_addr()?);
    tokio::spawn(async move {
        let mut buffer = [0u8; 64];
        if let Ok((n, relay)) = destination.recv_from(&mut buffer).await {
            let _ = destination.send_to(&buffer[..n], relay).await;
            tokio::time::sleep(Duration::from_millis(100)).await;
            let _ = beside.send_to(b"another port", relay).await;
        }
    });
    let mut settings = Settings::default();
    settings.names.insert("echo.test".into(), named.ip());
    let tool = proxy(settings).await?;
    let (_engine, tunnel) = engine(chain(tool.address))?;
    let stand_in = SocketAddr::from((
        stand_in(&tunnel, b"\x04echo\x04test\x00").await?,
        named.port(),
    ));
    echoed(&tunnel, stand_in, b"by name").await?;
    echoed(&tunnel, at, b"by address").await?;
    let answer = receive(&tunnel).await?.ok_or("a datagram")?;
    assert_eq!(answer, (other_port, b"another port".to_vec()));
    Ok(())
}

/// A resolver on this computer that hears every lookup and answers none, and the tunnel's DNS address
/// at its port: any port of that address leads to the same port of the network's resolver, so the
/// tests need not bind port 53.
async fn deaf_resolver(engine: &Engine) -> Result<(SocketAddr, Heard), Box<dyn std::error::Error>> {
    let resolver = UdpSocket::bind("127.0.0.1:0").await?;
    let port = resolver.local_addr()?.port();
    engine.network_changed(Some(IpAddr::V4(Ipv4Addr::LOCALHOST)), false);
    let heard: Heard = Arc::default();
    let noted = Arc::clone(&heard);
    tokio::spawn(async move {
        let mut buffer = [0u8; 512];
        while let Ok((n, from)) = resolver.recv_from(&mut buffer).await {
            noted
                .lock()
                .unwrap_or_else(std::sync::PoisonError::into_inner)
                .push((from, buffer[..n].to_vec()));
        }
    });
    Ok((SocketAddr::from((Addresses::COMMON.dns4, port)), heard))
}

/// Whether the resolver heard a lookup of the name `private.test`.
fn heard_private(heard: &Heard) -> bool {
    heard_so_far(heard)
        .iter()
        .any(|(_, query)| query.windows(7).any(|w| w == b"private"))
}

/// A direct app's lookup still waits for its answer when the chain takes the app: the app's next lookup
/// from that socket goes through the tool, not to the network's resolver (second review of unit 9,
/// finding 2).
#[tokio::test(flavor = "current_thread")]
async fn a_lookup_sent_once_the_chain_takes_the_app_stays_off_the_network() -> Outcome {
    let tool = proxy(Settings::default()).await?;
    let (engine, tunnel) = engine(chain(tool.address))?;
    let (dns, heard) = deaf_resolver(&engine).await?;
    send(
        &tunnel,
        app(DIRECT_PORT),
        dns,
        &query(b"\x06before\x04test\x00", 1),
    )
    .await?;
    tokio::time::sleep(Duration::from_millis(200)).await;
    let mut both = chain(tool.address);
    both.apps = Some(HashSet::from([CHAINED, DIRECT]));
    engine.chain(Some(both));
    send(
        &tunnel,
        app(DIRECT_PORT),
        dns,
        &query(b"\x07private\x04test\x00", 1),
    )
    .await?;
    let (from, answer) = receive(&tunnel).await?.ok_or("an answer")?;
    assert_eq!(from, dns);
    let read = dns::response(&answer).ok_or("a response")?;
    assert!(
        matches!(read.addresses[..], [(IpAddr::V4(_), 0)]),
        "not the network part's stand-in: {:?}",
        read.addresses
    );
    assert!(
        !heard_private(&heard),
        "the lookup reached the network's resolver"
    );
    Ok(())
}

/// The chain takes a direct app while its first lookup's socket is being protected: the lookups that
/// waited, one sent once the chain took the app, go through the tool (second review of unit 9, finding
/// 2).
#[tokio::test(flavor = "current_thread")]
async fn lookups_that_wait_while_the_chain_takes_the_app_stay_off_the_network() -> Outcome {
    let tool = proxy(Settings::default()).await?;
    let (engine, tunnel) = engine_with(
        chain(tool.address),
        &Limits::default(),
        Arc::new(SlowProtect),
    )?;
    let (dns, heard) = deaf_resolver(&engine).await?;
    send(
        &tunnel,
        app(DIRECT_PORT),
        dns,
        &query(b"\x06before\x04test\x00", 1),
    )
    .await?;
    tokio::time::sleep(Duration::from_millis(50)).await;
    let mut both = chain(tool.address);
    both.apps = Some(HashSet::from([CHAINED, DIRECT]));
    engine.chain(Some(both));
    send(
        &tunnel,
        app(DIRECT_PORT),
        dns,
        &query(b"\x07private\x04test\x00", 1),
    )
    .await?;
    tokio::time::sleep(Duration::from_millis(800)).await;
    assert!(
        !heard_private(&heard),
        "the lookup reached the network's resolver"
    );
    Ok(())
}

/// Android as a table of the tunnel's ports and their apps, which a test changes as Android hands a
/// port to another app.
#[derive(Default)]
struct Owners(std::sync::Mutex<std::collections::HashMap<u16, u32>>);

impl Owners {
    /// The app that holds `port` from now on, or none that Android can name.
    fn set(&self, port: u16, uid: Option<u32>) {
        let mut owners = self
            .0
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner);
        match uid {
            Some(uid) => owners.insert(port, uid),
            None => owners.remove(&port),
        };
    }
}

impl Platform for Owners {
    fn owner(&self, _: u8, local: SocketAddr, _: SocketAddr) -> Option<u32> {
        // The test proxy on the loopback is the tool's (W9, the threat model's fixes, C1).
        if tool_end(local) {
            return Some(TOOL);
        }
        self.0
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner)
            .get(&local.port())
            .copied()
    }

    fn protect(&self, _: RawFd) -> bool {
        true
    }

    fn log(&self, _: &[u8]) {}
}

/// A server that notes what it hears, and from where.
async fn listening() -> Result<(SocketAddr, Heard), Box<dyn std::error::Error>> {
    let server = UdpSocket::bind("127.0.0.1:0").await?;
    let at = server.local_addr()?;
    let heard: Heard = Arc::default();
    let noted = Arc::clone(&heard);
    tokio::spawn(async move {
        let mut buffer = [0u8; 256];
        while let Ok((n, from)) = server.recv_from(&mut buffer).await {
            noted
                .lock()
                .unwrap_or_else(std::sync::PoisonError::into_inner)
                .push((from, buffer[..n].to_vec()));
        }
    });
    Ok((at, heard))
}

/// The ports `payload` reached the server from.
fn heard_from(heard: &Heard, payload: &[u8]) -> Vec<SocketAddr> {
    heard_so_far(heard)
        .into_iter()
        .filter(|(_, said)| said == payload)
        .map(|(from, _)| from)
        .collect()
}

/// A short silence before Android is asked again, so that the tests take little time.
fn quick_reask() -> Limits {
    Limits {
        udp_reask: Duration::from_millis(100),
        ..Limits::default()
    }
}

/// A silence before Android is asked again that no test comes near, however busy the computer: what comes after an answer
/// is always near it.
fn no_silence() -> Limits {
    Limits {
        udp_reask: Duration::from_mins(10),
        ..Limits::default()
    }
}

/// A direct app's port, which Android hands to a chained app after a silence, to the same destination:
/// the chained app's datagram goes through the tool, not out of the direct app's mapping (second review
/// of unit 9, finding 3).
#[tokio::test(flavor = "current_thread")]
async fn a_port_handed_to_a_chained_app_leaves_through_the_tool() -> Outcome {
    const PORT: u16 = 50_000;
    let (at, heard) = listening().await?;
    let tool = proxy(Settings::default()).await?;
    let owners = Arc::new(Owners::default());
    owners.set(PORT, Some(DIRECT));
    let (_engine, tunnel) = engine_with(chain(tool.address), &quick_reask(), owners.clone())?;
    send(&tunnel, app(PORT), at, b"direct app").await?;
    tokio::time::sleep(Duration::from_millis(200)).await;
    owners.set(PORT, Some(CHAINED));
    send(&tunnel, app(PORT), at, b"chained app").await?;
    tokio::time::sleep(Duration::from_millis(300)).await;
    let from = heard_from(&heard, b"chained app");
    assert_eq!(from.len(), 1, "heard {from:?}");
    assert!(
        tool.relays().contains(&from[0]),
        "the chained app's datagram left directly, from {}",
        from[0]
    );
    Ok(())
}

/// An app that sends without a pause is asked about again thirty silences after Android last named it:
/// a port handed over without a pause reaches the tool in time, not never.
#[tokio::test(flavor = "current_thread")]
async fn a_port_handed_over_without_a_pause_is_noticed_in_time() -> Outcome {
    const PORT: u16 = 50_001;
    // A server that answers the first datagram only, and notes everything.
    let server = UdpSocket::bind("127.0.0.1:0").await?;
    let at = server.local_addr()?;
    let heard: Heard = Arc::default();
    let noted = Arc::clone(&heard);
    tokio::spawn(async move {
        let mut buffer = [0u8; 256];
        let mut answered = false;
        while let Ok((n, from)) = server.recv_from(&mut buffer).await {
            if !answered {
                answered = true;
                let _ = server.send_to(&buffer[..n], from).await;
            }
            noted
                .lock()
                .unwrap_or_else(std::sync::PoisonError::into_inner)
                .push((from, buffer[..n].to_vec()));
        }
    });
    let tool = proxy(Settings::default()).await?;
    let owners = Arc::new(Owners::default());
    owners.set(PORT, Some(DIRECT));
    let (_engine, tunnel) = engine_with(chain(tool.address), &quick_reask(), owners.clone())?;
    // The direct app's mapping is open once its answer comes; the port is the chained app's at once.
    send(&tunnel, app(PORT), at, b"direct app").await?;
    receive(&tunnel).await?.ok_or("a datagram")?;
    owners.set(PORT, Some(CHAINED));
    // Every 10 ms, never silent for the 100 ms that asks again, for longer than thirty of them.
    for _ in 0..400 {
        send(&tunnel, app(PORT), at, b"chained app").await?;
        tokio::time::sleep(Duration::from_millis(10)).await;
    }
    tokio::time::sleep(Duration::from_millis(100)).await;
    let from = heard_from(&heard, b"chained app");
    assert!(
        from.iter().any(|from| tool.relays().contains(from)),
        "none of {} datagrams reached the tool",
        from.len()
    );
    Ok(())
}

/// While a chain is on, an app socket whose app Android cannot name goes nowhere, even when Android
/// named it before: the port may be another app's now (second review of unit 9, finding 3).
#[tokio::test(flavor = "current_thread")]
async fn an_app_android_cannot_name_goes_nowhere_while_a_chain_is_on() -> Outcome {
    const PORT: u16 = 50_002;
    let (first, second) = (udp_echo().await?, udp_echo().await?);
    let tool = proxy(Settings::default()).await?;
    let owners = Arc::new(Owners::default());
    owners.set(PORT, Some(DIRECT));
    let (_engine, tunnel) = engine_with(chain(tool.address), &quick_reask(), owners.clone())?;
    send(&tunnel, app(PORT), first, b"named").await?;
    receive(&tunnel).await?.ok_or("a datagram")?;
    // More than `udp_reask` after the answer naming the direct app: else who sent the next datagram
    // could not be told, and it would be dropped (eighth review of unit 9, finding 1).
    tokio::time::sleep(Duration::from_millis(150)).await;
    owners.set(PORT, None);
    send(&tunnel, app(PORT), second, b"unnamed").await?;
    assert_eq!(receive(&tunnel).await?, None, "an ICMP error, no echo");
    Ok(())
}

/// One name the tool resolves to one address, asked on two ports: once its stand-in is bound on the
/// first, the answer on the second is the same name's, and binds it there too (second review of unit
/// 9, finding 1).
#[tokio::test(flavor = "current_thread")]
async fn one_name_on_two_ports_is_answered_on_both() -> Outcome {
    let (one, two) = (udp_echo().await?, udp_echo().await?);
    let mut settings = Settings::default();
    settings.names.insert("echo.test".into(), one.ip());
    let tool = proxy(settings).await?;
    let (engine, tunnel) = engine(chain(tool.address))?;
    let at = stand_in(&tunnel, b"\x04echo\x04test\x00").await?;
    echoed(&tunnel, SocketAddr::from((at, one.port())), b"first port").await?;
    echoed(&tunnel, SocketAddr::from((at, two.port())), b"second port").await?;
    echoed(
        &tunnel,
        SocketAddr::from((at, two.port())),
        b"second port again",
    )
    .await?;
    assert_eq!(engine.counters()[UDP_UNMATCHED], 0);
    Ok(())
}

/// Two names the tool resolves to one address: the first bound on one port, the second waiting on
/// another. An answer from that address on the second port could be either name's: it is dropped and
/// counted, not shown from the first name's stand-in.
#[tokio::test(flavor = "current_thread")]
async fn another_port_of_a_bound_address_is_not_given_to_its_name_while_another_waits() -> Outcome {
    let (one, two) = (udp_echo().await?, udp_echo().await?);
    let mut settings = Settings::default();
    settings.names.insert("a.test".into(), one.ip());
    settings.names.insert("b.test".into(), one.ip());
    let tool = proxy(settings).await?;
    let (engine, tunnel) = engine(chain(tool.address))?;
    let a = stand_in(&tunnel, b"\x01a\x04test\x00").await?;
    let b = stand_in(&tunnel, b"\x01b\x04test\x00").await?;
    echoed(&tunnel, SocketAddr::from((a, one.port())), b"to a").await?;
    send(
        &tunnel,
        app(CHAINED_PORT),
        SocketAddr::from((b, two.port())),
        b"to b",
    )
    .await?;
    assert!(silent(&tunnel).await, "b's answer reached the app");
    assert_eq!(engine.counters()[UDP_UNMATCHED], 1);
    Ok(())
}

/// Two names the tool resolves to one address, the first bound on one port, both then asked on a second
/// port without identifiers: an answer there could be either name's, even the bound one's. Since unit
/// 9b the second name's datagram leaves by an association of its own, so that each answer reaches its
/// own name: the first's on the mapping's, as another port of its bound name, the second's on its own.
/// Before, both were dropped and counted.
#[tokio::test(flavor = "current_thread")]
async fn a_bound_name_and_another_asked_on_one_port_each_get_their_answer() -> Outcome {
    let one = udp_echo().await?;
    let second = UdpSocket::bind((one.ip(), 0)).await?;
    let two = second.local_addr()?;
    // It answers both datagrams once both came, so that both stand-ins wait when the answers come.
    tokio::spawn(async move {
        let mut buffer = [0u8; 64];
        let mut asked = Vec::new();
        while asked.len() < 2 {
            match second.recv_from(&mut buffer).await {
                Ok((n, relay)) => asked.push((buffer[..n].to_vec(), relay)),
                Err(_) => return,
            }
        }
        for (said, relay) in asked {
            let _ = second.send_to(&said, relay).await;
        }
    });
    let mut settings = Settings::default();
    settings.names.insert("a.test".into(), one.ip());
    settings.names.insert("b.test".into(), one.ip());
    let tool = proxy(settings).await?;
    let (engine, tunnel) = engine(chain(tool.address))?;
    let a = stand_in(&tunnel, b"\x01a\x04test\x00").await?;
    let b = stand_in(&tunnel, b"\x01b\x04test\x00").await?;
    echoed(&tunnel, SocketAddr::from((a, one.port())), b"to a").await?;
    for (to, said) in [(a, &b"a again"[..]), (b, b"to b")] {
        send(
            &tunnel,
            app(CHAINED_PORT),
            SocketAddr::from((to, two.port())),
            said,
        )
        .await?;
    }
    let both = HashSet::from([
        (SocketAddr::from((a, two.port())), b"a again".to_vec()),
        (SocketAddr::from((b, two.port())), b"to b".to_vec()),
    ]);
    assert_eq!(received(&tunnel, 2).await?, both);
    assert_eq!(tool.commands(), [3, 3]);
    assert_eq!(engine.counters()[UDP_UNMATCHED], 0);
    Ok(())
}

/// A name bound on one port, then asked on port 53 of the same address: there it is bound only by an
/// answer to the app's own query, not by anything else that comes from that port, which is counted as
/// carrying none of its identifiers (unmatched before unit 9b).
#[tokio::test(flavor = "current_thread")]
async fn a_bound_name_on_port_53_takes_only_an_answer_to_its_query() -> Outcome {
    let one = udp_echo().await?;
    let resolver = UdpSocket::bind((one.ip(), 0)).await?;
    let mut settings = Settings::default();
    settings.names.insert("echo.test".into(), one.ip());
    // The relay reaches port 53 of the name's address here, and names it as port 53.
    settings
        .remap
        .insert(SocketAddr::new(one.ip(), 53), resolver.local_addr()?);
    tokio::spawn(async move {
        let mut buffer = [0u8; 512];
        if let Ok((n, relay)) = resolver.recv_from(&mut buffer).await {
            let query = buffer[..n].to_vec();
            let _ = resolver.send_to(&dns_response(&query, 0x9999), relay).await;
            tokio::time::sleep(Duration::from_millis(100)).await;
            let _ = resolver.send_to(&dns_response(&query, 0x5152), relay).await;
        }
    });
    let tool = proxy(settings).await?;
    let (engine, tunnel) = engine(chain(tool.address))?;
    let at = stand_in(&tunnel, b"\x04echo\x04test\x00").await?;
    echoed(&tunnel, SocketAddr::from((at, one.port())), b"first port").await?;
    let asked = query(b"\x07example\x03com\x00", 16);
    send(
        &tunnel,
        app(CHAINED_PORT),
        SocketAddr::from((at, 53)),
        &asked,
    )
    .await?;
    let answer = receive(&tunnel).await?.ok_or("a datagram")?;
    assert_eq!(
        answer,
        (SocketAddr::from((at, 53)), dns_response(&asked, 0x5152))
    );
    let counters = engine.counters();
    assert_eq!(
        (counters[UDP_UNMATCHED], counters[UDP_UNIDENTIFIED]),
        (0, 1)
    );
    Ok(())
}

/// A DNS response under the ID `id` that names `address` `name` (in DNS's form) for 300 s.
fn named_response(id: u16, name: &[u8], address: [u8; 4]) -> Vec<u8> {
    let mut response = id.to_be_bytes().to_vec();
    response.extend_from_slice(&[0x81, 0x80, 0, 1, 0, 1, 0, 0, 0, 0]);
    response.extend_from_slice(name);
    response.extend_from_slice(&[0, 1, 0, 1, 0xc0, 0x0c, 0, 1, 0, 1, 0, 0, 1, 0x2c, 0, 4]);
    response.extend_from_slice(&address);
    response
}

/// Port 53 of an address a stand-in was bound to, which the app never asked anything, sends a DNS
/// response: it comes in as another port of that address, but the network part learns no name from it (second
/// review of unit 9, finding 4). The answer to a query the app then sends it does name; another unasked
/// response after it, once the app has sent there, still does not (fifth review, finding 2).
#[tokio::test(flavor = "current_thread")]
async fn a_flow_that_came_in_from_port_53_teaches_no_names() -> Outcome {
    let named = UdpSocket::bind("127.0.0.1:0").await?;
    let port = named.local_addr()?.port();
    let resolver = UdpSocket::bind("127.0.0.1:0").await?;
    let (elsewhere, also_elsewhere) = (udp_echo().await?, udp_echo().await?);
    let still_elsewhere = udp_echo().await?;
    let mut settings = Settings::default();
    settings
        .names
        .insert("a.test".into(), IpAddr::V4(Ipv4Addr::LOCALHOST));
    // The relay reaches port 53 of the name's address here, and names it as port 53; and the address
    // the forged answer names, here too, so that nothing leaves this computer.
    settings.remap.insert(
        SocketAddr::from(([127, 0, 0, 1], 53)),
        resolver.local_addr()?,
    );
    let forged = SocketAddr::from(([192, 0, 2, 77], 9));
    let answered = SocketAddr::from(([192, 0, 2, 88], 9));
    let later = SocketAddr::from(([192, 0, 2, 99], 9));
    settings.remap.insert(forged, elsewhere);
    settings.remap.insert(answered, also_elsewhere);
    settings.remap.insert(later, still_elsewhere);
    tokio::spawn(async move {
        let mut buffer = [0u8; 512];
        if let Ok((n, relay)) = named.recv_from(&mut buffer).await {
            let _ = named.send_to(&buffer[..n], relay).await;
            tokio::time::sleep(Duration::from_millis(100)).await;
            let unasked = named_response(0x1234, b"\x04evil\x04test\x00", [192, 0, 2, 77]);
            // Twice: the first opens the flow that came in, the second is an answer on it.
            for _ in 0..2 {
                let _ = resolver.send_to(&unasked, relay).await;
            }
        }
        if let Ok((_, relay)) = resolver.recv_from(&mut buffer).await {
            let id = u16::from_be_bytes([buffer[0], buffer[1]]);
            let asked = named_response(id, b"\x04good\x04test\x00", [192, 0, 2, 88]);
            let _ = resolver.send_to(&asked, relay).await;
            let unasked = named_response(id ^ 1, b"\x04late\x04test\x00", [192, 0, 2, 99]);
            let _ = resolver.send_to(&unasked, relay).await;
        }
    });
    let tool = proxy(settings).await?;
    let (engine, tunnel) = engine(chain(tool.address))?;
    let at = stand_in(&tunnel, b"\x01a\x04test\x00").await?;
    echoed(&tunnel, SocketAddr::from((at, port)), b"hello").await?;
    let port_53 = SocketAddr::from((at, 53));
    for _ in 0..2 {
        let (from, _) = receive(&tunnel).await?.ok_or("a datagram")?;
        assert_eq!(from, port_53, "came in from port 53");
    }
    send(
        &tunnel,
        app(CHAINED_PORT),
        port_53,
        &query(b"\x04good\x04test\x00", 1),
    )
    .await?;
    for _ in 0..2 {
        let (from, _) = receive(&tunnel).await?.ok_or("an answer")?;
        assert_eq!(from, port_53);
    }
    echoed(&tunnel, forged, b"to the address it named").await?;
    echoed(&tunnel, answered, b"to the address it was asked for").await?;
    echoed(&tunnel, later, b"to the address named after").await?;
    let learned: Vec<_> = engine
        .flows()
        .into_iter()
        .filter(|flow| [forged, answered, later].contains(&flow.destination))
        .map(|flow| flow.name)
        .collect();
    assert_eq!(learned, [None, Some("good.test".into()), None]);
    Ok(())
}

/// A direct app's mapping, then a chain that takes the app: what its server sends afterwards no longer
/// comes in on the direct path (the second review of unit 9's M12).
#[tokio::test(flavor = "current_thread")]
async fn nothing_comes_in_on_a_direct_mapping_once_the_chain_takes_its_app() -> Outcome {
    let server = UdpSocket::bind("127.0.0.1:0").await?;
    let at = server.local_addr()?;
    let (go, later) = oneshot::channel::<()>();
    tokio::spawn(async move {
        let mut buffer = [0u8; 64];
        if let Ok((n, mapped)) = server.recv_from(&mut buffer).await {
            let _ = server.send_to(&buffer[..n], mapped).await;
            if later.await.is_ok() {
                let _ = server.send_to(b"late", mapped).await;
            }
        }
    });
    let tool = proxy(Settings::default()).await?;
    let (engine, tunnel) = engine(chain(tool.address))?;
    send(&tunnel, app(DIRECT_PORT), at, b"direct").await?;
    receive(&tunnel).await?.ok_or("a datagram")?;
    let mut both = chain(tool.address);
    both.apps = Some(HashSet::from([CHAINED, DIRECT]));
    engine.chain(Some(both));
    go.send(()).map_err(|()| "the server is gone")?;
    assert!(
        silent(&tunnel).await,
        "an answer came in on the direct path"
    );
    Ok(())
}

/// A server that answers each datagram with the port it came from, in two bytes, as a STUN server
/// tells a client its mapped port.
async fn port_reporter() -> io::Result<SocketAddr> {
    let socket = UdpSocket::bind("127.0.0.1:0").await?;
    let at = socket.local_addr()?;
    tokio::spawn(async move {
        let mut buffer = [0u8; 64];
        while let Ok((_, from)) = socket.recv_from(&mut buffer).await {
            let _ = socket.send_to(&from.port().to_be_bytes(), from).await;
        }
    });
    Ok(at)
}

/// A mapping ends when Android hands its port to another app: the new app's first new destination
/// opens a mapping of its own, from another port (ADR 0044, decision 1; the second review's M19).
#[tokio::test(flavor = "current_thread")]
async fn a_mapping_ends_when_its_port_is_another_apps() -> Outcome {
    const PORT: u16 = 50_003;
    const ANOTHER: u32 = 10_500;
    let (first, second) = (port_reporter().await?, port_reporter().await?);
    let tool = proxy(Settings::default()).await?;
    let owners = Arc::new(Owners::default());
    owners.set(PORT, Some(DIRECT));
    let (engine, tunnel) = engine_with(chain(tool.address), &quick_reask(), owners.clone())?;
    let mut seen = Vec::new();
    for (server, uid) in [(first, DIRECT), (second, ANOTHER)] {
        // A handover less than `udp_reask` after an answer would drop what came near it.
        tokio::time::sleep(Duration::from_millis(150)).await;
        owners.set(PORT, Some(uid));
        send(&tunnel, app(PORT), server, b"which port?").await?;
        let (_, answer) = receive(&tunnel).await?.ok_or("a datagram")?;
        seen.push(u16::from_be_bytes([answer[0], answer[1]]));
    }
    assert_ne!(
        seen[0], seen[1],
        "the other app left from the first app's port"
    );
    assert_eq!(engine.counters()[UDP_MAPPINGS], 2);
    Ok(())
}

/// A relay that names an answer by a name the app never asked for: it is dropped and counted, not shown
/// from another name's stand-in (the second review of unit 9's M21).
#[tokio::test(flavor = "current_thread")]
async fn an_answer_named_by_a_name_nobody_asked_for_is_dropped() -> Outcome {
    let echo = udp_echo().await?;
    let mut settings = Settings {
        answer_name: Some("other.test".into()),
        ..Settings::default()
    };
    settings.names.insert("echo.test".into(), echo.ip());
    let tool = proxy(settings).await?;
    let (engine, tunnel) = engine(chain(tool.address))?;
    let at = SocketAddr::from((
        stand_in(&tunnel, b"\x04echo\x04test\x00").await?,
        echo.port(),
    ));
    send(&tunnel, app(CHAINED_PORT), at, b"hello").await?;
    assert!(
        silent(&tunnel).await,
        "an answer under another name reached the app"
    );
    assert_eq!(engine.counters()[UDP_FILTERED], 1);
    Ok(())
}

/// A direct app's lookup still waits for its answer when Android hands its port to a chained app: after
/// a silence, the chained app's lookup from that port asks Android again, and goes through the tool,
/// not to the network's resolver (third review of unit 9, finding 1).
#[tokio::test(flavor = "current_thread")]
async fn a_lookup_on_a_port_handed_to_a_chained_app_stays_off_the_network() -> Outcome {
    const PORT: u16 = 50_100;
    let tool = proxy(Settings::default()).await?;
    let owners = Arc::new(Owners::default());
    owners.set(PORT, Some(DIRECT));
    let (engine, tunnel) = engine_with(chain(tool.address), &quick_reask(), owners.clone())?;
    let (dns, heard) = deaf_resolver(&engine).await?;
    send(
        &tunnel,
        app(PORT),
        dns,
        &query(b"\x06before\x04test\x00", 1),
    )
    .await?;
    tokio::time::sleep(Duration::from_millis(300)).await;
    owners.set(PORT, Some(CHAINED));
    send(
        &tunnel,
        app(PORT),
        dns,
        &query(b"\x07private\x04test\x00", 1),
    )
    .await?;
    let (from, answer) = receive(&tunnel).await?.ok_or("an answer")?;
    assert_eq!(from, dns);
    let read = dns::response(&answer).ok_or("a response")?;
    assert!(
        matches!(read.addresses[..], [(IpAddr::V4(_), 0)]),
        "not the network part's stand-in: {:?}",
        read.addresses
    );
    assert!(
        !heard_private(&heard),
        "the lookup reached the network's resolver"
    );
    Ok(())
}

/// A chained app's flow of lookups still owes an answer, from a resolver through the tool that takes its
/// time, when Android hands its port to the tool itself: after a silence, the tool's lookup asks Android
/// again and goes to the network's resolver, not answered through the chain under the chained app (third
/// review of unit 9, finding 2).
#[tokio::test(flavor = "current_thread")]
async fn a_lookup_on_a_port_handed_from_a_chained_app_leaves_its_way() -> Outcome {
    const PORT: u16 = 50_101;
    // The resolver the tool reaches for a chained app's other questions holds them unanswered.
    let slow = TcpListener::bind("127.0.0.1:0").await?;
    let mut settings = Settings::default();
    settings
        .remap
        .insert(SocketAddr::from(([9, 9, 9, 10], 53)), slow.local_addr()?);
    tokio::spawn(async move {
        let mut held = Vec::new();
        while let Ok((connection, _)) = slow.accept().await {
            held.push(connection);
        }
    });
    let tool = proxy(settings).await?;
    let owners = Arc::new(Owners::default());
    owners.set(PORT, Some(CHAINED));
    let (engine, tunnel) = engine_with(chain(tool.address), &quick_reask(), owners.clone())?;
    let (dns, heard) = deaf_resolver(&engine).await?;
    send(
        &tunnel,
        app(PORT),
        dns,
        &query(b"\x07chained\x04test\x00", 16),
    )
    .await?;
    tokio::time::sleep(Duration::from_millis(300)).await;
    owners.set(PORT, Some(TOOL));
    send(
        &tunnel,
        app(PORT),
        dns,
        &query(b"\x07private\x04test\x00", 1),
    )
    .await?;
    assert!(
        silent(&tunnel).await,
        "the tool's lookup was answered through the chain"
    );
    assert!(
        heard_private(&heard),
        "the tool's lookup did not reach the resolver"
    );
    Ok(())
}

/// A chained app's flow of lookups ends once its last lookup has its answer, as a direct one does: the
/// next lookup from that port, at once and from the tool now, asks Android again (third review of unit 9,
/// finding 2).
#[tokio::test(flavor = "current_thread")]
async fn a_chained_apps_flow_of_lookups_ends_with_its_last_answer() -> Outcome {
    const PORT: u16 = 50_102;
    let tool = proxy(Settings::default()).await?;
    let owners = Arc::new(Owners::default());
    owners.set(PORT, Some(CHAINED));
    let (engine, tunnel) = engine_with(chain(tool.address), &Limits::default(), owners.clone())?;
    let (dns, heard) = deaf_resolver(&engine).await?;
    send(
        &tunnel,
        app(PORT),
        dns,
        &query(b"\x07chained\x04test\x00", 1),
    )
    .await?;
    receive(&tunnel).await?.ok_or("the chained app's answer")?;
    owners.set(PORT, Some(TOOL));
    send(
        &tunnel,
        app(PORT),
        dns,
        &query(b"\x07private\x04test\x00", 1),
    )
    .await?;
    assert!(
        silent(&tunnel).await,
        "the tool's lookup was answered through the chain"
    );
    assert!(
        heard_private(&heard),
        "the tool's lookup did not reach the resolver"
    );
    Ok(())
}

/// A direct app's two lookups still wait when the chain takes it, and its next lookup opens a flow on
/// the new route: the old flow still hands the app both answers it owes (third review of unit 9,
/// finding 4).
#[tokio::test(flavor = "current_thread")]
async fn a_flow_of_lookups_that_gave_way_hands_over_every_answer_it_owes() -> Outcome {
    let tool = proxy(Settings::default()).await?;
    let (engine, tunnel) = engine(chain(tool.address))?;
    let resolver = UdpSocket::bind("127.0.0.1:0").await?;
    let port = resolver.local_addr()?.port();
    engine.network_changed(Some(IpAddr::V4(Ipv4Addr::LOCALHOST)), false);
    let dns = SocketAddr::from((Addresses::COMMON.dns4, port));
    let (go, later) = oneshot::channel::<()>();
    tokio::spawn(async move {
        let mut buffer = [0u8; 512];
        let mut asked = Vec::new();
        while asked.len() < 2 {
            match resolver.recv_from(&mut buffer).await {
                Ok((n, from)) => asked.push((buffer[..n].to_vec(), from)),
                Err(_) => return,
            }
        }
        if later.await.is_ok() {
            for (query, from) in asked {
                let _ = resolver.send_to(&dns_response(&query, 0x5152), from).await;
            }
        }
    });
    send(
        &tunnel,
        app(DIRECT_PORT),
        dns,
        &query(b"\x03one\x04test\x00", 16),
    )
    .await?;
    send(
        &tunnel,
        app(DIRECT_PORT),
        dns,
        &query(b"\x03two\x04test\x00", 16),
    )
    .await?;
    tokio::time::sleep(Duration::from_millis(200)).await;
    let mut both = chain(tool.address);
    both.apps = Some(HashSet::from([CHAINED, DIRECT]));
    engine.chain(Some(both));
    send(
        &tunnel,
        app(DIRECT_PORT),
        dns,
        &query(b"\x05three\x04test\x00", 1),
    )
    .await?;
    receive(&tunnel).await?.ok_or("the chained answer")?;
    go.send(()).map_err(|()| "the resolver is gone")?;
    let seen = everything(&tunnel).await;
    assert_eq!(seen.len(), 2, "answers to the two earlier lookups");
    Ok(())
}

/// The UIDs of the UDP flows the engine kept to `destination`, oldest first.
fn uids_to(engine: &Engine, destination: SocketAddr) -> Vec<Option<u32>> {
    engine
        .flows()
        .into_iter()
        .filter(|flow| flow.protocol == packet::UDP && flow.destination == destination)
        .map(|flow| flow.uid)
        .collect()
}

/// Without a chain too, a port Android hands to another app, after a silence, to a destination the old
/// app sent to: the new app's datagram asks Android again and leaves through a mapping of its own,
/// logged under it (third review of unit 9, finding 5; ADR 0044, decision 1).
#[tokio::test(flavor = "current_thread")]
async fn a_port_handed_to_another_app_is_logged_under_it_without_a_chain() -> Outcome {
    const PORT: u16 = 50_104;
    const ANOTHER: u32 = 10_500;
    let server = port_reporter().await?;
    let tool = proxy(Settings::default()).await?;
    let owners = Arc::new(Owners::default());
    owners.set(PORT, Some(DIRECT));
    let (engine, tunnel) = engine_with(chain(tool.address), &quick_reask(), owners.clone())?;
    engine.chain(None);
    let mut seen = Vec::new();
    for (uid, said) in [(DIRECT, &b"first app"[..]), (ANOTHER, b"second app")] {
        owners.set(PORT, Some(uid));
        send(&tunnel, app(PORT), server, said).await?;
        let (_, answer) = receive(&tunnel).await?.ok_or("a datagram")?;
        seen.push(u16::from_be_bytes([answer[0], answer[1]]));
        tokio::time::sleep(Duration::from_millis(300)).await;
    }
    assert_ne!(
        seen[0], seen[1],
        "the second app left from the first app's port"
    );
    assert_eq!(uids_to(&engine, server), [Some(DIRECT), Some(ANOTHER)]);
    Ok(())
}

/// An app socket whose app Android cannot name is logged as unknown, even when Android named it before,
/// never under the app it had (third review of unit 9, finding 5). Without a chain, it still reaches its
/// destination.
#[tokio::test(flavor = "current_thread")]
async fn an_app_android_cannot_name_is_logged_as_unknown() -> Outcome {
    const PORT: u16 = 50_105;
    let (first, second) = (udp_echo().await?, udp_echo().await?);
    let tool = proxy(Settings::default()).await?;
    let owners = Arc::new(Owners::default());
    owners.set(PORT, Some(DIRECT));
    let (engine, tunnel) = engine_with(chain(tool.address), &quick_reask(), owners.clone())?;
    engine.chain(None);
    send(&tunnel, app(PORT), first, b"named").await?;
    receive(&tunnel).await?.ok_or("a datagram")?;
    tokio::time::sleep(Duration::from_millis(150)).await;
    owners.set(PORT, None);
    send(&tunnel, app(PORT), second, b"unnamed").await?;
    let answer = receive(&tunnel).await?.ok_or("a datagram")?;
    assert_eq!(answer, (second, b"unnamed".to_vec()));
    assert_eq!(uids_to(&engine, second), [None]);
    Ok(())
}

/// Under a relay that gives back the name, a stand-in's answer by name stops it waiting: a stranger that
/// later reaches the relay from its port, at an address the app never saw, does not take it (third review
/// of unit 9, finding 3).
#[tokio::test(flavor = "current_thread")]
async fn a_stand_in_answered_by_name_waits_no_more() -> Outcome {
    let (echo, stranger) = udp_echo_beside().await?;
    let mut settings = Settings {
        headers: Headers::Name,
        ..Settings::default()
    };
    settings.names.insert("echo.test".into(), echo.ip());
    let tool = proxy(settings).await?;
    let (engine, tunnel) = engine(chain(tool.address))?;
    let at = SocketAddr::from((
        stand_in(&tunnel, b"\x04echo\x04test\x00").await?,
        echo.port(),
    ));
    echoed(&tunnel, at, b"by name").await?;
    let relay = *tool.relays().first().ok_or("a relay")?;
    stranger.send_to(b"from a stranger", relay).await?;
    assert!(silent(&tunnel).await, "the stranger took the stand-in");
    assert_eq!(engine.counters()[UDP_FILTERED], 1);
    Ok(())
}

/// A stand-in on port 53 that the app sends ten queries before the first answer comes: the answer to
/// the first of them still binds it (third review of unit 9, finding 6).
#[tokio::test(flavor = "current_thread")]
async fn a_burst_of_lookups_before_the_first_answer_still_binds() -> Outcome {
    const BURST: usize = 10;
    let resolver = UdpSocket::bind("127.0.0.1:0").await?;
    let named = SocketAddr::from(([192, 0, 2, 53], 53));
    let mut settings = Settings::default();
    settings.names.insert("dns.test".into(), named.ip());
    settings.remap.insert(named, resolver.local_addr()?);
    // It answers the first query, once all of them came.
    tokio::spawn(async move {
        let mut buffer = [0u8; 512];
        let mut first = None;
        for _ in 0..BURST {
            match resolver.recv_from(&mut buffer).await {
                Ok((n, relay)) => {
                    first.get_or_insert((buffer[..n].to_vec(), relay));
                }
                Err(_) => return,
            }
        }
        if let Some((query, relay)) = first {
            let _ = resolver.send_to(&dns_response(&query, 0x5152), relay).await;
        }
    });
    let tool = proxy(settings).await?;
    let (_engine, tunnel) = engine(chain(tool.address))?;
    let at = SocketAddr::from((stand_in(&tunnel, b"\x03dns\x04test\x00").await?, 53));
    let mut queries = Vec::new();
    for label in b'a'..b'a' + 10 {
        let mut name = vec![1, label];
        name.extend_from_slice(b"\x04test\x00");
        queries.push(query(&name, 1));
    }
    for asked in &queries {
        send(&tunnel, app(CHAINED_PORT), at, asked).await?;
    }
    let answer = receive(&tunnel).await?.ok_or("an answer")?;
    assert_eq!(answer, (at, dns_response(&queries[0], 0x5152)));
    Ok(())
}

/// Once the chain lets a chained app go, what its server sends afterwards no longer comes in through the
/// old tool's relay: the tool's counterpart of the direct path's guard (the third review's r4).
#[tokio::test(flavor = "current_thread")]
async fn nothing_comes_in_through_the_old_relay_once_the_chain_lets_the_app_go() -> Outcome {
    let server = UdpSocket::bind("127.0.0.1:0").await?;
    let at = server.local_addr()?;
    let (go, later) = oneshot::channel::<()>();
    tokio::spawn(async move {
        let mut buffer = [0u8; 64];
        if let Ok((n, relay)) = server.recv_from(&mut buffer).await {
            let _ = server.send_to(&buffer[..n], relay).await;
            if later.await.is_ok() {
                let _ = server.send_to(b"late", relay).await;
            }
        }
    });
    let tool = proxy(Settings::default()).await?;
    let (engine, tunnel) = engine(chain(tool.address))?;
    send(&tunnel, app(CHAINED_PORT), at, b"chained").await?;
    receive(&tunnel).await?.ok_or("a datagram")?;
    engine.chain(None);
    go.send(()).map_err(|()| "the server is gone")?;
    assert!(
        silent(&tunnel).await,
        "an answer came in through the old relay"
    );
    Ok(())
}

/// One name the tool reached at two addresses: the stand-in bound on one port to the first, on another
/// to the second. The first address's answer on the second port could be the name's at either address:
/// it is dropped and counted, not given to the stand-in bound there to the other (the guard in
/// `Mapping::come_in`).
#[tokio::test(flavor = "current_thread")]
async fn an_answer_on_a_port_bound_to_another_address_is_dropped() -> Outcome {
    let first = udp_echo().await?;
    // The second port: asked at the first address, answered from the second.
    let (asked, answering) = same_port().await?;
    let port = asked.local_addr()?.port();
    tokio::spawn(async move {
        let mut buffer = [0u8; 64];
        if let Ok((n, relay)) = asked.recv_from(&mut buffer).await {
            let _ = answering.send_to(&buffer[..n], relay).await;
            tokio::time::sleep(Duration::from_millis(100)).await;
            let _ = asked.send_to(b"from the first address", relay).await;
        }
    });
    let mut settings = Settings::default();
    settings.names.insert("echo.test".into(), first.ip());
    let tool = proxy(settings).await?;
    let (engine, tunnel) = engine(chain(tool.address))?;
    let at = stand_in(&tunnel, b"\x04echo\x04test\x00").await?;
    echoed(&tunnel, SocketAddr::from((at, first.port())), b"first port").await?;
    echoed(&tunnel, SocketAddr::from((at, port)), b"second port").await?;
    assert!(
        silent(&tunnel).await,
        "an answer reached the app from the other address's port"
    );
    assert_eq!(engine.counters()[UDP_UNMATCHED], 1);
    Ok(())
}

/// A mapping's flows that came in, silent for longer than `udp_idle` while the mapping lives on, end,
/// and make room under the cap for others, also those the app answered (sixth review of unit 9, finding
/// 3).
#[tokio::test(flavor = "current_thread")]
async fn flows_that_came_in_and_ended_make_room_for_others() -> Outcome {
    let server = UdpSocket::bind("127.0.0.1:0").await?;
    let at = server.local_addr()?;
    let mut ports = Vec::new();
    for _ in 0..70 {
        ports.push(UdpSocket::bind("127.0.0.1:0").await?);
    }
    let (go, later) = oneshot::channel::<()>();
    tokio::spawn(async move {
        let mut buffer = [0u8; 64];
        if let Ok((_, mapped)) = server.recv_from(&mut buffer).await {
            for port in &ports[..64] {
                let _ = port.send_to(b"came in", mapped).await;
            }
            if later.await.is_ok() {
                for port in &ports[64..] {
                    let _ = port.send_to(b"came in later", mapped).await;
                }
            }
        }
    });
    let tool = proxy(Settings::default()).await?;
    let limits = Limits {
        udp_idle: Duration::from_secs(1),
        ..Limits::default()
    };
    let (engine, tunnel) = engine_with(chain(tool.address), &limits, Arc::new(ByPort))?;
    send(&tunnel, app(DIRECT_PORT), at, b"hello").await?;
    let seen = everything(&tunnel).await;
    assert_eq!(seen.len(), 64);
    for (from, _) in &seen {
        send(&tunnel, app(DIRECT_PORT), *from, b"an answer").await?;
    }
    // The app keeps its mapping alive while the flows that came in fall silent and end.
    for _ in 0..8 {
        send(&tunnel, app(DIRECT_PORT), at, b"still here").await?;
        tokio::time::sleep(Duration::from_millis(300)).await;
    }
    go.send(()).map_err(|()| "the server is gone")?;
    assert_eq!(everything(&tunnel).await.len(), 6, "ports let in again");
    assert_eq!(engine.counters()[UDP_CAME_IN_CAPPED], 0);
    Ok(())
}

/// A stand-in that ended, silent, while its mapping lived on, and that the app asks again: its address is
/// forgotten with it, so the answer binds it anew.
#[tokio::test(flavor = "current_thread")]
async fn a_stand_in_that_ended_is_bound_anew() -> Outcome {
    let named = udp_echo().await?;
    // Another destination at another address: one the app sent to itself would take the stand-in's
    // answers as its own other port's.
    let elsewhere = UdpSocket::bind("127.0.0.2:0").await?;
    let other = elsewhere.local_addr()?;
    tokio::spawn(async move {
        let mut buffer = [0u8; 64];
        while let Ok((n, from)) = elsewhere.recv_from(&mut buffer).await {
            let _ = elsewhere.send_to(&buffer[..n], from).await;
        }
    });
    let mut settings = Settings::default();
    settings.names.insert("echo.test".into(), named.ip());
    let tool = proxy(settings).await?;
    let limits = Limits {
        udp_idle: Duration::from_secs(1),
        ..Limits::default()
    };
    let (_engine, tunnel) = engine_with(chain(tool.address), &limits, Arc::new(ByPort))?;
    let at = SocketAddr::from((
        stand_in(&tunnel, b"\x04echo\x04test\x00").await?,
        named.port(),
    ));
    echoed(&tunnel, at, b"by name").await?;
    for _ in 0..8 {
        echoed(&tunnel, other, b"the mapping lives on").await?;
        tokio::time::sleep(Duration::from_millis(300)).await;
    }
    echoed(&tunnel, at, b"by name again").await?;
    Ok(())
}

/// A mapping that the chain, set again, sends another way ends at once, with its task: the old tool's
/// relay is let go, not kept until the mapping falls silent.
#[tokio::test(flavor = "current_thread")]
async fn a_mapping_ended_by_a_new_chain_lets_the_old_relay_go() -> Outcome {
    let echo = udp_echo().await?;
    let (first, second) = (
        proxy(Settings::default()).await?,
        proxy(Settings::default()).await?,
    );
    let (engine, tunnel) = engine(chain(first.address))?;
    echoed(&tunnel, echo, b"one").await?;
    assert_eq!(first.open_relays(), 1);
    engine.chain(Some(chain(second.address)));
    echoed(&tunnel, echo, b"two").await?;
    tokio::time::sleep(Duration::from_millis(200)).await;
    assert_eq!(first.open_relays(), 0, "the old tool's relay is still open");
    Ok(())
}

/// The chain set again with other credentials for the same tool: a mapping through it ends, and the
/// next datagram asks for a relay with the new ones, which this tool refuses.
#[tokio::test(flavor = "current_thread")]
async fn new_credentials_for_the_tool_move_a_mapping() -> Outcome {
    let echo = udp_echo().await?;
    let settings = Settings {
        password: Some((b"datapavan".to_vec(), b"secret".to_vec())),
        ..Settings::default()
    };
    let tool = proxy(settings).await?;
    let with = |password: &[u8]| {
        let mut chained = chain(tool.address);
        chained.credentials = datapavan_net::socks5::Credentials::new(b"datapavan", password);
        chained
    };
    let (engine, tunnel) = engine(with(b"secret"))?;
    echoed(&tunnel, echo, b"right password").await?;
    engine.chain(Some(with(b"wrong")));
    send(&tunnel, app(CHAINED_PORT), echo, b"wrong password").await?;
    assert_eq!(receive(&tunnel).await?, None, "an ICMP error, no echo");
    Ok(())
}

/// A tool whose relay gives a stand-in's answer from an address that happens to be the stand-in itself,
/// as a tool's own fake address from the same range can: the stand-in is bound to it, and waits no
/// more, so a stranger on its port does not take it.
#[tokio::test(flavor = "current_thread")]
async fn a_stand_in_answered_from_its_own_address_waits_no_more() -> Outcome {
    let (echo, stranger) = udp_echo_beside().await?;
    // The stand-in first, since it is another in each run; then the tool that uses the same address.
    let before = proxy(Settings::default()).await?;
    let (engine, tunnel) = engine(chain(before.address))?;
    let at = SocketAddr::from((
        stand_in(&tunnel, b"\x04echo\x04test\x00").await?,
        echo.port(),
    ));
    let mut settings = Settings::default();
    settings.names.insert("echo.test".into(), echo.ip());
    settings.remap.insert(at, echo);
    let tool = proxy(settings).await?;
    engine.chain(Some(chain(tool.address)));
    echoed(&tunnel, at, b"by name").await?;
    let relay = *tool.relays().first().ok_or("a relay")?;
    stranger.send_to(b"from a stranger", relay).await?;
    assert!(silent(&tunnel).await, "the stranger took the stand-in");
    assert_eq!(engine.counters()[UDP_FILTERED], 1);
    Ok(())
}

/// What a scripted relay heard: the engine's address and each datagram, header and all.
type Script = tokio::sync::mpsc::UnboundedReceiver<(SocketAddr, Vec<u8>)>;

/// A tool whose proxy grants every `UDP ASSOCIATE` one relay, which hands the test what the engine sends
/// it and sends the engine whatever header the test writes: the proxy's address, the relay, and what
/// it heard.
async fn scripted() -> io::Result<(SocketAddr, Arc<UdpSocket>, Script)> {
    let listener = TcpListener::bind("127.0.0.1:0").await?;
    let proxy = listener.local_addr()?;
    let relay = Arc::new(UdpSocket::bind("127.0.0.1:0").await?);
    let at = relay.local_addr()?;
    tokio::spawn(async move {
        while let Ok((mut client, _)) = listener.accept().await {
            tokio::spawn(async move {
                // The greeting, no password, then a request for an IPv4 or IPv6 address.
                let mut head = [0u8; 2];
                if client.read_exact(&mut head).await.is_err() {
                    return;
                }
                let mut methods = vec![0u8; usize::from(head[1])];
                let _ = client.read_exact(&mut methods).await;
                let _ = client.write_all(&[5, 0]).await;
                let mut request = [0u8; 4];
                let _ = client.read_exact(&mut request).await;
                let rest = match request[3] {
                    1 => 6,
                    4 => 18,
                    _ => return,
                };
                let mut skip = vec![0u8; rest];
                let _ = client.read_exact(&mut skip).await;
                let mut reply = vec![5, 0, 0];
                reply.extend_from_slice(&header_by_address(at)[3..]);
                let _ = client.write_all(&reply).await;
                let mut byte = [0u8; 1];
                while matches!(client.read(&mut byte).await, Ok(n) if n > 0) {}
            });
        }
    });
    let (tell, heard) = tokio::sync::mpsc::unbounded_channel();
    let reader = Arc::clone(&relay);
    tokio::spawn(async move {
        let mut buffer = vec![0u8; 65_535];
        while let Ok((n, from)) = reader.recv_from(&mut buffer).await {
            let _ = tell.send((from, buffer[..n].to_vec()));
        }
    });
    Ok((proxy, relay, heard))
}

/// A relay's header naming `name` and `port`.
fn header_by_name(name: &str, port: u16) -> Vec<u8> {
    let mut out = vec![0, 0, 0, 3, u8::try_from(name.len()).unwrap_or(0)];
    out.extend_from_slice(name.as_bytes());
    out.extend_from_slice(&port.to_be_bytes());
    out
}

/// A relay's header naming the address `from`.
fn header_by_address(from: SocketAddr) -> Vec<u8> {
    let mut out = vec![0, 0, 0];
    match from {
        SocketAddr::V4(v4) => {
            out.push(1);
            out.extend_from_slice(&v4.ip().octets());
        }
        SocketAddr::V6(v6) => {
            out.push(4);
            out.extend_from_slice(&v6.ip().octets());
        }
    }
    out.extend_from_slice(&from.port().to_be_bytes());
    out
}

/// A datagram from the relay: `header`, then `payload`.
fn relayed(header: Vec<u8>, payload: &[u8]) -> Vec<u8> {
    let mut out = header;
    out.extend_from_slice(payload);
    out
}

/// The next datagram the scripted relay heard: the engine's address.
async fn heard_from_engine(script: &mut Script) -> Result<SocketAddr, Box<dyn std::error::Error>> {
    let (engine_at, _) = tokio::time::timeout(Duration::from_secs(5), script.recv())
        .await?
        .ok_or("the relay heard nothing")?;
    Ok(engine_at)
}

/// A relay that answers by name gives another port of a stand-in's name: a flow that came in. The app
/// asked it nothing, so it waits for no first answer, and a stranger that later reaches the relay from
/// that port does not take it (fourth review of unit 9, finding 1).
#[tokio::test(flavor = "current_thread")]
async fn a_flow_that_came_in_by_name_is_not_taken_by_a_stranger() -> Outcome {
    let (proxy, relay, mut script) = scripted().await?;
    let (engine, tunnel) = engine(chain(proxy))?;
    let a = stand_in(&tunnel, b"\x01a\x04test\x00").await?;
    send(
        &tunnel,
        app(CHAINED_PORT),
        SocketAddr::from((a, 443)),
        b"hello",
    )
    .await?;
    let engine_at = heard_from_engine(&mut script).await?;
    for (port, said) in [(443, &b"by name"[..]), (5_000, b"another port by name")] {
        let answer = relayed(header_by_name("a.test", port), said);
        relay.send_to(&answer, engine_at).await?;
        let got = receive(&tunnel).await?;
        assert_eq!(got, Some((SocketAddr::from((a, port)), said.to_vec())));
    }
    let stranger = SocketAddr::from(([203, 0, 113, 66], 5_000));
    let forged = relayed(header_by_address(stranger), b"from a stranger");
    relay.send_to(&forged, engine_at).await?;
    assert!(
        silent(&tunnel).await,
        "the stranger took the flow that came in"
    );
    assert_eq!(engine.counters()[UDP_FILTERED], 1);
    Ok(())
}

/// A flow that came in by name does not stand beside a stand-in the app did ask on that port: the
/// stand-in alone takes its first answer (fourth review of unit 9, finding 1).
#[tokio::test(flavor = "current_thread")]
async fn a_flow_that_came_in_by_name_does_not_block_an_asked_stand_in() -> Outcome {
    let (proxy, relay, mut script) = scripted().await?;
    let (_engine, tunnel) = engine(chain(proxy))?;
    let a = stand_in(&tunnel, b"\x01a\x04test\x00").await?;
    let b = stand_in(&tunnel, b"\x01b\x04test\x00").await?;
    send(
        &tunnel,
        app(CHAINED_PORT),
        SocketAddr::from((a, 443)),
        b"hello",
    )
    .await?;
    let engine_at = heard_from_engine(&mut script).await?;
    for (port, said) in [(443, &b"a by name"[..]), (3_478, b"a's other port")] {
        let answer = relayed(header_by_name("a.test", port), said);
        relay.send_to(&answer, engine_at).await?;
        receive(&tunnel).await?.ok_or("a datagram")?;
    }
    let to_b = SocketAddr::from((b, 3_478));
    send(&tunnel, app(CHAINED_PORT), to_b, b"to b").await?;
    heard_from_engine(&mut script).await?;
    let b_server = SocketAddr::from(([198, 51, 100, 7], 3_478));
    let answer = relayed(header_by_address(b_server), b"b's answer");
    relay.send_to(&answer, engine_at).await?;
    assert_eq!(
        receive(&tunnel).await?,
        Some((to_b, b"b's answer".to_vec()))
    );
    Ok(())
}

/// Waits until the engine keeps a UDP flow to `destination`: until Android named its app and its way
/// opened.
async fn until_a_flow_to(engine: &Engine, destination: SocketAddr) -> Outcome {
    let until = tokio::time::Instant::now() + Duration::from_secs(5);
    while !engine
        .flows()
        .iter()
        .any(|flow| flow.protocol == packet::UDP && flow.destination == destination)
    {
        if tokio::time::Instant::now() > until {
            return Err(format!("no flow to {destination}").into());
        }
        tokio::time::sleep(Duration::from_millis(5)).await;
    }
    Ok(())
}

/// What [`a_bound_name_beside_a_silent_one`] sets up: the engine, the tunnel, both stand-ins, and the
/// tool and the silent server, which must live as long as the test.
type BesideASilentOne = (
    Engine,
    UnixDatagram,
    (SocketAddr, SocketAddr),
    (common::Proxy, UdpSocket),
);

/// A bound name `a` and a second name `b` on its port whose server never answers; `contest` is
/// `Limits::udp_contest`.
async fn a_bound_name_beside_a_silent_one(
    contest: Duration,
) -> Result<BesideASilentOne, Box<dyn std::error::Error>> {
    let (echo, quiet) = udp_echo_beside().await?;
    let mut settings = Settings::default();
    settings.names.insert("a.test".into(), echo.ip());
    settings
        .names
        .insert("b.test".into(), IpAddr::V4(Ipv4Addr::new(127, 0, 0, 2)));
    let tool = proxy(settings).await?;
    let limits = Limits {
        udp_contest: contest,
        ..Limits::default()
    };
    let (engine, tunnel) = engine_with(chain(tool.address), &limits, Arc::new(ByPort))?;
    let a = SocketAddr::from((stand_in(&tunnel, b"\x01a\x04test\x00").await?, echo.port()));
    let b = SocketAddr::from((stand_in(&tunnel, b"\x01b\x04test\x00").await?, echo.port()));
    echoed(&tunnel, a, b"bound").await?;
    Ok((engine, tunnel, (a, b), (tool, quiet)))
}

/// Sends `a` a datagram every 200 ms, and `b` one too when `retry`, for 4 s: which ticks `a` answered,
/// each with the time from `since` to its answer.
async fn ticks_answered(
    tunnel: &UnixDatagram,
    (a, b): (SocketAddr, SocketAddr),
    (retry, since): (bool, std::time::Instant),
) -> Result<Vec<(u8, Duration)>, Box<dyn std::error::Error>> {
    let mut answered = Vec::new();
    for tick in 0..20u8 {
        if retry {
            send(tunnel, app(CHAINED_PORT), b, b"retry").await?;
        }
        send(tunnel, app(CHAINED_PORT), a, &[tick]).await?;
        let mut buffer = [0u8; 2048];
        let got = tokio::time::timeout(Duration::from_millis(200), tunnel.recv(&mut buffer)).await;
        if matches!(got, Ok(Ok(_))) {
            answered.push((tick, since.elapsed()));
        }
    }
    Ok(answered)
}

/// Whether `answered`, from [`ticks_answered`], shows a cut of `contest` from `since`: no answer in the
/// first tick, nor before `contest` had passed since the app first sent to the second name, which made
/// its contest begin no earlier; some answer after it. Load can only make the first answer later.
fn cut_for(answered: &[(u8, Duration)], contest: Duration) -> Outcome {
    let &(tick, after) = answered
        .first()
        .ok_or("the bound name never got its answers back")?;
    assert!(tick > 0, "an answer came while b contested: {answered:?}");
    assert!(
        after >= contest,
        "the cut lasted only {after:?}: {answered:?}"
    );
    Ok(())
}

/// One datagram to a second name on a bound stand-in's port, never answered: the bound stand-in's
/// answers, which could be the second name's, are dropped while it contests the port, for
/// `Limits::udp_contest`, and then reach the app again (fourth review of unit 9, finding 2). The ticks
/// start once the second name is a flow, so that its contest has surely begun (fifth review, finding 4),
/// and the first answer comes no sooner than the contest's length (sixth review, finding 5).
#[tokio::test(flavor = "current_thread")]
async fn an_unanswered_name_cuts_a_bound_one_only_for_a_while() -> Outcome {
    let contest = Duration::from_secs(2);
    let (engine, tunnel, (a, b), _kept) = a_bound_name_beside_a_silent_one(contest).await?;
    let since = std::time::Instant::now();
    send(&tunnel, app(CHAINED_PORT), b, b"one try").await?;
    until_a_flow_to(&engine, b).await?;
    cut_for(
        &ticks_answered(&tunnel, (a, b), (false, since)).await?,
        contest,
    )?;
    assert!(engine.counters()[UDP_UNMATCHED] >= 1);
    Ok(())
}

/// The same when the app retries the second name at every tick, as a STUN client does: the cut ends all
/// the same, since the contest runs from the app's first datagram to it (the fifth review's experiment).
#[tokio::test(flavor = "current_thread")]
async fn a_retried_unanswered_name_cuts_a_bound_one_only_for_a_while() -> Outcome {
    let contest = Duration::from_secs(2);
    let (engine, tunnel, (a, b), _kept) = a_bound_name_beside_a_silent_one(contest).await?;
    let since = std::time::Instant::now();
    send(&tunnel, app(CHAINED_PORT), b, b"first try").await?;
    until_a_flow_to(&engine, b).await?;
    cut_for(
        &ticks_answered(&tunnel, (a, b), (true, since)).await?,
        contest,
    )
}

/// Android, which names every app socket the direct app's, and counts how often it is asked.
#[derive(Default)]
struct Counting(std::sync::atomic::AtomicUsize);

impl Counting {
    fn asked(&self) -> usize {
        self.0.load(std::sync::atomic::Ordering::Relaxed)
    }
}

impl Platform for Counting {
    fn owner(&self, _: u8, local: SocketAddr, _: SocketAddr) -> Option<u32> {
        // The test proxy on the loopback is the tool's (W9, the threat model's fixes, C1).
        if tool_end(local) {
            return Some(TOOL);
        }
        self.0.fetch_add(1, std::sync::atomic::Ordering::Relaxed);
        Some(DIRECT)
    }

    fn protect(&self, _: RawFd) -> bool {
        true
    }

    fn log(&self, _: &[u8]) {}
}

/// After a pause, an app socket that sends to five destinations it knows asks Android once, not once
/// for each, and every datagram still reaches its destination (fourth review of unit 9, finding 3).
#[tokio::test(flavor = "current_thread")]
async fn one_pause_asks_android_once() -> Outcome {
    let mut echoes = Vec::new();
    for _ in 0..5 {
        echoes.push(udp_echo().await?);
    }
    let tool = proxy(Settings::default()).await?;
    let android = Arc::new(Counting::default());
    let (_engine, tunnel) = engine_with(chain(tool.address), &quick_reask(), android.clone())?;
    for &echo in &echoes {
        echoed(&tunnel, echo, b"first").await?;
    }
    let before = android.asked();
    tokio::time::sleep(Duration::from_millis(300)).await;
    for &echo in &echoes {
        send(&tunnel, app(CHAINED_PORT), echo, b"after a pause").await?;
    }
    let mut from = Vec::new();
    for _ in 0..5 {
        from.push(receive(&tunnel).await?.ok_or("a datagram")?.0);
    }
    from.sort_unstable();
    echoes.sort_unstable();
    assert_eq!(from, echoes);
    assert_eq!(
        android.asked() - before,
        1,
        "questions to Android for one pause"
    );
    Ok(())
}

/// An app socket that never pauses for `udp_reask` is asked about when it opens, then once each thirty
/// times that, not at every datagram: what it sends keeps it fresh, and so does each answer from Android.
/// The count allows for a pause the test's own load may cause; the engine's own tests hold the rule to
/// its instant.
#[tokio::test(flavor = "current_thread")]
async fn a_mapping_that_never_pauses_is_asked_about_seldom() -> Outcome {
    let echo = udp_echo().await?;
    let tool = proxy(Settings::default()).await?;
    let android = Arc::new(Counting::default());
    let (_engine, tunnel) = engine_with(chain(tool.address), &quick_reask(), android.clone())?;
    // Every 20 ms, for longer than thirty times the 100 ms that asks again.
    let started = tokio::time::Instant::now();
    while started.elapsed() < Duration::from_millis(3_400) {
        send(&tunnel, app(DIRECT_PORT), echo, b"tick").await?;
        receive(&tunnel).await?.ok_or("a datagram")?;
        tokio::time::sleep(Duration::from_millis(20)).await;
    }
    let asked = android.asked();
    assert!((2..=4).contains(&asked), "Android was asked {asked} times");
    Ok(())
}

/// The same for a flow of lookups to the tunnel's DNS address that never pauses: asked about when it
/// opens, and again after thirty times `udp_reask`.
#[tokio::test(flavor = "current_thread")]
async fn a_flow_of_lookups_that_never_pauses_is_asked_about_seldom() -> Outcome {
    let tool = proxy(Settings::default()).await?;
    let android = Arc::new(Counting::default());
    let (engine, tunnel) = engine_with(chain(tool.address), &quick_reask(), android.clone())?;
    let (dns, _heard) = deaf_resolver(&engine).await?;
    let started = tokio::time::Instant::now();
    while started.elapsed() < Duration::from_millis(3_400) {
        send(
            &tunnel,
            app(DIRECT_PORT),
            dns,
            &query(b"\x04tick\x04test\x00", 1),
        )
        .await?;
        tokio::time::sleep(Duration::from_millis(20)).await;
    }
    let asked = android.asked();
    assert!((2..=4).contains(&asked), "Android was asked {asked} times");
    Ok(())
}

/// A resolver here that answers two lookups as `answer` scripts it, given both queries and where they
/// came from; and the tunnel's DNS address that leads to it.
async fn scripted_resolver<F, Fut>(
    engine: &Engine,
    answer: F,
) -> Result<SocketAddr, Box<dyn std::error::Error>>
where
    F: FnOnce(Arc<UdpSocket>, Vec<(Vec<u8>, SocketAddr)>) -> Fut + Send + 'static,
    Fut: std::future::Future<Output = ()> + Send,
{
    let resolver = Arc::new(UdpSocket::bind("127.0.0.1:0").await?);
    let port = resolver.local_addr()?.port();
    engine.network_changed(Some(IpAddr::V4(Ipv4Addr::LOCALHOST)), false);
    tokio::spawn(async move {
        let mut buffer = [0u8; 512];
        let mut asked = Vec::new();
        while asked.len() < 2 {
            match resolver.recv_from(&mut buffer).await {
                Ok((n, from)) => asked.push((buffer[..n].to_vec(), from)),
                Err(_) => return,
            }
        }
        answer(resolver, asked).await;
    });
    Ok(SocketAddr::from((Addresses::COMMON.dns4, port)))
}

/// The questions of the answers that reached the app.
fn answered_questions(seen: &[(SocketAddr, Vec<u8>)]) -> Vec<String> {
    seen.iter()
        .filter_map(|(_, answer)| dns::response(answer).map(|read| read.question))
        .collect()
}

/// A flow of lookups owes two answers, and the resolver sends the first twice: the repeat does not
/// count for the second lookup, and the second answer still reaches the app (fourth review of unit 9,
/// finding 4).
#[tokio::test(flavor = "current_thread")]
async fn a_repeated_answer_does_not_end_a_flow_of_lookups() -> Outcome {
    let tool = proxy(Settings::default()).await?;
    let (engine, tunnel) = engine(chain(tool.address))?;
    let dns = scripted_resolver(&engine, |resolver, asked| async move {
        let (first, from) = &asked[0];
        for _ in 0..2 {
            let _ = resolver.send_to(&dns_response(first, 0x5152), *from).await;
        }
        tokio::time::sleep(Duration::from_millis(100)).await;
        let (second, from) = &asked[1];
        let _ = resolver.send_to(&dns_response(second, 0x5152), *from).await;
    })
    .await?;
    send(
        &tunnel,
        app(DIRECT_PORT),
        dns,
        &query(b"\x03one\x04test\x00", 1),
    )
    .await?;
    send(
        &tunnel,
        app(DIRECT_PORT),
        dns,
        &query(b"\x03two\x04test\x00", 1),
    )
    .await?;
    let questions = answered_questions(&everything(&tunnel).await);
    assert_eq!(questions, ["one.test", "one.test", "two.test"]);
    Ok(())
}

/// The same when the two lookups ask one question under two IDs: the repeated answer to the first does
/// not count for the second, which is told apart by its ID (fifth review of unit 9, finding 5c).
#[tokio::test(flavor = "current_thread")]
async fn a_repeated_answer_does_not_count_for_another_id_of_its_question() -> Outcome {
    let tool = proxy(Settings::default()).await?;
    let (engine, tunnel) = engine(chain(tool.address))?;
    let dns = scripted_resolver(&engine, |resolver, asked| async move {
        let own_id = |query: &[u8]| u16::from_be_bytes([query[0], query[1]]);
        let (first, from) = &asked[0];
        for _ in 0..2 {
            let _ = resolver
                .send_to(&dns_response(first, own_id(first)), *from)
                .await;
        }
        tokio::time::sleep(Duration::from_millis(100)).await;
        let (second, from) = &asked[1];
        let _ = resolver
            .send_to(&dns_response(second, own_id(second)), *from)
            .await;
    })
    .await?;
    let first = query(b"\x03one\x04test\x00", 1);
    let mut second = first.clone();
    second[..2].copy_from_slice(&0x6162u16.to_be_bytes());
    for lookup in [&first, &second] {
        send(&tunnel, app(DIRECT_PORT), dns, lookup).await?;
    }
    let ids: Vec<u16> = everything(&tunnel)
        .await
        .iter()
        .map(|(_, answer)| u16::from_be_bytes([answer[0], answer[1]]))
        .collect();
    assert_eq!(ids, [0x5152, 0x5152, 0x6162]);
    Ok(())
}

/// A lookup sent on a flow that is already open waits for its answer too: the flow does not end with
/// the first lookup's.
#[tokio::test(flavor = "current_thread")]
async fn a_later_lookup_on_an_open_flow_keeps_it_open() -> Outcome {
    let tool = proxy(Settings::default()).await?;
    let (engine, tunnel) = engine(chain(tool.address))?;
    let dns = scripted_resolver(&engine, |resolver, asked| async move {
        for (query, from) in &asked {
            let _ = resolver.send_to(&dns_response(query, 0x5152), *from).await;
            tokio::time::sleep(Duration::from_millis(100)).await;
        }
    })
    .await?;
    send(
        &tunnel,
        app(DIRECT_PORT),
        dns,
        &query(b"\x03one\x04test\x00", 1),
    )
    .await?;
    tokio::time::sleep(Duration::from_millis(100)).await;
    send(
        &tunnel,
        app(DIRECT_PORT),
        dns,
        &query(b"\x03two\x04test\x00", 1),
    )
    .await?;
    let questions = answered_questions(&everything(&tunnel).await);
    assert_eq!(questions, ["one.test", "two.test"]);
    Ok(())
}

/// A stand-in on port 53 keeps the last 64 queries the app sent it while it waits: of 70, the answer to
/// the first, given up, does not bind it; the answer to the eleventh, among the last 64, does. A cap
/// lower than 60, or none, fails this (the fourth review's finding 6).
#[tokio::test(flavor = "current_thread")]
async fn a_stand_in_on_port_53_keeps_its_last_64_queries() -> Outcome {
    const QUERIES: usize = 70;
    let resolver = UdpSocket::bind("127.0.0.1:0").await?;
    let named = SocketAddr::from(([192, 0, 2, 53], 53));
    let mut settings = Settings::default();
    settings.names.insert("dns.test".into(), named.ip());
    settings.remap.insert(named, resolver.local_addr()?);
    // It answers the first query, then the eleventh, once all of them came.
    tokio::spawn(async move {
        let mut buffer = [0u8; 512];
        let mut asked = Vec::new();
        while asked.len() < QUERIES {
            match resolver.recv_from(&mut buffer).await {
                Ok((n, relay)) => asked.push((buffer[..n].to_vec(), relay)),
                Err(_) => return,
            }
        }
        for at in [0, 10] {
            let (query, relay) = &asked[at];
            let _ = resolver.send_to(&dns_response(query, 0x5152), *relay).await;
            tokio::time::sleep(Duration::from_millis(100)).await;
        }
    });
    let tool = proxy(settings).await?;
    let (_engine, tunnel) = engine(chain(tool.address))?;
    let at = SocketAddr::from((stand_in(&tunnel, b"\x03dns\x04test\x00").await?, 53));
    let queries: Vec<_> = (0..QUERIES)
        .map(|i| {
            let label = format!("q{i}");
            let mut name = vec![u8::try_from(label.len()).unwrap_or(0)];
            name.extend_from_slice(label.as_bytes());
            name.extend_from_slice(b"\x04test\x00");
            query(&name, 1)
        })
        .collect();
    // The first opens the mapping; the others follow on it, more than wait for a new way.
    send(&tunnel, app(CHAINED_PORT), at, &queries[0]).await?;
    tokio::time::sleep(Duration::from_millis(200)).await;
    for asked in &queries[1..] {
        send(&tunnel, app(CHAINED_PORT), at, asked).await?;
    }
    let seen = everything(&tunnel).await;
    assert_eq!(seen, [(at, dns_response(&queries[10], 0x5152))]);
    Ok(())
}

/// Android, slow to answer (300 ms), which names the app that held the port when the question began,
/// and notes when each question began.
#[derive(Default)]
struct SlowOwners(
    std::sync::Mutex<std::collections::HashMap<u16, u32>>,
    std::sync::Mutex<Vec<std::time::Instant>>,
);

impl SlowOwners {
    fn set(&self, port: u16, uid: u32) {
        self.0
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner)
            .insert(port, uid);
    }

    /// When the `nth` question began (from 1), once it has: the engine asked it no later.
    async fn asked(&self, nth: usize) -> Result<tokio::time::Instant, Box<dyn std::error::Error>> {
        let until = tokio::time::Instant::now() + Duration::from_secs(5);
        loop {
            let asked = self
                .1
                .lock()
                .unwrap_or_else(std::sync::PoisonError::into_inner)
                .get(nth - 1)
                .copied();
            if let Some(asked) = asked {
                return Ok(tokio::time::Instant::from_std(asked));
            }
            if tokio::time::Instant::now() > until {
                return Err(format!("Android was not asked {nth} times").into());
            }
            tokio::time::sleep(Duration::from_millis(2)).await;
        }
    }
}

impl Platform for SlowOwners {
    fn owner(&self, _: u8, local: SocketAddr, _: SocketAddr) -> Option<u32> {
        // The test proxy on the loopback is the tool's (W9, the threat model's fixes, C1).
        if tool_end(local) {
            return Some(TOOL);
        }
        self.1
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner)
            .push(std::time::Instant::now());
        let uid = self
            .0
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner)
            .get(&local.port())
            .copied();
        std::thread::sleep(Duration::from_millis(300));
        uid
    }

    fn protect(&self, _: RawFd) -> bool {
        true
    }

    fn log(&self, _: &[u8]) {}
}

/// A direct app's datagram after a pause asks Android again, slowly, and Android hands the port to a
/// chained app meanwhile. Returns the engine, the tunnel, the tool, and the port.
async fn handed_over_while_asked(
    port: u16,
) -> Result<(Engine, UnixDatagram, common::Proxy), Box<dyn std::error::Error>> {
    let echo = udp_echo().await?;
    let tool = proxy(Settings::default()).await?;
    let android = Arc::new(SlowOwners::default());
    android.set(port, DIRECT);
    let (engine, tunnel) = engine_with(chain(tool.address), &quick_reask(), android.clone())?;
    send(&tunnel, app(port), echo, b"direct app").await?;
    receive(&tunnel).await?.ok_or("an echo")?;
    tokio::time::sleep(Duration::from_millis(200)).await;
    send(&tunnel, app(port), echo, b"direct app again").await?;
    tokio::time::sleep(Duration::from_millis(50)).await;
    android.set(port, CHAINED);
    Ok((engine, tunnel, tool))
}

/// A chained app's datagram to a new destination, sent while a question that began for the port's
/// previous, direct app is still out, asks Android on its own: it does not take the old app's answer
/// (fifth review of unit 9, finding 1). Both answers being near it, who sent it cannot be told: it is
/// dropped and counted, never sent directly (eighth review, finding 1).
#[tokio::test(flavor = "current_thread")]
async fn a_new_destination_does_not_join_the_old_apps_question() -> Outcome {
    let (at, heard) = listening().await?;
    let (engine, tunnel, _tool) = handed_over_while_asked(50_200).await?;
    send(&tunnel, app(50_200), at, b"chained app").await?;
    tokio::time::sleep(Duration::from_millis(1_000)).await;
    let from = heard_from(&heard, b"chained app");
    assert!(from.is_empty(), "heard {from:?}");
    assert!(engine.counters()[UDP_AMBIGUOUS] >= 1);
    Ok(())
}

/// The same for a lookup to the tunnel's DNS address: the chained app's lookup does not take the old
/// app's answer, and stays off the network's resolver (fifth review of unit 9, finding 1).
#[tokio::test(flavor = "current_thread")]
async fn a_lookup_does_not_join_the_old_apps_question() -> Outcome {
    let (engine, tunnel, _tool) = handed_over_while_asked(50_201).await?;
    let (dns, heard) = deaf_resolver(&engine).await?;
    send(
        &tunnel,
        app(50_201),
        dns,
        &query(b"\x07private\x04test\x00", 1),
    )
    .await?;
    tokio::time::sleep(Duration::from_millis(1_000)).await;
    assert!(
        !heard_private(&heard),
        "the lookup reached the network's resolver"
    );
    Ok(())
}

/// Nor does a stream the chained app keeps sending to its new destination leave directly, for as long as
/// it does not pause (fifth review of unit 9, finding 1).
#[tokio::test(flavor = "current_thread")]
async fn a_new_destinations_stream_never_leaves_directly() -> Outcome {
    let (at, heard) = listening().await?;
    let (_engine, tunnel, tool) = handed_over_while_asked(50_202).await?;
    for _ in 0..40 {
        send(&tunnel, app(50_202), at, b"chained").await?;
        tokio::time::sleep(Duration::from_millis(50)).await;
    }
    tokio::time::sleep(Duration::from_millis(500)).await;
    let from = heard_from(&heard, b"chained");
    let relays = tool.relays();
    let direct = from.iter().filter(|from| !relays.contains(from)).count();
    assert!(!from.is_empty(), "nothing reached the destination");
    assert_eq!(direct, 0, "{direct} of {} left directly", from.len());
    Ok(())
}

/// Another port of a bound stand-in's address comes in, shown as the stand-in. The app's reply to it
/// goes to the tool by the stand-in's name, as the stand-in's own datagrams do (fifth review of unit 9,
/// finding 2).
#[tokio::test(flavor = "current_thread")]
async fn a_reply_to_a_flow_that_came_in_as_a_stand_in_goes_by_name() -> Outcome {
    let (proxy, relay, mut script) = scripted().await?;
    let (_engine, tunnel) = engine(chain(proxy))?;
    let a = stand_in(&tunnel, b"\x01a\x04test\x00").await?;
    send(
        &tunnel,
        app(CHAINED_PORT),
        SocketAddr::from((a, 443)),
        b"hello",
    )
    .await?;
    let engine_at = heard_from_engine(&mut script).await?;
    let server = SocketAddr::from(([198, 51, 100, 9], 443));
    relay
        .send_to(&relayed(header_by_address(server), b"bound"), engine_at)
        .await?;
    receive(&tunnel).await?.ok_or("a datagram")?;
    let other = SocketAddr::from(([198, 51, 100, 9], 3_478));
    relay
        .send_to(&relayed(header_by_address(other), b"from 3478"), engine_at)
        .await?;
    let shown = SocketAddr::from((a, 3_478));
    assert_eq!(
        receive(&tunnel).await?,
        Some((shown, b"from 3478".to_vec()))
    );
    send(&tunnel, app(CHAINED_PORT), shown, b"reply").await?;
    let (_, datagram) = tokio::time::timeout(Duration::from_secs(5), script.recv())
        .await?
        .ok_or("the relay heard nothing")?;
    assert_eq!(datagram, relayed(header_by_name("a.test", 3_478), b"reply"));
    Ok(())
}

/// An app that answers every port that comes in, as a DHT node or a QUIC listener does, still lets in at
/// most 64 of them: a flow that came in counts under the cap for as long as it lives, even once the app
/// answers it (sixth review of unit 9, finding 3; the fifth review's finding 2 had let it leave the cap).
#[tokio::test(flavor = "current_thread")]
async fn an_app_that_answers_every_port_that_came_in_lets_in_64() -> Outcome {
    let server = UdpSocket::bind("127.0.0.1:0").await?;
    let at = server.local_addr()?;
    let mut ports = Vec::new();
    for _ in 0..(64 * 4) {
        ports.push(UdpSocket::bind("127.0.0.1:0").await?);
    }
    let (go, mut next) = tokio::sync::mpsc::channel::<()>(4);
    tokio::spawn(async move {
        let mut buffer = [0u8; 64];
        if let Ok((_, mapped)) = server.recv_from(&mut buffer).await {
            for some in ports.chunks(64) {
                for port in some {
                    let _ = port.send_to(b"came in", mapped).await;
                }
                if next.recv().await.is_none() {
                    return;
                }
            }
        }
    });
    let tool = proxy(Settings::default()).await?;
    let (engine, tunnel) = engine(chain(tool.address))?;
    send(&tunnel, app(DIRECT_PORT), at, b"hello").await?;
    let mut came_in = 0;
    for _ in 0..4 {
        let seen = everything(&tunnel).await;
        came_in += seen.len();
        for (from, _) in &seen {
            send(&tunnel, app(DIRECT_PORT), *from, b"an answer").await?;
        }
        go.send(()).await?;
    }
    assert_eq!(came_in, 64, "ports that came in");
    assert_eq!(engine.counters()[UDP_CAME_IN_CAPPED], 64 * 3);
    Ok(())
}

/// A server that answers the app's first datagram from another of its ports, which keeps what it hears:
/// the server's address, the other port's, and what that heard.
async fn answered_from_another_port()
-> Result<(SocketAddr, SocketAddr, Heard), Box<dyn std::error::Error>> {
    let first = UdpSocket::bind("127.0.0.1:0").await?;
    let second = Arc::new(UdpSocket::bind("127.0.0.1:0").await?);
    let (at, other) = (first.local_addr()?, second.local_addr()?);
    let heard: Heard = Arc::default();
    let noted = Arc::clone(&heard);
    let answers = Arc::clone(&second);
    tokio::spawn(async move {
        let mut buffer = [0u8; 256];
        if let Ok((_, from)) = first.recv_from(&mut buffer).await {
            let _ = answers.send_to(b"from another port", from).await;
        }
    });
    tokio::spawn(async move {
        let mut buffer = [0u8; 256];
        while let Ok((n, from)) = second.recv_from(&mut buffer).await {
            noted
                .lock()
                .unwrap_or_else(std::sync::PoisonError::into_inner)
                .push((from, buffer[..n].to_vec()));
        }
    });
    Ok((at, other, heard))
}

/// A port that came in to the old app's mapping is no destination that app knew: the new app's first
/// datagram to it, though the mapping is fresh, asks Android, and does not leave directly (sixth review
/// of unit 9, finding 4); both answers being near it, it is dropped (eighth review, finding 1). The next
/// goes through the tool.
#[tokio::test(flavor = "current_thread")]
async fn a_port_that_came_in_is_no_destination_the_app_knew() -> Outcome {
    const PORT: u16 = 50_303;
    let (at, other, heard) = answered_from_another_port().await?;
    let tool = proxy(Settings::default()).await?;
    let owners = Arc::new(Owners::default());
    owners.set(PORT, Some(DIRECT));
    let (engine, tunnel) = engine_with(chain(tool.address), &Limits::default(), owners.clone())?;
    send(&tunnel, app(PORT), at, b"x").await?;
    let (from, _) = receive(&tunnel).await?.ok_or("a datagram")?;
    assert_eq!(from, other);
    owners.set(PORT, Some(CHAINED));
    send(&tunnel, app(PORT), other, b"y").await?;
    until_dropped(&engine, 1).await?;
    send(&tunnel, app(PORT), other, b"z").await?;
    tokio::time::sleep(Duration::from_millis(300)).await;
    assert!(
        heard_from(&heard, b"y").is_empty(),
        "the first after the handover"
    );
    let from = heard_from(&heard, b"z");
    assert_eq!(from.len(), 1);
    assert!(
        tool.relays().contains(&from[0]),
        "left directly from {}",
        from[0]
    );
    Ok(())
}

/// Waits until the engine has dropped `count` datagrams or lookups whose sender could not be told.
async fn until_dropped(engine: &Engine, count: u64) -> Outcome {
    let until = tokio::time::Instant::now() + Duration::from_secs(5);
    while engine.counters()[UDP_AMBIGUOUS] < count {
        if tokio::time::Instant::now() > until {
            return Err(format!("not {count} dropped").into());
        }
        tokio::time::sleep(Duration::from_millis(2)).await;
    }
    Ok(())
}

/// Once the app has answered a port that came in, that port is its destination: the next datagram to it
/// leaves by the mapping, without another question to Android (sixth review of unit 9, finding 6).
#[tokio::test(flavor = "current_thread")]
async fn a_port_that_came_in_and_was_answered_asks_android_once() -> Outcome {
    let (at, other, heard) = answered_from_another_port().await?;
    let tool = proxy(Settings::default()).await?;
    let android = Arc::new(Counting::default());
    let (_engine, tunnel) = engine_with(chain(tool.address), &Limits::default(), android.clone())?;
    send(&tunnel, app(DIRECT_PORT), at, b"x").await?;
    let (from, _) = receive(&tunnel).await?.ok_or("a datagram")?;
    assert_eq!(from, other);
    for (asked, reply) in [(2, &b"first reply"[..]), (2, b"second reply")] {
        send(&tunnel, app(DIRECT_PORT), other, reply).await?;
        let until = tokio::time::Instant::now() + Duration::from_secs(5);
        while heard_from(&heard, reply).is_empty() {
            if tokio::time::Instant::now() > until {
                return Err("the reply never arrived".into());
            }
            tokio::time::sleep(Duration::from_millis(5)).await;
        }
        assert_eq!(
            android.asked(),
            asked,
            "questions to Android after {reply:?}"
        );
    }
    Ok(())
}

/// The old app's lookup asks Android, slowly; the port is handed to a chained app 50 ms after the
/// question began; the chained app's lookup, sent 150 ms after it, more than `udp_reask` (100 ms here),
/// and held behind the old one's, does not take its answer: it asks again, and stays off the network's
/// resolver (sixth review of unit 9, finding 1). The times count from when Android was asked, which
/// the engine did no later, so that a slow start under load cannot narrow them.
#[tokio::test(flavor = "current_thread")]
async fn a_lookup_held_behind_the_old_apps_asks_again() -> Outcome {
    const PORT: u16 = 50_304;
    let tool = proxy(Settings::default()).await?;
    let android = Arc::new(SlowOwners::default());
    android.set(PORT, DIRECT);
    let (engine, tunnel) = engine_with(chain(tool.address), &quick_reask(), android.clone())?;
    let (dns, heard) = deaf_resolver(&engine).await?;
    let public = query(b"\x06public\x04test\x00", 1);
    send(&tunnel, app(PORT), dns, &public).await?;
    let asked = android.asked(1).await?;
    tokio::time::sleep_until(asked + Duration::from_millis(50)).await;
    android.set(PORT, CHAINED);
    tokio::time::sleep_until(asked + Duration::from_millis(150)).await;
    let private = query(b"\x07private\x04test\x00", 1);
    send(&tunnel, app(PORT), dns, &private).await?;
    tokio::time::sleep(Duration::from_millis(700)).await;
    assert!(
        !heard_private(&heard),
        "the chained app's lookup reached the network's resolver"
    );
    Ok(())
}

/// The same for datagrams to a new destination, held behind the old app's first one.
#[tokio::test(flavor = "current_thread")]
async fn a_datagram_held_behind_the_old_apps_asks_again() -> Outcome {
    const PORT: u16 = 50_305;
    let (c, heard) = listening().await?;
    let tool = proxy(Settings::default()).await?;
    let android = Arc::new(SlowOwners::default());
    android.set(PORT, DIRECT);
    let (_engine, tunnel) = engine_with(chain(tool.address), &quick_reask(), android.clone())?;
    send(&tunnel, app(PORT), c, b"x").await?;
    let asked = android.asked(1).await?;
    tokio::time::sleep_until(asked + Duration::from_millis(50)).await;
    android.set(PORT, CHAINED);
    tokio::time::sleep_until(asked + Duration::from_millis(150)).await;
    for _ in 0..30 {
        send(&tunnel, app(PORT), c, b"y").await?;
        tokio::time::sleep(Duration::from_millis(20)).await;
    }
    tokio::time::sleep(Duration::from_millis(500)).await;
    let from = heard_from(&heard, b"y");
    let relays = tool.relays();
    let direct = from.iter().filter(|f| !relays.contains(f)).count();
    assert_eq!(direct, 0, "{direct} of {} left directly", from.len());
    assert_eq!(heard_from(&heard, b"x").len(), 1, "the old app's datagram");
    Ok(())
}

/// The old app's last datagram to a destination it knows asks Android, slowly; the port is handed to a
/// chained app 50 ms after the question began; the new app's datagrams to another destination the
/// mapping knows, from 150 ms after it, more than `udp_reask` (100 ms here), neither join that question
/// nor take its answer: they go through the tool (sixth review of unit 9, finding 1).
#[tokio::test(flavor = "current_thread")]
async fn a_known_destination_joins_no_question_older_than_the_window() -> Outcome {
    const PORT: u16 = 50_301;
    let (a, _) = listening().await?;
    let (b, heard_b) = listening().await?;
    let tool = proxy(Settings::default()).await?;
    let android = Arc::new(SlowOwners::default());
    android.set(PORT, DIRECT);
    let (_engine, tunnel) = engine_with(chain(tool.address), &quick_reask(), android.clone())?;
    send(&tunnel, app(PORT), a, b"x to a").await?;
    tokio::time::sleep_until(android.asked(1).await? + Duration::from_millis(500)).await;
    send(&tunnel, app(PORT), b, b"x to b").await?;
    tokio::time::sleep_until(android.asked(2).await? + Duration::from_millis(700)).await;
    send(&tunnel, app(PORT), a, b"x again").await?;
    let asked = android.asked(3).await?;
    tokio::time::sleep_until(asked + Duration::from_millis(50)).await;
    android.set(PORT, CHAINED);
    tokio::time::sleep_until(asked + Duration::from_millis(150)).await;
    for _ in 0..30 {
        send(&tunnel, app(PORT), b, b"y to b").await?;
        tokio::time::sleep(Duration::from_millis(20)).await;
    }
    tokio::time::sleep(Duration::from_millis(500)).await;
    let from = heard_from(&heard_b, b"y to b");
    let relays = tool.relays();
    let direct = from.iter().filter(|f| !relays.contains(f)).count();
    assert_eq!(direct, 0, "{direct} of {} left directly", from.len());
    Ok(())
}

/// After a pause, the old app's datagram to a destination it knows asks Android, slowly (300 ms); the
/// port is handed to a chained app 50 ms after the question began. The new app's datagrams to that
/// destination, sent once the answer is in, do not leave by the old app's mapping: the answer made it
/// fresh from when Android was asked, not from when it answered (sixth review of unit 9, finding 1).
#[tokio::test(flavor = "current_thread")]
async fn a_slow_answer_makes_a_mapping_fresh_only_from_its_question() -> Outcome {
    const PORT: u16 = 50_306;
    let (a, heard) = listening().await?;
    let tool = proxy(Settings::default()).await?;
    let android = Arc::new(SlowOwners::default());
    android.set(PORT, DIRECT);
    let (_engine, tunnel) = engine_with(chain(tool.address), &quick_reask(), android.clone())?;
    send(&tunnel, app(PORT), a, b"x").await?;
    tokio::time::sleep_until(android.asked(1).await? + Duration::from_millis(600)).await;
    send(&tunnel, app(PORT), a, b"x again").await?;
    let asked = android.asked(2).await?;
    tokio::time::sleep_until(asked + Duration::from_millis(50)).await;
    android.set(PORT, CHAINED);
    tokio::time::sleep_until(asked + Duration::from_millis(350)).await;
    for _ in 0..10 {
        send(&tunnel, app(PORT), a, b"y").await?;
        tokio::time::sleep(Duration::from_millis(10)).await;
    }
    tokio::time::sleep(Duration::from_millis(700)).await;
    let from = heard_from(&heard, b"y");
    let relays = tool.relays();
    let direct = from.iter().filter(|f| !relays.contains(f)).count();
    assert_eq!(direct, 0, "{direct} of {} left directly", from.len());
    Ok(())
}

/// The same for a flow of lookups: the chained app's lookup, sent once the old app's slow answer is in,
/// does not leave by the old app's flow to the network's resolver.
#[tokio::test(flavor = "current_thread")]
async fn a_slow_answer_makes_a_flow_of_lookups_fresh_only_from_its_question() -> Outcome {
    const PORT: u16 = 50_307;
    let tool = proxy(Settings::default()).await?;
    let android = Arc::new(SlowOwners::default());
    android.set(PORT, DIRECT);
    let (engine, tunnel) = engine_with(chain(tool.address), &quick_reask(), android.clone())?;
    let (dns, heard) = deaf_resolver(&engine).await?;
    let public = query(b"\x06public\x04test\x00", 1);
    send(&tunnel, app(PORT), dns, &public).await?;
    let asked = android.asked(1).await?;
    tokio::time::sleep_until(asked + Duration::from_millis(50)).await;
    android.set(PORT, CHAINED);
    tokio::time::sleep_until(asked + Duration::from_millis(350)).await;
    let private = query(b"\x07private\x04test\x00", 1);
    send(&tunnel, app(PORT), dns, &private).await?;
    tokio::time::sleep(Duration::from_millis(700)).await;
    assert!(
        !heard_private(&heard),
        "the chained app's lookup reached the network's resolver"
    );
    Ok(())
}

/// A direct app's datagram opens its mapping; the port is handed to a chained app, whose lookup makes
/// Android name it: the old app's mapping ends then, and the new app's datagrams to the old app's
/// destination go through the tool (sixth review of unit 9, finding 2).
#[tokio::test(flavor = "current_thread")]
async fn a_lookup_that_names_a_new_app_ends_the_old_apps_mapping() -> Outcome {
    const PORT: u16 = 50_300;
    let (at, heard) = listening().await?;
    let tool = proxy(Settings::default()).await?;
    let owners = Arc::new(Owners::default());
    owners.set(PORT, Some(DIRECT));
    let (engine, tunnel) = engine_with(chain(tool.address), &no_silence(), owners.clone())?;
    let (dns, dns_heard) = deaf_resolver(&engine).await?;
    send(&tunnel, app(PORT), at, b"x").await?;
    until_a_flow_to(&engine, at).await?;
    owners.set(PORT, Some(CHAINED));
    let private = query(b"\x07private\x04test\x00", 1);
    send(&tunnel, app(PORT), dns, &private).await?;
    // The lookup came less than `udp_reask` after the answer naming the direct app: it is dropped, once its own answer,
    // naming the chained app, ended the old mapping.
    until_dropped(&engine, 1).await?;
    for _ in 0..5 {
        send(&tunnel, app(PORT), at, b"y").await?;
        tokio::time::sleep(Duration::from_millis(10)).await;
    }
    let until = tokio::time::Instant::now() + Duration::from_secs(20);
    while heard_from(&heard, b"y").len() < 5 {
        if tokio::time::Instant::now() > until {
            return Err("not all of the chained app's datagrams came".into());
        }
        tokio::time::sleep(Duration::from_millis(5)).await;
    }
    assert!(!heard_private(&dns_heard), "the lookup went to the network");
    let from = heard_from(&heard, b"y");
    let relays = tool.relays();
    let direct = from.iter().filter(|f| !relays.contains(f)).count();
    assert_eq!(direct, 0, "{direct} of {} left directly", from.len());
    Ok(())
}

/// The other way round: a direct app's lookup opens its flow of lookups, which waits for an answer that
/// never comes; the port is handed to a chained app, whose datagram makes Android name it. The old
/// app's flow of lookups gives way then, and the new app's lookup stays off the network's resolver.
#[tokio::test(flavor = "current_thread")]
async fn a_datagram_that_names_a_new_app_ends_the_old_apps_flow_of_lookups() -> Outcome {
    const PORT: u16 = 50_308;
    let (at, _) = listening().await?;
    let tool = proxy(Settings::default()).await?;
    let owners = Arc::new(Owners::default());
    owners.set(PORT, Some(DIRECT));
    let (engine, tunnel) = engine_with(chain(tool.address), &no_silence(), owners.clone())?;
    let (dns, heard) = deaf_resolver(&engine).await?;
    let public = query(b"\x06public\x04test\x00", 1);
    send(&tunnel, app(PORT), dns, &public).await?;
    until_a_flow_to(&engine, dns).await?;
    owners.set(PORT, Some(CHAINED));
    send(&tunnel, app(PORT), at, b"x").await?;
    // Dropped, as the lookup's answer is near it (within `udp_reask`), once its own answer ended the old flow.
    until_dropped(&engine, 1).await?;
    let private = query(b"\x07private\x04test\x00", 1);
    send(&tunnel, app(PORT), dns, &private).await?;
    // The engine's own answer, as the chained app's lookup gets: nothing of the lookup is under way any more.
    let (_, answer) = receive(&tunnel).await?.ok_or("an answer")?;
    let read = dns::response(&answer).ok_or("a response")?;
    assert!(
        matches!(read.addresses[..], [(ip, 0)] if datapavan_net::standins::is_stand_in(ip)),
        "{:?}",
        read.addresses
    );
    assert!(
        !heard_private(&heard),
        "the chained app's lookup reached the network's resolver"
    );
    Ok(())
}

/// A stand-in the app keeps sending to, whose name gives way in the map to a newer one, still reaches
/// its name after a pause, when its datagram asks Android again and its way is made anew: the peer keeps
/// the way it had (sixth review of unit 9, finding 7). The map here holds one name.
// Not in option B's lab build (the standins-b feature): its floor keeps a name 2 minutes after its last use
// (`datapavan_net::standins::FLOOR`), so the map's one name does not give way within a test; main's build runs it.
#[cfg(not(feature = "standins-b"))]
#[tokio::test(flavor = "current_thread")]
async fn a_live_stand_in_keeps_its_way_once_its_name_leaves_the_map() -> Outcome {
    let echo = udp_echo().await?;
    let mut settings = Settings::default();
    settings.names.insert("a.test".into(), echo.ip());
    let tool = proxy(settings).await?;
    let limits = Limits {
        stand_ins: 1,
        ..quick_reask()
    };
    let (_engine, tunnel) = engine_with(chain(tool.address), &limits, Arc::new(ByPort))?;
    let a = SocketAddr::from((stand_in(&tunnel, b"\x01a\x04test\x00").await?, echo.port()));
    echoed(&tunnel, a, b"before").await?;
    stand_in(&tunnel, b"\x01b\x04test\x00").await?;
    tokio::time::sleep(Duration::from_millis(200)).await;
    echoed(&tunnel, a, b"after a pause").await
}

/// Android with a table of owners read when each question begins, each question slowed by the remote
/// address it asks about if the test says so, and `protect` slowed as the test says: it notes when each
/// question began, and for which remote (the seventh review's experiments).
#[derive(Default)]
struct Staged {
    owners: std::sync::Mutex<std::collections::HashMap<u16, Option<u32>>>,
    delays: std::sync::Mutex<std::collections::HashMap<SocketAddr, Duration>>,
    asked: std::sync::Mutex<Vec<(SocketAddr, std::time::Instant)>>,
    protect_delay: std::sync::Mutex<Duration>,
}

impl Staged {
    /// The app that holds `port` from now on, or none that Android can name.
    fn set(&self, port: u16, uid: Option<u32>) {
        self.owners
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner)
            .insert(port, uid);
    }

    /// Each question about `remote` takes `delay` from now on.
    fn delay(&self, remote: SocketAddr, delay: Duration) {
        self.delays
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner)
            .insert(remote, delay);
    }

    /// Each socket's protection takes `delay` from now on.
    fn protect_in(&self, delay: Duration) {
        *self
            .protect_delay
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner) = delay;
    }

    /// When the first question about `remote` began, once it has: the engine asked it no later.
    async fn asked_about(
        &self,
        remote: SocketAddr,
    ) -> Result<tokio::time::Instant, Box<dyn std::error::Error>> {
        let until = tokio::time::Instant::now() + Duration::from_secs(5);
        loop {
            let asked = self
                .asked
                .lock()
                .unwrap_or_else(std::sync::PoisonError::into_inner)
                .iter()
                .find(|(about, _)| *about == remote)
                .map(|(_, at)| *at);
            if let Some(asked) = asked {
                return Ok(tokio::time::Instant::from_std(asked));
            }
            if tokio::time::Instant::now() > until {
                return Err(format!("Android was never asked about {remote}").into());
            }
            tokio::time::sleep(Duration::from_millis(2)).await;
        }
    }
}

impl Platform for Staged {
    fn owner(&self, _: u8, local: SocketAddr, remote: SocketAddr) -> Option<u32> {
        // The test proxy on the loopback is the tool's (W9, the threat model's fixes, C1).
        if tool_end(local) {
            return Some(TOOL);
        }
        self.asked
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner)
            .push((remote, std::time::Instant::now()));
        let uid = self
            .owners
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner)
            .get(&local.port())
            .copied()
            .flatten();
        let delay = self
            .delays
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner)
            .get(&remote)
            .copied();
        if let Some(delay) = delay {
            std::thread::sleep(delay);
        }
        uid
    }

    fn protect(&self, _: RawFd) -> bool {
        let delay = *self
            .protect_delay
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner);
        std::thread::sleep(delay);
        true
    }

    fn log(&self, _: &[u8]) {}
}

/// How many of the datagrams `heard` heard as `payload` left other than by the tool's relays.
fn left_directly(heard: &Heard, payload: &[u8], tool: &common::Proxy) -> (usize, usize) {
    let from = heard_from(heard, payload);
    let relays = tool.relays();
    let direct = from.iter().filter(|from| !relays.contains(from)).count();
    (direct, from.len())
}

/// The direct app's question about a new destination is slow (300 ms); the port goes to a chained app
/// 50 ms after it began, whose lookup Android answers at once, naming it, while no way of the socket is
/// open yet. The old app's answer, which comes after, opens no way: the chained app's datagrams to that
/// destination go through the tool (seventh review of unit 9, finding 1). The old app's datagram, and
/// the new app's lookup, came less than `udp_reask` from both answers: who sent them cannot be told,
/// and they are dropped (eighth review, finding 1).
#[tokio::test(flavor = "current_thread")]
async fn an_older_answer_opens_no_way_once_a_lookup_named_the_new_app() -> Outcome {
    const PORT: u16 = 50_700;
    let (a, heard) = listening().await?;
    let tool = proxy(Settings::default()).await?;
    let android = Arc::new(Staged::default());
    android.set(PORT, Some(DIRECT));
    android.delay(a, Duration::from_millis(300));
    let (engine, tunnel) = engine_with(chain(tool.address), &Limits::default(), android.clone())?;
    let (dns, dns_heard) = deaf_resolver(&engine).await?;
    send(&tunnel, app(PORT), a, b"x").await?;
    let asked = android.asked_about(a).await?;
    tokio::time::sleep_until(asked + Duration::from_millis(50)).await;
    android.set(PORT, Some(CHAINED));
    let private = query(b"\x07private\x04test\x00", 1);
    send(&tunnel, app(PORT), dns, &private).await?;
    tokio::time::sleep_until(asked + Duration::from_millis(450)).await;
    for _ in 0..10 {
        send(&tunnel, app(PORT), a, b"y").await?;
        tokio::time::sleep(Duration::from_millis(20)).await;
    }
    tokio::time::sleep(Duration::from_millis(500)).await;
    assert!(!heard_private(&dns_heard), "the lookup went to the network");
    assert_eq!(heard_from(&heard, b"x").len(), 0, "the old app's datagram");
    let (direct, all) = left_directly(&heard, b"y", &tool);
    assert_eq!(direct, 0, "{direct} of {all} left directly");
    Ok(())
}

/// The same when Android can name no app for the socket once the port is handed over: the old app's
/// answer opens no way, and nothing the socket sends leaves while the chain is on, the old app's
/// datagram included, since Android has since said that it can name no app for it.
#[tokio::test(flavor = "current_thread")]
async fn an_older_answer_opens_no_way_once_android_named_no_app() -> Outcome {
    const PORT: u16 = 50_701;
    let (a, heard) = listening().await?;
    let (e, _) = listening().await?;
    let tool = proxy(Settings::default()).await?;
    let android = Arc::new(Staged::default());
    android.set(PORT, Some(DIRECT));
    android.delay(a, Duration::from_millis(300));
    let (_engine, tunnel) = engine_with(chain(tool.address), &Limits::default(), android.clone())?;
    send(&tunnel, app(PORT), a, b"x").await?;
    let asked = android.asked_about(a).await?;
    tokio::time::sleep_until(asked + Duration::from_millis(50)).await;
    android.set(PORT, None);
    send(&tunnel, app(PORT), e, b"to e").await?;
    tokio::time::sleep_until(asked + Duration::from_millis(450)).await;
    for _ in 0..10 {
        send(&tunnel, app(PORT), a, b"y").await?;
        tokio::time::sleep(Duration::from_millis(20)).await;
    }
    tokio::time::sleep(Duration::from_millis(500)).await;
    assert_eq!(
        heard_from(&heard, b"y").len(),
        0,
        "the unnamed app's datagrams"
    );
    assert_eq!(heard_from(&heard, b"x").len(), 0, "the old app's datagram");
    Ok(())
}

/// The direct app's lookup asks slowly (300 ms); the port goes to a chained app 50 ms after, whose
/// datagram Android names at once. The old app's answer opens no flow of lookups: the chained app's
/// lookup stays off the network's resolver.
#[tokio::test(flavor = "current_thread")]
async fn an_older_answer_opens_no_flow_of_lookups_once_a_datagram_named_the_new_app() -> Outcome {
    const PORT: u16 = 50_702;
    let (e, _) = listening().await?;
    let tool = proxy(Settings::default()).await?;
    let android = Arc::new(Staged::default());
    android.set(PORT, Some(DIRECT));
    let (engine, tunnel) = engine_with(chain(tool.address), &Limits::default(), android.clone())?;
    let (dns, dns_heard) = deaf_resolver(&engine).await?;
    android.delay(dns, Duration::from_millis(300));
    send(
        &tunnel,
        app(PORT),
        dns,
        &query(b"\x06public\x04test\x00", 1),
    )
    .await?;
    let asked = android.asked_about(dns).await?;
    tokio::time::sleep_until(asked + Duration::from_millis(50)).await;
    android.set(PORT, Some(CHAINED));
    send(&tunnel, app(PORT), e, b"to e").await?;
    tokio::time::sleep_until(asked + Duration::from_millis(450)).await;
    send(
        &tunnel,
        app(PORT),
        dns,
        &query(b"\x07private\x04test\x00", 1),
    )
    .await?;
    tokio::time::sleep(Duration::from_millis(500)).await;
    assert!(
        !heard_private(&dns_heard),
        "the chained app's lookup reached the network's resolver"
    );
    Ok(())
}

/// No answer comes late here: the direct app's question is answered at once, but its mapping's socket
/// takes 300 ms to protect. The port goes to a chained app meanwhile, whose lookup Android names at once.
/// The old app's mapping does not open: the chained app's datagrams to its destination, for three
/// seconds without a pause of a second, go through the tool. The old app's datagram is dropped, as
/// both answers are near it (eighth review of unit 9, finding 1).
#[tokio::test(flavor = "current_thread")]
async fn a_mapping_still_opening_when_a_lookup_names_the_new_app_does_not_open() -> Outcome {
    const PORT: u16 = 50_703;
    let (a, heard) = listening().await?;
    let tool = proxy(Settings::default()).await?;
    let android = Arc::new(Staged::default());
    android.set(PORT, Some(DIRECT));
    let (engine, tunnel) = engine_with(chain(tool.address), &Limits::default(), android.clone())?;
    let (dns, dns_heard) = deaf_resolver(&engine).await?;
    android.protect_in(Duration::from_millis(300));
    send(&tunnel, app(PORT), a, b"x").await?;
    let asked = android.asked_about(a).await?;
    tokio::time::sleep_until(asked + Duration::from_millis(50)).await;
    android.set(PORT, Some(CHAINED));
    send(
        &tunnel,
        app(PORT),
        dns,
        &query(b"\x07private\x04test\x00", 1),
    )
    .await?;
    tokio::time::sleep_until(asked + Duration::from_millis(450)).await;
    android.protect_in(Duration::ZERO);
    for _ in 0..15 {
        send(&tunnel, app(PORT), a, b"y").await?;
        tokio::time::sleep(Duration::from_millis(200)).await;
    }
    tokio::time::sleep(Duration::from_millis(500)).await;
    assert!(!heard_private(&dns_heard), "the lookup went to the network");
    assert_eq!(heard_from(&heard, b"x").len(), 0, "the old app's datagram");
    let (direct, all) = left_directly(&heard, b"y", &tool);
    assert_eq!(
        direct, 0,
        "{direct} of {all} left directly over three seconds"
    );
    Ok(())
}

/// The same for a flow of lookups: the direct app's lookup is named at once, but its flow's socket
/// takes 300 ms to protect; the port goes to a chained app meanwhile, whose datagram Android names at
/// once. The old flow does not open: the chained app's lookup stays off the network's resolver.
#[tokio::test(flavor = "current_thread")]
async fn a_flow_of_lookups_still_opening_when_a_datagram_names_the_new_app_does_not_open() -> Outcome
{
    const PORT: u16 = 50_704;
    let (e, _) = listening().await?;
    let tool = proxy(Settings::default()).await?;
    let android = Arc::new(Staged::default());
    android.set(PORT, Some(DIRECT));
    let (engine, tunnel) = engine_with(chain(tool.address), &Limits::default(), android.clone())?;
    let (dns, dns_heard) = deaf_resolver(&engine).await?;
    android.protect_in(Duration::from_millis(300));
    send(
        &tunnel,
        app(PORT),
        dns,
        &query(b"\x06public\x04test\x00", 1),
    )
    .await?;
    let asked = android.asked_about(dns).await?;
    tokio::time::sleep_until(asked + Duration::from_millis(50)).await;
    android.set(PORT, Some(CHAINED));
    send(&tunnel, app(PORT), e, b"to e").await?;
    tokio::time::sleep_until(asked + Duration::from_millis(450)).await;
    send(
        &tunnel,
        app(PORT),
        dns,
        &query(b"\x07private\x04test\x00", 1),
    )
    .await?;
    tokio::time::sleep(Duration::from_millis(500)).await;
    assert!(
        !heard_private(&dns_heard),
        "the chained app's lookup reached the network's resolver"
    );
    Ok(())
}

/// A chained app's stand-in whose name gave way in the map (which holds one name here); the port is
/// handed to another chained app, through the same tool, which sends to that stand-in after a pause. The
/// new app gets no way from the old app's peer: the map names nothing there for it, so the stand-in is
/// unreachable, and nothing reaches the old app's name (seventh review of unit 9, finding 4). It passes on
/// the engine before that fix as well: the answer naming the new app ends the old app's mapping before
/// the way is looked for, so the fallback never meets another app's peer here; the engine's own test
/// `only_the_same_app_keeps_a_live_stand_ins_way` reaches that case (eighth review, finding 4).
// Not in option B's lab build (the standins-b feature): its floor keeps a name 2 minutes after its last use
// (`datapavan_net::standins::FLOOR`), so the map's one name does not give way within a test; main's build runs it.
#[cfg(not(feature = "standins-b"))]
#[tokio::test(flavor = "current_thread")]
async fn another_app_gets_no_way_from_the_old_apps_stand_in() -> Outcome {
    const PORT: u16 = 50_309;
    const ALSO_CHAINED: u32 = 10_301;
    let echo = udp_echo().await?;
    let mut settings = Settings::default();
    settings.names.insert("a.test".into(), echo.ip());
    let tool = proxy(settings).await?;
    let mut both = chain(tool.address);
    both.apps = Some(HashSet::from([CHAINED, ALSO_CHAINED]));
    let owners = Arc::new(Owners::default());
    owners.set(CHAINED_PORT, Some(CHAINED));
    owners.set(PORT, Some(CHAINED));
    let limits = Limits {
        stand_ins: 1,
        ..quick_reask()
    };
    let (engine, tunnel) = engine_with(both, &limits, owners.clone())?;
    let a = SocketAddr::from((stand_in(&tunnel, b"\x01a\x04test\x00").await?, echo.port()));
    send(&tunnel, app(PORT), a, b"x").await?;
    assert_eq!(receive(&tunnel).await?, Some((a, b"x".to_vec())));
    stand_in(&tunnel, b"\x01b\x04test\x00").await?;
    owners.set(PORT, Some(ALSO_CHAINED));
    tokio::time::sleep(Duration::from_millis(200)).await;
    send(&tunnel, app(PORT), a, b"y").await?;
    let echoed: Vec<_> = everything(&tunnel)
        .await
        .into_iter()
        .filter(|(_, payload)| payload == b"y")
        .collect();
    assert!(echoed.is_empty(), "the new app reached the old app's name");
    let unnamed = engine.flows().into_iter().any(|flow| {
        flow.destination == a
            && flow.uid == Some(ALSO_CHAINED)
            && flow.outcome == datapavan_net::engine::Outcome::Opened
    });
    assert!(!unnamed, "a flow of the new app to the old app's name");
    Ok(())
}

/// The reverse of `an_older_answer_opens_no_way_once_a_lookup_named_the_new_app`: the old app is the
/// chained one. Its question about a new destination is slow (300 ms); the port goes to a direct app 50 ms
/// after it began, whose lookup Android answers at once. The chained app's own datagram, which came
/// less than `udp_reask` from both answers, does not leave directly: who sent it cannot be told, and it
/// is dropped (eighth review of unit 9, finding 1).
#[tokio::test(flavor = "current_thread")]
async fn a_chained_apps_datagram_does_not_leave_directly_once_a_lookup_names_a_direct_app()
-> Outcome {
    const PORT: u16 = 50_710;
    let (a, heard) = listening().await?;
    let tool = proxy(Settings::default()).await?;
    let android = Arc::new(Staged::default());
    android.set(PORT, Some(CHAINED));
    android.delay(a, Duration::from_millis(300));
    let (engine, tunnel) = engine_with(chain(tool.address), &Limits::default(), android.clone())?;
    let (dns, _) = deaf_resolver(&engine).await?;
    send(&tunnel, app(PORT), a, b"x").await?;
    let asked = android.asked_about(a).await?;
    tokio::time::sleep_until(asked + Duration::from_millis(50)).await;
    android.set(PORT, Some(DIRECT));
    let public = query(b"\x06public\x04test\x00", 1);
    send(&tunnel, app(PORT), dns, &public).await?;
    tokio::time::sleep(Duration::from_millis(1_200)).await;
    let (direct, _) = left_directly(&heard, b"x", &tool);
    assert_eq!(direct, 0, "the chained app's datagram left directly");
    assert!(engine.counters()[UDP_AMBIGUOUS] >= 1);
    Ok(())
}

/// A front for the test proxy that lets each connection through only after `delay`, as a tool slow to
/// answer its handshake.
async fn slow_front(to: SocketAddr, delay: Duration) -> io::Result<SocketAddr> {
    let listener = TcpListener::bind("127.0.0.1:0").await?;
    let at = listener.local_addr()?;
    tokio::spawn(async move {
        while let Ok((mut inbound, _)) = listener.accept().await {
            tokio::spawn(async move {
                tokio::time::sleep(delay).await;
                if let Ok(mut outbound) = tokio::net::TcpStream::connect(to).await {
                    let _ = tokio::io::copy_bidirectional(&mut inbound, &mut outbound).await;
                }
            });
        }
    });
    Ok(at)
}

/// The chained app's datagram waits while the tool answers its handshake slowly (3 s); the port goes to
/// a direct app 1.5 s after the question, well beyond `udp_reask`, and the direct app's lookup names it.
/// The chained app's datagram does not leave directly, however long its way took to open: the newest
/// answer opens no way for the old app either, and so it is dropped (eighth review of unit 9, finding
/// 1), and counted as late, its app having lost the socket, not as ambiguous (tenth review, section 2:
/// the count of what is dropped as its way is found stale).
#[tokio::test(flavor = "current_thread")]
async fn a_chained_apps_datagram_does_not_leave_directly_after_a_slow_handshake() -> Outcome {
    const PORT: u16 = 50_711;
    let (a, heard) = listening().await?;
    let tool = proxy(Settings::default()).await?;
    let front = slow_front(tool.address, Duration::from_secs(3)).await?;
    let android = Arc::new(Staged::default());
    android.set(PORT, Some(CHAINED));
    let (engine, tunnel) = engine_with(chain(front), &Limits::default(), android.clone())?;
    let (dns, _) = deaf_resolver(&engine).await?;
    send(&tunnel, app(PORT), a, b"x").await?;
    let asked = android.asked_about(a).await?;
    tokio::time::sleep_until(asked + Duration::from_millis(1_500)).await;
    android.set(PORT, Some(DIRECT));
    let public = query(b"\x06public\x04test\x00", 1);
    send(&tunnel, app(PORT), dns, &public).await?;
    tokio::time::sleep_until(asked + Duration::from_millis(4_000)).await;
    let (direct, _) = left_directly(&heard, b"x", &tool);
    assert_eq!(direct, 0, "the chained app's datagram left directly");
    let counters = engine.counters();
    assert_eq!(
        counters[UDP_MAPPINGS], 0,
        "a mapping for an app that lost the socket"
    );
    assert_eq!((counters[UDP_AMBIGUOUS], counters[UDP_LATE]), (0, 1));
    Ok(())
}

/// The chained app's lookup of `private.test` asks slowly (300 ms); the port goes to a direct app 50 ms
/// after, whose datagram Android names at once. The chained app's lookup stays off the network's
/// resolver: it came less than `udp_reask` from both answers, and is dropped (eighth review of unit 9,
/// finding 1).
#[tokio::test(flavor = "current_thread")]
async fn a_chained_apps_lookup_stays_off_the_network_once_a_direct_app_is_named() -> Outcome {
    const PORT: u16 = 50_712;
    let (e, _) = listening().await?;
    let tool = proxy(Settings::default()).await?;
    let android = Arc::new(Staged::default());
    android.set(PORT, Some(CHAINED));
    let (engine, tunnel) = engine_with(chain(tool.address), &Limits::default(), android.clone())?;
    let (dns, dns_heard) = deaf_resolver(&engine).await?;
    android.delay(dns, Duration::from_millis(300));
    let private = query(b"\x07private\x04test\x00", 16);
    send(&tunnel, app(PORT), dns, &private).await?;
    let asked = android.asked_about(dns).await?;
    tokio::time::sleep_until(asked + Duration::from_millis(50)).await;
    android.set(PORT, Some(DIRECT));
    send(&tunnel, app(PORT), e, b"to e").await?;
    tokio::time::sleep_until(asked + Duration::from_millis(1_200)).await;
    assert!(
        !heard_private(&dns_heard),
        "the chained app's lookup reached the network's resolver"
    );
    Ok(())
}

/// The chained app's first datagram opens its mapping through a tool that accepts the connection and
/// never answers its handshake; the port goes to a direct app 1.2 s later, beyond `udp_reask`, which
/// sends to a new destination. The direct app's datagram neither waits for the old app's tool nor fails
/// with it: another app's opener is none of its own (eighth review of unit 9, finding 5).
#[tokio::test(flavor = "current_thread")]
async fn a_direct_app_does_not_wait_for_the_old_apps_tool() -> Outcome {
    const PORT: u16 = 50_713;
    let hung = TcpListener::bind("127.0.0.1:0").await?;
    let hung_at = hung.local_addr()?;
    tokio::spawn(async move {
        let mut kept = Vec::new();
        while let Ok((stream, _)) = hung.accept().await {
            kept.push(stream);
        }
    });
    let (a, _) = listening().await?;
    let (e, e_heard) = listening().await?;
    let android = Arc::new(Staged::default());
    android.set(PORT, Some(CHAINED));
    let limits = Limits {
        connect_timeout: Duration::from_secs(4),
        ..Limits::default()
    };
    let (_engine, tunnel) = engine_with(chain(hung_at), &limits, android.clone())?;
    send(&tunnel, app(PORT), a, b"x").await?;
    let asked = android.asked_about(a).await?;
    tokio::time::sleep_until(asked + Duration::from_millis(1_200)).await;
    android.set(PORT, Some(DIRECT));
    let sent = std::time::Instant::now();
    send(&tunnel, app(PORT), e, b"to e").await?;
    let until = tokio::time::Instant::now() + Duration::from_secs(3);
    while heard_from(&e_heard, b"to e").is_empty() {
        if tokio::time::Instant::now() > until {
            return Err("the direct app's datagram never arrived".into());
        }
        tokio::time::sleep(Duration::from_millis(5)).await;
    }
    let took = sent.elapsed();
    assert!(took < Duration::from_millis(1_000), "it waited {took:?}");
    Ok(())
}

/// Waits until `heard` has heard `payload`, for up to `within`.
async fn until_heard(heard: &Heard, payload: &[u8], within: Duration) -> Outcome {
    let until = tokio::time::Instant::now() + within;
    while heard_from(heard, payload).is_empty() {
        if tokio::time::Instant::now() > until {
            return Err(format!("{} never arrived", String::from_utf8_lossy(payload)).into());
        }
        tokio::time::sleep(Duration::from_millis(5)).await;
    }
    Ok(())
}

/// The chained app's first datagram waits while the tool answers its handshake slowly (2.5 s); its
/// retry comes 1.2 s later, beyond `udp_reask` from the only answer, and no other app ever holds the
/// port. The retry asks Android as it comes, waits behind the first, and leaves through the tool with
/// it: nothing is dropped, ambiguous or late (ninth review of unit 9, finding 1).
#[tokio::test(flavor = "current_thread")]
async fn a_retry_held_behind_a_slow_handshake_leaves_through_the_tool() -> Outcome {
    const PORT: u16 = 50_900;
    let (a, heard) = listening().await?;
    let tool = proxy(Settings::default()).await?;
    let front = slow_front(tool.address, Duration::from_millis(2_500)).await?;
    let android = Arc::new(Staged::default());
    android.set(PORT, Some(CHAINED));
    let (engine, tunnel) = engine_with(chain(front), &Limits::default(), android.clone())?;
    send(&tunnel, app(PORT), a, b"first").await?;
    let asked = android.asked_about(a).await?;
    tokio::time::sleep_until(asked + Duration::from_millis(1_200)).await;
    send(&tunnel, app(PORT), a, b"retry").await?;
    until_heard(&heard, b"retry", Duration::from_secs(4)).await?;
    assert_eq!(left_directly(&heard, b"first", &tool), (0, 1));
    assert_eq!(left_directly(&heard, b"retry", &tool), (0, 1));
    let counters = engine.counters();
    assert_eq!((counters[UDP_AMBIGUOUS], counters[UDP_LATE]), (0, 0));
    Ok(())
}

/// The same on the direct path, with the socket's protection slow (2.5 s) (ninth review of unit 9,
/// finding 1).
#[tokio::test(flavor = "current_thread")]
async fn a_retry_held_behind_a_slow_protect_leaves_directly() -> Outcome {
    const PORT: u16 = 50_901;
    let (a, heard) = listening().await?;
    let tool = proxy(Settings::default()).await?;
    let android = Arc::new(Staged::default());
    android.set(PORT, Some(DIRECT));
    let (engine, tunnel) = engine_with(chain(tool.address), &Limits::default(), android.clone())?;
    android.protect_in(Duration::from_millis(2_500));
    send(&tunnel, app(PORT), a, b"first").await?;
    let asked = android.asked_about(a).await?;
    tokio::time::sleep_until(asked + Duration::from_millis(1_200)).await;
    send(&tunnel, app(PORT), a, b"retry").await?;
    until_heard(&heard, b"retry", Duration::from_secs(4)).await?;
    assert_eq!(heard_from(&heard, b"first").len(), 1);
    assert_eq!(heard_from(&heard, b"retry").len(), 1);
    let counters = engine.counters();
    assert_eq!((counters[UDP_AMBIGUOUS], counters[UDP_LATE]), (0, 0));
    Ok(())
}

/// A chatty peer of the direct app's mapping sends every 50 ms, on and on, once Android hands the port
/// to the chained app, which never sends. What only comes in asks Android again at most once in each
/// `udp_reask` (100 ms here), and the mapping ends once the answer names another app: what the peer
/// sends reaches the port's next app for no longer than that, not until the mapping idles out (ninth
/// review of unit 9, finding 2).
#[tokio::test(flavor = "current_thread")]
async fn a_peer_of_the_old_apps_mapping_reaches_the_ports_next_app_only_briefly() -> Outcome {
    chatter_after_a_handover(50_903, (DIRECT, CHAINED)).await
}

/// The same through the tool: a chatty peer of the chained app's mapping, whose answers come in by the
/// tool's relay, once Android hands the port to a direct app that never sends (tenth review of unit 9,
/// section 2: the relayed path).
#[tokio::test(flavor = "current_thread")]
async fn a_peer_of_the_old_chained_apps_mapping_reaches_the_ports_next_app_only_briefly() -> Outcome
{
    chatter_after_a_handover(50_906, (CHAINED, DIRECT)).await
}

/// A peer that the app `old` on `port` sends to once, and that sends back every 50 ms, on and on, once
/// Android hands the port to `new`, which never sends: it reaches the app no more 400 ms after the
/// handover, and Android is asked again.
async fn chatter_after_a_handover(port: u16, (old, new): (u32, u32)) -> Outcome {
    let peer = UdpSocket::bind("127.0.0.1:0").await?;
    let at = peer.local_addr()?;
    tokio::spawn(async move {
        let mut buffer = [0u8; 64];
        if let Ok((_, from)) = peer.recv_from(&mut buffer).await {
            loop {
                let _ = peer.send_to(b"chatter", from).await;
                tokio::time::sleep(Duration::from_millis(50)).await;
            }
        }
    });
    let tool = proxy(Settings::default()).await?;
    let android = Arc::new(Staged::default());
    android.set(port, Some(old));
    let limits = Limits {
        udp_idle: Duration::from_secs(2),
        ..quick_reask()
    };
    let (_engine, tunnel) = engine_with(chain(tool.address), &limits, android.clone())?;
    send(&tunnel, app(port), at, b"hello").await?;
    receive(&tunnel).await?.ok_or("the peer's first datagram")?;
    android.set(port, Some(new));
    let handed = tokio::time::Instant::now();
    let mut late = 0;
    while handed.elapsed() < Duration::from_millis(1_500) {
        if let Ok(Ok(Some(_))) =
            tokio::time::timeout(Duration::from_millis(100), receive(&tunnel)).await
            && handed.elapsed() > Duration::from_millis(400)
        {
            late += 1;
        }
    }
    assert_eq!(late, 0, "the peer reached the port's next app {late} times");
    let asked = android
        .asked
        .lock()
        .unwrap_or_else(std::sync::PoisonError::into_inner)
        .len();
    assert!(asked >= 2, "Android was asked {asked} times");
    Ok(())
}

/// A front for the tool that takes each connection and closes it after `delay`, its handshake unanswered.
async fn closing_front(delay: Duration) -> io::Result<SocketAddr> {
    let listener = TcpListener::bind("127.0.0.1:0").await?;
    let at = listener.local_addr()?;
    tokio::spawn(async move {
        while let Ok((inbound, _)) = listener.accept().await {
            tokio::spawn(async move {
                tokio::time::sleep(delay).await;
                drop(inbound);
            });
        }
    });
    Ok(at)
}

/// The chained app's datagram waits while its way opens; the port goes to a direct app 1.2 s after the
/// question, whose datagram elsewhere Android names; then the tool closes the chained app's connection.
/// The chained app's datagram, whose app the socket is no more, is dropped with the way, and counted as
/// late (ninth review of unit 9, finding 6).
#[tokio::test(flavor = "current_thread")]
async fn a_datagram_dropped_as_its_way_fails_is_counted() -> Outcome {
    const PORT: u16 = 50_904;
    let (a, heard) = listening().await?;
    let (e, e_heard) = listening().await?;
    let front = closing_front(Duration::from_millis(1_600)).await?;
    let android = Arc::new(Staged::default());
    android.set(PORT, Some(CHAINED));
    let (engine, tunnel) = engine_with(chain(front), &Limits::default(), android.clone())?;
    send(&tunnel, app(PORT), a, b"x").await?;
    let asked = android.asked_about(a).await?;
    tokio::time::sleep_until(asked + Duration::from_millis(1_200)).await;
    android.set(PORT, Some(DIRECT));
    send(&tunnel, app(PORT), e, b"to e").await?;
    until_heard(&e_heard, b"to e", Duration::from_secs(1)).await?;
    let until = asked + Duration::from_secs(4);
    loop {
        let counters = engine.counters();
        let dropped = counters[UDP_AMBIGUOUS] + counters.get(UDP_LATE).copied().unwrap_or(0);
        if dropped > 0 {
            break;
        }
        if tokio::time::Instant::now() > until {
            return Err("the chained app's datagram was never counted".into());
        }
        tokio::time::sleep(Duration::from_millis(10)).await;
    }
    assert_eq!(
        heard_from(&heard, b"x").len(),
        0,
        "the chained app's datagram left"
    );
    let counters = engine.counters();
    assert_eq!((counters[UDP_AMBIGUOUS], counters[UDP_LATE]), (0, 1));
    Ok(())
}

/// Sends `payload` from the app's `port` to `to` every 20 ms until `until`, a stream that never pauses
/// for `udp_reask`; and among it each of `once`'s payloads to its destination, once its instant has come.
async fn stream_until(
    tunnel: &UnixDatagram,
    (port, to, payload): (u16, SocketAddr, &[u8]),
    until: tokio::time::Instant,
    once: &[(tokio::time::Instant, SocketAddr, &[u8])],
) -> Outcome {
    let mut sent = vec![false; once.len()];
    while tokio::time::Instant::now() < until {
        for (index, &(at, other, said)) in once.iter().enumerate() {
            if !sent[index] && tokio::time::Instant::now() >= at {
                sent[index] = true;
                send(tunnel, app(port), other, said).await?;
            }
        }
        send(tunnel, app(port), to, payload).await?;
        tokio::time::sleep(Duration::from_millis(20)).await;
    }
    Ok(())
}

/// The direct app streams every 20 ms through its mapping. Its lookup asks Android, then waits for a
/// slow protect (2 s); a second lookup from that socket, 600 ms after the first's question and so beyond
/// `udp_reask` (300 ms here) from every answer, goes behind it, taken for the direct app's by the
/// stream alone. 50 ms later the port goes to the chained app, whose datagram to a new destination
/// asks Android, which names it, less than `udp_reask` after the second lookup. As it came, the
/// answers took that lookup for the direct app; the answer near it names the chained app: a handover
/// fell near it, and who sent it cannot be told. It is dropped as ambiguous, never answered under the
/// chained app (tenth review of unit 9, minor 1). The first lookup, whose app holds the socket no
/// more, is dropped as late.
#[tokio::test(flavor = "current_thread")]
async fn a_lookup_taken_for_one_app_is_dropped_once_an_answer_near_it_names_another() -> Outcome {
    const PORT: u16 = 50_905;
    let (a, a_heard) = listening().await?;
    let (e, _) = listening().await?;
    let tool = proxy(Settings::default()).await?;
    let android = Arc::new(Staged::default());
    android.set(PORT, Some(DIRECT));
    let reask = Duration::from_millis(300);
    let limits = Limits {
        udp_reask: reask,
        ..Limits::default()
    };
    let (engine, tunnel) = engine_with(chain(tool.address), &limits, android.clone())?;
    let (dns, heard) = deaf_resolver(&engine).await?;
    send(&tunnel, app(PORT), a, b"tick").await?;
    until_heard(&a_heard, b"tick", Duration::from_secs(2)).await?;
    android.protect_in(Duration::from_secs(2));
    send(&tunnel, app(PORT), dns, &query(b"\x05first\x04test\x00", 1)).await?;
    let asked = android.asked_about(dns).await?;
    let second = query(b"\x06second\x04test\x00", 1);
    let once = [(asked + Duration::from_millis(600), dns, &second[..])];
    let handed = asked + Duration::from_millis(650);
    stream_until(&tunnel, (PORT, a, &b"tick"[..]), handed, &once).await?;
    android.set(PORT, Some(CHAINED));
    send(&tunnel, app(PORT), e, b"chained app").await?;
    let near = android.asked_about(e).await?;
    assert!(
        near < asked + Duration::from_millis(600) + reask,
        "the chained app's question came {:?} after the first lookup's: not near the second",
        near.duration_since(asked)
    );
    tokio::time::sleep_until(asked + Duration::from_millis(3_500)).await;
    assert!(
        !uids_to(&engine, dns).contains(&Some(CHAINED)),
        "the direct app's lookup went under the chained app"
    );
    assert!(heard_so_far(&heard).iter().all(|(_, said)| *said != second));
    let counters = engine.counters();
    assert_eq!((counters[UDP_AMBIGUOUS], counters[UDP_LATE]), (1, 1));
    Ok(())
}

/// The direct app streams every 20 ms through its mapping. Its lookup asks Android, then waits for a
/// slow protect (1.5 s); a second lookup, 300 ms after the first's question and so beyond `udp_reask`
/// (100 ms here) from it, goes behind it, taken for the direct app's by the stream alone. The stream
/// then pauses for 200 ms and asks Android again as it goes on, so that no answer lies near the second
/// lookup any more. No other app ever holds the port: the second lookup keeps whose it was taken for
/// as it came, and both reach the network's resolver, nothing dropped (tenth review of unit 9, section
/// 2: the presumption a datagram held behind others takes as it comes).
#[tokio::test(flavor = "current_thread")]
async fn a_lookup_held_behind_a_slow_protect_keeps_whose_it_was_taken_for() -> Outcome {
    const PORT: u16 = 50_907;
    let (a, a_heard) = listening().await?;
    let tool = proxy(Settings::default()).await?;
    let android = Arc::new(Staged::default());
    android.set(PORT, Some(DIRECT));
    let (engine, tunnel) = engine_with(chain(tool.address), &quick_reask(), android.clone())?;
    let (dns, heard) = deaf_resolver(&engine).await?;
    send(&tunnel, app(PORT), a, b"tick").await?;
    until_heard(&a_heard, b"tick", Duration::from_secs(2)).await?;
    android.protect_in(Duration::from_millis(1_500));
    let first = query(b"\x05first\x04test\x00", 1);
    send(&tunnel, app(PORT), dns, &first).await?;
    let asked = android.asked_about(dns).await?;
    let second = query(b"\x06second\x04test\x00", 1);
    let once = [(asked + Duration::from_millis(300), dns, &second[..])];
    let paused = asked + Duration::from_millis(400);
    stream_until(&tunnel, (PORT, a, &b"tick"[..]), paused, &once).await?;
    tokio::time::sleep_until(paused + Duration::from_millis(200)).await;
    send(&tunnel, app(PORT), a, b"tick").await?;
    let until = asked + Duration::from_secs(4);
    let both = |heard: &Heard| {
        let heard = heard_so_far(heard);
        [&first, &second]
            .iter()
            .all(|lookup| heard.iter().any(|(_, said)| said == *lookup))
    };
    while !both(&heard) {
        if tokio::time::Instant::now() > until {
            let counters = engine.counters();
            return Err(format!(
                "the lookups never both arrived; dropped: ambiguous {}, late {}",
                counters[UDP_AMBIGUOUS], counters[UDP_LATE]
            )
            .into());
        }
        tokio::time::sleep(Duration::from_millis(10)).await;
    }
    let counters = engine.counters();
    assert_eq!((counters[UDP_AMBIGUOUS], counters[UDP_LATE]), (0, 0));
    Ok(())
}

/// After a pause, a burst of five datagrams to a destination the app knows waits behind the first,
/// whose question Android answers slowly (200 ms): each that goes behind joins that question, and the
/// pause costs one question, not one for each (tenth review of unit 9, section 2).
#[tokio::test(flavor = "current_thread")]
async fn datagrams_held_behind_one_cost_one_question() -> Outcome {
    const PORT: u16 = 50_908;
    let (a, heard) = listening().await?;
    let tool = proxy(Settings::default()).await?;
    let android = Arc::new(Staged::default());
    android.set(PORT, Some(DIRECT));
    let (_engine, tunnel) = engine_with(chain(tool.address), &quick_reask(), android.clone())?;
    send(&tunnel, app(PORT), a, b"first").await?;
    until_heard(&heard, b"first", Duration::from_secs(2)).await?;
    android.delay(a, Duration::from_millis(200));
    tokio::time::sleep(Duration::from_millis(300)).await;
    let asked = || {
        android
            .asked
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner)
            .len()
    };
    let before = asked();
    for _ in 0..5 {
        send(&tunnel, app(PORT), a, b"after a pause").await?;
    }
    let until = tokio::time::Instant::now() + Duration::from_secs(3);
    while heard_from(&heard, b"after a pause").len() < 5 {
        if tokio::time::Instant::now() > until {
            return Err("the burst never all arrived".into());
        }
        tokio::time::sleep(Duration::from_millis(5)).await;
    }
    assert_eq!(asked() - before, 1, "questions to Android for one pause");
    Ok(())
}

// ADR 0044, unit 9b: a stand-in's answers told apart by what the protocol itself carries. The scripted
// relay sends each answer from the address the test chooses, as a tool reaches a name's server, in
// IPv4 and in IPv6; the stand-ins themselves are IPv4, as the network part gives them.

/// The addresses a tool reaches for two names on `port`, in IPv4 and in IPv6.
fn far_pairs(port: u16) -> [(SocketAddr, SocketAddr); 2] {
    [
        (
            SocketAddr::from(([198, 51, 100, 10], port)),
            SocketAddr::from(([198, 51, 100, 11], port)),
        ),
        (
            SocketAddr::new(
                "2001:db8::10"
                    .parse()
                    .unwrap_or(IpAddr::V4(Ipv4Addr::UNSPECIFIED)),
                port,
            ),
            SocketAddr::new(
                "2001:db8::11"
                    .parse()
                    .unwrap_or(IpAddr::V4(Ipv4Addr::UNSPECIFIED)),
                port,
            ),
        ),
    ]
}

/// A STUN message of RFC 8489 (5), written by hand: its type, length, the magic cookie and the
/// transaction ID `id`, then an XOR-MAPPED-ADDRESS of zeros when it is a response.
fn stun(kind: u16, id: [u8; 12]) -> Vec<u8> {
    let response = kind & 0x0110 != 0;
    let mut message = kind.to_be_bytes().to_vec();
    message.extend_from_slice(&[0, if response { 12 } else { 0 }, 0x21, 0x12, 0xa4, 0x42]);
    message.extend_from_slice(&id);
    if response {
        message.extend_from_slice(&[0, 0x20, 0, 8, 0, 1, 0, 0, 0, 0, 0, 0]);
    }
    message
}

/// A Binding request with the transaction ID `n` in each byte, and its success response.
fn binding(n: u8) -> (Vec<u8>, Vec<u8>) {
    (stun(0x0001, [n; 12]), stun(0x0101, [n; 12]))
}

/// What a scripted engine's test holds: the engine, the tunnel, the relay and the engine's address at it,
/// and what the relay hears.
type Scripted = (Engine, UnixDatagram, Arc<UdpSocket>, SocketAddr, Script);

/// An engine chained through a scripted relay, whose chained app looks up each of `names` and sends the
/// stand-in it gets, on `port`, the payload paired with it: the stand-ins, and what the test holds once
/// the relay heard every datagram.
async fn asked_by_script(
    names: &[(&[u8], &[u8])],
    port: u16,
) -> Result<(Vec<SocketAddr>, Scripted), Box<dyn std::error::Error>> {
    let (stand_ins, _, scripted) = asked_through(names, port).await?;
    Ok((stand_ins, scripted))
}

/// As [`asked_by_script`], with the engine's address each datagram came from at the relay: one for
/// each association (ADR 0044, unit 9b).
async fn asked_through(
    names: &[(&[u8], &[u8])],
    port: u16,
) -> Result<(Vec<SocketAddr>, Vec<SocketAddr>, Scripted), Box<dyn std::error::Error>> {
    let (proxy, relay, mut script) = scripted().await?;
    let (engine, tunnel) = engine(chain(proxy))?;
    let mut stand_ins = Vec::new();
    for (name, _) in names {
        stand_ins.push(SocketAddr::from((stand_in(&tunnel, name).await?, port)));
    }
    let mut engine_ats = Vec::new();
    for (to, (_, payload)) in stand_ins.iter().zip(names) {
        send(&tunnel, app(CHAINED_PORT), *to, payload).await?;
        engine_ats.push(heard_from_engine(&mut script).await?);
    }
    let engine_at = *engine_ats.last().ok_or("no datagram")?;
    Ok((
        stand_ins,
        engine_ats,
        (engine, tunnel, relay, engine_at, script),
    ))
}

/// Two stand-ins wait on one port with a STUN request each; their responses come from addresses the app
/// never saw, the second name's first: each reaches the app from its own stand-in, by its transaction
/// ID, and later answers follow each one's address. Before unit 9b both were dropped.
#[tokio::test(flavor = "current_thread")]
async fn two_stun_stand_ins_on_one_port_each_get_their_own_answer() -> Outcome {
    for (far_a, far_b) in far_pairs(3_478) {
        let ((a_asks, a_answer), (b_asks, b_answer)) = (binding(0xa1), binding(0xb2));
        let (stand_ins, (engine, tunnel, relay, engine_at, _script)) = asked_by_script(
            &[
                (b"\x01a\x04test\x00", &a_asks),
                (b"\x01b\x04test\x00", &b_asks),
            ],
            3_478,
        )
        .await?;
        let (a, b) = (stand_ins[0], stand_ins[1]);
        for (from, answer) in [(far_b, &b_answer), (far_a, &a_answer)] {
            relay
                .send_to(&relayed(header_by_address(from), answer), engine_at)
                .await?;
        }
        assert_eq!(
            receive(&tunnel).await?,
            Some((b, b_answer.clone())),
            "{far_b}"
        );
        assert_eq!(
            receive(&tunnel).await?,
            Some((a, a_answer.clone())),
            "{far_a}"
        );
        for (from, said) in [(far_a, &b"a later"[..]), (far_b, b"b later")] {
            relay
                .send_to(&relayed(header_by_address(from), said), engine_at)
                .await?;
            let to = if from == far_a { a } else { b };
            assert_eq!(receive(&tunnel).await?, Some((to, said.to_vec())));
        }
        let counters = engine.counters();
        assert_eq!(
            (
                counters[UDP_IDENTIFIED],
                counters[UDP_UNMATCHED],
                counters[UDP_UNIDENTIFIED]
            ),
            (1, 0, 0),
            "{far_a}: the first answer told by its ID, the second alone"
        );
    }
    Ok(())
}

/// A stranger's STUN response, with another transaction ID, from the port the app asked, before the
/// real one: it takes no stand-in, whether the stand-in waits alone or beside another, and the real one
/// then binds it. Before unit 9b the stranger took a stand-in that waited alone.
#[tokio::test(flavor = "current_thread")]
async fn a_stun_response_with_another_id_takes_no_stand_in() -> Outcome {
    for (server, stranger) in far_pairs(3_478) {
        for alone in [true, false] {
            let ((asks, answer), (other_asks, _)) = (binding(0x11), binding(0x22));
            let mut names: Vec<(&[u8], &[u8])> = vec![(b"\x01a\x04test\x00", &asks)];
            if !alone {
                names.push((b"\x01b\x04test\x00", &other_asks));
            }
            let (stand_ins, (engine, tunnel, relay, engine_at, _script)) =
                asked_by_script(&names, 3_478).await?;
            let forged = stun(0x0101, [0x33; 12]);
            relay
                .send_to(&relayed(header_by_address(stranger), &forged), engine_at)
                .await?;
            relay
                .send_to(&relayed(header_by_address(server), &answer), engine_at)
                .await?;
            assert_eq!(
                receive(&tunnel).await?,
                Some((stand_ins[0], answer.clone())),
                "{server}, alone: {alone}"
            );
            assert!(
                silent(&tunnel).await,
                "the stranger's answer reached the app"
            );
            assert_eq!(engine.counters()[UDP_UNIDENTIFIED], 1);
            // Bound to the server's address, the stand-in is no stranger's later either.
            relay
                .send_to(&relayed(header_by_address(stranger), b"later"), engine_at)
                .await?;
            if alone {
                assert!(
                    silent(&tunnel).await,
                    "the stranger took the bound stand-in"
                );
                assert_eq!(engine.counters()[UDP_FILTERED], 1);
            }
        }
    }
    Ok(())
}

/// Two QUIC stand-ins on port 443, both of version 1, whose clients send no source connection ID, as
/// Chromium's do: each server Initial, built with the server keys of its own client's destination ID,
/// reaches its own stand-in, in crossed order, told by the keys alone; a datagram that is no QUIC for
/// either, sent first, is dropped and counted.
#[tokio::test(flavor = "current_thread")]
async fn two_quic_stand_ins_are_told_by_their_initial_keys() -> Outcome {
    let ping = [0x01];
    let acked = [0x02, 0, 0, 0, 0];
    for (far_a, far_b) in far_pairs(443) {
        let (a_id, b_id) = ([0xa0; 8], [0xb0; 8]);
        let a_asks = datapavan_net::quic::client_initial(1, (&a_id, &[]), (0, &ping), 1200)
            .ok_or("a client Initial")?;
        let b_asks = datapavan_net::quic::client_initial(1, (&b_id, &[]), (0, &ping), 1200)
            .ok_or("a client Initial")?;
        let a_answer =
            datapavan_net::quic::server_initial(1, &a_id, (&[], &[0x5a; 8]), (0, &acked))
                .ok_or("a server Initial")?;
        let b_answer =
            datapavan_net::quic::server_initial(1, &b_id, (&[], &[0x5b; 8]), (0, &acked))
                .ok_or("a server Initial")?;
        let (stand_ins, (engine, tunnel, relay, engine_at, _script)) = asked_by_script(
            &[
                (b"\x01a\x04test\x00", &a_asks),
                (b"\x01b\x04test\x00", &b_asks),
            ],
            443,
        )
        .await?;
        let (a, b) = (stand_ins[0], stand_ins[1]);
        let not_quic = [0x40; 64];
        relay
            .send_to(&relayed(header_by_address(far_a), &not_quic), engine_at)
            .await?;
        for (from, answer) in [(far_b, &b_answer), (far_a, &a_answer)] {
            relay
                .send_to(&relayed(header_by_address(from), answer), engine_at)
                .await?;
        }
        assert_eq!(
            receive(&tunnel).await?,
            Some((b, b_answer.clone())),
            "{far_b}"
        );
        assert_eq!(
            receive(&tunnel).await?,
            Some((a, a_answer.clone())),
            "{far_a}"
        );
        let counters = engine.counters();
        assert_eq!(
            (
                counters[UDP_IDENTIFIED],
                counters[UDP_UNIDENTIFIED],
                counters[UDP_UNMATCHED]
            ),
            (1, 1, 0)
        );
    }
    Ok(())
}

/// A server that cannot go on with what a QUIC client sent answers with a Version Negotiation packet,
/// the client's IDs crossed, or a Retry, whose integrity tag holds the client's destination ID: each
/// reaches its own stand-in, crossed, while both wait on port 443. Neither client sends a source ID, so
/// the Retry, to an empty destination ID as either's would be, is told by its tag alone.
#[tokio::test(flavor = "current_thread")]
async fn a_version_negotiation_and_a_retry_find_their_stand_ins() -> Outcome {
    let ping = [0x01];
    for (far_a, far_b) in far_pairs(443) {
        let (a_id, a_source, b_id) = ([0xa0; 8], [0u8; 0], [0xb0; 8]);
        let a_asks = datapavan_net::quic::client_initial(1, (&a_id, &a_source), (0, &ping), 1200)
            .ok_or("a client Initial")?;
        let b_asks = datapavan_net::quic::client_initial(1, (&b_id, &[]), (0, &ping), 1200)
            .ok_or("a client Initial")?;
        let mut negotiation = vec![0xc5, 0, 0, 0, 0, 0];
        negotiation.extend_from_slice(&a_source);
        negotiation.push(8);
        negotiation.extend_from_slice(&a_id);
        negotiation.extend_from_slice(&[0x6b, 0x33, 0x43, 0xcf]);
        let retry =
            datapavan_net::quic::retry(1, &b_id, (&[], &[0x5b; 8]), b"token").ok_or("a Retry")?;
        let (stand_ins, (engine, tunnel, relay, engine_at, _script)) = asked_by_script(
            &[
                (b"\x01a\x04test\x00", &a_asks),
                (b"\x01b\x04test\x00", &b_asks),
            ],
            443,
        )
        .await?;
        for (from, answer) in [(far_b, &retry), (far_a, &negotiation)] {
            relay
                .send_to(&relayed(header_by_address(from), answer), engine_at)
                .await?;
        }
        assert_eq!(
            receive(&tunnel).await?,
            Some((stand_ins[1], retry.clone())),
            "{far_b}"
        );
        assert_eq!(
            receive(&tunnel).await?,
            Some((stand_ins[0], negotiation.clone())),
            "{far_a}"
        );
        assert_eq!(engine.counters()[UDP_IDENTIFIED], 1);
    }
    Ok(())
}

/// A port, and for each of two stand-ins what the app asks and what answers it.
type Exchange<'a> = (u16, (&'a [u8], Vec<u8>), (&'a [u8], Vec<u8>));

/// A DNS query to a port other than 53 that reads strictly as one, and an NTP request to port 123,
/// each sent to two stand-ins at once: each answer reaches its own stand-in by the query's ID and
/// question, or by the request's transmit timestamp, from IPv4 and IPv6 addresses; one with another
/// ID is dropped and counted.
#[tokio::test(flavor = "current_thread")]
async fn dns_on_another_port_and_ntp_are_told_by_their_own_fields() -> Outcome {
    let dns_query = |id: u16, name: &[u8]| {
        let mut query = id.to_be_bytes().to_vec();
        query.extend_from_slice(&[0x01, 0, 0, 1, 0, 0, 0, 0, 0, 0]);
        query.extend_from_slice(name);
        query.extend_from_slice(&[0, 1, 0, 1]);
        query
    };
    let ntp = |mode: u8, at: usize, stamp: u64| {
        let mut packet = vec![0u8; 48];
        packet[0] = (4 << 3) | mode;
        packet[at..at + 8].copy_from_slice(&stamp.to_be_bytes());
        packet
    };
    let (a_query, b_query) = (
        dns_query(0x0a0a, b"\x01x\x04test\x00"),
        dns_query(0x0b0b, b"\x01y\x04test\x00"),
    );
    let (a_ntp, b_ntp) = (
        ntp(3, 40, 0xe9a1_0000_0000_0001),
        ntp(3, 40, 0xe9a1_0000_0000_0002),
    );
    let cases: [Exchange<'_>; 2] = [
        (
            5_353,
            (&a_query, dns_response(&a_query, 0x0a0a)),
            (&b_query, dns_response(&b_query, 0x0b0b)),
        ),
        (
            123,
            (&a_ntp, ntp(4, 24, 0xe9a1_0000_0000_0001)),
            (&b_ntp, ntp(4, 24, 0xe9a1_0000_0000_0002)),
        ),
    ];
    for (port, (a_asks, a_answer), (b_asks, b_answer)) in &cases {
        let port = *port;
        for (far_a, far_b) in far_pairs(port) {
            let (stand_ins, (engine, tunnel, relay, engine_at, _script)) = asked_by_script(
                &[
                    (b"\x01a\x04test\x00", a_asks),
                    (b"\x01b\x04test\x00", b_asks),
                ],
                port,
            )
            .await?;
            if port != 123 {
                let wrong = dns_response(&a_query, 0x0c0c);
                relay
                    .send_to(&relayed(header_by_address(far_a), &wrong), engine_at)
                    .await?;
            }
            for (from, answer) in [(far_b, b_answer), (far_a, a_answer)] {
                relay
                    .send_to(&relayed(header_by_address(from), answer), engine_at)
                    .await?;
            }
            assert_eq!(
                receive(&tunnel).await?,
                Some((stand_ins[1], b_answer.clone())),
                "port {port}"
            );
            assert_eq!(
                receive(&tunnel).await?,
                Some((stand_ins[0], a_answer.clone())),
                "port {port}"
            );
            let counters = engine.counters();
            assert_eq!(
                (counters[UDP_IDENTIFIED], counters[UDP_UNIDENTIFIED]),
                (1, u64::from(port != 123)),
                "port {port}"
            );
        }
    }
    Ok(())
}

/// The contest settled by an identifier: one name bound to an address, a second asked on its port
/// with a STUN request. What comes from the bound address that carries none of the second's IDs goes
/// to the first at once, with no cut; the second's response from there goes to the second, which is
/// then bound beside the first, and from then on each STUN transaction's response from that address
/// reaches the one that sent it, in IPv4 and IPv6. A second name without identifiers still cuts the
/// bound one for `udp_contest` (`an_unanswered_name_cuts_a_bound_one_only_for_a_while`).
#[tokio::test(flavor = "current_thread")]
async fn the_contest_is_settled_by_an_identifier() -> Outcome {
    for (far, _) in far_pairs(3_478) {
        let (proxy, relay, mut script) = scripted().await?;
        let (engine, tunnel) = engine(chain(proxy))?;
        let a = SocketAddr::from((stand_in(&tunnel, b"\x01a\x04test\x00").await?, 3_478));
        let b = SocketAddr::from((stand_in(&tunnel, b"\x01b\x04test\x00").await?, 3_478));
        let (a_asks, a_answer) = binding(0xa1);
        send(&tunnel, app(CHAINED_PORT), a, &a_asks).await?;
        let engine_at = heard_from_engine(&mut script).await?;
        let from_far = |payload: &[u8]| relayed(header_by_address(far), payload);
        relay.send_to(&from_far(&a_answer), engine_at).await?;
        assert_eq!(receive(&tunnel).await?, Some((a, a_answer.clone())));
        let (b_asks, b_answer) = binding(0xb2);
        send(&tunnel, app(CHAINED_PORT), b, &b_asks).await?;
        heard_from_engine(&mut script).await?;
        relay
            .send_to(&from_far(b"for a, while b waits"), engine_at)
            .await?;
        assert_eq!(
            receive(&tunnel).await?,
            Some((a, b"for a, while b waits".to_vec()))
        );
        relay.send_to(&from_far(&b_answer), engine_at).await?;
        assert_eq!(
            receive(&tunnel).await?,
            Some((b, b_answer.clone())),
            "{far}"
        );
        for (to, n) in [(b, 0xb3), (a, 0xa4), (b, 0xb5)] {
            let (asks, answer) = binding(n);
            send(&tunnel, app(CHAINED_PORT), to, &asks).await?;
            heard_from_engine(&mut script).await?;
            relay.send_to(&from_far(&answer), engine_at).await?;
            assert_eq!(receive(&tunnel).await?, Some((to, answer)), "{far}: {n:#x}");
        }
        relay.send_to(&from_far(b"no ID"), engine_at).await?;
        assert_eq!(
            receive(&tunnel).await?,
            Some((a, b"no ID".to_vec())),
            "the first holds it"
        );
        let counters = engine.counters();
        assert_eq!(
            (counters[UDP_IDENTIFIED], counters[UDP_UNMATCHED]),
            (3, 0),
            "{far}"
        );
    }
    Ok(())
}

// ADR 0044, unit 9b, fix round 1.

/// Review A, probe 4: a stand-in that leaves by an association of its own, after a pause longer than
/// `udp_reask`, while Android is asked again: its datagram still leaves by its own association, so that
/// the answer, from the address both names resolve to, reaches it, not the first name (item 1).
#[tokio::test(flavor = "current_thread")]
async fn after_a_pause_a_stand_ins_datagram_leaves_by_its_own_association() -> Outcome {
    let (proxy, relay, mut script) = scripted().await?;
    let (_engine, tunnel) = engine_with(chain(proxy), &quick_reask(), Arc::new(ByPort))?;
    let a = SocketAddr::from((stand_in(&tunnel, b"\x01a\x04test\x00").await?, 4_000));
    let b = SocketAddr::from((stand_in(&tunnel, b"\x01b\x04test\x00").await?, 4_000));
    send(&tunnel, app(CHAINED_PORT), a, b"plain a").await?;
    let main_at = heard_from_engine(&mut script).await?;
    send(&tunnel, app(CHAINED_PORT), b, b"plain b").await?;
    let own_at = heard_from_engine(&mut script).await?;
    assert_ne!(main_at, own_at, "b has an association of its own");
    let server = SocketAddr::from(([198, 51, 100, 30], 4_000));
    relay
        .send_to(&relayed(header_by_address(server), b"for a"), main_at)
        .await?;
    assert_eq!(receive(&tunnel).await?, Some((a, b"for a".to_vec())));
    relay
        .send_to(&relayed(header_by_address(server), b"for b"), own_at)
        .await?;
    assert_eq!(receive(&tunnel).await?, Some((b, b"for b".to_vec())));
    tokio::time::sleep(Duration::from_millis(400)).await;
    send(&tunnel, app(CHAINED_PORT), b, b"b after a pause").await?;
    let at = heard_from_engine(&mut script).await?;
    assert_eq!(
        at, own_at,
        "b's datagram after a pause left by the mapping's association"
    );
    relay
        .send_to(&relayed(header_by_address(server), b"b's answer"), at)
        .await?;
    assert_eq!(receive(&tunnel).await?, Some((b, b"b's answer".to_vec())));
    Ok(())
}

/// Review A, probe 5: the same with a third stand-in `c`, without identifiers, waiting alone on the
/// mapping's association: after a pause, `b`'s answer, which comes back on `b`'s own association, never
/// binds `c` to `b`'s server (item 1).
#[tokio::test(flavor = "current_thread")]
async fn after_a_pause_another_names_answer_binds_no_waiting_stand_in() -> Outcome {
    let (proxy, relay, mut script) = scripted().await?;
    let (_engine, tunnel) = engine_with(chain(proxy), &quick_reask(), Arc::new(ByPort))?;
    let a = SocketAddr::from((stand_in(&tunnel, b"\x01a\x04test\x00").await?, 4_000));
    let b = SocketAddr::from((stand_in(&tunnel, b"\x01b\x04test\x00").await?, 4_000));
    let c = SocketAddr::from((stand_in(&tunnel, b"\x01c\x04test\x00").await?, 4_000));
    send(&tunnel, app(CHAINED_PORT), a, b"plain a").await?;
    let main_at = heard_from_engine(&mut script).await?;
    send(&tunnel, app(CHAINED_PORT), b, b"plain b").await?;
    let own_at = heard_from_engine(&mut script).await?;
    assert_ne!(main_at, own_at, "b has an association of its own");
    let (a_server, b_server) = (
        SocketAddr::from(([198, 51, 100, 31], 4_000)),
        SocketAddr::from(([198, 51, 100, 32], 4_000)),
    );
    relay
        .send_to(&relayed(header_by_address(a_server), b"for a"), main_at)
        .await?;
    assert_eq!(receive(&tunnel).await?, Some((a, b"for a".to_vec())));
    relay
        .send_to(&relayed(header_by_address(b_server), b"for b"), own_at)
        .await?;
    assert_eq!(receive(&tunnel).await?, Some((b, b"for b".to_vec())));
    send(&tunnel, app(CHAINED_PORT), c, b"plain c").await?;
    assert_eq!(heard_from_engine(&mut script).await?, main_at);
    tokio::time::sleep(Duration::from_millis(400)).await;
    send(&tunnel, app(CHAINED_PORT), b, b"b after a pause").await?;
    let at = heard_from_engine(&mut script).await?;
    relay
        .send_to(&relayed(header_by_address(b_server), b"b's answer"), at)
        .await?;
    let got = everything(&tunnel).await;
    assert_eq!(got, [(b, b"b's answer".to_vec())], "c is {c}");
    Ok(())
}

/// Review A, probe 6: a flow that came in through an association of a stand-in's own, which the app
/// answers: the app's reply waits for Android, and leaves by that association (item 1).
#[tokio::test(flavor = "current_thread")]
async fn a_reply_to_a_flow_that_came_in_through_its_own_association_leaves_by_it() -> Outcome {
    let (proxy, relay, mut script) = scripted().await?;
    let (_engine, tunnel) = engine_with(chain(proxy), &quick_reask(), Arc::new(ByPort))?;
    let a = SocketAddr::from((stand_in(&tunnel, b"\x01a\x04test\x00").await?, 4_000));
    let b = SocketAddr::from((stand_in(&tunnel, b"\x01b\x04test\x00").await?, 4_000));
    send(&tunnel, app(CHAINED_PORT), a, b"plain a").await?;
    let main_at = heard_from_engine(&mut script).await?;
    send(&tunnel, app(CHAINED_PORT), b, b"plain b").await?;
    let own_at = heard_from_engine(&mut script).await?;
    assert_ne!(main_at, own_at);
    let b_server = SocketAddr::from(([198, 51, 100, 32], 4_000));
    relay
        .send_to(&relayed(header_by_address(b_server), b"for b"), own_at)
        .await?;
    assert_eq!(receive(&tunnel).await?, Some((b, b"for b".to_vec())));
    let other = SocketAddr::from(([198, 51, 100, 32], 5_000));
    relay
        .send_to(
            &relayed(header_by_address(other), b"from another port"),
            own_at,
        )
        .await?;
    let came_in = SocketAddr::new(b.ip(), 5_000);
    assert_eq!(
        receive(&tunnel).await?,
        Some((came_in, b"from another port".to_vec()))
    );
    send(&tunnel, app(CHAINED_PORT), came_in, b"the app's reply").await?;
    let at = heard_from_engine(&mut script).await?;
    assert_eq!(
        at, own_at,
        "the reply left by the mapping's association ({main_at})"
    );
    Ok(())
}

/// One DNS query, one ID and question, sent to two stand-ins on one port at once, as a stub resolver
/// may, off port 53 and on it: the second's identifiers are the first's, which would tell nothing
/// apart, so it gets an association of its own, and each answer reaches its own stand-in (item 7).
#[tokio::test(flavor = "current_thread")]
async fn a_stand_in_whose_identifiers_are_anothers_gets_an_association_of_its_own() -> Outcome {
    let mut query = 0x0a0au16.to_be_bytes().to_vec();
    query.extend_from_slice(&[0x01, 0, 0, 1, 0, 0, 0, 0, 0, 0]);
    query.extend_from_slice(b"\x01x\x04test\x00");
    query.extend_from_slice(&[0, 1, 0, 1]);
    for port in [5_353, 53] {
        let (stand_ins, engine_ats, (engine, tunnel, relay, _, _script)) = asked_through(
            &[
                (b"\x01a\x04test\x00", &query),
                (b"\x01b\x04test\x00", &query),
            ],
            port,
        )
        .await?;
        assert_ne!(engine_ats[0], engine_ats[1], "port {port}: one association");
        let answer = dns_response(&query, 0x0a0a);
        for (n, at) in engine_ats.iter().enumerate() {
            let far = SocketAddr::from(([198, 51, 100, 10 + u8::try_from(n)?], port));
            relay
                .send_to(&relayed(header_by_address(far), &answer), *at)
                .await?;
        }
        let both = HashSet::from([
            (stand_ins[0], answer.clone()),
            (stand_ins[1], answer.clone()),
        ]);
        assert_eq!(received(&tunnel, 2).await?, both, "port {port}");
        let counters = engine.counters();
        assert_eq!((counters[OWN_RELAYS], counters[UDP_UNMATCHED]), (1, 0));
    }
    Ok(())
}

/// Identifiers that come to be another's only after the stand-ins were placed, the second asking what
/// the first asked once it shares the mapping's association: an answer that carries both is dropped and
/// counted as unmatched, never given to the first (review B: `Carried::Several` given to the first
/// taker survived every test).
#[tokio::test(flavor = "current_thread")]
async fn an_answer_that_carries_two_stand_ins_identifiers_is_dropped() -> Outcome {
    let query = |id: u16| {
        let mut query = id.to_be_bytes().to_vec();
        query.extend_from_slice(&[0x01, 0, 0, 1, 0, 0, 0, 0, 0, 0]);
        query.extend_from_slice(b"\x01x\x04test\x00");
        query.extend_from_slice(&[0, 1, 0, 1]);
        query
    };
    let (first, second) = (query(0x0a0a), query(0x0b0b));
    let (stand_ins, engine_ats, (engine, tunnel, relay, _, mut script)) = asked_through(
        &[
            (b"\x01a\x04test\x00", &first),
            (b"\x01b\x04test\x00", &second),
        ],
        5_353,
    )
    .await?;
    assert_eq!(engine_ats[0], engine_ats[1], "one association");
    send(&tunnel, app(CHAINED_PORT), stand_ins[1], &first).await?;
    heard_from_engine(&mut script).await?;
    let far = SocketAddr::from(([198, 51, 100, 10], 5_353));
    relay
        .send_to(
            &relayed(header_by_address(far), &dns_response(&first, 0x0a0a)),
            engine_ats[0],
        )
        .await?;
    assert!(
        silent(&tunnel).await,
        "an answer both could take reached the app"
    );
    assert_eq!(engine.counters()[UDP_UNMATCHED], 1);
    Ok(())
}

/// Review B, patch 05: unit 9's first scenario, two stand-ins without identifiers on one port asked at
/// once, both waiting for the mapping to open: whichever leaves second gets an association of its own,
/// and each its own answer, twenty times over.
#[tokio::test(flavor = "current_thread")]
async fn two_stand_ins_without_identifiers_asked_at_once_each_get_their_answer() -> Outcome {
    for _ in 0..20 {
        let port = two_echoes_on_one_port().await?;
        let tool = proxy(two_names(port, false)).await?;
        let (_engine, tunnel) = engine(chain(tool.address))?;
        let a = SocketAddr::from((stand_in(&tunnel, b"\x01a\x04test\x00").await?, port));
        let b = SocketAddr::from((stand_in(&tunnel, b"\x01b\x04test\x00").await?, port));
        send(&tunnel, app(CHAINED_PORT), a, b"to a").await?;
        send(&tunnel, app(CHAINED_PORT), b, b"to b").await?;
        let both = HashSet::from([(a, b"to a".to_vec()), (b, b"to b".to_vec())]);
        assert_eq!(received(&tunnel, 2).await?, both);
        assert_eq!(tool.commands(), [3, 3]);
    }
    Ok(())
}

/// As [`scripted`], where the test can close the request's connection of each association, the first
/// asked for first, as a tool closes one for idleness: the proxy's address, the relay, what it heard,
/// and a sender for each connection that closes it.
async fn scripted_closable() -> io::Result<(SocketAddr, Arc<UdpSocket>, Script, Closers)> {
    let listener = TcpListener::bind("127.0.0.1:0").await?;
    let proxy = listener.local_addr()?;
    let relay = Arc::new(UdpSocket::bind("127.0.0.1:0").await?);
    let at = relay.local_addr()?;
    let closers: Closers = Arc::default();
    let kept = Arc::clone(&closers);
    tokio::spawn(async move {
        while let Ok((mut client, _)) = listener.accept().await {
            let (close, closed) = oneshot::channel::<()>();
            kept.lock()
                .unwrap_or_else(std::sync::PoisonError::into_inner)
                .push(close);
            tokio::spawn(async move {
                let mut head = [0u8; 2];
                if client.read_exact(&mut head).await.is_err() {
                    return;
                }
                let mut methods = vec![0u8; usize::from(head[1])];
                let _ = client.read_exact(&mut methods).await;
                let _ = client.write_all(&[5, 0]).await;
                let mut request = [0u8; 4];
                let _ = client.read_exact(&mut request).await;
                let rest = match request[3] {
                    1 => 6,
                    4 => 18,
                    _ => return,
                };
                let mut skip = vec![0u8; rest];
                let _ = client.read_exact(&mut skip).await;
                let mut reply = vec![5, 0, 0];
                reply.extend_from_slice(&header_by_address(at)[3..]);
                let _ = client.write_all(&reply).await;
                let mut byte = [0u8; 1];
                tokio::select! {
                    _ = closed => {}
                    () = async { while matches!(client.read(&mut byte).await, Ok(n) if n > 0) {} } => {}
                }
            });
        }
    });
    let (tell, heard) = tokio::sync::mpsc::unbounded_channel();
    let reader = Arc::clone(&relay);
    tokio::spawn(async move {
        let mut buffer = vec![0u8; 65_535];
        while let Ok((n, from)) = reader.recv_from(&mut buffer).await {
            let _ = tell.send((from, buffer[..n].to_vec()));
        }
    });
    Ok((proxy, relay, heard, closers))
}

/// What closes each association's connection at a [`scripted_closable`] proxy, in the order asked.
type Closers = Arc<std::sync::Mutex<Vec<oneshot::Sender<()>>>>;

/// The tool closes the mapping's own association, as Xray and sing-box do once it has been idle for
/// five minutes, while a stand-in's own association still carries a flow (item 8): only the flows that
/// left by the closed one end. The stand-in on its own association goes on, and the app's next
/// datagram to a destination of the closed one opens the mapping's association anew, a third `UDP
/// ASSOCIATE`, by the same mapping, and its answer comes back there.
#[tokio::test(flavor = "current_thread")]
async fn the_tool_closing_the_mappings_association_ends_only_what_left_by_it() -> Outcome {
    let (proxy, relay, mut script, closers) = scripted_closable().await?;
    let (engine, tunnel) = engine(chain(proxy))?;
    let a = SocketAddr::from((stand_in(&tunnel, b"\x01a\x04test\x00").await?, 4_000));
    let b = SocketAddr::from((stand_in(&tunnel, b"\x01b\x04test\x00").await?, 4_000));
    send(&tunnel, app(CHAINED_PORT), a, b"plain a").await?;
    let main_at = heard_from_engine(&mut script).await?;
    send(&tunnel, app(CHAINED_PORT), b, b"plain b").await?;
    let own_at = heard_from_engine(&mut script).await?;
    assert_ne!(main_at, own_at, "b has an association of its own");
    let (a_server, b_server) = (
        SocketAddr::from(([198, 51, 100, 31], 4_000)),
        SocketAddr::from(([198, 51, 100, 32], 4_000)),
    );
    relay
        .send_to(&relayed(header_by_address(a_server), b"for a"), main_at)
        .await?;
    assert_eq!(receive(&tunnel).await?, Some((a, b"for a".to_vec())));
    relay
        .send_to(&relayed(header_by_address(b_server), b"for b"), own_at)
        .await?;
    assert_eq!(receive(&tunnel).await?, Some((b, b"for b".to_vec())));
    // The tool closes the mapping's association: a's flow ends.
    let close = closers
        .lock()
        .unwrap_or_else(std::sync::PoisonError::into_inner)
        .remove(0);
    let _ = close.send(());
    // The engine sees the connection close at once; a moment for it to.
    tokio::time::sleep(Duration::from_millis(300)).await;
    // b goes on, on its own association.
    send(&tunnel, app(CHAINED_PORT), b, b"b again").await?;
    assert_eq!(heard_from_engine(&mut script).await?, own_at);
    relay
        .send_to(&relayed(header_by_address(b_server), b"b's answer"), own_at)
        .await?;
    assert_eq!(receive(&tunnel).await?, Some((b, b"b's answer".to_vec())));
    // a is asked again: the mapping's association opens anew.
    send(&tunnel, app(CHAINED_PORT), a, b"a again").await?;
    let anew_at = heard_from_engine(&mut script).await?;
    assert!(
        anew_at != main_at && anew_at != own_at,
        "a third association"
    );
    relay
        .send_to(
            &relayed(header_by_address(a_server), b"a's answer"),
            anew_at,
        )
        .await?;
    assert_eq!(receive(&tunnel).await?, Some((a, b"a's answer".to_vec())));
    assert_eq!(engine.counters()[UDP_MAPPINGS], 1, "the same mapping");
    Ok(())
}

// Unit 9b, fix round 2: the reviewers' probes (C and D), each a test.

/// An NTP packet of `mode` with `stamp` at `at`: a client's request has its transmit timestamp at 40,
/// a server's reply the request's as its origin, at 24.
fn ntp_packet(mode: u8, at: usize, stamp: u64) -> Vec<u8> {
    let mut packet = vec![0u8; 48];
    packet[0] = (4 << 3) | mode;
    packet[at..at + 8].copy_from_slice(&stamp.to_be_bytes());
    packet
}

/// The caps on associations of a stand-in's own: the default's, or none at all.
fn own_relays(cap: usize) -> Limits {
    Limits {
        udp_own_relays: cap,
        ..Limits::default()
    }
}

/// Review C, probe 1: the app sends one NTP request, one transmit timestamp (a clock of a millisecond's
/// resolution), to a server it knows by its address, then to a name. The name's identifier is one the
/// known server was sent: it gets an association of its own, and each reply reaches the app from its own
/// server (fix round 2). Where the caps refuse it one, it waits on the mapping's association: the known
/// server's reply, from its own address, is the known server's though it carries the name's identifier,
/// and the name's reply, from where the tool resolved it, the name's.
#[tokio::test(flavor = "current_thread")]
async fn an_identifier_a_known_server_was_sent_too_binds_no_stand_in_to_it() -> Outcome {
    let request = ntp_packet(3, 40, 0xe9a1_0000_0000_0001);
    let reply = ntp_packet(4, 24, 0xe9a1_0000_0000_0001);
    let known = SocketAddr::from(([198, 51, 100, 20], 123));
    for (cap, own) in [(32, true), (0, false)] {
        for (far_b, _) in far_pairs(123) {
            let (proxy, relay, mut script) = scripted().await?;
            let (engine, tunnel) = engine_with(chain(proxy), &own_relays(cap), Arc::new(ByPort))?;
            let b = SocketAddr::from((stand_in(&tunnel, b"\x01b\x04test\x00").await?, 123));
            send(&tunnel, app(CHAINED_PORT), known, &request).await?;
            let engine_at = heard_from_engine(&mut script).await?;
            send(&tunnel, app(CHAINED_PORT), b, &request).await?;
            let b_at = heard_from_engine(&mut script).await?;
            assert_eq!(
                b_at != engine_at,
                own,
                "cap {cap}: an association of its own"
            );
            relay
                .send_to(&relayed(header_by_address(known), &reply), engine_at)
                .await?;
            assert_eq!(
                receive(&tunnel).await?,
                Some((known, reply.clone())),
                "cap {cap}, {far_b}: the known server's reply"
            );
            relay
                .send_to(&relayed(header_by_address(far_b), &reply), b_at)
                .await?;
            assert_eq!(
                receive(&tunnel).await?,
                Some((b, reply.clone())),
                "cap {cap}, {far_b}: the name's own reply"
            );
            assert_eq!(engine.counters()[OWN_RELAYS], u64::from(own));
        }
    }
    Ok(())
}

/// The same the other way round: the name asked first, waiting with the timestamp, then the server known
/// by its address with the same. The known server's reply, from its own address, is its own; the name's
/// is the name's (fix round 2).
#[tokio::test(flavor = "current_thread")]
async fn an_identifier_sent_later_to_a_known_server_binds_no_stand_in_to_it() -> Outcome {
    let request = ntp_packet(3, 40, 0xe9a1_0000_0000_0002);
    let reply = ntp_packet(4, 24, 0xe9a1_0000_0000_0002);
    let known = SocketAddr::from(([198, 51, 100, 20], 123));
    for (far_b, _) in far_pairs(123) {
        let (proxy, relay, mut script) = scripted().await?;
        let (_engine, tunnel) = engine(chain(proxy))?;
        let b = SocketAddr::from((stand_in(&tunnel, b"\x01b\x04test\x00").await?, 123));
        send(&tunnel, app(CHAINED_PORT), b, &request).await?;
        let engine_at = heard_from_engine(&mut script).await?;
        send(&tunnel, app(CHAINED_PORT), known, &request).await?;
        assert_eq!(
            heard_from_engine(&mut script).await?,
            engine_at,
            "one association"
        );
        relay
            .send_to(&relayed(header_by_address(known), &reply), engine_at)
            .await?;
        assert_eq!(
            receive(&tunnel).await?,
            Some((known, reply.clone())),
            "{far_b}: the known server's reply"
        );
        relay
            .send_to(&relayed(header_by_address(far_b), &reply), engine_at)
            .await?;
        assert_eq!(
            receive(&tunnel).await?,
            Some((b, reply.clone())),
            "{far_b}: the name's own reply"
        );
    }
    Ok(())
}

/// Review C, probe 2: a stub resolver that sends a query again, with the same ID, to its next server
/// when the first is slow (as glibc's `res_send` does). The first name is bound by an earlier answer;
/// the second is new, and its query is one the first was sent: it gets an association of its own (fix
/// round 2). The first server's late answer reaches the app from the first name, and the second's from
/// the second, also where the caps refuse the second an association of its own.
#[tokio::test(flavor = "current_thread")]
async fn a_query_sent_again_to_the_next_server_binds_it_to_neither() -> Outcome {
    let dns_query = |id: u16| {
        let mut query = id.to_be_bytes().to_vec();
        query.extend_from_slice(&[0x01, 0, 0, 1, 0, 0, 0, 0, 0, 0]);
        query.extend_from_slice(b"\x01x\x04test\x00");
        query.extend_from_slice(&[0, 1, 0, 1]);
        query
    };
    for (cap, own) in [(32, true), (0, false)] {
        for (far_a, far_b) in far_pairs(53) {
            let (proxy, relay, mut script) = scripted().await?;
            let (_engine, tunnel) = engine_with(chain(proxy), &own_relays(cap), Arc::new(ByPort))?;
            let a = SocketAddr::from((stand_in(&tunnel, b"\x01a\x04test\x00").await?, 53));
            let b = SocketAddr::from((stand_in(&tunnel, b"\x01b\x04test\x00").await?, 53));
            let earlier = dns_query(0x0101);
            send(&tunnel, app(CHAINED_PORT), a, &earlier).await?;
            let engine_at = heard_from_engine(&mut script).await?;
            relay
                .send_to(
                    &relayed(header_by_address(far_a), &dns_response(&earlier, 0x0101)),
                    engine_at,
                )
                .await?;
            assert_eq!(receive(&tunnel).await?.map(|(from, _)| from), Some(a));
            let query = dns_query(0x5151);
            send(&tunnel, app(CHAINED_PORT), a, &query).await?;
            heard_from_engine(&mut script).await?;
            send(&tunnel, app(CHAINED_PORT), b, &query).await?;
            let b_at = heard_from_engine(&mut script).await?;
            assert_eq!(
                b_at != engine_at,
                own,
                "cap {cap}: an association of its own"
            );
            let answer = dns_response(&query, 0x5151);
            relay
                .send_to(&relayed(header_by_address(far_a), &answer), engine_at)
                .await?;
            assert_eq!(
                receive(&tunnel).await?,
                Some((a, answer.clone())),
                "cap {cap}, {far_a}: the first server's answer"
            );
            relay
                .send_to(&relayed(header_by_address(far_b), &answer), b_at)
                .await?;
            assert_eq!(
                receive(&tunnel).await?,
                Some((b, answer.clone())),
                "cap {cap}, {far_b}: the second server's own answer"
            );
        }
    }
    Ok(())
}

/// Review C, probe 3: once the tool closed the mapping's association, a stand-in on an association of
/// its own whose app pauses for `udp_reask` asks Android again, and its datagram leaves by its own
/// association, without the mapping's being opened anew for it (fix round 2): a tool that refuses a
/// further association (here: it accepts two and no more) fails nothing.
#[tokio::test(flavor = "current_thread")]
async fn after_a_pause_an_own_association_needs_no_main_one() -> Outcome {
    let listener = TcpListener::bind("127.0.0.1:0").await?;
    let proxy = listener.local_addr()?;
    let relay = Arc::new(UdpSocket::bind("127.0.0.1:0").await?);
    let at = relay.local_addr()?;
    let closers: Closers = Arc::default();
    let kept = Arc::clone(&closers);
    tokio::spawn(async move {
        for _ in 0..2 {
            let Ok((mut client, _)) = listener.accept().await else {
                return;
            };
            let (close, closed) = oneshot::channel::<()>();
            kept.lock()
                .unwrap_or_else(std::sync::PoisonError::into_inner)
                .push(close);
            tokio::spawn(async move {
                let mut head = [0u8; 2];
                if client.read_exact(&mut head).await.is_err() {
                    return;
                }
                let mut methods = vec![0u8; usize::from(head[1])];
                let _ = client.read_exact(&mut methods).await;
                let _ = client.write_all(&[5, 0]).await;
                let mut request = [0u8; 4];
                let _ = client.read_exact(&mut request).await;
                let mut skip = vec![0u8; if request[3] == 4 { 18 } else { 6 }];
                let _ = client.read_exact(&mut skip).await;
                let mut reply = vec![5, 0, 0];
                reply.extend_from_slice(&header_by_address(at)[3..]);
                let _ = client.write_all(&reply).await;
                let mut byte = [0u8; 1];
                tokio::select! {
                    _ = closed => {}
                    () = async { while matches!(client.read(&mut byte).await, Ok(n) if n > 0) {} } => {}
                }
            });
        }
        // The listener goes: no more associations.
    });
    let (tell, mut script) = tokio::sync::mpsc::unbounded_channel();
    let reader = Arc::clone(&relay);
    tokio::spawn(async move {
        let mut buffer = vec![0u8; 65_535];
        while let Ok((n, from)) = reader.recv_from(&mut buffer).await {
            let _ = tell.send((from, buffer[..n].to_vec()));
        }
    });
    let (engine, tunnel) = engine_with(chain(proxy), &quick_reask(), Arc::new(ByPort))?;
    let a = SocketAddr::from((stand_in(&tunnel, b"\x01a\x04test\x00").await?, 4_000));
    let b = SocketAddr::from((stand_in(&tunnel, b"\x01b\x04test\x00").await?, 4_000));
    send(&tunnel, app(CHAINED_PORT), a, b"plain a").await?;
    let main_at = heard_from_engine(&mut script).await?;
    send(&tunnel, app(CHAINED_PORT), b, b"plain b").await?;
    let own_at = heard_from_engine(&mut script).await?;
    assert_ne!(main_at, own_at, "b has an association of its own");
    let b_server = SocketAddr::from(([198, 51, 100, 32], 4_000));
    relay
        .send_to(&relayed(header_by_address(b_server), b"for b"), own_at)
        .await?;
    assert_eq!(receive(&tunnel).await?, Some((b, b"for b".to_vec())));
    let close = closers
        .lock()
        .unwrap_or_else(std::sync::PoisonError::into_inner)
        .remove(0);
    let _ = close.send(());
    tokio::time::sleep(Duration::from_millis(300)).await;
    send(&tunnel, app(CHAINED_PORT), b, b"b after a pause").await?;
    let heard = tokio::time::timeout(Duration::from_secs(3), script.recv()).await;
    assert!(
        matches!(heard, Ok(Some((from, _))) if from == own_at),
        "b's datagram after a pause did not leave by its own association: {heard:?}"
    );
    assert_eq!(engine.counters()[UDP_MAPPINGS], 1, "the same mapping");
    Ok(())
}

/// Review D's probe: the packets an answer may open are spread over the QUIC stand-ins that wait on its
/// port, the newest identifier of each first (fix round 2). Older stand-ins whose clients send no
/// source ID wait unanswered with 8 destination IDs each, or many with one each, then a newer one asks
/// once; its server's genuine Initial, sent again as on a loss, reaches it: at once where one round of
/// opens holds every stand-in, and with 16 others, where it does not, at the next sending, each answer
/// beginning where the last one stopped.
#[tokio::test(flavor = "current_thread")]
async fn a_newer_quic_stand_in_is_not_starved_of_opens() -> Outcome {
    let ping = [0x01];
    let acked = [0x02, 0, 0, 0, 0];
    for (older, n, sendings) in [(2usize, 8u8, 1usize), (16, 1, 2)] {
        let (far_c, _) = far_pairs(443)[0];
        let (proxy, relay, mut script) = scripted().await?;
        let (engine, tunnel) = engine(chain(proxy))?;
        let mut stand_ins = Vec::new();
        for i in 0..=older {
            let name = [&[1u8, b'a' + u8::try_from(i)?][..], b"\x04test\x00"].concat();
            stand_ins.push(SocketAddr::from((stand_in(&tunnel, &name).await?, 443)));
        }
        let mut engine_at = None;
        for (i, to) in stand_ins.iter().enumerate() {
            let attempts = if i < older { n } else { 1 };
            for k in 0..attempts {
                let id = [u8::try_from(i)?, k, 0x77, 0x77, 0x77, 0x77, 0x77, 0x77];
                let asks = datapavan_net::quic::client_initial(1, (&id, &[]), (0, &ping), 1200)
                    .ok_or("a client Initial")?;
                send(&tunnel, app(CHAINED_PORT), *to, &asks).await?;
                engine_at = Some(heard_from_engine(&mut script).await?);
            }
        }
        let newest = u8::try_from(older)?;
        let c_id = [newest, 0, 0x77, 0x77, 0x77, 0x77, 0x77, 0x77];
        let c_answer =
            datapavan_net::quic::server_initial(1, &c_id, (&[], &[0x5c; 8]), (0, &acked))
                .ok_or("a server Initial")?;
        for _ in 0..sendings {
            relay
                .send_to(
                    &relayed(header_by_address(far_c), &c_answer),
                    engine_at.ok_or("no association")?,
                )
                .await?;
        }
        let got = receive(&tunnel).await?;
        assert_eq!(
            got.map(|(to, _)| to),
            Some(stand_ins[older]),
            "{older} older of {n} identifiers each"
        );
        let counters = engine.counters();
        assert_eq!(
            (counters[UDP_IDENTIFIED], counters[UDP_UNIDENTIFIED]),
            (1, u64::try_from(sendings - 1)?),
            "{older} older of {n} identifiers each"
        );
    }
    Ok(())
}
