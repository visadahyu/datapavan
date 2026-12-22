//! The lab's burst trace through the whole engine (the `lab-trace` feature; the A40 real-apps lab): a pair of datagram
//! sockets stands in for the tunnel, and an echo server on this computer for the internet. Each fresh engine start
//! writes its epoch's marker, an engine handed over to writes none, and an app's datagram and its echo are one event
//! each, with the app's UID, on the flow whose segment the log records; the datagrams tracker blocking held while a
//! QUIC hello was unfinished carry the held bit once released. One test alone in its own process, since the trace is
//! the process's.

#![cfg(feature = "lab-trace")]

#[path = "common/packets.rs"]
mod packets;

use datapavan_net::blocking::Table;
use datapavan_net::engine::labtrace::{self, MARKER, NO_UID};
use datapavan_net::engine::packettrace;
use datapavan_net::engine::{Addresses, BlockSetting, Limits};
use datapavan_net::{Config, Engine, Platform, packet, quic};
use std::io;
use std::net::SocketAddr;
use std::os::fd::{OwnedFd, RawFd};
use std::sync::{Arc, Mutex, PoisonError};
use std::time::Duration;
use tokio::net::{UdpSocket, UnixDatagram};

type Outcome = Result<(), Box<dyn std::error::Error>>;

/// The app Android names for every flow.
const APP: u32 = 10_731;

/// An event's bits (`scripts/real-apps/FORMAT.md`, section 1): received by the app, held by the blocking gate, bytes.
const DOWN: u32 = 1 << 31;
const HELD: u32 = 1 << 30;
const BYTES: u32 = HELD - 1;

/// A segment the engine logged, as (flow, UID, protocol, the app's bytes up, down).
type Segment = (u64, u32, u8, u64, u64);

/// The segments the engine handed to the log.
static LOGGED: Mutex<Vec<Segment>> = Mutex::new(Vec::new());

struct OneApp;

impl Platform for OneApp {
    fn owner(&self, _: u8, _: SocketAddr, _: SocketAddr) -> Option<u32> {
        Some(APP)
    }

    fn protect(&self, _: RawFd) -> bool {
        true
    }

    fn log(&self, batch: &[u8]) {
        let mut logged = LOGGED.lock().unwrap_or_else(PoisonError::into_inner);
        logged.extend(segments(batch));
    }
}

/// The segments of a batch of the log's records (`datapavan_net::log::batch`): a count, then each record after its
/// length; a segment is the version, its kind 1, the flow's id, its UID, its start and end, the four counts, and the
/// protocol, then more that is not read here.
fn segments(batch: &[u8]) -> Vec<Segment> {
    let mut found = Vec::new();
    let mut at = 4;
    while let Some(&[low, high]) = batch.get(at..at + 2) {
        let length = usize::from(u16::from_le_bytes([low, high]));
        let Some(record) = batch.get(at + 2..at + 2 + length) else {
            break;
        };
        at += 2 + length;
        if record.len() > 62 && record[1] == 1 {
            let word = |at: usize| {
                let mut bytes = [0; 8];
                bytes.copy_from_slice(&record[at..at + 8]);
                u64::from_le_bytes(bytes)
            };
            let uid = u32::from_le_bytes([record[10], record[11], record[12], record[13]]);
            found.push((word(2), uid, record[62], word(30), word(38)));
        }
    }
    found
}

fn config() -> Config {
    Config {
        limits: Limits::default(),
        mtu: 1500,
        keep_flows: 8,
        addresses: Addresses::COMMON,
    }
}

/// A datagram pair for the tunnel: the engine's end and the app's.
fn tunnel() -> io::Result<(OwnedFd, UnixDatagram)> {
    let (engine_end, app_end) = std::os::unix::net::UnixDatagram::pair()?;
    engine_end.set_nonblocking(true)?;
    app_end.set_nonblocking(true)?;
    Ok((OwnedFd::from(engine_end), UnixDatagram::from_std(app_end)?))
}

/// An echo server on this computer.
async fn echo() -> io::Result<SocketAddr> {
    let socket = UdpSocket::bind("127.0.0.1:0").await?;
    let address = socket.local_addr()?;
    tokio::spawn(async move {
        let mut buffer = vec![0; 65_535];
        while let Ok((n, from)) = socket.recv_from(&mut buffer).await {
            let _ = socket.send_to(&buffer[..n], from).await;
        }
    });
    Ok(address)
}

/// The app at port `port` of the tunnel sends `payload` to `to`.
async fn send(tunnel: &UnixDatagram, port: u16, to: SocketAddr, payload: &[u8]) -> Outcome {
    let from = SocketAddr::from((Addresses::COMMON.tun4, port));
    tunnel
        .send(&packet::udp(from, to, payload).ok_or("a datagram")?)
        .await?;
    Ok(())
}

/// The app gets `payload` back, within `wait`.
async fn got_back(tunnel: &UnixDatagram, payload: &[u8], wait: Duration) -> Outcome {
    let mut buffer = vec![0u8; 65_535];
    let n = tokio::time::timeout(wait, tunnel.recv(&mut buffer)).await??;
    let parsed = packet::parse(&buffer[..n]).map_err(|_| "a packet")?;
    let answer = packet::udp_payload(&buffer[..n], &parsed).ok_or("a datagram back")?;
    assert_eq!(answer, payload);
    Ok(())
}

/// The app at port `port` of the tunnel sends `payload` to `to` and gets it back.
async fn echoed(tunnel: &UnixDatagram, port: u16, to: SocketAddr, payload: &[u8]) -> Outcome {
    send(tunnel, port, to, payload).await?;
    got_back(tunnel, payload, Duration::from_secs(5)).await
}

/// A drain's records, as (ms, flow, uid, bits), after its header's count is checked.
fn records(file: &[u8]) -> Vec<(u32, u64, u32, u32)> {
    assert_eq!(&file[..4], b"DPLT");
    let count = u32::from_le_bytes([file[28], file[29], file[30], file[31]]) as usize;
    assert_eq!(file.len(), labtrace::HEADER + labtrace::RECORD * count);
    file[labtrace::HEADER..]
        .as_chunks::<{ labtrace::RECORD }>()
        .0
        .iter()
        .map(|r| {
            let word = |at: usize| u32::from_le_bytes([r[at], r[at + 1], r[at + 2], r[at + 3]]);
            let mut flow = [0; 8];
            flow.copy_from_slice(&r[4..12]);
            (word(0), u64::from_le_bytes(flow), word(12), word(16))
        })
        .collect()
}

/// Waits until the trace holds at least `n` events, at most five seconds: the engine counts on its own thread.
async fn holding(n: u32) -> Outcome {
    for _ in 0..500 {
        if labtrace::status().fill >= n {
            return Ok(());
        }
        tokio::time::sleep(Duration::from_millis(10)).await;
    }
    Err(format!(
        "the trace holds {} events, not {n}",
        labtrace::status().fill
    )
    .into())
}

/// The segments the log got once `engine` flushed its open flows, within three seconds: a flush made just after a
/// flow's first bytes may hand the log nothing of it yet (as seen here), so it is asked again until something comes.
async fn logged(engine: &Engine) -> Result<Vec<Segment>, Box<dyn std::error::Error>> {
    for _ in 0..30 {
        engine.flush_log();
        let logged = LOGGED
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .clone();
        if !logged.is_empty() {
            return Ok(logged);
        }
        tokio::time::sleep(Duration::from_millis(100)).await;
    }
    Err("the log got no segment".into())
}

/// A QUIC client's first two Initials: a TLS hello for `name` cut in two CRYPTO frames, each Initial padded to 1,200
/// bytes as a client pads it, so that the first reads as an unfinished hello.
fn quic_hello(name: &str) -> Result<[Vec<u8>; 2], Box<dyn std::error::Error>> {
    // The hello: version, random, no session, one suite, no compression; TLS 1.3, then the server's name.
    let length = u16::try_from(name.len())?;
    let mut extensions = vec![0, 43, 0, 3, 2, 3, 4, 0, 0];
    extensions.extend_from_slice(&(length + 5).to_be_bytes());
    extensions.extend_from_slice(&(length + 3).to_be_bytes());
    extensions.push(0);
    extensions.extend_from_slice(&length.to_be_bytes());
    extensions.extend_from_slice(name.as_bytes());
    let mut body = vec![3, 3];
    body.extend_from_slice(&[7; 32]);
    body.extend_from_slice(&[0, 0, 2, 0x13, 0x01, 1, 0]);
    body.extend_from_slice(&u16::try_from(extensions.len())?.to_be_bytes());
    body.extend_from_slice(&extensions);
    let mut hello = vec![1, 0];
    hello.extend_from_slice(&u16::try_from(body.len())?.to_be_bytes());
    hello.extend_from_slice(&body);
    let half = hello.len() / 2;
    let initial = |pn: u32, (from, to): (usize, usize)| {
        let mut frame = vec![0x06];
        for value in [from, to - from] {
            let value = u16::try_from(value).unwrap_or(0) | 0x4000;
            frame.extend_from_slice(&value.to_be_bytes());
        }
        frame.extend_from_slice(&hello[from..to]);
        quic::client_initial(1, (&[0x42; 8], &[]), (pn, &frame), 1_200).ok_or("an Initial")
    };
    Ok([initial(0, (0, half))?, initial(1, (half, hello.len()))?])
}

#[tokio::test]
async fn fresh_starts_mark_their_epochs_and_a_datagram_is_one_event_each_way() -> Outcome {
    let server = echo().await?;
    let payload = b"burst of the lab";
    let length = u32::try_from(payload.len())?;
    assert_eq!(labtrace::start(1_024).epoch, 0);

    let (fd, app) = tunnel()?;
    let first = Engine::start(fd, config(), Arc::new(OneApp), None)?;
    echoed(&app, 41_001, server, payload).await?;
    holding(3).await?;
    assert_eq!(labtrace::status().epoch, 1);
    let one = records(&labtrace::drain());
    assert_eq!(
        (one[0].1, one[0].2, one[0].3),
        (MARKER, NO_UID, 1),
        "{one:?}"
    );
    let flow = one[1].1;
    assert_eq!(
        one[1..].iter().map(|r| (r.1, r.2, r.3)).collect::<Vec<_>>(),
        vec![(flow, APP, length), (flow, APP, DOWN + length)],
        "the datagram up, then its echo down"
    );
    // The log records the flow under the id the trace gives it, with the same bytes.
    let bytes = u64::from(length);
    assert_eq!(logged(&first).await?, vec![(flow, APP, 17, bytes, bytes)]);

    // An engine handed over to keeps the flow ids, and writes no marker.
    let (fd, next_app) = tunnel()?;
    let handover = first.hand_over();
    let mut next =
        Engine::start_with(fd, config(), Arc::new(OneApp), None, (Some(handover), None))?;
    drop(app);
    echoed(&next_app, 41_002, server, payload).await?;
    holding(2).await?;
    let two = records(&labtrace::drain());
    assert_eq!(labtrace::status().epoch, 1);
    assert!(two.iter().all(|r| r.1 != MARKER), "{two:?}");
    assert!(two.iter().all(|r| r.1 > flow), "ids go on: {two:?}");
    next.stop();

    // A fresh start: its ids start again, so the marker's epoch tells its flows from the first engine's.
    let (fd, fresh_app) = tunnel()?;
    let mut fresh = Engine::start(fd, config(), Arc::new(OneApp), None)?;
    echoed(&fresh_app, 41_003, server, payload).await?;
    holding(3).await?;
    let three = records(&labtrace::drain());
    assert_eq!((three[0].1, three[0].3), (MARKER, 2), "{three:?}");
    assert_eq!(three[1].1, flow, "the first flow's id again");

    // Tracker blocking holds a QUIC flow's datagrams while its hello is unfinished (review m8): the one it held
    // carries the held bit once released, and the one that released it, sent after it, does not.
    let row = "tracker.example\torg.example:t\torg.example.t.\tblock\t-\tAds\tcode\thttps://example.org\t2026-11-28\n";
    fresh.blocking(BlockSetting {
        on: true,
        table: Some(Arc::new(Table::parse(row)?)),
        ..BlockSetting::default()
    });
    let parts = quic_hello("quic.lab.example")?;
    // The packet trace beside it tells the held datagram too, by a bit of its own (F2).
    assert!(packettrace::start(&[APP], 64).is_some());
    send(&fresh_app, 41_004, server, &parts[0]).await?;
    let held = got_back(&fresh_app, &parts[0], Duration::from_millis(300)).await;
    assert!(held.is_err(), "held while the hello is unfinished");
    send(&fresh_app, 41_004, server, &parts[1]).await?;
    for part in &parts {
        got_back(&fresh_app, part, Duration::from_secs(5)).await?;
    }
    holding(3).await?;
    let four = records(&labtrace::drain());
    let quic = four[0].1;
    let sizes = [
        u32::try_from(parts[0].len())?,
        u32::try_from(parts[1].len())?,
    ];
    let up: Vec<_> = four.iter().filter(|r| r.3 & DOWN == 0).collect();
    assert_eq!(
        up.iter().map(|r| (r.1, r.2, r.3)).collect::<Vec<_>>(),
        vec![(quic, APP, HELD | sizes[0]), (quic, APP, sizes[1])],
        "{four:?}"
    );
    let down: Vec<_> = four.iter().filter(|r| r.3 & DOWN != 0).collect();
    assert!(
        down.iter().all(|r| (r.1, r.3 & HELD) == (quic, 0)),
        "{four:?}"
    );
    let echoes: u32 = down.iter().map(|r| r.3 & BYTES).sum();
    assert_eq!(echoes, sizes[0] + sizes[1]);
    packettrace::stop();
    let (_, packets) = packets::read(&packettrace::drain());
    let at_the_tunnel: Vec<_> = packets.iter().map(|r| (r.what(), r.bits)).collect();
    let [held, released] = [&parts[0], &parts[1]].map(|p| (p.len(), p.len() + 28));
    for expected in [
        ((false, 17, held.0, held.1), packettrace::HELD),
        ((false, 17, released.0, released.1), 0),
        ((true, 17, held.0, held.1), packettrace::DOWN),
        ((true, 17, released.0, released.1), packettrace::DOWN),
    ] {
        assert!(at_the_tunnel.contains(&expected), "{at_the_tunnel:?}");
    }
    assert_eq!(
        (at_the_tunnel.len(), at_the_tunnel[0].1),
        (4, packettrace::HELD)
    );

    assert_eq!(labtrace::stop().epoch, 2);
    fresh.stop();
    Ok(())
}
