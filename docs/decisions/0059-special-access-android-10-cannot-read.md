# 0059. Special access Android 10 does not let the audit read

- Status: Proposed
- Date: 2026-12-10
- Decided by: the maintainer, 2026-12-10, on the F.2 full run's finding: said in the app before 0.2.0 («Yes, before
  0.2.0»). This record was drafted with AI help.
- Builds on: ADRs [0014](0014-v0.1-permissions.md), [0026](0026-remediation-plan-v0.1.md),
  [0022](0022-network-use-and-unused-apps.md) and [0054](0054-android-labels-read-from-the-phone.md).

## Context

The audit reads four kinds of another app's access from Android's app-ops: display over other apps
(`SYSTEM_ALERT_WINDOW`), usage access (`GET_USAGE_STATS`), install unknown apps (`REQUEST_INSTALL_PACKAGES`), and on
Android 11 and later all files access. It reads whether a VPN app may start a VPN (`ACTIVATE_VPN`) the same way.

On Android 10 an ordinary app cannot read any of them for another app. AOSP's `AppOpsService.checkOperationImpl` at
android-10.0.0_r47 calls `verifyIncomingUid`, which requires `UPDATE_APP_OPS_STATS` for any UID but the caller's;
android-11.0.0_r48 dropped that call. `Collectors.opMode` caught the `SecurityException` and returned `MODE_ERRORED`,
so the audit took every such access as not granted. The F.2 full run found it (2026-12-09, dp-api29): the fixture
holds install unknown apps (`appops get` says `allow`), and its page showed no finding.

So on Android 10 the audit said nothing of exactly the access that tells of an app watching the user (usage access,
display over other apps) and of one that installs others, and it said "nothing" as if it had looked. A privacy audit
may not call unknown absent.

## Decision

1. **Unreadable is its own state.** A check that Android refuses with a `SecurityException` gives "cannot be read",
   never "not granted", decided by the refusal and not by the version number, so that a maker's system that refuses on
   a later version is treated the same. An op the system does not know (`IllegalArgumentException`, all files access
   on Android 10) stays "not on this phone", as now. Only an access the app requests in its manifest is read or said
   unreadable, as now.
2. **The phone's page,** where any access was unreadable: one item among the phone's own, never folded away, that
   says Android 10 does not let Datapavan see which apps have these kinds of access, names each kind by Android's own
   label read from the phone (ADR 0054) with how many apps ask for it, and gives for each a button to Android's own
   list of it (display over other apps, usage access, install unknown apps), where the user sees each app's state.
   Severity: information. It is a fact of the phone, not a finding against an app.
3. **Each app's page:** its special access lists what was read, and then each kind it requests that could not be
   read, as "cannot be read on Android 10" beside Android's label, with a button to Android's page for that app and
   that kind (the plan's existing pages, `Plan.Screen`). "None" is said only when nothing is unread either.
4. **Install unknown apps,** the one such kind that is a finding on Android 11 and later (`INSTALLS_APPS`): on a
   non-system app that requests it where it cannot be read, a finding of its own at the lowest severity that is still
   listed, saying the app asks to install other apps and Android 10 does not say whether it may. It is never
   `INSTALLS_APPS`, which claims the grant.
5. **A VPN app's permission to start a VPN,** where it cannot be read: not taken as absent. Where the audit says what
   an unused app still holds (`Usage.StillHolds`, the dormant apps' lines, the plan's `holds`), it says the app may
   still be allowed to start a VPN and Android 10 does not say, with a button to Android's VPN settings, which list
   the VPN apps allowed.
6. **The plan and the journal:** an unreadable kind is neither held nor removed. The plan offers no item to take it
   away (nothing says it is there), and the journal records no change into or out of "cannot be read": a phone
   updated from Android 10 to 11, whose grants become readable, does not report them as new. Their first reading is
   said as first seen, as for a newly installed app.
7. **Checks:** `verify-audit.sh` on Android 10 expects the fixture's page to show install unknown apps as cannot be
   read, the finding of point 4, and the phone's item of point 2; on Android 11 and later it expects what it expects
   now. Unit tests cover the state from a refusal, the rules of point 4, the plan and the journal of point 6.
8. **The new strings** go through [ADR 0030](0030-more-languages-reviewed-by-independent-models.md)'s round before the
   release, with the care warnings' closer reading: they tell a person who may be watched what the phone cannot show.

## Considered and not taken

- **Reading the grants another way on Android 10.** `getPackagesForOps` needs `GET_APP_OPS_STATS`, `noteOp` for
  another UID needs `UPDATE_APP_OPS_STATS`, and `Settings.canDrawOverlays` and `canRequestPackageInstalls` answer for
  the caller alone. None is open to an app from a store.
- **Through adb** (`appops get`): a computer and the user's debugging. A later part of the project's own expert tool
  may offer it; it is not the audit's floor.
- **A finding on every app that asks for display over other apps.** Many ordinary apps ask for it, and on Android 11
  and later the grant alone is no finding either; the phone's item and each page say it.

## Consequences

- On Android 10 the audit says what it cannot see, and the user can look in Android's own lists in one tap each.
- Apps that ask to install other apps get a low finding on Android 10 that they do not get on Android 11 unless the
  grant is on.
- New strings, a new finding kind and a new device item; the overview's counts include the information item as other
  information items are counted.
