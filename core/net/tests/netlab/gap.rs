//! What of the apps' downloads leaves on the network beneath while the tunnel is set up again (ADR 0044, "What the engine hands to
//! the apps while the tunnel is set up again"): nothing, where the engine is told before ([`Engine::hold`]). The network beneath
//! is a tun device that the test reads. The setup goes in the order of the network part's and Android's: the engine is told, the
//! old interface goes down and its routes with it, the new tunnel is handed over, and its routes come some milliseconds later.
//!
//! `GAP_TIMES` multiplies how many setups the two cases of a download make (1: twelve).

use super::*;
use datapavan_net::tun::Tun;
use std::io::{Read as _, Write as _};

/// What left beneath from the engine's sockets on the tunnel's address.
#[derive(Default)]
struct Left {
    bytes: AtomicU64,
    segments: AtomicU64,
}

/// The network beneath, read on a thread of its own from now on. Its router answers each segment from the tunnel's address with a
/// reset, as the emulators' does.
fn beneath() -> Result<Arc<Left>, Box<dyn std::error::Error>> {
    let device = second_tunnel("beneath")?;
    change_lab(&["--beneath-read", "beneath"], Stdio::null())?;
    let left = Arc::new(Left::default());
    let counted = Arc::clone(&left);
    let runtime = tokio::runtime::Builder::new_current_thread()
        .enable_all()
        .build()?;
    std::thread::spawn(move || {
        runtime.block_on(async move {
            let tun = Tun::new(device)?;
            let at = Addresses::COMMON;
            let mut buffer = vec![0u8; 65_535];
            loop {
                let n = tun.recv(&mut buffer).await?;
                let Ok(parsed) = packet::parse(&buffer[..n]) else {
                    continue;
                };
                let from = parsed.source.ip();
                if parsed.protocol != packet::TCP || (from != at.tun4 && from != at.tun6) {
                    continue;
                }
                let header = parsed.transport + usize::from(buffer[parsed.transport + 12] >> 4) * 4;
                let payload = parsed.length.saturating_sub(header);
                let to = parsed.destination.ip();
                if payload > 0 && (to == at.fake4 || to == at.fake6) {
                    counted.segments.fetch_add(1, Ordering::Relaxed);
                    counted.bytes.fetch_add(payload as u64, Ordering::Relaxed);
                }
                let flags = packet::tcp_flags(&buffer, &parsed);
                if flags & (packet::RST | packet::ACK) == packet::ACK
                    && let Some(reset) = packet::tcp_reset(
                        parsed.destination,
                        parsed.source,
                        packet::tcp_acknowledgement(&buffer, &parsed),
                        None,
                    )
                {
                    let _ = tun.send_once(&reset).await;
                }
            }
            #[allow(unreachable_code)]
            io::Result::Ok(())
        })
    });
    Ok(left)
}

/// Whether the engine's peer is routed into the device `name`.
fn leads_into(name: &str) -> io::Result<bool> {
    let fake = u32::from_le_bytes(Addresses::COMMON.fake4.octets());
    let wanted = format!("{fake:08X}");
    let table = std::fs::read_to_string("/proc/thread-self/net/route")?;
    Ok(table.lines().any(|line| {
        let mut fields = line.split_whitespace();
        fields.next() == Some(name) && fields.next() == Some(&wanted)
    }))
}

/// Sets the tunnel up again from the device `from` to `to`, the new one's routes `gap` ms after the old one's went; the engine
/// `told` before, or not. Gives how long it took to say that nothing was on its way, or `None` where something still was.
fn set_up(
    engine: &Engine,
    (from, to): (&str, &str),
    gap: u64,
    told: bool,
) -> Result<Option<Duration>, String> {
    let failed = |error: io::Error| error.to_string();
    let next = second_tunnel(to).map_err(|error| error.to_string())?;
    let mut moving = Command::new("python3")
        .args(["-I", ENTER, "--move-apart", from, to])
        .args([&gap.to_string(), "at-a-line"])
        .stdin(Stdio::piped())
        .stdout(Stdio::piped())
        .spawn()
        .map_err(failed)?;
    let mut ready = [0u8; 6];
    let mut says = moving.stdout.take().ok_or("no output")?;
    says.read_exact(&mut ready).map_err(failed)?;
    let begun = Instant::now();
    let still = !told || engine.hold();
    let took = begun.elapsed();
    // Its line, and its input's end.
    let mut word = moving.stdin.take().ok_or("no input")?;
    word.write_all(b"\n").map_err(failed)?;
    while leads_into(from).map_err(failed)? && moving.try_wait().map_err(failed)?.is_none() {
        std::thread::sleep(Duration::from_micros(200));
    }
    engine.swap_tunnel(next).map_err(failed)?;
    if !moving.wait().map_err(failed)?.success() {
        return Err("the lab did not move the tunnel".into());
    }
    Ok(still.then_some(took))
}

/// A server at `ip` that sends each connection bytes without end.
async fn pours(ip: IpAddr) -> io::Result<SocketAddr> {
    let listener = TcpListener::bind((ip, 0)).await?;
    let at = listener.local_addr()?;
    tokio::spawn(async move {
        while let Ok((mut connection, _)) = listener.accept().await {
            tokio::spawn(async move {
                let block = vec![7u8; 64 * 1024];
                while connection.write_all(&block).await.is_ok() {}
            });
        }
    });
    Ok(at)
}

/// What an app that downloads all along saw.
#[derive(Default)]
struct Seen {
    bytes: AtomicU64,
    /// How many of its connections broke off, and how many stood still for [`STEP`].
    broken: AtomicU64,
    still: AtomicU64,
    /// Its longest time without a byte, in microseconds.
    longest: AtomicU64,
}

/// An app that downloads from `server` all along, by a new connection once one breaks off.
fn downloads(v4: bool, server: SocketAddr) -> Arc<Seen> {
    let seen = Arc::new(Seen::default());
    let app = Arc::clone(&seen);
    tokio::spawn(async move {
        let mut buffer = vec![0u8; 64 * 1024];
        let mut last = Instant::now();
        loop {
            let Ok(mut connection) = app_connect_from(v4, server).await.map_err(drop) else {
                tokio::time::sleep(Duration::from_millis(5)).await;
                continue;
            };
            loop {
                match timeout(STEP, connection.read(&mut buffer)).await {
                    Ok(Ok(n)) if n > 0 => {
                        app.bytes.fetch_add(n as u64, Ordering::Relaxed);
                        let paused = u64::try_from(last.elapsed().as_micros()).unwrap_or(u64::MAX);
                        app.longest.fetch_max(paused, Ordering::Relaxed);
                        last = Instant::now();
                    }
                    Ok(_) => {
                        app.broken.fetch_add(1, Ordering::Relaxed);
                        break;
                    }
                    Err(_) => {
                        app.still.fetch_add(1, Ordering::Relaxed);
                        break;
                    }
                }
            }
        }
    });
    seen
}

/// Waits until the download has brought `more` bytes from now on, and says how long it took.
async fn goes_on(seen: &Seen, more: u64) -> Result<Duration, Box<dyn std::error::Error>> {
    let (begun, before) = (Instant::now(), seen.bytes.load(Ordering::Relaxed));
    while seen.bytes.load(Ordering::Relaxed) < before + more {
        if begun.elapsed() > 4 * STEP {
            return Err("the download does not go on".into());
        }
        tokio::time::sleep(Duration::from_millis(1)).await;
    }
    Ok(begun.elapsed())
}

/// An app that sends a datagram every five milliseconds to a server that echoes it, as a call does: its longest time without an
/// answer, in microseconds.
async fn calls() -> Result<Arc<AtomicU64>, Box<dyn std::error::Error>> {
    let server = UdpSocket::bind((SERVER, 0)).await?;
    let to = server.local_addr()?;
    tokio::spawn(async move {
        let mut buffer = [0u8; 64];
        while let Ok((n, from)) = server.recv_from(&mut buffer).await {
            let _ = server.send_to(&buffer[..n], from).await;
        }
    });
    let app = Arc::new(app_socket().await?);
    let sending = Arc::clone(&app);
    tokio::spawn(async move {
        loop {
            let _ = sending.send_to(b"call", to).await;
            tokio::time::sleep(Duration::from_millis(5)).await;
        }
    });
    let longest = Arc::new(AtomicU64::new(0));
    let told = Arc::clone(&longest);
    tokio::spawn(async move {
        let mut buffer = [0u8; 64];
        let mut last = None::<Instant>;
        while app.recv_from(&mut buffer).await.is_ok() {
            if let Some(last) = last {
                let paused = u64::try_from(last.elapsed().as_micros()).unwrap_or(u64::MAX);
                told.fetch_max(paused, Ordering::Relaxed);
            }
            last = Some(Instant::now());
        }
    });
    Ok(longest)
}

/// Sets the tunnel up again over and over as an app downloads and another calls, and gives what left beneath in each setup.
async fn across(
    engine: &Arc<Engine>,
    v4: bool,
    told: bool,
) -> Result<Vec<u64>, Box<dyn std::error::Error>> {
    if !v4 {
        ipv6_here()?;
    }
    let left = beneath()?;
    let seen = downloads(v4, pours(server_ip(v4)).await?);
    let call = calls().await?;
    let times = std::env::var("GAP_TIMES")
        .ok()
        .and_then(|times| times.parse().ok())
        .unwrap_or(1);
    let (mut each, mut holds, mut pauses, mut silences) = (vec![], vec![], vec![], vec![]);
    let mut from = "tun0".to_owned();
    for (round, gap) in [5, 20, 100]
        .into_iter()
        .cycle()
        .take(12 * times)
        .enumerate()
    {
        goes_on(&seen, 4_000_000).await?;
        let before = left.bytes.load(Ordering::Relaxed);
        seen.longest.store(0, Ordering::Relaxed);
        call.store(0, Ordering::Relaxed);
        let to = format!("tun{}", round + 2);
        let (setting_up, devices) = (Arc::clone(engine), (from, to.clone()));
        let held = tokio::task::spawn_blocking(move || {
            set_up(&setting_up, (&devices.0, &devices.1), gap, told)
        })
        .await??;
        holds.push(
            held.ok_or("something was still on its way to an app")?
                .as_micros(),
        );
        goes_on(&seen, 1_000_000).await?;
        // What a kernel would send again comes within this.
        tokio::time::sleep(Duration::from_millis(300)).await;
        each.push(left.bytes.load(Ordering::Relaxed) - before);
        pauses.push(seen.longest.load(Ordering::Relaxed));
        silences.push(call.load(Ordering::Relaxed));
        from = to;
    }
    let of = |values: &mut Vec<u64>| {
        values.sort_unstable();
        (values[values.len() / 2], values[values.len() - 1])
    };
    let mut holds = holds
        .into_iter()
        .map(|us| u64::try_from(us).unwrap_or(u64::MAX))
        .collect();
    eprintln!(
        "{} setups, IPv{}, the engine told {told}: beneath {} segments, {each:?} bytes; median and most in us: the wait {:?}, the download \
         without a byte {:?}, the call without an answer {:?}; {} connections broke off, {} stood still",
        each.len(),
        if v4 { 4 } else { 6 },
        left.segments.load(Ordering::Relaxed),
        of(&mut holds),
        of(&mut pauses),
        of(&mut silences),
        seen.broken.load(Ordering::Relaxed),
        seen.still.load(Ordering::Relaxed),
    );
    assert_eq!(
        seen.still.load(Ordering::Relaxed),
        0,
        "a download stood still"
    );
    Ok(each)
}

/// The engine's limits, with a wait that a busy computer does not run out of: the apps' acknowledgements took 102 ms at the most in 72
/// setups on one with twice as much to do as it has threads.
fn patient() -> Limits {
    Limits {
        hold_wait: Duration::from_secs(1),
        ..Limits::default()
    }
}

/// The lab sees what leaves: without the word, some of a download leaves in the gap, as on Android (the handover lab's run
/// 52122124736). This is the case that the two below are set against.
#[test]
#[ignore = "needs an unprivileged network namespace; scripts/check.sh rust runs it"]
fn a_download_leaves_beneath_where_the_engine_is_not_told() -> Outcome {
    lab(
        "gap::a_download_leaves_beneath_where_the_engine_is_not_told",
        &Limits::default(),
        |engine| async move {
            let each = across(&engine, true, false).await?;
            assert!(each.iter().any(|&bytes| bytes > 0), "the lab sees nothing");
            Ok(())
        },
    )
}

#[test]
#[ignore = "needs an unprivileged network namespace; scripts/check.sh rust runs it"]
fn nothing_of_a_download_leaves_beneath_as_the_tunnel_is_set_up_again() -> Outcome {
    lab(
        "gap::nothing_of_a_download_leaves_beneath_as_the_tunnel_is_set_up_again",
        &patient(),
        |engine| async move {
            let each = across(&engine, true, true).await?;
            assert!(each.iter().all(|&bytes| bytes == 0), "{each:?} bytes left");
            Ok(())
        },
    )
}

#[test]
#[ignore = "needs an unprivileged network namespace; scripts/check.sh rust runs it"]
fn nothing_of_an_ipv6_download_leaves_beneath_as_the_tunnel_is_set_up_again() -> Outcome {
    lab(
        "gap::nothing_of_an_ipv6_download_leaves_beneath_as_the_tunnel_is_set_up_again",
        &patient(),
        |engine| async move {
            let each = across(&engine, false, true).await?;
            assert!(each.iter().all(|&bytes| bytes == 0), "{each:?} bytes left");
            Ok(())
        },
    )
}

/// [`Engine::hold`], off the test's runtime, whose servers go on: whether nothing was on its way, and how long it took.
async fn hold(engine: &Arc<Engine>) -> Result<(bool, Duration), Box<dyn std::error::Error>> {
    let engine = Arc::clone(engine);
    let begun = Instant::now();
    let still = tokio::task::spawn_blocking(move || engine.hold()).await?;
    Ok((still, begun.elapsed()))
}

/// An app that reads nothing has its receive window full, and the rest waits in the engine's socket: nothing of it is on its way,
/// so that no setup waits for that app. Once it reads, it gets all there is.
#[test]
#[ignore = "needs an unprivileged network namespace; scripts/check.sh rust runs it"]
fn an_app_that_reads_nothing_keeps_no_setup_waiting() -> Outcome {
    lab(
        "gap::an_app_that_reads_nothing_keeps_no_setup_waiting",
        &Limits {
            // Far longer than the wait may take, so that a wait to its end shows.
            hold_wait: Duration::from_secs(2),
            ..Limits::default()
        },
        |engine| async move {
            let server = pours(SERVER_IP).await?;
            let mut app = app_connect_from(true, server).await?;
            let down = || engine.counters()[3];
            let mut before = 0;
            while down() == 0 || down() != before {
                before = down();
                tokio::time::sleep(Duration::from_millis(300)).await;
            }
            for _ in 0..3 {
                let (still, took) = hold(&engine).await?;
                assert!(
                    still,
                    "something was on its way to an app that reads nothing"
                );
                assert!(took < Duration::from_millis(500), "it took {took:?}");
                engine.let_go();
            }
            let wanted = usize::try_from(before)? + 1_000_000;
            let mut heard = vec![0u8; wanted];
            within("all of it", app.read_exact(&mut heard)).await?;
            assert!(heard.iter().all(|&byte| byte == 7), "other bytes");
            Ok(())
        },
    )
}

/// A hold brings an app nothing more until it ends: by the network part's word, or by its own time where no word comes.
#[test]
#[ignore = "needs an unprivileged network namespace; scripts/check.sh rust runs it"]
fn a_hold_ends_at_a_word_and_by_itself() -> Outcome {
    lab(
        "gap::a_hold_ends_at_a_word_and_by_itself",
        &Limits {
            hold_longest: Duration::from_secs(3),
            ..patient()
        },
        |engine| async move {
            let seen = downloads(true, pours(SERVER_IP).await?);
            for word in [true, false] {
                goes_on(&seen, 1_000_000).await?;
                let (still, _) = hold(&engine).await?;
                assert!(still, "something was still on its way");
                // What the app's kernel has is read within this.
                tokio::time::sleep(Duration::from_millis(100)).await;
                let before = seen.bytes.load(Ordering::Relaxed);
                tokio::time::sleep(Duration::from_millis(250)).await;
                assert_eq!(seen.bytes.load(Ordering::Relaxed), before, "it went on");
                if word {
                    engine.let_go();
                }
                // At the word within half of what is left of its own time, and else at the end of that.
                let took = goes_on(&seen, 1_000_000).await?;
                assert_eq!(took < Duration::from_millis(1_300), word, "after {took:?}");
            }
            assert_eq!(seen.broken.load(Ordering::Relaxed), 0, "it broke off");
            Ok(())
        },
    )
}

/// What an app sends is not held, nor an answer over UDP, nor the opening of a connection: only what the engine's sockets would
/// send an app, which comes once the hold ends.
#[test]
#[ignore = "needs an unprivileged network namespace; scripts/check.sh rust runs it"]
fn a_hold_leaves_calls_and_what_apps_send_alone() -> Outcome {
    lab(
        "gap::a_hold_leaves_calls_and_what_apps_send_alone",
        &patient(),
        |engine| async move {
            let (server, mut handed) = handing_server(SERVER_IP).await?;
            let (mut app, mut server_end) =
                both_ends(true, (server, &mut handed), b"before").await?;
            let reporter = port_reporter(SERVER).await?;
            let caller = app_socket().await?;
            let (still, _) = hold(&engine).await?;
            assert!(still, "something was still on its way");

            caller.send_to(b"which port?", reporter).await?;
            app_receive(&caller).await?;
            app.write_all(b"sent").await?;
            let mut heard = [0u8; 4];
            within("what the app sends", server_end.read_exact(&mut heard)).await?;
            assert_eq!(&heard, b"sent");
            let _opened = app_connect_from(true, server).await?;
            server_end.write_all(b"held").await?;
            assert!(
                timeout(Duration::from_millis(300), app.read_exact(&mut heard))
                    .await
                    .is_err(),
                "the answer came in the hold"
            );
            engine.let_go();
            // What was read of it as the time ran out is none: it came whole after.
            within("the answer", app.read_exact(&mut heard)).await?;
            assert_eq!(&heard, b"held");
            Ok(())
        },
    )
}
