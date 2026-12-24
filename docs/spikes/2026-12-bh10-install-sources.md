# What Android records of an install (BH10, December 2026)

[ADR 0050](../decisions/0050-operators-and-sim-cards.md), decision 1, has the audit say which apps the phone's own
software installed, in place of "Not from a known app store". Its rule reads what Android records of an install, and
ships only once the lab has measured what that is: decision 5's item 1. DESIGN §13.3's BH10 takes the rows for a store,
the phone's package installer and adb first, on the emulators and the A40, and fixes the rule against them only.

**Status: run five times on Android 10 to 16 on 2026-12-22. The fifth run
([51160301040](https://github.com/visadahyu/datapavan/actions/runs/51160301040), at 89aad2a7) is whole on all seven
versions, 19 cases each, and its 133 rows are the ones the rules are held against.** The first
([51001807238](https://github.com/visadahyu/datapavan/actions/runs/51001807238), at cad5a04b) was whole on 11, 12, 13, 14
and 16 and gave the same values there; the second
([51016969388](https://github.com/visadahyu/datapavan/actions/runs/51016969388), at 4aa772cb) was whole on all seven with 16
cases each, and the rules were fixed against its 112 rows; a third ([51033127331](https://github.com/visadahyu/datapavan/actions/runs/51033127331),
at 2559ac1d) was whole on all seven, with the same 112 rows, and read the page's line and button too. The fourth
([51052355263](https://github.com/visadahyu/datapavan/actions/runs/51052355263), at b84bd8ee) had the three cases added after
the unit's review; one of them, `shell-hidden`, was judged wrongly by the check, which the fifth has right. The 112 rows were
the same in both. The rows of the package installer and of adb were in the platform gaps' register
already, for every version but 13. The rows for a maker's or an operator's agent, with a lab SIM, and after a factory
reset, wait for both. The A40 is not run.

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
None holds the INTERNET permission, and only the shell may start them. The one exception, added on 2026-12-23 for the case below ("The
line on a screen"): version 3 of the installed app, which the system's store alone carries, holds it and sends a few datagrams. From the second run on, Datapavan Basic's debug build
is installed beside them (`run.sh --basic`), and after six of the cases its page of the lab's app is read: which finding
its card gives and, from the third, whom its line names as the installer and whether the card has its button.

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
reason is read from what is stored for the phone's first user: Android tells it to no ordinary app (`PackageManager.getInstallReason` is hidden), so
Datapavan cannot show it.

`check.py` judges only that each row is what it says: every step did its work in its own way (asked and tapped, or asked
nobody), the readers agree with each other and with the dump, the fixtures are an ordinary and a system app, and each date
falls within one step. It judges no value; the rule is fixed against them afterwards. Its self-test breaks each
expectation once.

## Where

- **GitHub Actions,** `.github/workflows/install-sources.yml`: Android 10, 11, 12, 13, 14, 15 and 16, one job each, on the
  images `lab/sensor-log/emulator-images.tsv` pins. Android 17's image does not hold up on GitHub's runners
  ([ci-flakes.md](../ci-flakes.md)); the register's rows above are its only ones.
- **The A40,** not yet run: "The A40, and a Samsung of Android 14 or later", below.

## Results

Run 51160301040. Every row is in `android/app/src/test/resources/install-sources.tsv`, where the rule's test reads it. The
lab's fixtures by their last word (store, system, reader); "installer" is `com.google.android.packageinstaller`, "shell"
`com.android.shell`. The three first ways ran twice a version, with the same answers.

| Install | Android | Of record | Initiating | Source |
|---|---|---|---|---|
| over adb | 11, 12 / 13 | none | none | not in this version / 0 |
| over adb | 14, 15, 16 | none | shell | 1 |
| by the store | 11, 12 / 13 to 16 | store | store | not in this version / 2 |
| an opened APK | 11, 12 / 13 to 16 | installer | installer | not in this version / 3 |
| by the system's store | 11, 12 / 13 to 16 | system | system | not in this version / 0 |
| the same, naming the ordinary store | 14, 15, 16 | store | system | 0 |
| over adb, naming the system's store | 11, 12 / 13 | system | none | not in this version / 1 |
| over adb, naming the system's store | 14, 15, 16 | system | shell | 1 |
| by the store, renamed afterwards | 11 to 16 | reader | store | the store's |
| by the store, which was then uninstalled | 11 to 16 | none | none | the store's |
| updated by another way | 11 to 16 | the update's | the update's | the update's |
| an opened APK, for which the app that opened it named the reader | 11, 12 | reader | installer | not in this version |
| the same | 13 to 16 | installer | installer | 3 |
| by a system app without `INSTALL_PACKAGES`, confirmed by the person | 11, 12 / 13 to 16 | that app | that app | not in this version / 0 |
| over adb, naming the ordinary store | 11, 12 / 13 | store | none | not in this version / 1 |
| the same | 14, 15, 16 | store | shell | 1 |
| the same, the shell's package hidden afterwards | 14 | store | none | 1 |

Android 10 has the installer of record alone, with the same values as the first column: the system's store and adb naming
it leave the same record there, and an app that opens an APK can have any name written.

- **The name an app gives the package installer** (`opened-names-reader`) stands as the installer of record on Android 10 to 12
  and is ignored from 13 on. The package installer is named as the app that ran the install from 11 on all the same.
- **The shell can be hidden, on Android 10 to 14.** With `com.android.shell` uninstalled for the user after an install over adb
  that named a store, Android 14 names nobody as the app that ran it, and the package source, 1, alone tells it. Android 15 and 16
  refuse to uninstall it (`DELETE_FAILED_INTERNAL_ERROR`), and the record stands.

- **The initiating package holds against a new installer of record,** and is gone with the package it names. An update
  replaces the whole record: after an update by the system's store, the store that installed the app is nowhere in it, and
  the other way round.
- **The dates.** The first install's stays through an update, the last update's moves. For an app never updated the two were
  the same millisecond in every case. So the installer goes with the last update's date, and with the first install's
  only where the two are the same.
- **An app that holds `INSTALL_PACKAGES` can name another installer of record** from Android 14 on; the call that does it is
  hidden before, and the fixture, which calls only what is public, got nowhere with it on 10 to 13.
- **The originating package** was given to the system's fixture alone, and only for the opened APK, whose origin was the
  store fixture that opened it.
- **The reason** is what the first installer said (4, the user's request, by the store and the package installer; 3, the
  phone's setup, by the system's store, as the fixture asked), and no update changed it. No ordinary app is told it.
- **Which apps of the images hold `INSTALL_PACKAGES`,** all of them system apps: the package installer, the shell and
  `com.android.managedprovisioning` on every one, and `com.google.android.devicelockcontroller` on 14.

### Android 10 and 15 in the first run

- **Android 10:** 15 of 16 cases were whole. In the first store case the app was there, but Android's answer to its
  session was not in the log some 5 s later; the later sessions were answered in that time. The run gave the answer a
  fixed 3 s. It waits for it now, up to 30 s.
- **Android 15:** the first four cases that need the store met no Install button, for three minutes each. From the point
  where the store fixture was uninstalled, installed and allowed again (the end of `store-gone`), every case was whole.
  The likely cause is that "Install unknown apps", set for the store seconds after the emulator's boot, did not hold. **It
  is not proven:** the run kept no screen. It now reads the setting back before each such step, the check requires it,
  and a step that does not arrive keeps its screen.

The second run was whole on both, with every setting read back as allowed, so neither fault showed again.

### What Basic's page showed

The second run read Basic's page (at 4aa772cb) after six cases on each version, 42 pages. **Every card was the one the
rule means:**

- the phone's own software, with its name, package and date, for the system's store on 11 to 16;
- the same with "the version you have now" and both dates where it had updated the app;
- the other app on record named too, on 14 to 16, where it had named the ordinary store;
- on Android 10, and on 11 to 13 for adb naming the system's store, what is recorded and that Datapavan cannot tell;
- "Not from a known app store" with its old text for a plain install over adb and for an opened APK on every version, and on
  14 to 16 for adb naming the system's store.

**The line above the card was wrong,** which the run did not check and its kept screens showed: it took the record's word.
On 14 to 16 it said "Installed by Install source system app" of an install Android names the shell for, and "Installed by
Install source store" of one the system's store ran, against the card below it. The line now names as the installer only the
app that ran the install; where Android names none it gives the record as a record, and for the shell it says "Installed
through Android's debugging (adb)". The third run's check read the line and the card's button, which lay below the screens
kept before, on every page: each was as it should be.

### The line on a screen, in Advanced

**Run once, on 2026-12-23 ([51358823698](https://github.com/visadahyu/datapavan/actions/runs/51358823698), at b2898e58), and whole
on all seven versions, 10 to 16: each screen said what the table below has, and nothing else on how an app came.** The 19 cases of
`run.sh` were whole in it too. The screens were read from Android's dumps of them, on the emulators, with the lab's apps; the
pictures the run keeps beside them were not looked at. No phone's own installer has been seen yet.

Advanced's "Now" and an app's history say when the phone's own software installed an
app, and the history when an app came with the phone (ADR 0050, decision 4). `verify-activity.sh` sees that the line is absent
where it should be, and that the shell's history says it came with the phone; that the line on an install shows had been
tested without a screen only. `now.sh` runs after `run.sh` on the same boot, on every version of the workflow, and reads the
app's row and the history a tap on it opens, for three cases:

| Case | The row | The history |
|---|---|---|
| the lab's app, version 3, over adb: the control | nothing on how it came | nothing on how it came |
| the same APK, installed by the system's store | on 11 to 16, "The phone's own software installed the version you have now."; on 10 nothing | the same, with "This is Android's record of the last install or update. It says nothing about the traffic below." |
| Android's shell | nothing on how it came | "This app came with the phone." |

`check.py --now` judges the screens' dumps by the network part's own strings: each sentence that should be there stands under the
app's name with a place on the screen, and no other sentence on how an app came is anywhere on it. Whom Android names for the
install is read first, so a case that is not what it says cannot pass. The control shows what the check does where the
product leaves the line out: the two apps differ only in who installed them, and the control's screens, put in the place of the
other's, fail the check (its self-test).

## The rule

`PhoneInstalls` (android/shared, `audit/PhoneInstalls.kt`; in android/app until the network part judged by it too), a pure function, tested over all 133 rows:

- A user app was installed by the phone's own software when the app that ran the install, **the initiating package**, is a
  system app that holds `INSTALL_PACKAGES` and is not a store (`audit/Stores.kt`, or this maker's own), not the phone's
  package installer, and **not the shell**.
- Where Android names no initiating package, **nothing is claimed.** If the installer of record is such an app, the finding
  keeps the title "Not from a known app store" and says what Android records and what it does not.
- Where the phone's package installer is not found, nothing is said, since every opened APK would count.

It differs from ADR 0050's words of 2026-11-14 in two points, both from the rows. The maintainer took both into the ADR on
2026-12-22 (decision 1, "Amended by the maintainer on 2026-12-22"):

1. **The shell.** From Android 14 an install over adb names `com.android.shell` as the initiating package, a system app that
   holds `INSTALL_PACKAGES`. By the ADR's words every app installed over adb would count as the phone's own software's.
2. **The installer of record alone.** The ADR falls back to it where Android gives no initiating package. On Android 11 to 13
   an install over adb that names a system app leaves exactly that, so the fallback would call it the phone's own
   software's. It cannot be told from an install Android 10 recorded, which never names an initiating package. So the
   fallback says what is recorded and claims no more; the cost is that on Android 10 no app is said to be installed by the
   phone's software.

**Android's own work set-up** (`com.android.managedprovisioning`, on every image a system app that holds `INSTALL_PACKAGES`)
counts by the rule and has a finding of its own: a person chose the app it installs, and that app can control the phone.
The other card says that someone who set the phone up, or copied apps to it, can have installed the app this way too.

What the rule cannot tell, said in the app: who installed an app before its last update; whether the person agreed to an
install; whether an unlisted store of a maker's is one. What it misses without a word on the app's page, and says under the
list of such apps: an app the phone's software installed and a store has updated since reads as the store's.

## The stores, by the same rows

Until these rows, the audit took the installer of record for the source: a store on record gave no finding, and Google Play
or the maker's store on record turned the warning about a leaked or public system key into a note. Whoever installs over
adb writes that name (`adb-names-store`), so an app put on a phone over USB could silence both. `StoreRecord`
(android/app, `audit/StoreRecord.kt`; the stores are android/shared's `audit/Stores.kt`) now believes a store only as the initiating package. Its test runs over all 133 rows, with the lab's
ordinary store as the one store known:

| Android's record | Which rows | What the app says |
|---|---|---|
| a store ran the install | the store's, renamed afterwards or not, 11 to 16 | from that store, as before |
| an app with the store's package name ran it, and nothing shows that it is the store | the same rows, with another key | "Not from a known app store", which says why |
| an installer of record, the shell ran it | over adb with a name, 14 to 16 | a finding, low: the installer on record did not install the app |
| an installer of record, no app named, and a package source | over adb with a name, 13, and 14 with the shell's package hidden | the same finding, which does not name the shell |
| a store of record, another app ran it | the system app that named the store, 14 to 16; the package installer, by its source | the same finding, information; for the phone's own software, its own |
| a store of record, no app named and nothing more | over adb with the store's name, 11 and 12; every store's install on 10 | no finding, unless the dates tell it (below); the page's line gives the installer on record, and says that Android does not name the app that ran the install and that a computer or another app can write that name |

- **A store is itself only as a system app or by its key.** The initiating package cannot be set, but its name is free to
  take where the store is not on the phone. The certificates are in `data/app-signers/stores.tsv` with their sources: Google
  Play's, F-Droid's for its client and for F-Droid Basic, and F-Droid's copy of Aurora Store. **No published certificate was
  found** for Aurora Store's own builds, nor for AppGallery on another maker's phone: what those install reads "Not from a
  known app store" on Android 11 and later. The Galaxy Store, GetApps, AppGallery and F-Droid's Privileged Extension are
  believed as system apps.
- **What the shell's name means.** Android 14 records `com.android.shell` for every install by the shell's or root's user
  (`PackageInstallerService.createSessionInternal`, android14-release **[code]**). That is adb from a computer, and also an
  app on the phone that was given adb's rights. The findings say both, and so does "Not from a known app store" for an
  install over adb with no name given.
- **Who can write a name on record.** In a session of its own, an app needs `INSTALL_PACKAGES`, or a package of its own (the
  same method **[code]**). But any app that opens an APK can: the phone's package installer passes on the name it is given
  (`Intent.EXTRA_INSTALLER_PACKAGE_NAME`; read by the review in android10-, 11- and 14-release **[code]**). From Android 11 on
  the package installer is then the app that ran the install, and from 13 on the name is not taken (`opened-names-reader`).
- **The package source, on Android 13.** An installer on record with nobody named and a source other than 0 is there only
  where adb gave a name on 13, and on 14 with the shell's package hidden. An app an older Android installed has no source, which Android 13 reads as 0 (read by the
  review **[code]**). So it catches adb on 14 too where the shell's package was uninstalled for the user afterwards
  (`shell-hidden`); 15 and 16 refuse that.
- **The dates, on Android 11 and later. Reasoned, not run.** Once a phone has named the app that ran three installs, a later
  install that names none was not Android 10's. Installs dated before Android 11's release do not count, and three are asked
  for, since a clock that was wrong would otherwise make old apps look new. The finding is information, says "most likely" and
  names the clock, and it does not raise the key's warning. The A40's command below checks it.
- **Phones updated from Android 10.** Android 10 stores no initiating package, and Android 11 reads none for what 10 stored
  (`Settings.java`, android11-release **[code]**, not run). So an app installed under Android 10 and not updated since has a
  store on record that nothing confirms, as every store's app on Android 10 has. A finding there would light up the whole
  list, so there is none.
- **A leaked or public system key** (ADR 0023, decision 6, amended 2026-12-22) is not settled by a store that is only on
  record, nor by an empty record: an install over adb leaves none on 10 to 13, and `store-gone` leaves none on any version.
  With nothing on record it counts as the phone's setup only where the app was never updated, came within an hour of the first
  of the phone's other user apps, and has no package source.

## What still passes

- On Android 10, any install over adb: with a store's name the page's line alone tells it, and with the phone's own leaked key
  it is low.
- On 11 and 12, an install over adb with a store's name, until the phone has named three installs before it.
- With nothing on record, an app signed with the phone's own leaked key that came within an hour of the phone's first apps.
- An app given adb's rights reads as adb does.

## The A40, and a Samsung of Android 14 or later

Not run. With no call up and the serial in `A40`; the fixtures are built first, and installed and uninstalled by the run:

```sh
lab/install-sources/build.sh
# Who is on record there, in numbers: no case, no screen, no app of the user's named.
lab/install-sources/run.sh --serial "$A40" --phone --read --out build/install-sources-run/a40-read
# The cases, with the phone unlocked.
lab/install-sources/run.sh --serial "$A40" --phone --out build/install-sources-run/a40
```

What `phone.txt` answers, on a phone updated from Android 9 or 10:
- `count named= unnamed= unnamed_after_named=`: **the dates' rule is right if the last is 0** on a phone where nothing was
  installed over adb with a name. Any other number means apps it would tell wrongly.
- `count platform_key_nothing_on_record= like_setup=`: whether Samsung's setup leaves what the rule asks for; ADR 0023 found
  three such apps.
- `pair record= initiating= system= apps= platform_key=`: who ran the installs. **A condition of the release:** the same on a
  Samsung of Android 14 or later. An initiating app there that is one of Samsung's own installers, not in `SystemKeys`, with
  `platform_key` above 0, would get the high finding, which says to uninstall the app, beside "Installed by the phone's own
  software".

The files name a maker's software: they stay out of the repository until ADR 0048's decision 6 is met.

## Not measured

- An install by a maker's or an operator's agent, with a lab SIM and with none, and the state after a factory reset, with
  and without Wi-Fi (ADR 0050, decision 5, item 1's other rows): they wait for a lab SIM and for the maintainer's word on a
  reset.
- Google Play's own installs, and a maker's store: no image here carries one.
- Android 17 beyond the register's rows.
- An app the phone's setup installed with no installer at all, as Samsung's does on the A40 (ADR 0023): the record holds
  nothing of it, so it stays "Not from a known app store".
