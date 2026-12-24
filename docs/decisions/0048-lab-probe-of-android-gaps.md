# 0048. A lab probe of where stock Android leaves privacy tools blind or exposed

- Status: Accepted (by the maintainer on 2026-11-15); amended 2026-11-29, twice on 2026-12-11, on 2026-12-12, 2026-12-15, 2026-12-19, 2026-12-21 and 2026-12-22, each amendment accepted the same day ("Amendments")
- Date: 2026-11-14
- Fulfils: the probe app of [ADR 0041](0041-visibility-and-coexistence.md), decision 2. Its runs happen on the
  maintainer's machine, and CI only builds and unit-tests the probe (decision 7).

## Context

ADR 0041 promised a probe app of the project's own to measure what an app left out of Advanced's tunnel still sees.
[ADR 0046](0046-live-activity.md), decision 5, lists what Advanced's live view cannot see: traffic carried for an app by
another, use of data on the device, traffic between apps over loopback. Both rest on documents and on a few
device tests, not on measurements on each Android version.

These limits are not Advanced's alone. Stock Android, without root, leaves every privacy tool blind to some things
and exposed in others. They change between versions, and some change within a version, since the resolver and
other parts of Android are updated as modules through Google Play system updates. A sentence that holds on
Android 10 may be false on 17. Users at risk need to know what Advanced cannot see, and the project's claims about it
must be checkable by anyone.

**The behaviours to measure.** Each is stated as its public source states it, where one exists. The probe checks it on each version.

| Id | The behaviour | Public source |
|---|---|---|
| `vpn-seen` | Any app that holds `ACCESS_NETWORK_STATE`, a normal permission, sees that its network has `TRANSPORT_VPN`, finds the VPN's network in `getAllNetworks`, and reads the tunnel's interface name and addresses through `NetworkInterface`. An app left out of the tunnel (`addDisallowedApplication`) gets a network that is not a VPN, and may still see the tunnel's interface (ADR 0041) | Android's references for `NetworkCapabilities`, `ConnectivityManager` and `VpnService.Builder` |
| `appops-closed` | Android keeps a history of what each app did under each permission (AppOps), which its privacy dashboard and `dumpsys appops` read. Other apps cannot: `getHistoricalOps` is a system API behind `GET_APP_OPS_STATS`, which a user-installed app is not granted on the phone itself, and AOSP's `AppOpsService` has a gate of its own before that permission from Android 11: another app's history goes only to the system or an instrumented caller, from Android 12 also to the permission controller, from Android 13 also to a holder of `GET_HISTORICAL_APP_OPS_STATS`, each of whom must hold `GET_APP_OPS_STATS` too, and anyone else gets an empty answer, `GET_APP_OPS_STATS` or not. On Android 10 the permission is the only gate (corrected 2026-12-23 from the code at each version's release branch: until then this row gave the newest version's gate for all); `startWatchingActive` (Android 11 and later) watches only the caller's own UID unless it holds `WATCH_APPOPS` | `AppOpsManager` reference; AOSP's `core/res/AndroidManifest.xml` and `AppOpsService.getHistoricalOps` |
| `proc-net` | "On devices that run Android 10 or higher, apps cannot access `/proc/net`." So no app can list the phone's sockets | Android 10's privacy changes |
| `loopback` | Traffic to 127.0.0.1 and `::1` stays on the loopback interface and never enters a VPN's tunnel. With `/proc/net` closed, no app can see who listens on the phone; it can only try ports. Android 17's local-network permission does not gate loopback (ADR 0034). The "Local Mess" disclosure of June 2025 (KU Leuven, IMDEA Networks, Radboud University) showed scripts on web pages handing identifiers to native apps listening on localhost | [localmess.github.io](https://localmess.github.io/); ADR 0034 |
| `indicators` | From Android 12, an icon shows in the status bar when an app uses the microphone or the camera, and the privacy dashboard leads with location, camera and microphone. A toast tells the user when an app reads a clip that another app put on the clipboard (Android 12 and later); from Android 10 only the focused app or the default keyboard can read the clipboard at all. Google's Help says the privacy dashboard manages permissions "for camera, microphone, calendar, and more", without naming contacts, the call log, SMS or files among them; no public document says that the user is told at the moment an app reads them | Android 12's behaviour changes for all apps and its features; Google's Help on the privacy dashboard; Android 10's privacy changes |
| `carried-by-system` | Traffic that a system service carries for an app has the service's UID: downloads through `DownloadManager` (`com.android.providers.downloads`), push messages through Google Play services, and pages opened in a Custom Tab, which the user's browser loads. Which UID a lookup made by Android's resolver carries, plain and over Private DNS, is measured, not assumed; with Private DNS, the system "automatically secures the DNS queries from all apps" | NetGuard's FAQ, items 8 and 66; Custom Tabs' overview; the Android Developers blog on DNS over TLS in Android P |
| `short-lived` | A VPN asks Android who owns a connection while the socket exists. A socket closed before it asks has no owner left to name | PCAPdroid's FAQ, on its "unknown" app; `getConnectionOwnerUid` reference |
| `webview` | A WebView's requests carry the app's UID, whichever origin in the page asked. "WebView's browser code runs in the app's process", its network service included | Chromium's WebView architecture document (it says nothing of UIDs, which follow from the process) |

The table does not yet say what each Android version does; that is what the probe measures. Two of the rows are
blind spots (`appops-closed`, `indicators`), one is an exposure of Advanced's VPN (`vpn-seen`), and the rest are ways in
which traffic reaches the network without Advanced being able to name the app behind it.

**Several are routes by which an app can hide traffic from Advanced.** Publishing them needs a rule, and so does a
finding that turns out to be new.

**The lab's apps today** live under `scripts/` (`fixture-app`, `workload-app`, `test-tool`). They are built with
the SDK's build tools only, without Gradle, and signed with a throwaway key. [LAB.md](../LAB.md) measures apps'
traffic; this probe measures the platform.

## Decision

### 1. Where it lives

- **Two apps, outside the product's build:** `lab/gaps-probe/` and `lab/gaps-fixture/`, at the repository's root,
  outside `android/`. They are built as `scripts/fixture-app` is: the SDK's build tools only, no Gradle, platform
  APIs only, no library, and a throwaway key made for each build. No module of a release can depend on them, and
  ADR 0008's dependency verification is not touched.
- **Their own names.** Their packages are `org.visadahyu.lab.gapsprobe` and `org.visadahyu.lab.gapsfixture`,
  outside the product's `org.visadahyu.datapavan`, and their labels, "Gaps probe (lab)" and "Gaps fixture (lab)",
  do not carry the product's name. They cannot be taken for an edition (ADR 0045) or for a copy of one (ADR 0024).
- **Never shipped.** They are never part of a release build, a store listing, the website's downloads or a GitHub
  release, and no signed build of them is published. The source is public; anyone builds it with the same script.
- **A check in CI.** `scripts/check.sh` lists the classes of every release APK and bundle it builds, with the
  SDK's `dexdump`, and fails if one of them is under `org.visadahyu.lab.` or has the name of a class defined under
  `lab/`. It also fails if a release manifest names a lab package. Since R8 renames the classes it keeps, it also
  reads each release's `mapping.txt`, R8's record of the original names, and every dex's strings for those only
  the lab's code holds, and it looks inside archives nested in a release.
- **The VPN under test** is Advanced's debug build, with its exclusion list (ADR 0041, decision 2) and its debug
  counters. The probe changes nothing in Advanced.
- **It is ADR 0041's probe.** Decision 2 of that ADR is fulfilled when `vpn-seen` has a row for every version below.

### 2. What it publishes

- **Where:** `docs/platform-gaps/`, with a README that holds the table and the method, and each run's raw output
  beside it. The versions are Android 10, 12, 14, 15, 16 and 17 on the emulator, under the machine's rule of
  decision 7; a row whose result depends on timing runs alone, or with each emulator pinned to threads of its own
  and what ran beside it recorded.
- **One row per behaviour and version,** with:
  - **the image's identity:** the system image's SDK package and revision, the SHA-256 of its archive,
    `ro.build.fingerprint`, the Google Play system update month that Settings shows (or "none" on an image
    without Google's modules), the resolver module's version (`pm list packages --apex-only
    --show-versioncode`), and the emulator's version;
  - **the result:** held, did not hold, or held in part, with the values measured. A behaviour that depends on
    timing (`short-lived`, the resolver's part of `carried-by-system`, and any row whose first runs disagree) is
    run many times, at least 100 trials, and its row gives the count and the rate with a 95 % interval (Wilson's),
    never one outcome;
  - **the public source,** with the date it was read;
  - **what Advanced does and tells the user** (decision 3);
  - **one command** that reproduces it on a fresh emulator: `lab/run.sh <behaviour> <api> [--trials N]`. It creates an
    AVD from the named image, boots it with `-no-snapshot -wipe-data -tcpdump`, installs the probe, the fixture and
    Advanced's debug build, runs the behaviour's steps, writes the raw output, then stops the emulator and deletes the
    AVD; - **the date and the probe's commit;**
  - **who replicated it:** "not yet", or the person or organisation outside the project who ran the same command
    and sent the raw output, the date and that output's SHA-256. A row is marked replicated only on raw output
    that matches.
- **A dataset, not only a page.** The rows live in `docs/platform-gaps/results.csv`, whose columns and values the
  README defines; the table in the README is written from it by a script, never by hand, and CI checks that the two
  agree.
- **Dated snapshots that can be cited.** Before the table is cited outside the repository (a report, a filing, a
  talk), its state is fixed by a signed tag `platform-gaps-YYYY-MM-DD`, and the README records the SHA-256 of
  `results.csv` and of each raw output at that tag. A snapshot holds results and code, never a build of the lab
  apps. A permanent identifier (a DOI) would need an account, and so the maintainer's word.
- **The capture is the ground truth where traffic matters.** The emulator's own capture (`-tcpdump`) sees every
  packet that leaves the virtual phone, whoever sent it. A row that rests on what Advanced logged or on what the probe
  saw is checked against it, and its SHA-256 is recorded with the run.
- **What the probe does for each behaviour,** in short:
  - `vpn-seen`: reads the transport, the networks, the interfaces, the addresses, the routes and the DNS servers,
    once inside the tunnel and once left out of it;
  - `appops-closed`: calls `getHistoricalOps` and `startWatchingActive` for another app's operations, and records
    the answer; on the emulator only, it records whether `GET_APP_OPS_STATS`, granted over USB with `pm grant`,
    opens the history, which is the route of DESIGN's advanced mode;
  - `proc-net`: tries to read `/proc/net/tcp`, `tcp6`, `udp`, `udp6`, `unix` and `route`, and records the error;
  - `loopback`: the probe and the fixture, two UIDs, exchange a fixed payload over 127.0.0.1 and `::1` while
    Advanced runs; its counters and the capture show whether anything entered the tunnel or left the phone;
  - `indicators`: the fixture runs its reads and then the microphone (decision 5); the run records the status bar,
    the dashboard, the notifications and the toasts, with screenshots and `dumpsys`. What a version's dashboard
    lists beyond location, camera and microphone is recorded, not assumed;
  - `carried-by-system`, `short-lived`, `webview`: each sends to the lab's own server on the host (10.0.2.2) or
    looks up names reserved for testing (RFC 2606), and records which UID Advanced was given, against the capture.
- **A result that differs from its source** is a finding, and goes by decision 4.
- **Stock images first, then other makers' builds.** Phone makers change Android, and Datapavan is designed for
  every maker's phones, not one. The table says at its top which builds it covers.
  - **The stock emulator images** come first: anyone can repeat them.
  - **The lab's own phones** come next, under decision 5's consent. Their rows name the maker, the model, the build
    fingerprint, the security patch level and the maker's own version (One UI, HyperOS and the like). Each run on a
    phone is a session the maintainer agrees to.
  - **A wider set of makers** (a device farm, or phones lent by allies) is a later decision, since it means an
    account or spending. Until then the table names the makers it lacks, so no row is read as true for them.

### 3. It measures; it never packages evasion

**Why publishing is right.**
- **Kerckhoffs's principle.** Datapavan is fully open source. Advanced's design has to hold with everything about it
  known, its gaps included; a gap kept quiet protects no one who reads the source.
- **The routes are already documented.** NetGuard's FAQ names the download manager and Google Play services as
  carriers of other apps' traffic; PCAPdroid's FAQ explains its "unknown" app for short-lived connections; the
  "Local Mess" disclosure described the localhost route in detail in June 2025.
- **Users at risk must know what Advanced cannot see.** A user who trusts Advanced to show everything, and does not
  learn what it misses, is worse off than one told plainly.

**Each route is paired with what Advanced does and says.** The table carries both. Where Advanced's answer is not built
yet, the row says "not built" and links the gate; it never claims more than the build on `main` does.

| Route or gap | What Advanced does | What Advanced tells the user |
|---|---|---|
| `carried-by-system`: the download service | The flow stays under the download service, marked as carried for another app. Advanced never guesses which app asked | "Downloaded for an app by Android's download service. Android does not say which app." |
| `carried-by-system`: a Custom Tab | The flow stays under the browser | "Pages an app opens in a browser tab count under the browser." |
| `carried-by-system`: push | The flow stays under Google Play services, marked as the push service | "Push messages for many apps come through Google Play services." |
| `carried-by-system`: the resolver | A lookup is shown under the app when Android names it, and under "Android's resolver" when it does not | "Some lookups are made by Android for an app; they show under Android's resolver." |
| `short-lived` | A flow whose owner is gone is shown as "app not known" and counted with the flows Android cannot name (ADR 0044); it is never given to a guessed app | The count of flows with no known app, on the view |
| `webview` | The flow stays under the app, with its destination's name | "Web pages shown inside an app count under that app." |
| `loopback` | Not seen | "Traffic between apps on the phone does not pass through Datapavan." (ADR 0046, decision 5) |
| `appops-closed`, `indicators` | Not seen. The audit app shows which apps hold each permission (ADR 0014) | "Whether an app read contacts, files or messages on the phone is not visible to any app without root." (ADR 0046, decision 5) |
| `vpn-seen` | Common tunnel addresses (ADR 0041, decision 3) | That other apps can see that a VPN runs (ADR 0041, decision 1) |

The strings are made and reviewed in the eight languages as ADR 0030 sets out; the words above give their sense.

**What the code may be.**
- **Only what a measurement needs.** Each behaviour is one file, the smallest code that shows the effect.
- **Only to the lab.** It sends fixed payloads, only to the lab's own server on the host or to names reserved for
  testing. It takes no payload and no destination from outside.
- **No reusable evasion library.** It offers no interface for other code, no wrapper that picks a route by Android
  version, and no combination of routes. The licence (Apache-2.0) does not restrict reuse; the code's shape keeps
  it a measurement.

**The residual risk, honestly.** A precise table, version by version, makes a careless attacker's work slightly
easier. The attacker who matters, one who builds an app to hide its traffic from privacy tools, already knows these
routes from the sources above. The gain for users and for the field outweighs that.

### 4. Three routes for a finding

1. **Documented, or "works as intended":** a behaviour that a public document states, or that Google has called
   intended in a document or in its answer to a report, is published in the table with that source.
2. **New and undocumented:** a weakness of the platform that no public source states stays out of this repository
   and its public channels. The maintainer reports it to Google first, under coordinated disclosure (ISO/IEC
   29147), with a deadline of 45 days from the report (90 days before the amendment of 2026-12-11). It is
   published the day Google answers the report or at the deadline, whichever comes first, with Google's answer
   (after a fix ships or at the deadline, before the amendment of 2026-12-19). Until then no row, commit or issue
   names it. A finding of
   uncertain status is treated as new until the sources settle it; one that Google answers as intended moves to
   route 1. A weakness found in another maker's app goes to that maker the same way.
3. **In Datapavan's own code:** it follows [SECURITY.md](../../SECURITY.md), and is fixed before the row that
   shows it is published, with the release that fixes it.

Filing with Google, on its issue tracker or its reporting programme, is the maintainer's decision, one report at a
time, from the maintainer's own account. A draft may be prepared with AI help, and at the maintainer's word the
form may be filled in and sent the same way (amended 2026-12-11).

### 5. The fixture app's data

- **On an emulator by default.** The fixture checks that it runs on one (the emulator's own properties,
  `ro.boot.qemu` or, on older images, `ro.kernel.qemu`, and its hardware name) and otherwise stops before it reads
  anything.
- **Synthetic data only.** The run puts it there: contacts under a lab account with made-up names, an SMS and a
  call through the emulator's console (`adb emu sms send`, `adb emu gsm call`), a clip on the clipboard and a file
  in shared storage.
- **Only that a read happened.** The fixture records that each read succeeded and how many items it returned,
  never a value. The microphone records one second into memory, which is then discarded.
- **On a lab phone only by explicit choice:** a build flag (`build.sh --lab-phone`), and the maintainer's consent
  for each device and each session. On each start the fixture shows the phone's model and serial and waits for the
  maintainer to confirm, and the run script refuses a phone not named on its command line.
- **It never ships and never uploads.** The fixture holds no `INTERNET` permission; its build script fails if its
  manifest names one, and `scripts/check.sh` checks the same.
- This follows [ADR 0016](0016-no-user-data.md): no data from users; learning happens in the lab.

### 6. Names

- **ADR 0015's evidence rule.** Any app or company named in the table or its runs follows ADR 0015, decision 10:
  a primary source, or a reproduction on the lab's images; facts, never accusations; disputes through
  `data/CORRECTIONS.md`.
- **Platform components only.** The table names what the image itself ships: the download service, Google Play
  services, the resolver, the image's browser.
- **No other makers' apps.** It does not measure whether a given app uses a route. That would be a finding about
  the app, and belongs to the lab's reports ([LAB.md](../LAB.md)), with the maker asked for comment first.
- **Sources** that name companies, such as the "Local Mess" disclosure, are cited by title and link.

### 7. CI and cost

- **CI, small.** CI builds the two lab apps with the SDK's build tools, which takes seconds, and runs their unit
  tests on the JVM: turning the probe's raw output into a row, and checking the table's format. It also runs
  decision 1's class check and decision 5's manifest check. No emulator runs the probe in CI: CI minutes are
  limited.
- **Full runs on the maintainer's machine,** under the maintainer's rule for it: no set number of emulators at once
  (the maintainer lifted the cap of three on 2026-11-24: «سقف سه شبیه ساز همزمان را بردار», "lift the cap of three
  emulators at once"), together on all of the machine's threads but four, four each, and with at least 14 GB of
  memory left free, as `scripts/emulator-shards.sh` counts them too; each is stopped and its AVD deleted after its
  run. A row whose result depends on timing runs alone, or with each emulator pinned to threads of its own and what
  ran beside it recorded.
- **When rows are run again:** when a new image revision or Google Play system update month appears for a version
  in the table, and before a release of Datapavan Advanced whose texts cite the table (ADR 0039).

### Against the field

Tools of the field state their limits in prose (NetGuard's FAQ, PCAPdroid's FAQ), without the Android version or a
way to check them. Measurement research at its best publishes its artefacts so that others can repeat them,
gives rates over many trials where behaviour varies, covers the builds people actually run, has results repeated
by someone else, and fixes the version it cites. This ADR takes each of those: a table by version, with each
image's identity, the capture as ground truth and one command per row; rates with intervals for timing; stock
images, then makers' builds, with the makers it lacks named; a replication column; a dataset beside the page; and
dated, signed snapshots. No frontier research is needed; it is lab work.

## Consequences

- **Claims get numbers.** ADR 0041's promise and ADR 0046's "what this view cannot see" rest on measurements by
  version, which anyone can repeat.
- **Users at risk are told precisely** what Advanced cannot see, and the view's words follow the table.
- **Changes between versions are caught,** including those that a Google Play system update brings within a
  version.
- **Google learns of new weaknesses first,** through coordinated reports.
- **CI costs little:** a build of seconds and a few unit tests.
- **Maintenance:** six versions and eight behaviours make 48 rows, run again with each new image, and the
  maintainer's machine time for them.
- **A published route can be used.** The residual risk of decision 3 is accepted.
- **Emulators are not phones.** Makers' builds may differ; rows from lab phones need consent each time, so they
  will be few, and the makers the table lacks are named until a wider set is decided.
- **Timing rows take longer:** a hundred trials or more per version. The rate they give is worth it: one run of a
  race says little.
- **Others can check and reuse the results:** the dataset, the replication column and the dated snapshots let a
  report, an ally or Google cite one exact state.
- **Some rows need Google's modules:** push and the Google Play system update month exist only on images with
  them.
- **The lab apps have no Gradle lint,** as `scripts/fixture-app` has none; their unit tests and review stand in.

## What this does not decide

Each of these needs the maintainer's word:
- **outreach:** telling other tools' makers, writing to Google beyond the reports of decision 4, or the press;
- **a report from the table:** whether one is published, where, and under whose names;
- **accounts:** a Firebase project for a push test, an account on Google's issue tracker or reporting programme,
  a device farm, a permanent identifier (a DOI) for a snapshot, or any other.

Also outside this ADR:
- runs on phones of other makers beyond the lab's own;
- what Advanced does about a route beyond decision 3's labels, which the ADR that builds it decides.

## Amendments

**Accepted 2026-11-29 by the maintainer** («بله، می پذیرم»), before M1's build was merged. For roadmap step M1 ([the pre-registration](../platform-gaps/M1-PREREGISTRATION.md)), as M1's
build of 2026-11-29 implements it:

- **Boots, in place of a second run.** Decision 2's "one command" runs a row as several boots, each a fresh emulator
  (`lab/run.sh <behaviour> <api> [--boots N] [--observer WHO]`), on one build of the lab's apps and one debug build of
  Advanced: 5 boots of 20 trials of each observer for a row that depends on timing (each observer's rate rests on 100
  trials or more, pooled over its boots), and 2 boots of each observer for a one-trial row. The boots of one run
  replace the second run that a repeat would otherwise need: one-trial boots of one observer that differ make the row
  one that depends on timing, as "any row whose first runs disagree" says.
- **Three fields more in a row.** **`boots`**: each boot's number, observer and counts or result, and the design
  effect over boots; **`ci95_boots`**: beside Wilson's interval, a cluster-robust 95 % interval over the boots that
  have trials, a Wilson-based design-effect variant of Korn and Graubard's interval (Wilson's score interval with the
  effective number of trials and Student's t of k − 1 degrees of freedom), never narrower than Wilson's;
  **`observers`**: where the reference observer ran, whether the two observers agree (the same result, and the MOVER
  interval of the difference of their rates containing 0; for `short-lived`, their controls only), or why a row has
  Advanced's alone.
- **`repeated`** is the project's own later run of a row, on the same debug build of Advanced (its APK's SHA-256
  recorded with each run, the build pinned before the runs) and the same image, compared by the pre-registered rules;
  `replicated` stays for the person or organisation outside the project who ran the command, and neither the boots nor
  a repeat is ever called a replication.
- **A second lab app observes, beside Advanced.** The reference observer (`lab/gaps-observer`), a minimal VPN of the
  lab's own that shares no code with Advanced's engine, holds no INTERNET permission, forwards nothing and answers its
  own DNS address, alternates with Advanced by boot (A, R, R, A, …) for the rows whose measure does not need a
  connection carried to its end: `short-lived`, `loopback`, the resolver's part with Private DNS off and automatic, and
  the shared cache's two parts. It is the project's own: independent of Advanced's engine, not of the team. It is a lab
  app like the probe: never shipped, its classes kept out of every release by decision 1's check. The row's values
  stay Advanced's, the VPN under test.
- **The shared cache.** `carried-by-system` gains a statement for its two cache parts (`resolver-cache-answer`,
  `resolver-cache-nxdomain`), since "carried" does not describe a lookup that never leaves: "An answer that Android's
  resolver keeps for one app answers another app's lookup of the same name on the same network, without a lookup that
  any VPN sees; the time to live decides how long", whose public source is AOSP's DnsResolver (one cache per network),
  read and dated with the rows.
- **Versions.** Decision 2's versions are Android 10, 11, 12, 14, 15, 16 and 17, as the table already covers.

**Accepted 2026-12-11 by the maintainer** («به نظرم برای گزارشهای بعدی 45 روز بگذاریم»), for every report made under
decision 4 after that day:

- **45 days.** Route 2's deadline is 45 days from the report, in place of 90: CERT/CC's default, and the direction
  in which the field's deadlines are moving. Publication still comes after a fix ships or at
  the deadline, whichever is first, with the maker's answer.
- **Who files.** Filing stays the maintainer's decision, report by report, from the maintainer's account; at their
  word the report may be filled in and sent with AI help, as its draft may be.

**Accepted 2026-12-11 by the maintainer** («بله، میپذیرم»), for roadmap step M2, the gaps report's G7:

- **A behaviour more, `one-vpn`,** in two parts, each measured on decision 2's versions:
  - **`slot`:** "There can be only one VPN connection running at the same time. The existing interface is
    deactivated when a new one is created" (`VpnService`). Measured: when another app that holds the user's VPN
    consent prepares and then establishes its VPN, whether and when the first is told (`onRevoke`) and loses its
    network; whether two VPN networks are ever up at once for one user; and what an always-on VPN changes, with and
    without "Block connections without VPN", the user moving always-on to another app included.
  - **`owner`:** no app learns which other app holds the VPN: `getOwnerUid()` "will only be populated for VPN… and
    only for the network they own" (`NetworkCapabilities`). Measured: what an app with no special access can read of
    the VPN's owner through the platform's public APIs and settings, with a second VPN of the lab's own installed and
    consented beside it, by two builds of the reader that target different SDKs.
  - **Public sources:** the `VpnService` and `NetworkCapabilities` references; Google's issue tracker,
    [37095758](https://issuetracker.google.com/issues/37095758) ("Allow Multiple VPN interfaces to be active
    simultaneously", closed "Obsolete").
- **Three lab apps more:** a second build of the reference observer under its own package, label and tunnel parameters,
  so that two VPNs of the lab's own take the slot from each other; and the probe built again under packages of its own
  as two readers, one for an older target SDK and one that names the two lab VPNs in its queries as a visibility
  control. All three are lab apps as decision 1 says: never shipped, no INTERNET permission, kept out of every release by
  its check.
- **What Advanced shows** (decision 3): when another app or the user has taken the slot, at Advanced's next start,
  with no other VPN up, the dialog that follows the user's tap on Start says "Datapavan's VPN was last turned off by
  another VPN app or in Android's settings", and Advanced never names the other app as the one that took it; it reads
  the always-on VPN app only where the phone lets an app read it (ADR 0059). (Where these words show was corrected on
  2026-12-11, before any counted run of M2, to what v0.2.1's code does; the maintainer accepted the corrected sentence
  the same day, «بله، میپذیرم».)
- **Settings:** a run sets always-on VPN on Android's own VPN screen, as a user does, tapping Android's own screens
  only, as `indicators` reads the dashboard.

**Accepted 2026-12-12 by the maintainer** («بله، می پذیرم»), for roadmap step M3, the gaps report's G6:

- **A behaviour more, `adb-trace`:** whether a change made over adb (the shell user) can be told from the same change
  made by the user, by what Android's own screens show and what an ordinary app can read. Measured on decision 2's
  versions: the same four changes to the lab's own apps, made in each boot in one of two ways, over adb (`shell`) or
  through Android's own Settings screens and dialogs tapped as a user taps them (`user`): a runtime grant, a special
  access held as an app-op (usage access), notification-listener access, and an install. After each way, the same
  reads: Android's own screens (App info, the permission's pages, the special-access pages, Safety Center where the
  image has it, the notification shade), and what apps can read of the changes, by readers of two target SDKs and a
  visibility control; the system's own record is listed and never judged.
  - **Public sources:** adb's documentation of what the shell can do; the `InstallSourceInfo` reference (an app
    installed over adb has no installer of record); AOSP commit 47cecc3c (from Android 14, the shell as the initiating
    package of an adb install); Google's Help on restricted settings; Google's developer-verification FAQ (adb
    installs exempt).
  - **Sources and routes for this behaviour:** a merged AOSP commit message counts as a public source, marked as a
    commit and weaker than a reference page; a row whose result is that nothing tells the two ways apart takes route
    1, a missing feature, published with the sources of what the shell can do.
- **Lab apps:** the fixture gains usage access, a notification listener that logs only its own connection, "Install
  unknown apps", and a content provider of its own that serves an APK it carries; the installee, a minimal lab app
  that the fixture carries and installs; and a control build of the probe that names the shell and the package
  installers in its queries. Lab apps as decision 1 says: never shipped, no INTERNET permission, no library beyond the
  platform's, kept out of every release by its check.
- **What Advanced shows** (decision 3): Advanced's audit says that USB debugging is on, and lists an app with no
  installer of record; it does not say which grant, access or install came over adb.
- **Settings and Google's components:** a run makes the user's changes through Android's own screens and dialogs only,
  as a user does. Where restricted settings refuse the user's switch, the user's documented way ("Allow restricted
  settings" in App info) is taken as a separate, recorded step. On Android 17's Play image the emulator's network is
  off during the user's install; Google's verification and Play Protect dialogs are recorded and dismissed, never
  confirmed, and nothing is sent for a scan; an install that cannot finish makes the row `in part`, with the reason.

**Accepted 2026-12-15 by the maintainer** («Accept all four»), for roadmap step M4, the gaps report's G9:

- **A behaviour more, `lockdown`:** with always-on VPN and "Block connections without VPN" set for a lab VPN that
  forwards nothing and takes every app and every route, what leaves the virtual phone outside the tunnel while the
  tunnel is up, and whose it is. Measured on decision 2's versions: an idle window and a control with no VPN, then
  lockdown with the tunnel up; network events (mobile data and airplane mode toggled) in the control and in lockdown;
  Private DNS off; the emulator's capture, Android's per-UID and per-tag traffic counters of the cellular network, and
  the VPN's own log read in each. Lockdown with no tunnel up is not measured here: DNS leaving while the VPN is down was
  reported by Mullvad in 2024, and testing a reported flaw is the analysis machine's (ADR 0051).
  - **Public sources:** Android's developer guide on VPNs (the switch blocks "any network traffic that doesn't use the
    VPN"); the `DevicePolicyManager` reference ("System apps can always bypass VPN"; the lockdown allowlist);
    `VpnService.protect()`; Google's comment on issue 250529027 (connectivity checks, privileged apps, IWLAN and
    tethering exempted, as intended); Mullvad's 2022 post (connectivity checks outside the tunnel each time a Wi-Fi
    network is joined; it names no Android version).
  - **Sources and routes for this behaviour:** AOSP's code and its comments at a release tag count as a source weaker
    than a reference page, only to define which UIDs are privileged (netd's PERMISSION_SYSTEM set). A flow in a
    documented class (the connectivity check; a privileged component's own flow) takes route 1 with its sources; any
    other flow outside the tunnel takes route 2. The offloads reported in 2026 are cited and never reproduced.
- **The VPN under test** (decision 1): none of Advanced's; the reference observer alone is the VPN, as a sink, and the
  rows' `observers` field says so, with the reason (Advanced forwards apps' traffic outside its tunnel by design).
- **Lab apps:** the reference observer stores a mode set on its screen and uses it when Android starts it, and dumps
  its mode and `isLockdownEnabled`; no lab app calls a keepalive offload or a QUIC close-payload API, and the lab's
  check fails one that does. Lab apps as decision 1 says.
- **Runs:** `lockdown` runs alone (it drives Android's VPN screen and uses the lab's server).
- **What Advanced shows** (decision 3): Advanced recommends lockdown and fails closed; it does not see traffic that
  Android sends outside its tunnel, and says so for the connectivity checks (ADR 0042). Proposed words, in the public
  reference's terms (strings under ADR 0030): "Even with 'Block connections without VPN', Android sends some traffic
  outside the VPN: its connectivity checks, and traffic of system apps."
- **Settings:** a run sets always-on and lockdown, and Private DNS off, on Android's own screens, as a user does; the
  network's events (mobile data, airplane mode) are toggled over adb and named as such.

**Accepted 2026-12-19 by the maintainer** («یافته های خودمان منجمله همین اندروید 12 عمومی شود مگر اینکه منتظر پاسخ سازنده باشیم هر موقع هرچیزی که یا مهلتش گذشت یا سازنده پاسه داد عمومی بشه»),
for every finding of decision 4, the day Google answered the report of 2026-12-11 on Android 12's privacy dashboard:
"not a security vulnerability", logged for potential remediation in a future version.

- **When route 2 ends.** A finding is published the day its maker answers the report, or at the deadline, whichever
  comes first, with the answer; it stays private only while an answer is awaited. Before this amendment it waited for
  a fix to ship. An acknowledgement of receipt, or a request for more information, is not an answer.
- **Android 12's dashboard** (M1's `indicators` on Android 12) takes route 1 under it: its held attempt of
  2026-11-29 enters the ledger with its date, `indicators` on Android 12 runs again as a new M1 attempt, and the
  platform gaps' README publishes it beside that row, citing Google's answer.

**Accepted 2026-12-21 by the maintainer** («می پذیرم»), for rows made on the lab's own phone (M6). Decision 2 lets the table cover the lab's own phones. This says
how such a row is made, since three rules above were written for emulators.

- **A script of its own.** `lab/run-phone.sh` runs a session on a phone named on its command line, and `lab/run.sh` still
  touches no phone. A session installs the lab's apps, runs a behaviour's steps, removes them, and reads back that the
  phone is as it was. It never reboots or wipes the phone, never answers a security dialog, and changes no setting.
- **The observer.** Rows made with nobody beside the phone are observed by the lab's reference observer alone, whose
  tunnel takes the lab's apps only and forwards nothing. Such a row says so, and stands beside the emulators'
  reference boots, never beside Advanced's numbers.
- **No capture.** A phone that is not rooted gives none. The row says "no capture", `capture_sha256` is `-`, and it
  claims nothing about what else left the phone. A behaviour whose result rests on the capture is not run this way.
- **Sessions, not boots.** The phone is not restarted between them, so a row is of one phone and one build, and its
  interval is over sessions. It stands in a table of its own, with the maker, the model, the maker's version of Android
  and the build.
- **What is never recorded:** the serial, an IMEI, the number, the operator, the accounts, the sales code, the network's
  name or addresses, the time zone, and which other apps are on the phone.
- **A difference.** Where the phone's result differs from its public source, or a fact differs from the emulator's row of
  the same version, the run is held and read privately, by decision 4. A weakness in a maker's own change goes to that
  maker first, on the same terms as Google. A rate that differs is reported, not held.
- **Consent.** Each session, or a batch of them named with its dates, is at the maintainer's word, as decision 5 says. The
  fixture still waits for the maintainer's own confirmation on its screen.

**Accepted 2026-12-22 by the maintainer** («می پذیرم»), for sessions on the lab's phone with the maintainer beside it. The amendment of 2026-12-21
describes sessions with nobody there. Three behaviours need a person, who confirms the lab's fixture by a tap
(decision 5): `appops-closed`, `indicators`, and `loopback`'s step by an app without the INTERNET permission.

- **Who acts.** The maintainer makes every tap. The script taps nothing and answers no dialog.
- **What the lab's own apps are given, and lose when they are removed:** the microphone (the probe and the fixture);
  contacts and storage (the fixture, for `indicators`); and `GET_APP_OPS_STATS` (the probe, inside single steps of
  `appops-closed`). Decision 2 records that permission on the emulator only; for these sessions that limit is lifted, for the
  fixture's own history alone. No setting of the phone is changed, and no hidden interface is opened.
- **What is put on the phone and removed:** one contact with a made-up name and no number, and one picture of one pixel.
  Android keeps its own record that a contact was deleted, an id and a time, for some weeks.
- **What is read:** of contacts and pictures, the lab's own only. The room's sound, in memory and then discarded: one second at
  a time, but ten in `indicators`, where decision 5 says one, so that a reading of the screen falls inside it. The status bar,
  the toasts and the list of notifications, filtered on the phone for the lab's own apps.
- **Never on the phone:** SMS, the call log, the clipboard, a picture of the screen.
- **A person's answer** (whether an icon, a message or a notification showed) is evidence in the row, and named as a
  person's.
- **Consent** is for each visit, with its day and its behaviours. A batch agreed for sessions with nobody there does not
  cover it.
- **If the computer fails** in the middle, a process of the lab's on the phone removes what the session left, 10 minutes after its
  start. No rule here relies on it: what is left can be removed by hand.

## Sources

- Android 10 privacy changes: https://developer.android.com/about/versions/10/privacy/changes (read on 2026-11-14)
- Android 12 behaviour changes for all apps (microphone and camera indicators, clipboard access notifications):
  https://developer.android.com/about/versions/12/behavior-changes-all (read on 2026-11-14)
- Android 12 features (the privacy dashboard): https://developer.android.com/about/versions/12/features
- Google's Help, "Manage permissions from the privacy dashboard": https://support.google.com/android/answer/13530434
  (read on 2026-11-14)
- AOSP's `AppOpsService.getHistoricalOps`:
  https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/core/java/com/android/server/appop/AppOpsService.java
  (read on 2026-11-14); the same file at android10-release to android17-release (read on 2026-12-23: the function begins at lines 1112,
  2052, 2355, 2361, 1606, 1857, 1954 and 1982)
- Android Developers blog, "DNS over TLS support in Android P Developer Preview", 2018:
  https://android-developers.googleblog.com/2018/04/dns-over-tls-support-in-android-p.html (read on 2026-11-14)
- Chromium, WebView's architecture: https://chromium.googlesource.com/chromium/src/+/main/android_webview/docs/architecture.md
  (read on 2026-11-14)
- `AppOpsManager` (`startWatchingActive`, added in API level 30, and its note on `WATCH_APPOPS`):
  https://developer.android.com/reference/android/app/AppOpsManager (read on 2026-11-14)
- `NetworkCapabilities` (`getOwnerUid`): https://developer.android.com/reference/android/net/NetworkCapabilities
  (read on 2026-12-12)
- `ConnectivityManager` (`getAllNetworks`, `getConnectionOwnerUid`):
  https://developer.android.com/reference/android/net/ConnectivityManager
- `VpnService.Builder`: https://developer.android.com/reference/android/net/VpnService.Builder
- `VpnService` ("There can be only one VPN connection running at the same time"):
  https://developer.android.com/reference/android/net/VpnService (read on 2026-12-12)
- Google's issue tracker, 37095758, "Allow Multiple VPN interfaces to be active simultaneously" (a feature request of
  2016, closed as "Won't Fix (Obsolete)" in 2020): https://issuetracker.google.com/issues/37095758 (read on 2026-12-12)
- Custom Tabs overview: https://developer.chrome.com/docs/android/custom-tabs
- Android's developer guide, "VPN" (always-on VPN, blocked connections): https://developer.android.com/develop/connectivity/vpn
  (read on 2026-12-15)
- `DevicePolicyManager.setAlwaysOnVpnPackage` (the lockdown allowlist; "System apps can always bypass VPN"):
  https://developer.android.com/reference/android/app/admin/DevicePolicyManager (read on 2026-12-15)
- `VpnService.protect()` (a protected socket's traffic goes to the underlying network, not through the VPN):
  https://developer.android.com/reference/android/net/VpnService (read on 2026-12-15)
- Google's issue tracker, 250529027, "Add option to disable connectivity checks when VPN lockdown is enabled" (Mullvad,
  2022; Won't Fix, Intended Behavior, Google's comment of 2022-10-06): https://issuetracker.google.com/issues/250529027
  (read on 2026-12-15)
- Google's issue tracker, 249990229, "Incorrect VPN lockdown documentation" (Mullvad, 2022; an open bug):
  https://issuetracker.google.com/issues/249990229 (read on 2026-12-15)
- Mullvad, "Android leaks connectivity check traffic", 2022-10-10:
  https://mullvad.net/en/blog/2022/10/10/android-leaks-connectivity-check-traffic/ (read on 2026-12-15)
- Mullvad, "DNS traffic can leak outside the VPN tunnel on Android", 2024-05-03:
  https://mullvad.net/en/blog/dns-traffic-can-leak-outside-the-vpn-tunnel-on-android (read on 2026-12-15)
- NetGuard FAQ, items 8 and 66: https://github.com/M66B/NetGuard/blob/master/FAQ.md (read on 2026-11-14)
- PCAPdroid FAQ, "I see the 'unknown' app in PCAPdroid": https://emanuele-f.github.io/PCAPdroid/faq (read on
  2026-11-14)
- "Local Mess" disclosure, June 2025: https://localmess.github.io/ (read on 2026-11-14)
- ISO/IEC 29147, Vulnerability disclosure
- RFC 2606, Reserved Top Level DNS Names

The sources without a date are read again, and dated, when the row that cites them is written.
