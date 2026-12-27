# Spike: is an app told, on Android 10, that another app's special access changed? (BH8, December 2026)

On Android 10 the audit cannot read which apps may display over other apps, see usage access, install unknown apps or start a
VPN ([ADR 0059](../decisions/0059-special-access-android-10-cannot-read.md)). That record left one step for later: a watcher of
the ops, `AppOpsManager.startWatchingMode`, which tells which op of which package changed and never its mode. DESIGN §13.3's BH8
asks for its spike before anything is built.

**Status: done on the emulators. Run 52090632194 at e775bc07 passed on Android 10, the question, and on Android 11, the control:
38 cases on each.** An app with no permission and no service was told of every change made while its process lived, once each,
with the package's name, and of nothing that did not change. It was told nothing of what changed while it had no process, over a
restart, or by an uninstall and a new install, neither then nor later. It never learned what the access became. Open: a real
phone, and what is under "Not measured".

| Run | Code | Android 10 | Android 11 (control) |
|---|---|---|---|
| 52087220282 | 34172bc8 | red: ended after 16 of 38 cases | red: the same |
| 52090632194 | e775bc07 | **passes** | **passes** |

The first run ended early by a fault of its script: the list of the cases was on the loop's input, and the first case that
tapped the screen read the rest of it away. On Android 10 the 16 cases it had run said the same as the second run's; on Android 11
the last of them, a switch in Settings, was not found on the screen.

## The questions

1. Does `startWatchingMode` tell an app that holds no permission that one of the four ops changed for another package? Does it
   name the package?
2. Which changes does it tell: over adb, in Settings, by Android's VPN question, by a reset, an update, an uninstall, an install?
3. What becomes of a change made while the app has no process, or before a restart's end?
4. What can be said truthfully from a callback, and from none?
5. What does it cost, and what is left of it for an app with no service, as Datapavan Basic is?

## What was known

A first look on 2026-12-10 (`lab/opwatch-probe`, a local Android 10 emulator) saw the callbacks come. Its app held permissions and
a foreground service, which Basic has not, and its results were read by eye. AOSP's code at android-10.0.0_r47 was read twice, by
two readers, for what this spike expects:

- `AppOpsService.setMode` sends the callbacks only where the mode is another than the one before, and does not send the mode;
- `packageRemoved` and `uidRemoved` drop an app's ops and send nothing;
- a watcher lives in memory and goes with its process;
- where an app whose "install unknown apps" was never set opens an APK, the package installer itself sets that op from its default
  to refused, before it asks anyone anything (`PackageInstallerActivity.handleUnknownSources`).

## Method

**The apps**, all the lab's own, built with the SDK's tools alone. The watcher (`lab/ops-watch/app`) asks for no permission, which
its build checks, targets API 37 as Datapavan does, has no service, and registers for the four ops as its process starts. The other
app is `lab/opwatch-probe`'s peer, which asks for each access. A third, from `lab/install-sources`, opens an APK.

**The run** (`lab/ops-watch/run.sh`) brings each change about on an emulator: `appops set`, taps in Android's own Settings and
dialogs, adb's installs, the watcher's process ended with `am kill`, a restart through Android's power service. Before each case
the watcher is sent to the background. **Each case has a witness beside the watcher:** the shell's reading of every op of the
three apps before and after (`appops get`). So a silence counts only where something did change.

**The control.** On Android 11 the audit reads the ops, so there the app registers nothing: it reads each op after each case, and
its reads must be the shell's. They were, in all 38 cases. So the refusals on Android 10 are Android's, not a fault of the lab's app.

**The check** (`lab/ops-watch/check.py`) judges twelve expectations on Android 10 and four on Android 11. Its self-test breaks each
at least once and fails if one is left unbroken. It says of each in how many of its cases it was asked. The run script is tried on
made-up devices (`test-run.sh`) before an emulator starts.

## Results

Run 52090632194: Google's images, Android 10 `QSR1.211112.011` and Android 11 `RSR1.240422.006`, each pinned.

### Told: 27 cases, 31 callbacks

| What was done | The access, by the shell | Told |
|---|---|---|
| Each of the four set over adb, and set back | default or ignore, to allow, and back | once each time |
| Display over other apps set for the app's UID, and set back | default to allow, and back | once each time |
| Each of three switches in Settings turned on | default to allow | once |
| The same turned off | allow to deny; usage access: allow to ignore | once |
| Android's VPN question answered OK | ignore to allow | once |
| The VPN app forgotten in Settings | allow to ignore | once |
| **An app opens an APK; Android's installer says it is not allowed; nobody answers** | **default to deny** | **once** |
| Reset app preferences | five ops of three apps, to default | once each, all within 2 ms |
| The watcher's own usage access allowed, twice in the run | default to allow | once, and it could read it |

The other five are the change around Android's page, below, and the change made after each silence to show the watcher at work.

In all of them the watcher was in the background with no service (Android's score of its process was 700). Every callback carried
the op and the package, and no more. The read that followed was refused each time for another app (`SecurityException`).

### Rightly silent: 7 cases

The same mode set again, for each of the four; an update of the app, which kept its access; Android's page opened from the watcher
and left as it was; a minute in which nothing was done. Each of these silences stood between two callbacks to the same process, so
the watcher was at work.

### Missed: 4 cases

| What was done | The access, by the shell | Told, then or later |
|---|---|---|
| The app uninstalled | allow, then gone | nothing |
| The app installed again | at its default | nothing |
| The watcher's process ended, a change made, the watcher opened again | default to allow | nothing |
| The phone restarted, a change made after it, then the watcher opened | default to allow | nothing |

After each of them the next change was told. After the restart the watcher's process was not there until it was opened.

Two things show what the watcher missed. The app's first install time changed with the new install and not with the update. And
a new process found in its own storage that there had been one before it. A boot's start worked out from the clock differed by up to 6 ms
between readings within one boot, so it cannot be compared for equality.

### Around Android's page

The watcher opened Android's usage access page for the other app and stayed behind it. The switch was turned on, and the callback
came 2.2 s before the watcher was in front again, in the same process. Where nothing was touched, nothing came.

### What it costs

Registering took 30 to 629 microseconds an op. In the quiet minute the whole process used one clock tick (a hundredth of a second) and
held 26 MB. That is the process of an app with an empty screen; how much of it the watcher is was not measured. No callback named an
app that is not the lab's.

## Verdict

1. **Yes, with the package's name and no permission,** on Google's Android 10, while the process lives.
2. **A callback says that something changed, not that something was allowed.** A switch turned off, a reset, and an app that only
   asked to install something all come the same way. In the last case the switch in Settings is off before and after.
3. **Silence says nothing by itself.** It covers only the time a watcher was registered in a process that lived, and never an
   uninstall and a new install.
4. **It is no reading of the access.** ADR 0059's sentences stand: what Android 10 does not show stays "cannot be read on this phone".
5. **With no service, what is left is the time around Android's page:** the user opens it from Datapavan, and Datapavan can say on
   their return that Android noted a change, or that it heard of none if its process lived throughout. A watch over days needs a
   process that lives, which Advanced's network part has while it runs and Basic has not.

## Not measured

- A phone. Whether a maker's Settings changes these ops the same way is not known. An app's own access, once changed, shows whether that
  phone sends callbacks at all: a callback that came is its own proof, and only a silence needs that one.
- How long a phone keeps the process of an app the user left. Here it was opened again after every case, and the longest it was left alone
  was the quiet minute.
- The battery, over a day.
- Doze, and a process that Android holds back.
- Other users of the phone and work profiles: not tested.
- Whether an access set seconds before a restart lasts: the run waited half a minute.
