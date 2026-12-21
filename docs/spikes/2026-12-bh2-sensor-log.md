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

**Status: built, not yet run.** The results below are filled from the runs of `.github/workflows/sensor-spike.yml` and
the A40's.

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
4. the assistant (`Settings.Secure` `assistant`, or `voice_interaction_service`, where Android lets an app read them);
5. an app with an accessibility service on (`ENABLED_ACCESSIBILITY_SERVICES`);
6. the keyboard in use (`DEFAULT_INPUT_METHOD`), only while the screen is interactive;
7. an app whose screen was left within the last two minutes, screen on or off: Android may still let such an app start
   a recording from the background, and give it silence.

Within a tier the latest first; an app that Android says does not hold the sensor's permission goes below every one
that does, still listed; Datapavan itself, which holds neither permission, is never one. The ranking is ADR 0060
decision 2's first proposal with the declared type, the permission and the last tier added; this record says below
whether the runs keep it. On a phone the dump shows every package that is not the project's as `other`.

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

`check.py` joins each use the fixture logged to the observer's session (a recording by its audio session, a camera by
its id and time) and checks the criteria: the session logged, its start and end within 1 s of the fixture's own, its
first silenced state and whether it was ever silenced the same as the fixture's own reading, the fixture among the
candidates at the open or the close, and first at the open in each case where it was the only app of the run using a
sensor (every case but the two-app ones and the phone's own call, whose call app is a candidate by right), and, for the
sessions during a call, not logged as use while the screen was off without a call. A session under the phone's own
modes (`MODE_IN_CALL`, `MODE_CALL_SCREENING`, `MODE_CALL_REDIRECT`) is a call; one under `MODE_IN_COMMUNICATION` is a
call where, in each whole 5-second window of the session, one app other than Advanced sent and received at least 10
packets and 1 KB each way in the engine's trace (ADR 0060 decision 1's first proposal). A use Android refused must
leave no session. Sessions the fixture did not make are listed apart. `sweep.tsv` gives the rule's verdict on each
communication case under other thresholds (3 to 40 packets, 256 B to 4 KB, windows of 2, 5 and 10 s).

The trace counts what passes the engine's one counting place for an app's bytes: a UDP datagram is one event, so its
events are the datagrams of the rule; TCP's are the app's writes and reads, not its segments, so an upload over TCP
shows nothing coming back (scripts/real-apps/FORMAT.md, section 1).

### Where

`.github/workflows/sensor-spike.yml` builds once and runs `run.sh` on an emulator of each version, a job each, on
GitHub's runners (the product lane's emulator checks run on GitHub since 2026-12-17), each image pinned by
`lab/sensor-log/emulator-images.tsv` (CI's rows for 10, 12, 14, 15 and 17; Android 11's and 16's are the gaps lab's
images), with its audio device (the null backend, which gives the guest silence to record) and two emulated cameras.
Android 17 runs twice, since CI's pinned emulator aborted its graphics on CI's image: with the newest emulator build
and with the pinned build and the guest's own rendering.

### The A40

The A40 (Samsung Galaxy A40, Android 11, One UI) is the lab's only maker's phone. The run names it by its serial and
records no identifier of it; it checks the call state before each step that drives its screen; it keeps only the
fixture's own lines and the observer's sessions within the fixture's uses, never the phone's log; and the observer
shows every other app as `other`.

## Results

Pending the runs. Per version: each criterion met or not, with its counts; the start and end deltas (median and
largest); which start modes Android refused or silenced; the two-app arbitration; the sessions the fixture did not make.

| Android | Logged | Within 1 s | Silence right | Among candidates | First when alone | No call as screen off | Refused left none |
|---|---|---|---|---|---|---|---|
| 10 | | | | | | | |
| 11 | | | | | | | |
| 12 | | | | | | | |
| 14 | | | | | | | |
| 15 | | | | | | | |
| 16 | | | | | | | |
| 17 | | | | | | | |
| A40 (11) | | | | | | | |

### Who may record, by start mode

Pending: per version, each start mode and source, whether Android let it record, gave it silence, or refused it with
an exception, as the fixture's own reading says.

### The rule for `MODE_IN_COMMUNICATION`

Pending: the windows of each communication case (`rule.tsv`), the sweep, and the rule this spike sets.

### Call screening and `MODE_IN_CALL` asked for by an app

Pending.

### The A40: face unlock and the torch

Pending.

## What this means

Pending the runs.

## Not checked

- Apps that target an older API level: the fixture targets 37, so it meets every version's limits on the background
  as a current app does; an app that targets less may be let record where it is not.
- A real call on the emulators: the phone's own call there is the emulator's modem's, and the call between the
  project's own ends is the fixture and the lab's peer, in a voice call's rhythm; a real call through Jitsi or Meet is
  the A40's case.
- Makers other than Samsung, the A40 being the lab's only maker's phone.
