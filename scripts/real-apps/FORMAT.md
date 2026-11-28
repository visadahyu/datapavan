# The real-apps lab's formats (fixed before the build)

2026-11-28, by the coordinator, from `T-PLAN.md` and `audit-T-plan.md` (K-4); `flows.tsv` changed the same day by
`audit-PREREG-2b.md` P-4. Builder A (the engine, the JNI crate,
the network part's debug commands) produces these; builder B (`scripts/real-apps/`) reads them. A release build traces
nothing and answers no lab command: the trace's library code, `LabTrace` and `LabForce` are left out of it, while
`LabCommands`, `LogJson` and the dump's lab branches are in the release dex, inert there behind the run-time
`FLAG_DEBUGGABLE` check (the review's minor 7). A change goes through the coordinator. Builder B copies this file to
`scripts/real-apps/FORMAT.md` in the datapavan repository.

The app is Advanced's debug variant (`org.visadahyu.datapavan.advanced`); every command is an argument of
`adb shell dumpsys activity service org.visadahyu.datapavan.advanced/org.visadahyu.datapavan.network.NetworkVpnService`.
One lab command per call; its arguments are the words after it, to the end. Files are written under the app's
`noBackupFilesDir/lab/` and read by `adb exec-out run-as org.visadahyu.datapavan.advanced cat no_backup/lab/NAME` (run-as
starts in the app's data folder; `FORMAT-builder-a.md`), then removed by `run-as … rm`.

**No dump waits** (the review's R9). dumpsys cuts `dumpsys activity service`'s dump after 5 s: ActivityManager reads the
app's answer through a `TransferPipe`, whose default timeout that is (the review's reading of AOSP's
`ActiveServices.dumpService`; no AOSP source was at hand offline to confirm it, so the shortest bound it names is
assumed). So every lab command that takes time (a drain's file, an export, a blocking change) answers `…-started N` at
once and runs as a job on a worker of the app's, one worker per kind, its jobs in the order they came; a poll command
then says `…-running N` while it runs, its result lines once it is done (the same at every poll), and `…-lost N` where
this process knows no job N (it started again since; the last 64 jobs of each kind are remembered). The runner polls
about every second, and counts a job lost after 60 s (drains), 180 s (exports) or 40 s (blocking).

**As built** (builder A, 2026-11-28): `scripts/real-apps/FORMAT-builder-a.md` in the datapavan repository states
the exact `run-as` path, the log's integer codes, and five additions that win over this file: the JNI entry takes a
capacity; every lab file is written as `NAME.part` and renamed when whole (so a file whose job is not done is absent,
not incomplete); the extra lines `lab-usage`, `lab-trace drain-failed`, `log-json-failed N`, `blocking-waiting` and
`blocking-failed`; start's capacity from 1 to 1,048,576 and `log-json`'s window at most 31 days; and a TCP down record
carries its read time, so records are not in time order and readers join a session's files, then sort them. Where
that note and section 2 below differ on the lab's jobs (started, polled; the review's R9), section 2 is the newer.

## 1. The burst trace file, `trace-<n>.bin` (little-endian)
**Header, 32 bytes:**

| offset | type | field |
|---|---|---|
| 0 | 4 bytes | magic `DPLT` |
| 4 | u16 | version, 1 |
| 6 | u16 | flags: bit 0 the trace was still on after this drain |
| 8 | u64 | wall-clock ms at the trace's start (`CLOCK_REALTIME`) |
| 16 | u64 | `CLOCK_BOOTTIME` ms at the trace's start |
| 24 | u32 | events dropped since the previous drain (ring full) |
| 28 | u32 | events in this file |

**Record, 20 bytes each:**

| offset | type | field |
|---|---|---|
| 0 | u32 | ms since the trace's start, `CLOCK_BOOTTIME` (sleep included), read in the hook |
| 4 | u64 | the flow's id (`Flow::id`, as the log's `flow` field) |
| 12 | u32 | the UID, `0xFFFFFFFF` for none |
| 16 | u32 | bit 31 direction (0 = up, sent by the app; 1 = down, received by the app); bit 30 held (bytes the blocking gate held and released); bits 0 to 29 the bytes (saturating) |

**The epoch marker:** a record with flow `0xFFFFFFFFFFFFFFFF`, UID `0xFFFFFFFF`, direction 0, held 0, and the bytes
field the new epoch, written at each fresh engine start (where flow ids restart at 0). The epoch is 0 for the engine
running when the trace started and counts fresh starts after it. An engine swap (flow ids continue) writes none.
Offline joins use (epoch, flow id) and the segment's span.

**Merging:** a call merges into the ring's newest event only when it has the same flow, direction and held bit and
comes within 1,000 µs of that event's first call; the event's time is its first call's.

**Bytes and timing points, per path:**
- direct TCP: stream bytes; down stamped at the upstream read, before the write to the app; up when written
  upstream;
- TCP through a WireGuard tunnel: payload per packet, retransmissions included, at the count in `Later::run`;
- UDP: datagram payload, at the count;
- held bytes (the blocking gate, up to 1 s): stamped at their release, with the held bit.

**Not traced:** lookups to the tunnel's own DNS, the flows of lookups carrying Android's resolver, ICMP echoes, flows
that never opened, wire-only counts.

## 2. The commands and their lines
Words in capitals are values; `|` separates alternatives; `…` repeats.

**The trace:**
- `lab-trace start [CAPACITY]` → `lab-trace started CAPACITY` (default 262144; the ring is cleared; the epoch is 0)
- `lab-trace stop` → `lab-trace stopped`
- `lab-trace drain` → takes the ring's events at once and prints `lab-trace drain-started N EVENTS DROPPED`, while
  `trace-N.bin` is written on the app's trace worker; `lab-trace drain-failed` where the events cannot be filed at all
  (they are lost)
- `lab-trace poll N` → `lab-trace drained N EVENTS DROPPED` once `trace-N.bin` is written, `lab-trace drain-failed N`
  if it could not be (its events are lost), `lab-trace drain-running N` before, `lab-trace drain-lost N` for no such
  drain
- `lab-trace status` → `lab-trace on|off FILL CAPACITY EPOCH`
- any of them on a library without the feature → `lab-trace absent`

**The log:**
- `log-json FROM_MS TO_MS` (wall-clock ms) → `log-json-started N` at once (`log-json-failed 0` where the lab's folder
  cannot be made); on the app's log worker it flushes the log as `log-flush` does, then writes every record whose span
  overlaps the window, across the local days it touches, to `log-N.jsonl`.
- `log-json-poll N` → once done, one `log-json-locked DAY` (days since 1970) per day whose key was not open, then
  `log-json N COUNT`, or `log-json-failed N` if the file could not be written; `log-json-running N` before;
  `log-json-lost N` for no such export. (`log-json-waiting N` is gone.)
- Each line of `log-N.jsonl` is one JSON object, keys in this order:
  - a segment: `"kind":"segment"`, then every property of `LogRecord.Segment` by its Kotlin name (`flow`, `uid` or
    null, `start`, `end`, `up`, `down`, `wireUp`, `wireDown`, `protocol`, `outcome`, `namedBy`, `ech`, `dns`,
    `continues`, `cameIn`, `address` as text, `port`, `asn`, `network`, `name`, `resolver`, `dnsName`, `state`,
    `via`, `tunnel`, `proxy`, `blockedSdk`), then `"blocked"` (the derived boolean); `proxy` is null or an object
    of every property of `LogRecord.Proxy` by its Kotlin name;
  - lookups: `"kind":"lookups"`, `uid` or null, `start`, `end`, `count`, `wireUp`, `wireDown`, `state`.
  The integer codes are the log's own (`LogRecord`'s constants); builder A lists them in the public copy.

**Blocking** (each answers `blocking-started N` at once; its job, on the app's blocking worker, applies as the "Now"
screen does and waits at most 10 s for the handover; `blocking-poll N` then gives, once it is done, the job's lines
below, then `blocking-done N`, then the dump's `blocking …`, `blocking-allowed …` and `blocking-allowed-entry …` lines;
`blocking-running N` before; `blocking-lost N` for no such job):
- `blocking-switch on|off` → tracker blocking on or off, handed over with `full = true`, as `blocking-set` does (which
  stays for the other checks, and waits in the dump)
- `blocking-allow-app PACKAGE` (the app's hour) and `blocking-block-app PACKAGE` (its undo)
- `blocking-allow-entries PACKAGE HOST…` and `blocking-block-entries PACKAGE HOST…`; a host the table does not hold
  → `blocking-refused HOST`
- `blocking-force HOST…` → applies with `full = true`; `blocking-refused HOST` per host not in the table;
  `blocking-force-failed` unless the handover gave the engine a new reading (the handover catches what it throws and
  keeps the old one), with counts (a refused table has none), every forced row `block` in it, and the block count
  risen by the rows newly forced that were not `block` before (the review's minor 5)
- `blocking-force-clear` → `blocking-forced-cleared`
- any of them: `blocking-waiting` (the handover outlasted 10 s) or `blocking-failed`, as `blocking-set` prints them
- the dump prints `blocking-forced HOST` for each forced host in every run of the blocking lines

**The lab's state:**
- `lab-state` → `lab-state trace on|off|absent`, `lab-state exempt yes|no` (Datapavan exempt from battery
  optimisation), `lab-state left-out PACKAGE…|-` (apps left out of the tunnel), `lab-state epoch EPOCH|-`
- Everything else the runner needs is read from the dump's existing lines (`running`, `private-dns`, `dns-…`,
  `find-tool`, `activity-late`).

## 3. The runner's folders
- **Raw** (`--raw DIR`, default the strategy repository's `research/2026-11-a40-real-apps/raw/`, ignored there):
  `DIR/SESSION/` with `meta.json` (type, arm, package, version code, relative times, the build's commit, the Python
  version, every drain asked for with what drains.tsv keeps, the spans no whole export covered, the trips and the
  tripwire's runs), `trace-K.bin` (K, five digits, the drain's place in the session: a drain whose file was pulled
  late keeps its place), `log-*.jsonl`, `screen.tsv` (relative ms, display state, sampled every 10 s and at every mark
  and drain), `marks.tsv`, `power-start.txt`, `power-end.txt`, `batterystats.txt`, `logcat-fa.txt`, APKs and scans.
  SESSION is `DATE-TYPE-ARM-PACKAGE-N`. Scans are `DIR/scans/DATE-PACKAGE-VERSIONCODE/scan.json`; a session launches
  only an app with a scan of the version code installed now (the review's R2). At a session's end the runner pulls
  every file left in the app's lab folder (a late drain's file, a late export) and removes the folder, `.part` files
  included.
- **Kept** (`DIR/keep/SESSION/`, until the maintainer accepts 2b's thresholds): the traces with both start fields of
  the header zeroed, `flows.tsv` (epoch, flow, package, protocol, port, registrable domain or `-`, the `/24` or
  `/48` prefix and the ASN of every flow, named or not (audit-PREREG-2b P-4), via, blocked, start and end relative to
  the trace's start, a TCP flow's end being 30 s after its relay ended, when the engine writes its last segment
  after the close linger; a flow the engine names by DNS alone (UDP without QUIC) carries the app's latest lookup of
  its address when it opened, so two names on one address can share a name; the package is `shared:UID` for a UID several packages share, which is not a subject and has no
  rows in `features.tsv`), `screen.tsv`, `features.tsv` (the session's own apps only, streamed; a window where the app
  had nothing has no row), and, so that the windows can be rebuilt, empty ones included (the review's R10):
  - `drains.tsv`, a header line and one line per drain asked for, in order: `t_ms` (relative ms, `-` if unknown),
    `file` (the kept trace's name, `-` if none was pulled), `events`, `dropped` (the header's: counts dropped, an upper
    bound on the events lost), `on` (the header's flag bit 0; `-` if unknown), `lost` (1 when the drain answered
    nothing, failed, or its file was not pulled at its poll), `status_epoch` (`lab-trace status`'s epoch read just
    before the drain), `epoch_lost` (1 when that epoch was above every marker the files had: a marker the ring
    dropped; the epoch is then taken from the status for the files after it), `clock_step_ms` (the phone's wall clock
    minus its boot clock at the drain, against the trace's start: a step over 1 s, or 2 s where the phone's `date` has
    whole seconds only, is noted);
  - `session.tsv`, `KEY<TAB>VALUE` lines: `type`, `arm`, `end_ms` (the session's end), `span_end_ms` (the traced span's
    end), `step_ms` (10000), `windows_5`, `windows_15`, `windows_60` (the windows of each length, empty ones
    included), `lossy_ms` (every lossy span as `A-B`, comma-separated, `-` for none: drains with drops, lost drains,
    drains whose epoch marker was dropped, and spans no whole export covered), `python`, `psl_sha256`, `asn_sha256`
    (the pinned tables, the ASN's as read in the lab APK);
  - `others.json`: for every other package with flows (Play services and the like), its coupling and fan-out maxima
    only, as the record's `features` reads them.
  Held-out apps' features (PREREG-2b 7a) are written here only.
- **The private record** (`--record DIR`, default `research/2026-11-a40-real-apps/record/`): one JSON per session,
  named `PACKAGE/VERSIONCODE/DATE-TYPE-ARM-N.json`, with no account name, no content and no time finer than the date
  and type.
- **The lane-2 queue** (`--lane2-queue FILE`, default `lane-2/queue/real-apps.tsv`): `date, package, version code,
  sdk ids`, tab-separated, one line per package; the ids of every SDK matched joined by commas, `gate-unreadable` for an
  APK whose manifest aapt2 could not dump (the review's R12), `tripwire-coupling` or `tripwire-fanout` for a trip. The
  runner never installs, scans or launches a package the queue lists.
- **The lab phones** (`~/.config/datapavan/lab-phones`, outside every repository): `SERIAL MODEL` a line.

## 4. What the runner leaves as it is
- **Every export flushes the log** (`log-flush`), which cuts every live flow's segment and records the seconds not yet
  told as not told: a lab session's app `state` fields are poorer than in normal use (the review's minor 13).
- **The call check** (`device.py`'s `call_reading`, `adb-ui.sh`'s `call_idle`, one rule): every `mCallState` 0,
  `media.audio_policy`'s `Phone state: AUDIO_MODE_NORMAL`, and `dumpsys audio`'s `Audio mode:` section with its actual
  (and any requested) mode `MODE_NORMAL`, or, as the A40's Android 11 prints instead, `mModeOwnerPid: 0`; anything else
  fails closed. One adb call reads the three, in at most 2 s, and the input follows within 1 s; `lab.py probe-call`
  prints what each source said and how long it took (audit-T-plan K-3).
