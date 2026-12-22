# Spike: Android's own record of use, with the grant over USB (BH3, December 2026)

DESIGN §13.3's BH3 asks, before the optional mode is built, for a spike after BH2's: with `GET_APP_OPS_STATS` granted by
`adb shell pm grant`, does Android's own record of the microphone's and cameras' last use name every app, on every
version; does it name BH2's lab app for each of its sessions, and how soon; does the grant last; and what does the
record hold of the clipboard ([ADR 0060](../decisions/0060-sensor-log-and-the-usb-grant.md), decisions 4 and 7).

**Status: run once on Android 10 to 16 (emulators, run 50950026321, at aefee1b4); a second run is needed for the restart;
the A40 and Android 17 not run.** With the grant the record names every app on every version, and the grant outlasts an
update, the reset of unused apps' permissions and hibernation. The record is not the sensor log's double, though: from
Android 12 it holds a recording only while Android gives it sound, and beside a silenced recording it can name another
app, so ADR 0060's fit needs the session's silence; Android 10 stamps a use with its end; and the record's last half hour
can be lost at a restart that is not a clean one (Results).

## The questions

1. With the grant, does `getPackagesForOps`, asked one operation at a time, give every app's entries: the last access in
   the foreground and in the background, its duration, whether it runs now; from Android 12 the calls' and the wake
   word's operations? Without it: a refusal on 10 and 11, the caller's own entries alone from 12?
2. Does the record name the lab app for each of its sessions, and how late is it readable after the start and the end?
3. Does the grant hold across an update of the app and a restart, and what do the reset of unused apps' permissions and
   hibernation do to it?
4. Which entries does the clipboard leave: a read in front, a read refused in the background, a check whether there is a
   clip, a change told to a listener, a copy with the keyboard open?
5. The sessions and the record side by side: how often does exactly one app's entry fit a session, how often several,
   how often none?

## Method

### The reader, in Advanced's network process (debug builds only)

`android/network/src/debug/.../OpsSpike.kt`, with its pure part in `sensorspike/OpsRecord.kt` and its JVM tests in
`src/testDebug`, beside BH2's observer (`SensorSpike.kt`), which it extends. It reads in `:network`, where ADR 0060
decision 4 has the product read the record at each session's start and end. The debug manifest alone declares the
permission (`network/src/debug/AndroidManifest.xml`), and the build's allowlist holds it for Advanced's debug build alone:
a release that declared it would fail the build, and the release APK check refuses the spike's words, the permission's
name and the call's (`app/build.gradle.kts`, `allowedPermissionsInDebug` and `absentNames`), with Advanced's debug APK as
its positive control. No released APK changes.

It asks one operation per call, never every one: the microphone's, the cameras', the calls'
(`phone_call_microphone`, `phone_call_camera`), the wake word's (`record_audio_hotword`) and the clipboard's
(`read_clipboard`). The call is the system API `getPackagesForOps(String[])`, by reflection; its older form, `(int[])`, is
tried only where a version's image closes the first, and the answer says which one gave it. Whether the app holds the
grant is `checkSelfPermission`'s word, read before every call; without it nothing is asked, but in the one case that asks
what Android then does (`forced`), whose answer still says that the grant is not held. For each entry it reads the last
access and its duration for each state of the app (`UID_STATE_*`), the foreground's and the background's newest, and
whether it runs.

- `sensor-ops-read`: each operation once, with every entry, under a label.
- `sensor-start ops`: beside BH2's sessions, a reading at each session's open and close, which is the product's, and the
  spike's own, 50 to 1500 ms after each and every half second between, to tell how late the record shows a use. The dump
  holds each change of an app's entry with the times of the two readings around it, so the check knows what the record
  held at any moment, within that distance. The product takes no reading between and sets no timer.

In the product the clipboard's operation is the audit's alone (ADR 0060, decision 4); the spike asks it from `:network`
because the answer depends on the caller's UID and grant, which the two processes share. Datapavan calls no clipboard
method: the record says when, never what.

### The lab app and the cases (`lab/sensor-log/run.sh --ops`)

BH2's fixture, runner, observer and check, with these added. The fixture acts on the clipboard (`SensorClip.java`: copy a
clip of the lab's own words, read, ask whether there is one, listen; it logs that there was a clip, never what it held)
and asks the record itself, without the permission, which it never declares (`SensorOps.java`): it has recorded by then,
so that its own entry is there to be given. It is on the launcher now, because Android exempts an app that is not from the
reset and from hibernation, and the two fixtures are the control that shows the reset ran.

`check_ops.py --cases` lists the cases, in order:

1. the record asked without the grant, by Advanced and by the fixture, after both fixtures recorded; then `pm grant`, and
   the same process asked again;
2. BH2's sessions, 16 cases: in an activity, from a service started while visible, screen on and off, from the background
   with and without a service, two apps at once, and one during the phone's own call (the emulator's modem);
3. the clipboard's seven, each act followed by one reading;
4. every operation read once, beside the shell's own dump of the same operation (`dumpsys appops --op`, cut before any
   history);
5. on emulators, the grant's: an update of Advanced (the same build one version code later,
   `lab/sensor-log/build-ops.sh`); the reset of unused apps' permissions, forced as [Android's documentation
   says](https://developer.android.com/topic/performance/app-hibernation) (unused after one second, then the permission
   controller's job 2, at most three times, until the fixtures have lost the microphone); hibernation
   (`cmd app_hibernation set-state`); and a restart, through Android's power service as a user's is (the first run took
   `adb reboot`, which restarts the device under Android: Results). After each: what Android's package service says of the
   grant, then Advanced started again and the record read.

### The check (`lab/sensor-log/check_ops.py`)

BH2's check runs first and joins each use the fixture made to the observer's session; its criteria are reported, not
judged here. Then what the design states as an expectation is judged, each with a test that breaks it in the self-test:

1. with the grant, each operation answers, both fixtures' entries and every package of the shell's dump are in the answer,
   and from Android 12 the calls' and the wake word's operations answer;
2. without it, 10 and 11 refuse, and later versions give the caller's own entries alone, to Advanced and to the fixture;
   `checkSelfPermission` says no before the grant and yes after;
3. the fixture's entry runs during each session, and matches it within a second after its end;
4. the clipboard: an entry after a read in front; after a read refused in the background and after asking whether there is
   a clip, an entry on Android 10 and none from 11;
5. the grant holds across the update and the restart.

Everything else is a fact of the run that nothing fails on: how late the record shows a use, the fits of question 5, a
change told to a listener and the keyboard's entry (beside what ADR 0060 reads in the code), what the reset and
hibernation do, who holds the calls' and the wake word's entries, whether a use Android refused leaves an access, whether
the record itself outlasts a restart, and what a reading costs. An expectation that was not measured is not met.

**What "matches" means here.** ADR 0060 says "running now, or its last access and duration matching". Android begins a new
access when the app's state changes while the operation runs, for example when it leaves the screen and its service stays:
the last access is then the last part of the session, not all of it [code: `AttributedOp.java` android14-release,
`onUidStateChanged`, `finishOrPause`, read 2026-12-22]. So an entry matches a session where it no longer runs, its last
access lies within the session, and that access ended within 1 s of the session's end; how often the last access was the
whole session is reported beside it. At a session's open an entry fits where it runs. The check first took the record's
time for the access's start on every version. That was the check's error, not a finding: Android 10 stamps an access that
ended with its end (Results), so there the start is the time less the duration, and the first run's 0 of 20 on Android 10
became 19 of 20. The expectation itself, the last access and its duration matching the session, is as it was.

**The fits** (question 5) are told for the reading made at the session's open and close, the only one the product makes,
and for 250, 500 and 1000 ms after: exactly one app and the right one, exactly one and another, several with the right one
or without it, none. If the reading at the open or close comes before Android's record has the use, the first column says
so, and BH3's build is to read a moment later. Since the first run they are told a second time **by the sound**: from
Android 12, no app is named for a session while Android gives it silence, and at its close an entry fits where its access
ended with the session's last stretch of sound, by the silenced states BH2's observer already holds. That rule was made
from the first run's data and gives its figures below on the same data; the second run is its first test.

### Where

`.github/workflows/ops-spike.yml`: one build, then one job per version, Android 10 to 16, on a push to `bh3-spike` that
changes what it runs, or by hand. Each image is pinned by `lab/sensor-log/emulator-images.tsv`; Android 13 is new there,
with the build its emulator reported in the first run. Android 17 is not run: its emulator does not hold up on GitHub's
runners ([BH2's record](2026-12-bh2-sensor-log.md), "Where").

### The A40 (commands written, not run)

The A40 is the research lane's for now. Its run needs the maintainer's word, the phone unlocked by hand after each
screen-off, and Advanced 0.2.1's tunnel off for its length; 0.2.1 itself stays as it is, since the lab's build has a
package of its own.

```sh
# The lab's build beside 0.2.1, and the lab-phone fixtures.
cd android && ./gradlew --no-daemon -Pdatapavan.edition=advanced -Pdatapavan.labPackage=true -Pdatapavan.labTrace=true \
    -Pdatapavan.rustRelease=true --project-cache-dir .gradle-advanced :app:assembleDebug && cd ..
lab/sensor-fixture/build.sh --lab-phone
# From the maintainer's own terminal, one at a time (the lane guard reads each path):
adb -s SERIAL install -r android/app/build-advanced/outputs/apk/debug/app-debug.apk
adb -s SERIAL install -r build/sensor-fixture-lab-phone/sensor-fixture-lab-phone.apk
adb -s SERIAL install -r build/sensor-fixture-lab-phone/sensor-fixture-lab-phone-second.apk
# The run: BH2's sessions, the clipboard's cases and one reading of each operation.
lab/sensor-log/run.sh --ops --phone --with-advanced --attended --installed --serial SERIAL \
    --package org.visadahyu.datapavan.advanced.lab --out build/ops-log/a40
# The restart, by hand: the run takes its grant back at its end, so it is given again for this alone.
adb -s SERIAL shell pm grant org.visadahyu.datapavan.advanced.lab android.permission.GET_APP_OPS_STATS
adb -s SERIAL reboot    # then unlock the phone
adb -s SERIAL shell dumpsys package org.visadahyu.datapavan.advanced.lab | grep GET_APP_OPS_STATS
adb -s SERIAL shell pm revoke org.visadahyu.datapavan.advanced.lab android.permission.GET_APP_OPS_STATS
```

What it does to the phone: it grants the permission to the lab's build and takes it back, and replaces the clipboard's
clip with the lab's own words. In its files every app that is not the project's is `other1`, `other2` and so on, only
where it used a sensor during the run, and the record's changes are kept only within 2 s of the fixtures' own uses.
The reset of unused apps' permissions is not forced there: its job goes over every app on the phone.

## Results

Run 50950026321 (2026-12-22, at aefee1b4), one emulator per version, from its artifacts (`ops-log-android-N`), read again
with the check as it now stands (copies; the artifacts are as they came). Every expectation the table leaves out held on
every version.

| Android | Runs during each session | Matches it within 1 s after | Clipboard as stated | Grant after the update | Grant after the restart |
|---|---|---|---|---|---|
| 10 | 20 of 20 | **19 of 20** | 4 of 4 | held | held |
| 11 | 16 of 16 | 16 of 16 | 4 of 4 | held | held |
| 12 | **15 of 17** | **14 of 17** | 4 of 4 | held | held |
| 13 | **18 of 20** | **16 of 20** | 4 of 4 | held | held |
| 14 | **17 of 18** | **16 of 18** | 4 of 4 | held | held by Android's word; **not read by the app** |
| 15 | **17 of 18** | **15 of 18** | 4 of 4 | held | held |
| 16 | **17 of 18** | **15 of 18** | 4 of 4 | held | held |

**Whose each failure is.**

- **Android 10's one: Android's.** When an app's state changes while it records (here the screen went off), Android 10
  gives the access an impossible duration (-1797905661277 ms): it takes the wall clock's time from the time since boot
  [lab: the two readings of it fit that difference within 3 ms; code: `AppOpsService.java` android10-release,
  `updateUidProcState`]. The access's time was right. The figure stays in that state's entry until its next use there.
- **Every other missed session on 12 to 16: Android's.** Each is a recording Android silenced, in part or whole; no session
  with sound to its end, and no camera, was missed (the next section).
- **Android 14's restart: the runner's.** Android's package service, read once the system was up and unlocked, said the
  grant was there. The app gave no reading because its tunnel did not start: Android asked for the VPN consent again [lab:
  the log after the restart shows its dialog]. The run gives that consent over adb, Android 14 writes such a change to disk
  up to 30 minutes later [code: `AppOpsCheckingServiceImpl.java` android14-release, `WRITE_DELAY`], and `adb reboot` had
  restarted the device under it. The run now restarts through Android's power service, and gives the consent again before
  the app is asked.
- **BH2's own rows** (reported, not judged): on Android 10 its list left out 6 of 22 recordings, as in BH2; on 13 and 14 the
  run's first recording came before Android had written the activity's resume, as BH2 saw on 11; on 16 the first recording
  after the boot was logged 1.08 s after its start, most likely on a runner still busy.

### 1. Every app's entries

With the grant, `getPackagesForOps(String[])` answered on every version for the microphone, the cameras and the
clipboard, with every app the shell's own dump listed, none missing and none more. The older form was never needed. The
running process saw the grant at once, with no restart of the app. A reading took 0.2 to 1.4 ms at the median and 1 to 11
ms at the 95th percentile, 195 ms at most, on GitHub's emulators.

- **Without the grant,** 10 and 11 refuse (`SecurityException`), and 12 to 16 answer with the caller's own entries alone:
  the fixture got its own microphone entry and no other app's, and Advanced, which never records, an empty answer that
  reads as "no app used the microphone". `checkSelfPermission` was right each time, so the design's rule stands.
- **The calls' operation** (12 to 16) held one entry after the phone's own call: `com.android.server.telecom`, the
  system's call service, for 8.9 to 9.6 s; never the phone app. The calls' camera and the wake word's held none.
  On 10 and 11 the names are not known and the call fails with a `NullPointerException`, which the reader now calls
  `unknown-op`: the product must not ask them there.
- **The wake word on Android 10 is an ordinary use of the microphone:** the Google app's entry ran as `RECORD_AUDIO`
  whenever it listened, before, between and beside the fixture's recordings. From 11 no such entry was seen.
- **What the time means.** From Android 11 an access's time is its start. On Android 10 it is the start while it runs and
  the end after.
- **Foreground or background** follows Android's own settling times, 30 s on 10 and 5 s from 11 (the dump's
  `top_state_settle_time`). A camera opened from the background 5 s after Home was recorded as used by the app on the
  screen until 5.3 to 6 s after Home on 14 to 16, and on 13 to its end, 9 s after Home.

### 2. Each session, and how late

The entry shows an app's recording at once: the reading made at the session's open had it on every version for each
recording Android gave sound from its start. **A camera shows later from Android 12,** when its stream starts, not when it
opens: first seen 53 to 678 ms after the open (3 to 33 ms on 10 and 11). After a session's end the entry was complete
within 18 ms, but for one of 227 ms on 15; on 10, whose list missed some sessions, so that no reading was made at their
end, within 399 ms.

**From Android 12 the record follows the sound, not the recording.** Each of the 23 recordings Android silenced in part or
whole on 12 to 16 ran in the record only while it had sound: none at all for one silenced from its start (or an access of
0 ms), an end at the moment of the silence, and a new access when the sound came back. On 10 and 11 the record runs
through the silence. So the last access was the whole session for 8 to 14 of the 17 to 20 sessions on 12 to 16; an app's
change of state splits it too.

**On Android 10 the record sees what the log cannot:** the 6 recordings Android's own list left out all ran in the record.

A use Android refused left no access (4 on 11, 1 on 12).

### 3. The grant

It held on every version where the case exists: across the update (version code 2 to 3), the reset of unused apps'
permissions (11 to 16; the control, both fixtures, lost the microphone in the same run of the job) and hibernation (12 to
16; Android said the app was hibernated), and Advanced, once started again, read every app's entries each time. After the
restart Android's package service said granted on all seven, and the app read with it on six.

**The record itself did not outlast that restart.** After `adb reboot`, which does not go through Android's shutdown, 11,
12, 13, 15 and 16 held no microphone entry at all, and Android 10 only the first moment of the run. Android writes the
accesses at most every 30 minutes, and at a clean shutdown where a write is due [code: `AppOpsService.java`
android14-release, `WRITE_DELAY`, `shutdown`]. So a crash or an empty battery can take up to the last half hour of the
record; whether a user's own restart keeps it is what the second run asks.

### 4. The clipboard

| | 10 | 11 to 16 |
|---|---|---|
| A read in front | entry | entry |
| A read refused in the background | entry | none |
| Asking whether there is a clip, in front or not | entry | none |
| A change, the fixture's listener registered, in front | entry | entry |
| The same, in the background | entry | none |
| A copy with the keyboard open | the keyboard: none | the keyboard (Gboard): entry; on 13 to 16 also Android System Intelligence and the system's own screen (SystemUI) |

As ADR 0060's amendment reads the code, in every row it speaks of. The last row matters for its words: from Android 11
the keyboard's line on its page is renewed by every copy the user makes, and from 13 two parts of the system have one too.

### 5. The sessions and the record side by side

Sessions whose fitting entry was exactly one and the right one, exactly one but **another app's**, several (the right one
among them), or none:

| Android | Sessions | At the open | 1 s after the open | At the close | 1 s after the close |
|---|---|---|---|---|---|
| 10 | 14 | 14, 0, 0, 0 | 13, 0, 1, 0 | 13, 0, 0, 1 | 12, 0, 1, 1 |
| 11 | 16 | 14, 0, 2, 0 | 12, 0, 4, 0 | 15, 0, 1, 0 | 14, 0, 2, 0 |
| 12 | 17 | 9, **1**, 0, 7 | 13, **2**, 0, 2 | 14, 0, 0, 3 | 14, **1**, 0, 2 |
| 13 | 20 | 10, **1**, 0, 9 | 15, **2**, 0, 3 | 16, 0, 0, 4 | 16, **1**, 0, 3 |
| 14 | 18 | 10, **1**, 0, 7 | 15, **2**, 0, 1 | 16, 0, 0, 2 | 16, **1**, 0, 1 |
| 15 | 18 | 10, **1**, 0, 7 | 14, **2**, 0, 2 | 15, 0, 0, 3 | 15, **1**, 0, 2 |
| 16 | 18 | 10, **1**, 0, 7 | 13, **2**, 0, 3 | 15, 0, 0, 3 | 15, **1**, 0, 2 |

**The wrong names** are all of one kind: two apps record at once, Android gives one of them silence, and the only entry
that runs, or that ended with the session, is the other's. Taken as ADR 0060 has it, "exactly one app's entry fits", the
log would say of the silenced app's session that Android recorded the other app: a false fact on the screen. (Android 10's
one "none" is a session its list told 3 s after it began.)

By the sound (Method), from the same run:

| Android | Sessions with sound at some time | Right at the close | Wrong or none | Silent throughout, no app named |
|---|---|---|---|---|
| 12 | 15 | 15 | 0 | 2 |
| 13 | 18 | 18 | 0 | 2 |
| 14 | 17 | 17 | 0 | 1 |
| 15 | 17 | 17 | 0 | 1 |
| 16 | 17 | 17 | 0 | 1 |

One second after the open the same rule named the right app for every session with sound at that moment but one: on 16,
a background camera Android had cut by then, which its close named.

## What the product may rely on

| | 10 | 11 | 12 to 16 |
|---|---|---|---|
| Every app's last use, with the grant | yes | yes | yes |
| The grant after an update, a reset, hibernation | yes (update; the rest not on 10) | yes (no hibernation) | yes |
| The time shown is the use's | end | start | start |
| The duration | not after the app's state changed: a negative one is "not known" | the last part of the use, where the app's state changed | the same, and only its part with sound |
| "In the background" | not for 30 s after the app left the screen | not for 5 s | not for 5 s and a little more; once, on 13, for at least 9 s |
| Naming a session's app at its close | yes, by the access's end; two that end together are told as two | yes, the same | yes, **by the sound only** |
| Naming it at its open | yes | yes | a recording with sound at once; a camera a second later |
| A recording given silence | in the record | in the record | **not in the record: it never names that session's app** |
| The record after a restart | not its last half hour, if the restart was not a clean one | the same | the same |

What follows for BH3's build, for the maintainer to weigh against ADR 0060:

1. From Android 12, a session is named from the record only by its stretches with sound; a silenced one keeps its inferred
   candidates, and the screen says that Android's record holds no use where it gave the recording silence. Decision 4's
   "Where exactly one app's entry fits the session" does not say so, and by it alone the log would name a wrong app.
2. The network part reads once more about a second after a camera opens, or names a camera's app at its close only.
3. The audit's page says "ended" beside Android 10's times and "started" beside the others', shows no duration that is
   negative, and does not say that a use was "in the foreground" as a fact: Android may still call an app that has just
   left the screen so.
4. On Android 10 the page shows the assistant's wake-word listening as its use of the microphone.

## Beside the question, not used and not tested here

The platform gaps' lab found that on Android 11 to 16 an app holding this same grant, instrumenting itself, reads every
app's operation history (the register's `appops-closed` rows, [docs/platform-gaps/README.md](../platform-gaps/README.md)).
ADR 0060 says that Android's history stays closed to an installed app, grant or not. This spike neither uses nor tests
it; whether the ADR's words change is the maintainer's to decide.

## Not checked

- Android 17, and phones: Google's emulator images only, until the A40 runs.
- A clean restart, as a user makes one: the second run's, with whether the record outlasts it; and the app's own reading of
  the grant after a restart on Android 14.
- The rule by the sound on data other than the run it was made from: the second run's too.
- Android 10's reset of unused apps' permissions, which Google Play services brings to it [doc: the page above]: the
  shell cannot force it, and the lab's images were not checked for it.
- An app hibernated or reset after months: the run forces both, with a threshold of one second.
- A restart that is not a clean one: whether the record's last minutes survive a battery pulled.
- The grant given moments before a restart: on Android 10 the opwatch probe once lost it (`lab/opwatch-probe/run.sh`,
  2026-12-10); here it is minutes old.
