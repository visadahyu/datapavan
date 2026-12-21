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
Galaxy A56.** The results are filled from the runs of `.github/workflows/sensor-spike.yml` and the A40's.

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
4. an app whose screen was left within the last two minutes, screen on or off: Android may still let such an app start
   a recording from the background, and give it audio or silence;
5. the assistant (`Settings.Secure` `assistant`, or `voice_interaction_service`, where Android lets an app read them);
6. an app with an accessibility service on (`ENABLED_ACCESSIBILITY_SERVICES`);
7. the keyboard in use (`DEFAULT_INPUT_METHOD`), only while the screen is interactive.

The first run on the emulators (below) put the app just left last, after the assistant; every background recording
with no service on Android 12 to 16 was the app just left, and the assistant's own background listening uses the
wake-word source, which Android never lists, so it now comes before the assistant. Where an accessibility service on
belongs against an app just left is not measured: the lab has no app with one (Not checked).

Within a tier the latest first; an app that Android says does not hold the sensor's permission goes below every one
that does, still listed; Datapavan itself, which holds neither permission, is never one. The ranking is ADR 0060
decision 2's first proposal with the declared type, the permission and the app just left added. On a phone the dump shows every package that is not the project's as `other`.

### The cases and the check (`lab/sensor-log`)

`run.sh` installs Advanced's debug build (built with the engine's lab trace, `-Pdatapavan.labTrace=true`) and the two
fixtures, grants the VPN, usage access and the fixtures' permissions over adb, starts the tunnel, the observer and the
trace, and runs each case of `check.py --cases`: the activity's three sources, its camera, both at once, and a recording
whose screen goes off; the service started while visible, screen on and off, each source and the camera; the service
and the receiver from the background; two apps at once, screen on and off, and one's camera beside the other's
recording; on emulators, the phone's own call from the emulator's modem (`adb emu gsm call`, answered, screen off) with
`VOICE_COMMUNICATION` and `MIC`; `MODE_IN_COMMUNICATION` with no traffic, two-way traffic (screen off and on, and with
a camera), sparse two-way traffic and one-way uploads over UDP and TCP, and two-way traffic with no call mode; and the
fixture asking for call screening and for `MODE_IN_CALL`. It then keeps the observer's dump, the trace, the fixture's
lines and the emulator's log.

After them, on the emulators, a control: the Google app, whose wake-word listening holds the microphone there, is
disabled, four of the cases are run again (`nohw-*`), and the app is enabled again, since the first run on Android 10
found recordings that Android's own list never held.

`check.py` joins each use the fixture logged to the observer's session (a recording by its audio session, a camera by
its id and time) and checks the criteria: the session logged, its start and end within 1 s of the fixture's own, its
first silenced state and whether it was ever silenced the same as the fixture's own reading, the fixture among the
candidates at the open or the close, and first at the open in each case where it was the only app of the run using a
sensor (every case but the two-app ones and the phone's own call, whose call app is a candidate by right), and, for the
sessions during a call, not logged as use while the screen was off without a call. A session under the phone's own
modes (`MODE_IN_CALL`, `MODE_CALL_SCREENING`, `MODE_CALL_REDIRECT`) is a call; one under `MODE_IN_COMMUNICATION` is a
call where, in each whole 5-second window of the session, one app other than Advanced sent and received at least 10
packets and 1 KB each way in the engine's trace (ADR 0060 decision 1's first proposal), and did both in at least four of
the window's five seconds: a call's media flows every second, an app's exchange comes in bursts (the case
`comm-burst-off`: 30 datagrams each way in 150 ms, once every 5 s). The proposal without that steadiness is kept beside
it in `rule.tsv` and the sweep. A use Android refused must leave no session; a camera Android opened and then cut is a
use, from its open to the cut. Sessions the fixture did not make are listed apart. `sweep.tsv` gives the rule's verdict on each
communication case under other thresholds (3 to 40 packets, 256 B to 4 KB, windows of 2, 5 and 10 s).

The trace counts what passes the engine's one counting place for an app's bytes: a UDP datagram is one event, so its
events are the datagrams of the rule; TCP's are the app's writes and reads, not its segments, so an upload over TCP
shows nothing coming back (scripts/real-apps/FORMAT.md, section 1).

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

## Results

Each criterion per version, from the run of 2026-12-21 at 766d090a (the emulators) and the A40's attended runs. A
recording is counted once per app; a camera once per opening.

| Android | Logged | Within 1 s | Silence right | Among candidates | First when alone | No call as screen off | Refused left none |
|---|---|---|---|---|---|---|---|
| 10 | **32 of 41** | **31 of 32** | 23 of 23 | 32 of 32 | 25 of 25 | 4 of 4 | none refused |
| 11 | 37 of 37 | 37 of 37 | 30 of 30 | 37 of 37 | 29 of 29 | 5 of 5 | 4 of 4 |
| 12 | 39 of 39 | 39 of 39 | 31 of 31 | 39 of 39 | 31 of 31 | 5 of 5 | 1 of 1 |
| 14 | 39 of 39 | 39 of 39 | 31 of 31 | 39 of 39 | 31 of 31 | 5 of 5 | none refused |
| 15 | 39 of 39 | 39 of 39 | 31 of 31 | 39 of 39 | 31 of 31 | 5 of 5 | none refused |
| 16 | 39 of 39 | 39 of 39 | 31 of 31 | 39 of 39 | 31 of 31 | 5 of 5 | none refused |
| 17 | not measured | | | | | | |
| A40 (11) | 22 of 22 | 22 of 22 | 17 of 17 | 22 of 22 | 16 of 16 | not measured: no call ran (below) | 4 of 4 |

On Android 11 to 16 every criterion held, and no session was logged that the fixture did not make. The log's start came
within tens of milliseconds of the fixture's own; a camera's end about half a second after it was closed, as on the
A40. "No call as screen off" counts the phone's own calls (`adb emu gsm`, answered, the screen off, two recordings) and
the lab's call between the project's own ends (`MODE_IN_COMMUNICATION` with two-way traffic: screen off, screen on, and
with a camera): every one was logged as a call. "Refused left none" counts the uses Android refused at the open; a
camera that Android opened and then cut is a use (Who may record, below).

**Android 10 fails criterion 1, through Android's own list.** In both runs Android 10 left some of the fixture's
recordings out of its list of recordings: 10 of 27 in the first, 9 of 27 in the second, all but one started while the
screen was on (in an activity, from a service, the modes asked for, a two-way call with the screen on, the background
ones), and the fixture's own reading of its recording's configuration (`AudioRecord.getActiveRecordingConfiguration`)
found nothing either, so Android listed them nowhere; one more, the second of two apps, was listed only once the first
stopped and it had audio, 2.9 s late. On that image the Google app listens for its wake word (`HOTWORD`) with the
microphone while the screen is on. The control disabled the Google app and ran four of the cases again, three of them
missed in both runs: all four were listed and logged within 1 s. So on Android 10, while the assistant listens for its
wake word, a recording an app starts can be absent from the list Android gives every app, and the log cannot see it:
a limit of Android 10, not of the log, which the view's "What this view cannot see" is to say for Android 10. Android 11
to 16, with the same Google app listening, listed every recording.
### Who may record, by start mode

As the fixture read it (the lab app targets API 37), on the emulators (the second run) and the A40:

| | 10 | 11 | 12 | 14 | 15 | 16 | A40 (11) |
|---|---|---|---|---|---|---|---|
| Activity, every source and the camera | audio | audio | audio | audio | audio | audio | audio |
| Activity, the screen then off | (not listed) | audio | audio | audio | audio, then silence | audio, then silence | audio |
| Service started while visible, screen on or off | audio | audio | audio | audio | audio | audio | audio |
| Service started from the background, microphone | starts, records (not listed) | starts; recording refused | service refused | service refused (its type) | service refused (its type) | service refused | starts; recording refused |
| Service started from the background, camera | starts, opens | starts; camera refused | starts; camera refused | service refused | service refused | service refused | starts; camera refused |
| Background, no service, microphone | (not listed) | refused | audio | audio | audio, then silence | silence | refused |
| Background, no service, camera | opens | refused | opened, then cut | opened, ran 4 s | opened, then cut | opened, then cut | refused |
| Two apps at once, one in front | the other not listed until the first stopped | the other's silence until the first stopped | the same | the same | the same | the same | the same |
| During the phone's own call | silence | silence | silence | silence | silence | silence | not run |

"Refused" is the recording not created or the camera disabled at its open; "service refused" is
`ForegroundServiceStartNotAllowedException`, or on 14 and 15 a `SecurityException` for the service's microphone or
camera type. "Opened, then cut": the camera opened and streamed, and Android cut it with an error 0.01 to 0.6 s later
over the two runs (`ERROR_CAMERA_DEVICE` on 12, `ERROR_CAMERA_DISABLED` on 15 and 16); the log logged that short use,
from its open to its cut. A receiver held open (`goAsync`) is how the fixture records with no service, and Android 12 and 14 let it
record with audio; whatever Android gave it, the log logged the session with its silence. A recording during the phone's
own call is given silence on every version, and logged as during a call.

### The rule for `MODE_IN_COMMUNICATION`

Each communication case on Android 10 to 16, by the engine's trace in 5-second windows (two whole windows each):

| Case | Each way per window | Seconds with both ways | Proposed rule | With steadiness |
|---|---|---|---|---|
| `comm-echo-off`, `comm-echo-on`, `comm-camera-echo-off`, `echo-normal-off` (the lab's call) | 250 packets, 40 KB | 5 of 5 | call | call |
| `comm-burst-off` (30 datagrams each way in 150 ms, once every 5 s) | 30 packets, 4.8 KB | 2 of 5 | **call** | not a call |
| `comm-sparse-off` (one datagram each 2 s, answered) | 2 to 3 packets | 2 to 3 of 5 | not a call | not a call |
| `comm-upload-udp-off`, `comm-upload-tcp-off` (one way) | 250 packets up, none down | 0 of 5 | not a call | not a call |
| `comm-none-off` (no traffic) | none | 0 of 5 | not a call | not a call |

(`echo-normal-off` has no call mode, so it is no call whatever its traffic.) ADR 0060 decision 1's proposal, at least 10
packets and 1 KB each way in each 5-second window, called the bursty exchange a call. **The rule this spike sets** adds
steadiness: in each 5-second window of the session, one app other than Advanced sent and received at least 10 packets
and 1 KB each way, **and did both in at least four of the window's five seconds**. A session is split where that starts
or stops holding, as decision 1 says. On every version it gave every case its verdict, and it kept doing so under every
other threshold the sweep tried (3 to 40 packets, 256 B to 4 KB, windows of 2, 5 and 10 s, the seconds at 80 % of the
window), where the proposal alone was right in 18 of the 45. The engine's per-second counts of packets each way (ADR
0061, decision 1) give it with nothing more kept. What it does not settle: a real call's media with silence suppression
sends about 2.5 packets a second each way, which still meets it, but no real call was measured (the A56); and an app
that makes steady two-way traffic on purpose while it records still passes as a call, as decision 8 accepts.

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
  to 574 ms for a camera: Android tells that a camera is available again about half a second after it was closed.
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
  and the lab's call.
- **Face unlock:** in the one attempt the screen was woken at the lock screen and the phone was not unlocked by face within
  2 minutes; the observer logged no camera session and no camera unavailable in that window. Whether face unlock on the A40
  opens a camera Android tells apps of is not known from it.

## What this means

- **The log is feasible as ADR 0060 decision 1 places it.** In the network part's process, with no permission, the
  recording callback and the cameras' availability told every session on Android 11 to 16 and the A40 within tens of
  milliseconds of its start and end (a camera's end half a second late), with the silence Android gave it, the screen,
  the lock and the call mode, and nothing that was not a session. BH2 can be built on it as decided.
- **Android 10's own list misses recordings while the assistant listens for its wake word.** The log cannot see what
  Android does not list, and Android 10 shows no indicator either, so on Android 10 "What this view cannot see" says
  that recordings made while the assistant's wake word listens may be missing from the log.
- **The candidates' order** is the first proposal with three changes: a service that declares the sensor's type ahead
  of one that does not, and an app without the sensor's permission last, both from Android's own rules (the runs had no
  other app to test them against); and an app whose screen was left in the last two minutes before the assistant, which
  the runs set, since every recording from the background with no service on 12 to 16 was the app just left. "Inferred: one of these apps, most likely first" was right for the fixture
  in every session where it was alone.
- **An open question of the order: silenced sessions.** With two apps recording, Android gives the app in front audio and
  the other's service silence; the ranking puts the service (its type declared) first for both sessions, so for the
  session that had audio the likely app is second. A rule that uses the session's silence (a session Android gave
  audio, with a silenced one beside it, is more likely the app in front's) fits the runs, but they hold too few such
  sessions to set it: it is for BH2's build to decide, or a later spike with more two-app cases.
- **The call rule is set** (above), with steadiness; and an app can claim a call only through `MODE_IN_COMMUNICATION`.
- **Android lets some apps out of sight use a sensor briefly or wholly:** a camera opened and cut within a second on
  12, 15 and 16, a camera for 4 s and a recording with audio on 14, from an app holding a broadcast open. Each was logged
  as the use it was; such short sessions are real, and the log is right to show them.

## Not checked

- Apps that target an older API level: the fixture targets 37, so it meets every version's limits on the background
  as a current app does; an app that targets less may be let record where it is not.
- A real call: on the emulators the phone's own call is the emulator's modem's, and the call between the project's own
  ends is the fixture and the lab's peer, in a voice call's rhythm. The real call through Jitsi or Meet could not be made
  with the A40, and the call cases on a phone are to be done on the Galaxy A56 (the maintainer, 2026-12-21).
- Face unlock: on the A40 its one attempt did not unlock and opened no camera the log saw; not measured.
- Android 17: its emulator did not hold up on GitHub's runners (Where).
- The call rule on a busy phone and against traffic chained through the user's tool: not measured.
- Makers other than Samsung, the A40 being the lab's only maker's phone.
- An app with an accessibility service on, as a recorder: the lab has none, so its place in the candidates' order
  against an app just left is not measured (ADR 0060's lane-2 check with real recording apps).
