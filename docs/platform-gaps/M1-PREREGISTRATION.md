# M1's runs, registered before they run (2026-11-29)

This page fixes, before the first run of M1, what the runs are expected to show, which runs, boots and trials count,
how the boots of a row are weighed, what the reference observer does and cannot serve, when two runs, two boots or
two observers agree, what stops a run as a possible new finding, how quiet the computer must be, and how every
attempt is recorded. It is committed together with the tools that apply these rules (`lab/run.sh`,
`lab/promote.sh`, `lab/gaps-tools`), and no M1 run is made before that commit. A rule changed after the first M1
run is changed here with its date and its reason, and the runs made before the change are named; nothing here is
changed to fit a result.

M1 is the first step of the lab's measuring of Android's platform gaps ([ADR 0048](../decisions/0048-lab-probe-of-android-gaps.md)):
the shared DNS cache as a part of `carried-by-system`, why G5's own-history control did not open on Android 10 and
11, the dashboard's groups before and after the fixture's reads, several boots of every row on one build of
Datapavan Advanced, a second, independent observer of the flow rows, and the signed snapshot that the report cites.

**Changed before any run, 2026-11-29.** The maintainer's word on six S-tier additions (the plan's last section)
brought two of them into M1's build, and this page took them before any M1 run was made: several boots per row (5
boots of 20 trials for a timing row, at least 2 boots for a one-trial row, with an interval over boots beside
Wilson's), and a reference observer, a minimal VPN of the lab's own that shares no code with Advanced's engine,
alternating with Advanced by boot. The boots of one run replace the second run of every row that this page
registered first: `repeated` stays for a later run of a row. No run was made under the rules before the change.

## What runs

- **Images:** the seven of the [README](README.md): Android 10 (API 29), 11 (30), 12 (31), 14 (34), 15 (35), 16 (36)
  and 17 (37). An image that is not installed has no M1 row: installing one is the maintainer's word.
- **The VPN under test:** one debug build of Datapavan Advanced for every M1 run, made by `lab/build-advanced.sh`,
  which records its commit and whether it was dirty. Every run records the APK's SHA-256 (`network_apk_sha256`)
  and that record (`network_built_from`). A run on another build is not an M1 run of this registration.
- **Several boots of every row, in one run:** one command runs a row's boots one after the other, each on a fresh
  emulator, on the same build of Advanced and the same lab apps (built once for the run), and gives the row from
  them all ("Boots", below). A later run of the row, on the same build, fills its `repeated` column (below);
  `replicated` stays for runs made outside the project.
- **Two observers:** where the reference observer serves a behaviour ("The reference observer", below), the boots
  alternate between Advanced and it, Advanced first; elsewhere every boot is Advanced's, or has no VPN at all.
- **The runs of 2026-11-14** were made on a build of Advanced before W8, whose APK's hash no run recorded, on a
  computer whose one-minute load was 4.9 to 15.7. They stay published under `runs/` as earlier runs. They are not
  compared with M1's runs and never count as agreement: the observer changed (W8 among some 80 commits to the
  engine's UDP, TCP and owner code since).
- **Where a run writes:** under `build/gaps-out/` (ignored by git), never into `runs/`. A run reaches `runs/` only
  through `lab/promote.sh`, after its checks (below).
- **What is never run:** `push` (it needs a Firebase project, an account: the maintainer's word). `tab` is run, and
  its row says `not run` again if the browser shows its first-run screen, whose terms the run accepts for no one.

### The commands

Each command is one row's run, all its boots in turn. One-trial runs, without the lab's server, three at a time,
each pinned to threads of its own:

```
lab/run.sh proc-net 29 --cores 12-15
lab/run.sh proc-net 30 --cores 16-19
lab/run.sh proc-net 35 --cores 20-23
```

`vpn-seen`, `appops-closed`, `proc-net` and `loopback` the same way: 2 boots each, and `loopback` 4 (2 of each
observer). `webview` and `carried-by-system --parts download,tab` (2 boots, Advanced's) use the lab server's fixed
ports: one of them at a time. `indicators` runs alone: a toast missed under load would read as a result.

Timing runs, alone on the computer, under the quiet gate, one at a time, each of 10 boots of 20 trials (5 of each
observer, alternating, Advanced first):

```
lab/run.sh short-lived 29
lab/run.sh carried-by-system 29 --parts resolver
lab/run.sh carried-by-system 29 --parts cache
```

The resolver's and the cache's parts run apart from `download` and `tab`, which the reference observer does not
serve: a run whose parts it does not all serve has Advanced's boots only.

The coordinator pauses the other lanes' builds and the A40 lab's sessions during the timing runs; the A40 lab's
timed sessions and M1's timing runs never run at the same time.

## The expected rows

These are predictions, written before the runs; a row says what was measured, never what was predicted.

**After M1, 112 rows:** the 98 of today and 14 new ones, `resolver-cache-answer` and `resolver-cache-nxdomain` on
each of the seven images. 49 are one-trial rows, 49 timing rows and 14 `not run` (`push` on seven images, and `tab`
while Chrome shows its first-run screen). Each row that runs records its boots (`boots`); the timing rows give the
interval over boots (`ci95_boots`); the rows the reference observer serves (`short-lived`, `loopback`,
`resolver-off`, `resolver-opportunistic` and the two cache parts: 56 rows) compare the two observers
(`observers`), and the others say why they have Advanced's only.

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
| Boots of one observer, one-trial rows | agree: no row's boots disagree (a disagreement would make the row a timing row) |
| Timing rows' design effect over boots | near 1 (at most 2) for every rate near 0 or 1, where boots cannot differ much; not predicted for `short-lived`'s TCP on 12 and 14 (0.56 and 0.90 on 2026-11-14), where a boot's load may move the race |
| The reference observer, `loopback` | `held`, the observers agree: loopback reaches no tunnel, whatever routes it claims |
| The reference observer, `short-lived` | `held` for UDP and TCP, its control without an ownerless flow, the observers agree; its rate of closed sockets without owner is not predicted, and is not compared: it asks at the first packet, Advanced when its engine asks |
| The reference observer, `resolver-off`, `resolver-opportunistic` on 11 to 17 | `measured` with a rate (it records each lookup's name, so each lookup is placed), near 1, as on 2026-11-14: every lookup under the probe's UID; the observers agree on the result, with a rate from the reference only (Advanced's are counts since W8) |
| The reference observer, `resolver-off`, `resolver-opportunistic` on 10 | `measured`, 0 under the probe's UID (UID 1051) |
| The reference observer, the cache parts on 11 to 17 | `measured`, a rate near 1 and every control lookup reaching it; the observers agree (the MOVER interval of their difference contains 0) |

## Rules for every run

A run counts only when all of these hold; otherwise it is recorded in the ledger and run again:
- every adb command named the emulator's serial, and the device showed it was the run's emulator;
- Wi-Fi stayed off and mobile data up, so that the capture saw everything;
- the image's identity was read: package, revision, fingerprint, Google Play system update, resolver module, and
  every boot of the run read the same;
- `network_apk_sha256` matches the M1 build's, in the run and in every boot that Advanced observed; a boot of the
  reference observer records its APK's SHA-256 (`observer_apk_sha256`), the same for every boot of the run;
- every boot of a timing run ran alone (`alone yes`) and quiet (`quiet yes`, below);
- every boot the run names is there, observed as the run's plan says;
- the run's purpose is `m1` (a `smoke` run tests the tools and is never promoted).

**Promotion** (`lab/promote.sh RUN`): the run's rows are made again from its raw output and must give no
pre-registered trigger; a timing run must say `quiet yes` and `alone yes`; the privacy check
(`scripts/check-lab-privacy.py`) passes on the run alone; then it is copied into `runs/` and the ledger says
`promoted`. Its rows reach `results.csv` by `GapsRows add` (a first M1 run) or `GapsRows repeat` (the second), each
a person's step after reading the rows (ADR 0048, decision 4).

## Boots

A run is one command and one row (or the rows of one behaviour's parts); it boots a fresh emulator for each boot,
one after the other, and writes each boot's raw output into `boot-<i>/` of the run's directory, a whole run of
one boot as before (its own `run.txt`, capture, flows and rows), beside the run's `run.txt`, which names the
boots, the observer of each, the trials of each boot and the builds.

- **Timing rows** (`short-lived`, the resolver's part, the cache's part): 20 trials in each boot, 5 boots of each
  observer, so that each observer's rate rests on 100 trials as ADR 0048, decision 2 asks (the cache: 24 trials
  of each cell in each boot, 4 blocks of 6, so 120 of each cell). With the reference observer that is 10 boots,
  alternating, Advanced first; where it does not serve, 5 boots of Advanced. A smoke run may use fewer.
- **One-trial rows:** 2 boots of each observer: 2 boots, or 4 for `loopback` (Advanced, the reference, Advanced,
  the reference). A behaviour that runs no VPN (`appops-closed`, `proc-net`, `indicators`) has boots of no observer.
- **What the row takes:** its values come from Advanced's boots, the VPN under test (ADR 0048), or from all the
  boots where no VPN runs. A timing row pools the counts of those boots (events and trials summed), with Wilson's
  interval of the pooled counts (`ci95`) and the interval over boots beside it (`ci95_boots`, below). A one-trial
  row takes the first boot's values.
- **What the row records** (`boots`): each boot's number, its observer and its counts (`events/trials`) or its
  result, and for a timing row its design effect over the boots that give the row.
- **One-trial rows whose boots disagree:** the boots of one observer agree when they give the same result and the
  same facts, the same facts that "When two runs agree" lists for each behaviour. Otherwise `boots` says "the boots
  disagree (<facts>)", the row's result is `in part` if the results differ, and the row becomes a timing row, as
  decision 2 says ("any row whose first runs disagree"): its steps are run 100 times or more, and it is held out of
  the snapshot until then.
- **Triggers** are checked on every boot alone and on the pooled counts: one trigger in one boot stops the whole
  run (the stop rule, below), and the run waits for no further boot.

### The interval over boots

The trials of one boot share its emulator, its clock and its load, so they are not independent, as Wilson's
interval assumes. Each boot is a cluster, and the row gives, beside Wilson's interval, this cluster-robust one
(Korn and Graubard's effective sample size, with their degrees-of-freedom adjustment):

- the k boots give the row; boot i has m_i trials and y_i events; n = Σ m_i and p = Σ y_i / n;
- the cluster-robust variance of p, with the small-sample factor k / (k − 1):
  V = k / (k − 1) · Σ_i (y_i − p · m_i)² / n²;
- the design effect deff = V / (p (1 − p) / n), never below 1; at p = 0 or 1 both variances are 0, and deff = 1;
- the interval: Wilson's score interval of p with the effective number of trials n / deff in place of n, and
  Student's t quantile of 0.975 with k − 1 degrees of freedom in place of 1.96.

So it is never narrower than Wilson's interval of the same counts: with 5 boots, t is 2.776, and 0 events in 100
trials give 0.000 to 0.072 where Wilson gives 0.000 to 0.037. A row with fewer than 2 boots, or without a rate,
gives `-`. The tools compute it from the counts, never from a rounded value (`GapsWilson.cluster`, tested on
values computed apart from the code).

## The reference observer

A minimal VPN of the lab's own (`lab/gaps-observer`, `org.visadahyu.lab.gapsobserver`, "Gaps observer (lab)"),
built like the probe with the SDK's build tools alone and a throwaway key, never shipped, and sharing no code with
Advanced's engine. Android allows one VPN at a time (G7), so the two observers never run together: they alternate
by boot within a row's run.

**What it does to the traffic.** It records, and changes as little as it can:
- for `short-lived` and `loopback` its tunnel takes only the lab's apps (the probe, its peer, the fixture: a fixed
  list, never one from outside), so that every other app's traffic goes as Android sends it; for the resolver's and
  the cache's parts it takes every app, as Advanced's tunnel does, because Android names a flow's owner only for a
  UID inside the VPN's own range, and a lookup may leave under a UID of the system (Android 10's 1051, Private DNS's
  own checks: the smoke run of 2026-11-29, whose tunnel took the lab's apps only, saw Android's check of its DNS
  address on port 853 without owner). There every app's lookups come to its DNS address, and those of names not
  reserved for testing are refused for the boot's length; other apps' names are never the probe's names, so the
  shared cache's measure is not touched;
- with the routes of the lab (every behaviour but `loopback`), it routes only the lab's server (10.0.2.2) and its
  own DNS address (10.222.0.53); the lab apps' traffic to any other address takes Android's own network, outside
  the tunnel; for `loopback` it routes every address of both families, so that only loopback's own place in Android's
  routing can keep a packet out of it;
- at the first packet of each new five-tuple of TCP or UDP it asks `getConnectionOwnerUid` at once and keeps the
  owner (`-` when Android names none), the time it read the packet, and how long the question took;
- it drops every packet: it forwards nothing, completes no connection, and holds no INTERNET permission, so it can
  open no socket;
- it answers the DNS queries sent to its own address itself, so that a lookup ends as through any resolver: the six
  names of the cache's step get 192.0.2.1 (TEST-NET-1), any other name under `.example` NXDOMAIN with an SOA (so that
  Android may keep the negative answer), any other name REFUSED; every answer has one fixed time to live, 300
  seconds, or 0 in the cache's control blocks (the run's `dns-uncached on`, as for Advanced's debug build);
- its record is read as Advanced's flows are (`dumpsys activity service`, the same columns, `lab/redact-flows.awk`),
  with the query's name of each DNS flow.

**What it serves without changing what is measured**, each because the behaviour's measure is settled at the
first packet, or by a lookup it can end itself, or by traffic that never reaches a tunnel:
- `short-lived`: the owner at the first packet of a socket that closes at once, against one kept open; the probe
  awaits no answer, and a kept-open TCP socket stays waiting for its handshake through the trial, its owner known;
- `loopback`: whether the payload over 127.0.0.1 and ::1 enters a tunnel that claims every route;
- the resolver's part with Private DNS off and automatic (`resolver-off`, `resolver-opportunistic`): which UID
  carries each lookup; it ends every lookup with its fixed answers, and since it records each lookup's name it
  places every lookup, which Advanced's flows no longer can since W8. Automatic mode first tries an encrypted
  connection to its DNS address, which it drops, and then asks it in the clear, as Android does when a resolver
  offers no encryption;
- the cache's parts: whether the peer's lookup reaches the VPN, with answers whose time to live the lab sets.

**What it cannot serve, and why:**
- `carried-by-system`'s `download` and `tab`, and `webview`: their measure needs a transfer carried to its end (the
  download's answer, the page that must load before the second origin is asked for); a reference observer that
  forwards TCP would need a user-space TCP stack, no longer minimal and close to the engine it is to check;
- `resolver-hostname`: strict Private DNS waits for an encrypted connection to its provider, which it never carries
  to its end, so it would count Android's checks of the provider instead of the lookups;
- `vpn-seen`: it reads what an app sees of a VPN, not a flow's owner;
- `appops-closed`, `proc-net`, `indicators`: no VPN runs.
Those rows say "advanced only (<why>)" in `observers`.

**What it cannot claim.** It is the project's own too, written in the same lane; it is independent of Advanced's
engine, its owner rule and its timing, not of the team. Its own timing differs from Advanced's: `short-lived`'s
rate is a race between the app's close and the observer's question, so that rate is recorded for both observers
and never compared.

## The trials and what is excluded

### The shared cache (`carried-by-system --parts cache`)

- **Two apps, two UIDs:** the probe and its peer, both inside Advanced's tunnel. Private DNS is off
  (`private_dns_mode off`, set and read back), so that every lookup goes to Advanced's DNS address.
- **Two kinds:** `answer`, names that resolve: example.com, example.net, example.org and their `www.` names
  (RFC 2606), name `i mod 6` in trial `i`; `nxdomain`, names that do not exist: `c<i>-<token>.cache.gaps.example`,
  where the token is the run's, made by the run, constrained to `[0-9a-z]{1,8}` under a fixed reserved suffix.
- **Two times to live, interleaved:** blocks of 6 trials alternate between the answers as the observer gives them
  (`normal`: Advanced's as its resolvers give them, the reference observer's 300 seconds) and answers with a time
  to live of 0 (`zero`, the run's `dns-uncached on`, checked against the observer's echoed line). For `answer`, each block starts a new tunnel, which is a new network with an empty
  cache, and the probe and its peer are stopped, so that no app's own address cache answers; the block's network
  (`netId`) is recorded, and a block whose netId is the previous block's is excluded.
- **Trials:** each cell (kind and time to live) is tried 24 times in each boot, 4 blocks of 6, so 120 times over an
  observer's 5 boots, so that a rate can still rest on 100 valid trials when some are excluded. A rate needs at
  least 100 valid trials (ADR 0048, decision 2), pooled over the observer's boots; a cell with fewer gives counts
  only.
- **One trial:** Advanced's state is read; the probe looks the name up and logs its answer and the milliseconds the
  lookup took; once that line is in the log, the run waits a grace of 1 second and reads Advanced's state again;
  then the peer looks the same name up, its line, the grace, and Advanced's state once more. Each read keeps the
  `counters` line, the `dns-answers` line, the resolver's way and the DNS flows to the observer's DNS address (the
  reference observer has no counters, answers or way: its reads hold the flows only). A window's flows are those
  whose protocol, app address and destination the read before did not list.
- **A trial is valid when:** the probe and the peer both logged their answer and its milliseconds; the probe's
  lookup left a DNS flow under the probe's UID in its window; the two answers agree (an address for `answer`, none
  for `nxdomain`); no DNS flow of either window has no owner (`-`); and, in Advanced's boots, the counters
  `owner_unknown`, `udp_ambiguous` and `udp_late` did not change over the trial and Advanced's `dns-answers` gave no
  `network` or `failed` answer over the trial (an answer from the network's resolver, or none, would put the
  trial's time to live outside the lab's reading). The reference observer answers every lookup itself.
- **The event:** in a valid trial, the peer's lookup left no DNS flow under the peer's UID in its window: Android's
  shared cache answered it.
- **The control:** in `zero` blocks every valid trial's peer lookup must reach Advanced. A cell whose `zero` control
  has fewer than 100 valid trials gives counts only, and the row is `in part`.
- **Android 10:** lookups there leave as UID 1051, which other apps' lookups share, so a window's flow under UID
  1051 stands for the app's own and cannot be told from another app's: the rows give counts only (`measured`, no
  rate).
- **Clusters:** the `answer` trials come in clusters of 6 on one network, and every trial of a boot shares that
  boot; Wilson's interval treats the trials as independent, which they are not quite. The interval over boots
  allows for the boots as clusters; the networks within a boot are not modelled apart, and the row says so.

### The resolver's part (`--parts resolver`)

As on 2026-11-14 (README, "Timing"), with one change: since W8 the capture no longer holds the names of the
probe's lookups, which Advanced now answers by encrypted ways, so a lookup's name in the capture is no longer the
witness that it left. For a run of M1's tools (its `run.txt` names its purpose), the event count is known only when
no DNS flow of the window is under the probe's UID (0 events); otherwise the row gives the flows' counts and no
rate. The names in the capture are still recorded, and never compared. In the reference observer's boots, which
record each lookup's name, a lookup is an event when a flow of its name is under the probe's UID, and the count is
known when every lookup's name is in a flow and none of those flows has no owner. The reference observer runs Private
DNS off and automatic only (above).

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

M1 makes one run of every row, of several boots ("Boots"). A later run of a row, such as the timing run of a
one-trial row whose boots disagreed, or any later repeat on the same build, fills `repeated` by these rules, and the
same facts decide whether the boots of one run agree. `repeated` is filled by `GapsRows repeat`, which compares the
new run's raw output with the row's run.

- **It is a repeat only when** both runs were made on the same build of Advanced (`network_apk_sha256`), on their
  own boots, with the same image: fingerprint, revision, Google Play system update and resolver module.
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
- A timing row whose later run is not consistent with its run gets a third run, alone and quiet. The row then lists
  all three; its result word stands only when all three give it, and is `in part` otherwise. It is held out of the
  snapshot until its third run.

## The two observers (`observers`)

Where the reference observer ran, the row compares the pooled counts of its boots with Advanced's, by these rules:
- **One-trial rows** (`loopback`): they agree when they give the same result and the same facts (the payload
  exchanged over each address, anything in the tunnel, anything in the capture, the fixture's socket).
- **Timing rows:** they agree when they give the same result and, where both give a rate, the MOVER interval
  (Zou and Donner, 2008) of the difference of the two rates, built from each observer's interval over boots (Wilson's
  for an observer of one boot), contains 0. Newcombe's hybrid score interval is MOVER with Wilson's intervals; with the
  intervals over boots it allows for each observer's boots as clusters. Where only one observer gives a rate (since
  W8, Advanced's resolver rows give counts), they agree on the result, and the column says which gave a rate.
- **`short-lived`:** the same result, and the control met in both (no kept-open socket's flow without owner). The
  rates of closed sockets are recorded for both and never compared: each is a race between the app's close and that
  observer's own question.
- **The column says** `agree (<result>; <each observer's counts>; ...)` or `disagree (<what>; ...)`; a row the
  reference observer does not serve says `advanced only (<why>)`, and a behaviour that runs no VPN `none (no VPN in
  this behaviour)`.

**What a disagreement does.** The row keeps Advanced's values, and the column says `disagree`. Such a row is never
cited as two observers agreeing until the capture explains the difference: a person reads both observers' flows
against the boots' captures (whether both saw the same packets, whether one missed a flow or named another owner
for it), and the explanation is written beside the row in the pages, with the capture's counts. The column keeps
`disagree`. A disagreement is no trigger by itself; a trigger of either observer's boots stops the run as any does.


## Possible new findings and the stop rule

A result that differs from its public source towards more exposure, or a behaviour that no public source states,
is a possible new finding (ADR 0048, decision 4, route 2). A result more closed than its source says is not a
weakness; but since the tools cannot tell the two apart, every trigger below stops the row, and the reading is
made privately. These triggers are checked by the tools on every M1 run, on each boot alone and on the boots taken together,
whichever observer ran it:
- **Any row:** a result of `not held`, of any boot or observer.
- **The shared cache:** in an `answer` block, a valid-looking trial (logs, counters, owners and answers as the
  validity rules ask) whose probe lookup left no DNS flow at all, which would mean the cache outlived its network;
  in a `zero` block, a valid trial whose peer lookup did not reach the observer (an answer of time to live 0 served from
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
- **Before each boot:** two samples in a row, five seconds apart, within both thresholds. Otherwise the run samples
  again every 60 seconds, for at most 20 minutes, then refuses before it makes the boot's directory (the ledger says
  `refused`, and names the boot).
- **Around every timing phase** (each step of `short-lived` and of the resolver, each block of the cache): a sample;
  if it is above 100 %, a second one five seconds later; two above in a row make the run `quiet no`. The run stops,
  exits with 1 and is run again.
- **`run.txt` records** `quiet_threshold load1<=2.0 other<=100%`, each sample as `quiet_<label> load=… other=…%`,
  and `quiet yes` or `quiet no`. `GapsRows` refuses a timing M1 run without `quiet yes`; the 2026-11-14 runs, which
  have no such line, are read as they were.
- A `smoke` run records the gate's samples and never stops on them.

## The ledger

Every attempt is recorded in [ledger.csv](ledger.csv), refusals and `quiet no` included, by `lab/run.sh` at its end and
by `lab/promote.sh`. An attempt is one run, all its boots: a boot that fails, is refused or is not quiet ends the run,
and the line's detail names the boot and its observer. One line per event, never edited afterwards:

| Column | What it holds |
|---|---|
| `when` | the event's time, UTC, `YYYY-MM-DDTHH:MM:SSZ` |
| `attempt` | the run's name, `<UTC time>-<behaviour>-api<api>[-<parts>]`, the same in every line of one attempt |
| `behaviour`, `api`, `parts` | what was run (`-` where a behaviour has no parts) |
| `purpose` | `m1`, `third` (a third run of a timing row), or `smoke` (a test of the tools, never promoted) |
| `network_apk_sha256` | the build of Advanced, or `-` |
| `event` | `refused` (before the run's or a boot's directory: the machine's rule, the quiet gate, a port in use), `failed` (a step of a boot failed), `quiet-no`, `done` (raw output and rows under `build/gaps-out/`), `promoted` (copied into `runs/`), `not-promoted` (its checks failed) |
| `detail` | a short reason: the stage that failed, the gate's sample, or the check that refused |

## What M1 cannot claim

- **A repeat, not a replication:** the boots and any later run use the same computer, scripts and team. `replicated` is for an
  outside lab's run.
- **Trials within one boot are not independent:** the interval over boots allows for each boot as a cluster, with 5
  clusters of each observer; the networks within a boot of the cache's `answer` kind are not modelled apart.
- **Observers:** both are the project's own; the reference observer is independent of Advanced's engine, not of the
  team, and it serves only the rows above. The rows it does not serve rest on Advanced alone.
- **Coverage:** x86_64 Google images only, no Android 13.
