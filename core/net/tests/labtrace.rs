//! The lab's burst trace through the whole engine (the `lab-trace` feature; the A40 real-apps lab): a pair of datagram
//! sockets stands in for the tunnel, and an echo server on this computer for the internet. Each fresh engine start
//! writes its epoch's marker, an engine handed over to writes none, and an app's datagram and its echo are one event
//! each on the flow the log names, with the app's UID. One test alone in its own process, since the trace is the
//! process's.

#![cfg(feature = "lab-trace")]

use datapavan_net::engine::labtrace::{self, MARKER, NO_UID};
use datapavan_net::engine::{Addresses, Limits};
use datapavan_net::{Config, Engine, Platform, packet};
use std::io;
use std::net::SocketAddr;
use std::os::fd::{OwnedFd, RawFd};
use std::sync::Arc;
use std::time::Duration;
use tokio::net::{UdpSocket, UnixDatagram};

type Outcome = Result<(), Box<dyn std::error::Error>>;

/// The app Android names for every flow.
const APP: u32 = 10_731;

struct OneApp;

impl Platform for OneApp {
    fn owner(&self, _: u8, _: SocketAddr, _: SocketAddr) -> Option<u32> {
        Some(APP)
    }

    fn protect(&self, _: RawFd) -> bool {
        true
    }

    fn log(&self, _: &[u8]) {}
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

/// The app at port `port` of the tunnel sends `payload` to `to` and gets it back.
async fn echoed(tunnel: &UnixDatagram, port: u16, to: SocketAddr, payload: &[u8]) -> Outcome {
    let from = SocketAddr::from((Addresses::COMMON.tun4, port));
    tunnel
        .send(&packet::udp(from, to, payload).ok_or("a datagram")?)
        .await?;
    let mut buffer = vec![0u8; 65_535];
    let n = tokio::time::timeout(Duration::from_secs(5), tunnel.recv(&mut buffer)).await??;
    let parsed = packet::parse(&buffer[..n]).map_err(|_| "a packet")?;
    let answer = packet::udp_payload(&buffer[..n], &parsed).ok_or("a datagram back")?;
    assert_eq!(answer, payload);
    Ok(())
}

/// A drain's records, as (ms, flow, uid, bits).
fn records(file: &[u8]) -> Vec<(u32, u64, u32, u32)> {
    assert_eq!(&file[..4], b"DPLT");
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
async fn holding(n: u32) {
    for _ in 0..500 {
        if labtrace::status().fill >= n {
            return;
        }
        tokio::time::sleep(Duration::from_millis(10)).await;
    }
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
    holding(3).await;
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
        vec![(flow, APP, length), (flow, APP, (1 << 31) + length)],
        "the datagram up, then its echo down"
    );

    // An engine handed over to keeps the flow ids, and writes no marker.
    let (fd, next_app) = tunnel()?;
    let handover = first.hand_over();
    let mut next =
        Engine::start_with(fd, config(), Arc::new(OneApp), None, (Some(handover), None))?;
    drop(app);
    echoed(&next_app, 41_002, server, payload).await?;
    holding(2).await;
    let two = records(&labtrace::drain());
    assert_eq!(labtrace::status().epoch, 1);
    assert!(two.iter().all(|r| r.1 != MARKER), "{two:?}");
    assert!(two.iter().all(|r| r.1 > flow), "ids go on: {two:?}");
    next.stop();

    // A fresh start: its ids start again, so the marker's epoch tells its flows from the first engine's.
    let (fd, fresh_app) = tunnel()?;
    let mut fresh = Engine::start(fd, config(), Arc::new(OneApp), None)?;
    echoed(&fresh_app, 41_003, server, payload).await?;
    holding(3).await;
    let three = records(&labtrace::drain());
    assert_eq!((three[0].1, three[0].3), (MARKER, 2), "{three:?}");
    assert_eq!(three[1].1, flow, "the first flow's id again");
    assert_eq!(labtrace::stop().epoch, 2);
    fresh.stop();
    Ok(())
}
