# Spike: the sensor log, on the emulators and the A40 (BH2, December 2026)

DESIGN §13.3's BH2 asks, before the sensor log is built, for a feasibility spike: a lab app of the project's records
and opens a camera on command, in an activity, from a foreground service started while visible and from one started
in the background, alone and two at once, with `VOICE_COMMUNICATION`, `MIC` and `CAMCORDER`, on the Android 10, 11, 12,
14, 15, 16 and 17 emulators and the A40, with the screen on and off and with a call between the project's own ends. It
passes when every scripted session is recorded within one second of its start and end, its silence right, the lab app
among the candidates every time and first wherever it was the only one, and no call recorded as use while the screen
was off without a call ([ADR 0060](../decisions/0060-sensor-log-and-the-usb-grant.md), decision 7). It also measures
decision 1's rule for when a session under `MODE_IN_COMMUNICATION` counts as a call, tries call screening, and records
what face unlock and the torch do on the A40.

**Status: run on Android 10, 11, 12, 14, 15 and 16 (emulators) and the A40; Android 17 not measured (its emulator
does not hold up on GitHub's runners); on the A40 the real call and face unlock not measured, the call cases moved to the
Galaxy A56. The observation is feasible. The call rule is proposed, provisional until the A56's real calls, and took an
upload over UDP with small, frequent replies for a call (the choices this leaves are the maintainer's); the
candidates' order is provisional until an accessibility-service fixture is measured (the spike's review, 2026-12-21).
On the Galaxy A56 (Android 17, 2026-12-21) the observer logged every recording and camera of the real calls; the rule
read every connected WhatsApp and IMO call but one short IMO call as a call, and both of the carrier's calls as no call,
since the phone's own mode showed `IN_CALL` for their first second only. On the same day the maintainer chose what
counts as a call: the phone's own call, from its call mode to the next normal mode, with no traffic test; an app's
communication mode keeps its sessions' times and candidates ([ADR 0060](../decisions/0060-sensor-log-and-the-usb-grant.md),
amended 2026-12-21). The check judges by it since; the traffic rule is reported beside it. ADR 0060's amendment for the
candidates' kinds and order waits for the accessibility fixture.** The results are filled from the runs of `.github/workflows/sensor-spike.yml` and the A40's.

## Method

### The lab app (`lab/sensor-fixture`)

An app of the project's, built with the SDK's tools alone, as the gaps fixture is, and signed with a throwaway key; the
same APK is built a second time under another package (`org.visadahyu.lab.sensorfixture` and `.second`), so that two
apps of the project's can record at once. It targets API 37. On command over adb it records from `MIC`,
`VOICE_COMMUNICATION` or `CAMCORDER`, opens a camera and streams it to a reader, or both at once:

- in its activity, while it is on screen;
- from its foreground service, started by the activity while it is visible, with the microphone and camera types
  (Android 11 and later);
- from the same service started by a broadcast while the app is not visible, which Android may refuse;
- from a broadcast receiver with no service at all;
- under `MODE_IN_COMMUNICATION`, and asking for `MODE_CALL_SCREENING` and `MODE_IN_CALL`, with or without traffic to the
  lab's own peer (`lab/sensor-log/peer.py`): two-way datagrams in a voice call's rhythm (50 a second of 160 bytes,
  each sent back), two-way but sparse (one each 2 s), or one way over UDP or TCP.

It keeps nothing it records: each 100 ms of audio is read and dropped, and each frame closed unread. Its log lines
(logcat, tag `SensorFixture`) hold the times around each start and stop, the recording's audio session, the silenced
state Android gave its own recording (`AudioRecord.getActiveRecordingConfiguration().isClientSilenced()`, read after
each chunk) and the bytes read; for a camera, the times of the open, the first frame and the close; for each mode it
asks for, the mode it got; for its traffic, what it sent and received. Its traffic carries made-up bytes, and its build
fails if the traffic's code names a recording class. Without `--lab-phone` it refuses to run anywhere but an emulator.

### The observer, in Advanced's network process (debug builds only)

`android/network/src/debug/.../SensorSpike.kt`, with its pure part in `sensorspike/SensorLog.kt` and its JVM tests in
`src/testDebug`. It lives in the network part's own process, `:network`, because that is where the product will
receive these callbacks: ADR 0060 decision 1 places the log there, in the process Android binds as a foreground service
while the tunnel runs, which needs no service of its own and no new permission. A separate spike app would run with
another process importance, under the cached apps' freezer and Android's background limits, and could not show what
`:network` is told. It is debug-only in the way the profile lab and the lab trace are: the debug source set holds it,
the release source set a no-op of the same name, and the release APK check refuses its dump's words
(`app/build.gradle.kts`, `absentNames`). It adds no permission to any manifest.

Started through the service's dump (`sensor-start`), it registers, with no permission, Android's recording callback,
the cameras' availability and torch callbacks, the audio mode's listener (Android 12 and later; before it the mode is
read at each callback), and the screen's broadcasts. A recording session is one client of Android's recording list, by
its audio session, from the list's first holding it to its leaving; each change of its silence is kept with its time. A
camera session runs from the camera's "unavailable" to its next "available". At each open and close it reads, once, the
usage events since its last reading, the screen, the lock and the mode, and ranks the candidates:

1. an app with a foreground service running whose declared type is the session's sensor;
2. the app in use, only while the screen is interactive;
3. an app with any other foreground service;
4. **one tier, its members equal:** an app whose screen was left within the last two minutes, screen on or off (Android
   may still let such an app start a recording from the background, and give it audio or silence), and an app with an
   accessibility service on (`ENABLED_ACCESSIBILITY_SERVICES`), which Android lets record in the background; listed by
   package, no order implied between them;
5. the assistant (`Settings.Secure` `assistant`, or `voice_interaction_service`, where Android lets an app read them);
6. the keyboard in use (`DEFAULT_INPUT_METHOD`), only while the screen is interactive.

The first run on the emulators (below) put the app just left last, after the assistant; every background recording
with no service on Android 12 to 16 was the app just left, and the assistant's own background listening uses the
wake-word source, which Android never lists, so it was moved before the assistant, and the second run then passed on
the same cases: the placement was set on the cases it then passed. An accessibility service, which Android's audio
policy lets capture whether or not its app is on top and which stalkerware uses, was not measured (the lab had no app
with one), so the two share a tier, shown as equal, until a fixture of the project's with an accessibility service is
measured beside an app just left (BH2's build, Not checked). The two minutes were measured at 4 s, 30 s and 90 s after
leaving only.

Within a tier the latest first; an app that Android says does not hold the sensor's permission goes below every one
that does, still listed; Datapavan itself, which holds neither permission, is never one. The ranking is ADR 0060
decision 2's first proposal with the declared type, the permission and the app just left added. The spike read the usage
events at every session's open and close, with no rate limit; the product reads them within ADR 0046's rates (every 5 s
at most with the screen on, once a minute with it off), so its candidates at an open can be older, which the spike did
not measure. On a phone the dump shows every package that is not the project's as `other`.

### The cases and the check (`lab/sensor-log`)

`run.sh` installs Advanced's debug build (built with the engine's lab trace, `-Pdatapavan.labTrace=true`) and the two
fixtures, grants the VPN, usage access and the fixtures' permissions over adb, starts the tunnel, the observer and the
trace, and runs each case of `check.py --cases`: the activity's three sources, its camera, both at once, and a recording
whose screen goes off; the service started while visible, screen on and off, each source and the camera; the service
and the receiver from the background, and the receiver's recording again 30 s and 90 s after the fixture's screen was
left (the window of "just left"); two apps at once, screen on and off, and one's camera beside the other's
recording; on emulators, the phone's own call from the emulator's modem (`adb emu gsm call`, answered, screen off) with
`VOICE_COMMUNICATION` and `MIC`; `MODE_IN_COMMUNICATION` with no traffic, the fixture's synthetic call (two-way traffic
in a voice call's rhythm: screen off and on, and with a camera), sparse two-way traffic, a burst each 5 s, one-way uploads
over UDP and TCP, and uploads acknowledged as real ones are (over UDP every third datagram answered with 40 bytes, as a
QUIC upload's acknowledgements come; over TCP 16 bytes back each second, as an upload's own protocol answers), and two-way
traffic with no call mode; and the
fixture asking for call screening and for `MODE_IN_CALL`. It then keeps the observer's dump, the trace, the fixture's
lines and the emulator's log.

After them, on the emulators, a control: the Google app, whose wake-word listening holds the microphone there, is
disabled, four of the cases are run again (`nohw-*`), and the app is enabled again, since the first run on Android 10
found recordings that Android's own list never held.

`check.py` joins each use the fixture logged to the observer's session (a recording by its audio session, a camera by
its id and time) and checks the criteria:

1. the session logged, its start and end within 1 s of the fixture's own (a camera Android cut: of its cut);
2. its silenced states the ones Android gave the fixture's own recording, compared over time: each state the fixture
   read is the log's within 1 s of the read, and each the log held that the fixture could have read is one it read (the
   fixture reads its state after each 100 ms chunk, so a state held under 300 ms before its first read is set aside);
3. the fixture among the candidates read at the session's open, and first among them in each case where it was the only
   app of the run using a sensor (every case but the two-app ones and the phone's own call, whose call app is a
   candidate by right); the close's reading is reported beside, not judged;
4. no session during a call logged as use while the screen was off without a call;
5. no session of a case without a call logged as a call, not even in part (added after the spike's review: the
   stalkerware case, a recorder that claims a call, ADR 0060 decision 8).

A session under the phone's own modes (`MODE_IN_CALL`, `MODE_CALL_SCREENING`, `MODE_CALL_REDIRECT`) is a call; one under
`MODE_IN_COMMUNICATION` is a call where, in each whole 5-second window of the session, one app other than Advanced sent and
received at least 10 packets and 1 KB each way in the engine's trace (ADR 0060 decision 1's first proposal), and did
both in at least four of the window's five seconds: a call's media flows every second, an app's exchange comes in bursts
(the case `comm-burst-off`: 30 datagrams each way in 150 ms, once every 5 s). For the rule a packet is a UDP datagram or
a TCP segment that carries payload, and a byte a payload byte; a TCP segment that only acknowledges is not counted. The
proposal without the steadiness is kept beside it in `rule.tsv` and the sweep. A use Android refused must leave no
session; a camera Android opened and then cut is a use, from its open to the cut. Sessions the fixture did not make are
listed apart. `sweep.tsv` gives the rule's verdict on each communication case under other thresholds (3 to 40 packets,
256 B to 4 KB, windows of 2, 5 and 10 s).

The trace counts what passes the engine's one counting place for an app's bytes: a UDP datagram is one event, so its
events are the datagrams of the rule; TCP's are the app's payload writes and reads, not its segments, so TCP's own
acknowledgements are not counted, as the rule's unit asks, and a read or a write may span segments
(scripts/real-apps/FORMAT.md, section 1). The product counts packets each way per second (ADR 0061, decision 1): its
counter is to count the same unit, payload-bearing packets and payload bytes, and where it cannot leave pure
acknowledgements out, the rule is to be measured again on it.

### Where

`.github/workflows/sensor-spike.yml` builds once and runs `run.sh` on an emulator of each version, a job each, on
GitHub's runners (the product lane's emulator checks run on GitHub since 2026-12-17), each image pinned by
`lab/sensor-log/emulator-images.tsv` (CI's rows for 10, 12, 14, 15 and 17; Android 11's and 16's are the gaps lab's
images), with its audio device (the null backend; the guest still read samples that were not all zero) and two emulated
cameras. Its first run (50771873617, at 5fc5477e) led to the fixes below; the results are its second run's
(50792586634, at 766d090a), all six versions' jobs on one commit.

**Android 17 is not measured.** It ran twice in each of the two runs, with the newest emulator build and CI's GPU mode,
and with CI's pinned build and the guest's own rendering; in all four jobs it booted, then its SurfaceFlinger aborted
("Assertion failed: !rcEnc->featureInfo()->hasReadColorBufferDma", 2 to 20 times) and the system server started again
behind it, so the package service refused every install ("Failure calling service package: Broken pipe") and no case
ran. It is the fault that took Android 17 out of CI's versions lane (docs/ci-flakes.md, 2026-12-17); the workflow no
longer runs it, and its pin stays for an emulator build or an image that does not abort.

### The A40

The A40 (Samsung Galaxy A40, Android 11, One UI) is the lab's only maker's phone. The run names it by its serial and
records no identifier of it; it checks the call state before each step that drives its screen; it keeps only the
fixture's own lines and the observer's sessions within the fixture's uses, never the phone's log; and the observer
shows every other app as `other`.

### The Galaxy A56 (the real calls; run 2026-12-21)

The call cases run on the maintainer's own Galaxy A56 (SM-A566B, Android 17), which keeps its Advanced 0.2.1: on
2026-12-21 the maintainer chose a lab build beside it over removing it. `-Pdatapavan.labPackage=true` builds Advanced's
debug build, with the lab trace and the observer, as `org.visadahyu.datapavan.advanced.lab`, named "Datapavan Advanced
lab" (`android/app/build.gradle.kts`): only the debug build type takes the suffix, so no release task makes it, and it
needs the lab trace, which a release variant refuses. What Android keys on the package follows it (the two providers'
authorities, `.androidx-startup` and `.network.capture`, and the `:network` process), and neither build defines a
permission, so the two install side by side, each signed by its own key. The maintainer installs it from their own
terminal and removes it after the session.

`run.sh --phone --calls --installed --package org.visadahyu.datapavan.advanced.lab` runs the session (`check.py --cases
phone-calls`). It installs nothing and sends no key, tap or setting to the phone; before each step it reads the call
state and the audio mode, and stops if either is not idle. Its preflight only reads: the lab build is installed as a
debug build, no app is the always-on VPN, and no VPN is up. Only one VPN can be active at a time, and the lab build's
tunnel would take the place of the released Advanced's, or could not start beside an always-on one: the maintainer
switches 0.2.1's tunnel off, and its Always-on VPN if set, before the session, and on again after. The run then gives the
lab build its own VPN consent and usage access (gone with the app), and starts its tunnel, the trace (with room for
1,048,576 events) and the observer, which names the call apps (WhatsApp, IMO, the phone's own call screens) besides the
project's and shows every other app as `other`. For each case it says what the maintainer does, waits for a call's audio
mode (a call already up when the case begins is the case's, since the first session: Results, "The Galaxy A56"), then
reads only the mode until the call ends; the case's window runs from 10 s before the call's mode was first read to 5 s
after its end. After each call it drains the trace, keeping within the window every app's traffic (the call apps'
by their UIDs, every other app's UID replaced) and nothing outside it, and removes the trace's file from the phone. At its
end it keeps the observer's sessions within the windows, stops the observer, the trace and the lab build's tunnel (never
during a call), and leaves 0.2.1 as it was. It is the observer's first run on Android 17.

The cases, each a call the maintainer makes to their other phone or to a person: in WhatsApp and in IMO each, an ordinary
voice call; one where this side is silent for 30 s, then the other side for 30 s; one where this side is muted for 30 s;
a video call with this side's camera on, off for 30 s, and on again; and one ordinary call through the carrier. The call
forced over TCP, the call through a chained circumvention tool, and an app that uploads while it records are left for a
later session.

## Results

Each criterion per version, from the spike workflow's third run (50808846792, at 7b241ca2, the check as the spike's
review left it: the candidates at the open, criterion 5 added) and the A40's attended runs. A recording is counted once
per app; a camera once per opening.

| Android | Logged | Within 1 s | Silence right | Among candidates | First when alone | No call as screen off | No false call | Refused left none |
|---|---|---|---|---|---|---|---|---|
| 10 | **33 of 45** | **32 of 33** | 24 of 24 | 33 of 33 | 26 of 26 | 4 of 4 | **28 of 29** | none refused |
| 11 | 39 of 39 | 39 of 39 | 32 of 32 | 39 of 39 | 31 of 31 | 5 of 5 | **33 of 34** | 6 of 6 |
| 12 | 42 of 42 | 42 of 42 | 35 of 35 | 42 of 42 | 34 of 34 | 5 of 5 | **36 of 37** | 1 of 1 |
| 14 | 43 of 43 | 43 of 43 | 35 of 35 | 43 of 43 | 35 of 35 | 5 of 5 | **37 of 38** | none refused |
| 15 | 43 of 43 | 43 of 43 | 35 of 35 | 43 of 43 | 35 of 35 | 5 of 5 | **37 of 38** | none refused |
| 16 | 43 of 43 | 43 of 43 | 35 of 35 | 43 of 43 | 35 of 35 | 5 of 5 | **37 of 38** | none refused |
| 17 | not measured | | | | | | | |
| A40 (11) | 22 of 22 | 22 of 22 | 17 of 17 | 22 of 22 | 16 of 16 | not measured: no call ran (below) | 22 of 22 | 4 of 4 |

The one false call on every version is `comm-ack-udp-off`, an upload acknowledged as a QUIC upload is, read as a call
(the rule, below). The background recordings 30 s and 90 s after leaving were logged on 12 to 16 with the fixture first,
in the "just left" tier; on 11 Android refused them, and on 10 it did not list them.

Apart from that false call and Android 10's list, every criterion held on Android 11 to 16, and no session was logged
that the fixture did not make. The log's start came
within tens of milliseconds of the fixture's own; a camera's end 116 to 268 ms after it was closed on the emulators, and
500 to 574 ms on the A40. "No call as screen off" counts the phone's own calls (`adb emu gsm`, answered, the screen off,
two recordings) and the fixture's synthetic call (`MODE_IN_COMMUNICATION` with two-way traffic in a voice call's rhythm,
to the lab's peer: screen off, screen on, and with a camera): every one was logged as a call. No real call was measured
(the rule, below). "No false call" counts every session of a case without a call: none was logged as a call, the
communication cases with no traffic, a burst, sparse traffic or a one-way upload among them. "Refused left none" counts
the uses Android refused at the open; a camera that Android opened and then cut is a use (Who may record, below).

**Android 11 missed one session's candidates at its open in the second run.** In `act-mic` the fixture starts recording
as its activity is created, before Android has written its `ACTIVITY_RESUMED` in the usage events, so the observer's
reading at the open did not list it (the Google app, as the assistant, came first); the reading at the close listed it
first: 36 of 37 among the candidates and 28 of 29 first in that run, every one in the third. Any recorder started from a widget
or a shortcut starts so. BH2's build is to rank each open session again a moment after its open (for example at the
next reading, or 2 s later) and show that ranking as the session's candidates, and to read the usage events at a
sensor session's open and close outside ADR 0046's rate limits, or measure the candidates under them; the spike read
them with no limit.

**Android 10 fails criterion 1, through Android's own list.** In both runs the Android 10 emulator image left some of the
fixture's recordings out of its list of recordings: 10 of 27 in the first run, 9 of 28 in the second, all but one started
while the screen was on (in an activity, from a service, the modes asked for, the synthetic call with the screen on, the
background ones), and the fixture's own reading of its recording's configuration (`AudioRecord.getActiveRecordingConfiguration`)
found nothing either, so Android listed them nowhere; they had sound (samples not zero), so on 10 an app in the
background with no service recorded with sound and was listed nowhere. One more, the second of two apps, was listed only
once the first stopped and it had audio, 2.9 s late. On that image the Google app listens for its wake word (`HOTWORD`)
with the microphone while the screen is on, in software. The control disabled the Google app and ran four of the cases
again, three of them missed in both runs: all four were listed and logged within 1 s. So on the Android 10 emulator
image, while the Google app listened for its wake word, a recording an app started could be absent from the list Android
gives every app, and the log could not see it: a limit of Android 10's list, not of the log. No Android 10 phone ran (most
phones listen for a wake word through a separate processor), and a user cannot tell whether the assistant listens, so the
view's "What this view cannot see" is to say for Android 10, plainly: "On Android 10, Android can leave a recording out of
what it tells apps, so the log can miss it (seen while the assistant listened for its wake word)." Android 11 to 16,
with the same Google app listening, listed every recording.

### Who may record, by start mode

As the fixture read it (the lab app targets API 37), on the emulators (the second run) and the A40:

| | 10 | 11 | 12 | 14 | 15 | 16 | A40 (11) |
|---|---|---|---|---|---|---|---|
| Activity, every source and the camera | audio | audio | audio | audio | audio | audio | audio |
| Activity, the screen then off | audio (not listed) | audio | audio | audio | audio, then silence | audio, then silence | audio |
| Service started while visible, screen on or off | audio | audio | audio | audio | audio | audio | audio |
| Service started from the background, microphone | starts, audio (not listed) | starts; recording refused | service refused | service refused (its type) | service refused (its type) | service refused | starts; recording refused |
| Service started from the background, camera | starts, opens | starts; camera refused | starts; camera refused | service refused | service refused | service refused | starts; camera refused |
| Background, no service, microphone | audio (not listed) | refused | audio | audio | audio, then silence | silence | refused |
| Background, no service, camera | opens | refused | opened, then cut | opened, ran 4 s | opened, then cut | opened, then cut | refused |
| Two apps at once, one in front | the other not listed until the first stopped | the other's silence until the first stopped | the same | the same | the same | the same | the same |
| During the phone's own call | silence | silence | silence | silence | silence | silence | not run |

"Refused" is the recording not created or the camera disabled at its open; "service refused" is
`ForegroundServiceStartNotAllowedException`, or on 14 and 15 a `SecurityException` for the service's microphone or
camera type. "Opened, then cut": the camera opened, and Android cut it with an error 0.01 to 0.6 s later over the two
runs (`ERROR_CAMERA_DEVICE` on 12, `ERROR_CAMERA_DISABLED` on 15 and 16); in the second run one frame came, delivered at
the close, on 12 and 15, and six on 16; the log logged that short use, from its open to its cut. A receiver held open (`goAsync`) is how the fixture records with no service, and Android 12 and 14 let it
record with audio; whatever Android gave it, the log logged the session with its silence. A recording during the phone's
own call is given silence on every version, and logged as during a call.

### The rule for `MODE_IN_COMMUNICATION` (proposed, provisional until the A56's real calls)

Each communication case on Android 10 to 16, by the engine's trace in 5-second windows (two whole windows each):

| Case | Each way per window | Seconds with both ways | Proposed rule | With steadiness |
|---|---|---|---|---|
| `comm-echo-off`, `comm-echo-on`, `comm-camera-echo-off`, `echo-normal-off` (the fixture's synthetic call) | 250 packets, 40 KB | 5 of 5 | call | call |
| `comm-burst-off` (30 datagrams each way in 150 ms, once every 5 s) | 30 packets, 4.8 KB | 2 of 5 | **call** | not a call |
| `comm-sparse-off` (one datagram each 2 s, answered) | 2 to 3 packets | 2 to 3 of 5 | not a call | not a call |
| `comm-upload-udp-off`, `comm-upload-tcp-off` (one way, nothing back) | 250 packets up, none down | 0 of 5 | not a call | not a call |
| `comm-none-off` (no traffic) | none | 0 of 5 | not a call | not a call |
| `comm-ack-udp-off` (an upload over UDP, every third datagram answered with 40 bytes, as a QUIC upload is) | 250 up, 40 KB; 83 down, 3.3 KB | 5 of 5 | **call** | **call** |
| `comm-ack-tcp-off` (an upload over TCP, 16 bytes back each second) | 245 up, 40 KB; 4 to 5 down, 64 to 80 B | 4 to 5 of 5 | not a call | not a call |

(`echo-normal-off` has no call mode, so it is no call whatever its traffic.) ADR 0060 decision 1's proposal, at least 10
packets and 1 KB each way in each 5-second window, called the bursty exchange a call. **The rule the spike proposes**
adds steadiness: in each 5-second window of the session, one app other than Advanced sent and received at least 10
packets and 1 KB each way, **and did both in at least four of the window's five seconds**; a packet is a UDP datagram
or a TCP segment that carries payload, a byte a payload byte, and a TCP segment that only acknowledges is not counted.
A session is split where that starts or stops holding, as decision 1 says. On every version it gave every case above its
verdict, and kept doing so under every other threshold the sweep tried (3 to 40 packets, 256 B to 4 KB, windows of 2, 5
and 10 s, the seconds at 80 % of the window), where the proposal alone was right in 18 of the 45.

**It is provisional.** Every call it was set on is the fixture's own: 50 datagrams a second each way, every second. No
real call ran (the A40 could not make one, and the call cases moved to the Galaxy A56), and the steadiness makes the rule
stricter than the proposal. Its errors do not weigh the same:

- **A real call read as no call** keeps that stretch's times and candidates in the history and can raise the notice: the
  record of the user's calls that ADR 0060 decision 3 exists to prevent. The likely case is a silent side. With silence
  suppression a voice app sends a comfort-noise packet about every 400 ms (an estimate, not measured here), about 12
  packets a window, each about 25 to 45 bytes of UDP payload (a few bytes of audio, the RTP header, the SRTP tag, header
  extensions; an estimate), so about 300 to 550 bytes a window: under the 1 KB each way. So a window where one side is
  silent would read no call, and the call would be split. The same is open for one side muted, video off, a call relayed
  over TCP or TLS (TURN on port 443, where UDP is blocked), and a call through the user's circumvention tool.
- **A recording read as a call** keeps it out of the history and the notice: the stalkerware case of decision 8. Besides
  the traffic an app makes on purpose, which decision 8 accepts, an ordinary upload with its acknowledgements can be
  two-way and steady: over QUIC, acknowledgement datagrams come back every few packets, every second. The cases
  `comm-ack-udp-off` and `comm-ack-tcp-off` measured it in the third run: on every version the UDP one, small replies
  every second, met the proposed rule in every window and was logged as a call; the TCP one, a few bytes back a second,
  did not. So **the proposed rule cannot tell an app that sets `MODE_IN_COMMUNICATION` and uploads over UDP with small,
  frequent replies from a call**, with no traffic made on purpose: wider than decision 8's accepted limit.

**What that means for the design.** A session counted as a call keeps no time and no candidates in the history, only the
day's count and minutes (ADR 0060, decision 3), and raises no notice. So an app that records could set
`MODE_IN_COMMUNICATION` and upload what it records over QUIC, and look like a call, keeping its recording out of the
history's detail; "Now" would still show the session live with its candidates. The choices are the maintainer's, not
decided here, and each is to be measured with the A56's real calls:
- only the phone's own call modes (`MODE_IN_CALL`, `MODE_CALL_SCREENING`, `MODE_CALL_REDIRECT`) get the reduced record,
  and a session under an app's own `MODE_IN_COMMUNICATION` keeps its times and candidates, so that a messenger's call is
  in the history as any recording is, with what that costs the call log decision 3 was meant to avoid;
- the rule adds a test of the replies, their sizes or their rhythm (a call's media comes both ways in packets of a
  similar kind; an upload's acknowledgements are small and follow its own packets), set from real calls and real
  uploads;
- a session under an app's communication mode is kept as a call only within the day's count, with its candidates kept
  apart for "Now" and not in the history, as decision 3 does now, its limit said in "What this view cannot see".

(Superseded on 2026-12-21: ADR 0060 drops the traffic test for what counts as a call; "What this means" below. The
paragraph is kept as it was written.) **What BH2's build does about it,** until the A56's calls set the thresholds: it does not take the rule as final; it
errs toward the call for a session already counted as one (a stretch between two that hold, or after one, within a
grace to be set, stays a call), so that a silent side does not split a call into the history; and it counts packets in
the rule's unit (ADR 0061's per-second counter, payload-bearing packets and payload bytes), or the rule is measured again
on what that counter counts.

**The A56's cases, the maintainer making each call,** each with the windows that held and failed, so that the packets,
bytes and seconds are set from them and the byte term checked against comfort noise: an ordinary voice call; one side
silent for over 10 s; one side muted; a video call with the camera off and on; a call forced over TCP; a call through a
chained circumvention tool; and, as a recording that is no call, an app uploading while it records. The first session
ran on 2026-12-21 (Results, "The Galaxy A56"): what it measured of the rule, and what it means for the choices above,
are there.

### Call screening and `MODE_IN_CALL` asked for by an app

On Android 10 to 16 and the A40, the fixture asked for `MODE_CALL_SCREENING` and for `MODE_IN_CALL` from its service and
got `MODE_NORMAL` each time; `MODE_IN_COMMUNICATION` it got every time. So an app can claim a call only through
`MODE_IN_COMMUNICATION`, as ADR 0060's context reads AOSP, and the rule above is the only guard needed for it.

### The A40, the fixture's own rows (2026-12-21, no observer: the criteria are not measured here)

Run `r20261221094122`: the A40 (Samsung Galaxy A40, Android 11, firmware build RP1A.200720.012.A405FNXXU4CWC3,
security patch 2023-03-01), the lab-phone fixture installed by the maintainer, `run.sh --phone --fixture-only
--installed`: the screen on and unlocked throughout, no traffic, the call state idle before each step. Advanced 0.2.1
stayed on the phone as it was, so the network part's observer did not run: these rows say only what Android gave the
fixture, as the fixture itself read it, and measure none of the spike's criteria. Each use lasted 4 s (6 s for the
second app's).

| Case | Where | Source or camera | What Android gave |
|---|---|---|---|
| act-mic, act-voice, act-camcorder | the activity, on screen | `MIC`, `VOICE_COMMUNICATION`, `CAMCORDER` | audio, never silenced (about 94 % of the samples not zero: the microphone's own, never kept) |
| act-camera | the activity | camera 0 | opened in 169 ms, 44 frames |
| act-mic-camera | the activity, both at once | `MIC` and camera 0 | audio, not silenced; the camera opened, 52 frames |
| fgs-mic-on, fgs-camera-on | a service started while visible, then Home | `MIC`; camera 0 | audio, not silenced; the camera opened, 53 frames |
| bg-fgs-mic | a service started from the background | `MIC` | the service started, but the recording could not be created (`AudioRecord` not initialised): refused, not silenced |
| bg-fgs-camera | the same | camera 0 | refused: `CAMERA_DISABLED`, "disabled by policy" |
| bg-mic | the background, no service | `MIC` | refused: not initialised |
| bg-camera | the same | camera 0 | refused: `CAMERA_DISABLED` |
| two-mic-on | one app's activity in front, the other's service started while visible | `MIC` both | the app in front got audio throughout; the other got silence from its start until 75 ms after the first stopped, then audio |
| two-cam-mic | one app's camera in front, the other's service recording | camera 0; `MIC` | both ran, the recording never silenced |
| mode-screening | the service asks for `MODE_CALL_SCREENING`, then records | `MIC` | the mode stayed `NORMAL`; audio |
| mode-in-call | the service asks for `MODE_IN_CALL`, then records | `MIC` | the mode stayed `NORMAL`; audio |

What these rows show on Samsung's Android 11: a recording or a camera started in the background is refused outright,
not given silence, both with no service and from a service Android 11 still let start in the background (the while-in-use
rule of Android 11); a second app recording at once gets silence while the app in front records, and its audio back as
soon as the first stops; an app cannot set `MODE_CALL_SCREENING` or `MODE_IN_CALL`, so on this phone only
`MODE_IN_COMMUNICATION` is an app's word for a call.

**The torch** (the case `watch-torch`: the fixture's watch, with no permission, while the torch was turned on and off
from Quick Settings): Android told the torch's callback "on" and then "off" for camera 0, and cameras 0, 1 and 2 stayed
available throughout. So on the A40 the torch is not seen as a camera in use: the camera's availability, which the log
reads, does not change; a torch line in the log would come only from the torch's own callback.

### The A40, with the observer (2026-12-21)

Runs `r20261221101759` (10 sessions; it stopped at the A40's second unlock, below) and `r20261221105748` (the other 14
cases, 12 sessions and 4 refused uses), the maintainer at the phone: Advanced 0.2.1 replaced for the session by the debug
build with the observer and the lab trace (at the maintainer's word; 0.2.1 reinstalled after), the fixture installed by
the maintainer, the screen turned off by the run seven times and unlocked by the maintainer with the PIN each time. Every
package that was not the project's shows as `other` in the observer's dump; only the sessions within the fixture's own
uses were kept.

Every criterion held on all of it: 22 sessions logged of 22; start and end within 1 s, 22 of 22; the silenced state right,
17 of 17 recordings; the fixture among the candidates, 22 of 22, and first in each of the 16 sessions where it was the only
app of the run using a sensor; each of the 4 uses Android refused (the background's recording and camera, with and with no
service) left no session. No session the fixture did not make was logged.

- **Times.** The log's start came 17 to 47 ms after the fixture's own; its end 25 to 57 ms after for a recording, and 500
  to 574 ms for a camera: on the A40 Android tells that a camera is available again about half a second after it was
  closed.
- **Screen off.** A recording started in the activity kept its audio after the screen went off, here as Android said and
  the log said (`act-mic-screenoff`). The services' recordings and camera with the screen off were logged with the screen
  off and no call, as they were.
- **Two at once.** Android gave the app in front audio and the other app's service silence while both recorded, and the
  second its audio back as soon as the first stopped; the log had each change. The ranking put the silenced service (its
  declared type the sensor's) above the app in use whose recording Android let through: right as candidates, but the
  order does not yet use the silence, which this record's results discuss.
- **The silence over time.** In `two-mic-off` Android gave the second app audio for 132 ms, until the first app's
  recording began, then silence; the log held both, the fixture read only the silence, since it reads its own state after
  each 100 ms chunk. The check compares the states over time: each state the fixture read must be the log's within 1 s of
  the read, and each the log held that the fixture could have read must be one it read; a state held under 300 ms before
  the fixture's first read is one it could not see.
- **`MODE_IN_COMMUNICATION` with no traffic** (`comm-none-off`): the fixture set the mode, and its recording with the
  screen off was logged as use while the screen was off with no call, as it was. No case with traffic ran on the A40: the
  lab's peer on the lab's computer was not reachable from the phone through the computer's firewall, and the call rule's
  cases on a phone wait for the A56 (below). The rule is measured on the emulators.
- **The torch:** the log had only the torch's own callback, on and off, and no camera session; while the fixture had the
  camera open, the torch was told unavailable.
- **The A40 and adb.** The A40 leaves adb for a while when it is unlocked, and once stayed listed while its shell answered
  nothing: the first attended run stopped there. The run waits up to 3 min for the device after such a failure, bounds each
  command at 90 s and reconnects after a hang (`run.sh`).

**Not measured on the A40.**
- **The real call** through Jitsi or Meet: the maintainer could not make it with this phone; the call cases on a phone
  are to be done later on the Galaxy A56, at the maintainer's word of 2026-12-21. So the criterion "no call recorded as
  use while the screen was off without a call" has no phone row yet; the emulators' rows hold it for the phone's own call
  and the fixture's synthetic call.
- **Face unlock:** in the one attempt the screen was woken at the lock screen and the phone was not unlocked by face within
  2 minutes; the observer logged no camera session and no camera unavailable in that window. Whether face unlock on the A40
  opens a camera Android tells apps of is not known from it.

### The Galaxy A56, real calls (2026-12-21)

Run `r20261221151443` (`build/sensor-log/a56-calls-20261221T151443Z/`): the maintainer's own Galaxy A56 (SM-A566B,
Android 17, firmware CP2A.260605.016.A566BXXSFDZK1, security patch 2026-11-05), the lab build beside Advanced 0.2.1
(Method, "The Galaxy A56"), the maintainer making each call from the phone, its screen on in every session; the run
sent the phone no key or tap, and changed nothing of it but the lab build's own state. It is a real Samsung phone, real
apps and real calls, and the observer's first run on Android 17.

**How the run went.** The run's own reading of the audio mode, once a second from outside the app, found each call's
mode at the moment the observer's listener reported it, so the windows were set where the calls were. Its nine drains
of the trace held 118,361 events, none dropped, and kept 29,753, those within the windows. The observer logged 17
sessions, 15 of them within the windows; the two others fell in a stretch with no window (below) and were dropped, as the
phone's rules say. With no fixture there is no independent list to hold the observer to; what it logged agrees with the
modes the run read and with what the maintainer did. Two faults of the run and the check were found and fixed after it:

- **A call already up when a case began was dropped.** Right after the IMO video call of the fifth window ended, another
  IMO call began (a ring, then the camera for 127 s and the microphone for 14 min 5 s). The next case waited for the
  phone to be idle, gave up after 10 minutes, and set no window, so that call's traffic was not kept, and the check judged
  its sessions on windows without trace (no call in 0 of 168). The run now takes a call already up as the case's, and the
  check judges a phone's session only over the part inside its window, giving no verdict where less than a window of it
  was traced (`untraced`). The table below is the check as fixed (its first output is kept beside it,
  `summary-first-check.txt`).
- **The calls did not follow the plan,** as the maintainer could make them, so the cases' names are not what each window
  holds. The check now says what each window shows (the phone's own call mode, the first candidate of each recording and
  camera); the table names each window by that.

Each window, by what the run shows it was (the call app is the first candidate of every session; the packets and bytes
are the call app's, each way, per 5-second window; "the rule's verdict" is the traffic rule's, which the check judged
when this was written and reports beside the phone's own call since ADR 0060's amendment of the same day):

| Window (planned case) | What it was | What Android reported | Logged | The rule's verdict | Right? |
|---|---|---|---|---|---|
| 1 (`call-wa-voice`) | IMO in front, the front camera on, no microphone: a video call begun and dropped before the microphone opened, it seems (not one of the maintainer's calls) | camera 1 for 21 s; `IN_COMMUNICATION` for 22 s; no recording | 1 camera session, IMO first | split, 3 of 4: IMO's traffic (a 12.8 MB download in the first window, then 13 to 58 KB each way) | read in part as a call with no conversation |
| 2 (`call-wa-silent`) | **the carrier's call** (the maintainer's first call, on the speaker; the other side's voice came with heavy noise, on the carrier's line, which no VPN carries) | `IN_CALL` for 1.0 s, then `IN_COMMUNICATION` to the end; the call state off the hook; Samsung's in-call screen recording `VOICE_COMMUNICATION` for 69 s, from 12 s into the call | 1 recording, the in-call screen first | **no call**, 0 of 13: the recording began under `IN_COMMUNICATION`, and the call's voice passes no VPN | **wrong** |
| 3 (`call-wa-muted`) | a WhatsApp voice call, 186 s, with stretches where one side was quiet or muted | `IN_COMMUNICATION`; `VOICE_COMMUNICATION` for 8 s, then `MIC` for 177 s | 2 recordings, WhatsApp first | call, 1 of 1 and 35 of 35 | right |
| 4 (`call-wa-video`) | a WhatsApp call that rang 23 s and was not answered; no camera | `IN_COMMUNICATION`; `VOICE_COMMUNICATION` for 23 s | 1 recording, WhatsApp first | no call, 0 of 4: 12 to 21 packets each way, 0.2 to 1.3 KB, both ways in 4 or 5 of 5 seconds | no conversation; the microphone was open |
| 5 (`call-imo-voice`) | an IMO video call, 188 s; then the second IMO call above, untraced | camera 1 for 188 s; `VOICE_COMMUNICATION` for 175 s; then a ring (`RINGTONE`), the camera, an audio source numbered 16 for 4 s, and `VOICE_COMMUNICATION` for 14 min | 2 sessions, then 3 | call, 37 of 37 and 34 of 34; the three later sessions `untraced` | right |
| 6 (`call-imo-silent`) | no window (the fault above) | | | | |
| 7 (`call-imo-muted`) | an IMO voice call, 18 s | `IN_COMMUNICATION`; `VOICE_COMMUNICATION` for 18 s | 1 recording, IMO first | **split**, 2 of 3: the last window had 24 packets and 0.7 KB down | **wrong** |
| 8 (`call-imo-video`) | an IMO video call that rang on the A56, 82 s | `RINGTONE`; camera 1 for 85 s; source 16 for 4 s; `VOICE_COMMUNICATION` for 82 s | 3 sessions, IMO first | call, 17 of 17, 1 of 1, 16 of 16 | right |
| 9 (`call-carrier`) | **the carrier's call** | `IN_CALL` for 1.1 s, then `IN_COMMUNICATION`; the in-call screen recording `VOICE_COMMUNICATION` for 60 s, from 4 s into the call | 1 recording, the in-call screen first | **split**, 1 of 11: the one window that held was IMO's own background traffic (31 and 32 packets, 38 and 25 KB, both ways in 4 of 5 seconds), not the call | **wrong** |

No session was logged with the screen off, so criterion 4 (12 of 12) says nothing here. The planned WhatsApp video call,
a timed mute and a timed silence, and an IMO voice call of over a minute are not in the run; the quiet stretches of
window 3 are, without a record of which side was muted and which was silent.

**What the real calls show about the rule.**

- **The phone's own call is not "under the phone's own call mode" on this phone.** In both carrier calls Android 17 on
  the A56 reported `IN_CALL` for about a second, then `IN_COMMUNICATION` until the call ended, and Samsung's in-call
  screen held a `VOICE_COMMUNICATION` recording through the call; the call's voice goes over the carrier, so no traffic
  passes the tunnel. The rule's first clause (a session under `IN_CALL`, `MODE_CALL_SCREENING` or `MODE_CALL_REDIRECT`
  is a call) never applied, and its traffic clause cannot hold for a carrier call. Read as an episode, from the phone's
  own call mode to the next `NORMAL` (the check's verdict since ADR 0060's amendment of the same day), both carrier calls
  are calls, and no messenger session falls in one. The reviewer's major 1 holds here in full: under the traffic rule
  both calls would keep their times and candidates in the history, with the in-call screen named first.
- **The carrier's calls went over Wi-Fi Calling, most likely.** Wi-Fi Calling is on on the A56 (the maintainer,
  2026-12-21). Android carries a Wi-Fi call's voice to the carrier through its own IWLAN tunnel, which no app's VPN
  takes in (Google's comment on issue 250529027 names IWLAN among what is exempted from the VPN; the platform gaps' G9,
  [docs/platform-gaps/M4-PREREGISTRATION.md](../platform-gaps/M4-PREREGISTRATION.md)), and a VoLTE call's voice goes over
  the carrier's own IMS network, apart from the network apps' traffic uses (not checked here): either way the calls'
  voice was never in the trace. The second of `IN_CALL` before `IN_COMMUNICATION` may be how Samsung's IMS stack reports
  a Wi-Fi or VoLTE call. The run cannot tell which bearer each call used: it read only the call state and the audio mode.
  A carrier call with Wi-Fi Calling off (over VoLTE, or the circuit-switched network) is a case still to run, to check
  that the phone's own call begins the same way.
- **Connected messenger calls met the rule's packets and steadiness with room; the bytes are the thin term.** In every
  window of every connected call both directions carried at least 23 packets and flowed in all five seconds. WhatsApp's
  quiet side (this side muted or silent) sent 25 to 33 packets of about 45 bytes; its four quietest windows carried
  1,112 to 1,330 bytes, 9 to 30 % over the 1 KB term. IMO's quiet side sent 24 packets of about 30 bytes, 0.7 KB, under
  it, and that window split the 18-second call: the comfort-noise case the review estimated, seen once, on IMO.
- **No byte term separates the real calls from the ringing.** WhatsApp's unanswered ring carried 12 to 21 packets each
  way in 4 or 5 of every 5 seconds, so packets and steadiness took it for a call, and only its bytes (0.2 to 1.3 KB) did
  not. At every byte term from 256 B to 1.5 KB, either a window of the ringing holds or IMO's quiet window fails
  (`summary.txt`, each session's `bytes_sweep`).
- **The rule takes any app's traffic, not the recording app's.** In the second carrier call an unrelated app's background
  exchange met it in one window; in window 1 IMO's own traffic, with the camera on and no microphone, met it in three of
  four. Judged on the first candidate's own traffic only (`own_app_held`), the carrier call's window no longer holds,
  and the other verdicts stay the same.
- **The candidates were right in every session:** the call app first, by its typed foreground service and its screen in
  use (or its screen alone), Samsung's in-call screen for the carrier's calls. WhatsApp moved its recording from `VOICE_COMMUNICATION` to
  `MIC` 8 seconds into its call, so the source does not mark a call either; IMO used an audio source numbered 16, which
  the observer's table of AOSP's sources does not name, for about 4 seconds at each ring.

**What it means for the maintainer's three choices** (after the third run, above; set out, not decided):

- **Whatever is chosen,** the phone's own call is to be followed from its call mode to the next `NORMAL`, or taken from
  another sign (the phone's in-call screen with its call's foreground service, or the call state, which needs
  `READ_PHONE_STATE`, a permission Advanced does not ask for), or the carrier's calls on this phone go into the history
  with their times.
- **Only the phone's own calls reduced:** the data raise no technical bar. Every messenger session would keep its times
  and candidates, and the candidates named the messenger first every time, so the history would say when the user talked
  on WhatsApp or IMO: the record of calls decision 3 meant to avoid.
- **A test of the replies:** what these calls support is narrower than the choice. A quiet side's packets (WhatsApp's
  about 45 bytes, IMO's about 30) are as small as an upload's acknowledgements (the emulators' case: 40 bytes), and the
  bytes do not separate a ring from a quiet call; a test of the recording app's own traffic would have removed the two
  windows taken from other traffic here. Whether any test of sizes or rhythm tells an acknowledged upload from a quiet
  side is not shown by these data.
- **An app's communication mode kept as a call within the day's count only:** every messenger session here would be a
  call, the split IMO call and the unanswered ring included, so the traffic test's errors go; with them goes the
  history's detail of every session under the mode, also those that were no conversation (the ring with the microphone
  open, IMO's camera with no microphone) and an app that sets the mode on purpose (decision 8); "Now" still shows them
  live.

**The maintainer's choice** (2026-12-21, «راه یک (پیشنهاد)», "option one, the recommended"): only the phone's own calls
get the reduced record, counted from the phone's call mode to the next normal mode; an app's communication mode keeps
its sessions' times and candidates; no traffic test ([ADR 0060](../decisions/0060-sensor-log-and-the-usb-grant.md),
amended 2026-12-21). With no traffic test, the messenger cases need no second session; the one case still wanted is a
carrier call with Wi-Fi Calling off (above).

**The check as amended.** `check.py` judges a call by the phone's own call since the amendment, and reports the traffic
rule beside it (`rule_verdict`, `rule.tsv`, `sweep.tsv`); before Android 12, with no listener of the mode, a reading of a
mode not the phone's ends the call (`episodes`). On the A56's run it judges both carrier calls' sessions as calls
(criterion 4, 2 of 2) and every messenger session as no call (criterion 5, 13 of 13). Run again on the third CI run's
files and the A40's (copies, the evidence left as it was), criterion 4 holds for the emulator's modem calls on every
version (2 of 2 each) and criterion 5 for every other session, the fixture's synthetic call and the acknowledged UDP
upload among them (Android 10, 31 of 31; 11, 37 of 37; 12, 40 of 40; 14, 15 and 16, 41 of 41 each; the A40, 10 of 10 and
12 of 12); Android 10 still fails criterion 1, through its own list.

**Android 10's own list, named and not judged** (2026-12-22, with BH2's second unit). `check.py` counts apart a recording
that Android 10 listed nowhere, or late, only where the run itself shows that the omission is Android's: the fixture, which
made the recording and read audio from it, did not find it in Android's list either (or found it only then); and the run's
control holds, with the Google app disabled, at least one recording made, and every one of them listed at once and
logged. Without any one of these, and on every other version, it is a failure as before. On copies of the two CI runs' Android 10 files
(50792586634 and 50808846792) it names 9 and 12 recordings listed nowhere and one listed 3 s late in each, and every
other recording is logged within 1 s. So it is with the product's own log of its first run (51043625100, at 29b0d21a, read
2026-12-22): 11 listed nowhere, and `two-mic-on`'s second app, whose start was 2.9 s off, found itself in Android's list only
3.0 s after it began, once the first app had stopped. In that run the spike's observer missed one candidate on Android 11,
`act-mic`'s at its open, the case described above, and the product's log, which asks a moment later, had 39 of 39.

**The sealed history beside the log** (2026-12-23, with BH2's second unit; not run on an emulator yet). On the emulators the
run now also has the product's log write what is due and read it back (`sensor-history`), and `check.py` holds it to the same
log's sessions (criterion 6): a row for each use no call touched, the pieces of one recorder as one, with its times, its day, why
it began and ended there, the screen and the lock, its sensor, silence and candidates, and none for any other. The run notes
each call's ring and end by the device's clock, to the second, so a use whose edge lies within three seconds of where the rule
changes may be written either way. Its first run (51208744601, at a5f30926, before ADR 0060's amendment of 2026-12-23) was whole on Android 10,
11, 12, 14, 15 and 16; it judged less then, and let any use near a call pass.

Three cases were added for it (`gsm-span`, `gsm-pieces`, `gsm-near`): a recording that runs on both sides of a call, a recorder in
twelve pieces of five seconds with a call among them, and one recording that ends seconds before a call and one that begins
seconds after it. What this run cannot show is a day's record: it needs six hours of a day, which the JVM tests and the log's
model (`LogModel`, on the emulators with Android's own SQLite and Keystore) stand for.

**The run of 2026-12-23** (51299149039, at c09876db) was red on every version but Android 15, all by criterion 6, and none of it was
the product's: no row of any version has an edge near a call. The faults were the check's. It read pieces 9 to 10 s apart as two uses
only, where the rule may take them for one; it did not know that two apps' recordings may be one row, which then names both, so on
Android 12, 14 and 16 it called a row of `two-mic-off` and `two-cam-mic`, 9.7 to 9.9 s apart, no use's; and on Android 11 it held
against the log a call's silence that the fixture could not read, its first read being held back for 5.7 s, though its samples had
no sound. The check now takes who made each recording from the fixture. **The green of Android 15 said less than it seemed:** `gsm-span`,
`gsm-pieces` and `gsm-near` began within two minutes of the call before them, on every version, so they had no times whatever the
log did, and showed nothing. The run now waits the last call out before each, and the check fails a case that shows nothing.
So a recording across a call and one in pieces are held by the JVM tests alone until the next run.

**The next run of the same day** (51315879941, at ca24501f) is the first in which a recording goes on across a call, on all six versions.
`gsm-span` is one row on each, with its own two times and no word of the call; `gsm-pieces` is one row from its first piece's
start to its last one's end on Android 12, 14, 15 and 16. Criterion 6 was red on every version all the same, for three reasons:
- **The product's, on Android 11:** the row of `gsm-pieces` ended with the eleventh of its twelve pieces, and the twelfth had no times.
  The log led a piece on to the next one of its own audio session's number before any other. That emulator's audio
  server started anew eleven times in the pieces' 63 s, and counts these numbers from the beginning each time, so a piece had the
  number of the one before the last: the pieces were two uses, the second begun in the call and so without times. No row told of the
  call. A recorder that makes pieces of less than ten seconds by turns with two recordings would be split so on any version. Now a
  piece never goes on past one that was over as the next began; the number tells only between two recordings that ran at once.
  A trial on the JVM then found a second fault of the same kind, which no run had shown: a call's own recording, of the recorder's
  source and over some seconds after the call, took the recorder's next piece, so that the recorder's times ended there, 11 s after
  the call (22 of 360 made-up calls), or were lost (58). A recording that began in a call now leaves that piece to the recorder.
- **The run's, on all six:** the next case's call rang 7 to 8 s after the second recording of `gsm-near` ended, within the ten seconds, so its
  missing row did not show what the case is for. The run now waits there too.
- **The check's, on Android 10:** it held every recording across a call to have had sound away from it. Android 10 silenced `gsm-span` 1.2 s after
  its start, 17 s before the ring, and to its end, as the Google app listened; the row said so, rightly. The check now asks the
  log's own states away from the call.

On Android 10 four of `gsm-pieces`' twelve recordings were logged: six had sound and Android listed them nowhere, and two, begun in the
call, Android's audio server refused (`createRecord` returned -22, as the Google app's own recording was opened and closed). So its pieces are
judged on the other five versions alone. The FAIL line now names what is at fault; the check had it on lines of the summary that are easily
passed over.

**What the phone's own apps connect to around a call** (ADR 0060, decision 3, amended 2026-12-23) is noted by the same run, not judged: an
incoming call from a made-up number that is in no contacts, taken after five seconds and ended fourteen later (`net-taken`), and
one that rings for twenty and is not taken (`net-missed`), each for 80 s from the ring, beside a quiet stretch of 80 s before
any call of the run (`net-quiet`); and for every call of the run, the ten seconds from its ring. `call-network.tsv` has, for the
phone app, the telephony parts and Google Play services, how many connections each opened and at which second, by Datapavan's own
connection log; the rest is a number, and no address is kept. In run 51299149039 (the engine's own trace gives the same numbers;
the ring is by a clock read to the second):
- Android 10, 11, 12 and 15: none in the quiet stretch, none around either call, while Play services opened 55, 18, 27 and 27 in the
  run's twenty minutes;
- **Android 14:** none in the quiet stretch; **Play services opened one within 1.3 s of the ring in all seven calls of the run,** taken or
  not (0.4 s for `net-taken`, 0.8 s for `net-missed`), and the phone app one, 1.2 s after the first;
- Android 16: two of Play services' in the quiet stretch, at 71.7 s, none around the call taken, and two at 63.8 s of the one not
  taken: no sign of the calls;
- the phone app opened none on any version but that one, nor did the telephony parts;
- so the connection log can date a call, on an emulator with no account too, and by Play services more than by the phone app.

In run 51315879941 Play services opened one within 1.4 s of the ring on Android 14 in five of the seven calls, the one not taken among them,
and the phone app one, 0.7 s after the first; on the other versions nothing told of a call.

These are two runs, and what the connections were for is not known. The emulators have no account and no SIM of an operator: an app
that connects to nothing there may well do so on a phone.

## What this means

- **The log is feasible as ADR 0060 decision 1 places it.** In the network part's process, with no permission, the
  recording callback and the cameras' availability told every session on Android 11 to 16 and the A40 within tens of
  milliseconds of its start and end (a camera's end 116 to 268 ms late on the emulators, about half a second on the A40),
  with the silence Android gave it, the screen, the lock and the call mode, and nothing that was not a session. BH2 can
  build the observation on it.
- **Android 10's own list misses recordings,** on its emulator image while the Google app listened for its wake word; the
  view says so for Android 10 (Results).
- **The candidates' order is provisional.** It is the first proposal with three changes: a service that declares the
  sensor's type ahead of one that does not, and an app without the sensor's permission last, both from Android's own
  rules (the runs had no other app to test them against); and an app whose screen was left in the last two minutes
  before the assistant, set on the same cases it then passed. An app just left and an accessibility service share a tier
  and are shown as equal until a fixture of the project's with an accessibility service is measured. The fixture was
  among the open's candidates and first wherever it was alone in every session but Android 11's `act-mic`, missed at the
  open as Android writes an activity's resume after a recording that starts at its creation: the build ranks a session
  again a moment after its open.
- **Two apps at once.** Android gives the app in front audio and the other's service silence; both sessions carry the
  same list, so one of them names the wrong app first. The build's rule, from Android's own arbitration and these runs:
  where two sessions overlap and Android silenced one, the session with audio ranks the app in use (or the latest
  started) first and the silenced one the others, with a JVM test and the two-app cases as its check.
- **What counts as a call is the phone's own call** (ADR 0060, amended 2026-12-21, the maintainer's choice after the
  A56's calls): from Android's report of one of the phone's call modes to the next normal mode, whatever modes come
  between; a session under an app's own `MODE_IN_COMMUNICATION` is no call, and keeps its times and candidates; no
  traffic test. Why, from this spike: the traffic rule took an acknowledged UDP upload for a call on every emulator, read
  both carrier calls as no call and one quiet IMO window as no call, and no byte term separated a quiet call from a ring;
  no app could obtain the phone's call mode (it asked and got `NORMAL` on 10 to 16 and the A40); and the candidates were
  right in every real session. What it leaves open: the bearer of the phone's call (Wi-Fi Calling or VoLTE) is not told
  apart, a carrier call with Wi-Fi Calling off is not yet run, and before Android 12 the end of a phone's call is read
  only at each session's change (no listener of the mode).
- **Android lets some apps out of sight use a sensor briefly or wholly:** a camera opened and cut within a second on 12,
  15 and 16, a camera for 4 s on 14, and a recording with audio from an app holding a broadcast open on 12 and 14. Each was
  logged as the use it was; such short sessions are real, and the log is right to show them.
- **ADR 0060 was amended on 2026-12-21 for what counts as a call** (decisions 1, 3, 6 and 8). Decision 2's kinds and
  order, the context's "Who may record at all" and DESIGN's BH2 list of candidates wait for the accessibility fixture,
  and are the maintainer's to accept.

## Not checked

- Apps that target an older API level: the fixture targets 37, so it meets every version's limits on the background
  as a current app does; an app that targets less may be let record where it is not.
- A real call: on the emulators the phone's own call is the emulator's modem's, and the fixture's synthetic call is the
  fixture and the lab's peer in a voice call's rhythm. The real calls ran on the Galaxy A56 (Results). Not run: a
  carrier call with Wi-Fi Calling off (VoLTE or the circuit-switched network), which the phone's own call as ADR 0060
  now counts it needs; the phone's own call on a maker other than Samsung; the end of a phone's call before Android 12,
  where the mode is read only at each session's change. The messenger cases left (a video call's camera off and on, a
  timed mute and silence, a call over TCP or through a chained tool, an app uploading while it records) mattered to the
  traffic rule, which ADR 0060 no longer uses.
- Face unlock: on the A40 its one attempt did not unlock and opened no camera the log saw; not measured.
- Android 17: its emulator did not hold up on GitHub's runners (Where). Its route: one local run of `run.sh` on the gaps
  lab's Android 17 image, which ran there this week, at the maintainer's word and at a time the research lane does not
  need it.
- The call rule on a busy phone and against traffic chained through the user's tool: not measured.
- The candidates' timeliness under ADR 0046's reading rates: the spike read the usage events at each open and close.
- Makers other than Samsung, the A40 being the lab's only maker's phone.
- **For BH2's build, an accessibility-service fixture:** a second build of the sensor fixture with an accessibility
  service declared, enabled over adb on the emulators (lane 1, an app of the project's), recording in the background
  beside an app just left, screen on and off; it sets the order of the shared tier.
- On the A40, a manual case (`manual-face`, `manual-call`) keeps every app's sessions and traffic within its marks,
  unnamed (`other`) and with their UIDs replaced; elsewhere the phone's files keep only the sessions within the
  fixture's own uses.
