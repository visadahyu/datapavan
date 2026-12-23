# M3's predictions from AOSP's code, as they were written before the runs

[M3's pre-registration](M3-PREREGISTRATION.md) says that predictions read from AOSP's code at each version's tag "were written before the runs, apart from this page, and are published with the rows". They were left out by mistake when the rows were recorded on 2026-12-21, and stand here since 2026-12-23, in the words of
their day. The first part was written on 2026-12-12; the second on 2026-12-13, after smoke runs on Android 10, 14 and 17 and before any counted run. That they were written then rests on the project's own record, which is not public. What each run showed is in [results.csv](results.csv); nothing here was changed to fit it.

## Written on 2026-12-12

- **`grant`, 10 to 17.** Screens: no difference. App reads: none (`requestedPermissionsFlags` GRANTED both ways).
  The system's record: the user's way sets USER_SET on 11 to 17 (KotlinUtils); `pm grant` does not; on 10 the UI clears
  USER_SET and USER_FIXED instead, so no flag difference. From 14 PermissionController keeps a change made on its own
  page only (its "permission decisions" are stored on cars only).
- **`special` and `listener`, 10 to 17.** The record identical both ways (package mode allow, no time; the listener
  user-set in both from 12). On 15 to 17 the user's way may be refused by restricted settings, by image.
- **`install`.** Installer of record: null (shell) against the package installer (user), on all seven. Initiator: null
  against the package installer on 11 and 12; `com.android.shell` against it on 14 to 17. Originating package: none
  against the fixture, from 11, for INSTALL_PACKAGES holders only. Package source: OTHER against LOCAL_FILE on 14 to 17,
  readable by any app that sees the installee. Install reason: UNKNOWN against USER. Restricted permissions:
  allowlisted for adb only. Restricted settings: ERRORED or guarded for the user's installee only, 14 to 17.
  Developer verification on 17: skipped for adb. App info: the user's way only shows a line ("App installed from
  Package installer" on 10 and 11; "App installed from <the fixture's label>" on 12 and 14 to 17); the shell's shows
  none, and from 14 Settings ignores a shell initiator. App reads naming adb: none on 10 to 12; on 14 to 17 the
  installee reading itself gets `com.android.shell`, and another app does if it lists the shell in its queries.
- **The shade.** On 10 "USB debugging connected" in both ways; on 11 to 17 no adb notification in either.
- **No screen names adb, on any version;** the screens tell the two ways apart for `install` (App info's line).

## Added on 2026-12-13, before the counted runs

- **The sideloaded fixture.** On 11 and 12 installed with the package installer as installer of record and, from 11, the
  carrier as originating package; no package source on 11 and 12 (it comes in 13, so not in this lab's images). No
  restricted settings on 10 to 12 (they come in 13): the user's switches take at once.
- **Restricted settings, 14 to 17.** On 14 the fixture's ACCESS_RESTRICTED_SETTINGS reads `deny` before any change and
  Settings' "Restricted setting" dialog refuses the user's notification-access switch; on 15, 16 and 17 enhanced
  confirmation's "App was denied access" dialog refuses usage access (and would the listener, but the first "Allow
  restricted settings" clears both); the op goes `ignore` after the dialog and `allow` after the step. The shell's
  changes take with no dialog on every version: the rows record "the shell made a change the user's own screen first
  refuses" on 14 to 17, by Google's Help (route 1).
- **Enhanced confirmation's service** found and silent on 15 and 16 as on 17 (empty dump, no shell command).
- **Results.** grant, special and listener `held` on all seven (no screen names adb; the apps' reads tell the ways
  apart only by the fixture's own usage events during the user's taps). install `not held` with no stop on 14 to 17
  (the documented initiator `com.android.shell`), `held` on 10 to 12 (no difference names adb; the "App installed from"
  or "Store" line tells them apart). advanced `held` on 15 to 17, as in the smoke runs; on 10 to 14 by the same rule.
- **No trigger** on any version: no hidden change, no read beyond its reader's visibility, no user change without its
  screen.
