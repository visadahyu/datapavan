//! The engine against the DNS lab's own servers (scripts/dnslab.sh), on this computer: a start with old keys (ADR 0042,
//! point 5). The tables are written first and both targets change their keys after, as a data pack's keys are old a day
//! after it is made; then the engine starts and apps look names up. Every name must go by Oblivious DoH and be answered,
//! and none by a target's own DoH, whose operator would see the phone's address and every name. The network part's Kotlin
//! side is played by curl, with the lab's CA, so the relay, the targets and their 401s are real.
//!
//! ```sh
//! scripts/dnslab.sh up && scripts/dnslab.sh data /tmp/dnslab-data && scripts/dnslab.sh rotate both
//! cd core && DNSLAB_DATA=/tmp/dnslab-data cargo test -p datapavan-net --test dnslab -- --ignored
//! ```
//!
//! On a phone the same is asked by scripts/verify-dns.sh, "A start with old keys".

use datapavan_net::catalogue::Catalogue;
use datapavan_net::engine::{Addresses, Limits};
use datapavan_net::ladder::Failure;
use datapavan_net::{
    Carry, Config, DnsConfig, Engine, Exchange, Exchanges, Platform, Reply, dns, packet,
};
use std::collections::HashMap;
use std::io::Write as _;
use std::net::{IpAddr, Ipv4Addr, SocketAddr};
use std::os::fd::{OwnedFd, RawFd};
use std::path::PathBuf;
use std::process::{Command, Stdio};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::{Duration, Instant};
use tokio::net::UnixDatagram;

type Outcome = Result<(), Box<dyn std::error::Error>>;

/// The first name's port at the app; each name has the next.
const APP: u16 = 40_001;
const NAMES: u8 = 8;

/// The Kotlin side: each exchange is carried by curl, on a thread of its own, and recorded with what came back.
struct Curl {
    exchanges: OnceLock<Arc<Exchanges>>,
    ca: PathBuf,
    seen: Arc<Mutex<Vec<(Carry, String, String)>>>,
}

fn carried(ca: &PathBuf, request: &Exchange) -> std::io::Result<Reply> {
    let kind = match request.carry {
        Carry::Odoh => "application/oblivious-dns-message",
        Carry::Doh => "application/dns-message",
        Carry::Fetch => "",
        Carry::Dot | Carry::Network => return Ok(Reply::Failed(Failure::Refused)),
    };
    let port = request
        .url
        .split('/')
        .nth(2)
        .and_then(|at| at.split_once(':'));
    let port = port.map_or("443", |(_, port)| port);
    let address = request.addresses.first().map(ToString::to_string);
    let mut curl = Command::new("curl");
    curl.args(["-sS", "--max-time", "3", "--connect-timeout", "2.5"])
        .args(["-o", "-", "-w", "%{stderr}%{http_code}", "--cacert"])
        .arg(ca)
        .arg("--resolve")
        .arg(format!(
            "{}:{port}:{}",
            request.host,
            address.unwrap_or_default()
        ));
    if request.carry != Carry::Fetch {
        curl.args(["--data-binary", "@-", "-H"])
            .arg(format!("Content-Type: {kind}"))
            .arg("-H")
            .arg(format!("Accept: {kind}"));
    }
    let mut child = curl
        .arg(&request.url)
        .stdin(Stdio::piped())
        .stdout(Stdio::piped())
        .stderr(Stdio::piped())
        .spawn()?;
    if let Some(mut stdin) = child.stdin.take() {
        stdin.write_all(&request.body)?;
    }
    let out = child.wait_with_output()?;
    let said = String::from_utf8_lossy(&out.stderr);
    let status = said.get(said.len().saturating_sub(3)..).unwrap_or_default();
    Ok(match (out.status.code(), status.parse()) {
        (Some(0), Ok(200)) => Reply::Answer(out.stdout),
        (Some(0), Ok(status)) => Reply::Status(status),
        (Some(28), _) => Reply::Failed(Failure::Timeout),
        (Some(35 | 56 | 60), _) => Reply::Failed(Failure::Tampered),
        _ => Reply::Failed(Failure::Refused),
    })
}

impl Platform for Curl {
    fn owner(&self, _: u8, local: SocketAddr, _: SocketAddr) -> Option<u32> {
        (local.port() >= APP).then_some(10_400)
    }

    fn protect(&self, _: RawFd) -> bool {
        true
    }

    fn log(&self, _: &[u8]) {}

    fn exchange(&self, ticket: u64, request: &Exchange) -> bool {
        let Some(exchanges) = self.exchanges.get().cloned() else {
            return false;
        };
        let (ca, request, seen) = (self.ca.clone(), request.clone(), Arc::clone(&self.seen));
        std::thread::spawn(move || {
            let reply = carried(&ca, &request).unwrap_or(Reply::Failed(Failure::Refused));
            let said = match &reply {
                Reply::Answer(_) => "answered".to_owned(),
                other => format!("{other:?}"),
            };
            if let Ok(mut seen) = seen.lock() {
                seen.push((request.carry, request.url, said));
            }
            exchanges.complete(ticket, reply);
        });
        true
    }
}

/// The lab's tables as `scripts/dnslab.sh data` wrote them for an emulator, with its fronts at this computer's loopback.
fn lab() -> Result<(Arc<DnsConfig>, PathBuf), Box<dyn std::error::Error>> {
    let dir = PathBuf::from(std::env::var("DNSLAB_DATA")?);
    let table = |name: &str| {
        std::fs::read_to_string(dir.join(name)).map(|text| text.replace("10.0.2.2", "127.0.0.1"))
    };
    let catalogue = Catalogue::parse(
        &table("relays.tsv")?,
        &table("targets.tsv")?,
        &table("pairs.tsv")?,
        &table("presets.tsv")?,
    );
    assert_eq!(catalogue.pairs.len(), 2, "the lab's two pairs");
    Ok((Arc::new(DnsConfig::read(catalogue, "")), dir.join("ca.pem")))
}

fn query(name: &str) -> Vec<u8> {
    let mut q = vec![0x51, 0x52, 0x01, 0x00, 0, 1, 0, 0, 0, 0, 0, 0];
    for label in name.split('.') {
        q.push(u8::try_from(label.len()).unwrap_or(0));
        q.extend_from_slice(label.as_bytes());
    }
    q.extend_from_slice(&[0, 0, 1, 0, 1]);
    q
}

#[tokio::test]
#[ignore = "needs the DNS lab: scripts/dnslab.sh up, data, rotate both"]
async fn a_start_with_old_keys_sends_no_name_to_a_targets_own_doh() -> Outcome {
    let (config, ca) = lab()?;
    let seen = Arc::default();
    let curl = Arc::new(Curl {
        exchanges: OnceLock::new(),
        ca,
        seen: Arc::clone(&seen),
    });
    let (engine_end, app_end) = std::os::unix::net::UnixDatagram::pair()?;
    engine_end.set_nonblocking(true)?;
    app_end.set_nonblocking(true)?;
    let engine = Engine::start(
        OwnedFd::from(engine_end),
        Config {
            limits: Limits::default(),
            mtu: 1500,
            keep_flows: 64,
            addresses: Addresses::COMMON,
        },
        Arc::clone(&curl) as Arc<dyn Platform>,
        None,
    )?;
    let _ = curl.exchanges.set(engine.exchanges());
    engine.dns(Some(config));
    engine.network_changed(Some(IpAddr::V4(Ipv4Addr::new(192, 0, 2, 53))), true);
    let tunnel = UnixDatagram::from_std(app_end)?;
    let began = Instant::now();
    let resolver = SocketAddr::from((Addresses::COMMON.dns4, 53));
    for n in 1..=NAMES {
        let app = SocketAddr::from((Addresses::COMMON.tun4, APP + u16::from(n)));
        let asked = query(&format!("name-{n}.dnslab.test"));
        let packet = packet::udp(app, resolver, &asked).ok_or("no packet")?;
        tunnel.send(&packet).await?;
    }
    // Each answer by its app's port: its last byte is the name's number, and how long it took.
    let mut answers = HashMap::new();
    let mut buffer = vec![0u8; 65_535];
    while answers.len() < usize::from(NAMES) {
        let wait = tokio::time::timeout(Duration::from_secs(8), tunnel.recv(&mut buffer));
        let Ok(n) = wait.await else { break };
        let packet = &buffer[..n?];
        let Ok(parsed) = packet::parse(packet) else {
            continue;
        };
        if let Some(answer) = packet::udp_payload(packet, &parsed).and_then(dns::response) {
            let address = answer.addresses.first().map(|a| a.0);
            answers.insert(parsed.destination.port() - APP, (address, began.elapsed()));
        }
    }
    let seen: Vec<_> = seen.lock().map(|seen| seen.clone()).unwrap_or_default();
    for (carry, url, said) in &seen {
        println!("{carry:?} {url}: {said}");
    }
    println!(
        "the way: {}",
        engine.dns_status().lines().next().unwrap_or("")
    );
    println!("the names: {answers:?}");
    let own = seen.iter().filter(|e| e.0 == Carry::Doh).count();
    assert_eq!(own, 0, "names at a target's own DoH or a preset");
    for n in 1..=NAMES {
        let address = answers.get(&u16::from(n)).and_then(|a| a.0);
        assert_eq!(address, Some(IpAddr::V4(Ipv4Addr::new(10, 53, 0, n))));
    }
    Ok(())
}
