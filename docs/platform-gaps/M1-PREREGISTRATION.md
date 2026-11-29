# M1's runs, registered before they run (2026-11-29)

This page fixes, before the first run of M1, what the runs are expected to show, which runs and trials count,
when two runs agree, what stops a run as a possible new finding, how quiet the computer must be, and how every
attempt is recorded. It is committed together with the tools that apply these rules (`lab/run.sh`,
`lab/promote.sh`, `lab/gaps-tools`), and no M1 run is made before that commit. A rule changed after the first M1
run is changed here with its date and its reason, and the runs made before the change are named; nothing here is
changed to fit a result.

M1 is the first step of the lab's measuring of Android's platform gaps ([ADR 0048](../decisions/0048-lab-probe-of-android-gaps.md)):
the shared DNS cache as a part of `carried-by-system`, why G5's own-history control did not open on Android 10 and
11, the dashboard's groups before and after the fixture's reads, two runs of every row on one build of Datapavan
Advanced, and the signed snapshot that the report cites.

## What runs

- **Images:** the seven of the [README](README.md): Android 10 (API 29), 11 (30), 12 (31), 14 (34), 15 (35), 16 (36)
  and 17 (37). An image that is not installed has no M1 row: installing one is the maintainer's word.
- **The VPN under test:** one debug build of Datapavan Advanced for every M1 run, made by `lab/build-advanced.sh`,
  which records its commit and whether it was dirty. Every run records the APK's SHA-256 (`network_apk_sha256`)
  and that record (`network_built_from`). A run on another build is not an M1 run of this registration.
- **Two runs of every row:** each behaviour on each image is run twice, each on a fresh emulator (two boots), on
  the same build. The second run fills the row's `repeated` column (below). `replicated` stays for runs made outside
  the project.
- **The runs of 2026-11-14** were made on a build of Advanced before W8, whose APK's hash no run recorded, on a
  computer whose one-minute load was 4.9 to 15.7. They stay published under `runs/` as earlier runs. They are not
  compared with M1's runs and never count as agreement: the observer changed (W8 among some 80 commits to the
  engine's UDP, TCP and owner code since).
- **Where a run writes:** under `build/gaps-out/` (ignored by git), never into `runs/`. A run reaches `runs/` only
  through `lab/promote.sh`, after its checks (below).
- **What is never run:** `push` (it needs a Firebase project, an account: the maintainer's word). `tab` is run, and
  its row says `not run` again if the browser shows its first-run screen, whose terms the run accepts for no one.

### The commands

One-trial runs, without the lab's server, three at a time, each pinned to threads of its own:

```
lab/run.sh proc-net 29 --cores 12-15
lab/run.sh proc-net 30 --cores 16-19
lab/run.sh proc-net 35 --cores 20-23
```

`vpn-seen`, `appops-closed`, `proc-net` and `loopback` the same way. `webview` and `carried-by-system --parts
download,tab` use the lab server's fixed ports: one of them at a time. `indicators` runs alone: a toast missed
under load would read as a result.

Timing runs, alone on the computer, under the quiet gate, one at a time:

```
lab/run.sh short-lived 29
lab/run.sh carried-by-system 29 --parts resolver
lab/run.sh carried-by-system 29 --parts cache
```

The coordinator pauses the other lanes' builds and the A40 lab's sessions during the timing runs; the A40 lab's
timed sessions and M1's timing runs never run at the same time.

## The expected rows

These are predictions, written before the runs; a row says what was measured, never what was predicted.

**After M1, 112 rows:** the 98 of today and 14 new ones, `resolver-cache-answer` and `resolver-cache-nxdomain` on
each of the seven images. 49 are one-trial rows, 49 timing rows and 14 `not run` (`push` on seven images, and `tab`
while Chrome shows its first-run screen). Each of the 98 rows that runs gets `repeated` from its second M1 run.

| Rows | Prediction |
|---|---|
| `vpn-seen`, `proc-net`, `download` on 10 to 17 | `held`, with the same facts as on 2026-11-14 |
| `loopback` on 10 to 17 | `held`; on 17 the probe and its peer hold `ACCESS_LOCAL_NETWORK` declared and not granted; before 17 the permission does not exist |
| `webview` on 10 to 17 | `held`; the row now names the WebView provider and its version |
| `appops-closed` on 12 to 17 | `held`, the own history opening |
| `appops-closed` on 11 | the own history does not open; the instrumented call (adb) opens every app's history with the fixture present, which meets the control: `held` (hypothesis: on 11 a caller that is neither the system, an instrumented one nor the permission controller gets an empty answer before any permission check) |
| `appops-closed` on 10 | the own history does not open; the instrumented call is answered as `history-granted` is, empty (hypothesis: on 10 the permission is checked first and no caller is excepted); the decision table below reads it, so the row may stay `in part` with the reason |
| An app instrumenting itself without adb | not predicted: recorded on each version, and read against `ActivityManagerService.startInstrumentation` at the version's tag |
| `indicators` on 12 to 17 | `held`; Contacts, Call logs, SMS, Photos (Files and media on 12) and Microphone each count one more app after the fixture's reads than before; whether each group's page names "Gaps fixture (lab)" is not predicted |
| `indicators` on 10 and 11 | `held`; no dashboard, so no groups |
| `short-lived` on 10 to 17 | `held` for UDP and TCP, with rates near those of 2026-11-14; on a quiet computer TCP's rate may differ, which is why it is run again |
| `resolver-off`, `resolver-opportunistic` on 11 to 17 | `measured`, the lookups under the probe's UID, **counts only, no rate**: since W8, Advanced answers these lookups by encrypted ways, so the capture no longer holds their names, which were each trial's witness (see the validity rules) |
| `resolver-off`, `resolver-opportunistic` on 10 | `measured`, 0 of the trials under the probe's UID (they leave as UID 1051), rate 0 |
| `resolver-hostname` on 10 to 17 | `held`, 0 under the probe's UID |
| `resolver-cache-answer`, `resolver-cache-nxdomain` on 11 to 17 | `measured`, the peer's lookup answered by the shared cache in nearly every valid trial (a rate near 1), and every peer lookup reaching Advanced when answers carry a time to live of 0. The spike of 2026-11-11 (one trial per case, twice, on 11, 15 and 17, before W8) gave this; it is a prediction here |
| `resolver-cache-answer`, `resolver-cache-nxdomain` on 10 | `measured`, counts only |

## Rules for every run

A run counts only when all of these hold; otherwise it is recorded in the ledger and run again:
- every adb command named the emulator's serial, and the device showed it was the run's emulator;
- Wi-Fi stayed off and mobile data up, so that the capture saw everything;
- the image's identity was read: package, revision, fingerprint, Google Play system update, resolver module;
- `network_apk_sha256` matches the M1 build's;
- a timing run ran alone (`alone yes`) and quiet (`quiet yes`, below);
- the run's purpose is `m1` (a `smoke` run tests the tools and is never promoted).

**Promotion** (`lab/promote.sh RUN`): the run's rows are made again from its raw output and must give no
pre-registered trigger; a timing run must say `quiet yes` and `alone yes`; the privacy check
(`scripts/check-lab-privacy.py`) passes on the run alone; then it is copied into `runs/` and the ledger says
`promoted`. Its rows reach `results.csv` by `GapsRows add` (a first M1 run) or `GapsRows repeat` (the second), each
a person's step after reading the rows (ADR 0048, decision 4).

## The trials and what is excluded

### The shared cache (`carried-by-system --parts cache`)

- **Two apps, two UIDs:** the probe and its peer, both inside Advanced's tunnel. Private DNS is off
  (`private_dns_mode off`, set and read back), so that every lookup goes to Advanced's DNS address.
- **Two kinds:** `answer`, names that resolve: example.com, example.net, example.org and their `www.` names
  (RFC 2606), name `i mod 6` in trial `i`; `nxdomain`, names that do not exist: `c<i>-<token>.cache.gaps.example`,
  where the token is the run's, made by the run, constrained to `[0-9a-z]{1,8}` under a fixed reserved suffix.
- **Two times to live, interleaved:** blocks of 6 trials alternate between the answers as Advanced gives them
  (`normal`) and answers rewritten to a time to live of 0 (`zero`, the debug build's `dns-uncached on`, checked
  against its echoed line). For `answer`, each block starts a new tunnel, which is a new network with an empty
  cache, and the probe and its peer are stopped, so that no app's own address cache answers; the block's network
  (`netId`) is recorded, and a block whose netId is the previous block's is excluded.
- **Trials:** each cell (kind and time to live) is tried 108 times, 18 blocks of 6, so that a rate can still rest
  on 100 valid trials when some are excluded. A rate needs at least 100 valid trials (ADR 0048, decision 2);
  a cell with fewer gives counts only.
- **One trial:** Advanced's state is read; the probe looks the name up and logs its answer and the milliseconds the
  lookup took; once that line is in the log, the run waits a grace of 1 second and reads Advanced's state again;
  then the peer looks the same name up, its line, the grace, and Advanced's state once more. Each read keeps the
  `counters` line, the `dns-answers` line, the resolver's way and the DNS flows to Advanced's DNS address. A
  window's flows are those whose protocol, app address and destination the read before did not list.
- **A trial is valid when:** the probe and the peer both logged their answer and its milliseconds; the probe's
  lookup left a DNS flow under the probe's UID in its window; the two answers agree (an address for `answer`, none
  for `nxdomain`); no DNS flow of either window has no owner (`-`); the counters `owner_unknown`, `udp_ambiguous`
  and `udp_late` did not change over the trial; and Advanced's `dns-answers` gave no `network` or `failed` answer
  over the trial (an answer from the network's resolver, or none, would put the trial's time to live outside
  the lab's reading).
- **The event:** in a valid trial, the peer's lookup left no DNS flow under the peer's UID in its window: Android's
  shared cache answered it.
- **The control:** in `zero` blocks every valid trial's peer lookup must reach Advanced. A cell whose `zero` control
  has fewer than 100 valid trials gives counts only, and the row is `in part`.
- **Android 10:** lookups there leave as UID 1051, which other apps' lookups share, so a window's flow under UID
  1051 stands for the app's own and cannot be told from another app's: the rows give counts only (`measured`, no
  rate).
- **Clusters:** the `answer` trials come in clusters of 6 on one network, and every trial of a run shares one
  boot; Wilson's interval treats the trials as independent, which they are not quite. The row says so; two runs,
  two boots, are reported apart.

### The resolver's part (`--parts resolver`)

As on 2026-11-14 (README, "Timing"), with one change: since W8 the capture no longer holds the names of the
probe's lookups, which Advanced now answers by encrypted ways, so a lookup's name in the capture is no longer the
witness that it left. For a run of M1's tools (its `run.txt` names its purpose), the event count is known only when
no DNS flow of the window is under the probe's UID (0 events); otherwise the row gives the flows' counts and no
rate. The names in the capture are still recorded, and never compared.

### `short-lived`

As on 2026-11-14: each trial's flow is found by its local port; a trial without a flow counts as a trial and is
named, as before.

### G5's control (`appops-closed`)

New steps, in this order, after the four of 2026-11-14: the probe's own history asked again 30 seconds later
(`own-later`); the probe instrumenting itself through `Context.startInstrumentation`, without adb, as installed
(`history-self-instrumented`); then, with `GET_APP_OPS_STATS` granted, the instrumented call over adb (`am
instrument`, without `--no-hidden-api-checks`, `history-instrumented`) and the probe instrumenting itself again
(`history-self-instrumented-granted`). Every step asks the same request: the last hour, every app, then the
probe's own UID. The ground truth is recorded in `observed.txt`: whether `dumpsys appops --history` (Android 11
and later) and plain `dumpsys appops` list the fixture's `RECORD_AUDIO`, each asked for the package alone, and the
history's parameters (`settings get global appop_history_parameters`). Android 17's history view lists only the
latest 100 records of all apps, so there the plain dump's own `History:` section (the last hour's microphone,
camera and location records) also counts, and the row says so.

The control is met when the probe's own history opens, or when the instrumented call opens every app's history
with the fixture present. The instrumented call is a control, reached only over adb: it is labelled so, and it
never counts towards `closed`. The row says which control was met. When neither was:

| dumpsys shows the fixture's op | The instrumented call | The reading in the row |
|---|---|---|
| yes (Android 10: plain dumpsys, which has no history view) | opens, the fixture present | control met: the call is right, and the own history is closed to the app on this version (the code at the tag is cited) |
| yes | opens, the fixture absent | not met: the request or the recording; run again after reading why |
| yes | empty | not met: a fault of the probe, or no instrumented route on this version; the code at the tag decides |
| yes | refused (`SecurityException`) | not met: the route is refused on this version; the code at the tag decides |
| no | opens, the fixture present | control met by the instrumented call; the row notes that the run's dumpsys reading missed the op |
| no | anything else | not met: the history was not recorded; fix the run (parameters, wait) and run again |

An app instrumenting itself without adb is recorded for each condition. If it opens every app's history with the
fixture present only with `GET_APP_OPS_STATS` granted, what needs adb is that grant, not the instrumentation, and
the row says so.

### G4's groups (`indicators`)

Before the fixture runs, after the seeding and the grants: the privacy dashboard's main page (where the
microphone is) and "See other permissions" are read, and each group's page is opened as a user would, by a tap,
and read: its labels and times. After the fixture: the list is read again until two reads in a row agree (at most
60 seconds), then each group's page again. Only Android's Settings and PermissionController screens are driven;
"show system" is left as Android sets it (off), and the run says so. The ground truth is `cmd appops get` for the
fixture (the times Android recorded) and the fixture's own read times in UTC.

A group is attributed to the fixture only when its page names "Gaps fixture (lab)" with a time at or after the
fixture's read, to the minute; a count that rose by one supports it and never stands alone. The 2026-11-14 runs
opened no group's page, so there is nothing of it to compare.

## When two runs agree (`repeated`)

`repeated` is filled by `GapsRows repeat`, which compares the new run's raw output with the row's run.

- **It is a repeat only when** both runs were made on the same build of Advanced (`network_apk_sha256`), on two
  boots (two runs), with the same image: fingerprint, revision, Google Play system update and resolver module.
  Otherwise the new run is a new row (the row key holds the image's identity), or the tool refuses.
- **One-trial rows agree** when they have the same `result` and the same platform facts, UIDs compared by package:
  - `vpn-seen`: for each phase, whether the own network is a VPN, whether a VPN is listed, whether a tun interface
    shows (not its addresses, which are Advanced's);
  - `appops-closed`: each step's answer word and whether the fixture was found; the own history; the watcher's
    callbacks by whom;
  - `proc-net`: each file's answer and error;
  - `loopback`: whether the payload was exchanged over each address, whether anything entered the tunnel or the
    capture, and the fixture's socket;
  - `indicators`: the reads, the chip, the toast, the notifications, and for each group whether its page names the
    fixture;
  - `download`, `tab` and `webview`: the owners' packages.
  
  Fields that depend on Advanced rather than on Android are not compared: the tunnel's addresses, what Advanced read
  of Private DNS, the names in the capture.
- **Timing rows are consistent** when they have the same `result` and Newcombe's hybrid score 95 % interval for the
  difference of the two rates contains 0, computed from the counts (events and valid trials), never from the
  rounded `ci95`. At 100 trials this test is weak: "consistent" says the runs do not contradict each other, not
  that they are equal. A timing row without a rate is consistent when it has the same result.
- **The column says** `runs/<run>: agrees`, `runs/<run>: disagrees (<fields>)`, `runs/<run>: consistent
  (<events>/<trials>, difference <low> to <high>)` or `runs/<run>: not consistent (...)`.

**What a disagreement does.** Every run is reported; none is dropped for its result.
- A one-trial row whose runs disagree, on the same image and the same build of Advanced, becomes a timing row, as
  decision 2 says ("any row whose first runs disagree"): its steps are run 100 times or more on one emulator, and the
  one-trial row is held out of the snapshot until then.
- A timing row whose two runs are not consistent gets a third run, alone and quiet. The row then lists all three;
  its result word stands only when all three give it, and is `in part` otherwise. It is held out of the snapshot
  until its third run.

## Possible new findings and the stop rule

A result that differs from its public source towards more exposure, or a behaviour that no public source states,
is a possible new finding (ADR 0048, decision 4, route 2). A result more closed than its source says is not a
weakness; but since the tools cannot tell the two apart, every trigger below stops the row, and the reading is
made privately. These triggers are checked by the tools on every M1 run:
- **Any row:** a result of `not held`.
- **The shared cache:** in an `answer` block, a valid-looking trial (logs, counters, owners and answers as the
  validity rules ask) whose probe lookup left no DNS flow at all, which would mean the cache outlived its network;
  in a `zero` block, a valid trial whose peer lookup did not reach Advanced (an answer of time to live 0 served from
  the cache); on Android 11 and later, a lookup's flow under the other lab app's UID, or a window with no flow of
  the app that asked but one of a UID of the system (an owner other than the app that asked). The variant of an
  app left out of the tunnel is not set up in M1, so it is no trigger.
- **G5:** any condition without adb's grant (as installed, with hidden APIs opened, or the probe instrumenting
  itself as installed) that opens every app's history with the fixture present; `startWatchingActive` reporting the
  fixture or any other app; the own history (`scope=own`) naming more than one UID. The instrumented call over adb,
  and the probe instrumenting itself with the grant, are the code's documented exception for an instrumented caller
  (route 1), never triggers.
- **G4:** a read of the fixture that `cmd appops get` does not record at all; a group's page that names, at or after
  the fixture's read, an app it did not name before, while it does not name the fixture (the read credited to
  another app).

**The stop rule.** The tools refuse to give the run's rows and say which trigger held. `lab/run.sh` then moves the
run's directory to `build/gaps-hold/` (ignored by git), and writes its ledger line there, not in the public
ledger. No row, commit or issue names it. The coordinator writes a brief in the strategy repository's private notes
and tells the maintainer (decision 4, route 2); the other parts of M1 go on. A held attempt enters the public
ledger, with its date, when the finding is published or moves to route 1.

## The quiet gate (timing runs)

- **Thresholds:** the one-minute load at most 2.0 before boot, and processes other than the run's own at most
  100 % of one thread (the sum of their CPU use over one second). The run's own are the emulator and its children,
  the script and everything it started (adb's calls, the lab's server, logcat), and the adb server.
- **Before boot:** two samples in a row, five seconds apart, within both thresholds. Otherwise the run samples again
  every 60 seconds, for at most 20 minutes, then refuses before it makes the run's directory (the ledger says
  `refused`).
- **Around every timing phase** (each step of `short-lived` and of the resolver, each block of the cache): a sample;
  if it is above 100 %, a second one five seconds later; two above in a row make the run `quiet no`. The run stops,
  exits with 1 and is run again.
- **`run.txt` records** `quiet_threshold load1<=2.0 other<=100%`, each sample as `quiet_<label> load=… other=…%`,
  and `quiet yes` or `quiet no`. `GapsRows` refuses a timing M1 run without `quiet yes`; the 2026-11-14 runs, which
  have no such line, are read as they were.
- A `smoke` run records the gate's samples and never stops on them.

## The ledger

Every attempt is recorded in [ledger.csv](ledger.csv), refusals and `quiet no` included, by `lab/run.sh` at its end and
by `lab/promote.sh`. One line per event, never edited afterwards:

| Column | What it holds |
|---|---|
| `when` | the event's time, UTC, `YYYY-MM-DDTHH:MM:SSZ` |
| `attempt` | the run's name, `<UTC time>-<behaviour>-api<api>[-<parts>]`, the same in every line of one attempt |
| `behaviour`, `api`, `parts` | what was run (`-` where a behaviour has no parts) |
| `purpose` | `m1`, `third` (a third run of a timing row), or `smoke` (a test of the tools, never promoted) |
| `network_apk_sha256` | the build of Advanced, or `-` |
| `event` | `refused` (before the run's directory: the machine's rule, the quiet gate, a port in use), `failed` (a step failed), `quiet-no`, `done` (raw output and rows under `build/gaps-out/`), `promoted` (copied into `runs/`), `not-promoted` (its checks failed) |
| `detail` | a short reason: the stage that failed, the gate's sample, or the check that refused |

## What M1 cannot claim

- **A repeat, not a replication:** the second run uses the same computer, scripts and team. `replicated` is for an
  outside lab's run.
- **Trials within one boot are not independent:** reporting each boot's run apart is a partial answer; a per-boot
  interval would be the better one.
- **Coverage:** x86_64 Google images only, no Android 13, and the observer is the project's own VPN.
