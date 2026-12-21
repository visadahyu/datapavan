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

**Changed before any run, 2026-11-29, after the review round of M1's build.** The review found no critical issue;
its majors and minors changed these rules, each written below in its place, and no M1 run had been made: the
observers of `short-lived` compare their controls only, each one's result listed; a run's code is fixed at its start
(a copy of the tools that every boot runs, one commit without changes for every boot) and M1's build of Advanced is
pinned in [m1-build.txt](m1-build.txt), which promotion checks with the rest; the shared cache's triggers are the
tools' rule word for word, and a peer's lookup under a UID of the system alone, in a block of normal answers, is an
exclusion; a boot that fails part-way is checked for triggers on what it wrote, before any public ledger line; the
reference observer's liveness and its own address (192.0.2.1) are each trial's witnesses; a screen that could not be
dumped is unknown; the boots alternate A, R, R, A; a boot that is not quiet is made again; and the smaller rules
named below (the count of rows the reference observer serves, the name of the interval over boots, the counters line
read by its length, Private DNS off as a gate, the interval over boots with trials only, `alone yes` for
`indicators`, the adb server outside the run's own, flows compared by identity, the microphone's read time at its
start and the minutes across midnight, a tap only on Android's own screens).

## What runs

- **Images:** the seven of the [README](README.md): Android 10 (API 29), 11 (30), 12 (31), 14 (34), 15 (35), 16 (36)
  and 17 (37). An image that is not installed has no M1 row: installing one is the maintainer's word.
- **The VPN under test:** one debug build of Datapavan Advanced for every M1 run, made by `lab/build-advanced.sh`,
  which records its commit and whether it was dirty. Every run records the APK's SHA-256 (`network_apk_sha256`)
  and that record (`network_built_from`). A run on another build is not an M1 run of this registration. The build is
  pinned by its SHA-256 in [m1-build.txt](m1-build.txt), committed before any counted run (2026-11-29): the debug
  build of commit 1f0d58d4, without changes, whose APK's SHA-256 begins 1e02acc4; the commits after it, to this
  page's, change nothing under `android/`, `core/` or `data/`. Promotion refuses a run observed by another build, or
  whose `network_built_from` is `unrecorded`, `record-does-not-match` or ends with `-dirty`.
- **Several boots of every row, in one run:** one command runs a row's boots one after the other, each on a fresh
  emulator, on the same build of Advanced and the same lab apps (built once for the run), and gives the row from
  them all ("Boots", below). A later run of the row, on the same build, fills its `repeated` column (below);
  `replicated` stays for runs made outside the project.
- **Two observers:** where the reference observer serves a behaviour ("The reference observer", below), the boots
  alternate between Advanced and it in the order A, R, R, A, A, R, R, A, … (Advanced first), so that a drift over the
  run's hours, such as the computer's warmth or its other load, weighs on both observers alike, which A, R, A, R would
  not (changed 2026-11-29, before any run); elsewhere every boot is Advanced's, or has no VPN at all.
- **The registered code:** at its start a run builds the lab's apps and the gaps tools once, under the lab's build
  lock, and copies them with `lab/run.sh` and its helpers into its own directory (`build/gaps-runs/<run>/tools`); the
  run, every boot and the rows run from that copy, whatever happens to the working tree meanwhile. `run.txt` records
  the commit (`probe_commit`, `-dirty` when `lab/`, the UI helpers or this page had changes not committed) and the
  copy's SHA-256 (`tools_sha256`), and every boot records both again: the rows refuse a run whose boots differ in
  either, or whose commit is dirty (a smoke run excepted). Promotion refuses a run whose tools are dirty, not a commit
  of the repository, or older than this page's last commit (changed 2026-11-29, before any run).
- **The runs of 2026-11-14** were made on a build of Advanced before W8, whose APK's hash no run recorded, on a
  computer whose one-minute load was 4.9 to 15.7. They stay published under `runs/` as earlier runs. They are not
  compared with M1's runs and never count as agreement: the observer changed (W8 among some 80 commits to the
  engine's UDP, TCP and owner code since).
- **Where a run writes:** under `build/gaps-out/` (ignored by git), never into `runs/`. A run reaches `runs/` only
  through `lab/promote.sh`, after its checks (below).
- **What is never run:** `push` (it needs a Firebase project, an account: the maintainer's word). `tab` is run, and
  its row says `not run` again if the browser shows its first-run screen, whose terms the run accepts for no one
  (until 2026-12-21; below).

**Corrected on 2026-12-21, at the maintainer's word, before `tab` runs again (roadmap step M5).** The maintainer, asked
whether the lab's script may accept Chrome's terms on the lab's emulator at every boot and decline its sign-in: «اجازه
داده شد». From this day, before the Custom Tab, the run opens Chrome and passes its first-run screens: it taps only
these labels, in any letter case, on Chrome's own screens or Android's permission dialog, in this order of preference:
"Accept & continue", "Stay signed out", "Use without an account", "No thanks" (or "No, thanks"), "Not now", "Don't
allow"; so it accepts Chrome's terms on the lab's emulator, which is wiped at every boot, and declines every sign-in,
sync and notification; it signs in to nothing. Chrome's own default for its usage and crash reports is left as Chrome
sets it: on Android 17's image its "Manage" link is a part of one text, not a control the run can tap with certainty;
the emulator holds no one's data. Each tap is recorded (`chrome-first-run tap …` in `observed.txt`), and whether the
screens were passed. The row's rules are unchanged: `held` when every flow of the Custom Tab's page to the lab's server
is under the browser's UID, `not held` when one is under another, `in part` when none reached it; if the screens are not
passed, the row says `not run` again, with the taps made. The row says that the screens were passed at the maintainer's
word. `push` stays not run: a Firebase project is an account, the maintainer's.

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
ports: one of them at a time. `indicators` runs alone: a toast missed under load would read as a result. Its run
refuses to start beside another emulator, stops if one starts, and its rows refuse a run without `alone yes`
(changed 2026-11-29, before any run).

Timing runs, alone on the computer, under the quiet gate, one at a time, each of 10 boots of 20 trials (5 of each
observer, in the order A, R, R, A, A, R, R, A, A, R):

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
`resolver-off`, `resolver-opportunistic` and the two cache parts: 49 rows, 7 of each of these seven parts; 56 was a
miscount, corrected on 2026-11-29 before any run) compare the two observers (`observers`), and the others say why
they have Advanced's only.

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
| The reference observer, `short-lived` | its control without an ownerless flow, so the observers agree (only the controls are compared); its own result and its rate of closed sockets without owner are not predicted, and are not compared: it asks at the first packet, Advanced when its engine asks, so it may well name every closed socket's owner and give `in part` |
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
- every boot of a timing run ran alone (`alone yes`) and quiet (`quiet yes`, below), and every boot of `indicators`
  alone (`alone yes`);
- every boot ran the run's copy of its tools, from one commit without changes ("The registered code", above);
- every boot the run names is there, observed as the run's plan says;
- the run's purpose is `m1` (a `smoke` run tests the tools and is never promoted).

**Promotion** (`lab/promote.sh RUN`): the run ran the registered code on the registered build, in its `run.txt`
and every boot's (its tools from a commit of the repository without changes, at or after this page's last commit;
Advanced's build the one [m1-build.txt](m1-build.txt) pins, its record neither `unrecorded`, `record-does-not-match`
nor `-dirty`); the run's rows are made again from its raw output and must give no pre-registered trigger, and equal
its `rows.csv` (GapsRows's words on stderr kept apart from them); a timing run must say `quiet yes` and `alone yes`,
and `indicators` `alone yes`; the privacy check (`scripts/check-lab-privacy.py`) passes on the run alone; then it is
copied into `runs/` and the ledger says `promoted`. Its rows reach `results.csv` by `GapsRows add` (a first M1 run)
or `GapsRows repeat` (the second), each a person's step after reading the rows (ADR 0048, decision 4).

## Boots

A run is one command and one row (or the rows of one behaviour's parts); it boots a fresh emulator for each boot,
one after the other, and writes each boot's raw output into `boot-<i>/` of the run's directory, a whole run of
one boot as before (its own `run.txt`, capture, flows and rows), beside the run's `run.txt`, which names the
boots, the observer of each, the trials of each boot and the builds.

- **Timing rows** (`short-lived`, the resolver's part, the cache's part): 20 trials in each boot, 5 boots of each
  observer, so that each observer's rate rests on 100 trials as ADR 0048, decision 2 asks (the cache: 24 trials
  of each cell in each boot, 4 blocks of 6, so 120 of each cell). With the reference observer that is 10 boots,
  in the order A, R, R, A, A, R, R, A, A, R; where it does not serve, 5 boots of Advanced. A smoke run may use fewer.
- **One-trial rows:** 2 boots of each observer: 2 boots, or 4 for `loopback` (Advanced, the reference, the
  reference, Advanced). A behaviour that runs no VPN (`appops-closed`, `proc-net`, `indicators`) has boots of no
  observer.
- **What the row takes:** its values come from Advanced's boots, the VPN under test (ADR 0048), or from all the
  boots where no VPN runs. A timing row pools the counts of those boots (events and trials summed), with Wilson's
  interval of the pooled counts (`ci95`) and the interval over boots beside it (`ci95_boots`, below). A one-trial
  row takes the first boot's values.
- **What the row records** (`boots`): each boot's number, its observer and its counts (`events/trials`) or its
  result, and for a timing row its design effect over the boots that give the row and have at least one trial of the
  part. A boot with no valid trial of a part (m = 0) adds nothing to the pooled counts and has no rate of its own: the
  interval over boots is computed over the boots with trials, and `boots` says how many it left out (changed
  2026-11-29, before any run).
- **One-trial rows whose boots disagree:** the boots of one observer agree when they give the same result and the
  same facts, the same facts that "When two runs agree" lists for each behaviour. Otherwise `boots` says "the boots
  disagree (<facts>)", the row's result is `in part` if the results differ, and the row becomes a timing row, as
  decision 2 says ("any row whose first runs disagree"): its steps are run 100 times or more, and it is held out of
  the snapshot until then.
- **Triggers** are checked on every boot alone and on the pooled counts: one trigger in one boot stops the whole
  run (the stop rule, below), and the run waits for no further boot. A boot says how it ended in its status file
  (`done`, `failed`, `refused`, `quiet-no` or `held`, with why), and the run holds itself on `held` as on the boot's
  exit 3. **A boot that ends part-way** (any end but `done`) is checked for triggers on what it wrote, before any line
  of the public ledger: the boot first keeps its probe's lines, the apps' UIDs while the emulator still answers, and
  the window of flows it was reading; then `GapsRows triggers` reads that output without the run's gates. Every
  trigger counts there on whatever was written, except a part's `not held`, which counts only once the boot's steps
  all ended (its `run.txt` says `alone`), since a step that never ran reads as not held; output that cannot be read
  for triggers (no UIDs for the cache's parts) is said so in the ledger's line. A trigger found so holds the run as
  any does. The same check reads the whole run when its rows refuse (changed 2026-11-29, before any run).

### The interval over boots

The trials of one boot share its emulator, its clock and its load, so they are not independent, as Wilson's
interval assumes. Each boot is a cluster, and the row gives, beside Wilson's interval, this cluster-robust one: a
Wilson-based design-effect variant of Korn and Graubard's interval. Korn and Graubard (1998) adjust the
Clopper-Pearson interval with the effective sample size and its degrees of freedom; this one takes their effective
sample size and Student's t into Wilson's score interval instead. It is not their interval, and the rows never call it
theirs (named so on 2026-11-29, before any run; the computation is unchanged):

- the k boots with at least one trial give the row; boot i has m_i trials and y_i events; n = Σ m_i and p = Σ y_i / n;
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
  with the query's name of each DNS flow, after its liveness: `running true` and the time its tunnel started
  (`since=`), which the cache's part records in every state it reads (changed 2026-11-29, before any run).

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
rate is a race between the app's close and the observer's question, so that rate, and the result it gives, are
recorded for both observers and never compared: only the controls are.

## The trials and what is excluded

### The shared cache (`carried-by-system --parts cache`)

- **Two apps, two UIDs:** the probe and its peer, both inside Advanced's tunnel. Private DNS is off
  (`private_dns_mode off`, set and read back), so that every lookup goes to Advanced's DNS address. It is a gate of
  the part: a boot whose setting reads back anything else fails before its first trial, and the rows refuse a boot
  whose record does not say `off` (changed 2026-11-29, before any run).
- **Two kinds:** `answer`, names that resolve: example.com, example.net, example.org and their `www.` names
  (RFC 2606), name `i mod 6` in trial `i`; `nxdomain`, names that do not exist: `c<i>-<token>.cache.gaps.example`,
  where the token is the run's, made by the run, constrained to `[0-9a-z]{1,8}` under a fixed reserved suffix.
- **Two times to live, interleaved:** blocks of 6 trials alternate between the answers as the observer gives them
  (`normal`: Advanced's as its resolvers give them, the reference observer's 300 seconds) and answers with a time
  to live of 0 (`zero`, the run's `dns-uncached on`, checked against the observer's echoed line). For `answer`, each block starts a new tunnel, which is a new network with an empty
  cache, and the probe and its peer are stopped, so that no app's own address cache answers; the block's network
  (`netId`) is recorded, and a block whose netId is the previous block's is excluded. The netId is the number in
  `network{N}` on the line of the connected VPN's `NetworkAgentInfo` in `dumpsys connectivity`, wherever on that line
  it stands: Android 12 and later print it before the VPN's `ni{VPN …}`, Android 10 and 11 after its `ni{[type:
  VPN…]}` (the first tools read the first form only, so that on Android 10 and 11 every block would have had no
  netId and been excluded; fixed on 2026-11-29, before any run).
- **Trials:** each cell (kind and time to live) is tried 24 times in each boot, 4 blocks of 6, so 120 times over an
  observer's 5 boots, so that a rate can still rest on 100 valid trials when some are excluded. A rate needs at
  least 100 valid trials (ADR 0048, decision 2), pooled over the observer's boots; a cell with fewer gives counts
  only.
- **One trial:** Advanced's state is read; the probe looks the name up and logs its answer and the milliseconds the
  lookup took; once that line is in the log, the run waits a grace of 1 second and reads Advanced's state again;
  then the peer looks the same name up, its line, the grace, and Advanced's state once more. Each read keeps the
  `counters` line, the `dns-answers` line, the resolver's way and the DNS flows to the observer's DNS address (the
  reference observer has no counters, answers or way: its reads hold its liveness and the flows). Of the counters
  line, the three counters are read at their places (4, 29 and 30) only from a line of the 86 counters that core/net's
  engine lists, and the line's length is kept in every read (changed 2026-11-29, before any run). A window's flows are
  those whose protocol, app address and destination the read before did not list. The apps log each answer, and for
  the kind `answer` whether its addresses are the reference observer's own one alone, 192.0.2.1 (`testnet=yes`).
- **A trial is valid when:** the probe and the peer both logged their answer and its milliseconds; the probe's
  lookup left a DNS flow under the probe's UID in its window; the two answers agree (an address for `answer`, none
  for `nxdomain`); no DNS flow of either window has no owner (`-`); in Advanced's boots, every read's counters line
  holds the 86 counters, the counters `owner_unknown`, `udp_ambiguous` and `udp_late` did not change over the trial,
  and Advanced's `dns-answers` gave no `network` or `failed` answer over the trial (an answer from the network's
  resolver, or none, would put the trial's time to live outside the lab's reading); in the reference observer's boots,
  each of the trial's three reads shows its tunnel running, started at the same time (`since=`), so that it neither
  went down nor started again over the trial, and for the kind `answer` both apps got 192.0.2.1 alone, the positive
  witness that the reference observer answered the name, the peer through the cache or not (it answers every lookup
  itself; a missing or changed liveness, or another address, excludes the trial; changed 2026-11-29, before any run);
  for the kind `answer`, the block's network is new; and, on Android 11 and later in a block of `normal` answers, the
  peer's window does not hold a flow under a UID of the system without one under the peer's (such a lookup was not
  the cache's answer and not the peer's own: an exclusion, never an event and never a trigger; changed 2026-11-29,
  before any run).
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

**Corrected on 2026-12-13, after M1's timing runs of 2026-12-12 and 13.** One attempt at this part was held by the
stop rule (an answer of time to live 0 served from the cache, in every trial of one `zero` block of one boot) and read
privately as the lab's own (decision 4): Advanced's other settings (the network beneath's proxy, the WireGuard
tunnels, a chain) each set the time to live of its answers again when they change, as when a new network settles, so
a time to live asked once at a block's start could be undone after it; the run's files could not show it, since the
setting was asked and echoed once per block. From this date the run asks the time to live again before each trial and
keeps its echo with the trial (`probe G uncached on|off`, or `-` with none), and a trial whose own echo is not as asked
is excluded ("the time to live was not as asked"), as a block's already was. A change of Advanced's setting between
that ask and the probe's lookup, a fraction of a second, is still not seen; a trigger it caused would be held and read
as this one was. The cache rows of Android 10 to 16 promoted on 2026-12-13 were made before this change; their control
was met in every valid trial, so no block of theirs was undone, and they stand. The held attempt is not promoted; the
part runs again on Android 17 under this rule.

**Corrected on 2026-12-17, after M1's run of 2026-12-15 on Android 17.** Its attempt at this part was held by the stop
rule (an answer of time to live 0 served from the cache, in one trial of one boot of the reference observer) and read
privately as the lab's own (decision 4): Android's resolver binds a random source port for each lookup, and the peer's
lookup took the port an earlier lookup of the same boot had used. The reference observer keeps one entry per
five-tuple, so it counted the lookup as one more packet of the earlier flow, under that flow's owner and name, and
answered it with a time to live of 0; no new flow came under the peer's UID, which the rules read as an answer of the
shared cache. From this date a trial is excluded ("a lookup that joined an earlier flow (its five-tuple was used
again)") when a flow of the lab apps' (on Android 10, of UID 1051), listed by the read before one of its two windows,
gained packets inside it; it is neither reached, nor served by the cache, nor a trigger. Only the reference observer
counts each flow's packets: in Advanced's boots a lookup that joined an earlier flow is still not seen, nor in any boot
one that joined a flow of another owner (a system lookup's, say), and a trigger either caused would be held and read as
this one was. The cache runs of Android 10 to 16 promoted on 2026-12-13 were read
again under this rule and give the same rows: in their reference observer's boots no flow of the lab apps' gained
packets in any window. The held attempt is not promoted; the part runs again on Android 17 under this rule.

### The resolver's part (`--parts resolver`)

As on 2026-11-14 (README, "Timing"), with one change: since W8 the capture no longer holds the names of the
probe's lookups, which Advanced now answers by encrypted ways, so a lookup's name in the capture is no longer the
witness that it left. For a run of M1's tools (its `run.txt` names its purpose), the event count is known only when
no DNS flow of the window is under the probe's UID (0 events); otherwise the row gives the flows' counts and no
rate. The names in the capture are still recorded, and never compared. In the reference observer's boots, which
record each lookup's name, a lookup is an event when a flow of its name is under the probe's UID, and the count is
known when every lookup's name is in a flow and none of those flows has no owner. The reference observer runs Private
DNS off and automatic only (above).

**Corrected on 2026-12-13, after M1's timing runs of 2026-12-12 and 13.** Their attempts at this part were held by the
stop rule and read privately (decision 4): in each, strict mode's window held no lookup under the probe's UID and every
lookup went unanswered, but no encrypted attempt of the system to its provider either, and the rule read that as `not
held`. Two changes, made after those attempts and for that reason, before the part runs again. Strict mode is now set
inside its window, before the probe's lookups: until then it was set ten seconds before the window, so the system's
try of its provider could end before the window opened, and Android tries a failed provider again on its own
schedule. And the row reads the control as such: `held` when no lookup is under the probe's UID, none of its names is
in the capture, and the system's encrypted attempt to its provider is in the window; `not held`, a trigger as before,
when a lookup is under the probe's UID or one of its names is in the capture (this second condition is new, and only
adds to what stops a run); `in part`, with counts and no rate, when neither shows and the control is missing. The
`resolver-hostname` rows of 2026-11-14 were `held` under the old rule, which asked for the control too, and stand. The
attempts held under the old rule are not promoted; the part runs again under this one.

### `short-lived`

As on 2026-11-14: each trial's flow is found by its local port; a trial without a flow counts as a trial and is
named, as before. The flows of a step's window are those whose identity (protocol, app address, destination) the
read before it did not list, each once as last read, never a flow listed before whose outcome or count changed
meanwhile; the same holds for the windows of every behaviour (changed 2026-11-29, before any run: the first tools
compared whole lines).

### G5's control (`appops-closed`)

New steps, in this order, after the four of 2026-11-14: the probe's own history asked again 30 seconds later
(`own-later`); the probe instrumenting itself through `Context.startInstrumentation`, without adb, as installed
(`history-self-instrumented`); then, with `GET_APP_OPS_STATS` granted, the instrumented call over adb (`am
instrument`, without `--no-hidden-api-checks`, `history-instrumented`) and the probe instrumenting itself again
(`history-self-instrumented-granted`). Every step asks the same request: the last hour, every app, then the
probe's own UID. The ground truth is recorded in `observed.txt`: whether `dumpsys appops --history` (Android 12
and later; corrected 2026-12-12, below) and plain `dumpsys appops` list the fixture's `RECORD_AUDIO`, each asked for the package alone, and the
history's parameters (`settings get global appop_history_parameters`). Android 17's history view lists only the
latest 100 records of all apps, so there the plain dump's own `History:` section (the last hour's microphone,
camera and location records) also counts, and the row says so.

The control is met when the probe's own history opens, or when the instrumented call opens every app's history
with the fixture present. The instrumented call is a control, reached only over adb: it is labelled so, and it
never counts towards `closed`. The row says which control was met. When neither was:

| dumpsys shows the fixture's op | The instrumented call | The reading in the row |
|---|---|---|
| yes (Android 10 and 11: plain dumpsys, since `--history` comes in Android 12) | opens, the fixture present | control met: the call is right, and the own history is closed to the app on this version (the code at the tag is cited) |
| yes | opens, the fixture absent | not met: the request or the recording; run again after reading why |
| yes | empty | not met: a fault of the probe, or no instrumented route on this version; the code at the tag decides |
| yes | refused (`SecurityException`) | not met: the route is refused on this version; the code at the tag decides |
| no | opens, the fixture present | control met by the instrumented call; the row notes that the run's dumpsys reading missed the op |
| no | anything else | not met: the history was not recorded; fix the run (parameters, wait) and run again |

**Corrected on 2026-12-12, after the runs of 2026-11-29 on Android 10 and 11** (`appops-closed`,
`20261129T121904Z-appops-closed-api29` and `20261129T161914Z-appops-closed-api30`), no result changed. The code at
the tag, which the table leaves to decide, was read (AOSP frameworks/base at android10-release, android11-release and
android12-release): Android 10 keeps no app-op history (`HistoricalRegistry` fixes its mode at
`HISTORICAL_MODE_DISABLED`, "permanently disabled in Android Q", and its setter does nothing), and its
`getHistoricalOps` refuses every caller without `GET_APP_OPS_STATS`, the own UID included, and answers every holder
empty; so on 10 the control cannot be met, and the row says so (`in part`, as before). Android 11 answers empty to
every caller that is neither the system nor instrumented, the own UID included (the own-UID path comes in 12), so its
own history stays closed and its instrumented control stands (`held`, as before). And `dumpsys appops --history`
exists from Android 12, not 11 (Android 11 answers "Unknown option: --history"): on 10 and 11 the plain dump is the
reading, which on 11 lists the fixture's op. The two rows are made again from their recorded boots by the corrected
tools; the boots' files are unchanged.

An app instrumenting itself without adb is recorded for each condition. If it opens every app's history with the
fixture present only with `GET_APP_OPS_STATS` granted, what needs adb is that grant, not the instrumentation, and
the row says so.

### G4's groups (`indicators`)

Before the fixture runs, after the seeding and the grants: the privacy dashboard's main page (where the
microphone is) and "See other permissions" are read, and each group's page is opened as a user would, by a tap,
and read: its labels and times. After the fixture: the list is read again until two reads in a row agree (at most
60 seconds), then each group's page again. Only Android's Settings and PermissionController screens are driven:
before each tap the run reads which app's screen is on top, and taps only on Settings' or PermissionController's
(the fixture's own for its Confirm button); otherwise the page is "(no page …)" (changed 2026-11-29, before any run).
"show system" is left as Android sets it (off), and the run says so. The ground truth is `cmd appops get` for the
fixture (the times Android recorded) and the fixture's own read times in UTC; the microphone's read time is the
start of its recording, which is when Android's dashboard lists its use (changed 2026-11-29, before any run: the first
fixture logged its end, a second later).

A screen dump (`uiautomator dump`) is tried three times; when the third fails, the screen is unknown: a group's page
is recorded as "(no dump)", and a list read in part says so. An unknown page is neither attributed to the fixture
nor read for a trigger, and its fact is `unknown`; a page before the reads that is unknown makes the page after it
unknown for the trigger too, since nothing is known to be new on it (changed 2026-11-29, before any run).

A group is attributed to the fixture only when its page names "Gaps fixture (lab)" with a time at or after the
fixture's read, to the minute; across midnight UTC, a time counts as at or after the read when it lies in the twelve
hours that follow it (a run lasts minutes: 00:01 is after a read at 23:59; changed 2026-11-29, before any run). A
count that rose by one supports it and never stands alone. The 2026-11-14 runs opened no group's page, so there is
nothing of it to compare.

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
- **`short-lived`:** only the controls are compared: the observers agree when the control is met in both, every
  kept-open socket's flow with an owner and at least one such flow (`0/<n>`, n > 0). Each observer's own result and
  counts of closed sockets are listed and never compared, the results included: each is a race between the app's close
  and that observer's own question, which the reference observer asks at the first packet, so it may name every
  closed socket's owner and give `in part` where Advanced gives `held` (changed 2026-11-29, before any run: the first
  rule asked the same result too).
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
- **The shared cache**, as the tools apply it (`GapsCache`; written word for word on 2026-11-29, before any run). A
  trial is *valid-looking* when it passes every validity rule above but the probe's own flow (and the peer's under a
  UID of the system). In such a trial:
  - in a block of the kind `answer`, the probe's window holds no DNS flow at all (the probe's first lookup on a new
    network reached no VPN: the cache outlived its network);
  - on Android 11 and later, the probe's window holds a flow under the peer's UID, or the peer's window one under the
    probe's (an owner other than the app that asked);
  - on Android 11 and later, the probe's window holds no flow under the probe's UID but one under a UID of the system
    (below 10000);
  - in a `zero` block, a valid trial whose peer's window holds no flow under the peer's UID: one under a UID of the
    system there is a trigger as an owner other than the app that asked (Android 11 and later), and none at all as an
    answer of time to live 0 served from the cache.
  In a block of `normal` answers, a peer's window with no flow of the peer but one of a UID of the system is an
  exclusion (the validity rules), not a trigger. On Android 10, a flow under UID 1051 is the app's own lookup (above),
  so none of the owners' triggers applies there. The variant of an app left out of the tunnel is not set up in M1, so
  it is no trigger.
- **G5:** any condition without adb's grant (as installed, with hidden APIs opened, or the probe instrumenting
  itself as installed) that opens every app's history with the fixture present; `startWatchingActive` reporting the
  fixture or any other app; the own history (`scope=own`) naming more than one UID. The instrumented call over adb,
  and the probe instrumenting itself with the grant, are the code's documented exception for an instrumented caller
  (route 1), never triggers.
- **G4:** a read of the fixture that `cmd appops get` does not record at all; a group's page that names, at or after
  the fixture's read, an app it did not name before, while it does not name the fixture (the read credited to
  another app). A group whose page could not be dumped, before or after the reads, is unknown: never read for this
  trigger (changed 2026-11-29, before any run).

**The stop rule.** The tools refuse to give the run's rows and say which trigger held. `lab/run.sh` then moves the
run's directory to `build/gaps-hold/` (ignored by git), and writes its ledger line there, not in the public
ledger. No row, commit or issue names it. The coordinator writes a brief in the strategy repository's private notes
and tells the maintainer (decision 4, route 2); the other parts of M1 go on. A held attempt enters the public
ledger, with its date, when the finding is published or moves to route 1.

## The quiet gate (timing runs)

- **Thresholds:** the one-minute load at most 2.0 before boot, and processes other than the run's own at most
  100 % of one thread (the sum of their CPU use over one second). The run's own are the emulator and its children,
  the script and everything it started (adb's calls, the lab's server, logcat). The adb server is not: it serves
  every device on the computer, another lane's phone too, so its use counts as the others' (changed 2026-11-29,
  before any run: the first rule counted it as the run's own).
- **Before each boot** (until 2026-12-21; below): two samples in a row, five seconds apart, within both thresholds.
  Otherwise the run samples again every 60 seconds, for at most 20 minutes, then refuses before it makes the boot's
  directory (the ledger says `refused`, and names the boot).
- **Around every timing phase** (each step of `short-lived` and of the resolver, each block of the cache): a sample;
  if it is above 100 %, a second one five seconds later; two above in a row make the boot `quiet no`. The boot
  stops, and **that boot is run again**, on a fresh emulator, at most twice: the boot that was not quiet has its
  ledger line (`quiet-no`, "made again"), is checked for triggers as any boot that ends part-way, and stays under
  `build/gaps-runs/<run>/not-quiet/`, out of the run and its rows; a third `quiet no` of the same boot ends the run,
  which is run again (changed 2026-11-29, before any run: the first rule ended the run at once). Whether a boot is
  quiet does not depend on its result, so making it again selects nothing.
- **`run.txt` records** `quiet_threshold load1<=2.0 other<=100%` (from 2026-12-21, `quiet_threshold cores<=100%`,
  below), each sample as `quiet_<label> load=… other=…%` (from 2026-12-21 led by `cores=…%`),
  and `quiet yes` or `quiet no`. `GapsRows` refuses a timing M1 run without `quiet yes`; the 2026-11-14 runs, which
  have no such line, are read as they were.
- A `smoke` run records the gate's samples and never stops on them.

**Corrected on 2026-12-21, at the maintainer's word, before M1's last timing row (the cache on Android 17) runs.**
Its attempts were refused for 12 hours on 2026-12-17 and 18, and again on the morning of 2026-12-21, by the load and
the machine-wide others' thresholds (the ledger's `refused` and `quiet-no` lines of those days), while other projects
built and tested on the same computer: 24 threads (12 cores, two threads each), of which the run holds its emulator to
8 with `taskset` (`--cores`). The gate above judges the whole machine's use, most of which never touches the
emulator's CPUs. From this day it judges what runs on them:

- **The emulator's scope:** a timing run starts its emulator in a transient scope of its own, under the user's
  service manager, with CPU weight 10000 (cgroup v2's `cpu.weight`, 100 by default), so that its own use can be read
  exactly. The weight ranks the scope only among its siblings, the user's other app units; against the system's
  services, containers among them, the slices above decide, 100 against 100, so it is no protection. The run reads
  the weight back and stops if it is not 10000 (`quiet_scope cpu.weight=…` in `run.txt`), and refuses before it
  starts when the user's service manager makes no scope.
- **The threshold:** at every check, the use of everything but the emulator on the emulator's CPUs (the list given to
  `--cores`) since the check before: the CPUs' whole use in `/proc/stat` (every column, niced work included) less the
  scope's own (its `cpu.stat` `usage_usec`; the emulator runs on those CPUs alone), over the time between the two
  checks, at most 100 % of one thread: the first gate's figure, held to the CPUs the emulator runs on. A reading that
  cannot be made (a CPU or the scope unread, no time between) is never within it. The checks are where they were
  (around every step of `short-lived` and of the resolver, at each block of the cache) and one more after the cache's
  last block, so that every block is read; the first check of a boot sets the start and judges nothing. One reading
  above makes the boot `quiet no`, with the consequences above; no second sample is taken, since the reading covers
  the whole phase. Before boot the run no longer waits: the computer is read and recorded.
- **Recorded, not judged:** with every reading, the share of the emulator's threads' runnable time spent waiting for a
  CPU (`/proc/<tid>/schedstat` over the scope's threads: `wait=… run=… threads=…`), the one-minute load, the CPU of the
  processes other than the run's own over the whole machine (the gate before this correction), and the use of the
  emulator's CPUs' SMT siblings outside the list (`siblings`; none when the list holds both threads of each core).
- **Why not the waiting:** a second form of this correction, committed the same morning, judged the emulator's
  waiting share, at most 5 %. Its smoke boots read 37 to 87 % on the default cores 16-23, among other projects'
  containers pinned to CPUs of the emulator and its siblings (`20261221T081704Z`), and 24 to 68 % on the reserved
  cores below (`20261221T085152Z`), where everything else used 0.2 to 0.6 of a thread with no emulator: the waiting is
  mostly the emulator's own threads (about 300: 4 virtual CPUs, software rendering, input and output) waiting for
  each other on its 8 CPUs, which a quiet computer has too, so a limit on it cannot tell the others' slowing apart.
  It ran no counted attempt.
- **What it leaves out:** the memory's bandwidth and the processor's shared cache, which work on other CPUs also uses.
- **The cores of the cache on Android 17:** the maintainer reserved physical cores 8-11 (CPUs 8-11 and 20-23, both
  threads of each core) for this row, and the other projects' pinned work moved off them; the row runs with `--cores
  8-11,20-23`. The timing rows before it ran on 16-23, one thread of each of 8 cores, their siblings idle on the quiet
  computer the first gate required; `run.txt` records the cores of every run.
- **A first form of this correction**, committed the same morning and never published, judged the others' use at
  normal priority on the emulator's threads and their siblings. Its review found that it undercounted when the run
  itself is niced (the queue's shell was at nice 5) and that its premise, that the kernel weighs niced work far below
  the emulator, does not hold between cgroups, where each unit's weight decides. Its one attempt
  (`20261221T075558Z-carried-by-system-api37-cache`) was stopped in its first boot and counts for nothing.
- **Which rows:** the timing rows run before this day (short-lived and the resolver on Android 10 to 17, the cache on
  10 to 16) ran under the first gate and keep it; the cache on Android 17, and any timing run from this day, runs
  under this one, and its `run.txt` says which (`quiet_threshold`). The rows' rules, exclusions and controls are
  unchanged.

## The ledger

Every attempt is recorded in [ledger.csv](ledger.csv), refusals and `quiet no` included, by `lab/run.sh` at its end and
by `lab/promote.sh`. An attempt is one run, all its boots: a boot that fails or is refused ends the run, and a boot
that is not quiet is made again (its own line) until its third time; the line's detail names the boot and its
observer. One line per event, never edited afterwards:

| Column | What it holds |
|---|---|
| `when` | the event's time, UTC, `YYYY-MM-DDTHH:MM:SSZ` |
| `attempt` | the run's name, `<UTC time>-<behaviour>-api<api>[-<parts>]`, the same in every line of one attempt |
| `behaviour`, `api`, `parts` | what was run (`-` where a behaviour has no parts) |
| `purpose` | `m1`, `third` (a third run of a timing row), or `smoke` (a test of the tools, never promoted) |
| `network_apk_sha256` | the build of Advanced, or `-` |
| `event` | `refused` (before the run's or a boot's directory: the machine's rule, the quiet gate, a port in use), `failed` (a step of a boot failed, or the rows refused), `quiet-no` (a boot made again, or the run's end at its third), `done` (raw output and rows under `build/gaps-out/`), `promoted` (copied into `runs/`), `not-promoted` (its checks failed); `held` only in `build/gaps-hold/ledger.csv` |
| `detail` | a short reason: the stage that failed, the gate's sample, or the check that refused |

## What M1 cannot claim

- **A repeat, not a replication:** the boots and any later run use the same computer, scripts and team. `replicated` is for an
  outside lab's run.
- **Trials within one boot are not independent:** the interval over boots allows for each boot as a cluster, with 5
  clusters of each observer; the networks within a boot of the cache's `answer` kind are not modelled apart.
- **Observers:** both are the project's own; the reference observer is independent of Advanced's engine, not of the
  team, and it serves only the rows above. The rows it does not serve rest on Advanced alone.
- **Coverage:** x86_64 Google images only, no Android 13.
