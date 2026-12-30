# Is an app on screen at the moment it opens a connection? (the milestone Guard, spike G0)

- Date: 2026-12-30. The project's Galaxy A40 (Android 11), one run; the emulators of Android 10 to 16, three runs each on one boot (GitHub run 52694199484, trial branch `guard-state`). Android 17 is still to come.
- The code: [lab/app-state](../../lab/app-state), two apps of this project's own; the records: [2026-12-guard-app-state](2026-12-guard-app-state), read together by `lab/app-state/read.py`.

## The question

"Internet only while you use it" ([ADR 0067](../decisions/0067-internet-per-app.md)) needs an answer when the app opens a connection, before anything leaves. The network part reads
Android's usage events at most every 5 seconds and only up to 2 seconds before now (ADR 0046), which is right for placing bytes afterwards and useless for this: an app just opened would be refused. RethinkDNS answers it with
an accessibility service, a permission that lets an app read every screen, and that Datapavan's own audit warns about.

## What an app with usage access can ask

1. **The usage events, read up to now** (`UsageStatsManager.queryEvents`): the public way.
2. **The importance of a UID** (`ActivityManager.getUidImportance`), and being told as it changes (`addOnUidImportanceListener`): system APIs that ask for the same usage access
   [code: `ActivityManagerService.getUidProcessState` and `registerUidObserver`, android-10.0.0_r47, android-12.0.0_r1, android-16.0.0_r1, main] and that Android's lists leave open to an app's reflection
   [code: `build/soong/scripts/hiddenapi/generate_hiddenapi_lists.py`, android-16.0.0_r1].

## What was measured

How long after the asked app's own first line of code in a step its being on screen could be known (131 and 132 times it came on screen: opened anew, opened again, back from its service, in a small window, before and after the screen was off).
A minus sign: known before.

| | Median | 9 in 10 within | The latest |
|---|---|---|---|
| The usage event could be read | 3 ms | 31 ms | 138, 343, 390, 565 and 2,008 ms |
| The importance said "on screen" | -8 ms | 9 ms | 31, 35, 37, 51 and 108 ms |

- **On a busy phone the events come late.** On Android 13's emulator just after its start, one came into Android's record 13.5 s after its moment and another 10 s; in that first opening the app had long left the screen before its event could be
  read (so it is not in the table). The importance said it at once there too.
- **The importance is wrong in one case:** an app with no screen whose service the app on screen has bound, as a launcher does for a widget's list, is "on screen" by it on Android 11 to 15 and not on 10 and 16. The events rightly say nothing.
- A translucent screen of another app over it, and picture in picture, leave the app on screen by both. Left with a foreground service, it is 125 by the importance, and its service's event came 10 to 20 ms late on the A40.
- One question of the importance took 0.14 to 0.8 ms at the median, 6 to 47 ms at the 99th percentile. What `queryEvents` costs was not timed: it is to be, before the build of unit 3.

## What follows

- **Neither alone is enough; together they are,** with no accessibility service. The events decide. While the importance says "on screen" and the events do not yet, the connection waits, for at most three seconds; where neither says it, it is refused
  after 150 ms. A phone whose importance cannot be asked holds for 600 ms.
- An app that is only bound by the one on screen waits three seconds and is refused, which is right, if slow.
- An answer "on screen" holds for as long as ADR 0046 calls an app in use after the user left it (30 seconds), so an app in use is asked about at most twice a minute.
