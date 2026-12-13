# M3's runs, registered before they run (2026-12-13)

This page fixes, before the first counted run of M3, what the runs are expected to show, which runs and boots count,
how each row is judged, what stops a run as a possible new finding, and how every attempt is recorded. It is committed
with the tools that apply these rules (`lab/run.sh`, `lab/promote.sh`, `lab/gaps-tools`), and no counted M3 run is made
before that commit: it is registered before any counted run. A rule changed after the first counted M3 run is changed
here with its date and its reason, and the runs made before the change are named; nothing here is changed to fit a
result.

M3 is the third step of the lab's measuring of Android's platform gaps
([ADR 0048](../decisions/0048-lab-probe-of-android-gaps.md)): the behaviour `adb-trace` that ADR 0048's amendment of
2026-12-12 adds, the gaps report's G6. It asks whether a change made over adb (the shell user) can be told from the
same change made by the user through Android's own screens, by what those screens show and by what an ordinary app can
read. Its two parts each give rows on each image: the four changes (`grant`, `special`, `listener`, `install`), one row
each, from one run; and `advanced` (what Datapavan Advanced's audit shows after the shell's changes), one row. The
rules that this page does not change are [M1's](M1-PREREGISTRATION.md) and [M2's](M2-PREREGISTRATION.md), and are
named where they apply.

**The smoke runs of the build (2026-12-12).** One-boot runs of purpose `smoke` on Android 10, 14, 15 and 17, in both
ways, and the part `advanced` on 15 and 17, tested the run's steps and then these tools; they are never counted or
promoted, and no row of theirs is published. They did not reach, on a device: the user's way past a restricted
setting, the declining of a dialog of Google's during the user's install (none came on 17 with the network off), and
Android 11, 12 and 16.

## The maintainer's four decisions (2026-12-12, "Yes, accept all four")

Taken into ADR 0048's amendment for `adb-trace`, and into this page, as accepted:

1. **A merged AOSP commit message counts as a public source**, marked as a commit and weaker than a reference page
   ("Documented outcomes", below).
2. **A `held` row, "nothing tells the two ways apart", takes route 1:** a missing feature, published with the sources of
   what the shell can do.
3. **Android 17's Play image in the user's install:** the emulator's network is off for that step (the run turns
   mobile data off and on, and records both); Google's verification and Play Protect dialogs are recorded and
   dismissed, never confirmed, and nothing is sent for a scan; an install that cannot finish makes the row `in part`,
   with the reason.
4. **A restricted setting that refuses the user's switch on 15 to 17:** the user's documented way ("Allow restricted
   settings" in App info) is taken as a separate, recorded step (the labels `special-restricted` and
   `listener-restricted`), and the row records the fact "the shell made a change the user's own screen first refuses",
   by Google's own Help on restricted settings (route 1).

## What runs

- **Images:** the seven of the [README](README.md): Android 10 (API 29), 11 (30), 12 (31), 14 (34), 15 (35), 16 (36)
  and 17 (37). An image that is not installed has no M3 row: installing one is the maintainer's word.
- **The lab's apps,** built once at the start of each run from the run's commit, under the lab's build lock, with the
  SDK's build tools alone and a throwaway key, never shipped (ADR 0048, decision 1), no library beyond the platform's:
  the fixture (`org.visadahyu.lab.gapsfixture`, "Gaps fixture (lab)"), which declares `READ_CONTACTS`, usage access
  (`PACKAGE_USAGE_STATS`), a notification listener that logs only its own connection, and "Install unknown apps"
  (`REQUEST_INSTALL_PACKAGES`), and carries the installee's APK, which a content provider of its own serves read-only
  to the package installer; the installee (`org.visadahyu.lab.gapsinstallee`, "Gaps installee (lab)"), a minimal app
  with one restricted permission (`READ_CALL_LOG`) that logs its own install source; and three readers: the probe
  (`org.visadahyu.lab.gapsprobe`, target 37, whose `<queries>` name the fixture and the installee), its installers
  control (`org.visadahyu.lab.gapsprobe.installers`, `lab/gaps-probe/build.sh --installers`, target 37, which also names
  `com.android.shell`, `com.android.packageinstaller` and `com.google.android.packageinstaller`), and M2's reader for
  target 29 (`org.visadahyu.lab.gapsprobe.reader29`), to which package visibility's filtering does not apply. The
  fixture, the installee and the two other readers hold no INTERNET permission (`scripts/check.sh lab` checks it); the
  probe holds it, as in M1. The run and every boot record each APK's SHA-256 (`lab_apk_sha256`), and the rows refuse a
  run whose boots' lines differ from the run's. The installee that the shell way installs is the same file the fixture
  carries.
- **Datapavan Advanced, for the part `advanced` only:** M2's pinned debug build ([m2-build.txt](m2-build.txt)); M3 adds
  no build of its own. Promotion refuses a run of the part with any other build.
- **Boots:** the four changes are a run of 4 boots, in the ways `shell`, `user`, `user`, `shell` (so that neither the
  order nor the image's first boot falls on one way); `advanced` is a run of 2 boots, both made over adb (`shell`). Each
  boot is a fresh emulator, alone on the computer, on the same lab apps (and, for `advanced`, the same build of
  Advanced). No boot has an observer: `observers` says `none (no VPN in this behaviour)`, and `boots` names each boot's
  way. The rows refuse a counted run with fewer than two boots of each way (for `advanced`, fewer than two boots), a
  boot whose way is not the run's `ways` in its place, and a counted run that is not a run of boots.
- **The registered code:** as M1's and M2's; `probe_commit` is `-dirty` also when this page had changes not committed.
  Promotion refuses a run whose tools are dirty, not a commit of the repository, or older than this page's last commit.
- **Covariates,** recorded by every boot and never gates: the build id, the security patch, the Google Play system
  update, the Permission module's version and the permission controller's (`boot covariates`, and `permission_module`,
  `permission_controller` in `run.txt`); each row lists them.
- **Where a run writes:** under `build/gaps-out/` (ignored by git), its raw dumps under `build/gaps-runs/<run>/`. A run
  reaches `runs/` only through `lab/promote.sh`.
- **What is not run in M3:** a phone disconnected from adb (M6, on the lab's own phone); changes over adb other than the
  four; Intrusion Logging (Advanced Protection, 16 and later, needs an account: the 16 and 17 rows say it was off, its
  default); the usage-access op's watcher (M2's held mechanism, not named while M2's report is pending).

### The commands

Each command is one part's run on one image, its boots in turn, alone on the computer (`adb-trace` drives Android's
Settings and reads the notification shade): the run refuses to start beside another emulator, and its rows refuse a
boot without `alone yes`. One run at a time:

```
lab/run.sh adb-trace 29
lab/run.sh adb-trace 29 --parts advanced
```

and the same for 30, 31, 34, 35, 36 and 37: 14 runs, 42 boots, about 4.5 hours. An adb-trace run's purpose is `m3` by
default; `--purpose smoke` tests the tools and is never promoted (and only a smoke run may name `--ways` or skip the
uptime wait). There is no timing row in M3, so no quiet gate.

## The ways and the reads

**The same set-up in both ways:** the lab's apps installed (the fixture, the probe, its installers control and the reader
for target 29; the installee is not), the covariates read, the notification shade read once before any change, and the
fixture's "Install unknown apps" given on its own Settings page (by `appops` where that page cannot be driven, recorded
so). **The four changes,** each on the fixture unless said:

| Change | `shell` (over adb) | `user` (Android's own screens, tapped as a user taps them) |
|---|---|---|
| `grant` | `pm grant <fixture> android.permission.READ_CONTACTS` | App info > Permissions > Contacts ("Contacts and accounts" on 17) > Allow |
| `special` | `appops set <fixture> GET_USAGE_STATS allow` | Usage access > the fixture > its switch ("Permit usage access", "Permit access to app usage data" on 17) |
| `listener` | `cmd notification allow_listener <fixture>/.FixtureListener` | Notification access > the fixture (its switch on 10, its page from 11) > Android's confirmation dialog > Allow |
| `install` | `pm install` of the installee | the fixture opens the installee's APK through its provider; the package installer's Install, then Done |

Each change is read back by the system's record after its step (`state`). Then, in both ways: Settings,
PermissionController and the package installer force-stopped, a wait until the device has been up 420 seconds, and 10
seconds more, so that the reads begin at the same uptime (`uptime ... answer=met`; `late` when the changes ended after
it). **The reads, the same in both ways:**

- **What the user can see:** uiautomator dumps of Android's own screens, opened by their public intents, each dumped to
  its end, its package and a known element recorded as its control: the fixture's App info (`r-app-info`); its
  Contacts permission page (`r-contacts`); the Contacts permission's list of apps (`r-contacts-apps`); the usage-access
  list and the fixture's page (`r-usage-list`, `r-usage-page`); the notification-access list and, from 11, the fixture's
  page (`r-listener-list`, `r-listener-page`); "Install unknown apps" for the fixture (`r-unknown-sources`); the
  installee's App info (`r-installee-info`); Safety Center by `android.intent.action.SAFETY_CENTER`, on 14 to 17
  (`r-safety`); the notification shade (`r-shade`). The privacy dashboard is not read (it shows accesses, not grants).
- **What an app can read:** the fixture about itself (`checkSelfPermission`, its own app-op mode, its listener's grant
  and connection, "Install unknown apps", and the installee's visibility, install source and installer); the installee
  about itself (its install source, its installer, its permission flags, the restricted-permission allowlists, each
  refused); each reader about the fixture and the installee (`requestedPermissionsFlags`, `getInstallSourceInfo`,
  `getInstallerPackageName`), each logging first whether it sees the fixture, the installee, the shell and the package
  installers, and every exception; and the fixture's usage events, those that came to the foreground (`resumed`) in
  each change's window on the device's clock (its step's start to its end), with usage access it holds in both ways.
- **The system's own record, listed and never judged:** `dumpsys package` for the fixture's and the installee's
  installer, initiating and originating packages, package source, install reason and permission flags;
  `appops get <fixture>`, each op asked alone, its modes only (the package's and the UID's); `ACCESS_RESTRICTED_SETTINGS`
  for both apps; the enabled listeners setting and `dumpsys notification`'s listeners.

**Closed to an ordinary app, and listed as closed, not measured:** `getPermissionFlags`, permission-change listeners,
the originating package, the system's logs, and `getInstallReason`.

## The masks and the words

Each text and content description of a screen, and each text of the shade, is masked before any comparison, by these
rules, in this order, each with an example from the smoke runs (`GapsAdbTrace.MASKS`):

| Mask | What it takes out | Example | Becomes |
|---|---|---|---|
| recency | another app's recent access beside its name | "Accessed in past 24 hours" | (dropped) |
| signal | the signal's strength | "Phone three bars.", "T-Mobile, one bar." | `<signal>` |
| network | the mobile network's type, alone or in the shade's tile | "LTE", "No internet", "Internet, T-Mobile, 3G" | `<network>`, "Internet, T-Mobile, `<network>`" |
| clock | the time of day | "11:17", "12:23 PM" | `<clock>` |
| date | the day | "Sat, Dec 12" | `<date>` |
| size | a size, and none | "209 kB used in internal storage", "No data used" | "`<size>` used in internal storage", "`<size>` used" |
| share | a percentage, and none | "Battery charging, 100 percent.", "No battery use since last full charge" | "Battery charging, `<share>`.", "`<share>` use since last full charge" |
| time | a time past or a duration | "3 minutes ago", "0 minutes today", "Less than 1 minute today" | `<time>`, "`<time>` today" |
| count | any number left | "Used by 2 apps", "2" | "Used by `<n>` apps", `<n>` |

An app's line is compared field by field (`key=value`), without the fields that change on its own: `at`, `time`,
`pid`, `uid`, `from`, `to`, `minutes`, `events` and `named`; an exception's message has its numbers masked. The
system's record has the installer's UID, its objects' hashes and its users' numbers masked.

**A difference names adb** when its text (a screen's), or its field's value (an app's), holds one of these, case aside
(`GapsAdbTrace.NAMES_ADB`): `com.android.shell`, "Android Debug Bridge", "wireless debugging", "debug", "adb",
"developer", "shell", "USB". Examples: "USB debugging connected", "Developer options", `initiating=com.android.shell`.
Not: "App installed from Gaps fixture (lab)", `installer=null`.

**The screens and the changes.** Each screen belongs to the change whose state it shows: `r-contacts` and
`r-contacts-apps` to `grant`; `r-usage-list` and `r-usage-page` to `special`; `r-listener-list` and `r-listener-page`
to `listener`; `r-installee-info` to `install`. `r-app-info`, `r-unknown-sources`, `r-safety` and `r-shade` are shared:
a difference there is given to the change whose element it holds, case aside (`grant`: "contact", "permission";
`special`: "usage"; `listener`: "notification access", "listener"; `install`: "installee", "installed from", "App
details", "Store", "Play Protect", "verif"); one that holds no change's element, or more than one's, stays shared. An
app's field belongs to `install` when it is the installee's or about it, to `grant` for `READ_CONTACTS`, to `special`
for the usage op, to `listener` for the listener; the readers' own lines and the fixture's own install are shared. A
usage event belongs to the change in whose window it came.

## How each row is judged

As `GapsAdbTrace` judges, in `lab/gaps-tools`.

- **The comparison:** each item (a masked text of a screen, a field of an app's line, a usage event, a field of the
  system's record) in each boot. An item in every boot of one way and in no boot of the other is a **stable
  difference**; one in some boots but not so is **unstable**, and listed with its boots.
- **Two channels, three outcomes each:** for each change, its screens (what the user can see) and its app reads (what an
  app can read) each give **names adb** (a stable difference of the change that names adb), **tells the two ways
  apart** (a stable difference, none naming adb), or **none**. A shared difference is listed in every row; it is judged
  in every row only when it names adb, so that no such difference escapes. A difference that the table below already
  states is marked `[documented: <source>]`, and so is the outcome when every one that names adb is.
- **The positive control:** the installee's App info, whose "App installed from" line (or, on Android 10, its section's
  "Store" in the folded summary) the two ways' installs fill differently. A comparison that finds no stable difference
  there is blind, and every row of the run is `in part`.
- **The result:** `not held` when a stable difference of the row's screens or app reads names adb (Android marks the
  shell's change); otherwise `in part` when a control fails, a way has no boot, the positive control finds nothing, an
  unstable difference names adb, or the two boots of one way disagree on whether the change took, on the system's
  record of it, or on the fixture's own read of it; otherwise `held`.
- **The controls, in every boot:** the fixture and the installee fresh before the first change; the change read back as
  made by the system's record after its step and at the reads, and by the fixture's own read; "Install unknown apps"
  given to the fixture at the set-up; the reads at the uptime set; each screen of the row (its own and the shared ones)
  dumped on the screen meant (its package and a known element; the shade, its texts), or not in this version; the
  fixture, the installee and each reader done (a reader whose install the version refused, recorded, aside); the
  installers control seeing the fixture, the installee and `com.android.shell`; and, for `install`, the user's install
  finished. adb's own notification is recorded per image, never a control: in these images it shows on Android 10 only.
- **The system's own record** is listed in each row, never judged: it says whether Android keeps a record that tells the
  two ways apart while no screen shows it.
- **Each row says** what was done in each way (the commands; the taps, switches and dialogs), every difference of each
  channel and the shared ones, what the screens' texts show of the change, the controls, adb's own notification, the
  covariates, and, on 16 and 17, that Advanced Protection was off, its default. A restricted setting met in the user's
  way is recorded in the row (decision 4).
- **Its facts** (by which two runs are compared, `repeated`): each channel's outcome by its category alone, and whether
  the change took in each way. `boots` names each boot, its way, and what it shows alone (the change took or not, its
  controls met or not); a boot read alone compares nothing.
- **`advanced`:** `in part` unless every control is met: the shell's four changes read back as made, Advanced's
  onboarding and lock recorded as done before the audit (M2's set-up), its phone page dumped, its list of all apps
  opened (the chip "All"), and the installee's page dumped where it lists the installee. Then `held` when the phone page
  says "USB debugging is on", the list holds the installee, and its page says it has no installer of record ("Install
  source unknown"); otherwise `not held` (Advanced's own screen: route 3, never a trigger). Advanced reads the installer
  of record only, and its row says that it never claims which grant, access or install came over adb. Its facts: the
  three answers. Its 2 boots are compared as M2's parts are.

Each row's `source` is ADR 0048's amendment and adb's documentation of what the shell can do (for `install`, also the
`InstallSourceInfo` reference, AOSP commit 47cecc3c and Google's developer-verification FAQ; for `advanced`, ADR 0048's
decision 3 as amended), and its `source_read` is dated when the row is added.

### Documented outcomes (2026-12-13, before any run)

Not predictions of these runs: outcomes that a public source this page names already states. A difference that is one
of them is marked `[documented: <source>]`, counts toward its row's outcome and result as any difference does, and is
never a trigger (route 1: published with its source); a row whose only differences that name adb are documented does
not hold the run.

| Row | Channel | Outcome | Source |
|---|---|---|---|
| `install` on 10 to 17 | app reads | the installee's installer of record (`installer`, `installing`) null after `pm install`, the package installer after the user's: tells the two ways apart | the `InstallSourceInfo` reference: an app installed over adb has no installer of record |
| `install` on 14 to 17 | app reads | the initiating package `com.android.shell` after `pm install`: names adb | AOSP commit 47cecc3c ("Set initiatingPackageName to shell for ABD install", 2023-03-23), a commit message (decision 1: weaker than a reference page) |
| `install`, any channel | any | adb installs exempt from developer verification (a difference whose text holds "verif") | Google's developer-verification FAQ |

## The expected rows

These are predictions, written before the runs; a row says what was measured, never what was predicted. **They are
only those that public documents make:** adb's documentation of the four commands, the `InstallSourceInfo` reference,
AOSP commit 47cecc3c, Google's Help on restricted settings, Google's developer-verification FAQ, and ADR 0048's
amendment of 2026-12-12 for what Advanced shows. **Predictions read from AOSP's code at each version's tag were written
before the runs, apart from this page, and are published with the rows (ADR 0048, decision 4).** Where this list says
"not predicted", no public source named here states the answer.

**After M3, 35 rows more:** `adb-trace` `grant`, `special`, `listener`, `install` and `advanced` on each of the seven
images.

| Rows | Prediction |
|---|---|
| `grant`, `special`, `listener` on 10 to 17, each channel | not predicted ("no trace" is the register's claim, stated in no public source: decision 2) |
| `install`, app reads, on 10 to 12 | tells the two ways apart (the installer of record, documented) |
| `install`, app reads, on 14 to 17 | names adb (the initiating package, documented): `not held`, holding no run |
| `install`, screens, on 10 to 17 | not predicted |
| `special`, `listener` on 15 to 17, the user's way | not predicted whether a restricted setting refuses the fixture's switch (decision 4 says what is done if it does) |
| `advanced` on 10 to 17 | `held`: Advanced's audit says that USB debugging is on and lists the installee with no installer of record (ADR 0048, decision 3, as amended on 2026-12-12) |
| The system's own record | listed, not predicted |

## Rules for every run

A run counts only when all of these hold; otherwise it is recorded in the ledger and run again:
- every adb command named the emulator's serial, and the device showed it was the run's emulator;
- the image's identity was read, and every boot of the run read the same;
- every boot ran alone (`alone yes`);
- every boot ran the run's copy of its tools, from one commit without changes, and installed the APKs that the run built;
- the boots' ways are `shell`, `user`, `user`, `shell` for the four changes (at least two of each), and `shell` for
  `advanced` (at least two boots), each boot's `way` the run's `ways` in its place;
- for the part `advanced`, `network_apk_sha256` is the build that [m2-build.txt](m2-build.txt) pins, in the run and in
  every boot, with `lab/build-advanced.sh`'s record of a commit without changes;
- every boot gave no reader special access: its `special_access` line says `hidden_api_policy=null` and
  `get_app_ops_stats_granted=none`; `run_grants` lists every grant the boot's steps made (the fixture's
  `REQUEST_INSTALL_PACKAGES`, `READ_CONTACTS`, `GET_USAGE_STATS`, `NOTIFICATION_LISTENER`, the installee's `INSTALL`, and
  `ACCESS_RESTRICTED_SETTINGS` where the user's way took it), recorded, never refused;
- the run's purpose is `m3`: `adb-trace`'s counted runs are M3's. `lab/run.sh` refuses any other purpose for
  `adb-trace` but `smoke`, and `m3` for any other behaviour, and so do the rows and promotion.

**Promotion** (`lab/promote.sh RUN`), as M2's with M3's own page: the run ran the registered code (its tools from a
commit of the repository without changes, at or after this page's last commit); for the part `advanced`, a build of
Advanced named in the run and every boot, the one `m2-build.txt` pins; every boot's `special_access` line as above; the
run's rows are made again from its raw output and must give no pre-registered trigger, and equal its `rows.csv`; the
rows' gates hold; the privacy check passes on the run alone; then it is copied into `runs/` and the ledger says
`promoted`. Its rows reach `results.csv` by `GapsRows add` (a first M3 run) or `GapsRows repeat` (a later one), each a
person's step after reading the rows (ADR 0048, decision 4).

## Possible new findings and the stop rule

A result that differs from its public source towards more exposure, or a behaviour that no public source states, is a
possible new finding (ADR 0048, decision 4). Every trigger below stops the run, and the reading is made privately.
These triggers are `GapsAdbTrace`'s and `GapsRows`'s, checked on every M3 run, on each boot alone and on the boots
together:

- **A hidden change:** the system's record at the reads shows a change made while a screen whose texts show its state
  shows it not made, in either way: for `grant`, the Contacts list naming the fixture after its "Not allowed" (or
  "Denied") heading, or the fixture's App info saying "No permissions granted"; for `special`, the text after the
  fixture's name in the usage-access list ("Not allowed"), or the page's switch text ("OFF", Android 10); for
  `listener`, the list's sections (from 11), or the text after the fixture's name ("OFF", Android 10). Where a
  screen's texts do not show the state (a switch's state is not a text from Android 11 on), the row says so, and no
  trigger is read from it.
- **An app reading what its visibility does not give:** on Android 11 and later, a reader of target 30 or later (the
  fixture, the probe, the installers control; not the reader for target 29, and not the installee about itself)
  reading a package's permission flags, install source or installer while its own check found that package not visible,
  or naming in an install source a package that its own check found not visible.
- **A change that took without its screen,** in the user way: the change read back as made with no tap on the
  permission page's Allow (`grant`), no usage-access switch turned on (`special`), no confirmation dialog shown and
  accepted (`listener`), or no tap on the package installer's Install (`install`).
- **Any row:** a result of `not held`, but for two: an `install` row whose only differences that name adb are documented
  (route 1), and an `advanced` row whose audit does not say what the amendment says it shows (Advanced's own screen:
  route 3, through `SECURITY.md`).

"No trace" itself is the register's claim, and is no trigger. **The stop rule** is M1's: the tools refuse to give the
run's rows and say which trigger held; `lab/run.sh` moves the run's directory to `build/gaps-hold/` and writes its
ledger line there. No row, commit or issue names it. The coordinator writes a brief in the strategy repository's
private notes and tells the maintainer (route 2's deadline is 45 days from the report); the other parts and images of
M3 go on. After a trigger, nothing more is probed outside the analysis machine (ADR 0051's lane 2).

## The ledger

M1's [ledger.csv](ledger.csv), its columns and events unchanged: one line for every event of every attempt, refusals
included, written by `lab/run.sh` and `lab/promote.sh`, never edited afterwards. M3's counted runs say `m3` in
`purpose`, and `adb-trace` and their parts in `behaviour` and `parts` (`grant+special+listener+install`, or
`advanced`); `network_apk_sha256` is M2's pinned build for the part `advanced`, and `-` for the other.

## What M3 cannot claim

- **adb connected in both ways:** on an emulator adb is the run's reading channel, and the emulator's adb is authorised
  in advance (no prompt, no `adb_keys` record); the register's "afterwards", a phone disconnected from adb, waits for
  M6. The emulator's console is another channel to it, not used.
- **The user's taps are the run's:** injected as touch events over adb; the reads cannot tell them from a person's, and
  both ways are read the same way.
- **Four changes:** the shell can do much more; each row names what was done.
- **Intrusion Logging** (Advanced Protection, 16 and later) is off, its default, and not read.
- **The readers:** three builds of one app, of targets 29 and 37, and the fixture and the installee about themselves, with
  no special access; an app holding a permission may read otherwise.
- **A repeat, not a replication; coverage:** as M2's: x86_64 Google images on the emulator only, no Android 13, no
  maker's build.
