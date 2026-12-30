# Is an app on screen at the moment it opens a connection? (the milestone Guard, spike G0)

- Date: 2026-12-30. Ran on the project's Galaxy A40 (Android 11); the emulators of Android 10, 12, 14, 15 and 17 are still to come.
- The code: [lab/app-state](../../lab/app-state), two apps of this project's own; the record: [a40-android-11.txt](2026-12-guard-app-state/a40-android-11.txt).

## The question

"Internet only while you use it" ([ADR 0067](../decisions/0067-internet-per-app.md)) needs an answer when the app opens a connection, before anything leaves. The network part reads
Android's usage events at most every 5 seconds and only up to 2 seconds before now (ADR 0046), which is right for placing bytes afterwards and useless for this: an app just opened would be refused. RethinkDNS answers it with
an accessibility service, a permission that lets an app read every screen, and that Datapavan's own audit warns about.

## What an app with usage access can ask

1. **The usage events, read up to now** (`UsageStatsManager.queryEvents`): the public way.
2. **The importance of a UID** (`ActivityManager.getUidImportance`), and being told as it changes (`addOnUidImportanceListener`): system APIs that ask for the same usage access
   [code: `ActivityManagerService.getUidProcessState` and `registerUidObserver`, android-10.0.0_r47, android-12.0.0_r1, android-16.0.0_r1, main] and that Android's lists leave open to an app's reflection
   [code: `build/soong/scripts/hiddenapi/generate_hiddenapi_lists.py`, android-16.0.0_r1].

## What the A40 said

Times in milliseconds from the first line of the asked app's own code in that step.

| Step | The usage event could be read | The importance said it | |
|---|---|---|---|
| Opened with no process of its own | 4 (15 after Android's own time of it) | -10 | before the app's screen was created (25) |
| Opened again from the background | 59 (28 late) | 52 | the app's `onStart` ran first: a connection opened there is up to some 60 ms ahead of the answer |
| Left with Home | 15 (paused), 475 (stopped) | 469 | |
| Under another app's translucent screen | paused, not stopped | still on screen | |
| Left with a foreground service running | a service's event, 10 late | 125, "foreground service" | |
| Picture in picture | paused, not stopped | still on screen | |
| **Its service bound by the app on screen, no screen of its own** | nothing, rightly | **on screen, wrongly** | what a launcher does for a widget's list |
| Woken by a broadcast | nothing | cached or a service | |
| The screen turned off over it | stopped, 10 late | 325 | |

- Every event came into Android's record 3 to 121 ms after its moment, on one run of some 70 seconds.
- One question of the importance took 0.8 ms (median of 16,791), 6 ms at the 99th percentile, 106 ms at the most.

## What follows

- **The public way is enough,** read up to now and not to 2 seconds before: no accessibility service, no reflection. It is also the more exact: the importance calls an app on screen that is only bound by one.
- **An answer "not on screen" is not final at once:** an app opened again can be some 60 ms ahead of its own event. So a connection that would be refused is held and the events are read again, for some
  300 ms, before it is refused. The bound is set from the emulators' runs, a slow phone's among them.
- An answer "on screen" holds for as long as ADR 0046 calls an app in use after the user left it (30 seconds), so an app in use is asked about at most twice a minute.
