# The real-apps lab's formats: what the app side fixes

Builder A's part of the lab's public format note (the A40 real-apps lab's tooling plan, `FORMAT.md` beside this file
for the rest): where the app writes the lab's files, the integer codes of the `log-json` lines, and the few lines and
rules the app side adds to the format. The code is `core/net/src/engine/labtrace.rs`,
`core/network-jni/src/labtrace.rs`, and in `android/network` `LabCommands.kt`, `log/LogJson.kt`,
`NetworkVpnService.dump`'s debug branch, `src/debug/.../LabTrace.kt` and `src/debug/.../blocking/LabForce.kt`.

## The lab's build and its folder
- The lab's APK is Advanced's debug variant with the engine as it ships and the trace:
  `./gradlew --no-daemon -Pdatapavan.edition=advanced --project-cache-dir .gradle-advanced -Pdatapavan.rustRelease=true -Pdatapavan.labTrace=true :app:assembleDebug`.
  `-Pdatapavan.labTrace=true` fails a release variant's Rust task; any other build answers `lab-trace absent`.
- The folder is the app's `noBackupFilesDir/lab`: `/data/user/0/org.visadahyu.datapavan.advanced/no_backup/lab` for
  the phone's first user. `run-as` starts in the app's data folder, so the runner reads and removes a file by a
  relative path:
  - `adb exec-out run-as org.visadahyu.datapavan.advanced cat no_backup/lab/trace-1.bin`
  - `adb shell run-as org.visadahyu.datapavan.advanced rm no_backup/lab/trace-1.bin`
- A file appears there whole or not at all: it is written as `NAME.part` and renamed once complete. A `.part` file
  left by a process that died is never complete; the runner removes it. Each kind's number N is one more than any in
  the folder (its `.part` files included) and than the last this process gave, so a file not yet pulled is never
  overwritten, after a restart of the app either.

## The trace (section 1), as built
- A count merges into the newest event when it comes less than 1,000 µs after the event's first count, and not before
  it (999 µs merges, 1,000 µs does not), with the same flow, UID, direction and held bit. A drain ends the newest
  event: nothing merges across a drain.
- Records are in the order the engine counted them. A TCP down record carries the time of its read from upstream, so
  it can follow a record of another flow that is later, and a read stamped before a drain but counted after it lands
  in the next file with a time before the last records of the file before: join the session's files, then sort by
  time before reading gaps (a reader that sorts each file alone sees a false gap).
- The held bit marks bytes the blocking gate held and released. A TCP hello the gate read whole is released with the
  read that completed it, and that read shares the event and its bit though it was not held; UDP marks only the
  datagrams it held, and the datagram that released them is an event of its own, without the bit.
- No other wait has a bit. A UDP datagram that waits while its flow opens, or while Android is asked again whose its
  socket is, and a tunnelled flow's packets that wait the same way, are stamped when sent, after the wait: the first
  datagrams of every new UDP flow (QUIC Initials among them) reach the trace late by that wait, so their lag is read
  apart from the steady one.
- `lab-trace start CAPACITY` takes 1 to 1,048,576 events (24 bytes each in memory: 6 MiB at the default 262,144, 24
  MiB at the most). The buffer is allocated at the start; once full, counts are dropped and counted until the next
  drain, and the event before the first drop takes no more merges. The header's `dropped` counts the counts dropped,
  not events: counts that would have merged into one event are a drop each, so it bounds the events lost from above.
- An epoch's marker that finds the buffer full is counted as dropped; the epoch moves on all the same, and
  `lab-trace status` and `lab-state epoch` say it. The header has no epoch, so the files after such a drop hold no
  marker of that epoch: the runner reads `lab-trace status` at each drain and takes the epoch from it where its count
  of markers falls short.
- The header's start fields are read when the trace starts: the wall clock as `CLOCK_REALTIME`, and `CLOCK_BOOTTIME`,
  both in whole milliseconds. Record times are whole milliseconds after that boot time, truncated.

## Lines the app side adds
- `lab-usage COMMAND ARGUMENTS`: a lab command whose arguments are not its own, with what it takes; nothing is done.
  For example `lab-usage lab-trace start [CAPACITY 1-1048576]|stop|drain|status` and
  `lab-usage log-json FROM_MS TO_MS (at most 31 days)`.
- Since the review round (`FORMAT.md`, "No dump waits"), every lab command that takes time answers at once with a job
  number and is polled: `lab-trace drain` answers `drain-started N E D` or `drain-failed`, and `lab-trace poll N`
  answers `drained N E D`, `drain-failed N` (the trace was drained but its file could not be written; those events are
  lost), `drain-running N` or `drain-lost N`; `log-json` answers `log-json-started N`, and `log-json-poll N` gives the
  locked-day lines then `log-json N COUNT`, or `log-json-failed N` (the file could not be written), `-running N` or
  `-lost N`; `log-json-waiting` no longer exists. The lab's blocking commands answer `blocking-started N`, and
  `blocking-poll N` prints the job's lines, `blocking-waiting` or `blocking-failed` among them as `blocking-set`
  prints them, then `blocking-done N`, or `-running N`, `-lost N`.
- The words before a lab command are the dump's other commands, as before; the lab command takes every word after it.

## The `log-json` lines
- Records are taken from each local day the window touches (the phone's zone now), in the log's order within a day,
  and kept where `start <= TO_MS` and `end >= FROM_MS`.
- `address` is Java's `InetAddress.getHostAddress()`: dotted IPv4, and IPv6 in eight groups without `::`
  (`2001:db8:0:0:0:0:0:1`). Strings are JSON strings, with `"`, `\`, control characters, U+2028 and U+2029 escaped.
- `proxy`, where not null, holds every property of `LogRecord.Proxy` in its order (`kind`, `setting`, `password`,
  `outsideMaker`, `asked`, `askedPort`, `proxyName`, `organisation`, `cover`, `leftOut`, `trackers` as an array of
  εxodus ids, `local` as true, false or null, `unsure`, and `sureTrackers`, those of `trackers` that the app itself
  gave, empty for a record from before version 9), then its two derived ones: `declared` (read from the connection,
  kind 1 to 4) and `kept` (not `leftOut`).

### The integer codes (the log's own, `core/net/src/log.rs` and `LogRecord.kt`)
| field | codes |
|---|---|
| `protocol` | 6 TCP, 17 UDP |
| `outcome` | 0 opened (connected, or sent), 1 refused (a reset), 2 unreachable (no route or no answer in time), 3 failed (the engine could not make or protect a socket), 4 blocked (tracker blocking refused it) |
| `namedBy` | 0 a DNS answer the network part passed on, 1 the TLS hello's server name, 2 the QUIC Initial's server name, 3 the organisation of the address's network, 4 not named, 5 the destination the app asked its proxy for |
| `ech` | 0 no ECH or no hello read, 1 ECH offered (real or GREASE), 2 the hello's name is an ECH configuration's public name: the real name is hidden |
| `dns` | 0 not DNS (or the phone's own lookups through the network part's resolver), 1 plain DNS on port 53 to another server, 2 encrypted DNS (DoT or DoQ on 853, or DoH to a known resolver) |
| `via` | 0 directly, 1 through the user's tool, 2 through a WireGuard tunnel (its number in `tunnel`), 3 through the network beneath's own HTTP proxy; -1 a record from before version 4 |
| `network` | 0 no network known, 1 a company's own network, 2 hosting, 3 not listed; `asn` the AS number, 0 for none |
| `state` | one byte: 1 in use, 2 with its notification, 3 in the background; or why none: 0x10 (16) no usage access, 0x20 (32) Android gave no usage events (as before the first unlock), 0x30 (48) told too late, 0x40 (64) Android did not name the app, 0x50 (80) nothing told |
| `proxy.kind` | 1 SOCKS5, 2 SOCKS4, 3 HTTP `CONNECT`, 4 a plain request to an HTTP proxy (these four read from the connection); 5 Telegram's MTProto, 6 WhatsApp's, 7 Signal's (inferred) |
