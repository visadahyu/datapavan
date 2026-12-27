//! Downloads that must never stand still while the network beneath works: many of them through the engine, with small and
//! large socket buffers, slow readers and ones that pause, a short queue, packets lost and out of order, and the tunnel set
//! up again in the middle. Each has a bound on the time without a byte. One that stands still fails with every socket as the
//! kernel has it, both ends of the connection among them, and the engine's counters.
//!
//! `STILL_TIMES` multiplies how many downloads each case makes (1): at 60, 480 of them have 50 MB, and a fault that stops one
//! such download in 80 is missed by two runs in a thousand. `STILL_CASES` names the cases to run (all), and `STILL_PATIENCE`
//! is the bound in seconds (10).

use super::*;

/// What a download asks for, and how its app reads it.
#[derive(Clone, Copy)]
struct Ask {
    bytes: usize,
    /// The app's receive buffer and the server's send buffer; the kernel's own where none is given.
    receive: Option<u32>,
    send: Option<u32>,
    /// How long the app rests after each read, and once in the middle.
    rest: Duration,
    pause: Duration,
}

const WHOLE: usize = 50_000_000;
const PLAIN: Ask = Ask {
    bytes: WHOLE,
    receive: None,
    send: None,
    rest: Duration::ZERO,
    pause: Duration::ZERO,
};

/// How a download ended.
#[derive(Debug, PartialEq, Eq)]
enum Ended {
    Whole,
    /// An error, or an end before the last byte, after so many bytes: the app knows.
    Broken(usize, Option<io::ErrorKind>),
    /// No byte for [`patience`] after so many: the app does not know.
    Still(usize),
}

/// How long a download may go without a byte.
fn patience() -> Duration {
    Duration::from_secs(number("STILL_PATIENCE", 10))
}

fn number(name: &str, or: u64) -> u64 {
    std::env::var(name)
        .ok()
        .and_then(|value| value.parse().ok())
        .unwrap_or(or)
}

/// A server that sends each connection as many bytes as its first eight say, by a send buffer of what the next four do.
async fn sender() -> io::Result<SocketAddr> {
    let listener = TcpListener::bind((SERVER, 0)).await?;
    let at = listener.local_addr()?;
    tokio::spawn(async move {
        while let Ok((mut connection, _)) = listener.accept().await {
            tokio::spawn(async move {
                let bytes = usize::try_from(connection.read_u64().await?).unwrap_or(0);
                let buffer = connection.read_u32().await?;
                if buffer > 0 {
                    let buffer = usize::try_from(buffer).unwrap_or(0);
                    socket2::SockRef::from(&connection).set_send_buffer_size(buffer)?;
                }
                let block = vec![7u8; 64 * 1024];
                let mut left = bytes;
                while left > 0 {
                    let n = left.min(block.len());
                    connection.write_all(&block[..n]).await?;
                    left -= n;
                }
                connection.shutdown().await?;
                // Until the app has closed its side too.
                let _ = connection.read_u8().await;
                io::Result::Ok(())
            });
        }
    });
    Ok(at)
}

/// A port no download had before, below those the kernel hands out: one used again within the half minute in which the engine
/// keeps a connection that is over (`Limits::close_linger`) would meet that one (ADR 0044, "A port an app lets go").
fn own_port() -> u16 {
    static NEXT: std::sync::atomic::AtomicU16 = std::sync::atomic::AtomicU16::new(22_000);
    NEXT.fetch_add(1, Ordering::Relaxed)
}

/// One download of an app's; `half` is told as its first half is read.
async fn download(
    server: SocketAddr,
    ask: Ask,
    half: Option<oneshot::Sender<()>>,
) -> Result<Ended, Box<dyn std::error::Error>> {
    let mut half = half;
    let socket = TcpSocket::new_v4()?;
    if let Some(buffer) = ask.receive {
        socket.set_recv_buffer_size(buffer)?;
    }
    socket.bind(SocketAddr::from((Addresses::COMMON.tun4, own_port())))?;
    let mut connection = timeout(patience(), socket.connect(server)).await??;
    connection.write_u64(u64::try_from(ask.bytes)?).await?;
    connection.write_u32(ask.send.unwrap_or(0)).await?;
    let mut buffer = vec![0u8; 64 * 1024];
    let mut read = 0;
    loop {
        match timeout(patience(), connection.read(&mut buffer)).await {
            Err(_) => {
                eprintln!("{}", sockets(connection.local_addr()?.port()));
                return Ok(Ended::Still(read));
            }
            Ok(Err(error)) => return Ok(Ended::Broken(read, Some(error.kind()))),
            Ok(Ok(0)) if read == ask.bytes => return Ok(Ended::Whole),
            Ok(Ok(0)) => return Ok(Ended::Broken(read, None)),
            Ok(Ok(n)) => read += n,
        }
        if read > ask.bytes / 2
            && let Some(told) = half.take()
        {
            let _ = told.send(());
            tokio::time::sleep(ask.pause).await;
        }
        if !ask.rest.is_zero() {
            tokio::time::sleep(ask.rest).await;
        }
    }
}

/// The kernel's sockets of the namespace now, all of them, and its devices with what they dropped.
fn sockets(port: u16) -> String {
    let run = |program: &str, arguments: &[&str]| {
        Command::new(program).args(arguments).output().map_or_else(
            |error| error.to_string(),
            |output| String::from_utf8_lossy(&output.stdout).into_owned(),
        )
    };
    format!(
        "an app's download from port {port} stands still\n{}\n{}\n{}",
        run("ss", &["-tianmoe"]),
        run("ip", &["-s", "link"]),
        run("tc", &["-s", "qdisc"])
    )
}

/// `tc` with these arguments, in the namespace.
fn tc(arguments: &[&str]) -> Outcome {
    let output = Command::new("tc").args(arguments).output()?;
    if output.status.success() {
        return Ok(());
    }
    Err(format!(
        "tc {arguments:?}: {}",
        String::from_utf8_lossy(&output.stderr)
    )
    .into())
}

/// Runs `downloads` while the queue of `device` loses and overtakes packets, and fails where it lost none.
async fn losing(
    device: &str,
    downloads: impl Future<Output = Result<Vec<Ended>, Box<dyn std::error::Error>>>,
) -> Result<Vec<Ended>, Box<dyn std::error::Error>> {
    let netem = "netem limit 1000 loss 0.5% delay 1ms reorder 90% 25%";
    let mut add = vec!["qdisc", "add", "dev", device, "root"];
    add.extend(netem.split(' '));
    tc(&add)?;
    let ended = downloads.await;
    let told = Command::new("tc")
        .args(["-s", "qdisc", "show", "dev", device])
        .output()?;
    let told = String::from_utf8_lossy(&told.stdout).into_owned();
    let lost = told
        .split("dropped ")
        .nth(1)
        .and_then(|rest| rest.split([',', ' ']).next())
        .and_then(|number| number.parse::<u64>().ok());
    tc(&["qdisc", "del", "dev", device, "root"])?;
    if lost.is_none_or(|lost| lost == 0) {
        return Err(format!("{device} lost nothing, so the case asked nothing: {told}").into());
    }
    ended
}

/// How many packets the kernel could not queue for `device`.
fn unqueued(device: &str) -> Result<u64, Box<dyn std::error::Error>> {
    let table = std::fs::read_to_string("/proc/self/net/dev")?;
    let line = table
        .lines()
        .find_map(|line| line.trim_start().strip_prefix(device)?.strip_prefix(':'))
        .ok_or("no such device")?;
    Ok(line
        .split_whitespace()
        .nth(11)
        .ok_or("no such column")?
        .parse()?)
}

/// Sets the tunnel up again as [`set_up_again`], from the device `from` to `to`; with `gap`, as `--move-apart` does.
async fn again(engine: &Arc<Engine>, from: &str, to: &str, gap: Option<u64>) -> Outcome {
    let next = second_tunnel(to)?;
    let (from, to) = (from.to_owned(), to.to_owned());
    let moved = tokio::task::spawn_blocking(move || {
        match gap {
            None => move_tunnel(&from, &to),
            Some(gap) => change_lab(
                &["--move-apart", &from, &to, &gap.to_string()],
                Stdio::null(),
            ),
        }
        .map_err(|error| error.to_string())
    });
    moved.await??;
    let swapping = Arc::clone(engine);
    tokio::task::spawn_blocking(move || swapping.swap_tunnel(next)).await??;
    Ok(())
}

/// Downloads `times` of `ask`, `at_once` together, and how each ended.
async fn all(
    server: SocketAddr,
    ask: Ask,
    times: u64,
    at_once: u64,
) -> Result<Vec<Ended>, Box<dyn std::error::Error>> {
    let mut ended = Vec::new();
    let mut left = times;
    while left > 0 {
        let now = left.min(at_once);
        left -= now;
        let mut running = Vec::new();
        for _ in 0..now {
            running.push(async move {
                download(server, ask, None)
                    .await
                    .map_err(|error| error.to_string())
            });
        }
        let local = tokio::task::LocalSet::new();
        let handles: Vec<_> = running
            .into_iter()
            .map(|one| local.spawn_local(one))
            .collect();
        local.await;
        for handle in handles {
            ended.push(handle.await??);
        }
    }
    Ok(ended)
}

/// The cases, by name.
const CASES: &str =
    "plain many small large slow pause short-queue lost-in-the-tunnel lost-beneath pause-and-lost";

async fn case(
    server: SocketAddr,
    name: &str,
    times: u64,
) -> Result<Vec<Ended>, Box<dyn std::error::Error>> {
    let ms = Duration::from_millis;
    let some = Ask {
        bytes: WHOLE / 5,
        ..PLAIN
    };
    let buffers = |bytes, buffer| Ask {
        bytes,
        receive: Some(buffer),
        send: Some(buffer),
        ..PLAIN
    };
    match name {
        "plain" => all(server, PLAIN, 2 * times, 1).await,
        "many" => all(server, PLAIN, 4 * times, 8).await,
        "small" => all(server, buffers(WHOLE / 10, 4_096), 8 * times, 8).await,
        "large" => all(server, buffers(WHOLE, 4 << 20), 2 * times, 2).await,
        "slow" => {
            let ask = Ask {
                rest: ms(2),
                ..some
            };
            all(server, ask, 8 * times, 8).await
        }
        "pause" => {
            let ask = Ask {
                pause: ms(2_000),
                ..some
            };
            all(server, ask, 8 * times, 8).await
        }
        "short-queue" => {
            let before = unqueued("tun0")?;
            ip(&["link", "set", "tun0", "txqueuelen", "3"])?;
            let ended = all(server, some, 8 * times, 4).await;
            ip(&["link", "set", "tun0", "txqueuelen", "500"])?;
            if unqueued("tun0")? == before {
                return Err("the short queue was never full, so the case asked nothing".into());
            }
            ended
        }
        "lost-in-the-tunnel" => losing("tun0", all(server, some, 8 * times, 8)).await,
        "lost-beneath" => losing("lo", all(server, some, 8 * times, 8)).await,
        "pause-and-lost" => {
            let ask = Ask {
                pause: ms(1_000),
                ..some
            };
            losing("tun0", all(server, ask, 8 * times, 8)).await
        }
        other => Err(format!("no case {other}").into()),
    }
}

#[test]
#[ignore = "needs an unprivileged network namespace; scripts/check.sh rust runs it"]
fn a_download_never_stands_still() -> Outcome {
    lab(
        "standstill::a_download_never_stands_still",
        &Limits::default(),
        |_engine| async move {
            let server = sender().await?;
            let times = number("STILL_TIMES", 1);
            let cases = std::env::var("STILL_CASES").unwrap_or_else(|_| CASES.to_owned());
            let mut failed = Vec::new();
            for name in cases.split_whitespace() {
                let begun = Instant::now();
                let ended = case(server, name, times).await?;
                eprintln!("{}", said(name, &ended, begun));
                if ended.iter().any(|one| *one != Ended::Whole) {
                    failed.push(name.to_owned());
                }
            }
            assert!(failed.is_empty(), "not whole: {failed:?}");
            Ok(())
        },
    )
}

/// One line on a case.
fn said(name: &str, ended: &[Ended], begun: Instant) -> String {
    let whole = ended.iter().filter(|one| **one == Ended::Whole).count();
    let others: Vec<_> = ended.iter().filter(|one| **one != Ended::Whole).collect();
    format!(
        "case {name}: {whole} of {} whole in {:.1} s; the others {others:?}",
        ended.len(),
        begun.elapsed().as_secs_f64()
    )
}

/// An app that only reads, whose connection breaks off, reads a reset, though what resets the engine's end says nothing to
/// the app ("reset"), or the reset of the engine's own socket is lost on its way ("lost"); and though what the app last
/// acknowledged was lost too (`unheard`), so that the engine does not know what it expects. It hung before for as long as its
/// patience lasted, since it sends nothing that would be answered.
async fn a_reader_is_told(engine: &Arc<Engine>, how: &str, unheard: bool) -> Outcome {
    let (server, mut handed) = handing_server(SERVER_IP).await?;
    let (mut app, mut server_end) = both_ends(true, (server, &mut handed), b"before").await?;
    let resets = engine.counters()[RESETS];
    if unheard {
        change_lab(&["--apps-end", "lost"], Stdio::null())?;
        server_end.write_all(b"unheard").await?;
        let mut heard = [0u8; 7];
        within("bytes on the way", app.read_exact(&mut heard)).await?;
    }
    change_lab(&["--engines-end", how], Stdio::null())?;
    if unheard {
        change_lab(&["--apps-end", "pass"], Stdio::null())?;
    }
    if how == "reset" {
        // Where the app's acknowledgement was lost, the kernel sent its bytes again and met the reset by itself, a fifth of a second
        // after them: then the server's end is gone before this.
        let written = server_end.write_all(b"never comes").await;
        assert!(written.is_ok() || unheard, "{written:?}");
    } else {
        socket2::SockRef::from(&server_end).set_linger(Some(Duration::ZERO))?;
        drop(server_end);
    }
    let (_, end) = read_to_end_or_error(&mut app).await?;
    assert_eq!(end, Some(io::ErrorKind::ConnectionReset), "the app's end");
    assert_eq!(engine.counters()[RESETS], resets + 1);
    assert!(!connected_to(server), "a connection to the server is open");
    Ok(())
}

#[test]
#[ignore = "needs an unprivileged network namespace; scripts/check.sh rust runs it"]
fn an_app_that_only_reads_is_told_that_the_engines_end_was_reset() -> Outcome {
    lab(
        "standstill::an_app_that_only_reads_is_told_that_the_engines_end_was_reset",
        &Limits::default(),
        |engine| async move { a_reader_is_told(&engine, "reset", false).await },
    )
}

#[test]
#[ignore = "needs an unprivileged network namespace; scripts/check.sh rust runs it"]
fn an_app_that_only_reads_is_told_though_the_reset_was_lost() -> Outcome {
    lab(
        "standstill::an_app_that_only_reads_is_told_though_the_reset_was_lost",
        &Limits::default(),
        |engine| async move { a_reader_is_told(&engine, "lost", false).await },
    )
}

#[test]
#[ignore = "needs an unprivileged network namespace; scripts/check.sh rust runs it"]
fn an_app_that_only_reads_is_told_though_what_it_acknowledged_was_lost() -> Outcome {
    lab(
        "standstill::an_app_that_only_reads_is_told_though_what_it_acknowledged_was_lost",
        &Limits::default(),
        |engine| async move { a_reader_is_told(&engine, "reset", true).await },
    )
}

/// An app's connection to `to`, given up after `patience`, as `nc -w` gives it up.
async fn connect_for(to: SocketAddr, patience: Duration) -> io::Result<Option<TcpStream>> {
    let socket = TcpSocket::new_v4()?;
    socket.bind(SocketAddr::from((Addresses::COMMON.tun4, 0)))?;
    timeout(patience, socket.connect(to))
        .await
        .map_or(Ok(None), |connected| connected.map(Some))
}

/// The engine's SYNs lost beneath for two seconds: the one after three seconds opens the connection, in the moment in which the
/// app repeats its own for the second time; and the app has it at once. Twenty times side by side, since the two meet.
#[test]
#[ignore = "needs an unprivileged network namespace; scripts/check.sh rust runs it"]
fn a_connection_that_opens_as_the_app_repeats_its_syn_reaches_the_app() -> Outcome {
    lab(
        "standstill::a_connection_that_opens_as_the_app_repeats_its_syn_reaches_the_app",
        &Limits::default(),
        |_engine| async move {
            let (server, _) = echoing_server(IpAddr::V4(OTHER)).await?;
            change_lab(&["--syns-beneath", "lost"], Stdio::null())?;
            let begun = Instant::now();
            let local = tokio::task::LocalSet::new();
            let apps: Vec<_> = (0..20)
                .map(|_| {
                    local.spawn_local(async move {
                        let connected = connect_for(server, STEP).await;
                        (connected, begun.elapsed())
                    })
                })
                .collect();
            local.spawn_local(async {
                tokio::time::sleep(Duration::from_secs(2)).await;
                change_lab(&["--syns-beneath", "pass"], Stdio::null()).map_err(|e| e.to_string())
            });
            local.await;
            for app in apps {
                let (connected, after) = app.await?;
                let mut app = connected?.ok_or("no connection within 5 s")?;
                assert!(
                    (Duration::from_millis(2_500)..Duration::from_secs(4)).contains(&after),
                    "opened after {after:?}"
                );
                assert_eq!(exchange(&mut app, b"ping").await?, b"ping");
            }
            Ok(())
        },
    )
}

/// What the engine shows of a connection that opened beneath only after its app had given it up: opened, without a byte, and
/// five segments of it read from the tunnel, which are the app's three SYNs, the listener's answer to the first, and the reset of
/// the app's kernel, which has no such socket any more.
#[test]
#[ignore = "needs an unprivileged network namespace; scripts/check.sh rust runs it"]
fn a_connection_that_opens_after_its_app_gave_up_has_five_segments() -> Outcome {
    lab(
        "standstill::a_connection_that_opens_after_its_app_gave_up_has_five_segments",
        &Limits::default(),
        |engine| async move {
            const SKIPPED: usize = 8;
            let (server, _) = echoing_server(IpAddr::V4(OTHER)).await?;
            let before = engine.counters();
            change_lab(&["--syns-beneath", "lost"], Stdio::null())?;
            let given_up = connect_for(server, STEP).await?;
            assert!(given_up.is_none(), "connected");
            assert_eq!(engine.counters()[TCP_FLOWS], before[TCP_FLOWS]);
            change_lab(&["--syns-beneath", "pass"], Stdio::null())?;
            counted(&engine, TCP_FLOWS, before[TCP_FLOWS] + 1).await?;
            tokio::time::sleep(Duration::from_millis(200)).await;
            let after = engine.counters();
            let of = |index: usize| after[index] - before[index];
            assert_eq!(of(PACKETS_IN) - of(SKIPPED), 5, "{after:?}");
            assert_eq!((of(2), of(3)), (0, 0), "bytes up and down");
            assert!(!connected_to(server), "a connection to the server is open");
            Ok(())
        },
    )
}

/// `rounds` downloads, each with the tunnel set up again in its middle; with `gap`, as `--move-apart` does.
async fn across(
    engine: &Arc<Engine>,
    rounds: u64,
    gap: Option<u64>,
) -> Result<Vec<Ended>, Box<dyn std::error::Error>> {
    let server = sender().await?;
    let begun = Instant::now();
    let mut ended = Vec::new();
    let mut from = "tun0".to_owned();
    for round in 0..rounds {
        let (told, half) = oneshot::channel();
        let to = format!("tun{}", round + 2);
        let swapping = async {
            half.await?;
            again(engine, &from, &to, gap).await
        };
        let (one, swapped) = tokio::join!(download(server, PLAIN, Some(told)), swapping);
        swapped?;
        ended.push(one?);
        from = to;
    }
    eprintln!(
        "{}",
        said(&format!("again, a gap of {gap:?} ms"), &ended, begun)
    );
    Ok(ended)
}

/// A tunnel set up again whose routes are there all along breaks no download off.
#[test]
#[ignore = "needs an unprivileged network namespace; scripts/check.sh rust runs it"]
fn a_download_goes_on_across_a_tunnel_set_up_again() -> Outcome {
    lab(
        "standstill::a_download_goes_on_across_a_tunnel_set_up_again",
        &Limits::default(),
        |engine| async move {
            let ended = across(&engine, 3 * number("STILL_TIMES", 1), None).await?;
            assert!(ended.iter().all(|one| *one == Ended::Whole), "{ended:?}");
            Ok(())
        },
    )
}

/// With Android's gap, in which what is sent from the tunnel's address leaves beneath and is reset there, a download goes on
/// or breaks off, and its app is told: none stands still.
#[test]
#[ignore = "needs an unprivileged network namespace; scripts/check.sh rust runs it"]
fn a_download_across_androids_gap_goes_on_or_is_told() -> Outcome {
    lab(
        "standstill::a_download_across_androids_gap_goes_on_or_is_told",
        &Limits::default(),
        |engine| async move {
            change_lab(&["--beneath"], Stdio::null())?;
            let gap = number("STILL_GAP", 20);
            let ended = across(&engine, 4 * number("STILL_TIMES", 1), Some(gap)).await?;
            assert!(
                !ended.iter().any(|one| matches!(one, Ended::Still(_))),
                "{ended:?}"
            );
            Ok(())
        },
    )
}
