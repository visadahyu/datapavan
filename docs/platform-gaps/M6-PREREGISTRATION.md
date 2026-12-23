# M6's sessions on the lab's phone, registered before they run (2026-12-21)

This page fixes, before the first counted session of M6, what is run on the lab's own phone, what a session is and what it
changes, what the rows are expected to show, what stops a run as a possible new finding, what is recorded and what never is,
and what these rows cannot claim. It is committed together with the tools that apply it (`lab/run-phone.sh`,
`lab/phone-checks.py`, `lab/redact-phone.awk`, `lab/promote.sh`, `lab/gaps-tools`, `scripts/check-lab-privacy.py`), and no
counted session is made before that commit. A rule changed after the first counted session is changed here with its date and its
reason, and the sessions made before the change are named; nothing here is changed to fit a result.

Until now every row of the [platform gaps](README.md) came from Google's emulator images. Makers change Android, so none of
those rows is true of a phone until a row from its own build says so. M6 repeats some of M1's measurements on one such phone,
under [ADR 0048](../decisions/0048-lab-probe-of-android-gaps.md)'s amendment of 2026-12-21. Where this page is silent, [M1's
pre-registration](M1-PREREGISTRATION.md) decides.

## The phone

One Samsung Galaxy A40 (`SM-A405FN`) with Android 11 (API 30), not rooted. Each row names its maker, model, the maker's version
of Android, build fingerprint, security patch, Google Play system update and resolver module, and is true of that phone and
that build. The phone is in use: it holds other apps, a network of its own, and a person's data. So a session changes as little
as it can, puts it back, and says nothing of the rest.

## What runs

| Behaviour | Steps in a session | Sessions | What the row rests on |
|---|---|---|---|
| `proc-net` | the probe tries to read `/proc/net/tcp`, `tcp6`, `udp`, `udp6`, `unix` and `route`; no VPN | 2 | what the app was answered |
| `vpn-seen` | the probe reads its networks and interfaces with no VPN, inside the observer's tunnel, and left out of it (the tunnel then takes the probe's peer alone) | 2 | what the app saw |
| `loopback` | the probe and its peer, two UIDs, exchange a fixed payload over 127.0.0.1 and `::1` while the observer's tunnel claims every address for them | 2 | the exchange, and the observer's flows |
| `short-lived` | UDP and TCP sockets to the lab's address, closed at once or kept open: 20 trials of each of the four steps | 5 | the owner Android named at each flow's first packet |
| `carried-by-system --parts resolver` on an emulator; here `resolver-opportunistic` alone | 20 lookups of names under `.example`, at the phone's own Private DNS setting, which must be the automatic one | 5 | the UID Android named for each lookup, found by its name |

One behaviour is one run, and one command makes one session:

```
lab/run-phone.sh proc-net --phone SM-A405FN
lab/run-phone.sh vpn-seen --phone SM-A405FN
lab/run-phone.sh loopback --phone SM-A405FN
lab/run-phone.sh short-lived --phone SM-A405FN
lab/run-phone.sh carried-by-system --phone SM-A405FN
lab/run-phone.sh --continue build/gaps-out/<run>          (the run's next session)
```

- **What is left out of these behaviours:** `loopback`'s third step, the socket of an app without the INTERNET permission,
  belongs to the lab's fixture, which waits for a person's confirmation on its screen (ADR 0048, decision 5). The resolver
  with Private DNS off or strict would change a setting of the phone.
- **The other behaviours** are not registered here. One that needs a person beside the phone, or a capture outside it, needs a
  dated section of this page before it runs.
- **The code:** a run's apps and tools are built once, at its start, and copied into its own directory; every later session of
  it runs that copy, and is refused if the copy changed. A counted run needs a commit without changes. Every session of a run is
  on the same build of the phone: an update in between ends the run.

## The observer

The lab's reference observer (M1's page, "The reference observer") is the only VPN of a session. Datapavan Advanced does not
run in it. On the phone:
- **Its tunnel takes the lab's apps alone,** in every step, the resolver's too, and the build refuses to take every app on a
  phone. The other apps' sockets, name lookups and IPv6 are not touched by its coming and going. On the emulators the resolver's
  part took every app, since Android names an owner only for a UID inside the VPN's range: here a lookup that left under a
  UID of the system would be seen with no owner, or not at all, and the row would then be `in part`.
- **It forwards nothing** and holds no INTERNET permission, as before.
- **It ends by itself.** Its end is fixed at its start, 10 minutes later, by an alarm on the phone's elapsed clock that wakes it in
  idle: it closes the tunnel's descriptor, stops, and ends its process, so that a cable pulled or a script killed leaves no
  tunnel behind. Its process ends whenever its tunnel closes, whoever closed it.
- **It becomes the phone's prepared VPN app for the session.** Android has one VPN app prepared at a time, and the observer's
  start (`VpnService.prepare`) makes it the one, in the place of the app that was before it, which is told (`onRevoke`) if its
  VPN is up. So the observer is started only while no VPN is up and no app is set always-on, read just before each start, by
  the runner and once more by the observer itself; when a VPN that is not its own comes up, the session ends and nothing is
  tried again. The owner's VPN app keeps its consent, which is read back, and is prepared again when the owner next turns it
  on. Between the last reading and the start a moment remains in which a VPN could come up and lose its place.
- **Around each step** its state is read: a tunnel that is not up, that started again (`since=`), or that dropped a flow for want
  of room makes the session void.

**Nothing is meant to leave the phone.** The probe sends to 10.0.2.2, an address of the emulators' that is nobody's on the
phone's network, and the observer's tunnel takes that address. A payload of 16 bytes, a connection's first
packet, which carries none, or a name under `.example` could still leave, if the tunnel fell within a trial. So the probe checks before every trial and lookup that its own network is a VPN, and
stops the step if it is not (the session is void); and a session is refused, and a step is not started, while the phone's own
networks have a route that covers 10.0.2.2 (the routes of the observer's own interface are the tunnel's and are passed over; those
of any other are judged).

## Sessions

**A session** installs the lab's apps that the behaviour needs, runs its steps, removes them, and reads the phone back. The
phone is not restarted between sessions, so they share its state: a session is a cluster for the phone's load and the time of
day, not a fresh start as an emulator's boot is.

- **Apart:** at least 10 minutes from one session's end to the next one's start on the phone, whatever they run. The five
  sessions of a timing row span at least 6 hours from the first one's start to the last one's, over one day or several: five in one
  hour would be close to one cluster. The runner does not make a timing run's last session before its time. The row tools read
  both again from the sessions' own times, and refuse a run that breaks either.
- **Whole:** a session counts only when the probe ran each of its steps to the end: every planned trial once, and no error of its
  own. An error ends a step with its "done" too, so the runner and the row tools both look for it.
- **Each session's counts are listed** in the row (`boots`), and the interval over sessions is M1's interval over boots with
  sessions in their place (`ci95_boots`). It speaks of this phone, never of phones.
- **What a session changes, whole:** the lab's apps, installed for the phone's first user and removed; the observer's VPN consent
  (the app-op `ACTIVATE_VPN`), which goes with it; one wake and one dismissal of a keyguard that asks for nothing, at its
  start; and those apps' own screens, which keep the screen on while they are on it. No setting is written, no permission
  granted, no log cleared, no picture taken of the screen; the phone is never restarted.
- **What it is refused on:** a call that rings or runs, or an audio mode that is not at rest; a keyguard that stays; any VPN, or one
  set always-on; an app of the lab already installed; a battery under 40 %; a setting that opens hidden APIs; the route above; a
  device that is not the one named; another run that holds the phone's lock; an earlier session that did not end clean; a day in no
  batch the maintainer agreed to.
- **What ends it part-way:** a call, read again before every step and while each runs; a dialog or another screen while Android
  weighs an install, Play Protect's among them, which is never answered; the phone gone from adb for more than three minutes. A
  command that starts a step is never sent twice.
- **How it leaves the phone:** on every way out the probe and its peer are stopped before the observer, the three apps are removed
  by name, and the phone is read back against what it was before the first install: the list of packages, the apps that hold a VPN
  consent, the VPN networks, the default network's kind, and the settings a session could have moved, each compared as a digest and
  named by its kind if it differs. A session whose phone does not read back the same is not counted, and the next one does not
  start until `lab/run-phone.sh --recover` has read it back, or a person has read what differs and said so.
- **A session that failed or is void is made again,** whatever it showed, at most twice; a third failure ends the run. None of the
  reasons above depends on a result, so making it again selects nothing. Every such session has its line in the ledger. What it
  wrote is first checked for the triggers below, as M1 checks a boot that ended part-way.
- **The quiet gate does not apply:** the trials run on the phone, not on the computer. Each session records the phone's one-minute
  load, battery, its temperature, the screen and the thermal state, before and after. No threshold is set, because none has a
  basis yet.

**Consent.** Each session, or a batch of them named with its dates, is at the maintainer's word (the amendment). The word is
recorded in [m6-consent.txt](m6-consent.txt), a line for each batch; the runner refuses a day that is in none, and so does
promotion.

## The expected rows

Predictions, written before the runs. Such a row stands beside the emulators' reference boots of Android 11 (M1's runs), never
beside Advanced's numbers.

| Row | Prediction |
|---|---|
| `proc-net` | `held`: the six files refused with `EACCES` |
| `vpn-seen` | `held`: inside, its own network is a VPN, a VPN is listed and a tun interface shows; left out, its own network is not a VPN, and the VPN and the interface still show; with no VPN, none of them |
| `loopback` | `held`: the payload exchanged over both addresses, no flow of it in the tunnel |
| `short-lived` UDP | `held`; the reference observer's rate on the emulator is 98 of 100 closed sockets without an owner, and 0 of 100 kept open |
| `short-lived` TCP | `held`; 94 of 100 on the emulator, and 0 of 100 kept open |
| `resolver-opportunistic` | `measured`; 100 of 100 lookups under the probe's UID on the emulator |

`short-lived`'s rate is a race between the app's close and the observer's question, which a slower or busier phone runs otherwise.
So the phone's rate is not predicted to equal the emulator's. The row gives the difference of the two rates with its MOVER
interval, from each side's interval over its own clusters, and how long the observer's question took on each side (`ask_us`:
its median on the emulator was 354 microseconds for UDP, 302 for TCP and 341 for the lookups). The resolver module is named
beside the emulator's, `com.google.android.resolv@300900700`.

**A row without a capture.** `run.txt` says `capture none`; the row says "no capture", and `capture_sha256` is `-`. This is a
fact and never a count of 0: `loopback` is judged on the exchange and on the observer's flows. Only a run that names a
device may say so; an emulator's run without its capture is refused, as before.

## Possible new findings and the stop rule

These stop a run, checked by the tools on each session alone and on the sessions together:
- **a result of `not held`;**
- **a fact of `proc-net`, `vpn-seen` or `loopback` that differs from the emulator's** of the same version (the facts of the
  table above, in M1's words, "When two runs agree"), also where the row still reads `held`;
- **`short-lived`: a socket kept open whose flow has no owner;**
- **`resolver-opportunistic`: a lookup whose name is under a UID other than the probe's.**

A rate that differs from the emulator's is reported with its interval, and stops nothing. A lookup with no owner, or that the
observer did not see, makes the row `in part`, with no rate.

A run so stopped moves, whole, to `build/gaps-hold/`, with its ledger line there and none in the public ledger, and is read
privately under ADR 0048, decision 4, as M1's page says. A weakness in the maker's own change of Android goes to that maker
first, on the same terms as one of the platform goes to Google.

## Privacy

- **Recorded of the phone:** the maker, the model, the maker's version, the build fingerprint, the security patch, the Google Play
  system update and the resolver module; its load, battery, temperature, screen and thermal state; whether Private DNS is off,
  automatic or strict; and the times of the sessions, from the computer's clock in UTC.
- **Never recorded:** the serial, an IMEI, the number, the operator, the accounts, the sales code, the network's name or
  addresses, the time zone, and which other apps are on the phone. The serial is looked up in a file outside every repository,
  and never printed.
- **Read on the stream:** every dump is judged or redacted as it is read, and nothing of it is written before that, on failure
  either: no whole dump, no log but the probe's own lines, no picture of the screen.
- **On the phone the probe prints less:** the addresses of a tunnel's interface alone, and of the others the transport and how many
  addresses of each family they hold.
- **Flows** are kept only between the lab's exact addresses, with the lab's names. An app's UID that is not the lab's is not kept:
  such flows are one count for each step, with no time (one that asks for a name of the lab's, a trigger, is kept as `app`). A UID of Android's own (below 10000) stays, without its time.
- **The check:** `scripts/check-lab-privacy.py` allows a phone's run only the files and the kinds of line that the runner writes,
  and refuses any other address, package, UID, time of day or shape of an identifier. It runs on each session before it counts, at
  promotion, and in CI, and its own test plants what it must refuse.
- **The ledger does not say why the phone was not free.** A call, a VPN or a battery is told on the terminal alone.

## The ledger and promotion

Every attempt is a line of [ledger.csv](ledger.csv), in M1's columns, with the purpose `m6` (or `smoke`, a test of the tools on the
phone, never promoted) and no build of Advanced. Its events: `refused`, `failed`, `void` (the observer's tunnel changed over a
step, or was not the phone's only VPN), `not-restored`, `session` (one session done), `done`, `promoted` and `not-promoted`; `held` only in
`build/gaps-hold/ledger.csv`.

`lab/promote.sh` copies a run into `runs/` when every session says `capture none`, `ended yes` and `restored yes`, was made on a day
of a batch, and names no build of Advanced; when its tools are from a commit without changes at or after this page's last; when its
rows, made again, give no trigger and equal its `rows.csv`; and when the privacy check passes. A run's rows then reach
`results.csv` as every other's do, by a person's step after reading them, and stand in a table of their own.

## The dry run

Before the first session on the phone, the whole path runs on an emulator of Android 11 with its capture on: `lab/run-phone.sh
<behaviour> --test-emulator emulator-PORT=AVD`, every step, check, clean-up and read-back as on the phone, except that one route is
passed over: the emulator's own network is 10.0.2.0/24, and every other route is judged as a phone's is. The runs say `capture none`, as a phone's
do; the same sessions are then judged a second time with the emulator's capture beside them. The two readings must give the same
result words, and the capture must hold no payload and no name of the lab's. A dry run has the purpose `smoke` and names its
emulator: it is never promoted, and its ledger stays under `build/`.

**The first, 2026-12-21** (the tools of commit 45a49ae3d4b4; one emulator of Android 11, revision 16, not restarted between the
sessions): 16 sessions, 2 of each one-trial behaviour and 5 of each timing one, seconds apart instead of 10 minutes. Each was read
back as it was found.

| Row | Without the capture | With it | The lab's payloads and names in the capture |
|---|---|---|---|
| `proc-net` | `held` | `held` | none |
| `vpn-seen` | `held` | `held` | none |
| `loopback` | `held` | `held` | none |
| `short-lived` UDP | `held`, 98 of 100 | the same | none |
| `short-lived` TCP | `held`, 98 of 100 | the same | none |
| `resolver-opportunistic` | `measured`, 100 of 100 | the same | none |

The capture is not blind to them: the same emulator, asked for 7 datagrams and 5 lookups with no tunnel and without the
phone's mode, showed all 7 and all 5 names, and those are the only ones in it from boot to end. Three more tries, each as it would
go on a phone: a tunnel whose end came while the probe was sending stopped the step at its next trial, and no payload is in the
capture; a tunnel's end came on time while the emulator was forced into deep idle with its screen off; and a script killed in
the middle of a step was refused its next session until `--recover` had removed the apps and read the emulator back.

**What the first did not show.** Those tools passed over the route check's whole answer on an emulator. Judged as on a phone, the
check took the observer's own route to 10.0.2.2 for one of the phone's networks: every session with a tunnel would have been
refused at its first step. A review found it, not the dry run. The check now judges the phone's own networks alone, and the dry
run judges as a phone's run does. The review's other findings changed the tools too: what is read before the observer's start, the
way out when its words cannot be written, the end of a closed tunnel's process, the count of a step's trials, and the shapes of
address that the privacy check knows.

**The second, 2026-12-22** (the tools of commit 15623f80eba5; one emulator of the same image): one session of each behaviour, each
through the observer's tunnel with the routes judged, and each read back as it was found. Without the capture and with it the rows
are the same: `proc-net`, `vpn-seen` and `loopback` `held`; `short-lived` `held`, 19 of 20 for UDP and 17 of 20 for TCP;
`resolver-opportunistic` `measured`, 20 of 20. The whole capture holds no payload and no name of the lab's. A script killed in the
middle of a step was again refused its next session until `--recover`, and the session was then made again. With another VPN up,
the lab's second observer in the owner's place, the observer started as on a phone refused to start, and that VPN kept its
place; and the observer's process ended when it was asked to stop and when Android gave its place to the other.

**What neither showed.** On an emulator: a real call, a dialog of Play Protect, a cable pulled, a closed terminal, the ten minutes
between sessions and the six hours of a timing run; these are tested on a fake phone alone (`lab/gaps-tools/test-phone.sh`). And
anything of this phone's own: its maker's changes to Android, how it treats apps in the background, and whether its
shell may read what the checks read. What cannot be read refuses the session.

## Sessions with the maintainer beside the phone (registered 2026-12-22, before any of them)

Three behaviours need a person, who confirms the lab's fixture by a tap ([ADR 0048](../decisions/0048-lab-probe-of-android-gaps.md), decision 5 and its
amendment of 2026-12-22). `lab/run-phone-attended.sh` runs them, in one visit. The sessions made before this date stay under the page as it
was, and nothing in this section is changed to fit a result.

**For these sessions, the following rules of the page above are replaced:**

| The page above | For a session with the maintainer beside the phone |
|---|---|
| 10 minutes between any two sessions, whatever they run | 5 minutes or more between the two sessions of one run, in which the other behaviours run while they still have sessions to make; none between two behaviours. Both sessions of a run are of one visit: at most 90 minutes from the first one's start to the last one's |
| no permission is granted | the lab's own apps are given, and lose with their removal: the microphone (the probe and the fixture); contacts and storage (the fixture, `indicators`); `GET_APP_OPS_STATS` (the probe, `appops-closed`), given and taken back inside each of three steps |
| nothing is put on the phone but the lab's apps | for `indicators`, one contact with a made-up name and no number, and one picture of one pixel, removed at the session's end |
| `loopback`'s third step is left out | it is a part of its own, `no-internet` |
| a batch of sessions, agreed with its dates | a visit, agreed with its day and its behaviours: a line `attended` of [m6-consent.txt](m6-consent.txt). Neither word covers the other |
| nobody taps | the maintainer makes every tap; the script taps nothing and answers no dialog |

Everything else of the page holds: no setting is changed and none is opened for hidden interfaces, nothing is restarted, no picture is taken of the screen, the
refusals, the lock, the call that ends a session, the reading back, the stop rule and the promotion. A session also refuses a phone whose
language is not English, since the words that an indicator would use could not be known. It lasts at most 8 minutes.

### What runs

In this order, twice: `loopback`, `appops-closed`, `indicators`; two sessions each.

| Behaviour | A session's steps | What differs from the emulators' runs |
|---|---|---|
| `loopback`, part `no-internet` | the probe and its peer exchange the payload over 127.0.0.1 and `::1`, the observer's tunnel claiming every address for the lab's apps; then the fixture, which has no INTERNET permission, asks for a socket to the same port | on the emulators the fixture's answer is a fact beside the row; here it is the row, and the exchange its control |
| `appops-closed` | the probe watches the microphone's use while the fixture, then the probe itself, records one second; the history of the fixture's operations is asked for as installed, by the probe instrumenting itself, with `GET_APP_OPS_STATS` given, by an instrumented caller over adb, and by the probe instrumenting itself with that permission | another app's history is asked for the fixture alone, never for every app, and a step that holds `GET_APP_OPS_STATS` asks for nothing else; the two steps that open hidden interfaces are not run, and the row says so; the watch lasts 60 seconds in place of 40; `GET_APP_OPS_STATS` is taken back after each step; the ground truth is `cmd appops` for the lab's own two apps |
| `indicators` | the fixture reads the lab's contact and the lab's picture, then holds the microphone open for ten seconds and drops what it hears; meanwhile the status bar, the toasts and the list of notifications are read, and the maintainer watches | three reads in place of six: no SMS, no call log, no clipboard; each asks for the lab's own row alone; the microphone is open ten times as long, so that a whole reading of the screen falls inside it; SystemUI's own list of what uses the microphone is not read; no screenshots; two controls and a person's answers more |

### The controls

- **`appops-closed`:** as on the emulators, the instrumented call over adb must open the fixture's history, and the watcher must report the probe's own
  microphone; Android's own record must list the fixture's; and Android must say of each step that the permission was given.
- **`indicators`: "nothing showed" counts only from a reader that was looking.** No session counts whose screen was
  locked during the reads. The probe shows a toast of its own before the reads and again after them,
  and an icon of its own stands in the status bar throughout. Both must be read before and after the reads; at least one whole reading of the status bar, with the probe's
  icon in it, and at least five of the toasts must begin and end while the microphone is open; and the probe's notification must be in Android's list.
  Each reading records its beginning, its end and whether it was read.
- **The person** is asked, after the reads, whether an icon or a light, a message or a sound, and a notification came. A "yes" is asked about
  once more before it is one, since a mistyped key or another app's sound would stop the run. They know what is expected: their
  "no" adds to the readers' and stands for no control; the row names it as a person's.

### The result words

| | `held` | `in part` | `not held`, which stops the run |
|---|---|---|---|
| `no-internet` | the socket refused with `EPERM`, and the exchange made | no answer | a socket opened (a refused connection is one) |
| `appops-closed` | no history of the fixture's to the probe without instrumentation, no callback for another app, every control met | a control not met; the permission not given; a question without an answer (none within ten seconds, or the step not made); or the call as installed stopped at a hidden interface's block, so that nothing was asked | the fixture's history opened, or a callback for another app |
| `indicators` | the three reads made whole, nothing told, every control met | a control not met; a read not made whole; the word "microphone" in the status bar before the reads; or a toast of another app between the person's tap and the probe's second toast: it is not read, and may have told | anything that told of a read |

### Predictions, written before the runs

| Row | Prediction |
|---|---|
| `loopback` `no-internet` | `held`: refused with `EPERM`, as the emulator's Android 11 |
| `appops-closed` | `held`, with the emulator's answers: empty as installed; empty with `GET_APP_OPS_STATS`; opened to the instrumented call over adb; a `SecurityException` to the probe instrumenting itself, and opened with the permission; no callback but for the probe's own microphone |
| `indicators` | `held`: the indicators and the message about the clipboard came with Android 12; the emulator's Android 11 shows none |

### What stops a run

Beside a `not held` and what the page above lists:
- **`no-internet`:** a refusal with another error than `EPERM`; an exchange that differs from the emulator's;
- **`appops-closed`:** an answer that differs from the emulator's row of Android 11, in either direction, Android's answer to the probe's start of its own
  instrumentation among them (the emulator starts it); more than one app in the answer to a question about one. No answer at all is no difference: the row is `in part`;
- **`indicators`:** a telling by any reader, a toast of Android's own, of the maker's or of Google's parts of Android among them (an app whose name begins with `com.android.`,
  `com.google.android.`, `com.samsung.` or `com.sec.`, or `android` itself), or a "yes" of the person whatever the readers say; where they disagree, the run says so. A telling is not a weakness: it
  is a difference between a maker's Android and the stock one, read privately first, as any other. A read of the fixture's that Android's own record lacks stops the run too:
  a picture's is recorded as one of two operations, and is lacking when both were read and neither has it.

### Changed on 2026-12-23, after the first session of `no-internet` was seen

That session stopped its run by the rule above: the app without the permission was refused a socket with `EACCES`, where the emulator's Android 11 says `EPERM`. Read by public sources, both are Android's refusal of the socket itself, by kernels of two ages:

- **`EPERM`:** netd's program on `cgroupsock/inet/create`, loaded on kernel 4.14 and later (system/netd at android-11.0.0_r1, `bpf_progs/netd.c`); Linux turns its "no" into `EPERM` (`kernel/bpf/cgroup.c`);
- **`EACCES`:** older kernels with `CONFIG_ANDROID_PARANOID_NETWORK` (kernel/common, `deprecated/android-4.4-p`, `net/ipv4/af_inet.c`: `inet_create` returns it to a process outside the group `AID_INET`). This phone's kernel is 4.4.177, with that option set.

So for runs from this day on, either error is a socket refused, the row names which one came, and any other error stops the run as before. **The prediction above, `EPERM`, was wrong in its error** and stays as it was written. The stopped run gives no row; a new one of two sessions is made
under this rule, which was written with the first session's answer known.

**`indicators`, the same day:** its first whole run showed nothing by any reader or to the person, and is `in part`: in its second session one reading of the status bar never came back after the reads, so the control after them was not met. From the next run on a reading that takes more than 8 seconds is cut and counts as not
read, and the next one begins (the longest whole reading took 3.3). No rule of judging changes. The run is made again, and both are told of: the ledger has the first.

**How the day went, where it differs from the page:** the visit was in two parts, 2.5 hours apart, since five of the first part's sessions of `indicators` were given up: four for want of an answer in time, one for a screen that came up during an install. The microphone was open for 54 seconds in all, not 48 at most: the last 20 at the maintainer's word, given before them. From the sixth session of
`indicators` on, the script's lines were shown to the person as windows in their language, and what they chose was typed for them; a window that was closed typed nothing.

### Privacy, more than above

The fixture for a phone is an app of its own: it asks for three permissions, and its build fails if it asks for any other, calls a method of Android's that is not
on a list of its own, or puts its one question to a provider without the lab's own account and file name. It names nothing of SMS, the call log, the clipboard,
notifications or the use of apps.

The status bar's descriptions and the list of notifications hold their owner's. The filter runs on the phone, in the same command, so that counts and the lab's own words
alone come over the cable; clearing the notifications before a session is the maintainer's choice, since it loses them. Of another app's toast it is said that one was there during
the reads, and no word of it. Where the phone cannot give the description of its screen through a pipe, it lies in a file of the shell's own on the phone
(`/data/local/tmp/gaps-m6b-ui.xml`) for about a second at each reading, and goes in the same command.

**The room's sound** is held in memory, at most one second at a time, and dropped: 24 seconds in a visit (two in each session of `appops-closed`, ten in each of
`indicators`), and 48 at most if sessions are made again, since the script makes no more than four rounds.

**What the visit does beside this:** apps that help by accessibility (a screen reader, a password filler) pause for a moment at each reading of the status bar; an app that copies new
pictures to a cloud may take the lab's pixel; and the times in the ledger and the runs say when the maintainer was beside the phone.

**Left on the phone:** Android's own record that a contact was deleted (an id and a time, for some weeks), and its records of the lab's apps (use, battery, log). A
process of the lab's on the phone removes the rest 10 minutes after a session's start if the computer has failed; nothing relies on it.

### Tried first, on an emulator

The whole visit ran twice on an emulator of Android 11 (`google_apis`, revision 16) on 2026-12-22, with a script in the person's place: smoke runs, which give no row. The
predictions above were written before the first.

- **The first, at `b83de7029ca2`, held `no-internet` as a finding,** "an app without the INTERNET permission opened a socket". It was the fixture's fault: Android had refused the socket with
  `EPERM`, and the fixture looked for the refusal in a cause that `java.net.Socket` drops. It reads Android's words now, and a failure that names neither the socket nor the connection is no socket
  opened: the row is then `in part`.
- **The second, at `1057556e90c5`, gave the three results predicted for the phone,** in 11 minutes with a person who answers in five seconds. The microphone was open 10.0 seconds in each session of
  `indicators`; inside them lay 5 or 6 whole readings of the status bar and 34 to 41 of the toasts, over both visits. The longest reading of the call state took 216 ms (over 2,000 none is taken).
- **Stopped by Ctrl-C** while the contact, the picture and the apps were on the phone, the session left none of them. **With the computer's side killed** at the same point, the phone's own process removed them
  by itself, within 587 seconds, both times.

An emulator cannot show this phone's words, icons and speed, its contacts and media providers, or a real person.

### What these rows cannot claim

- **One visit.** Two sessions show that a result is no accident of one start, not that it holds on another day.
- **The fixture's history,** not every app's: a maker that answers by whom one asks about would not be seen.
- **Four hidden-interface answers** (two steps, asked for another app and for the probe itself): not asked on the phone.
- **What a person who does not know the answer would notice;** a sign shorter than a reading of the screen; camera, location, SMS, the call log and the clipboard.

## What M6 cannot claim

- **One phone, one build, Android 11.** Not Samsung's phones, not later versions of One UI, not another maker's.
- **No restart** between sessions: whatever the phone keeps from before the first one is in every session alike.
- **No capture:** nothing is claimed of what else left the phone. The dry run compares the two readings on an emulator, which is
  not this phone.
- **One observer,** the project's own. Its timing is one side of `short-lived`'s race, on the phone as on the emulator.
- **The probe and the observer are the lab's,** installed over adb, on a phone connected by a cable and charging, with its screen on.
- **Not a replication:** the same team, scripts and computer. `replicated` is for someone else's run.
