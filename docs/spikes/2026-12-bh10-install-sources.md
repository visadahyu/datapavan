# What Android records of an install (BH10, December 2026)

[ADR 0050](../decisions/0050-operators-and-sim-cards.md), decision 1, has the audit say which apps the phone's own
software installed, in place of "Not from a known app store". Its rule reads what Android records of an install, and
ships only once the lab has measured what that is: decision 5's item 1. DESIGN §13.3's BH10 takes the rows for a store,
the phone's package installer and adb first, on the emulators and the A40, and fixes the rule against them only.

**Status: the run is written and not yet run.** The rows of the package installer and of adb were in the platform gaps'
register already (below). The rows for a store, for Android 13, for an update and for the dates come from
`.github/workflows/install-sources.yml`. The rows for a maker's or an operator's agent, with a lab SIM, and after a
factory reset, wait for both.

## The questions

1. After an install by a store, through the package installer and over adb, which package does Android name as the
   installer of record, which as the one that ran the install (the initiating package, Android 11 and later), and what
   else does it keep: the package source (Android 13 and later), the reason, the first install's and the last update's
   times?
2. Which of these can be changed or lost afterwards: a new installer of record, the installer uninstalled, an update by
   another installer?
3. What does ADR 0050's rule, as its words stand, say of each?

## What the register held already

The platform gaps' `adb-trace` rows of 2026-12-17 ([the register](../platform-gaps/README.md), part `install`; the raw
files under `docs/platform-gaps/runs/20261217T*-adb-trace-*`) installed one lab app both ways, four boots a version, and
an ordinary app of the lab's read the source:

| Android | Over adb: of record, initiating, source | Through the package installer: of record, initiating, source |
|---|---|---|
| 10 | none, not in this version, not in this version | `com.google.android.packageinstaller`, not in this version, not in this version |
| 11, 12 | none, none, not in this version | `com.google.android.packageinstaller`, the same, not in this version |
| 14, 15, 16, 17 | none, `com.android.shell`, 1 (other) | `com.google.android.packageinstaller`, the same, 3 (local file) |

They hold no store, no Android 13, no update and no dates, and Android's own dump gave the install's reason only from 14
(0, unknown, over adb; 4, the user's request, through the package installer).

## Method

`lab/install-sources` holds four apps of the project's, built with the SDK's tools alone and signed with one throwaway key:
the app that is installed, in two versions, with no code and no permission; a store that is an ordinary app and holds
"Install unknown apps" alone; the same store as an app of the system's, which holds `INSTALL_PACKAGES`; and a reader,
which holds the one permission Datapavan's audit has for this (`QUERY_ALL_PACKAGES`) and asks what the audit can ask.
None holds the INTERNET permission, and only the shell may start them. No build of Datapavan takes part.

`run.sh` runs the cases of `check.py` on one device, each from the app uninstalled:

- **the three ways:** over adb; the store's session, confirmed on the package installer's screen by a tap; an APK the
  store hands to the package installer, as a browser or a file manager does, confirmed the same way;
- **what comes after:** the store names another package as the installer of record; the store is uninstalled; the app is
  updated by adb after the store, by the store after adb, by the system's store after the ordinary one and the other way
  round;
- **a store that came with the phone:** its session, which Android asks nobody about, and the same naming another package
  as the installer of record;
- **adb naming an installer** (its option `-i`): the ordinary store, and the system's.

The store that came with the phone exists on the emulators only: `device.sh` lays the fixture and the allowance of its
permission over `/system/priv-app` and `/system/etc/permissions` in the emulator's memory, as root, and starts the
framework again. **It is the project's own app and no agent of a maker's or an operator's: its rows show what Android
records when a system app installs, not what any maker's software does.** Once it is there, it reads each case too: only a
holder of `INSTALL_PACKAGES` is told the originating package.

After each case the run keeps what both readers were told, the package service's own dump, and what it has stored. The
reason is read from the last two: Android tells it to no ordinary app (`PackageManager.getInstallReason` is hidden), so
Datapavan cannot show it.

`check.py` judges only that each row is what it says: every step did its work in its own way (asked and tapped, or asked
nobody), the readers agree with each other and with the dump, the fixtures are an ordinary and a system app, and each date
falls within one step. It judges no value; the rule is fixed against them afterwards. Its self-test breaks each
expectation once.

## Where

- **GitHub Actions,** `.github/workflows/install-sources.yml`: Android 10, 11, 12, 13, 14, 15 and 16, one job each, on the
  images `lab/sensor-log/emulator-images.tsv` pins. Android 17's image does not hold up on GitHub's runners
  ([ci-flakes.md](../ci-flakes.md)); the register's rows above are its only ones.
- **The A40,** not yet run. Its cases are the ordinary ones, without the system's store. With the phone unlocked, no
  call up, and its serial in `A40`:

  ```sh
  lab/install-sources/build.sh
  lab/install-sources/run.sh --serial "$A40" --phone --out build/install-sources-run/a40
  ```

  The run stops when a call is up, presses only the package installer's own button for the lab's app, and uninstalls
  what it installed. Its `phone.txt` lists the phone's own apps that may install others, which names a maker's software:
  it stays out of the repository until ADR 0048's decision 6 is met.

## Results

Not yet run.

## What the rule makes of them

To be written against the results. Known from the register's rows: from Android 14 an install over adb names
`com.android.shell` as the initiating package, a system app that holds `INSTALL_PACKAGES` and is neither a store nor the
package installer. By the words of ADR 0050's rule, every app installed over adb would count as installed by the phone's
own software there. The rule must take the shell for what it is.

## Not measured

- An install by a maker's or an operator's agent, with a lab SIM and with none, and the state after a factory reset, with
  and without Wi-Fi (ADR 0050, decision 5, item 1's other rows): they wait for a lab SIM and for the maintainer's word on a
  reset.
- Google Play's own installs, and a maker's store: no image here carries one.
- Android 17 beyond the register's rows.
