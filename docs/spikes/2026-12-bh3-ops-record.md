# Spike: Android's own record of use, with the grant over USB (BH3, December 2026)

DESIGN §13.3's BH3 asks, before the optional mode is built, for a spike after BH2's: with `GET_APP_OPS_STATS` granted by
`adb shell pm grant`, does Android's own record of the microphone's and cameras' last use name every app, on every
version; does it name BH2's lab app for each of its sessions, and how soon; does the grant last; and what does the
record hold of the clipboard ([ADR 0060](../decisions/0060-sensor-log-and-the-usb-grant.md), decisions 4 and 7).

**Status: run twice on Android 10 to 16 (emulators; runs 50950026321 at aefee1b4 and 50958187184 at 3060484e) and once
more on 10 alone (run 50968353643 at 60f4888e, for its clean restart), then on 11 and 16 with the rule's own four cases
(run 50978526570 at e40e5787). Open: the A40, any phone of Android 12 or later,
and Android 17 not run.** With the grant the record names every app on every version, and the grant outlasts an update, the
reset of unused apps' permissions, hibernation and a restart. The record is not the sensor log's double:
from Android 12 it holds a recording only while Android gives it sound, and beside a silenced recording ADR 0060's fit can
name another app. The spike proposes another rule ("The rule", below). Over the three runs' sessions it never named another
app alone; at the close it named the session's own app alone in 168 of 170 on 12 to 16 and in 72 of 74 on 10 and 11. It
was made, and after the spike's review corrected, on those same runs. Its test was the fourth, on Android 11 and 16 with
the four cases the review asked for, which it had not seen: of 50 sessions at eight moments each it named no other app
alone, and never several without the session's own. What each question's answer is, and its limits, are in the Verdict.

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
3. four of the rule's own (below), since the review: one app's two recordings that overlap, so that its entry still runs
   when the first ends; the same with the other app's use of 0.4 s ending about then; a camera opened while the other app
   already streams from the other one, where the emulator allows both; and a recording whose app reports a short use of
   its own to Android meanwhile, beside an app that reports one throughout and records nothing. No run has them yet;
4. the clipboard's seven, each act followed by one reading;
5. every operation read once, beside the shell's own dump of the same operation (`dumpsys appops --op`, cut before any
   history);
6. on emulators, the grant's: an update of Advanced (the same build one version code later,
   `lab/sensor-log/build-ops.sh`); the reset of unused apps' permissions, forced as [Android's documentation
   says](https://developer.android.com/topic/performance/app-hibernation) (unused after one second, then the permission
   controller's job 2, at most three times, until the fixtures have lost the microphone); hibernation
   (`cmd app_hibernation set-state`); and a restart, through Android's power service (`svc power reboot`; the first run took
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
the record itself outlasts a restart, and what a reading costs. An expectation that was not measured is not met: since
the review, for each operation's answer and each case's line of the fixture's, where the check had passed over one that
was missing. Read again so, the three runs lack nothing but what the Results name.

**What "matches" means here.** ADR 0060 says "running now, or its last access and duration matching". Android begins a new
access when the app's state changes while the operation runs, for example when it leaves the screen and its service stays:
the last access is then the last part of the session, not all of it [code: `AttributedOp.java` android14-release,
`onUidStateChanged`, `finishOrPause`, read 2026-12-22]. So an entry matches a session where it no longer runs, its last
access lies within the session, and that access ended within 1 s of the session's end; how often the last access was the
whole session is reported beside it. At a session's open an entry fits where it runs. The check first took the record's
time for the access's start on every version. That was the check's error, not a finding: Android 10 stamps an access that
ended with its end (Results), so there the start is the time less the duration, and the first run's 0 of 20 on Android 10
became 19 of 20 (19 of 20 in the two later runs too). The expectation itself, the last access and its duration matching the
session, is as it was.

**The fits** (question 5) are told for the reading made at the session's open and close, the only one the product makes,
and for 250, 500 and 1000 ms after: exactly one app and the right one, exactly one and another, several with the right one
or without it, none. They are told twice: as ADR 0060 has it, and by the rule the spike proposes.

### The rule

ADR 0060 looks for the entry that **fits** a session. The rule asks which apps Android's record **leaves possible**, and
names one only where one is left: since a session's own app is never ruled out, a wrong app is never named alone, as long
as the record holds the app at all.

- **At the close,** an app is ruled out where its last access ended more than a second before the session did. One whose
  entry still runs is not: it may have closed one recording of two. On Android 10 the access's end alone is used, since
  the duration can be impossible.
- **By the sound, from Android 12:** "the session" there is its last stretch with sound, by the silenced states the log
  holds. A recording silenced throughout names no app.
- **By the open,** for a recording that had sound at its open and kept it: an app that was not using the microphone then,
  by the reading made at the open or by the later one, is ruled out.
- **At the open,** an app is named where its access began with the session (within a second) and no other app's runs;
  where others run too, all are told. No app is named while the recording is silenced, nor from the reading at a camera's
  open: from Android 12 its use begins with its stream, and the only entry that runs may be another app's.
- One left: named. Several: all told, and that they are several. None: the inferred candidates stand alone.

The first form of the rule, made from the first run and tried on the second, looked for one ended access at the last
sound. The review of 2026-12-22 found two holes in it on made-up timelines: an app that ended one recording of two was not
named, and another app's short use that ended about then was named in its place; and a camera's open could name an app
that already streamed. Both are closed above, each with its tests, and each part of the rule has a test that fails without
it.

**The accesses read apart.** Android answers "the last access" of an app's state with the one that began last, so a short
access hides a longer one around it. An app can report a use of the microphone's operation of itself
(`AppOpsManager.startOp`, open to any app for its own UID) and could hide its recording so. The reader now also reads each
access by who made it (`OP_FLAG_*`) and by attribution tag, which Android keeps apart [code: `AttributedOp.java`
android14-release, `accessed`, `makeKey`]; the rule uses those. The three runs were made before this, and hold the merged
answer.

### Where

`.github/workflows/ops-spike.yml`: one build, then one job per version, Android 10 to 16, on a push to `bh3-spike` that
changes what it runs, or by hand. Each image is pinned by `lab/sensor-log/emulator-images.tsv`; Android 13 is new there,
with the build its emulator reported in the first run. Android 17 is not run: its emulator does not hold up on GitHub's
runners ([BH2's record](2026-12-bh2-sensor-log.md), "Where"). One version runs alone by hand (`-f android=10`), or on a
push whose last commit says so in a line "Ops-spike-versions: 10".

### The A40 (run on 2026-12-28)

With the product's own log and pages, by `lab/sensor-log`'s 25 cases: none of 29 uses was told as another app's, one app alone was told as itself in 11 of
11, and nothing was read without the grant, before the yes in the app, or after it was taken back. The three cases with two cameras at once cannot run on
that phone. What stood here before, for this lab's own commands, which were not run:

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

Three runs of 2026-12-22: the first (50950026321) and the second (50958187184), one emulator per version, and the third
(50968353643), Android 10 alone, from their artifacts (`ops-log-android-N`), read with the check as it now stands (copies;
the artifacts are as they came). Every expectation the table leaves out held on every version in each.

| Android | Runs during each session, first and second run | Matches it within 1 s after | Clipboard as stated | Grant after the update | Grant after a restart |
|---|---|---|---|---|---|
| 10 | 20 of 20, three times | **19 of 20, three times** | 4 of 4, three times | held, three times | held after `adb reboot`, and after a clean one (the third run) |
| 11 | 16 of 16, 16 of 16 | 16 of 16, 16 of 16 | 4 of 4, twice | held, twice | held, twice |
| 12 | **15 of 17, 16 of 20** | **14 of 17, 15 of 20** | 4 of 4, twice | held, twice | held, twice |
| 13 | **18 of 20, 17 of 18** | **16 of 20, 15 of 18** | 4 of 4, twice | held, twice | held, twice |
| 14 | **17 of 18, 17 of 18** | **16 of 18, 16 of 18** | 4 of 4, twice | held, twice | held in the second; in the first Android said so, the app did not read it |
| 15 | **17 of 18, 17 of 18** | **15 of 18, 15 of 18** | 4 of 4, twice | held, twice | held, twice |
| 16 | **17 of 18, 17 of 18** | **15 of 18, 15 of 18** | 4 of 4, twice | held, twice | held, twice |

(The sessions differ in number because Android refuses some of the background's uses, and not the same ones each time.)

**Whose each failure is.** The check now says, for each session the entry did not match, what explains it; in both runs
nothing is left over.

- **Android 10's one, the same in both runs: Android's.** When an app's state changes while it records (here the screen
  went off), Android 10 gives the access an impossible duration (-1797905661277 ms in the first run): it takes the wall
  clock's time from the time since boot [lab: two readings of it fit that difference within 3 ms; code:
  `AppOpsService.java` android10-release, `updateUidProcState`]. The access's time was right. The figure stays in that
  state's entry until its next use there.
- **On 12 to 16, 29 of the 31 (15 in the first run, 16 in the second): recordings Android silenced,** in part or whole
  (question 2). No session with sound to its end was missed.
- **The other two: cameras Android cut before they streamed,** both on 12 in the second run: opened from the background,
  cut 33 and 29 ms later, and free again after 364 and 257 ms. The log had them as sessions; the record has nothing, since
  from Android 12 a camera's use begins with its stream. On 15 and 16 Android cut the background's camera 118 to 151 ms
  after its open in the second run, after the stream had begun, and the record has those.
- **Android 14's restart in the first run: the runner's.** Android's package service said the grant was there; the app
  gave no reading because its tunnel did not start: Android asked for the VPN consent again [lab: the log after the
  restart shows its dialog]. The run gives that consent over adb, Android 14 writes such a change to disk up to 30 minutes
  later [code: `AppOpsCheckingServiceImpl.java` android14-release, `WRITE_DELAY`], and `adb reboot` had restarted the
  device under it. After the second run's clean restart both the consent and the grant were there.
- **Android 10's restart in the second run: the runner's.** The device never went down: Android 10's shell does not hold
  `REBOOT`, and the power service refused it [lab: the log's `SecurityException`]. The run waited six minutes for a system
  that had not left. On 10 the emulator's root now asks for the restart, and a restart that does not begin is said after
  two minutes. The third run (50968353643) restarted so: the grant held, and both fixtures' last access was kept.
- **BH2's own rows** (reported, not judged): on Android 10 its list left out 6 and 7 of 22 recordings, as in BH2, and gave
  one 3 s late; on 13 and 14 the run's first recordings, one or two, came before Android had written the activity's resume,
  as BH2 saw on 11; on 16, in the first run, the first recording after the boot was logged 1.08 s after its start, most
  likely on a runner still busy.

### 1. Every app's entries

With the grant, `getPackagesForOps(String[])` answered on every version for the microphone, the cameras and the
clipboard, with every app the shell's own dump listed, none missing and none more. That is few apps: 2 for the microphone
(3 on Android 10), 1 for the cameras and 1 to 4 for the clipboard, the same number in each run. The images hold no others
that had used them, so "every app" rests on 1 to 4 apps an operation, never on a phone's dozens. The older form was never
needed. The running process saw the grant at once, with no restart of the app. A reading took 0.2 to 2.1 ms at the median,
1 to 21 ms at the 95th percentile and 195 ms at most, on GitHub's emulators.

- **Without the grant,** 10 and 11 refuse (`SecurityException`), and 12 to 16 answer with the caller's own entries alone:
  the fixture got its own microphone entry and no other app's, and Advanced, which never records, an empty answer that
  reads as "no app used the microphone". `checkSelfPermission` was right each time, so the design's rule stands.
- **The calls' operation** (12 to 16) held one entry after the phone's own call: `com.android.server.telecom`, the
  system's call service, for 8.8 to 9.8 s; never the phone app. The calls' camera and the wake word's held none.
  On 10 and 11 the names are not known and the call fails with a `NullPointerException`, which the reader now calls
  `unknown-op`: the product must not ask them there.
- **The wake word on Android 10 is an ordinary use of the microphone:** the Google app's entry ran as `RECORD_AUDIO`
  whenever it listened, before, between and beside the fixture's recordings. From 11 no such entry was seen.
- **What the time means.** From Android 11 an access's time is its start. On Android 10 it is the start while it runs and
  the end after.
- **Foreground or background** follows Android's own settling times, 30 s on 10 and 5 s from 11 (the dump's
  `top_state_settle_time`). A use begun in the background 5 s after Home was recorded as the use of an app on the screen
  until 5 to 6.1 s after Home on 14 to 16, and on 12 and 13, four times, to its end, 9 s after Home.

### 2. Each session, and how late

The entry shows an app's recording at once: the reading made at the session's open had it on every version for each
recording Android gave sound from its start. **A camera shows later from Android 12,** when its stream starts, not when it
opens: first seen 48 to 678 ms after the open (3 to 116 ms on 10 and 11). After a session's end the entry was complete
within 25 ms on 11 to 16, but for five of 39 to 227 ms on 14 and 15; on 10, whose list missed some sessions, so that no
reading was made at their end, within 443 ms.

**From Android 12 the record follows the sound, not the recording.** Each of the 45 recordings Android silenced in part or
whole on 12 to 16, over both runs, ran in the record only while it had sound: none at all for one silenced from its start
(or an access of a few milliseconds), an end at the moment of the silence, and a new access when the sound came back. On
10 and 11 the record runs through the silence (10 of 10). So the last access was the whole session for 8 to 14 of the 17
to 20 sessions on 12 to 16; an app's change of state splits it too.

**On Android 10 the record sees what the log cannot:** the 13 recordings Android's own list left out all ran in the record.

A use Android refused left no access (10 in the two runs).

### 3. The grant

It held on every version where the case exists: across the update (version code 2 to 3), the reset of unused apps'
permissions (11 to 16; the control, both fixtures, lost the microphone in the same run of the job) and hibernation (12 to
16; Android said the app was hibernated), and Advanced, once started again, read every app's entries each time. It held
across both kinds of restart too, but for what was not read on 14 in the first run; on 10 the clean one is the third
run's, where the record too was kept.

**The record itself outlasts a clean restart, not an abrupt one.** After the restart through Android's power service (11 to
16, and on 10 in the third run) both fixtures' accesses were there as before, to the millisecond, but for what stood in
place of a duration: two of 0 ms came back with none (-1), and Android 10's impossible one (-1797912771543) as 0. So on 10
a duration of 0 is as unknown as a negative one. After
`adb reboot`, which does not go through Android's shutdown, 11, 12, 13, 15 and 16 held no microphone entry at all, and
Android 10 only the first moment of the run. Android writes the accesses at most every 30 minutes, and at a clean shutdown
where a write is due [code: `AppOpsService.java` android14-release, `WRITE_DELAY`, `shutdown`]. So a crash or an empty
battery can take up to the last half hour of the record.

### 4. The clipboard

The same in both runs:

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

**As ADR 0060 has it,** "running now, or its last access and duration matching". Sessions whose fitting entry was exactly
one and the right one, exactly one but **another app's**, several (the right one among them), or none; the first run's
figures above the second's:

| Android | Sessions | At the open | 1 s after the open | At the close | 1 s after the close |
|---|---|---|---|---|---|
| 10 | 14 | 14, 0, 0, 0 | 13, 0, 1, 0 | 13, 0, 0, 1 | 12, 0, 1, 1 |
| | 13 | 13, 0, 0, 0 | 12, 0, 1, 0 | 12, 0, 0, 1 | 11, 0, 1, 1 |
| 10, the third run | 15 | 15, 0, 0, 0 | 14, 0, 1, 0 | 13, 0, 0, 2 | 12, 0, 1, 2 |
| 11 | 16 | 14, 0, 2, 0 | 12, 0, 4, 0 | 15, 0, 1, 0 | 14, 0, 2, 0 |
| | 16 | 14, 0, 2, 0 | 13, 0, 3, 0 | 15, 0, 1, 0 | 14, 0, 2, 0 |
| 12 | 17 | 9, **1**, 0, 7 | 13, **2**, 0, 2 | 14, 0, 0, 3 | 14, **1**, 0, 2 |
| | 20 | 10, **1**, 0, 9 | 14, **2**, 0, 4 | 15, 0, 0, 5 | 15, **1**, 0, 4 |
| 13 | 20 | 10, **1**, 0, 9 | 15, **2**, 0, 3 | 16, 0, 0, 4 | 16, **1**, 0, 3 |
| | 18 | 10, **1**, 0, 7 | 14, **2**, 0, 2 | 15, 0, 0, 3 | 15, **1**, 0, 2 |
| 14 | 18 | 10, **1**, 0, 7 | 15, **2**, 0, 1 | 16, 0, 0, 2 | 16, **1**, 0, 1 |
| | 18 | 10, **1**, 0, 7 | 15, **2**, 0, 1 | 16, 0, 0, 2 | 16, **1**, 0, 1 |
| 15 | 18 | 10, **1**, 0, 7 | 14, **2**, 0, 2 | 15, 0, 0, 3 | 15, **1**, 0, 2 |
| | 18 | 10, **1**, 0, 7 | 13, **2**, 0, 3 | 15, 0, 0, 3 | 15, **1**, 0, 2 |
| 16 | 18 | 10, **1**, 0, 7 | 13, **2**, 0, 3 | 15, 0, 0, 3 | 15, **1**, 0, 2 |
| | 18 | 10, **1**, 0, 7 | 13, **2**, 0, 3 | 15, 0, 0, 3 | 15, **1**, 0, 2 |

**The wrong names** are on each of 12 to 16, in both runs, and all of one kind: two apps record at once, Android gives one
of them silence, and the only entry that runs, or that ended with the session, is the other's. The log would say of the
silenced app's session that Android recorded the other app: a false fact on the screen. The reading made at the close
itself named none wrong, but only because the other app's entry still ran at that moment; a quarter of a second later it
did on 12 and 13, and a second later on all five. Android 10's "none" are, in each run, a session its list told 3 s after
it began, and in the third the recording in which the screen went off, whose duration is impossible: the two earlier runs'
lists had left that recording out. So as written the fit does not name every session on 10 either.

**The "none" at the open on 12 to 16** are the silenced recordings, and the cameras, each of them: 30 in the first run and
31 in the second, before their streams began.

**By the proposed rule,** at the close (one second after it; at the close itself the same, but for one more "several" in
each of Android 10's runs):

| Android | Sessions, by run | The session's app alone | Several, its app among them | Another app alone, or several without its own | None | Silent throughout, no app named |
|---|---|---|---|---|---|---|
| 10 | 14, 13, 15 | 14, 13, 15 | 0, 0, 0 | 0, 0, 0 | 0, 0, 0 | - |
| 11 | 16, 16 | 15, 15 | 1, 1 | 0, 0 | 0, 0 | - |
| 12 | 17, 20 | 15, 16 | 0, 0 | 0, 0 | 0, 2 | 2, 2 |
| 13 | 20, 18 | 18, 17 | 0, 0 | 0, 0 | 0, 0 | 2, 1 |
| 14 | 18, 18 | 17, 17 | 0, 0 | 0, 0 | 0, 0 | 1, 1 |
| 15 | 18, 18 | 17, 17 | 0, 0 | 0, 0 | 0, 0 | 1, 1 |
| 16 | 18, 18 | 17, 17 | 0, 0 | 0, 0 | 0, 0 | 1, 1 |

At none of the eight moments did it name another app alone, or several without the session's own, in any run. At the open
itself it named every recording that had sound on 12 to 16 (99); a second later, every session that still ran and was not
silenced (139). The two "none" are the cameras Android cut before they streamed. On Android 10 the end alone names 42 of 42.

**What these figures are, and are not.** They are the runs the rule was made and corrected on. The first form had passed
the second run without having seen it, and still had two holes. The corrected one met new data in the fourth run
(50978526570, Android 11 and 16, e40e5787), with the four cases the review asked for:

| Android, 1 s after the close | Sessions | Its app alone | Among several | Silent throughout | Another app alone |
|---|---|---|---|---|---|
| 11 | 24 | 20 | 4 | 0 | 0 |
| 16 | 26 | 22 | 3 | 1 | 0 |

- **One app's two recordings, the other app's short use beside them** (`own-two-mics-beside`): ADR 0060's rule as written
  named the other app at the first recording's close, on both versions. So the review's hole is real on a device, and any
  app can bring it about. The proposed rule named the session's own app among the several left.
- **A use an app reports of itself while it records** (`mic-masked`): the accesses, read apart, kept the recording in
  sight; both apps were given, the session's own among them, at every moment.
- **Two cameras** (`two-cams`): the emulator opened both. No camera was named at its open, each alone a second later.
- Android 16 stays red on expectation 3 (17 of 18 and 15 of 18), the silenced recordings of the two runs before.

One run on each of two versions, by the lab's own apps. Beside that:

- Google's emulator images alone. No phone of Android 12 or later has run it, and a maker may arbitrate two recordings, or
  tell of a silence, otherwise.
- Two recordings at once were the lab's own two apps, in three arrangements. Two apps with sound at the same time, which
  Android allows in some cases, did not occur on 12 to 16 but for a moment before a silence.
- The rule holds as long as the record has the session's app. A camera cut before its stream is not in it, and there
  another app's use that reached the same second would be the only one left. At the open the same could happen if a phone
  wrote its record later than the reading, which no recording's here was.
- The price is "several" where an app that recorded before, and still does, cannot be ruled out: two that overlap on 10 and
  11, two cameras at once, and any app that reports a use of itself.

## Verdict

| Question | 10 | 11 | 12 to 16 |
|---|---|---|---|
| 1. Every app's entries with the grant; none of others without it | yes; refused without | yes; refused without | yes; own entries alone without, so only `checkSelfPermission` tells |
| 2. The lab app named for each session | yes; the duration impossible after a change of state | yes | **not for a recording's silent part, nor a camera cut before its stream** |
| 3. The grant after an update, a reset, hibernation | yes (an update; Android 10 has no such reset of its own) | yes (no hibernation) | yes |
| 3. The grant and the record after a clean restart | yes, both | yes, both | yes, both |
| 4. The clipboard as ADR 0060 states | yes | yes | yes |
| 5. ADR 0060's fit, as written | never wrong here, but no name where the duration is impossible, and none for one of an app's two recordings | never wrong here; none for one of an app's two recordings | **not usable: it names a wrong app beside a silenced recording** |
| 5. The proposed rule | right in the runs it was made on; its own cases to run | the same | the same |

## What the product may rely on

| | 10 | 11 | 12 to 16 |
|---|---|---|---|
| Every app's last use, with the grant | yes | yes | yes |
| The time shown is the use's | end | start | start |
| The duration | not after the app's state changed: a negative one, or 0, is "not known" | the last part of the use, where the app's state changed | the same, and only its part with sound |
| "In the background" | not for 30 s after the app left the screen | not for 5 s | not for 5 s, and on 12 and 13 not for a use begun soon after that either |
| Naming a session's app at its close, by the proposed rule | yes, by the access's end alone | yes | yes, **by the sound only** |
| Naming it at its open | a recording; a camera only after its open | the same | a recording with sound; a camera about a second later |
| A recording given silence | in the record | in the record | **not in the record, or only its first few milliseconds** |
| A camera Android cut before it streamed | not seen (a camera's use begins at its open there) | the same | **not in the record** |
| The record's last half hour after an abrupt restart | lost | lost | lost |

What follows for BH3's build, accepted by the maintainer on 2026-12-22 and carried into ADR 0060 the same day (its section
"Amended by the maintainer on 2026-12-22"):

1. The log names a session's app by "The rule", not by the first entry that fits; a silenced session keeps its inferred
   candidates, and the screen says why.
2. The network part keeps the apps that ran at each session's open until its close, and reads once more about a second after
   a camera opens; it reads each access apart, by its flag and tag. A camera session with no entry keeps its candidates.
3. The audit's page says "ended" beside Android 10's times and "started" beside the others', shows no duration that is
   negative (nor, on 10, 0), and does not say that a use was "in the foreground" as a fact: Android may still call an app
   that has just left the screen so.
4. On Android 10 the page shows the assistant's wake-word listening as its use of the microphone.

## Beside the question, not used and not tested here

The platform gaps' lab found that on Android 11 to 16 an app holding this same grant, instrumenting itself, reads every
app's operation history (the register's `appops-closed` rows, [docs/platform-gaps/README.md](../platform-gaps/README.md)).
ADR 0060 said that Android's history stays closed to an installed app, grant or not; since its amendment of 2026-12-22 it
says what the grant can open, and the build refuses the means. This spike neither uses nor tests it.

## Not checked

- Phones: Google's emulator images only (Android 17's on 2026-12-29, with the build and not with this spike: ADR 0060, the amendment of 2026-12-26, point 5). The A40 is Android 11, so even its run leaves the rule's part by
  the sound to be tried on a maker's phone of Android 12 or later.
- The rule's own four cases on Android 10 and on 12 to 15: they ran on 11 and 16 alone.
- Android 10's reset of unused apps' permissions, which Google Play services brings to it [doc: the page above]: the
  shell cannot force it, and the lab's images were not checked for it.
- An app hibernated or reset after months: the run forces both, with a threshold of one second.
- The grant given moments before a restart: on Android 10 the opwatch probe once lost it (`lab/opwatch-probe/run.sh`,
  2026-12-10); here it is minutes old.
