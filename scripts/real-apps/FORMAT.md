# The real-apps lab's formats (fixed before the build)

2026-11-28, by the coordinator, from `T-PLAN.md` and `audit-T-plan.md` (K-4); `flows.tsv` changed the same day by
`audit-PREREG-2b.md` P-4. Builder A (the engine, the JNI crate,
the network part's debug commands) produces these; builder B (`scripts/real-apps/`) reads them. Nothing here is
in a release build. A change goes through the coordinator. Builder B copies this file to
`scripts/real-apps/FORMAT.md` in the datapavan repository.

The app is Advanced's debug variant (`org.visadahyu.datapavan.advanced`); every command is an argument of
`adb shell dumpsys activity service org.visadahyu.datapavan.advanced/org.visadahyu.datapavan.network.NetworkVpnService`.
One lab command per call; its arguments are the words after it, to the end. Files are written under the app's
`noBackupFilesDir/lab/` and read by `adb exec-out run-as org.visadahyu.datapavan.advanced cat files/../no_backup/lab/NAME`
(builder A states the exact path in `scripts/real-apps/FORMAT.md` once known), then removed by `run-as … rm`.

**As built** (builder A, 2026-11-28): `scripts/real-apps/FORMAT-builder-a.md` in the datapavan repository states
the exact `run-as` path, the log's integer codes, and five additions that win over this file: the JNI entry takes a
capacity; every lab file is written as `NAME.part` and renamed when whole (so after `log-json-waiting` the file is
absent, not incomplete); the extra lines `lab-usage`, `lab-trace drain-failed`, `log-json-failed N`,
`blocking-waiting` and `blocking-failed`; start's capacity from 1 to 1,048,576 and `log-json`'s window at most 31
days; and a TCP down record carries its read time, so records are not in time order and readers sort them.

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
- `lab-trace drain` → writes `trace-N.bin`, then `lab-trace drained N EVENTS DROPPED`
- `lab-trace status` → `lab-trace on|off FILL CAPACITY EPOCH`
- any of them on a library without the feature → `lab-trace absent`

**The log:**
- `log-json FROM_MS TO_MS` (wall-clock ms): flushes the log as `log-flush` does, then on a worker writes every record
  whose span overlaps the window, across the local days it touches, to `log-N.jsonl`, waiting at most 20 s; prints
  one `log-json-locked DAY` (days since 1970) per day whose key was not open, then `log-json N COUNT`, or
  `log-json-waiting N` if the wait ran out (the file is then incomplete and the runner retries).
- Each line of `log-N.jsonl` is one JSON object, keys in this order:
  - a segment: `"kind":"segment"`, then every property of `LogRecord.Segment` by its Kotlin name (`flow`, `uid` or
    null, `start`, `end`, `up`, `down`, `wireUp`, `wireDown`, `protocol`, `outcome`, `namedBy`, `ech`, `dns`,
    `continues`, `cameIn`, `address` as text, `port`, `asn`, `network`, `name`, `resolver`, `dnsName`, `state`,
    `via`, `tunnel`, `proxy`, `blockedSdk`), then `"blocked"` (the derived boolean); `proxy` is null or an object
    of every property of `LogRecord.Proxy` by its Kotlin name;
  - lookups: `"kind":"lookups"`, `uid` or null, `start`, `end`, `count`, `wireUp`, `wireDown`, `state`.
  The integer codes are the log's own (`LogRecord`'s constants); builder A lists them in the public copy.

**Blocking** (each applies as the "Now" screen does, then waits for the handover like `blocking-set`, then prints
the existing `blocking …`, `blocking-allowed …` and `blocking-allowed-entry …` lines):
- `blocking-allow-app PACKAGE` (the app's hour) and `blocking-block-app PACKAGE` (its undo)
- `blocking-allow-entries PACKAGE HOST…` and `blocking-block-entries PACKAGE HOST…`; a host the table does not hold
  → `blocking-refused HOST`
- `blocking-force HOST…` → applies with `full = true`; `blocking-forced HOST` per forced host, `blocking-refused HOST`
  per host not in the table, then the existing lines; `blocking-force-failed` when the engine's table counts come back
  empty (a refused table)
- `blocking-force-clear` → `blocking-forced-cleared`
- the dump prints `blocking-forced HOST` for each forced host in every run of the blocking lines

**The lab's state:**
- `lab-state` → `lab-state trace on|off|absent`, `lab-state exempt yes|no` (Datapavan exempt from battery
  optimisation), `lab-state left-out PACKAGE…|-` (apps left out of the tunnel), `lab-state epoch EPOCH|-`
- Everything else the runner needs is read from the dump's existing lines (`running`, `private-dns`, `dns-…`,
  `find-tool`, `activity-late`).

## 3. The runner's folders
- **Raw** (`--raw DIR`, default the strategy repository's `research/2026-11-a40-real-apps/raw/`, ignored there):
  `DIR/SESSION/` with `meta.json` (type, arm, package, version code, relative times, the build's commit), `trace-*.bin`,
  `log-*.jsonl`, `screen.tsv` (relative ms, display state, sampled every 10 s and at every mark and drain),
  `marks.tsv`, `power-start.txt`, `power-end.txt`, `batterystats.txt`, `logcat-fa.txt`, APKs and scans. SESSION is
  `DATE-TYPE-ARM-PACKAGE-N`.
- **Kept** (`DIR/keep/SESSION/`, until the maintainer accepts 2b's thresholds): the traces with both start fields of
  the header zeroed, `flows.tsv` (epoch, flow, package, protocol, port, registrable domain or `-`, the `/24` or
  `/48` prefix and the ASN of every flow, named or not (audit-PREREG-2b P-4), via, blocked, start and end relative to
  the trace's start), `screen.tsv`, `features.tsv`. Held-out apps' features (PREREG-2b 7a) are written here only.
- **The private record** (`--record DIR`, default `research/2026-11-a40-real-apps/record/`): one JSON per session,
  named `PACKAGE/VERSIONCODE/DATE-TYPE-ARM-N.json`, with no account name, no content and no time finer than the date
  and type.
- **The lane-2 queue** (`--lane2-queue FILE`, default `lane-2/queue/real-apps.tsv`): `date, package, version code,
  sdk id`, tab-separated.
- **The lab phones** (`~/.config/datapavan/lab-phones`, outside every repository): `SERIAL MODEL` a line.
