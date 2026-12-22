# Spike: Android's own record of use, with the grant over USB (BH3, December 2026)

DESIGN §13.3's BH3 asks, before the optional mode is built, for a spike after BH2's: with `GET_APP_OPS_STATS` granted by
`adb shell pm grant`, does Android's own record of the microphone's and cameras' last use name every app, on every
version; does it name BH2's lab app for each of its sessions, and how soon; does the grant last; and what does the
record hold of the clipboard ([ADR 0060](../decisions/0060-sensor-log-and-the-usb-grant.md), decisions 4 and 7).

**Status: built, not run yet.** The code, the cases, the check with its self-test and the workflow
(`.github/workflows/ops-spike.yml`) are here; the results below are to be filled from the workflow's runs on Android 10 to
16, and nothing in this record says yet what Android does.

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
   (`cmd app_hibernation set-state`); and a restart. After each: what Android's package service says of the grant, then
   Advanced started again and the record read.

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
whole session is reported beside it. At a session's open an entry fits where it runs.

**The fits** (question 5) are told for the reading made at the session's open and close, the only one the product makes,
and for 250, 500 and 1000 ms after: exactly one app and the right one, exactly one and another, several with the right one
or without it, none. If the reading at the open or close comes before Android's record has the use, the first column says
so, and BH3's build is to read a moment later.

### Where

`.github/workflows/ops-spike.yml`: one build, then one job per version, Android 10 to 16, on a push to `bh3-spike` that
changes what it runs, or by hand. Each image is pinned by `lab/sensor-log/emulator-images.tsv`. Android 13 is new there:
its revision, archive and SHA-1 are from Google's listing, and its build, which no run of the project's has reported, is
read from the image of that revision on the first run (`lab/sensor-log/image-build.sh`) and pinned after. Android 17 is not
run: its emulator does not hold up on GitHub's runners ([BH2's record](2026-12-bh2-sensor-log.md), "Where").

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

None yet. The workflow's artifacts (`ops-log-android-N`) hold for each version `ops-summary.txt` (the expectations and the
facts), `record.tsv` (one row per use), `fits.tsv` (one per session) and `clip.tsv`.

## Beside the question, not used and not tested here

The platform gaps' lab found that on Android 11 to 16 an app holding this same grant, instrumenting itself, reads every
app's operation history (the register's `appops-closed` rows, [docs/platform-gaps/README.md](../platform-gaps/README.md)).
ADR 0060 says that Android's history stays closed to an installed app, grant or not. This spike neither uses nor tests
it; whether the ADR's words change is the maintainer's to decide.

## Not checked

- Android 17, and phones: Google's emulator images only, until the A40 runs.
- Android 10's reset of unused apps' permissions, which Google Play services brings to it [doc: the page above]: the
  shell cannot force it, and the lab's images were not checked for it.
- An app hibernated or reset after months: the run forces both, with a threshold of one second.
- A restart that is not a clean one: whether the record's last minutes survive a battery pulled.
- The grant given moments before a restart: on Android 10 the opwatch probe once lost it (`lab/opwatch-probe/run.sh`,
  2026-12-10); here it is minutes old.
