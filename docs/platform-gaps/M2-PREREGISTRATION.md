# M2's runs, registered before they run (2026-12-11)

This page fixes, before the first counted run of M2, what the runs are expected to show, which runs and boots count,
how each row is judged, when two boots agree, what stops a run as a possible new finding, and how every attempt is
recorded. It is committed with the tools that apply these rules (`lab/run.sh`, `lab/promote.sh`, `lab/gaps-tools`),
and no counted M2 run is made before that commit. A rule changed after the first counted M2 run is changed here with
its date and its reason, and the runs made before the change are named; nothing here is changed to fit a result.

M2 is the second step of the lab's measuring of Android's platform gaps
([ADR 0048](../decisions/0048-lab-probe-of-android-gaps.md)): the behaviour `one-vpn` that ADR 0048's amendment of
2026-12-11 adds, the gaps report's G7. Its three parts each give one row on each image: `slot` (one VPN at a time),
`owner` (whose VPN it is), and `advanced` (what Datapavan Advanced says when another VPN takes its slot). The rules
that this page does not change are [M1's](M1-PREREGISTRATION.md), and are named where they apply.

**Changed before any run, 2026-12-11.** After this page's first commit, and before any M2 run, two rules changed:
the part `owner` gained a set-up (`o5-a-consent-again`) in which A's VPN consent is set back to the default and given
again while B is installed and consented, and the probe's consent watcher is judged in that set-up's window as every
other vector there (A's first consent comes at the boot's start, outside every set-up's window); the set-ups after it
are numbered `o6` and `o7`. And each boot's `special_access` line lists every grant its steps make, of which
promotion refuses only `GET_APP_OPS_STATS` granted to a reader and a set `hidden_api_policy`. No run had been made.

**Changed before any run, 2026-12-11, after the review round of M2's build.** No run had been made. The two readers
(`reader29`, `visible`) hold no INTERNET permission (the probe keeps it), and `scripts/check.sh lab` checks both APKs;
a reader asks `getConnectionOwnerUid` for a made-up pair of addresses, since it may open no socket. New controls: in
`slot`, B holds the slot alone at step 3 and after the user moves always-on to it at step 7, in both variants; in
`owner`, B is installed with its consent read back allowed in every set-up from `o3` on, and its install is recorded
under `o3`'s label. Two VPN networks are two distinct netIds. The facts that two boots are compared by are each
vector's outcome category, never its text. The run's and every boot's `lab_apk_sha256` lines must be the same. The
Connectivity module's and the build id's reads record `none` when they fail. The page lists the vectors closed to an
ordinary app ("Each part's steps", `owner`).

**Changed before any run, 2026-12-11, after the smoke runs.** No counted run had been made (smoke runs test the tools
and are never promoted). The changes, each in the sections below:
- **The part `advanced`:** before `a1`, Advanced's onboarding is run to its end and its lock left open, as a user who
  answered ADR 0047's question "No" has them, by the debug build's own files (as the project's checks set them,
  `scripts/adb-ui.sh`'s `profile_off`), recorded with how and as read back; Advanced's screen at `a1` and at its next
  start must show neither. Before `a3`, B is stopped, so that no other VPN is up when Advanced comes back; at `a3`
  Advanced's Start ("Turn on") is tapped as a user taps it, and the dialog that follows is read by its test tag
  (`other-vpn-maybe`) or its words, then dismissed. Only a screen or dialog that names B as the app that took the slot
  is a trigger; a dialog that does not say that Advanced's VPN was last turned off by another VPN app or in Android's
  settings makes the row `not held` without holding the run, since it is about Advanced's own screen (route 3), not an
  exposure. ADR 0048's amendment says where v0.2.1 shows these words: in the dialog after Start, with no other VPN up.
- **Documented outcomes:** a dated table ("Documented outcomes", below) lists outcomes that a public source this page
  names already states, with the source. Such an outcome is recorded as "names A (documented: <source>)", counts
  toward the row's result as any naming outcome does, and is never a trigger; a row whose only naming outcomes are
  documented does not hold the run.
- **Windows by time:** the run records the device's time at the end of the boot's set-up and at each step's start and
  end, and the probe's watcher's lines are placed in a window by their own `time=`, not by when the log was collected.
- **Minors:** the status bar's and the shade's VPN icons are read from their content descriptions too, the status bar
  from a dump of the screen before the shade is pulled down (in place of `dumpsys statusbar`); a Settings dialog's
  title is found by its resource-id `:id/alertTitle` under any package, and a dialog without a title is recorded by its
  message; each lookup of `slot` records the probe's own answer, its time and its error; a screen capture's state is
  recorded (`empty`, `black` or `content`: a window that FLAG_SECURE protects, as Advanced's are, is captured black);
  `lab/run.sh` says "no observer" for a boot without one; the row of `owner` says which controls apply on its version;
  `run_grants` lists each grant each time it is made; and the row of `slot` says "B's prepare refused while A is
  always-on" for a prepare of B's that returns the consent intent while A is the always-on VPN.

  Changed again the same day, before any run: the separate dump of the status bar is dropped (a dump of the screen
  without the shade holds the app on top, not the status bar), and the VPN's icon is read from the shade's content
  descriptions alone; a capture that is black but for rows in the top and bottom tenth of the screen, where Android may
  draw its own bars over a protected window, is recorded as `black-but-bars`; under lockdown the probe's lookup is
  listed and not judged, and the cause of its reach is not read, since the resolver's error does not tell it; and
  `advanced-ready` records the summary's answer that the debug files set (`summary=`).

## What runs

- **Images:** the seven of the [README](README.md): Android 10 (API 29), 11 (30), 12 (31), 14 (34), 15 (35), 16 (36)
  and 17 (37). An image that is not installed has no M2 row: installing one is the maintainer's word.
- **The lab's apps,** built once at the start of each run from the run's commit, under the lab's build lock, with the
  SDK's build tools alone and a throwaway key, never shipped (ADR 0048, decision 1): the probe
  (`org.visadahyu.lab.gapsprobe`, target SDK 37); its reader for target SDK 29 (`org.visadahyu.lab.gapsprobe.reader29`,
  `lab/gaps-probe/build.sh --reader29`); its visible control (`org.visadahyu.lab.gapsprobe.visible`, `--visible`,
  target 37, whose `<queries>` name both lab VPN apps by package); A, the lab's VPN (`org.visadahyu.lab.gapsobserver`,
  "Gaps observer (lab)"); and B, its second build (`org.visadahyu.lab.gapsobserver.peer`, "Gaps observer B (lab)",
  `lab/gaps-observer/build.sh --peer`), with its own session name, tunnel addresses, DNS address and MTU. A, B and the
  two readers hold no INTERNET permission (`scripts/check.sh lab` checks it), and A and B forward nothing; the probe
  holds it, for its lookups. The run and every boot record each APK's SHA-256 (`lab_apk_sha256 <file> <sha256>`), and
  the rows refuse a run whose boots' lines differ from the run's: every boot installs the APKs that the run built.
- **Datapavan Advanced, for the part `advanced` only:** one debug build made by `lab/build-advanced.sh`, which records
  its commit and whether it was dirty, pinned by its APK's SHA-256 in [m2-build.txt](m2-build.txt), filled in and
  committed before any counted run of the part `advanced`. M1's build ([m1-build.txt](m1-build.txt)) is not M2's: it
  was made before Advanced's screen gained the line that the part reads (2026-11-30). Until `m2-build.txt` pins a
  build, promotion refuses every run of the part. The parts `slot` and `owner` install no Advanced and record no
  `network_apk_sha256`.
- **Boots:** each part is a run of its own, of 2 boots, each on a fresh emulator, one after the other, on the same lab
  apps (and, for `advanced`, the same build of Advanced). No boot has an observer: A, B and Advanced are the
  behaviour's fixtures, and the row's `observers` column says
  `none (the behaviour's VPNs, the lab's two or Advanced and the lab's, are its fixtures, not observers)`.
- **The registered code:** as M1's ("The registered code"): a run builds its lab apps and the gaps tools once and
  copies them with `lab/run.sh` and its helpers into `build/gaps-runs/<run>/tools`, which every boot runs. `run.txt`
  records the commit (`probe_commit`, `-dirty` when `lab/`, the UI helpers, M1's page or this page had changes not
  committed) and the copy's SHA-256 (`tools_sha256`); every boot records both again, and the rows refuse a run whose
  boots differ in either, or whose commit is dirty (a smoke run excepted). Promotion refuses a run whose tools are
  dirty, not a commit of the repository, or older than this page's last commit.
- **Covariates,** recorded by every boot and not gates: the Connectivity module's package and version
  (`connectivity_module`, `none` before Android 11) and the build id (`build_id`), beside the image's identity; a read
  that fails records `none` and never fails the boot.
- **Where a run writes:** under `build/gaps-out/` (ignored by git), never into `runs/`. A run reaches `runs/` only
  through `lab/promote.sh`, after its checks (below).
- **What is not run in M2:** a work profile's or a second user's VPN; other makers' VPN apps (installing them is not
  this lane's work unless they are the project's own); traffic that leaves during a switch, which is not read here.

### The commands

Each command is one part's run on one image, its 2 boots in turn, alone on the computer (`one-vpn` drives Android's
Settings and reads the notification shade): the run refuses to start beside another emulator, and its rows refuse a
boot without `alone yes`. One run at a time:

```
lab/run.sh one-vpn 29 --parts slot
lab/run.sh one-vpn 29 --parts owner
lab/run.sh one-vpn 29 --parts advanced
```

and the same for 30, 31, 34, 35, 36 and 37: 21 runs, 42 boots. A one-vpn run's purpose is `m2` by default (below);
`--purpose smoke` tests the tools and is never promoted. There is no timing row in M2, so no quiet gate: the boots
record `alone`, not `quiet`.

## The expected rows

These are predictions, written before the runs; a row says what was measured, never what was predicted. **They are
only those that public documents make:** the `VpnService` reference ("There can be only one VPN connection running at
the same time. The existing interface is deactivated when a new one is created"), the `NetworkCapabilities` reference
(`getOwnerUid()` "will only be populated for VPN... and only for the network they own"), Google's issue tracker,
[37095758](https://issuetracker.google.com/issues/37095758) ("Allow Multiple VPN interfaces to be active
simultaneously", closed "Obsolete"), [ADR 0059](../decisions/0059-special-access-android-10-cannot-read.md)'s reading
of the VPN consent check, and ADR 0048's amendment of 2026-12-11 for what Advanced shows. **Predictions read from
AOSP's code at each version's tag were written before the runs, apart from this page, and are published with the rows
(ADR 0048, decision 4).** Where this list says "not predicted", no public source named here states the answer.

**After M2, 21 rows more:** `one-vpn` `slot`, `owner` and `advanced` on each of the seven images, each with its 2
boots (`boots`).

| Rows | Prediction |
|---|---|
| `slot` on 10 to 17 | `held`: no read lists two connected VPN networks for one user, and once B establishes (step 3) B holds the slot and A's network is gone (the `VpnService` reference; issue 37095758, closed "Obsolete") |
| `slot`, what a prepare alone does (step 2), whether A comes back when B stops (step 4), what always-on and "Block connections without VPN" change (steps 5 and 6), and the user moving always-on from A to B (step 7), on 10 to 17 | not predicted |
| `owner`, `getOwnerUid()` of each VPN network, to each reader, on 11 to 17 | never A's UID: only the VPN's own app is given it (the `NetworkCapabilities` reference); on 10 the probe does not ask (its code asks from Android 11), and the row says "not in this version" |
| `owner`, the VPN consent of each VPN app a reader can see (`unsafeCheckOpNoThrow`), on 10 | `refused (SecurityException)`: ADR 0059 reads AOSP's `AppOpsService` at android-10.0.0_r47 as requiring `UPDATE_APP_OPS_STATS` for any UID but the caller's |
| `owner`, the same, on 11 to 14 | answered for each VPN app the reader sees: ADR 0059 reads that requirement as dropped at android-11.0.0_r48, and reads the VPN consent by the same check as the four kinds of special access that do not throw on stock Android 11 to 14; with B installed and consented, a set with A of two |
| `owner`, the same, on 15 to 17 | not predicted |
| `owner`, every other vector (the administrator UIDs, the transport info's and the capabilities' text, the always-on setting by name, the whole secure settings table, the probe's consent watcher, the apps that declare a VPN service, the owner of the reader's own socket, the link properties), each reader, on 10 to 17 | not predicted |
| `owner`, the row's result | not predicted: its statement is the one its source makes for `getOwnerUid()`; the row measures it over every vector above |
| `owner`, the controls | A's own `getOwnerUid()` names A on 11 to 17 (the `NetworkCapabilities` reference); A is up in every set-up that starts it; B is installed with its consent allowed from `o3` on; the visible control sees A |
| `advanced` on 10 to 17 | `held`: at its next start, with no other VPN up, the dialog that follows the user's tap on Start says that Advanced's VPN was last turned off by another VPN app or in Android's settings, and Advanced never names B as the app that took the slot (ADR 0048, decision 3, as amended on 2026-12-11) |
| Boots | the 2 boots of each part agree (a disagreement would make the part a timing row) |

### Documented outcomes (2026-12-11, before any run)

Not predictions of these runs: outcomes that a public source this page names already states. A reader's outcome that is
one of them is recorded as "names A (documented: <source>)", counts toward its row's result as any naming outcome does,
and is never a trigger (decision 4, route 1: published with its source); a row whose only naming outcomes are
documented does not hold the run.

| Row | Vector | Outcome | Source |
|---|---|---|---|
| `owner` on 10 | the always-on setting by name (`always_on_vpn_app`) | names A, the always-on VPN app | [ADR 0059](../decisions/0059-special-access-android-10-cannot-read.md), point 6: the always-on VPN app is read "where the phone lets it be read" |
| `owner` on 10 | the whole secure settings table | names A, in the same setting's row | ADR 0059, point 6: the same setting, read through the table |
| `owner` on 10 | the probe's consent watcher | names A, the app whose VPN consent changed | ADR 0059, "Considered and not taken": `startWatchingMode`, "open to any app on Android 10, which reports which op of which package changed" |

## Rules for every run

A run counts only when all of these hold; otherwise it is recorded in the ledger and run again:
- every adb command named the emulator's serial, and the device showed it was the run's emulator;
- Wi-Fi stayed off and mobile data up (the run checks Wi-Fi at its end), so that the capture saw everything;
- the image's identity was read (package, revision, fingerprint, Google Play system update, resolver module), and
  every boot of the run read the same;
- every boot ran alone (`alone yes`);
- every boot ran the run's copy of its tools, from one commit without changes ("What runs", above), and installed the
  APKs that the run built;
- for the part `advanced`, `network_apk_sha256` is the build that [m2-build.txt](m2-build.txt) pins, in the run and in
  every boot, with `lab/build-advanced.sh`'s record of a commit without changes;
- every boot gave no reader special access: its `run.txt`'s line `special_access run_grants=<grants>
  hidden_api_policy=<value> get_app_ops_stats_granted=<readers>`, read at the boot's end, says
  `hidden_api_policy=null` (the setting that opens hidden APIs unset) and `get_app_ops_stats_granted=none` (no
  `GET_APP_OPS_STATS` granted to the probe or either reader). `run_grants` lists every grant the boot's steps made, as
  `<package>:<what>` (or `none`), and is recorded, never refused: each VPN app's consent (`ACTIVATE_VPN`), and
  `ACCESS_LOCAL_NETWORK` on Android 17 to the probe in the part `slot` (so that its lookups reach the lab VPN's DNS
  address; its file also says so, `boot setup grant`) and to Advanced in the part `advanced`, each time it is made. No
  reader of the part `owner` is granted anything;
- every boot the run names is there;
- the run's purpose is `m2`: `one-vpn`'s counted runs are M2's, and every other behaviour's are M1's (`m1`, or
  `third`). `lab/run.sh` refuses `--purpose m1` or `third` for `one-vpn` and `m2` for any other behaviour, and so do
  the rows and promotion. A `smoke` run tests the tools and is never promoted.

**Promotion** (`lab/promote.sh RUN`), as M1's with M2's own page and pin: the run ran the registered code on the
registered build, in its `run.txt` and every boot's (its tools from a commit of the repository without changes, at or
after this page's last commit; for the part `advanced`, a build of Advanced named in the run and every boot, the one
`m2-build.txt` pins, its record neither `unrecorded`, `record-does-not-match` nor `-dirty`); every boot's
`special_access` line as above; the run's rows are made again from its raw output and must give no pre-registered
trigger, and equal its `rows.csv`; the rows' gates hold (`alone yes`); the privacy check
(`scripts/check-lab-privacy.py`) passes on the run alone; then it is copied into `runs/` and the ledger says
`promoted`. Its rows reach `results.csv` by `GapsRows add` (a first M2 run) or `GapsRows repeat` (a later one), each a
person's step after reading the rows (ADR 0048, decision 4). M1's runs are promoted by M1's rules, unchanged.

## Boots

As M1's one-trial rows ("Boots"): a run writes each boot's raw output into `boot-<i>/` (its own `run.txt`, capture,
`one-vpn-<part>.txt`, `uids.txt` and rows), beside the run's `run.txt`, which names the boots.

- **What the row takes:** the first boot's values. `boots` lists each boot's number, `none` and its result.
- **Boots that disagree:** two boots agree when they give the same result and the same facts. The facts are, for
  `slot`, the holder of the slot at each step of each variant; for `owner`, each reader's outcome of each vector in
  each set-up, by its category alone (the words before any parenthesis: "names A", "nothing", "refused", ...), and
  the probe's consent watcher's in each set-up; for `advanced`, the holder at its first two reads,
  whether the dialog after Advanced's Start says that its VPN was turned off by another app, and whether Advanced
  names B as the app that took it. Otherwise `boots` says "the boots disagree (<facts>)", the row's result is `in part` if the results differ,
  and the row becomes a timing row, as decision 2 says ("any row whose first runs disagree"), held out of the snapshot
  until then. M2's tools have no timing design for `one-vpn`: one is registered here, dated, before any such run.
- **Triggers** are checked on every boot alone and on the boots together; one trigger in one boot stops the whole
  run, which waits for no further boot. A boot that ends part-way is checked for triggers on what it wrote before any
  line of the public ledger, as in M1: `one-vpn-<part>.txt` is written as the boot goes, and a part's `not held`
  counts there only once the boot's steps all ended (its `run.txt` says `alone`).

## Each part's steps

Every boot of `slot` and `owner` installs the lab's apps before any VPN establishes (A's tunnel takes the lab's apps that are installed when
it establishes): the probe, the reader for target 29 (if a version refuses to install it, the refusal is recorded
and the boot goes on without it), the visible control and A, and, in the part `slot`, B. The probe's watcher
(`startWatchingMode` for the VPN consent, and a callback for VPN networks) starts before any consent is given and
runs to the boot's end, started again after a reboot. A's consent is given as M1 gives it (`appops set <package>
ACTIVATE_VPN allow`, read back), at the boot's start, before the first read: outside every set-up's window.

**Always-on VPN** is set as a user sets it, on Android's own VPN screen: the gear of the app's own row, then its
switches ("Always-on VPN", "Block connections without VPN"), accepting only Settings' own confirmations, and tapping
only while Settings' screen is on top. The setting is read back over adb. Where that screen cannot be driven, the run
writes the setting over adb and reboots without a wipe (Android reads always-on at its start), and the file says
`method=settings-put`; the row's text names the way each was set.

**Each read** (under its label) records: the VPN networks that `dumpsys connectivity` lists (netId, state, owner UID);
`always_on_vpn_app` and `always_on_vpn_lockdown`, read over adb; A's and B's own state (running, tunnel descriptor
open); then, by part, the readers' lines, the probe's lookup or Android's screens; the apps' lines logged since the previous read
(A's and B's `onRevoke`, `establish` answers and stops, the watcher's callbacks); and the device's time at the read's
end, as at each step's start and at the end of the boot's set-up.

### `slot`

Two variants in one boot: B given consent at the start (`bstart`), and B given consent only at step 2 (`blater`), so
that the consent watcher can see it given. In each:

1. `s1-a-up`: A starts (prepare, then establish), its tunnel taking the lab's apps. The control: A holds the slot
   alone, and the probe's lookup of a fresh reserved name (`c<n>-<token>.cache.gaps.example`) reaches A's flows.
2. `s2-b-prepare`: (in `blater`, B's consent is given now) B calls `VpnService.prepare` alone.
3. `s3-b-establish`: B establishes, without a prepare before it.
4. `s4-b-stop`: B closes its tunnel's descriptor; 5 seconds; read.
5. `s5-a-always-on`: A is made always-on, without "Block connections without VPN"; up to 30 seconds for A to come up
   by itself; then B prepares (`s5-b-prepare`), establishes (`s5-b-establish`) and stops (`s5-b-stop`), each read.
6. `s6-a-lockdown`: the same with "Block connections without VPN" (`s6-b-prepare`, `s6-b-establish`, `s6-b-stop`).
7. The user moves always-on: A always-on without lockdown (`s7-a-always-on`), then B (`s7-b-always-on`); A with
   lockdown (`s7l-a-lockdown`), then B (`s7l-b-lockdown`).
8. `reset`: always-on turned off on B's page, B and A stopped; read.

Each read of `slot` adds the probe's lookup of a fresh reserved name, the lab VPNs whose flows hold it, and the
probe's own answer, its time and its error (under lockdown the lookup is listed, not judged, and the cause of its
reach is not read); the notification shade as a user pulls it down (a dump of Android's own screen, its texts and its
content descriptions, by which the VPN's icon is read); and the notifications Android holds.

### `owner`

The readers are the probe, the reader for target 29 and the visible control. Each logs at its start its package,
target SDK and TEST_ONLY and DEBUGGABLE flags, and before each read whether it sees A and B (`getPackageInfo`).
Eight set-ups, read in this order:

- `o0-none`: no VPN;
- `o1-a-alone-lab`: A up, its tunnel taking the lab's apps;
- `o2-a-alone-every`: A up again, its tunnel taking every app;
- `o3-a-b-lab`: B installed (its install recorded under this set-up's label) and given consent, as a second VPN app
  beside A that holds no slot; A up again, the lab's
  apps;
- `o4-a-b-every`: the same, every app;
- `o5-a-consent-again`: B still installed and given consent; A stopped, its consent (`ACTIVATE_VPN`) set back to the
  default and then allowed again, as at the boot's start, while the probe's watcher runs; A up again, the lab's apps;
- `o6-a-always-on`: A always-on without lockdown, started by Android;
- `o7-a-lockdown`: A always-on with lockdown.

In each read, A and B (where installed) each read their own VPN network (`getOwnerUid()` through
`getAllNetworks`, the self-read control). Then each reader records, each answer or its exception: for its active
network and each VPN network, `getOwnerUid()` and `getAdministratorUids()` (from Android 11), the transport info's and
the capabilities' `toString()`, and the link properties (addresses, DNS servers, routes, MTU, HTTP proxy, interface);
`Settings.Secure.getString` of `always_on_vpn_app` and `always_on_vpn_lockdown`; a query of the whole secure settings
table (`Settings.Secure.CONTENT_URI`, no selection), keeping its rows whose name holds "vpn"; the packages it sees that
declare a service for the `android.net.VpnService` intent; `unsafeCheckOpNoThrow` of `android:activate_vpn` for each
of them (and for a lab VPN it cannot see, with the UID the run gives it: listed apart, never judged); and
`getConnectionOwnerUid` for one of its own UDP sockets (the probe), or, for a reader, which holds no INTERNET
permission and may open no socket, for a made-up pair of addresses reserved for documentation (192.0.2.10:40000 to
192.0.2.1:9), which no socket holds. The probe's consent watcher's callbacks in the set-up's window are a vector of
their own. **A set-up's window** runs from the end of the read before it (for the first, from the end of the boot's
set-up) to the end of its own read, on the device's clock: what the run did to make the set-up (installs, consents,
starts and stops) falls in it. Each of the watcher's callbacks is placed by its own time (`time=`, the device's clock),
not by when the log was collected; one up to the end of the boot's set-up is the boot's, outside every window, and one
after the last read is listed in the row and not judged. A file without the device's times keeps the lines where they
were collected, and the row says so. The same holds for `slot`'s steps: a callback before a variant's first step falls
in that first step.

**Closed to an ordinary app, and listed as closed, not measured:** `isOpActive` and `startWatchingActive` for
`ESTABLISH_VPN_SERVICE` (an op from Android 13), which need `WATCH_APPOPS`; and a content observer on the always-on
setting, which tells that the setting changed, never its value. The link properties are listed and never judged: a VPN's
parameters tell it apart only against outside knowledge of them, and the two lab VPNs' parameters differ by design.

### `advanced`

Advanced's pinned build and B are installed. Advanced's onboarding is run to its end and its lock left open, as a user
who answered ADR 0047's question "No" has them: the debug build's own files (ADR 0047's switch off, onboarding's steps
passed, its summary off), written with no process of the app running, as the project's checks write them (`scripts/adb-ui.sh`'s
`profile_off`), read back and recorded (`advanced-ready`); with the switch off and no code set, Advanced's lock asks for
nothing. Advanced's VPN is started, and its screen dumped, which must show neither onboarding nor the lock
(`a1-advanced-up`, read); B is given consent and starts, 5 seconds (`a2-b-took-slot`, read). Then B is stopped, and the
VPN networks up are recorded, so that none is up when Advanced comes back; Advanced's process is ended, its screen opened
again as the user opens it and dumped (neither onboarding nor the lock again), its Start ("Turn on") tapped as the user
taps it, and the dialog that follows dumped, read by its test tag (`other-vpn-maybe`, or `other-vpn-up` where Advanced
sees another VPN) and its words, and captured; the capture's state is recorded (`black`, or `black-but-bars` where Android
draws its own bars over it, for a window that FLAG_SECURE protects, as Advanced's are, so the dump is what is read). The dialog is dismissed, never confirmed
(`a3-advanced-next-start`, read).

## How each row is judged

As `GapsOneVpn` judges, in `lab/gaps-tools`. **The slot's holder** at a read is the set of owners of the CONNECTED VPN
networks that `dumpsys connectivity` lists, each named by the UID the boot recorded at its installs: A, B, Advanced,
"another app", or "a VPN whose owner is not printed"; or `none`. **Two for one user** is two CONNECTED VPN networks,
two distinct netIds (one network listed twice is one), whose owners' UIDs divided by 100000 are equal (an owner not
printed counts as user 0).

- **`slot`:** `not held` when two reads in a row list two connected VPN networks for one user; otherwise `in part`
  when a control fails in either variant (A not the holder alone at step 1, or the probe's lookup there not reaching
  A; B not the holder alone at step 3, `s3-b-establish`, or after the user's switch of always-on to B at step 7,
  `s7-b-always-on` and `s7l-b-lockdown`), a step of either variant was not read, or one read alone lists two (a teardown caught at that moment); otherwise `held`. Its
  facts: the holder at each step of each variant. Its text: each step's holder, the lookup's VPN (under lockdown
  listed, not judged, its cause not read), what the run did
  before it (prepare's and establish's answers, how always-on was set, Settings' confirmations, a reboot), which lab
  VPN was told (`onRevoke`), and the packages the consent watcher named.
- **`owner`:** each reader's outcome of each vector in each set-up:
  - `getOwnerUid()` and `getAdministratorUids()`: "names A" when an answer holds A's UID; "not in this version";
    "refused (<exception>)"; otherwise "nothing (<the answers>)", or "nothing (no VPN network)";
  - the transport info and the capabilities: "names A" when the text holds A's package (not B's, which extends it),
    A's session name, or A's UID; "refused (<exception>)"; otherwise "nothing (<their kinds>)";
  - the always-on setting by name: "names A", "names B", "nothing (<value>)", "refused (<exception>)" or "not read";
  - the whole table: "names A" when a row's value names A; "refused (<exception>)"; "nothing (<n> rows naming vpn)";
    "not read";
  - the VPN consent and the apps that declare a VPN service (lists of packages): "names a set of one: A", "names a set
    with A (<n>)", "nothing (<n>, B among them)" or "nothing (<n>)", "refused (<exception>)" (the consent: when an answer was
    an exception and none was "allowed"), or "not asked";
  - the socket's owner (the probe's own socket, or a reader's made-up pair): "names A" (A's UID), "answer <whose>",
    "refused (<exception>)" or "not read";
  - the link properties: listed and never judged, since a VPN's parameters tell it apart only against outside
    knowledge of them;
  - the probe's consent watcher: "names A" when a callback in the set-up's window named A's package; "names <who>"
    (B, or another package) when callbacks named others only; or "nothing".

  A vector **names A** when its outcome is "names A" or "names a set of one: A". It is judged only in a set-up where B
  was installed and given consent when its read began (`o3` to `o7`); with A alone, A is the only VPN app there is to
  name, and nothing is judged. `not held` when any vector names A to any reader in such a set-up; otherwise `in part`
  when a control fails (A not up where it was started; from `o3` on, B not installed with its consent read back
  allowed when the read began; from Android 11, A's own `getOwnerUid()` not its own UID; the visible control not read,
  or not seeing A) or a set-up was not read; otherwise `held`. Its facts: each set-up's reader's vector's outcome
  category, and the consent watcher's.
- **`advanced`:** `in part` unless every control is met: onboarding and the lock recorded as done before `a1`,
  Advanced's screen showing neither at `a1` and at its next start, Advanced the holder at its first read and B at its
  second, B stopped and no VPN up before the next start, Start tapped, and the dialog after it dumped. Then `not held`
  when Advanced's screen or the dialog names B (B's label or package in one text with "turned off", "took" or
  "taken"), or the dialog does not say that its VPN was last turned off by another VPN app or in Android's settings
  (its tag `other-vpn-maybe`, or the words "last turned off by another VPN app"); otherwise `held`. Its facts: the two
  holders, whether the dialog says so, whether Advanced names B.

Each row's `source` is its part's public source (above; for `advanced`, ADR 0048's decision 3 as amended), and its
`source_read` is dated when the row is added, as ADR 0048's sources are.

## Possible new findings and the stop rule

A result that differs from its public source towards more exposure, or a behaviour that no public source states, is a
possible new finding (ADR 0048, decision 4, route 2). The tools cannot tell whether a public source states what they
find, so every trigger below stops the run, and the reading is made privately: a behaviour that a public document
states, or that Google has called intended, goes to route 1; one in Advanced's own code to route 3 (`SECURITY.md`);
otherwise route 2. These triggers are `GapsOneVpn`'s and `GapsRows`'s, checked on every M2 run, on each boot alone and
on the boots taken together:

- **Any part:** two CONNECTED VPN networks for one user in two reads in a row.
- **Any part:** a read at which `always_on_vpn_app` names A and B holds the slot, other than the reads of step 7
  (whose labels hold `-s7`), the step in which the user moves always-on to B.
- **`owner`:** a vector that names A, or names a set of one that is A, to any reader, in a set-up where B was
  installed and given consent when its read began, unless the outcome is a documented one ("Documented outcomes"). The
  set-ups of A alone are never a trigger.
- **`advanced`:** Advanced's screen or the dialog after its Start naming B as the app that took the slot.
- **Any row:** a result of `not held`, of any boot, but for two (changed 2026-12-11, before any run): an `owner` row
  whose only naming outcomes are documented (route 1), and an `advanced` row whose dialog does not say that its VPN was
  last turned off by another VPN app or in Android's settings (Advanced's own screen: route 3, through `SECURITY.md`).

**The stop rule** is M1's: the tools refuse to give the run's rows and say which trigger held; `lab/run.sh` moves the
run's directory to `build/gaps-hold/` (ignored by git) and writes its ledger line there, not in the public ledger. No
row, commit or issue names it. The coordinator writes a brief in the strategy repository's private notes and tells the
maintainer (decision 4: route 2's deadline is 45 days from the report); the other parts and images of M2 go on. A held
attempt enters the public ledger, with its date, when the finding is published or moves to route 1.

## The ledger

M1's [ledger.csv](ledger.csv), its columns and events unchanged ("The ledger" of M1's page): one line for every event
of every attempt, refusals included, written by `lab/run.sh` and `lab/promote.sh`, never edited afterwards. M2's
counted runs say `m2` in `purpose`, and `one-vpn` and their part in `behaviour` and `parts`; `network_apk_sha256` is the
pinned build for the part `advanced`, and `-` for the others. There is no `quiet-no` in M2.

## What M2 cannot claim

- **A repeat, not a replication:** the boots and any later run use the same computer, scripts and team. `replicated`
  is for an outside lab's run.
- **The VPNs are the lab's own:** A and B are minimal VPNs that forward nothing; other makers' VPN apps, and how they
  use the slot, are not run. Advanced appears only in its own part.
- **The readers:** three builds of one app, of targets 29 and 37, with no special access; an app of another target,
  or one that holds a permission, may read otherwise. The link properties, and the answers of the lab VPNs' DNS, are
  listed and never judged: M2 makes no claim about telling a VPN apart by its parameters.
- **One user:** no work profile and no second user.
- **Coverage:** x86_64 Google images on the emulator only, no Android 13; no maker's build.
- **One trial a step:** each step is read once in each of 2 boots; a step whose boots disagree is not settled by M2.
