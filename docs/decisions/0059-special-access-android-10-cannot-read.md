# 0059. Special access Android 10 does not let the audit read

- Status: Accepted (by the maintainer on 2026-12-10, «Yes, accept both», after the frontier research of that day;
  revised the same day after its audit, whose critical and three major findings it takes)
- Date: 2026-12-10
- Decided by: the maintainer, 2026-12-10, on the F.2 full run's finding: said in the app before 0.2.0 («Yes, before
  0.2.0»). This record was drafted with AI help.
- Amended on 2026-12-27, for 0.3.0: the watcher of the ops, named below as work for later, is taken in part, after its spike
  ([docs/spikes/2026-12-bh8-ops-watch.md](../spikes/2026-12-bh8-ops-watch.md)). The section "Amended on 2026-12-27" says which.
- Builds on: ADRs [0014](0014-v0.1-permissions.md), [0022](0022-network-use-and-unused-apps.md),
  [0026](0026-remediation-plan-v0.1.md) and [0054](0054-android-labels-read-from-the-phone.md).

## Context

The audit reads four kinds of another app's access from Android's app-ops: display over other apps
(`SYSTEM_ALERT_WINDOW`), usage access (`GET_USAGE_STATS`), install unknown apps (`REQUEST_INSTALL_PACKAGES`), and on
Android 11 and later all files access. It reads whether a VPN app may start a VPN (`ACTIVATE_VPN`) the same way.

On Android 10 an ordinary app cannot read any of them for another app. AOSP's `AppOpsService.checkOperationImpl` at
android-10.0.0_r47 calls `verifyIncomingUid`, which requires `UPDATE_APP_OPS_STATS` for any UID but the caller's;
android-11.0.0_r48 dropped that call, and on stock Android 11 to 14 none of these four ops throws. `Collectors.opMode`
caught the `SecurityException` and returned `MODE_ERRORED`, so the audit took every such access as not granted. The
F.2 full run found it (2026-12-09, dp-api29): the fixture holds install unknown apps (`appops get` says `allow`), and
its page showed no finding.

So on Android 10 the audit said nothing of exactly the access that tells of an app watching the user (usage access,
display over other apps) and of one that installs others, and it said "nothing" as if it had looked: on each app's
plain card ("No sensor, special access or VPN permission"), in the unused apps' section, and on the plan's cards. A
privacy audit may not call unknown absent.

## Decision

1. **Unreadable is a value of its own.** `AppFacts` carries, beside what was read, the kinds of special access the app
   requests whose state Android refused to give (`unread`), and for a VPN app (`isVpnApp`) alone whether its permission
   to start a VPN was refused too. A refusal is a `SecurityException` from the check, decided by the refusal and not by
   the version number, so that a maker's system that refuses on a later version is treated the same. An op the system
   does not know (`IllegalArgumentException`, all files access on Android 10) stays "not on this phone", as now. Only an
   access the app requests in its manifest is read or said unread, as now. The mapping from a check's result or its
   exception to the state is a pure function, so that it is unit-tested.
2. **No sentence says "none" over an unread kind.** Every place that says what an app holds says what was read and
   then, apart, what cannot be read on this phone, and says "none" only when nothing is unread either:
   - the plain card at the top of each app's page (`PlainCard`'s reach line);
   - the Access section's special access;
   - the unused apps' section (`Dormancy`, its lines and `dormant_none`);
   - the plan's "It holds" line on each card (`holds`).

   One unit test builds each of these from an app whose only access is unread and checks that none says "none".
3. **Each app's page:** the plain card's reach line ends with "cannot be read on this phone:" and Android's labels of
   the unread kinds (ADR 0054). The Access section lists each unread kind beside Android's label as "cannot be read on
   this phone", with a button to Android's page for that app and that kind: the plan's existing per-app pages
   (`Plan.Screen`), and for a VPN app Android's VPN settings, which list the VPN apps whose permission is allowed
   (Android 10's `VpnSettings.getVpnApps`).
4. **The phone's page,** where any app's access was unread: one information item among the phone's own, never folded
   away. It says that Android on this phone does not let Datapavan see which apps have these kinds of access, and names
   each kind by Android's label with how many installed apps that are not system apps ask for it, the VPN apps among
   them. Each kind gets a button to Android's own list of it: display over other apps, usage access, install unknown
   apps, and VPN. While it shows, the overview's phone line does not say "No phone-wide risks found." alone but says
   too that some access cannot be read on this phone. The device rules take the counts as input; the item's card takes
   several buttons.
5. **Install unknown apps,** the one such kind that is a finding on Android 11 and later (`INSTALLS_APPS`), on a
   non-system app that requests it where it is unread:
   - where the phone records the app as the installer of an installed app (`getInstallerPackageName`, which also names
     the installer of a session install), it has installed apps: a finding at the severity of `INSTALLS_APPS`, saying
     it installed the apps named and Android does not say whether it may still;
   - otherwise information, said on its page and counted in point 4's item, never listed among the apps with findings.
     Many ordinary apps ask for it (browsers, file managers, messengers, stores), and the unknown source finding already
     marks an app from outside the stores.

   It is never `INSTALLS_APPS`, which claims the grant.
6. **A VPN app's permission,** where it is unread: what Android 10 still says is used. The always-on VPN app
   (`Settings.Secure` `always_on_vpn_app`), where the phone lets it be read, and the VPN running now, where its app can
   be named, are allowed by definition and are read as allowed. Otherwise the app may still be allowed, as point 2 says
   it.
7. **Unused apps:** `StillHolds` gains "may hold" values for unread special access and, for a VPN app, an unread VPN
   permission. They put the app in the unused apps' section, with Android's pages as buttons, and its lines say "may
   still hold ... Android on this phone does not say". They make no plan item of their own (`Plan.notOpened`): nothing
   says the access is there.
8. **The plan:** a card that exists for another reason adds "may also hold (Android on this phone does not say)" with
   the unread kinds, and their per-app pages as further buttons. Where a card's pages include an unread kind, its
   outcome never says "Nothing has changed yet." but that Datapavan cannot see whether it changed. No card is made for
   an unread kind alone.
9. **Kept cards across an update to Android 11.** The kept states keep their format (`ItemState`, `JournalCodec`): the
   unread kinds are not stored. When the phone is updated and Android starts to show access it refused, a kept card
   whose app holds such access comes back, as a card whose state changed does now, and its "It holds" line names what
   Android now shows: the user kept it without knowing. The journal, which records removals alone, is unchanged.
10. **Words.** The strings say "Android on this phone", not "Android 10", since point 1 is decided by the refusal.
    They go through [ADR 0030](0030-more-languages-reviewed-by-independent-models.md)'s round before the release, with
    the care warnings' closer reading: they tell a person who may be watched what the phone cannot show.
11. **Checks.** `verify-audit.sh`:
    - on Android 10 (`sdk_below 30`): the fixture's page shows install unknown apps as cannot be read, its plain card
      says so, the phone's page shows point 4's item (no count matched), and with `allow_vpn` the fixture's VPN line
      says may still be allowed;
    - on Android 11 and later: what it expects now, and no "cannot be read" on the fixture's page or the phone's page.

    Unit tests cover point 1's mapping, point 2's test, point 5's rules, point 7's dormancy and point 9's pending cards.
12. **Docs** with the build: `docs/spikes/2026-10-m2-access.md` (these reads were verified on Android 11, 17 and the
    A40 only) gets the Android 10 result, and `docs/DESIGN.md`'s audit section its caveat.

## Considered and not taken

- **Reading the grants another way on Android 10.** `getPackagesForOps` needs `GET_APP_OPS_STATS`; `noteOperation` for
  another UID calls `verifyIncomingUid`; `Settings.canDrawOverlays` and `canRequestPackageInstalls` answer for the
  caller alone.
- **A watcher of the ops** (`startWatchingMode`, open to any app on Android 10, which reports which op of which package
  changed, never the mode): with a guided check, where the user looks at Android's page and says what it shows, it
  could keep a dated state that goes stale the moment the switch changes, and an op changed right after an install is
  itself a strong signal. Frontier work for a later ADR, after 0.2.0. *Taken in part on 2026-12-27, without the dated state
  and without the signal: see that day's section.*
- **Through adb** (`appops get`): a computer and the user's debugging. A later part of the project's own expert tool
  may offer it; it is not the audit's floor.
- **A finding on every app that asks for display over other apps or to install apps.** Many ordinary apps ask; on
  Android 11 and later the overlay grant alone is no finding either. Point 4's item and each page say it.

## Amended on 2026-12-27: what Android 10 tells of a change

The maintainer's word of that day: Android 10's later steps are in 0.3.0. Android 10 lets no app read these four accesses of another
app, and tells any app, with no permission, that one of them changed and of which package. The spike ran 38 cases on Android 10's
emulator: each change was told once, while the process lived, and never what the access became. Nothing was told of what changed with
no process, over a restart, or by an uninstall and a new install. **A change is not a grant:** a switch turned off comes the same way,
and so does an app that only asked to install something, whose switch is off before and after.

1. **Advanced, while its VPN is on:** its network part hears of the four accesses, on Android 10 alone. It keeps in memory the newest
   time for each app and access, of apps that are here for this user, never of its own. Over the app's history stands: "Android noted a
   change to "Usage access" for this app: 14:05. It does not say whether the app has this access now.", with a button to Android's own page; for installing
   unknown apps also "An app that only asks to install something can cause this too."; and once, that it hears of such changes only
   while its VPN is on. The line goes once the user is back from that page, when the app is removed, when the VPN stops and with every
   clear of "Now"; an update leaves it. It is in no notification, no summary, no mark and no list of apps: it is a fact about one app,
   on that app's page (ADR 0025).
2. **Both editions, around Android's page:** from the tap that opens Android's page of an access which this phone refused to show, until
   two seconds after the return, the audit listens for that access of that app. If it hears of a change, the page and the plan's card
   say "Android noted a change while you were on its page. It does not say whether the app has the access now.", in place of point 8's "Datapavan cannot see
   whether anything changed". **If it hears nothing it says what it said before,** and never "nothing changed": Android may have ended
   the process meanwhile.
3. **Nothing is stored,** and the journal is unchanged: what the user says they saw, or a change without its result, would be a dated
   state that goes stale with the next tap.
4. **Not taken:** a list of all changes; a word at an install, since none is told; a check that the phone sends callbacks at all, which
   only a sentence on silence would need.

**Not known:** whether a maker's Settings on Android 10 changes these accesses the same way. No phone with Android 10 is in the lab.

## Consequences

- On Android 10 the audit says what it cannot see, everywhere it would have said "none", and the user can look in
  Android's own lists in one tap each.
- An app recorded as the installer of others gets a finding on Android 10 without the grant being read.
- New strings, a new finding kind, a new device item with several buttons, new "may hold" values; kept cards may
  return once after an update to Android 11.
- A known limit: the journal stores no refusal, so after an update to Android 11 an entry made on Android 10 that said
  Datapavan cannot see whether a card changed says "Opened, nothing changed" again.
