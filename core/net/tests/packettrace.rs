//! The shapes lab's packet trace through the whole engine (the `lab-trace` feature; F2): a pair of datagram sockets
//! stands in for the tunnel, and echo servers on this computer for the internet. Each packet that crossed the tunnel, as
//! the pair saw it, is one record, in order: datagrams each way, directly and through the user's tool, and the ICMP error
//! of a closed port. TCP's packets are in the network lab (`netlab.rs`), those through a `WireGuard` tunnel in the
//! engine's own tests (`tunnels::tests`). The trace is the process's, so the tests here take turns.

#![cfg(feature = "lab-trace")]

mod common;

use common::packets::{Row, What, read, what};
use common::{Settings, proxy, udp_echo};
use datapavan_net::engine::packettrace::{self, FRESH_ENGINE, MARKER};
use datapavan_net::engine::{Addresses, Limits};
use datapavan_net::{Chain, Config, Engine, Platform, packet};
use std::collections::HashSet;
use std::io;
use std::net::SocketAddr;
use std::os::fd::{OwnedFd, RawFd};
use std::sync::Arc;
use std::time::{Duration, SystemTime, UNIX_EPOCH};
use tokio::net::{UdpSocket, UnixDatagram};

type Outcome = Result<(), Box<dyn std::error::Error>>;

/// The app Android names for every flow in the tunnel, and the tool it names on the loopback.
const APP: u32 = 10_731;
const TOOL: u32 = 10_732;

/// The tests that run the process's trace, one at a time.
static PROCESS: tokio::sync::Mutex<()> = tokio::sync::Mutex::const_new(());

struct OneApp;

impl Platform for OneApp {
    fn owner(&self, _: u8, local: SocketAddr, _: SocketAddr) -> Option<u32> {
        Some(if local.ip().is_loopback() { TOOL } else { APP })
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

/// The app's end of the tunnel, and every packet that crossed it.
struct Tunnel {
    app: UnixDatagram,
    carried: Vec<What>,
}

impl Tunnel {
    /// A tunnel, with the engine's end of it.
    fn new() -> io::Result<(OwnedFd, Self)> {
        let (engine_end, app_end) = std::os::unix::net::UnixDatagram::pair()?;
        engine_end.set_nonblocking(true)?;
        app_end.set_nonblocking(true)?;
        let app = UnixDatagram::from_std(app_end)?;
        Ok((
            OwnedFd::from(engine_end),
            Self {
                app,
                carried: Vec::new(),
            },
        ))
    }

    /// The app at `port` sends `payload` to `to`, and gets one packet back.
    async fn exchange(&mut self, port: u16, to: SocketAddr, payload: &[u8]) -> Outcome {
        let from = if to.is_ipv4() {
            SocketAddr::from((Addresses::COMMON.tun4, port))
        } else {
            SocketAddr::from((Addresses::COMMON.tun6, port))
        };
        let datagram = packet::udp(from, to, payload).ok_or("a datagram")?;
        self.carried.extend(what(&datagram, false));
        self.app.send(&datagram).await?;
        let mut buffer = vec![0u8; 65_535];
        let n = tokio::time::timeout(Duration::from_secs(20), self.app.recv(&mut buffer)).await??;
        self.carried.extend(what(&buffer[..n], true));
        Ok(())
    }

    /// Holds the trace's next file, which holds `rows` after its marker if `fresh`, against what the tunnel carried.
    fn held_by(&mut self, file: &[u8], fresh: bool) -> Vec<Row> {
        let ((_, dropped, _), mut rows) = read(file);
        assert_eq!(dropped, 0);
        if fresh {
            let marker = rows.remove(0);
            assert_eq!(
                (marker.bits, marker.payload, marker.flow, marker.uid),
                (MARKER, FRESH_ENGINE, 0, u32::MAX)
            );
            assert_eq!((marker.wire, marker.protocol), (0, 0));
        }
        let carried = std::mem::take(&mut self.carried);
        assert_eq!(rows.iter().map(Row::what).collect::<Vec<_>>(), carried);
        rows
    }
}

/// The next file, once the trace holds `n` records: the engine counts on its own thread.
async fn drained(n: usize) -> Result<Vec<u8>, String> {
    for _ in 0..2_000 {
        if packettrace::status().fill as usize >= n {
            return Ok(packettrace::drain());
        }
        tokio::time::sleep(Duration::from_millis(10)).await;
    }
    Err(format!("{:?}, not {n} records", packettrace::status()))
}

fn wall() -> u64 {
    let now = SystemTime::now().duration_since(UNIX_EPOCH);
    now.map_or(0, |d| u64::try_from(d.as_millis()).unwrap_or(0))
}

#[tokio::test]
async fn each_datagram_at_the_tunnel_is_one_record_across_engines() -> Outcome {
    const SAID: &[u8] = b"a payload no trace holds";
    let _turn = PROCESS.lock().await;
    let echo = udp_echo().await?;
    let echo6 = UdpSocket::bind("[::1]:0").await?;
    let to6 = echo6.local_addr()?;
    tokio::spawn(async move {
        let mut buffer = [0; 2_048];
        while let Ok((n, from)) = echo6.recv_from(&mut buffer).await {
            let _ = echo6.send_to(&buffer[..n], from).await;
        }
    });
    let closed = UdpSocket::bind("127.0.0.1:0").await?.local_addr()?;

    let before = wall();
    assert!(packettrace::start(1_024).on);
    let (fd, mut tunnel) = Tunnel::new()?;
    let first = Engine::start(fd, config(), Arc::new(OneApp), None)?;
    for payload in [SAID, &[], &[7], &[7; 160], &[7; 1_472]] {
        tunnel.exchange(41_001, echo, payload).await?;
    }
    for payload in [&[7; 160][..], &[]] {
        tunnel.exchange(41_002, to6, payload).await?;
    }
    // A port no one listens on: the error is a packet of the flow's, with no payload.
    tunnel.exchange(41_003, closed, &[7; 160]).await?;
    assert_eq!(tunnel.carried.last(), Some(&(true, 1, 0, 56)));
    let file = drained(17).await?;
    assert_eq!(read(&file).0, (true, 0, 0));
    assert!(!file.windows(8).any(|w| SAID.windows(8).any(|s| s == w)));
    let start = u64::from_le_bytes(file[8..16].try_into()?);
    let rows = tunnel.held_by(&file, true);
    assert!(rows.iter().all(|r| r.uid == APP));
    let flows: Vec<_> = rows.iter().map(|r| r.flow).collect();
    assert!(flows[0] > 0 && flows[..10].iter().all(|f| *f == flows[0]));
    assert!(flows[10] > flows[0] && flows[14] > flows[10]);
    assert!(rows.is_sorted_by_key(|r| r.us));
    // The coarse clock the engine reads may be a few milliseconds behind.
    let now = wall();
    assert!(before <= start + 100 && start <= now);
    for r in &rows {
        assert!(start <= r.wall_ms && r.wall_ms <= now, "{r:?}");
        assert!(r.wall_ms.abs_diff(start + r.us / 1_000) < 5_000, "{r:?}");
    }

    // An engine handed over to goes on in the same trace, with no marker, and its flows' ids go on.
    let last = flows[15];
    let (fd, mut tunnel) = Tunnel::new()?;
    let handover = first.hand_over();
    let mut next =
        Engine::start_with(fd, config(), Arc::new(OneApp), None, (Some(handover), None))?;
    tunnel.exchange(41_004, echo, &[7; 20]).await?;
    let file = drained(2).await?;
    assert_eq!(read(&file).0, (true, 0, 1));
    let rows = tunnel.held_by(&file, false);
    assert!(rows.iter().all(|r| r.flow > last));
    next.stop();

    // One started afresh writes its marker, and its ids start again.
    let (fd, mut tunnel) = Tunnel::new()?;
    let mut fresh = Engine::start(fd, config(), Arc::new(OneApp), None)?;
    tunnel.exchange(41_005, echo, &[7; 20]).await?;
    while packettrace::status().fill < 3 {
        tokio::time::sleep(Duration::from_millis(10)).await;
    }
    assert_eq!(packettrace::stop().epoch, 2);
    tunnel.exchange(41_005, echo, &[7; 20]).await?;
    tunnel.carried.truncate(2);
    let file = packettrace::drain();
    assert_eq!(read(&file).0, (false, 0, 2), "the last");
    assert_eq!(tunnel.held_by(&file, true)[0].flow, flows[0]);
    assert_eq!(packettrace::drain(), Vec::<u8>::new());
    fresh.stop();
    Ok(())
}

/// A chained app's datagrams, each way through the tool's relay: the records are of the app's own packets at the tunnel,
/// not of the relay's, which bear its header.
#[tokio::test]
async fn each_chained_datagram_at_the_tunnel_is_one_record() -> Outcome {
    let _turn = PROCESS.lock().await;
    let echo = udp_echo().await?;
    let tool = proxy(Settings::default()).await?;
    let (fd, mut tunnel) = Tunnel::new()?;
    let mut engine = Engine::start(fd, config(), Arc::new(OneApp), None)?;
    engine.chain(Some(Chain {
        proxy: tool.address,
        credentials: None,
        tool: TOOL,
        apps: Some(HashSet::from([APP])),
        udp: true,
        log_destinations: false,
    }));
    assert!(packettrace::start(1_024).on);
    for payload in [&[7; 160][..], &[7], &[7; 1_400], &[7; 160]] {
        tunnel.exchange(41_001, echo, payload).await?;
    }
    assert_eq!(tool.commands(), [3], "through the tool");
    let file = drained(8).await?;
    let rows = tunnel.held_by(&file, false);
    assert!(rows.iter().all(|r| (r.uid, r.flow) == (APP, rows[0].flow)));
    packettrace::stop();
    engine.stop();
    Ok(())
}
