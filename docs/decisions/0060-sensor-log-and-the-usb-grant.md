# 0060. The sensor log, and Android's record of each app's last use through a grant made once over USB

- Status: Accepted (by the maintainer on 2026-12-15, «Yes, accept all», after their audit and the two choices of the same day)
- Amended by the maintainer on 2026-12-19: with the grant, each app's page also shows when that app last read the
  clipboard, as Android recorded it, the time only, never the contents; none of it under the profile (decisions 4, 5,
  7 and 8; «بله، اضافه کن», "yes, add it", to the coordinator's proposal; the section "Amended by the maintainer on
  2026-12-19").
- Amended by the maintainer on 2026-12-21, after BH2's spike: a call is the phone's own call, from Android's report of
  the phone's call mode to the next normal mode; a session under an app's own communication mode keeps its times and
  candidates; no traffic test (decisions 1, 3, 6 and 8; «راه یک (پیشنهاد)», "option one (the recommended)", to the
  coordinator's three choices; the section "Amended by the maintainer on 2026-12-21").
- Amended by the maintainer on 2026-12-22, after BH3's spike: a session's app is named only where Android's record rules
  out every other, from Android 12 by the session's stretches with sound; what the page may say of a use's time, its
  duration and the background; and what the grant can open beyond what Datapavan reads, which the build holds Datapavan to
  (the Context, decisions 4, 7 and 8; «بله، هر سه», "yes, all three", to the coordinator's three proposals; the section
  "Amended by the maintainer on 2026-12-22"). And the same day, before BH2's second unit: the summary's minutes leave out
  what Android gave silence, and the history gives no time for a recording with an edge inside the phone's own call
  (decisions 3, 7 and 8; «بله، هر دو», "yes, both"); and a phone's call that a mode any app can set holds up has two ends,
  one for the history and one for the minutes and the notice (decisions 1, 3, 7 and 8; «بله، شکل تازه», "yes, the new
  form"; the section "Amended again on 2026-12-22").
- Amended by the maintainer on 2026-12-23, after the review of the sealed history: one record a day for all that has no time,
  only for a day the log ran six hours or more of; a recorder's pieces as one use; what still ran as a day ended; and what the
  history promises about calls, which is the sensor log's alone (decisions 3, 7 and 8; «بله، با تکمیل ها», "yes, with the
  additions"; the section "Amended by the maintainer on 2026-12-23"). And the same day by [ADR
  0061](0061-traffic-shapes-and-the-destination-split.md)'s amendment, by the maintainer: no screen puts an app's bytes
  beside a session, and the microphone's page says what Datapavan cannot tell (decisions 3 and 6).
- Amended on 2026-12-25, with the build of the sealed history: the day's one record says of each app whether it was an
  accessibility service, the assistant or the keyboard, and no other reason; and what a day's list of apps can tell beside the
  connection log (decisions 3, 7 and 8; the section "Amended on 2026-12-25", which the maintainer reads before it is merged).
- Amended by the maintainer on 2026-12-25, before BH2's third unit, after its design's audit: what shows outside the app says
  nothing of a phone call. The summary's line leaves out each use that a call began or cut and counts every other whole, by steps,
  since the last unlock, and is a choice of its own, off until turned on; the notice counts such a use hours later (decisions 1, 3
  and 8; «بله، شکل تازه», "yes, the new form"; the section "Amended by the maintainer on 2026-12-25: what shows outside the app"). And on
  2026-12-26, after that unit's review: the line counts a use that a call began once it ran on for hours, and its words (decision 3).
- Amended by the maintainer on 2026-12-26, before BH3's build, after its design's audit: a stricter rule for naming a use's app; which
  records are never read; a yes in the app after the grant; the hour of a last use for 24 hours, then its day; and where Android names one
  app of a use that a phone call touched, that app alone (decisions 3, 4, 5, 7 and 8; «بله، هر پنج», "yes, all five", to the
  coordinator's five questions; the section "Amended by the maintainer on 2026-12-26: Android's record as built"). And that night, after the first run on
  Android 10 to 16: on Android 10 a recording's app is named once it is over, and only where no other app recorded in its time (decision 4).
- Amended on 2026-12-26, with the screens as built: what "Now" holds of the log, on the maintainer's «بله، با تکمیل ها» ("yes, with
  the additions") and «بله، ممکن است» ("yes, may") of 2026-12-23 to the design of BH2's screens (decision 3).
- The release's number: what this record calls 0.2.2 is **0.3.0** since 2026-12-23 (the maintainer); 0.2.2 is now a small
  update that comes first and holds none of this ([DESIGN §13.3](../DESIGN.md#133-v030-behaviour)). The text below keeps the
  number of its day.
- Date: 2026-12-15
- Decided by: the maintainer, 2026-12-13, on 0.2.2's plan (DESIGN §13.3): every recommendation taken, among them the
  two surfaces outside the app with ADR 0025's list amended by name (the plan's decision 1); under the profile, nothing
  of the screen-off window kept by Datapavan and Android's own record shown within Android's own window (decision 2,
  option D, with option C as its floor); `GET_APP_OPS_STATS` only, held by both editions, read one operation at a time,
  and not declared by Basic on Google Play (decision 3); no long-running service in Basic (decision 4); sessions during
  a call kept in the history as counts only (decision 16). And on 2026-12-15, after this record's audit, «Yes, both»: a
  session under `MODE_IN_COMMUNICATION` counts as a call only while Advanced sees two-way real-time traffic (decision 1,
  "What counts as a call"). This record was drafted with AI help.
- Builds on: ADRs [0003](0003-minimum-android-10.md), [0022](0022-network-use-and-unused-apps.md),
  [0040](0040-own-safety-in-an-untrusted-environment.md), [0048](0048-lab-probe-of-android-gaps.md) and
  [0059](0059-special-access-android-10-cannot-read.md).
- Amends (the section "Amends" says each change, made in the amended texts on its acceptance, 2026-12-15): ADRs [0014](0014-v0.1-permissions.md), [0025](0025-guided-check-and-traffic-facts.md)
  (decision 1), [0034](0034-network-permissions.md), [0037](0037-connection-log-storage.md),
  [0045](0045-three-editions-of-one-app.md) (decisions 2 and 9), [0046](0046-live-activity.md) (decisions 3, 4 and 5) and [0047](0047-profile-for-phones-that-may-be-searched.md) (decisions 3 and 8; decision 6
  unchanged); DESIGN §8 and §13.3's BH3 (a quoted switch); [PRIVACY.md](../../PRIVACY.md). And on 2026-12-19, by the
  amendment of that day (its section says each change): ADRs 0014, 0034 (item 7), 0046 (decision 5) and 0047
  (decisions 3 and 8); DESIGN §8 and §13.3's BH3; PRIVACY.md; ROADMAP.md. And on 2026-12-21, by the amendment of that
  day: ADR 0046 (decision 5), DESIGN §13.3's BH2, PRIVACY.md. And on 2026-12-22, by the amendment of that day: ADRs 0034
  (item 7) and 0046 (decision 5); DESIGN (the optional mode, §8.2 and §13.3); PRIVACY.md; ROADMAP.md. And on 2026-12-23, by
  the amendment of that day: ADR 0037 (decision 7) and PRIVACY.md.

## Context

ROADMAP's v0.2 asks for "a sensor activity log: when the microphone recorded or the camera was on, and whether the
screen was off", for "an optional advanced mode, granted once over USB", and for a cross-check of the sensor log
against Android's record. DESIGN §13.3 places them in 0.2.2's milestones BH2 and BH3 and asks for this record before
BH2.

What Android lets an installed app see. Tags as in [ADR 0034](0034-network-permissions.md): **[doc]** Android's
documentation; **[code]** AOSP source, read on android.googlesource.com on 2026-12-13 for 0.2.2's plan and checked by
its audit the same day (but for the cameras' availability, which that audit did not read again), or, where said, read by
this record's own audit on 2026-12-15; not read again for this record and not run on a device; **[lab]** measured by the project,
with its record; **[unverified]** not checked against a primary source.

- **That a recording runs, never by whom.** `AudioManager.registerAudioRecordingCallback` and
  `getActiveRecordingConfigurations` answer any app with no permission: each recording's audio source, its session and,
  from Android 10, whether Android gave it silence (`isClientSilenced`). Every configuration is passed through
  `anonymizedCopy()`, which removes the app's UID and package unless the caller holds `MODIFY_AUDIO_ROUTING` [code:
  `AudioService.java`, `RecordingActivityMonitor.java`, android10-release and android17-release], a permission that is
  signature and privileged on 10 and 11, and signature, privileged and role on 12 to 17 [code:
  `core/res/AndroidManifest.xml` of each release branch]. Recordings from sources only the system may use, the
  wake-word source among them, are never listed at all [code: `RecordingActivityMonitor.java`, android17-release].
- **That a camera is in use, never by whom.** `CameraManager.AvailabilityCallback` tells every listener, with no
  permission, when a camera becomes unavailable and available again [code: `CameraService::updateStatus`,
  frameworks/av android10-release and android17-release]. `onCameraOpened` names the package, but needs
  `CAMERA_OPEN_CLOSE_LISTENER`, signature on 11 to 17 and absent on 10 [code: the manifest].
- **Who may record at all.** Since Android 9 an app with no visible screen and no foreground service gets silence [doc:
  "Behavior changes: all apps", Android 9; "Sharing audio input"]. From Android 10 Android arbitrates two captures, and
  the assistant may record in the background [doc: "Sharing audio input"]. From Android 11 a foreground service may use
  the microphone or a camera only if it was started while its app was visible, with listed exemptions [doc:
  "Restrictions on starting a foreground service from the background"]. So a recording is made by the app in use, an
  app with a foreground service, the assistant, an app with an accessibility service on, the keyboard in use (voice
  typing), or the system.
- **Android's own record.** Android keeps, per app and operation, the last access in the foreground and in the
  background, its last duration and whether the operation runs now (`AppOpsManager.OpEntry`) [code: `AppOpsManager.java`
  android10-release and android17-release]. The microphone's operation is started at each recording from Android 10
  [code: frameworks/av `media/utils/ServiceUtilities.cpp`]; the camera's at each opening on 10, and when streaming starts
  on 17 [code: `CameraService.cpp` android10-release and android17-release], so "camera in use" in that record means
  streaming; from Android 12 it holds a recording only while Android gives that recording sound [lab: BH3's spike, 45 of
  45 silenced recordings on 12 to 16; amended 2026-12-22]. `getPackagesForOps` reads it. It needs `GET_APP_OPS_STATS`, whose protection level is signature,
  privileged and development on every branch from 10 to 17 [code: the manifest], so `adb shell pm grant` gives it to
  an app that declares it [code: `PermissionManagerServiceImpl.grantRuntimePermission` on 14 to 16, android17's
  `PermissionService.kt`; lab: the opwatch experiments of 2026-12-10, on Android 10]. Its `String[]` form is
  `@SystemApi` on every branch, and so open to an app's reflection under the hidden-API rules [code:
  `AppOpsManager.java`; the hidden-API list generators of android10- to android17-release]; each image's flags and
  makers' changes are not checked, and BH3's spike checks them.
- **What the grant reads, whoever holds it.** With the grant, `getPackagesForOps` returns every app's entries for the
  operations asked; asked for none (`null`), every operation of every app: the last access to location, contacts, SMS,
  the call log, the clipboard and the cameras among them, and on 17 the restriction on reading some operations is
  lifted for the holder [code: `AppOpsService.java`, every branch 10 to 17]. **Without the grant** the call throws on
  10 and 11, and on 12 to 17 returns the caller's own entries only, with no error [code: the same file,
  android12-release and android17-release]. On 16 and 17, one app's answer stops gaining operations once it holds more
  than 2,000 entries for attribution tags [code: `NUM_ATTRIBUTED_OP_ENTRY_THRESHOLD`, android16- and android17-release].
- **What stays closed, grant or not.** Android's history of permission use, and Android's watchers of other apps' use
  (`startWatchingActive`), stay closed to an installed app on 12 to 17, and in part on 10 and 11, even with
  `GET_APP_OPS_STATS` granted over adb [lab: the platform gaps register, `appops-closed`,
  [docs/platform-gaps/README.md](../platform-gaps/README.md)]. Android 10 keeps no history at all. That is the answer to
  a plain call (amended 2026-12-22). On Android 11 to 16 an app that holds the grant and declares and starts an
  instrumentation of itself did read every app's history; on 17 it was refused [lab: the same rows]. Datapavan does not
  do this, and its build refuses both the declaration and the call.
- **What Android itself shows.** On Android 12 and later the status bar's indicator names the app that records, and the
  privacy dashboard shows each permission's use for the "Past 24 hours" [lab: the register's `indicators` rows for 12, 14,
  15, 16 and 17, on Google's emulator images; 13 has no row]. On 10 and 11 there is neither. Makers' windows are not measured.
- **What counts as a call, and who can set it.** Android counts a call as up while `AudioManager.getMode()` is
  `MODE_IN_CALL` or `MODE_IN_COMMUNICATION` [doc: "Sharing audio input"]. `AudioService.setMode` lets any app with
  `MODIFY_AUDIO_SETTINGS`, a normal permission granted at install, set `MODE_IN_COMMUNICATION`, and checks neither
  whether the caller is visible nor whether a call exists; `MODE_IN_CALL` needs `MODIFY_PHONE_STATE`, which only the
  phone's own call stack holds, and on 17 so do `MODE_CALL_REDIRECT` and `MODE_COMMUNICATION_REDIRECT`; on 17 a caller
  that records stays active past `CHECK_MODE_FOR_UID_PERIOD_MS` (6 s), so it keeps the mode while it records [code:
  `AudioService.java`, `setMode` and `MSG_CHECK_MODE_FOR_UID`, android12-release and android17-release, read by this
  record's audit on 2026-12-15]. `MODE_CALL_SCREENING` (API 30) and the two redirect modes (API 33) are call states
  too [doc: `AudioManager`]; who may set call screening is not read [unverified]. So "a call was up" is the phone's own
  word only for `MODE_IN_CALL` and the modes that need `MODIFY_PHONE_STATE`; `MODE_IN_COMMUNICATION` is any app's word.

Earlier decisions bind it. Nothing about an app becomes a notification, a badge, a colour, a score or a rank (ADR
0025, decision 1); outside the app, counts and sizes only (ADR 0046, decision 3). Advanced never asks for the camera,
the microphone or the call log (ADR 0045, decision 3). Under the profile for phones that may be searched, nothing of
use is kept, and the live view is cleared at each screen-off and screen-on (ADR 0047, decision 6). A record of when the
microphone was in use during calls would be a call log by another name: when the user called, for how long, and through
which messenger.

## Decision

### 1. What the network part observes

Advanced's network process (`:network`) lives while its tunnel runs, bound by Android as a foreground service [code:
`Vpn.java`, android10- and android17-release], so it needs no service of its own and no new runtime permission for
this. While the tunnel runs it listens to:

- the recording callbacks: each recording's start, change and end, its audio source and whether Android gave it
  silence;
- the cameras' availability: each camera's start and end of use;
- the call state: `AudioManager.getMode()` at each start, and its listener from Android 12 [doc: `AudioManager`],
  kept as the mode itself, never only as "a call": `MODE_IN_CALL`, `MODE_CALL_SCREENING` and `MODE_CALL_REDIRECT` as
  the start of a call of the phone's own; `MODE_IN_COMMUNICATION` and `MODE_COMMUNICATION_REDIRECT` as an app's
  communication mode, never a call by itself, since any app can set the first (amended 2026-12-21); BH2's spike tries
  call screening;
- the screen and the lock, as ADR 0046 decision 1 already reads them (the broadcasts and the usage events);
- usage events, as ADR 0046 decision 1 reads them, for the candidates (decision 2).

**What counts as a call** (amended by the maintainer on 2026-12-21; the text of 2026-12-15, «Yes, both», also counted a
session under an app's communication mode while two-way real-time traffic flowed, a test this amendment drops). A call
is **the phone's own call**: it begins when Android reports `MODE_IN_CALL`, `MODE_CALL_SCREENING` or
`MODE_CALL_REDIRECT`, which only the phone's own call stack sets, and lasts until the mode is `MODE_NORMAL` again,
whatever modes Android reports between: on the Galaxy A56 (Android 17), a carrier call showed `MODE_IN_CALL` for its
first second and `MODE_IN_COMMUNICATION` to its end [lab: BH2's spike]. A session within it is a session during a call;
a session is split where the call begins or ends, so that only its stretch within the call counts as one. Before
Android 12, with no listener of the mode, the mode is read at each session's start and end, and a reading of a mode not
the phone's ends the call there. A session under an app's own `MODE_IN_COMMUNICATION` or `MODE_COMMUNICATION_REDIRECT`
outside such a call is a session with no call, a call through WhatsApp, IMO or the like among them, kept with its times
and candidates as any other; no traffic is looked at for it.

**Two ends of a call** (amended 2026-12-22). Where another app holds `MODE_IN_COMMUNICATION` and records when the phone's call
ends, Android from 12 on never reports a normal mode [code: `AudioService.java` android14-release, read by the review of BH2's
first unit], so a recorder could pass hours off as "during a call". So the call has two ends:
- **for the history, the careful one:** the next normal mode. Until then no time is written. Under a phone's own mode a session
  counts in the day's counts; while the mode is one any app can set, it keeps its day, its candidates and its minutes, said as
  "may have been during a call" (decision 3);
- **for the minutes with the screen off that "Now" tells within the hour, the early one** (until 2026-12-25 also for the
  summary's and the notice, which go by a use's edges since; decision 3): the first sign that the call is over: the mode goes from a phone's
  to any app's after the call's first seconds (within them it is how the A56 shows a carrier's call), or the recording the call
  itself opened has ended and none of its kind began within seconds. On the A56 that recording ended 1.8 and 1.7 s before the
  mode was normal [lab: BH2's spike, two carrier calls].

Event-driven only: a callback per change, one incremental reading of usage events at each start and end within ADR
0046's rates, no timer and no wake. The recording's own source (`VOICE_COMMUNICATION`) is kept as a fact; it is never
taken as proof of a call.

### 2. How the app is inferred, and how the candidates are shown

Without the grant (decision 4), the app that records is **inferred**, and every screen that shows it says so. For each
session the candidates are, from the usage events and what any app can read:
- the app in use (ADR 0046's "in use", without its grace);
- each app running a foreground service, with whether its service declares the microphone or camera type
  (`ServiceInfo.getForegroundServiceType`, API 29);
- the assistant's holder, where Android lets an app read it [unverified per version];
- each app with an accessibility service on, as the audit already reads them;
- the keyboard in use (`Settings.Secure.DEFAULT_INPUT_METHOD`) [unverified on 14 to 17].

They are ranked, and **never one named as known**: "Inferred: one of these apps, most likely first". The order above is
the first proposal; BH2's spike fixes it from its measured sessions, and the record of that spike says why. With the
screen off and no call, the app in use falls away, which is the case the log is for. A session that the candidates
cannot explain (no app in use, no foreground service, no assistant, accessibility service or keyboard) says "No
candidate: the system or an app Android lets record without these", never "no app".

### 3. What is kept, and where it shows

**In "Now",** in memory, as ADR 0046's live view is: each session with its start, end, source (or the camera), whether
Android gave it silence, whether a call was up, the screen's state and the lock at its start and end, and its ranked
candidates, or the app Android's record names (decision 4). Bounded as the live view's other windows; its bound is set
by BH2 within the network part's memory gate (36 MB of footprint, [docs/network-memory.md](../network-memory.md)).
As built (amended 2026-12-26) it holds **24 hours**, as uses joined by the history's rule below. An edge that is a phone call's is
told for **one hour after the call's end** and then forgotten, in memory too: the use keeps its other edge alone, or, with both
edges a call's, stands with no time beside the others; until the log holds six hours, such a use is left out after that hour. A
use has two groups of apps, those active then and those that can use the sensor at any time, each with how it came to the phone,
in no order that is claimed; the words are "may", never "probably" nor "most likely first", until the order is measured. No app is
named in "Now" itself, only on the pages "Microphone" and "Cameras". On Android 10 and 11 the network part is told when a call
rings, runs or ends, never the number. **No
screen puts an app's bytes beside a session** (added 2026-12-23, ADR 0061, decision 3a): each candidate opens that app's
own page and history, as a tap on an app does, the same for every candidate. The sensor log still reads no traffic.

**In the history,** only with the user's retention, sealed as ADR 0037's records are, under the same day keys (the points on
calls as amended on 2026-12-23; the text of 2026-12-15 kept a count and minutes for each day, that of 2026-12-22 a row for
each use a call touched):
- **a session with no call up:** its times, its source or camera, silence, the screen and the lock, and its candidates
  (or the named app); the history's whole point is this record; a call through an app is one (amended 2026-12-21);
- **a use that no call touches** (amended 2026-12-22 and 2026-12-23) is a session with its times, also where it began before a
  call and ended after it: then with its own two times, and nothing is said of a call, nor of what the call changed (a silence
  within ten seconds of it, or the order of the candidates beside the call's own recording). **Recordings that follow each
  other within ten seconds, of one audio source and by what may be one app, are one use,** and so are the uses of one camera:
  from the first one's start to the last one's end, with every app that was a candidate of any of them. Without this a recorder
  that writes its recording in pieces would show when a call was by the pieces missing among the others;
- **a use that a call touches** has no time at all: one that ran within the phone's own call (decision 1), one with an edge
  inside it or within ten seconds of it, the ring before it being part of it (for at most two minutes of ring), one begun
  within two minutes after it, since the call's own screen is then still a candidate and its name beside a time would tell of
  the call, and one under a call held up by a mode any app can set;
- **the day's one record** (amended 2026-12-23) holds all else of a day, with no time in it: how many uses ran under the phone's
  own call mode and for how many minutes, for the microphone and for the cameras, of the uses above alone, so that the number
  does not point at a session that has its times; for each most likely app, the uses that a call touched, told together: the
  candidates of all of them, and their minutes outside the call, where they "may have been during a call",
  and in silence, in steps (1, 5, 15, 30 and 60, then whole hours, rounded up), never how many they were; and each app
  that still ran a recording or a camera as the day ended, so that a recorder that never stops is in the history too.
  - **Of why an app is a candidate it keeps three reasons alone** (amended 2026-12-25; the text of 2026-12-23 kept none): that
    it had an accessibility service on, was the assistant, or was the keyboard in use. By these an app can use a sensor at any
    time, so they do not say when a use was. Which of the others held (on screen, just left, or running a service) is not in it,
    nor that an app of the three was active as well: the connection log beside it says when an app was. That an app with none of
    the three was active as one of the uses began follows from its being in the list, as it did before (decision 8).
  - **Where Android's own record had one app for a use that a call touched, that app stands alone** (the maintainer, 2026-12-26), in place of every
    app that was active then, each of which could date a call beside the connection log. By a reading away from any call only, or as if the call had
    not been (decision 4); and so for what still ran as the day ended, and an hour after the call in "Now".
  - **It is written once the day is over,** at the first write a quarter of an hour into the next, once Android's usage events
    of that time were read; or as the tunnel stops. There is one for each such day, with calls or without, and as long as any
    other (2 KB, the rest noughts), since the file shows on a locked phone too how many rows each day has and their sizes. It
    is held in `:network`'s memory until then, so a death of the process loses that day's.
  - **Only where the log ran for six hours or more of that day,** at midnight and at a stop alike: a record of ten minutes would
    date a call to them. The hours count anew from a wipe and from a retention chosen after none.
  - **Not with a retention of one day,** since the day it is of is past by then. The choice says so.

  Under retention "none" and the profile, nothing is written.

**What this promises** (amended 2026-12-23): the sensor log never tells when a call of the phone was: no row of it does, alone or
with the others, but for the gap that decision 8 names, where a recorder that pauses between its pieces was cut by a call. The
connection log, where the user keeps one, can tell: it holds each app's connections with their times, and the phone app or
Google's services may connect as the phone calls or is called; and an app in a day's list that was in use only once that day can
show it by its connections (decision 8 has what was seen, and the second). No time is taken off the connection log's rows for
this, since that would hide traffic.

**Outside the app, two surfaces only, silent, and each a choice of its own, off until turned on** (this part as amended on
2026-12-25; the text of 2026-12-15 had the minutes during calls apart in the summary, on wherever the summary was):

**Neither says anything of a phone call.** Android's notification history, where the user turned it on, keeps each notification's
text with its time for 24 hours, on a page that anyone with the open phone can read, and an app that reads notifications gets it at
once; so a call's minutes there would be a line of a call log. What the two may say is what "Now" still says an hour after a call:
- **a use whose two edges are its own,** or that still runs from such a beginning, counts whole, the time of a call within it too. A
  call's time counts as what the use had just before it, with sound or with silence, and so does the time at the unlock in which a call
  may still make an edge its own. Were a call's minutes or its silence taken off, what is missing beside the use's card would tell how
  long the call was;
- **a use with an edge that is a call's** is not in them then, and hours later only as said below.

- **The summary's line** (ADR 0046's summary): up to how long the microphone and the cameras were in use while the screen was off, for
  example "Before you last unlocked the phone, its screen was off for 8 h 5 min. In that time the microphone was in use for up to
  8 h. A use that began or ended in a phone call, or close to one, is not counted here, or only hours later. For one hour after a call, "Now" can show it." The second and third sentences are always there, call or not. It is of all
  the time the screen was off since the phone was last unlocked, whose length it always gives, so that an alarm that lights the screen
  does not take the night away; in steps (1, 5, 15, 30 and 60 minutes, then whole hours, rounded up), never above that length; two uses
  at once count once; time in which Android gave silence is not in it, since nothing was heard. It is worked out once, at the unlock, or
  as the screen comes on where there is no lock, and stands unchanged for five minutes, over the traffic's sentence, or alone where usage
  access is missing, which it does not need. Nothing to tell is no line, never "not in use". No app is named. It never reaches the widget
  or the tile, which show traffic's counts only (ADR 0046, decision 2 (b) and (c)).
  - **A use that a call began is in it once it ran on for hours** (the maintainer, 2026-12-26), so that no recorder stays out of it for good by beginning in
    a call, or under a mode that looks like one as Datapavan's VPN starts: from the first unlock after the step of six hours that follows the call's next one,
    six to twelve hours after it began, where it still ran at that step. That line counts it for the whole time the screen was off, since for how long of that
    it ran would tell the call's hour; the ones after it as any other use, until its end. So the line, with the number and the card, tells the call no closer
    than to six hours; by the use's own six hours it would tell it as close as two unlocks lie. One that a call cut is never in it.
  - **It is a yes of its own, for everybody,** at onboarding beside the summary's question and on the set-up checklist, never chosen
    beforehand. Before the switch stands who else can read it, and that who put an app on the phone may be one of them and do more on
    seeing that it was told, with where to turn first: telling of surveillance can make an abuser go further, and almost nobody thinks of that (Gallardo and
    others, SOUPS 2022, sections 2 and 4.2).
- **The opt-in notice** (ADR 0046's flag notice): one more input, the uses while the screen was off. Its text stays a count, "1 event to
  look at. Tap to see it.", of the uses since "Now" last showed them.
  - It comes at the unlock where the number has grown, and never as a call or a message lights the screen; it goes once "Now" showed them.
    Swiped off, it stays away until the number grows. On a phone with no lock the screen's coming on is the unlock, whatever lights it, a ring
    too: were the two held back there while a phone rings, their lack at that one moment would tell of the ring.
  - A use counts once, its pieces as one, though Android gave it silence. One begun with the screen on counts once it ran on for ten
    seconds with it off, for the line too: so neither a camera closed as the phone is locked counts, nor one that opens as the screen comes on.
    The microphone and a camera at one time, counted at one unlock, are one.
  - **A use that a call began or cut** counts hours later, by the log's steps of six hours, so that the number tells the call no closer than the
    use's card does: over, at the step after its own end; running, at the step after the call's next one, as in the line; cut, at the step after the first unlock
    that passed it over. One with both its edges in calls never counts. By the call's next step alone, one that ended just after a step and was
    not counted at it would tell the call to minutes.

"Now" tells a time with the screen off that began within the last fifty minutes to the minute, a call's apart, where it was the only one since the last
unlock; any other by the summary's sentences, the same whether a call was in it or not, with Android's silence in one of its own, in steps
(since 2026-12-27 the sentence on calls is "Now"'s own, since the summary's sends the reader to "Now": it names the two pages).
It says how many uses are new since the last look.

Both can be read and dismissed by any app that holds notification access, as stalkerware often does
(`NotificationListenerService.cancelNotification`) [doc]. They are a convenience, never a guarantee; "Now" holds the
facts, and its words say so.

**The words** follow ADR 0025 decision 4 in every language: the facts and times first, "inferred" where it is, never
"suspicious", "secretly" or "spying". The strings tell people that someone may be recording them, so they are care and
safety texts under ADR 0039's gate 4.

### 4. The optional mode: `GET_APP_OPS_STATS`, granted once over USB

**What it asks for: that one permission, and nothing else.** Never `DUMP`, which would open every system service's
dump, notifications and accounts among them, in an unversioned text format; never a helper with the shell's rights
started over wireless debugging, which would hold far more than a grant, end at each restart and keep an adb pairing key.

**Which editions hold it:** both. Advanced, and Basic from GitHub, F-Droid and Obtainium, declare it. **Basic on Google
Play does not** in 0.2.2: Play's view of a development permission in a Play app is not checked. Declared, it does nothing
until granted: Android grants it only over adb.

**How it is granted and checked.** A guide in each edition walks the user through turning on developer options and USB
debugging for one command from a computer, `adb shell pm grant <package> android.permission.GET_APP_OPS_STATS`, and
then checks that USB debugging and developer options are off again, and says so if they are not. For that one command
a computer holds full adb over the phone (it could install apps, read shared storage and grant permissions), and the
phone keeps the computer's authorisation: so the guide asks for a computer the user trusts, never one at a shop or a
stranger's, and ends with "Revoke USB debugging authorisations" in developer options before they are turned off. The
guide names the makers' extra switches that adb's grants need, as a third party's guide lists them, not the makers'
own documents, and says so until the lab tests them: Xiaomi's "USB debugging (Security options)", OPPO's and OnePlus's
"Disable permission monitoring", and Meizu's "Flyme payment protection" ([Shizuku's setup
guide](https://shizuku.rikka.app/guide/setup), read on 2026-12-13 and by this record's audit on 2026-12-15). It says how
to give the grant up (`pm revoke`, or uninstalling).

**How it reads, narrowly.** The app decides whether it holds the grant from `checkSelfPermission`, **never from what the
call returns**: on 12 to 17 a call without the grant returns Datapavan's own entries, which read as "no app used the
microphone" would be a false fact on screen. It asks **one operation per call**, never `null`: the microphone's, the
cameras', and from Android 12 the call ones (`OP_PHONE_CALL_MICROPHONE`, `OP_PHONE_CALL_CAMERA`) and the wake-word one
(`OP_RECORD_AUDIO_HOTWORD`) [code: `AppOpsManager.java`, android12-release]; and, for each app's page in the audit
only, the clipboard's (`OP_READ_CLIPBOARD`, `"android:read_clipboard"`; amended 2026-12-19). A unit test and a lint
rule hold both. It reads the accesses apart, by who made them and by their tag, since Android's one answer for an app
shows the use that began last and hides a longer one behind it (amended 2026-12-22). The
`String[]` form is the one used; BH3's spike checks each version's image and falls back to the other form, or to
Basic's page only, where one is refused.

**What it reads, and when.**
- **In Advanced,** at each start and end of a session in the log, the network part reads the record once, and once more
  about a second after a camera opens. **It names an app only where the record rules out every other** (amended
  2026-12-22; the text of 2026-12-15 named an app "where exactly one app's entry fits the session", which beside a
  silenced recording named the wrong one). The session names an app, "as Android recorded it", only where Android's
  record leaves one possible; where it leaves several, it says so and names them; where none, it names none; the inferred
  candidates stay beside each.
  - **At a recording's open** an app is named where its access began with it and no other app's runs.
  - **At a session's close** an app is ruled out where its last access ended more than a second before the session, and,
    of a recording, where it was not using the microphone at the open; one whose entry still runs is not ruled out, since
    it may have ended one recording of two. On Android 10 the access's end alone is used.
  - **From Android 12 the record holds a recording only while Android gives it sound** [lab: BH3's spike]: while Android
    silences it no app is asked for, and at its close the session's last stretch with sound stands for it. A session
    silenced throughout names no app and says so: "Android gave this recording silence, so its record cannot tell whose
    it was."
  - **No camera is named from the reading at its open,** since from Android 12 its use begins with its stream: hence the
    second reading.

  - **As built, stricter** (amended 2026-12-26: the rule above still named the wrong app in five kinds of case, shown on made-up phones by the
    design's audit; where the two differ, this one holds):
    - **at each opening, a camera's too, the record is read once, to name nobody.** An access it holds then that is over (of a recording: for
      more than a second), or that begins after the reading, is never this use's, whatever time it bears later: so nothing hangs on the clock
      having been right before;
    - **every answer is worked out a second after its reading,** by that reading and what the log has heard by then. Another recording, or another
      camera, is looked for up to that moment;
    - **an access names only if it was a use with a length,** began before the use's or the stretch's end and ended after its beginning. An
      app's own word that it used the sensor, for one moment, names nobody; without more the answer is "not settled";
    - at a recording's opening an app is named only where no other recording had sound since that app's own access began; at its end only where none
      had sound within the same stretch: else the page says that this app used the microphone then, and that another recording ran too. So each piece
      of a recorder is named as it opens: some hundredths of a second after its end the next one stands in its place in the record, and whether the
      reading comes before that is chance [lab: run 51979513584, "for a part" on 10, 12 and 14 and the app alone on the others]. From Android 12 one
      that began in silence is read as its sound first comes, for the same reason;
    - **on Android 10 a recording's app is named only once it is over, and only where the record has no other app's access that reaches into it,** or
      ended less than a second before it (added 2026-12-26). Android 10's list leaves out a recording that begins while another runs, until Android
      next gives that one sound or takes it away: its audio policy sends no configuration for it, and the list has only recordings with one [code:
      `AudioInputDescriptor.cpp`, `updateClientRecordingConfiguration`, and `RecordingActivityMonitor.java`, `isActiveConfiguration`, android10-release;
      lab: five recordings in each of two runs]. So the log cannot tell that a recording was alone, and the one it lacks may be the one with the sound,
      while the one it has is silent. The record has both. In that case the page has all of these apps, as those that used the microphone at about that
      time. Before this the page named the listed recording's app rightly, and said nothing of the other. From Android 11 the list had every
      recording, on Google's images and the A40 [lab]; why it does was not found in the code read;
    - **a camera's app** is one with an access that began no earlier than a second before the opening, a second after it or at its end, never one
      ruled in or out by whether it streams at the end;
    - from Android 12 a recording of the source `VOICE_DOWNLINK` is not settled, unread, since its app is in another record;
    - entries Android marks as untrusted are left out;
    - **an app of the phone's other users** (a work profile, a private space, a second copy) counts as possible and is never listed: the answer is
      then "not settled", in the same words as for every other cause;
    - a clock set by more than half a second while the use ran settles nothing, but for a name given at the opening;
    - of uses of less than ten seconds twenty a minute are read, each at its opening and its end; one whose opening was not read is read once it has
      lasted ten seconds, and that reading stands for the opening's; one of ten seconds or more always has a reading at its end.
    - **and, by the review of the build** (2026-12-27, on a second set of made-up phones that take each step in Android's own order [code:
      `AudioPolicyInterfaceImpl.cpp`, android14-release; lab: every kept run]):
      - a recording that begins takes the sound from another some milliseconds before Android's list has it, so where the app that the record shows began only
        as this one ended, another recording is looked for up to a second after that;
      - an access names only if it went on to the end of the stretch, by what the log is mostly behind the record (50 ms, a choice; 1 to 20 ms in most of the kept
        runs), and began that much before it: from Android 12 on an app that begins in silence has a moment's access as well, and its recording no sound by the
        list. The same at an opening whose access was over by the reading;
      - an access is over in the record up to 227 ms late [lab: BH3's spike], so beside a short stretch another recording is looked for as far back as the
        access that is shown began;
      - within a second after the log began, was cleared, or found the clock set, no opening names an app: what else ran just before is not known;
      - after the clock was set back, and until it reads again what it did, a use is "not settled" whose opening was not read, or beside whose opening an access
        seems just over, since that may be one of long ago;
      - an app stands among several only if it began to use the sensor by a second after the use's end: after a late reading, others make it "not settled";
      - on Android 10 a recording is "not settled" whose opening was not read while it ran, or had an app that the record lacks by its end: that one was removed
        from the phone, and its record with it;
      - of a use in pieces, one that began with the mode off counts as not settled, so that the others' app is told "for a part";
      - where other packages run under the app's own identity, the page names them beside it: Android books what names no app under the first of them.
  - **The answer never tells of a call** (added 2026-12-26). It is worked out twice, and an hour after the call only the second is held: without the
    recordings that began in the call or its margin, and by the stretches away from it. Where the readings do not allow that, it is "not settled". A
    name learned by a reading in a call goes with the call's hour.
    A recorder's pieces that a call touched and that had no sound, which is what a call makes of them from Android 12 on, say nothing against the
    app of its other pieces (the maintainer, 2026-12-26): the name stays. So for the microphone the sentence of one app speaks always, with a call
    or without, "of all of this use that had sound". That holds before the call's hour is over as after it, and for a piece that anything else
    silenced: the page does not name an app then that it did not name before, but for one whose only company was the call's own recording.

  The screen gives, on the user's own phone, how often the inferred first candidate was the app Android named: the
  cross-check of the sensor log against Android's record, counted over the sessions Advanced holds, never kept apart.
  How often the two agree is counted (since 2026-12-26) by whether the app was **in** the log's own list, which claims no order.
- **In Basic,** with no service running (Basic runs no long-running service: DESIGN §13.3, "Not in 0.2.2"), the audit's page of each
  app shows its last use of the microphone and the cameras from Android's record, "kept by Android, not by Datapavan", in
  the words below; Advanced's audit shows the same page. While Basic is open it also shows whether a recording or a
  camera is in use now (decision 1's callbacks answer at once), unnamed.
- **What that page may say** (amended 2026-12-22), since Android's record means less than it seems to [lab: BH3's spike]:
  - **The time** is the use's start from Android 11, and its end on Android 10. So: "Last use began 22 December, 14:05,
    and lasted at least 4 min, as Android recorded it" on Android 11 and later, and "Last use ended 22 December, 14:09,
    after at least 4 min, as Android recorded it" on Android 10.
  - **The duration** is that of the last stretch, since an app that leaves the screen while it records begins a new access,
    and from Android 12 so does one whose sound comes back: hence "at least". A negative one, and on Android 10 also 0, is
    not shown: "for a time Android did not record".
  - **The background** is said only where Android recorded it: "in the background, as Android recorded it". Otherwise the
    page says nothing of it, never "in the foreground", with one line on what it cannot see: "Android can count an app as
    on the screen for a while after you leave it."
  - **On Android 10, on the assistant's page alone:** "Android 10 also counts listening for its wake word here." From Android 11 on that is in a record of its
    own, and the page says (since the review of the build, 2026-12-27): "Listening for its wake word may not show here."
  - **The hour of a use for 24 hours, then its day alone** (amended 2026-12-26): "last use on 22 December, as Android recorded it." In Advanced on
    Android 10 and 11, where Android shows none of it, the day alone at any age: "Now" has the times its log saw. "In use now" never has a
    "since", which from Android 12 can be the end of a call to the second. The clipboard likewise: the time for 24 hours, then the day. And a use that ended
    within the 24 hours but began before them has the day of its end alone (2026-12-27): its beginning could be the end of a call of days before.
  - **For the phone's own call apps no time of the microphone or the cameras** (amended 2026-12-26), only why: their last use is the last call. These are the
    default phone app and the apps that take part in calls, of either only one that came with the phone, or a recorder could declare itself one and hide.
- **The clipboard, on each app's page** (amended 2026-12-19). The audit's page of each app, in both editions that hold
  the grant, also shows when Android last recorded that app reading the clipboard (on Android 10, asking for it) or
  being told that it changed: the time only, the newest of the entry's times, with no duration and no foreground or
  background, "kept by Android, not by Datapavan". It never shows, and Datapavan never reads, what the clipboard
  holds: Datapavan calls no clipboard method for this. The audit reads the clipboard's operation when the page is
  drawn, for the apps it shows; the network part never asks for it. The words follow what Android's record can mean
  on each version (the amendment's code; decision 8): on Android 11 to 17, "Last read of the clipboard, or notice that
  it changed, as Android recorded it"; on Android 10, where Android notes an ask before deciding it, "Last ask for the
  clipboard, or notice that it changed, as Android recorded it", with the line that Android 10 notes asks it refused
  too. (Amended again on 2026-12-19, at the privacy policy's review: "Last read the clipboard" alone promised more than
  the record holds, which also notes a change told to an allowed listener, mostly a keyboard's.) Where Android holds
  no entry, the page says that Android recorded none, never that the app never read it. From Android 11, on the page of
  the keyboard in use: "A keyboard is told of every copy, so this time changes each time you copy something." (amended
  2026-12-22).
- **The same grant serves ADR 0059's later step,** the watcher of the operations on Android 10 (DESIGN's BH8): one grant,
  one guide, one check that debugging is off again.

**What the build changes in this decision** (amended 2026-12-26):
- **never the calls' nor the wake word's operations,** which the text above allows from Android 12: nothing here uses them, and the calls' is a record
  of phone calls. The operations asked are three: the microphone's, the cameras' and, for an app's page alone, the clipboard's;
- an app's page asks for that app alone (`getOpsForPackage`), and only where a phone refuses that for every app, of which it keeps the one;
- **whether the permission is held is asked before each call and again after it,** since one taken back in between would give the caller's own entries;
- **a yes in the app after the grant.** The permission alone shows nothing: somebody else may have given it, and the page says so for as long as it is
  held. The yes comes after USB debugging is turned off again, or once the person leaves it on; it goes with the permission; and it can be taken back in the
  app, without a computer. Two words, in a file that both processes read, kept under the profile, since they say no more than the permission does, and
  deleted by every full wipe;
- **from Android 17 no app is told whether USB debugging or developer options are on:** both settings read 0 for every other app [code:
  `Settings.java` and `SettingsProvider.java`, android17-release]. There the guide says so and where to look, and a "1" is believed, a "0" never;
- the guide names Samsung's Auto Blocker too, which stops commands over the cable, and turns it on again at the end; and Xiaomi's second switch by the word
  "Security" in its name, since Google's page and Shizuku's guide do not agree on the rest;
- **Basic on Google Play** is held to its own list, which has no such permission, by the build, and its APK and bundle are refused with the calls.

**What Datapavan does not read with it,** and the screens say: Android's history, which the grant can open on Android 11
to 16 only to an app built to instrument itself, as neither edition is (the register's `appops-closed`; amended
2026-12-22); Android's watchers of other apps; who opened a camera at the moment of opening; what the clipboard holds. "Datapavan reads only each app's last use of the microphone
and cameras, and its last read of the clipboard, never what the clipboard holds." (The clipboard's part amended
2026-12-19.)

### 5. Under the profile for phones that may be searched

ADR 0047 decision 6 stands as it is.
- **The sensor log** lives in memory for the screen-on session, behind Advanced's lock, and is cleared with the live
  view at each screen-off and screen-on. A session still running at the clear shows again from then, as this session's,
  as an open flow does. Nothing goes to the history. The summary and the notice do not exist under the profile.
- **Sessions while the screen is off are not recorded at all** under the profile: the screen-on's clear would remove
  them before any view could show them, so holding them would only leave them in `:network`'s memory (DESIGN §8.2,
  A4 (c)) for no one's use. A session that began while the screen was on is kept to its end in that session's view, and
  one still running at the screen-on shows from then.
- **Datapavan keeps nothing of the screen-off window across the clear** (the maintainer's decision of 2026-12-13). In its
  place, on Android 12 and later, "Now" points to Android's own privacy dashboard (through `Settings.ACTION_PRIVACY_SETTINGS`, one tap from it [unverified per maker];
  the dashboard's own intent is a system API [code: `Intent.java`, android17-release]) and, with the grant, shows
  Android's own record of that window, read at each screen-on and kept by Android, never by Datapavan: no more than
  Android's own screens show to anyone who unlocks the phone.
- **The window it may show** is the one Android's own privacy screens show: the past 24 hours on Android 12 and later
  (measured on Google's images; makers not measured), and nothing on 10 and 11, where Android shows none. On 10 and 11,
  or without the grant, it shows none of it, and the profile's limits say so.
- Android's own record of that window, in Advanced, leaves out the phone's call apps and always says so, and may come with a later version than the rest
  (amended 2026-12-26).
- **Basic's last-use page** follows the same window under the profile: Basic has no lock, and an entry weeks old would
  hand a searcher what Android itself no longer shows.
- **The clipboard's record is not shown under the profile** (amended 2026-12-19). No screen of Android's shows a
  record of clipboard reads: from Android 12 a message appears for a few seconds after a read, and on 10 and 11
  nothing does (the amendment's code). So the window Android's own screens show is none, and under the profile each
  app's page shows no clipboard line, in both editions, on every version, and does not read the operation. The
  profile's limits say so (ADR 0047, decision 8).

### 6. What the view cannot see, said on the view

"What this view cannot see" (ADR 0046, decision 5) adds, in plain words: which app records is inferred, unless the
optional mode names it from Android's record; wake-word listening and the system's own recordings are not seen; on some
phones face unlock and the torch use a camera; a call is the phone's own call, told from Android's audio mode, which
only the phone's call stack can set to a call, and a call through an app shows as any other use, with its times and the
apps that may have recorded (amended 2026-12-21; decision 8's limits). And on the microphone's page (added 2026-12-23,
ADR 0061, decision 3a): "Datapavan cannot tell whether sound was sent. It sees how much an app sends, never what, and a
recording can be sent later."

### 7. How it is checked before it ships

- **BH2's spike,** recorded in `docs/spikes/`: a lab app of the project's records and opens a camera on command, in an
  activity, from a foreground service started while visible and from one started in the background, alone and two at
  once, with `VOICE_COMMUNICATION`, `MIC` and `CAMCORDER`, on the Android 10, 11, 12, 14, 15, 16 and 17 emulators and the
  A40, with the screen on and off, and with a call between the project's own ends. It passes when every scripted
  session is recorded within one second of its start and end, its silence right, the lab app among the candidates every
  time and first wherever it was the only one, and no call recorded as use while the screen was off without a call. It
  also measures decision 1's rule for what counts as a call, with the lab app setting the communication mode from the
  background and recording, with and without two-way traffic, against the project's own calls; it tries call screening; and it records what face unlock and the torch do on the
  A40.
- **BH3's spike,** after BH2's, whose lab app it uses, on the Android 10 to 17 emulators and the A40: with the grant,
  every app's entries on every version; without it, the exception on 10 and 11 and own entries only on 12 to 17, never
  shown as a result; the lab app's entry running during each of BH2's sessions and matching it within a second after;
  the share of sessions named exactly, per version; the grant kept across an update of the app and a restart; what
  Android's reset of unused apps' permissions and app hibernation do to the grant of an app opened rarely; and each
  version's hidden-API path. For the clipboard (amended 2026-12-19), on the same versions: the lab app's entry after a
  read in front; after a read refused in the background, an entry on 10 and none on 11 to 17; after only asking
  whether there is a clip, an entry on 10 and none on 11 to 17; after a change of the clip with the lab app's listener
  registered, in front and in the background; and the default keyboard's entry after a copy.
- **Tests:** the narrow read (one operation per call, never `null`, `checkSelfPermission` first) by a unit test and a
  lint rule; ADR 0046 decision 6 item 4 (nothing outside the app names an app) over the new line and the notice;
  ADR 0047 decision 11's scripted session with sensor sessions in it; the history's record of a session during a call
  holding no time and no candidate; a day's log file written with calls at different times, and without calls, holding
  the same rows, in the same order, of the same sizes, in the same batches, but for the one day record's values, so that
  neither the rows, their order nor their batches tell when a call was; the model-based test of ADR 0037 with sensor records among its writes.
  For the clipboard (amended 2026-12-19): the narrow read's test and lint rule allow its operation only from the
  audit's page, never from the network part; Datapavan's own code calls none of `ClipboardManager`'s read methods (a
  lint rule; its text fields read the clipboard only when the user pastes into them); and under the profile the page
  holds no clipboard line and makes no read of the operation, in ADR 0047 decision 11's scripted session.
- **Added on 2026-12-22, after BH3's spike.** The rule that names a session's app has these among its test cases, each part
  of it with a test that fails without it: a silenced session beside another app's; a silence that begins and one that
  ends within a session; an app's two recordings at once, alone and beside another app's short use; a camera opened while
  another app streams; a camera cut before its stream; and a use an app reports of itself. **The build refuses** an
  `<instrumentation>` in either edition's manifest, and in either edition's code the names of the calls that read the
  history or start an instrumentation (`getHistoricalOps`, `startInstrumentation`), in debug and release builds alike.
  **The history's test of calls** gains recordings that begin before a call and end after it, that begin in one and end
  after, that begin before and end in one, and that begin within seconds of its start or end: the file holds the same rows
  wherever in the day the call was, but for a session's own two times where both lie outside it.
- **Added on 2026-12-23, after the review of the sealed history.** The history's test of calls holds the files to be the same
  to the byte with the call at four times of the day, and the same but for the day's record with no call, one or three, and
  gains: a recorder in pieces, all day and until a call; a call beside which nothing else records; three calls on a phone that
  shows them as the Galaxy A56 does; a day the log ran a minute less than six hours of, from a start, a wipe and to a stop; an
  app that holds a mode all day; and a recording that never ends. ADR 0037's model has the day's record among its writes, and
  the emulators' run holds what was sealed to the log's own sessions, with a recording across a call, one in pieces, and one
  seconds before and after it. The same run notes which connections the phone app and Google Play services open around a call
  from an unknown number, taken and not taken, beside a quiet stretch as long: the app, the time and the number of them alone.
- **Added on 2026-12-25.** The history's test of calls gains a recording beside an accessibility service, an assistant and a
  keyboard, the same to the byte with the call at four times of the day. The day's record holds those three reasons and no other,
  whether the app was on screen, ran a service, had just left or was none of these: neither its writer nor its reader takes one
  that says an app was active. ADR 0037's model draws every reason. And the test of a recorder in pieces gains pieces whose audio
  sessions' numbers come back, as on Android 11's emulator, and a call's own recording of the same audio source that ends some
  seconds after the call: the recorder has its times whole, or none.

- **Added on 2026-12-26.** The rule as built is held on made-up phones, each hazard put in far more often than life has it (the clock set, the log's
  thread behind, a camera idle, Android's own recordings, an app of another user), on Android 10, 11 and 12 and later: no wrong app with any one
  of them. On 300 random days, a call with a recording of its own in each, every card has the answer of the same day without the call, or "not
  settled". The emulators' run holds the log's own dump to what the fixtures say they used, with a second fixture in a work profile, before any page
  of it is built. And a check in the place of a lint rule (`scripts/check-record.py`) holds the permission and the calls to one file, in the sources
  and in what is built.

### 8. Accepted limits

- **Calls are told from the audio mode** (amended 2026-12-21). `MODE_IN_COMMUNICATION` is set by voice and video apps,
  and any app with `MODIFY_AUDIO_SETTINGS`, a normal permission, can set it, visible or not, and on 17 keep it while it
  records [code: `AudioService.java` `setMode`, android12- and android17-release, read by this record's audit]; since
  the amendment it counts for nothing where the phone has no call, so a recorder that claims a call gains nothing. One that
  holds it over a phone's call, on Android 12 and later, puts its own times in the history out of reach until the mode is
  normal again, never its day, name among the candidates or minutes (decision 1's two ends, amended 2026-12-22). `MODE_IN_CALL` cannot be set so
  [code: as above; lab: BH2's spike, where the lab app asked for it and for call screening and got `MODE_NORMAL` on 10
  to 16 and the A40]. **What stays:** a call through an app keeps its times and candidates in the history, under the
  user's retention and behind Advanced's lock, and nothing of it under the profile (ADR 0047, decision 6): the history
  shows when the user talked through WhatsApp, IMO or the like, which the text of 2026-12-15 meant to avoid, and the
  maintainer accepted it; such a call with the screen off counts in the minutes while the screen was off and can raise
  the opt-in notice; a recording by any app during the phone's own call counts among that call's minutes in "Now" for an hour and in
  the day's record, and, since 2026-12-25, not outside the app; the phone's call is told from its mode, so a maker whose phone call
  reports none of the phone's call modes would have its calls kept with their times (none measured did); its bearer
  (Wi-Fi Calling or VoLTE) is not told apart, and a call over the circuit-switched network is not yet measured; before
  Android 12 its end is read only at each session's change. "Now" keeps every session's candidates live, and the grant
  names the app.
- **Inference on makers' phones.** Every rule above was read in AOSP or measured on Google's images; the A40 is the only
  maker's build in the lab. Face unlock, the torch, makers' assistants, launchers, split screen and pop-up views are
  untested beyond it.
- **Nothing while the tunnel is down,** while another VPN holds the slot, or before the first unlock, when usage events
  are empty and the candidates with them (ADR 0046, decision 1).
- **The grant's reach** (amended 2026-12-22). It reads every operation's last use for every app, whichever edition holds
  it, and on Android 11 to 16 it can open the history of them to an app that instruments itself; neither edition declares
  an instrumentation, and the build refuses one. Android starts only a declared one, signed as the app it targets [code:
  `ActivityManagerService.startInstrumentation`, android11-, android14- and android16-release, read on 2026-12-22], so a
  process that runs as Datapavan cannot take this path either. Datapavan asking for one
  operation per call narrows what Datapavan reads, not what a process that runs as Datapavan could read (DESIGN §8,
  A4 (b) and A14 below).
- **A future Android may close the grant,** or a maker may refuse it; the app then says that the mode is not available
  on this phone.
- **The record is silent where the recording is** (amended 2026-12-22). From Android 12 a silenced recording is not in
  Android's record but for its first moment, so the optional mode cannot name its app; the inferred candidates can. The
  rule was measured on Google's images alone: no maker's phone of Android 12 or later has run it.
- **An app can add names, not take its own away** (amended 2026-12-22). Android's audio server writes the access, not the
  app, and an app is ruled out only by an access that ended before the session's last sound. It can delay its name to
  the session's close, by reporting a use of its own when its recording opens. It can turn "this app" into "one of
  these": by making another app use the microphone or a camera at the same second, or with a second app of its own that
  reports a use all day; its own name stays in the list. It can record through another app (the assistant, a recorder it
  opens), and the record then names the app that recorded. It can choose cases with no name: a camera Android cuts before
  its stream, a recording given silence, and on Android 10 a recording that Android's own list leaves out while the
  assistant listens. On the audit's page a later use covers an earlier one. Whether an app on 16 and 17 can push its
  microphone use past the 2,000 accesses at which Android's answer stops (the Context) is to be tried or read before BH3
  is built.
- **What the record does not tell apart** (added 2026-12-26). It holds the apps of every user of the phone, which the log and the pages never name nor hint
  at. It has nothing of Android's own parts: from Android 11 of no app that shares the system's identity, on any version of a native camera client,
  such as some face unlock, though the log sees both. So "another recording ran too" may be of something that no record names. Beside one of these
  an app could still be named wrongly where the clock was set back to within a second of an old use of it; since the review of the build (2026-12-27) such an access
  counts no more, and on made-up phones none is.
- **The 2,000 accesses are settled** (2026-12-26, by reading [code: `AppOpsService.java`, `collectOps`, android16- and android17-release]): the count is
  compared before each operation is added, so a question for one operation always gets that operation whole.
- **Beside Android's record the log can date a call** (added 2026-12-26): for 24 hours an app's page, and from Android 12 Android's own dashboard, has the
  minute of a use whose edge the log has forgotten as a call's.
- **An app that stands alone in the history** (added 2026-12-26) and that is an accessibility service, the assistant or the keyboard is so said to have
  been active in a use that a call touched, which the three reasons alone do not say.
- **Whoever has the phone unlocked and a computer** (added 2026-12-26) can read the whole record, and more, without Datapavan. What the mode adds for them is
  that they need the computer once.
- **What a call takes from the history** (amended 2026-12-22 and 2026-12-23). A recorder that starts within a call and goes on
  for hours leaves its day, its candidates and its minutes in steps, not its times; "Now" has the times while it holds the
  session. So does a recording that begins within two minutes after a call, a call through WhatsApp among them, or within ten
  seconds of it or of its ring on either side. Both numbers, and the ring's two minutes, are choices and not measurements.
- **What a day of few hours loses** (amended 2026-12-23). A day the tunnel ran less than six hours of has no record: neither its
  count of calls, nor the apps of the recordings a call touched. Six hours is a choice and not a measurement: more would date a
  call less, and lose the days of everyone who turns the tunnel off once a day.
- **What still tells of a call** (amended 2026-12-23). A recorder that pauses for more than ten seconds between its pieces leaves
  a gap among their times where a call was, as long as the call and a pause. A call that nobody took is none here, so an app
  that records while the phone rings keeps its times. A day's record says that there was a call that day. And an app whose
  piece lies within another app's run of pieces and within a call has its name in "Now" alone. (Added 2026-12-25:) a recording that
  began in a call and ends more than ten seconds after it, beside a recorder of the same audio source whose pieces each have an
  audio session of their own, can end the recorder's times with its own [a trial on the JVM: one of 540 made-up calls].
- **What the line and the notice still tell of a call** (amended 2026-12-25). A recorder that a call ended for good stands in each line until
  the call and in none after it, so where Android's notification history is on, or another app keeps what it read, the call lies between
  two of these lines, and between two unlocks by the notice's number; no line for each unlock can avoid that. While a ring goes on it is not
  known whether a call comes of it: what began since is left out then, also where nobody took the call.
- **What leaving the calls out costs** (amended 2026-12-25). A recorder of calls, on a phone whose own call screen does not record, was the one
  thing that "12 min during calls" could mean there; now "Now" alone tells it, for an hour, with the pages' lists for a day and the day's record. On
  a phone whose call screen records, as the Galaxy A56's does, the old line did not tell the two apart.
- **A recording that had silence before a phone call and sound in it** (added 2026-12-26) is told as silent for the call's time too, outside the app and an
  hour later on its card, whose words leave a call open: any other word would tell how long the call was. "Now" has it as it was for the hour.
- **Whoever knows the phone's code can take the line away** (amended 2026-12-25): by unlocking the phone first. The page holds 24 hours all the same.
- **How often the notice comes is not measured** (added 2026-12-25). Five calls a day through a messenger with the screen off would bring it every
  day, always explained; whether Android calls the screen off in a call at the ear is not measured, nor what face unlock opens before the
  screen is on. The notices of a week on the A40 are counted before the release.
- **What the three reasons tell** (amended 2026-12-25). That an app had an accessibility service on, or was the assistant or the
  keyboard, on a day kept, also where it no longer is: such as that someone used a screen reader or a password manager then. A use
  with its times says so already, and so does the app's name in the day's list. The keyboard is a candidate only while the screen
  is on, so a list with the keyboard in it says that the screen was on as one of its uses began, as it did before. And where it is
  known from elsewhere when an app's service was turned on, a day's list tells on which side of that moment a use began that a call
  touched. None of it gives a time by itself.
- **A day's list of apps can date a call beside the connection log** (found 2026-12-25; so since 2026-12-23). An app in the list by
  none of the three reasons was on screen, had just left it or ran a service as one of the uses began that a call touched. If the
  connection log shows that app in use only once that day, it shows about when that use began, and with it the call: the list
  holds the app that was on screen before a call that the phone's own call screen records. The three reasons make it a little surer,
  since the phone's settings told them apart only for the apps set so today. The sensor log alone does not tell it.
- **The connection log tells more than the sensor log** (amended 2026-12-23). What the phone app and Google's services send as the
  phone calls or is called has its time there. Google's phone app asks about numbers outside the contacts [doc:
  support.google.com/phoneapp/answer/3459196, read for this amendment]. On Android 14's emulator Google Play services opened a
  connection within 1.3 s of the ring in seven of seven calls, taken or not; on 10, 11, 12, 15 and 16 nothing was seen [lab: the
  spike's record, run 51299149039]. The emulators have no account, so nothing seen there is no proof for a phone.
- **Two apps can be in one row** (amended 2026-12-23). Android names no app, so recordings of one source by two apps that both may
  have made either, within ten seconds of each other, can be one use; its row names both.
- **A crash can take the record's last half hour,** since Android writes it at most every 30 minutes; a clean restart keeps
  it [lab: BH3's spike; amended 2026-12-22].
- **The rarely opened Basic:** neither Android's reset of unused apps' permissions (11 to 16) nor hibernation (12 to 16)
  took the grant [lab: BH3's spike, Google's images, each forced by the shell; amended 2026-12-22]. Android 10's reset,
  which Google Play services brings, was not tried.
- **What a clipboard entry can mean** (amended 2026-12-19). Android keeps one time per app, replaced at each read, so
  the page shows the last read, never how often or what was read. On Android 11 to 17 an entry is also left when an
  app allowed to read was told that the clip changed, without reading it (the keyboard's clipboard features listen for
  that), and when a read was then refused because the phone was locked. On Android 10 an entry is left by every ask,
  refused or not, from the background too, by only asking whether there is a clip, and at each change of the clip for
  every app that listens: hence the words of decision 4. Apps that Android lets read without the focus (the keyboard,
  the content capture and augmented autofill services, from 14 a virtual device's owner) read as any other. Makers'
  changes to the clipboard service are not read.

## Amends

Each change below was made in the amended text on this record's acceptance, 2026-12-15.

1. **ADR 0014** (Basic's permissions) gains one item: "`GET_APP_OPS_STATS` (ADR 0060): a development permission that
   Android grants only over adb, so it does nothing until the user grants it with a computer; with it, the audit's page
   of each app shows that app's last use of the microphone and cameras from Android's own record. Not declared by Basic
   on Google Play." The Consequences' list for the privacy policy follows.
2. **ADR 0034** (Advanced's permissions): "The network part requests these permissions" gains item 7,
   `GET_APP_OPS_STATS`, with the text of item 1 above and Advanced's use (decision 4); the table by Android version gains
   its row ("development: granted only over adb, on every version"); the allowlist for the build check gains
   `android.permission.GET_APP_OPS_STATS`; the count of "five permissions" in its Consequences, already short of the
   six items it lists, and in the index's line for ADR 0034, follows the items as they then stand; the Consequences' line
   "Outside this ADR: 0.2.1's sensor log, and the advanced mode with `GET_APP_OPS_STATS` and `DUMP` ..." is replaced by
   "The sensor log and the optional mode: ADR 0060, which adds `GET_APP_OPS_STATS` and refuses `DUMP`." The line under
   `CAMERA` that speaks of "the sensor log of 0.2.1" reads "the sensor log (ADR 0060)".
3. **ADR 0045,** decision 2: Basic's check of Advanced "by its signing key and its permissions on the phone" counts
   `GET_APP_OPS_STATS` among Advanced's expected permissions, and states whether Advanced holds the grant (through
   `PackageManager.checkPermission`), as a fact. Decision 9: the allowlists of Basic and Advanced gain
   `GET_APP_OPS_STATS`, Basic on Play's does not; and the permissions every edition never requests, by name, gain `DUMP`
   (`ProfileInstallReceiver` stays guarded by it, which is not a request). The isolated parsers' processes hold none of
   the app's permissions, this one included. The Consequences' "The loss" adds: someone with Advanced alone and the
   grant has the widest read of the phone sitting in the app that parses network input.
4. **ADR 0046:**
   - Decision 3's table gains, in the summary's row, "and the minutes the microphone and cameras were in use while the
     screen was off, during calls apart (ADR 0060)", and in the flag notice's row "a count of new flags and of sensor
     sessions while the screen was off with no call up (ADR 0060)". The rule under the table is unchanged.
   - Decision 4's flag notice gains its second input as above; nothing else feeds it. Its words stay a count.
   - Decision 5's third bullet, "Whether an app read contacts, files, photos or messages on the phone is not visible to
     any app without root: Android's history of such access (AppOps) needs a permission that apps cannot hold", becomes:
     "Android's history of such access is closed to apps. With the optional mode, a permission granted once over USB,
     Datapavan reads only each app's last use of the microphone and cameras." The bullets of decision 6 above join the
     section.
   - "What this changes in ADR 0025" follows item 5 below.
5. **ADR 0025,** decision 1's list of what may show outside the app gains two items, and nothing else: "the minutes the
   microphone and the cameras were in use while the screen was off, with the minutes during calls given apart, in the
   summary notification (ADR 0060)"; and "a count of sensor sessions while the screen was off and no call was up, in the
   flag notice, once the user turned it on (ADR 0060)". Sensor use is not traffic; the list is the project's one list of
   what shows outside the app.
6. **ADR 0037** gains a second kind of record, the sensor session of decision 3, sealed under the same day keys with its
   own format version, written and read from one fixture both sides share, as decision 1 requires of flows; and the
   day record of sessions during calls, with no time and no candidate, held in memory through the day and written once
   the day is over, as decision 3 says, with its loss at a stop or a death of the process
   among decision 1's accepted limits. Expiry, the wipe and retention "none" cover them
   as they cover flows; decision 6's tests and the model-based test include them.
7. **ADR 0047:**
   - Decision 3's table gains two rows. "The sensor log (Advanced)": ordinary users, in "Now" and, with the retention,
     in the history as ADR 0060 decision 3 keeps it; with the profile, memory for this screen-on session only, cleared
     with the live view, sessions while the screen is off not recorded, nothing in the history. "Android's record of each app's last use (both editions, with the
     grant)": ordinary users, as Android keeps it; with the profile, only within the window Android's own privacy
     screens show (the past 24 hours on 12 and later, nothing on 10 and 11), read when shown and kept by Android.
   - Decision 3's "Now" row ("Shows only this screen-on session") gains: "and, with the optional mode on Android 12 and
     later, Android's own record of the microphone's and cameras' use within Android's own window (ADR 0060)".
   - Decision 6: unchanged.
   - Decision 8 gains one limit: "Datapavan does not show what used the microphone or a camera while the screen was
     off. On Android 12 and later Android's privacy dashboard does, and with the grant over USB "Now" shows Android's
     own record of it; on Android 10 and 11 nothing does."
8. **DESIGN §8.1** gains an asset row: "The sensor log: when the microphone and cameras were in use, the screen, the
   call state and the inferred candidates | Advanced | "Now" in memory; with the retention, sealed records under the day
   keys (ADR 0037), sessions during calls as counts only | Under the profile, memory for the screen-on session only".
   And a row for the grant itself: "Android's record of every app's last use of every operation, readable by whoever runs
   as an edition holding `GET_APP_OPS_STATS` | Both (not Basic on Play) | Android's own store, not Datapavan's |
   Datapavan reads one operation per call, the microphone's and cameras' only; the grant is the user's, given over USB".
   **§8.2's A2** limit adds: "Whoever gets Advanced's code also sees this screen-on session's sensor sessions with their
   candidates and, with the grant on Android 12 and later, Android's record of the past 24 hours; Basic, which has no
   lock, shows each app's last microphone and camera use to anyone who opens it, within the same window under the
   profile, which Android's own dashboard shows too." A row for the grant's session: "A computer used for the grant |
   For that one command it holds full adb over the phone, and the phone keeps its authorisation | The guide asks for a
   trusted computer and ends with revoking USB debugging authorisations, then checks that debugging and developer
   options are off | A computer the user does not control could act on the phone while debugging is on".
   **A4 (c)** limit adds: "outside the profile, the sensor sessions of this run and the day's counts of sessions during
   calls; under it, this screen-on session's sessions only".
   **§8.2's A4 (b)** limit adds: "with the grant, the code also reads every app's last access to every operation
   (location, contacts, SMS, the call log, the clipboard, the cameras)". **A14's** limit adds: "with the grant, a parser
   taken over in `:network` runs in a process that holds that read and the internet; the audit's parsers run isolated
   and hold neither".
9. **PRIVACY.md:** "What Datapavan keeps" gains, for Advanced, the sensor log (in memory; with the retention, its
   sessions as decision 3 keeps them, calls as counts only; under the profile, nothing); the table of permissions gains
   `GET_APP_OPS_STATS` (both editions from GitHub, F-Droid and Obtainium; granted only by the user over USB; what it lets
   any holder read, and the one Datapavan reads); and the line that the summary may carry the minutes of the microphone
   and cameras.
10. **DESIGN §13.3's BH3** quotes Xiaomi's switch as "USB debugging (Security settings)"; Shizuku's guide says
    "USB debugging (Security options)", and BH3 takes that, with Meizu's switch beside it.
11. **ROADMAP.md's** line "An optional advanced mode, granted once over USB, reads Android's own history of microphone
    and camera use and names the app exactly" becomes "... reads Android's own record of each app's last use of the
    microphone and cameras, and names the app where one fits": the history stays closed (the register's `appops-closed`).

The register's own words on what the `indicators` and `appops-closed` rows mean, where they say that no app can read
Android's record at all, are the research lane's to correct once
BH3's spike passes; DESIGN §13.3 already says what the grant opens.

## Against the field, and the verdict

| Reference | What it does |
|---|---|
| Android's indicator and privacy dashboard (12 and later) | Names the app; the past 24 hours [lab: the register's `indicators` rows] |
| iOS's App Privacy Report | A system record of the past seven days, sensors among it ([Apple](https://support.apple.com/en-us/102188), read 2026-11-14 for ADR 0046) |
| Access Dots (F-Droid, `com.aravi.dot`) | An accessibility service that logs each camera and microphone access with the app in front (from its store and press pages; its source not read) |
| App Manager and Shizuku-based tools | Read app operations with adb's rights or root (App Manager's changelog on granting `GET_APP_OPS_STATS` over adb, read 2026-12-13) |

**Verdict.** S-tier among installed apps: no accessibility service, the call, silence and screen context beside each
session, the candidates ranked and never one named as known, and, with one development permission granted once, the
app named from Android's own record in both editions, with nothing kept that Android does not keep. Below the system's
own in naming the app without the grant, and, under the profile, nothing of the screen-off window from Datapavan itself
(the maintainer's choice of 2026-12-13, which keeps ADR 0047's promise whole). The cross-check of the log against
Android's record on the user's own phone has no equal found. **No frontier research is needed for this record:** its
open questions are measurements (BH2 and BH3). Where the log meets traffic shapes (ADR 0061), the research lane's
question on telling one steady upload from another applies there, not here.

## Settled by the maintainer on 2026-12-15

With the acceptance («Yes, accept all»):
1. **The sentence taught against fake copies** (ADR 0045, decision 4) gains "Datapavan asks for a grant over USB only
   through its own guide, for one permission", since a fake copy could ask for more (amended there).
2. **The sensor and shape strings get a small comprehension check** with about five people before 0.2.2's release,
   with the full test of March 2027 staying (ADR 0046, decision 6, item 11); it replaces shipping them untested (the
   plan's decision 13). DESIGN §13.3's BH11 holds it.
3. **Lane 2:** a check of the log against real stalkerware or recording apps stays apart, on the analysis machine; 0.2.2
   does not wait for it.
4. **What stays for research:** the call rule of decision 1 is not robust against an app that fakes two-way traffic on
   purpose; telling such traffic from a call is the research lane's question on steady uploads (ADR 0061). (Since the
   amendment of 2026-12-21 the sensor log looks at no traffic for a call; the question stays ADR 0061's.)

## Amended by the maintainer on 2026-12-19: the clipboard

«بله، اضافه کن» ("yes, add it"), to the coordinator's proposal: with the grant of decision 4, each app's page also
shows when that app last read the clipboard, as Android recorded it: the time and the app only, never the clipboard's
contents, and Datapavan never reads the clipboard for this. With "Keep nothing on this phone" none of it is shown,
since Android's own screens show no record of clipboard reads (ADR 0047; decision 5). Datapavan Basic from Google
Play does not ask for the grant, as for the microphone and cameras. This amendment was drafted with AI help.

**What Android records.** Read for this amendment on android.googlesource.com at `refs/heads/androidNN-release` on
2026-12-19, tagged as in the Context; not run on a device.
- **Who notes it, and what it is.** `ClipboardService` notes `OP_READ_CLIPBOARD` (`"android:read_clipboard"`) for the
  app that calls it, in `clipboardAccessAllowed` [code: `services/core/java/com/android/server/clipboard/ClipboardService.java`,
  android10- to android17-release]. It is an app operation with no permission behind it: its default mode is
  `MODE_ALLOWED` and its permission `null` on every branch [code: `AppOpsManager.java`, the op's tables on 10 to 13 and
  its `AppOpInfo` on 14 to 17], so Android's permission screens and privacy dashboard never list it.
- **Who may read the clipboard at all.** From Android 10, the app whose window has the focus, the default keyboard, a
  system window with the focus, the content capture and augmented autofill services Android chose, and holders of
  `READ_CLIPBOARD_IN_BACKGROUND` (signature on 10; signature and role on 17 [code: the manifest]); from 14 also a
  virtual device's owner, for that device's own clipboard [code: `ClipboardService.java`, `clipboardAccessAllowed`,
  android10- to android17-release]. The app operation itself is not limited to the foreground: the focus rule is the
  clipboard service's.
- **When it is noted, on Android 10.** First, before the focus and keyboard checks: at every call of `getPrimaryClip`,
  `getPrimaryClipDescription`, `hasPrimaryClip` and `hasClipboardText`, and at each change of the clip for every app
  with a listener (`setPrimaryClipInternal`), whether or not Android then lets the app have the clip, and also while the
  phone is locked [code: `ClipboardService.java` android10-release]. An entry on 10 says that the app asked, not that
  it read.
- **When it is noted, on Android 11 to 17.** Last, only once the app passed the rule above (`shouldNoteOp`), and only
  for `getPrimaryClip`, the read of the contents, and for telling an allowed app's listener that the clip changed
  (`setPrimaryClipInternal` on 11, `sendClipChangedBroadcast` from 12); asking whether there is a clip, for its
  description, whether it holds text and, from 12, its source only checks the operation (`checkOp`) and notes nothing
  [code: `ClipboardService.java`, android11- to android17-release]. A read the focus rule refuses leaves no entry; an
  allowed read is noted before the lock is checked, so one then refused because the phone is locked still leaves an
  entry [code: the same, `getPrimaryClip`].
- **What the record holds.** A noted operation keeps the time of its last access for each state of the app and each
  kind of access, with no duration (`-1`), and is never running [code: `AppOpsService.java` android10-release,
  `Op.accessed`; `AttributedOp.java` android17-release, `accessed`]: one time, replaced at each note.
  `getPackagesForOps` returns it, to the holder of the grant, for every app that has an entry: the operation is not one
  whose reading Android restricts [code: `AppOpsManager.java`, `sOpRestrictRead` on 13, no `setRestrictRead` in its
  `AppOpInfo` on 14 to 17; `AppOpsService.java` android17-release, `opRestrictsRead`], and the cap of 2,000 attributed
  entries on 16 and 17 (the Context) applies to it as to any. Its string form is `@SystemApi` on every branch 10 to 17
  [code: `AppOpsManager.java`].
- **What Android shows of it.** On 10 and 11, nothing. From 12, an app's first read of each clip shows a short message,
  "APP pasted from your clipboard", unless the app is the default keyboard, the clip's own app, the content capture or
  augmented autofill service or, from 13, a holder of `SUPPRESS_CLIPBOARD_ACCESS_NOTIFICATION` (signature), or the
  user turned the messages off in Settings [code: `ClipboardService.java` `showAccessNotificationLocked`, android12- to
  android17-release; the string `pasted_from_clipboard`, `core/res/res/values/strings.xml` android17-release]. The
  message goes after a few seconds; no screen of Android's keeps a record of clipboard reads.

**What changes in this record,** made in its text above and marked "amended 2026-12-19": decision 4 (the narrow read
gains the clipboard's operation, for the audit's page only; the page's clipboard line and its words by version; what
the mode does not open); decision 5 (no clipboard line under the profile); decision 7 (BH3's spike and the tests);
decision 8 (what a clipboard entry can mean). Everything else stands.

**What it changes elsewhere,** made in those texts the same day:
1. **ADR 0014**'s item on `GET_APP_OPS_STATS`, and **ADR 0034**'s item 7 (the audit's page in Advanced), gain the
   clipboard's last read, the time only, never the contents, and none of it under the profile.
2. **ADR 0046** decision 5's bullet "Use on the device is not seen" reads "... Datapavan reads only each app's last use
   of the microphone and cameras, and its last read of the clipboard, never what it holds (ADR 0060)".
3. **ADR 0047:** decision 3's row on Android's record gains the clipboard: ordinary users, as Android keeps it, read
   when shown; with the profile, never shown, since Android's own screens show no record of it. Decision 8's limit on
   screen-off use of the microphone and cameras gains: "Nor does Datapavan show which app last read the clipboard,
   which Android records but shows on none of its screens."
4. **DESIGN** §8.1's row for the grant ("the microphone's and cameras' only" gains "and, on each app's page in the
   audit, the clipboard's"), §8.2's A2 limit (Basic shows each app's last clipboard read too, outside the profile only),
   and §13.3's BH3 row (the clipboard's line on the page, the spike's clipboard cases, the narrow read).
5. **PRIVACY.md:** the paragraph on Android's record and the permissions table's row gain the clipboard's last read,
   never its contents, and nothing of it with "Keep nothing on this phone"; its Updated line gains 2026-12-19.
6. **ROADMAP.md**'s line on the optional mode gains "and of each app's last read of the clipboard".

**Against the field.** App Manager and Shizuku-based tools show the same operation, with adb's rights or root (the
table above); Android itself shows only the message after a read, from 12. Datapavan shows the time from Android's own
record with one development permission, never reads the contents, says what an entry can mean on each version, and
shows none of it where Android shows none. S-tier for an installed app without root. **No frontier research is
needed:** what stays open is a measurement, in BH3's spike.

## Amended by the maintainer on 2026-12-21: what counts as a call

«راه یک (پیشنهاد)» ("option one (the recommended)"), to the coordinator's three choices after BH2's spike
([docs/spikes/2026-12-bh2-sensor-log.md](../spikes/2026-12-bh2-sensor-log.md)): only the phone's own calls get decision
3's reduced record, a count and minutes for the day with no time and no candidate, counted as a call from the moment
Android reports the phone's call mode until the mode is normal again; a session under an app's own communication mode
(WhatsApp, IMO and the like) keeps its times and candidates; no traffic test. And «البته روی گوشی من سیستم وایفای کالینگ
فعاله» ("Wi-Fi Calling is on on my phone, mind"), said of the Galaxy A56 the spike's real calls ran on. This amendment
was drafted with AI help.

**What BH2's spike measured** [lab: the spike's record, run on the emulators of Android 10 to 16, the A40 (Android 11)
and the maintainer's Galaxy A56 (Android 17), 2026-12-21]:
- The rule of 2026-12-15, with a test of steadiness set on the lab's synthetic call, took an upload over UDP whose every
  third datagram was answered, as a QUIC upload's are, for a call in every window on every emulator.
- On the A56, real calls: both carrier calls showed `MODE_IN_CALL` for their first second, then `MODE_IN_COMMUNICATION`
  to their end, with Samsung's in-call screen recording through the call, and their voice passed no VPN (most likely
  carried over Wi-Fi Calling, through Android's IWLAN tunnel, which Google's comment on issue 250529027 names among what
  is exempted from a VPN; the platform gaps' G9), so the rule read both as no call. WhatsApp's and IMO's connected calls
  met it but for one quiet IMO window of 0.7 KB; WhatsApp's unanswered ring met its packets and steadiness; no byte term
  from 256 B to 1.5 KB separated the real calls from the ring; and the rule took an unrelated app's traffic once.
- The lab app asked for `MODE_IN_CALL` and `MODE_CALL_SCREENING` and got `MODE_NORMAL` on 10 to 16 and the A40.
- The candidates were right in every real session: the call app first, Samsung's in-call screen for the carrier's.

**Why.** No traffic test separated the real calls from the ring and from the acknowledged upload, and each of its errors
cost what the log is for: an upload read as a call hid a recording's detail, a quiet window read as no call wrote a
call's times. An app cannot obtain the phone's call mode, so no recorder can pass as a phone call. And the candidates
were right in every real session, so what the history keeps of a call through an app is right; it stays behind
Advanced's lock, under the user's retention, and under the profile nothing of it is kept (ADR 0047, decision 6).

**What changes in this record,** made in its text above and marked "amended 2026-12-21": decision 1 (the call state's
reading; what counts as a call), decision 3 (a call through an app is a session with no call; the reduced record is for
the phone's own call), decision 6 (the view's words), decision 8 (the accepted limits), and the settled item 4.
Decision 7's spike stands as it was run; its record says what it measured. Everything else stands.

**What follows.**
- A call through an app is kept as any session with no call: in "Now", and with the retention in the history with its
  times, source, the screen and lock and its candidates, sealed under the day keys.
- With the screen off it counts in the summary's minutes while the screen was off, not among those during calls, and is
  an input of the opt-in notice: a messenger's call with the screen off can raise "1 event to look at". Whether Android
  reports the screen off when the proximity sensor darkens the display during a call is not measured. The maintainer,
  asked about this on 2026-12-22: «حساب شود» ("let it count"). Leaving such calls out would let any recorder hide its
  screen-off minutes by claiming a call.
- The sensor log reads no traffic: ADR 0061's per-second counts are not used for it; ADR 0061 is unchanged.

**Limits.** The phone's call bearer (Wi-Fi Calling or VoLTE) is not told apart, and a carrier call with Wi-Fi Calling
off, over VoLTE or the circuit-switched network, is not yet measured: BH2's next phone session runs one, to check that
the phone's call begins the same way. Only Samsung's phones were measured; a maker whose phone call reports none of the
phone's call modes would have its calls kept with their times. Before Android 12, with no listener of the mode, the
call's end is read at each session's change, so a session after a phone's call ended but before a normal mode was read
could be counted in it, or a call reported as `MODE_IN_COMMUNICATION` in its middle, as on the A56, could end early
there; the call state, which a listener read with no permission before Android 12 [unverified], is BH2's build's to try.

**What it changes elsewhere,** made the same day: ADR 0046 decision 5's bullet "Which app records is inferred" (the
call's words); DESIGN §13.3's BH2 row (what counts as a call); PRIVACY.md's paragraph on the sensor log (a call through
an app kept as other use, the phone's own calls as counts) and its Updated line, the site's seven translations to follow
by ADR 0030's process; the spike's record. ADRs 0025, 0037, 0046 (decisions 3 and 4) and 0047 say "during calls" by
this record's definition and stand as written.

**Against the field.** Android's privacy dashboard and indicator name the app that used the microphone, a messenger in
its call too, for 24 hours [lab: the register's `indicators` rows, for an app's use]; iOS's App Privacy Report keeps
apps' sensor access for seven days ([Apple](https://support.apple.com/en-us/102188), read 2026-11-14 for ADR 0046; its
treatment of calls not read). Datapavan now keeps a call through an app as they keep any use, and keeps the phone's own
calls as counts only, which neither does. S-tier for an installed app. **No frontier research is needed:** what stays
open is a measurement (a carrier call with Wi-Fi Calling off, other makers, and the call's end before Android 12).

## Amended by the maintainer on 2026-12-22: naming a session's app, the page's words, and Android's history

«بله، هر سه» ("yes, all three"), to the coordinator's three proposals after BH3's spike
([docs/spikes/2026-12-bh3-ops-record.md](../spikes/2026-12-bh3-ops-record.md)), each as recommended. This amendment was
drafted with AI help.

**1. A session's app is named only where the record rules out every other.** From Android 12 Android's record holds a
recording only while Android gives it sound. Where two apps record at once and one is silenced, only the other's entry
runs, and the rule of 2026-12-15 ("where exactly one app's entry fits the session") would have named it for the silenced
app's session. It did so on 12 to 16, in both of the spike's first runs: in 10 of 183 sessions at the open and in 20 a
second later. The rule also missed an app that ended one recording of two, and named another app's short use in its place.
The rule of decision 4 named no other app alone at any of eight moments, over the runs it was corrected on and then on 50
sessions of a run it had not seen (Android 11 and 16). The choices not taken: to name only at the close and never while two
sessions overlap, which leaves unnamed the case the log is for, a recorder beside the app in use; and to keep the rule as
it was. If a maker's phone shows a hole, the first of these is the floor.

**2. The page's words** say no more than the record holds: "began" or "ended" by the version, "at least" before the
duration, no impossible duration, and the background only where Android recorded it (decision 4).

**3. "Android's history stays closed" is true of what Datapavan does, not of what the grant allows.** The platform gaps
register's `appops-closed` rows, measured on 2026-11-29 and public in the repository, show that an app holding the grant that instruments itself reads
every app's history on Android 11 to 16. So the texts say it, Datapavan does not use it, and the build holds Datapavan to
it. The choices not taken: to use the history, which rests on an exception made for tests that Android 17 has closed, puts a
full history of every app one code fault away, and is the gap the register itself reports; and to leave the words as they
were until the register's own page is written.

**What changes in this record,** made in its text above and marked "amended 2026-12-22": the Context (what the record
holds of a silenced recording; what a holder of the grant can open), decision 4 (the accesses read apart; the rule; the
page's words; what Datapavan does not read), decision 7 (the rule's test cases; the build's refusal) and decision 8 (the
grant's reach; the record's silence; what an app can do against the rule; a crash; the reset and hibernation). Decision 7's
spike stands as it was run. Everything else stands.

**What it changes elsewhere,** made the same day: **ADR 0034** item 7 and **ADR 0046** decision 5 (what the grant can open,
and which app is named); **DESIGN** (the optional mode's bullet; §8.2's A4 (b) and A14; §13.3's BH3 row, "The platform's own
limits" and "Not in 0.2.2"); **PRIVACY.md** (when the record's time is a use's end; what an app built for it could read),
the site's seven translations to follow by ADR 0030's process; **ROADMAP.md**'s line on the optional mode; and the build's
checks in `android/app/build.gradle.kts`.

**What stays open.** The rule on a maker's phone of Android 12 or later, and the 2,000 accesses of decision 8.

**Against the field.** Naming a session from Android's record, and refusing to name it where that record is silent, with
the inferred candidates beside it, has no equal known to the project among installed apps; it was not searched for again
for this amendment. **No frontier research is needed:** what stays open is a measurement.

## Amended again on 2026-12-22: silence in the summary, and a recording that a call touches

«بله، هر دو» ("yes, both"), to the coordinator's two proposals before BH2's second unit, the second corrected after the
maintainer asked whether it was best in class. Drafted with AI help.

1. **The summary's minutes leave out the time Android gave a recording silence,** since nothing was heard. The attempt is not
   hidden: the session stays in "Now" and the history with its silence said, and still feeds the opt-in notice. Counting it
   was the other choice: it tells of an attempt outside the app too, and states more than was heard.
2. **No row of the history tells when a call was.** A session split at a call's start and end told it by the split. One whole
   session with its outer times, the first proposal, told it too wherever an edge lies inside the call: a call recorder
   starts with the call and stops seconds after it. So such a session keeps its day, its candidates and its minutes, and no
   time, and is written once the day is over (decision 3). No app sheds its name by starting within a call.

**What changes in this record,** in its text above: decision 3 (the history; the summary's line), decision 7 (the history's
test of calls), decision 8 (what a call takes from the history). **Elsewhere:** DESIGN §13.3's BH2 row, the same day; PRIVACY.md
and its translations with BH2's strings, before it ships.

**Against the field.** Android's dashboard and iOS's App Privacy Report keep the times of apps' use of the microphone; none
known to the project keeps a recording and hides when the call beside it was. Not searched again for this amendment. **No
frontier research is needed:** both are rules of writing. What stays open is a measurement: how makers' phones of Android
12 and later report silence, and a call's start and end.

**The same day, after the review of BH2's first unit: two ends of a call.** «بله، شکل تازه» ("yes, the new form"), to the
coordinator's proposal, made better twice after the maintainer's question whether it was best in class. The review showed that
a recorder which holds the communication mode through one phone call had everything it recorded after it, three hours in the
review's run, counted as "during a call": no screen-off minutes, no notice, and in the history no name. A first form, one early
end for everything, would have written the time of a call that changes its bearer in the middle, and left the recorder out of
the minutes on phones like the A56. With two ends an error costs little on each side: the history never tells when a call was
and never loses a recorder's name, and a false sign costs a notice too many. What stays: a recorder that opens a call-like
recording at the very moment the call's own ends stays out of the minutes and the notice, not out of the history; with the
grant (decision 4) Android's record names it. Not taken: `READ_PHONE_STATE`, which would tell the end exactly, at the price of a
phone permission in a privacy tool; and the rule as it was, with a limit beside it. **What changes:** decisions 1 and 8, and
decision 7's test of calls, which gains a recorder that holds the mode over a call, a call whose mode changes in its middle, and
a call-like recording opened at the call's end. The evidence is two calls on one Samsung phone: other makers' are to be measured.
No frontier research is needed.

## Amended by the maintainer on 2026-12-23: the history's one record a day, and what it promises

«بله، با تکمیل ها» ("yes, with the additions"), to the coordinator's proposal of six points after the one review of the sealed
history, and two additions found while trying to break them. Drafted with AI help.

**Why.** The review ran the history as built on 2026-12-22 against made-up phones. No single row told when a call was, but the rows
together did: a recorder that writes pieces of a minute left a gap of a quarter of an hour where the call was; the day's five minutes
of calls pointed at the one recording of that day that was longer; and a phone that shows its calls as the Galaxy A56 does left
a row for each call, with its length. And a recorder that never stops was in no row at all, as was any app a call touched on a day
the tunnel was stopped.

**What changes,** made in the text above and marked "amended 2026-12-23":
1. A day's record is written only for a day the log ran six hours or more of, at midnight and at a stop alike.
2. Recordings of one app that follow each other within ten seconds are one use.
3. The day's counts take only the uses that have no times of their own.
4. The uses without times are told together, for each most likely app, their minutes in steps and not their number, inside the
   day's one record, which is always as long. The proposal said "for each kind and set of candidates"; the sets differ from call
   to call, by the app that was on screen before each, so that a row for each call would have stayed: hence the most likely app.
5. What still ran as a day ended is in that day's record.
6. The choice of a retention of one day says that recordings during calls are not kept with it.
7. The promise is the sensor log's: it never tells when a call was, but for the gap below. The connection log can show what the
   phone app and Google's services send.
8. One measurement of that on the emulators, in BH2's run.

**What the user loses:** the times of a recording that begins within two minutes of a call; the day's record on days with less than
six hours' running; and the times of each piece of a recorder that writes many, which are one row now.

**What stays:** a recorder that pauses between its pieces still leaves a gap, and six hours is a choice (decision 8).

**Not taken:** a record for whole days alone, which loses the days of everyone who stops the tunnel once a day, to gain from six
hours to twenty-four; a row at a recording's start, which would keep the start of one that a call ends; and the connection log's
rows without their times near a call, which would hide traffic.

**What it changes elsewhere,** made the same day: ADR 0037, decision 7; PRIVACY.md, its translations to follow by ADR 0030's process.

**Against the field.** Android's privacy dashboard and iOS's App Privacy Report keep the times of apps' use of the microphone, and none
known to the project says what its record tells of the calls beside them; not searched again for this amendment. **No frontier
research is needed:** that traffic can show a call even when encrypted is long known (Wright and others, USENIX Security 2007; arXiv
2301.02487), and the rest are rules of writing. What stays open are measurements: the phone app's connections on a phone with an
account, and how a real recorder of calls writes its pieces.

## Amended on 2026-12-25: three reasons in the day's record

Made with the build of the sealed history, for the screen that shows a kept day. **The maintainer reads this amendment before it
is merged.** Drafted with AI help.

**Why.** The screen tells two groups of apps apart: those that were active as a use began, and those that can use a sensor at any
time, as an accessibility service, the assistant and the keyboard can. A use with its times keeps every reason. The day's record of
2026-12-23 kept none, so a kept day could only have put all its apps in one list, a stalker's accessibility service among them with
nothing to say what it is.

**What it tells:** of each app in the day's record, whether it was an accessibility service, the assistant or the keyboard at any of
the uses told together, or as the day ended for what still ran.

**What it does not tell:**
- when any of it was, or which of the other reasons an app is there for. That an app with none of the three was active as a use
  began follows from its being in the list, with the three reasons or without them, and beside the connection log it can date a call
  (decision 8);
- **that an app of the three was active too.** So a kept day's screen cannot say of such an app "it can use the microphone at any
  time" as if that were all: it has to say that the record does not tell whether the app was active then. Otherwise a recorder
  with an accessibility service would look more harmless in a kept day than it was;
- how an app was installed, or anything of an app that was not in the list before.

**What changes,** in the text above: decision 3 (the day's one record), decision 7 (the tests) and decision 8 (what the three reasons
tell). A day's record is as long as before, and its format keeps its number, since no release has written one. **Elsewhere,** the same
day: ADR 0037, decision 7; PRIVACY.md, its translations to follow by ADR 0030's process; DESIGN §13.3's row BH2, which now says of the
history what this record has promised since 2026-12-23.

**Not taken:** every reason, and that an app of the three was active too, either of which would date a call beside the connection log
more often than the list alone does; and none, as it was.

**What stays open,** for the maintainer: whether a day's list goes on naming every app that was active as a use began, as since
2026-12-23, or only the most likely one of each and those of the three reasons. The second takes away most of what the list can date,
and with it the names of apps that may have recorded.

**Against the field.** As the amendment of 2026-12-23 says; not searched again. No frontier research is needed: it is a rule of writing.

## Amended by the maintainer on 2026-12-25: what shows outside the app

«بله، شکل تازه» ("yes, the new form"), to the design of BH2's third unit as it stood after its audit and a second look the same evening. Drafted with AI help.

**Why.** The text of 2026-12-15 put the minutes during calls in a notification. A call of 12 minutes with the screen off, then the screen on
at 14:32: "12 min during calls", kept by Android with 14:32 where its notification history is on, also once the call was taken out of the
phone's own list. The log's promise is the opposite (decision 3). The first repair, the minutes without the calls', failed the audit: what is
missing from a sum is told by the use's own card beside it, whose times a call leaves whole. So the line holds only what "Now" still shows
an hour later. And a window that a call touched over an hour ago went whole as the screen came on: a phone called at 23:00 had no line for
a recorder that ran from 02:00 to 03:00.

**What changes,** in the text above and marked "2026-12-25": decision 1 (what the early end is for), decision 3 (what shows outside the app, and
"Now"'s time with the screen off) and decision 8 (what stays, and what it costs). In the building three points came out sharper than the design
had them, each held by a test: the step at which a use that a call touched counts, the call's time as what ran before it rather than as sound,
and the ten seconds before the unlock. **Elsewhere,** the same day: ADR 0046, decisions 2 (a), 3, 4 and its checks; ADR 0025, decision 1; DESIGN
§13.3; VPN.md; PRIVACY.md, its translations to follow by ADR 0030's process.

**How it is checked.** On 300 random days a day with a call in it is told as the same day without it: the cards, the line, the number and when each
comes. The line is held to a plain reading of a hundred others, and the number to a reader who has all of it. The emulators' run has a stage that
reads both notifications after three recordings around a call: through it and just over a step, cut by it, and begun in it.

**Not taken:** one sum with the calls in it, since on a phone whose call screen records it tells a call's length beside its time; a line of the last
24 hours, which nobody could unlock away, but in which any messenger's call would stand every day, and a line that is always there is not read;
and the line on wherever the summary is, since that question never spoke of it.

**Against the field,** three searches on 2026-12-25, results alone: Android's green dot and Privacy dashboard, Apple's orange dot and App Privacy
Report name the app, to whoever looks at the moment or opens the page; nothing was found that tells afterwards of a use while the screen was off.
**No frontier research is needed:** these are rules of counting. What stays open are measurements: a carrier's call with a headset change and on other
makers' phones, face unlock, and how often the notice comes in a week.

## Amended by the maintainer on 2026-12-26: Android's record as built

«بله، هر پنج» ("yes, all five"), to the coordinator's five questions after the audit of the design of BH3's build. Drafted with AI help.

**Why.** The rule accepted on 2026-12-22 still named the wrong app on made-up phones: from Android 12 a camera's entry follows its stream, so that one
held open and idle at its end was ruled out and another app's named in its place; the clock set back before a use gave an old access a time of now;
the record knew an app that the log had not heard of yet; and an app's word for one moment was taken for its recording. The audit found more: a page
that gives back the minute of a call which the log forgets after an hour; and an answer that tells, by being another than without the call, that one lay in the use.

**What changes,** in the text above and marked "2026-12-26":
1. the stricter rule, which names fewer uses (decision 4);
2. the calls' and the wake word's records are never read, and no time stands for the phone's call apps (decisions 4 and 5);
3. a yes in the app after the grant, once debugging is off again, and a way to stop without a computer (decision 4);
4. **both together or neither:** where Android names one app of what a phone call touched, that app stands alone in place of all that were active; and
   in return an app's page gives the hour of a last use for 24 hours only and then its day (decisions 3 and 4);
5. Android 17, which this record's tools do not run on GitHub, is to be tried once on an emulator of the project's own (decision 7). *Tried on 2026-12-29,*
   on Google's Play image of it (`lab/sensor-log/run.sh --record`): 55 uses, every rule of `check_record.py` held, and no use was told as an app's that did
   not make it. Two of the 52 cases' second cameras were refused by the emulator, so what they ask was not asked. That image tells an app that USB debugging
   is on; whether Android 17 hides it hangs on a flag of its build, and the app believes an "on" and no "off".

**Not taken:** naming at the end only and never while two uses overlap, which leaves unnamed what the log is for, a recorder beside the app in use, and stays
the floor if a maker's phone shows a hole (Android 10 showed one the same night, in its own list of recordings, and has that floor: decision 4); the names out of the history and out of "Now" after a call's hour, which keeps every app that was active there,
and the one that matters unknown; and the page's hour at any age, which dates calls.

**What it changes elsewhere,** the same day: PRIVACY.md, its translations to follow by ADR 0030's process; DESIGN's rows on BH3 and ADR 0045's sentence on the
grant, with the pages.

**What stays open** are measurements: on a phone with Android 17, and on a maker's phone of Android 12 or later. On the lab's Galaxy A40 (Android 11, 2026-12-28)
none of 29 uses was told as another app's; two cameras at once cannot run there. The rule ran with the product's own log on Android 10 to 16
that night (run 51979513584, and 51975013424 on 10 alone): each recording's name was its own app's, by the recording's own number; on 10 three cards of
each run stood for one app alone while another recorded unlisted. Those eight runs' events are kept and played again through the log in the unit tests,
each with five delays of the reading (`KeptRunsTest`); Android's record is in no file of a run, so the test makes it from the fixtures' own lines.

## Amended by the maintainer on 2026-12-27: where "In use now." stands

«بله، هر پنج» ("yes, all five"), the second of the coordinator's five proposals of that day.
- **In "Now"** the section on the microphone and the cameras stands straight after the line on names, which comes first because
  nothing connects without them. Until then it stood below the times without the VPN, up to five of them, so that on a phone
  which had lost its VPN a few times a microphone in use was not on the first screen. The pause of the updates stands between
  the section and what follows of the apps' traffic (ADR 0061, decision 3a).
- **On the pages "Microphone" and "Cameras"** the same line stands right under the safety words, above every button: that
  something is in use now, and nobody named. Not on the page of one app, where it would read as that app's, nor on a day kept.

## Consequences

- **Advanced and Basic gain one permission each** (not Basic on Play), which does nothing until the user grants it over
  USB; the build's allowlists, Basic's check of Advanced and the release rehearsal's lists follow.
- **The widest read of the phone can sit in Advanced,** for users who grant it there: bounded by what Advanced already
  holds (usage access and every app's traffic), not removed. The advice of ADR 0045 decision 2, Basic alone or Basic
  beside Advanced for people at risk, now also means: grant the mode to Basic only, if at all; the guide says so.
- **A new kind of sealed record** in the log, and a new asset in the threat model.
- **More strings, care and safety texts under gate 4,** in eight languages, unmet in each language without a native
  reader, and the release notes say so.
- **More lab work:** two spikes, each first, so that a failed spike leaves 0.2.2 without holding the rest.
- **Device tests stay on Samsung phones and the emulators** until phones of other makers are in the lab (the
  maintainer's decision of 2026-12-13, no purchase); the release notes say so.

## Sources

Read on 2026-12-13 for 0.2.2's plan and its audit, on android.googlesource.com at `refs/heads/androidNN-release`:
`frameworks/base` `core/res/AndroidManifest.xml` (10 to 17), `services/core/java/com/android/server/appop/AppOpsService.java`
(10 to 17), `core/java/android/app/AppOpsManager.java` (10, 12, 17),
`services/core/java/com/android/server/audio/RecordingActivityMonitor.java` (10, 17) and `AudioService.java` (17),
`media/java/android/media/AudioRecordingConfiguration.java` (17), `services/core/java/com/android/server/connectivity/Vpn.java`
(10, 17), `PermissionManagerService.java` (10), `PermissionManagerServiceImpl.java` (14 to 16), `PermissionService.kt`
and `AppIdPermissionPolicy.kt` (15 to 17), `core/java/android/content/Intent.java` (17), the hidden-API list generators
(`frameworks/base/tools/hiddenapi` 10 and 11, `build/soong/scripts/hiddenapi` 12 to 17); `frameworks/av`
`media/utils/ServiceUtilities.cpp` (10, 11, 12, 17) and `services/camera/libcameraservice/CameraService.cpp` (10, 17).
Android's developer pages "Behavior changes: all apps" (Android 9), "Sharing audio input", "Restrictions on starting a
foreground service from the background", and the `AudioManager`, `AppOpsManager` and
`NotificationListenerService` references. Shizuku's setup guide. Read on 2026-12-19 for the amendment of that day, at
the same refs: `services/core/java/com/android/server/clipboard/ClipboardService.java` (10 to 17),
`core/java/android/app/AppOpsManager.java` (10 to 17), `services/core/java/com/android/server/appop/AppOpsService.java`
(10, 17) and `AttributedOp.java` (17), `core/res/AndroidManifest.xml` (10, 17), and `core/res/res/values*/strings.xml`
(17) for the message's words in the site's eight languages. The platform gaps register
([docs/platform-gaps/README.md](../platform-gaps/README.md)), rows `appops-closed` and `indicators`. For the amendment of
2026-12-21: BH2's spike record ([docs/spikes/2026-12-bh2-sensor-log.md](../spikes/2026-12-bh2-sensor-log.md)), and Google's
issue tracker, 250529027, as the platform gaps' G9 cites it
([docs/platform-gaps/M4-PREREGISTRATION.md](../platform-gaps/M4-PREREGISTRATION.md)). For the amendment of 2026-12-25 on what shows
outside the app: Gallardo and others, "Detecting iPhone Security Compromise in Simulated Stalking Scenarios", SOUPS 2022 (18
interviews in the US with made-up cases, on iPhones, no victims).
