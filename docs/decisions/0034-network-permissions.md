# 0034. Permissions for Advanced's network part

- Status: Accepted (by the maintainer on 2026-11-09)
- Date: 2026-11-09
- Amended on 2026-12-15 by [ADR 0060](0060-sensor-log-and-the-usb-grant.md), accepted by the maintainer that day: item
  7, `GET_APP_OPS_STATS`, which Android grants only over USB; `DUMP` is never requested. Amended on 2026-12-19 by ADR
  0060's amendment of that day, by the maintainer: item 7's audit page also shows each app's last read of the
  clipboard; and on 2026-12-22 by its amendment of that day: when item 7 names an app, and what the grant can open.
- Amended by the maintainer on 2026-12-22: the tunnel starts again by itself after its process died and after Advanced was
  updated, where it was meant to run; no permission is added («بله، روشن شود», "yes, let it start", to the coordinator's
  proposal; the section "Amended by the maintainer on 2026-12-22").
- Amended by the maintainer on 2026-12-23, in the same section: the tunnel's routes are made whole again after an update at a
  moment in which no app moves anything, and each setup's cost to open connections is said («بله، با تکمیل ها», "yes, with the
  additions", to the coordinator's proposal).
- Amended by the maintainer on 2026-12-23, in the same section: where Android's filter holds Advanced after an update all the same, the
  user is told that the phone needs a restart.
- Amended by the maintainer on 2026-12-23, in the same section: how long after an update the routes may stay in halves, said as Android's
  late alarms have it («بله، خوب است», "yes, it is good", to the coordinator's sentence, which stands there).
- Corrected on 2026-12-23, in the same section, where a second reading of Android's code, version by version, found the record wrong or
  short: which versions, what ends the filter's fault, and what is not known of a crash loop. No decision changes.
- See also: [ADR 0045](0045-three-editions-of-one-app.md), decisions 9 and 10: the network part is a library that only
  Advanced includes, and each edition's merged manifest is checked against its own allowlist;
  [ADR 0040](0040-own-safety-in-an-untrusted-environment.md) for `HIDE_OVERLAY_WINDOWS` (item 6);
  [ADR 0046](0046-live-activity.md) for the widget's receiver, the summary notification and usage access.

## Context

Datapavan Advanced's network part
([ADR 0045](0045-three-editions-of-one-app.md)) is a local VPN that passes every app's traffic on to its
real destination over protected sockets, logs flows by app UID, chains the apps the user picks
through a circumvention tool's local SOCKS5 proxy, can carry a WireGuard configuration as its
upstream, keeps a connection log that Advanced's audit reads, and has a Quick Settings tile and onboarding
for always-on VPN and battery managers ([DESIGN.md §13.2](../DESIGN.md), W1 to W9). It is a library that
only Advanced includes (`:network`, ADR 0045, decision 10), so it carries Advanced's key, minSdk 29
(Android 10) and targetSdk 37 (Android 17), and ships on GitHub, the website and F-Droid, not on Google Play (ADR 0045, decision 12).

The build fails if Advanced's merged manifest holds anything that Basic's allowlist and this ADR do not
list (ADR 0045, decision 9). So every feature of 0.2.0 needs its permission settled now, for each Android
version from 10 to 17. The audit keeps exactly the permissions of [ADR 0014](0014-v0.1-permissions.md).

What the spikes already showed:

- The system-stack engine works only with the VPN app inside its own tunnel, calling `protect()` on each
  upstream socket ([packet-engine spike](../spikes/2026-11-packet-engine.md), finding 6).
- `getConnectionOwnerUid` names the UID behind a tool's loopback proxy port while the tool is inside
  the tunnel, but `getPackagesForUid` then returned nothing. The spike's app declared no `<queries>`
  at all ([its manifest](../../spikes/packet-engine/android/watch/src/main/AndroidManifest.xml)).
- Android 17 gates private addresses for apps that target it, but not loopback (finding 7, and "Who
  owns a local proxy port").
- On the A40, an intent query for `android.net.VpnService` missed a well-known VPN app whose service
  is not exported ([M2 spike](../spikes/2026-10-m2-access.md)). This is the case behind "a `<queries>`
  entry missed a VPN app". The M2 miss came from a run-time intent query, which returns only exported
  services to another app [unverified]; a `<queries>` intent follows the same rule, because Android
  matches visibility by intent only against exported components [code]. WireGuard, Mullvad, Proton VPN
  and PCAPdroid all declare their VpnService `exported="false"` [source], so a `<queries>` intent for
  `android.net.VpnService` would miss all four.

Tags used below: **[doc]** Android's documentation; **[code]** read in AOSP source
(`android-17.0.0_r1` unless said otherwise), not tested on a device; **[device]** measured in one of
our spikes; **[source]** another app's published source; **[unverified]** reasoning or memory that was
not checked.

## Decision

### The network part requests these permissions

1. **`INTERNET`** (normal, granted at install, all versions). Every socket the network part opens needs it: the
   protected upstream connections, the engine's own listener that terminates rewritten connections
   ([ADR 0012](0012-packet-engine.md)), the upstream DNS, the SOCKS5 client on the tool's loopback
   port, and WireGuard's UDP. Without it no socket opens, loopback included [unverified: Android's
   rule that sockets need the network group, not re-checked here]. It is what sets Advanced apart from
   Basic, which never holds it (ADR 0045, decision 1).

2. **`ACCESS_NETWORK_STATE`** (normal, all versions). Network callbacks for the network under the
   tunnel (switches, metered state), its `LinkProperties` (the network's DNS servers and whether
   Private DNS is on, W3) and `NetworkCapabilities` (another app's VPN, validation) [doc]. Without it
   these calls throw `SecurityException`: the network part could not find the network's resolver or notice a
   switch. Two calls it makes need no permission: `getConnectionOwnerUid` only checks that the
   caller is the VPN that covers the UID [code], and `setUnderlyingNetworks` belongs to the VPN itself.

3. **`CHANGE_NETWORK_STATE`, on Android 10 and 11 only** (`android:maxSdkVersion="30"`; normal).
   The network part is inside its own tunnel, so `registerDefaultNetworkCallback` reports its own VPN [doc].
   From Android 12, `registerBestMatchingNetworkCallback` follows the network under the tunnel with
   `ACCESS_NETWORK_STATE` alone [code: `LISTEN_FOR_BEST`]. On 10 and 11, the way to learn which network
   Android itself would use is `requestNetwork`, which needs `CHANGE_NETWORK_STATE` [doc]; sing-box for
   Android does exactly this, for the same reason [source]. A request that the current network already
   satisfies brings up no other network [doc]. Without it, the network part on 10 and 11 would have to guess the
   default among all networks. From 12 on, the permission is not granted at all.

4. **`POST_NOTIFICATIONS`** (runtime from Android 13; no such permission before). For the network part's few notices:
   the tool stopped and chained apps are waiting (W6), the tunnel stopped, the WireGuard upstream is down; and the
   summary of what apps sent while the user was not using them, where the user chose it at onboarding
   ([ADR 0046](0046-live-activity.md), decision 2 (a)). It is asked in context, when the user first turns the tunnel or
   chaining on, not at first start: from W9, part 2, at onboarding's start, which says what the notices will say, of
   everyone, the summary's answer changing only what the summary says. Without it on 13 and later, Advanced posts nothing: the same states show on the
   network screen and in the tile's subtitle, and Android's own VPN key icon still shows that a VPN is on. On 10 to 12,
   notifications are on unless the user turns them off.

5. **`ACCESS_LOCAL_NETWORK`** (Android 17, API 37; runtime, protection level "dangerous", in the
   `NEARBY_DEVICES` group, so a grant of another permission of that group covers it [doc]; defined
   behind a feature flag in `android-17.0.0_r1` [code]). For apps that target 37, Android 17 blocks
   traffic to and from local-network addresses. Corrected by W9's threat model's fixes (the audit's J6, read from
   `android-17.0.0_r1`'s `ConnectivityService`, `shouldApplyLnp`, `getEffectiveLocalPrefixes`, `isPrefixLocal`; M1):
   the local network is the on-link prefixes of the network's own addresses and its directly connected routes (unicast,
   with no gateway), on every transport, a cellular one's too, each IPv4 prefix only as a whole within a private, CGNAT
   or link-local range and IPv6 any (a global /64 included), with no floor of length, so that a Wi-Fi network of
   `10.0.0.0/8` is local whole (the fix round's E2 and K J-4: the record's own floors of `/16` and `/48` are not this
   set's); IPv6 link-local, every multicast address and broadcast; another private subnet that is not on-link is not
   local, nor is IPv4 link-local off the network's own prefixes [code; device: on `dp-api37-16k` on 2026-12-01, an app
   without the grant got `EPERM` for an on-link UDP port, multicast, the limited and the directed broadcast and a TCP
   timeout for an on-link host, and sent freely to
   192.168.77.1 and 169.254.1.1]. Loopback is not gated [device]. The network's DNS servers at port 53 are exempt, and so
   is DNS sent by Android's own resolver [doc, code, device]. Nothing is gated on a network with an HTTP proxy or under a
   global proxy [code]. The flag `access_local_network_permission_enabled` gates the permission's definition, its split
   grant and the enforcement alike: where it is off, the permission does not resolve. Without the grant, a TCP connect
   times out and UDP fails with `EPERM` [doc, device].
   - **Why the network part needs it.** Every app's LAN traffic (printer, TV, NAS, the router's page) leaves the
     phone from the network part's protected sockets, and Android checks the socket's UID, which is Advanced's
     [code]. Without the grant, every LAN destination fails for every app while the tunnel runs, except DNS
     to the router at port 53.
   - **The network part must not become a way around the check.** On the tunnel's interface only the tunnel's own
     address subnets are local, so an app's packets to 192.168.1.10 enter the tunnel unchecked [code; to test]. If the
     network part forwarded them under its own grant, any app could reach the LAN, which Android 17 closed. So, on
     Android 17, the network part forwards a flow to a local-network address only for an app that holds
     `ACCESS_LOCAL_NETWORK` itself, and records the refused attempt, so the audit can show which apps tried to reach the
     local network. This keeps the phone as it was without Advanced, as W3 asks for DNS. As built in W9's threat model's
     fixes (M1; the audit's J4 to J6, m-l): only where the permission resolves; by the permission, never by the app's
     target: apps that target 36 or lower and hold `INTERNET` get it as a split grant [code], which the user can revoke,
     and Android then blocks them too [device, 2026-12-01], so the grant is read with `PackageManager.checkPermission`
     for each package of the UID (Advanced sees every package, `QUERY_ALL_PACKAGES`); an SDK Runtime UID is always
     refused, as Android refuses it, and never mapped to its app; a UID with no package, or no answer within the engine's
     bound, is refused. No public API tells another app's grant changed, so an answer is kept 5 seconds at most and
     forgotten when an app is installed, replaced or removed (`network/LocalGrants.kt`). The engine checks the set above
     (`core/net/src/local.rs`, `android_local`) wherever a flow leaves through its own socket, on every route ("Local
     network directly" of a tunnelled app included; an ICMP echo, whose app Android cannot name, is refused there), and
     for a chained app before its flow is handed to the tool, which would reach the local network under its own grant
     (the fix round's E7), and skips it under a proxy of Android's setting as Android does (`engine/upstream.rs`,
     `local_refused`). Until the network beneath has been told (at a start, the network part hands the active network
     before its tunnel is up; after a network is lost), every private, CGNAT and link-local IPv4 address and every unique
     local IPv6 address counts as local, failing closed for that moment (E6). The engine asks the network part through two
     callbacks (`localAllowed`, and `toolRefused` for C1), which release builds keep: `verifyApkRelease` reads every
     callback's name and signature from `core/network-jni/src/lib.rs` and looks for each in the APK's code (the fix
     round's K-1, where R8 had removed both and every local flow was refused). A refused TCP
     connection gets a reset and a UDP flow an ICMP "unreachable", which tell the app at once where Android lets a TCP
     connect time out; each refusal is counted, and the refused flow is recorded under its app, so "Now" shows the app's
     attempt (`scripts/verify-local-network.sh`, on `dp-api37-16k` in the lab: CI's image is Android 15).
   - **The network part's own path must not depend on it.** The system-stack engine passes each TCP connection
     through a listener on the tunnel's address, from a second, rewritten address. In the spike both
     sit in 10.111.0.0/24 and fd00:111::/64, which Android 17 counts as local on the tunnel's interface
     [code]. With the permission denied, every TCP flow could fail [unverified: the spike ran with it
     granted]. W2 therefore gives the tunnel a /32 and a /128 address and keeps the rewritten address
     and the in-tunnel DNS address outside them, so that a denial touches only real LAN destinations.
   - **Upstream DNS.** Plain DNS to a resolver on the LAN at port 53 is exempt; DNS over TLS to it (port 853, Private
     DNS on "automatic") is not. The network's resolver is only the fallback outside the strict setting, and the
     answer for local names ([ADR 0042](0042-dns-of-apps-that-go-directly.md)). The network part sends both through
     Android's resolver bound to the network under the tunnel (`DnsResolver.rawQuery`, `dns/Exchanger.kt`), never
     through the tunnel. That path is exempt, keeps Private DNS as the phone had it and keeps nothing in Android's
     cache of that network [code; to test]. The encrypted ways reach public servers, not the LAN, so the local-network
     rule does not touch them.
   - **The network's own proxy** (the proxy record's unit S2, 2026-11-27; [ADR 0052](0052-apps-built-in-proxies.md),
     decision 11; [ADR 0042](0042-dns-of-apps-that-go-directly.md), "Android's proxy", point 8). The engine's
     connection to a network's proxy, like the resolver's, is a protected socket of the network part's UID. Both use a
     proxy in the ranges above whether or not the network part holds the grant, as measured below; "Now" advises the
     grant beside such a proxy (`NetworkProxy.withoutGrant`), with a button that asks for it, since another build or
     another maker's Android may hold those sockets to it. There a try would time out: the engine's within its 3 s
     direct share, the resolver's within its 1.2 s, and with "Send apps through this proxy" on the connection would
     fail. The rule for apps above, once
     built, checks the app's destination, the public server, never the proxy: the proxy hop is the network part's own,
     under its own grant. A destination within the network's on-link prefixes never goes through the proxy; a private
     address on another subnet may, as Android would send it there, and the rule for apps must then be decided for it
     before the proxy, as for a direct connection. Measured on Android 17's emulator (`dp-api37-16k`): with no VPN,
     Android let an app that targets 37 and holds no grant reach a Wi-Fi proxy at 10.0.2.2, while it blocked the same
     app's direct connection to that address, so Android exempts the proxy and this decision does not change. With the
     network part's grant revoked and the VPN restarted, the engine's own direct connection to 10.0.2.2 opened, and,
     in the fix round of S2's review, its connection to the Wi-Fi proxy there and the resolver's did too: the engine's
     `CONNECT` to example.com's address, its tunnel opened, the page in 0.6 s; the resolver's to its ODoH relay, its
     answers by ODoH. So on that build the network part's protected sockets are not held to the grant, and neither way
     withholds the proxy for want of it.
   - **Android 16** had an opt-in test mode, switched on over adb and gated by `NEARBY_WIFI_DEVICES`;
     it is deprecated [doc]. The network part does not request that permission. On 10 to 16 the LAN stays open as
     before.

6. **`HIDE_OVERLAY_WINDOWS`** (normal, granted at install, Android 12 and later;
   [ADR 0040](0040-own-safety-in-an-untrusted-environment.md)). While Advanced's windows are shown, Android hides
   other apps' overlays, so that no app drawn over them can dress its screens or read them. It allows no
   connection and acts only on Advanced's own windows. On Android 10 and 11 there is no such permission, and
   overlays stay possible.

7. **`GET_APP_OPS_STATS`** (signature, privileged and development on every version from 10 to 17; [ADR
   0060](0060-sensor-log-and-the-usb-grant.md), from 0.3.0). A development permission that Android grants only over
   adb, so it does nothing until the user grants it with a computer, through Advanced's guide. With it, the network part
   reads, at each start and end of a recording or a camera session in the sensor log, Android's own record of each
   app's last use of the microphone and cameras, one operation at a time, and names the app where that record rules out
   every other (ADR 0060, amended 2026-12-22).
   The audit's page of each app, in Advanced as in Basic, also shows when that app last read the clipboard, the time
   only, never what it holds, read by the audit and never by the network part, and none of it under ADR 0047's profile
   (ADR 0060, amended 2026-12-19). Whoever holds it can read every app's last access to every operation, and on Android
   11 to 16 an app that instruments itself can read the history of them; Datapavan asks only for those last uses, and
   the build refuses an instrumentation and the history's calls in both editions (ADR 0060, amended 2026-12-22). `DUMP`, also a development permission, is never requested.

### Package visibility: one `<queries>` entry, not `QUERY_ALL_PACKAGES`

The network part's own screens name only the user's tool and the apps the user picks for the chain. The log
keeps UIDs, and Advanced's audit, which holds `QUERY_ALL_PACKAGES` (ADR 0014), names them. The network part's
manifest declares exactly:

```xml
<queries>
    <intent>
        <action android:name="android.intent.action.MAIN" />
        <category android:name="android.intent.category.LAUNCHER" />
    </intent>
</queries>
```

- **What it covers.** Every app with an exported launcher activity [code], which every app a user can
  open has. That includes the tools of the table, renamed forks, and tools whose VPN service is not
  exported, such as WireGuard: the launcher activity counts, not the VPN service. A tool that hides its
  icon by disabling a launcher alias stays visible, because Android matches the manifest, not the
  enabled state [code; to test]. WireGuard's app picker uses the same entry [source].
- **What it does not cover.** Apps without a launcher activity, mostly system components such as
  Google Play services, unless the system makes them visible (platform-signed or marked
  force-queryable) [code]. The chain picker therefore offers "all apps" as one choice, which the engine
  applies by UID without names, and lists the visible apps from `getInstalledApplications` rather than
  from a launcher query, so that tools with a hidden icon are listed too.
- **The rules that apply** (Android 11 and later; on Android 10 every app is visible [doc]): the app
  itself; force-queryable system packages; the app that installed or updates it; apps named in
  `<queries>` by package, by intent (exported components only) or by provider authority (exported
  providers only); apps that interact with it, that is, start or bind its service, use its content
  provider or call it with `startActivityForResult`; apps whose library it uses; and, in current AOSP,
  an app that defines a permission it requests [doc, code]. Being the active VPN gives no visibility:
  `getConnectionOwnerUid` returns a UID that the app still cannot name without one of these rules [device].
- **Not an intent for `android.net.VpnService`.** It would miss the apps whose VPN service is not
  exported (the M2 miss) and adds nothing the launcher entry lacks.
- **Not `QUERY_ALL_PACKAGES`.** It adds only apps without a launcher activity, which the network part's screens
  do not need to name, and the network part keeps to the VPN and its network access (ADR 0045, decision 3). The
  launcher entry already lets the network part see almost every app the user can open, so the privacy policy says
  that plainly. The network part writes no list of apps anywhere. In Advanced, the audit's own
  `QUERY_ALL_PACKAGES` (ADR 0014) is in the same package; the network part does not add it.
- **If the device test fails** (a tool of the table or a chained app stays nameless), the fallback, by
  amending this ADR, is first `<package>` entries generated at build time from `data/app-signers`, then
  `QUERY_ALL_PACKAGES`.

### The connection log (W5): read inside Advanced, nothing exported for it

Advanced's audit reads the connection log in its own package (ADR 0045, decision 10). No provider or service is
exported for the log, and no custom permission is defined for it. Basic on Google Play (ADR 0031) has no network
part, and so no connection log, which fits ADR 0031: it stays without the VPN.

### Components guarded by system permissions (nothing requested)

- The VpnService: `android:permission="android.permission.BIND_VPN_SERVICE"` (signature, so only the
  system binds it) and `exported="false"`, as in WireGuard, Mullvad, Proton VPN and PCAPdroid. The
  system still starts and binds it, always-on included [code, device].
- The tiles, two since W9's part 2 ("Datapavan" and "Pause blocking", [ADR 0046](0046-live-activity.md) (c)):
  `android:permission="android.permission.BIND_QUICK_SETTINGS_TILE"` (signature|recents), `exported="true"`, marked
  toggleable and not active, so that SystemUI binds them each time the panel shows them [code: AOSP's
  `CustomTileStatePersister` keeps only an active tile's state on disk, and an active tile is drawn only when its app
  asks]. `StatusBarManager.requestAddTileService` (Android 13) needs no permission, and the setup checklist offers it;
  on 10 to 12 the user adds the tiles by hand. From 14, the tiles start activities with the `PendingIntent` form of
  `startActivityAndCollapse` [doc; the `Intent` form throws for an app that targets 34]. A long press opens "Now" through
  an activity exported for `ACTION_QS_TILE_PREFERENCES`, which SystemUI resolves in the tile's package; it reads nothing
  of its intent.
- The home-screen widget's receiver, `.widget.NowWidget` (ADR 0046, decision 2 (b), from 0.3.0): `exported="true"`, as widget
  receivers are. It reads nothing of an intent and only draws Advanced's own numbers anew. It is off until the inspection
  profile's question was answered No.
- AndroidX's `ProfileInstallReceiver`, guarded by `DUMP`, as in Basic.

### The network part does not request

- **`QUERY_ALL_PACKAGES`**: see above.
- **`FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SYSTEM_EXEMPTED`, `FOREGROUND_SERVICE_SPECIAL_USE`.** The network part
  does not call `startForeground`. Once the tunnel is established, Android binds the VpnService with
  `BIND_FOREGROUND_SERVICE` [code]. That puts the network part's process (`:network`) in the "bound foreground service"
  state, which keeps network access in Doze and battery saver [code] and should keep the started service from being
  stopped in the background [unverified]. WireGuard's app works this way, with neither the permission nor a
  `startForeground` call [source], and the spike's app ran a 12 h 43 min night on the A40 without one [device]. The
  VpnService reference still says a VPN app "must promote itself to the foreground" after a background start [doc]. The
  network part meets the intent of that by calling `establish()` at once in `onStartCommand`, inside the 60 s that
  Android allows an always-on start [code], even before its upstream is ready. If the device tests show Android or a
  vendor stopping the network part, the fallback is a foreground service of type `systemExempted`, with
  `FOREGROUND_SERVICE` and `FOREGROUND_SERVICE_SYSTEM_EXEMPTED` (both normal); that type names VPN apps among the apps
  allowed to use it, and throws for others [doc]. Not `specialUse`, which is for cases no other type covers and is
  reviewed by hand on Play [doc]. Without a foreground service Advanced is not in Android 13's Task Manager, so no one
  stops the firewall there by mistake.
- **`RECEIVE_BOOT_COMPLETED`.** With always-on VPN, Android starts Advanced's VpnService itself when the
  user unlocks the phone and again after Advanced is updated [code]. Onboarding recommends always-on with
  "Block connections without VPN" ([VPN.md](../VPN.md)). Without always-on, the tunnel stays off after a
  restart until the user turns it on, and the tile and the network screen say so. After its process died, and after an
  update without always-on, the network part starts it again itself (amended on 2026-12-22, below).
- **`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`.** It only allows a one-tap system dialog [doc]. The setup checklist (W9,
  part 2: ADR 0034's health check) opens the system's list (`ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS`) or Advanced's
  app page, and reads `isIgnoringBatteryOptimizations`, `isBackgroundRestricted` and the standby bucket; none needs a
  permission. The network part's network access in
  Doze does not depend on the exemption (above). None of WireGuard, NetGuard, PCAPdroid, RethinkDNS,
  Mullvad and Proton VPN declares it; sing-box for Android does [source]. Samsung's sleeping-apps
  lists are separate and belong to the vendor guides (W9).
- **`CAMERA`.** A WireGuard QR code is read from an image the user picks: the photo picker where
  Android has it (11 and later, with Google's system updates), the documents screen
  (`ACTION_OPEN_DOCUMENT`) otherwise. Neither needs a permission [doc]. The decoder must bring no
  manifest entries of its own (ZXing's core library, for example, rather than ML Kit, which relies on
  Google Play services) [unverified]. A camera permission in the app that holds `INTERNET` would
  undercut the trust story and, later, the sensor log (ADR 0060). The cost: a QR code shown on another
  screen must first be photographed with the camera app, and Advanced then says that the photo holds the
  private key and should be deleted. A configuration can also come from a file or be pasted.
- **`WAKE_LOCK`.** The engine is event-driven (VPN.md), and the spike's night ran without a wake lock
  [device]. WorkManager would add it, so the network part does not use WorkManager.
- **`ACCESS_WIFI_STATE`, location, `READ_PHONE_STATE`.** Rules per Wi-Fi network or for roaming belong
  to v0.3 and would need an amendment (Wi-Fi names need location access).
- **`NEARBY_WIFI_DEVICES`.** Only Android 16's deprecated test mode used it.
- **`PACKAGE_USAGE_STATS`.** Not declared by the network part. The network part works out foreground or
  background per flow itself ([ADR 0046](0046-live-activity.md)), from the usage access the audit's manifest
  already declares for the package (ADR 0022), which the user grants or not.
- **`INTERACT_ACROSS_USERS`, `SYSTEM_ALERT_WINDOW`, `REQUEST_INSTALL_PACKAGES`.** A work profile or
  Private Space has its own VPN; Advanced draws no overlays and does not update itself (F-Droid and
  Obtainium do).
- **A custom permission for the log**: see above.

### Compared with current VPN apps

Source manifests at the commits in Sources (merged manifests can hold more):

| App | Foreground service | Visibility | Boot | Notifications | Local network | VpnService exported |
|---|---|---|---|---|---|---|
| WireGuard | none | `<queries>` MAIN/LAUNCHER | yes | no | no | no |
| NetGuard | `specialUse` | `QUERY_ALL_PACKAGES` | yes | yes | no | yes |
| PCAPdroid | `specialUse` | `QUERY_ALL_PACKAGES` | yes | yes | yes | no |
| RethinkDNS | `systemExempted`, `connectedDevice` | `QUERY_ALL_PACKAGES` | no | yes | yes | yes |
| Mullvad | `systemExempted` | `QUERY_ALL_PACKAGES` | yes | yes | no | no |
| Proton VPN | `systemExempted` | `QUERY_ALL_PACKAGES` | yes | yes | no | no |
| sing-box for Android | `systemExempted` | `QUERY_ALL_PACKAGES` | yes | yes | yes | no |
| **Advanced's network part** | none | `<queries>` MAIN/LAUNCHER | no | yes | yes | no |

The network part requests fewer permissions than any of them. WireGuard is closest, and holds camera, boot and
self-update permissions that the network part does not. The rule that the network part forwards LAN
traffic only for apps holding their own grant goes beyond what these apps were seen to do
[unverified: their code was not read for it].

## Permissions by Android version

"Install": normal permission, granted at install. "Runtime": the user is asked.

| | 10 (API 29) | 11 (30) | 12, 12L (31, 32) | 13 (33) | 14 (34) | 15 (35) | 16 (36) | 17 (37) |
|---|---|---|---|---|---|---|---|---|
| `INTERNET` | install | install | install | install | install | install | install | install |
| `ACCESS_NETWORK_STATE` | install | install | install | install | install | install | install | install |
| `CHANGE_NETWORK_STATE` (max 30) | install: `requestNetwork` | install: `requestNetwork` | not granted: best-matching callback | not granted | not granted | not granted | not granted | not granted |
| `POST_NOTIFICATIONS` | no such permission; notifications on | same | same | runtime, asked in context | runtime | runtime | runtime | runtime |
| `ACCESS_LOCAL_NETWORK` | unknown, ignored; LAN open | same | same | same | same | same | ignored; LAN open (adb test mode only) | runtime; without it LAN through the tunnel fails, DNS at port 53 works |
| `HIDE_OVERLAY_WINDOWS` | no such permission; overlays stay | same | install: overlays hidden over Advanced | same | same | same | same | same |
| `GET_APP_OPS_STATS` | development: granted only over adb | same | same, and reads the call and wake-word operations too | same | same | same | same | same |
| `<queries>` MAIN/LAUNCHER | no effect: every app visible | launchable apps visible | same | same | same | same | same | same |
| Not requested: `QUERY_ALL_PACKAGES` | would change nothing | would add apps without a launcher | same | same | same | same | same | same |
| Not requested: foreground service | system binding keeps the network part | same | same | same (and not in Task Manager) | fallback would be `systemExempted` | same | same | same |
| Not requested: `RECEIVE_BOOT_COMPLETED` | always-on starts the VpnService at unlock and after updates | same | same | same | same | same | same | same |
| Not requested: `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | settings screen instead | same | same | same | same | same | same | same |
| Not requested: `CAMERA` | QR from a file (documents screen) | photo picker if updated, else documents | same | same | same | same | same | same |
| Guard: `BIND_VPN_SERVICE` | yes | yes | yes | yes | yes | yes | yes | yes |
| Guard: `BIND_QUICK_SETTINGS_TILE` | user adds the tile | same | same | `requestAddTileService` | and `PendingIntent` starts | same | same | same |
| Library: `…advanced.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | guards the app's runtime receivers | same | same | declared; platform flag used instead [unverified] | same | same | same | same |

## Allowlist for the build check (W1)

The check runs on Advanced's merged manifest, every variant, as `ManifestAllowlistCheck` in
`android/app/build.gradle.kts`, with one allowlist per edition (ADR 0045, decision 9). It fails on
anything not listed in Basic's allowlist or here.

`<uses-permission>`: Basic's allowlist, and exactly these:

```
android.permission.INTERNET
android.permission.ACCESS_NETWORK_STATE
android.permission.CHANGE_NETWORK_STATE        (android:maxSdkVersion="30" required)
android.permission.POST_NOTIFICATIONS
android.permission.ACCESS_LOCAL_NETWORK
android.permission.GET_APP_OPS_STATS
org.visadahyu.datapavan.advanced.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION
```

`<permission>` definitions, only this one, with `protectionLevel="signature"`:

```
org.visadahyu.datapavan.advanced.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION
```

`<queries>`: exactly the one MAIN/LAUNCHER intent above. Libraries can add `<queries>` too, so they are
checked like permissions.

Exported components: the launcher activity, which is the audit's (Advanced has one launcher entry); the PanicKit
responder, `org.visadahyu.datapavan.panic.PanicActivity`, in both editions, with no permission since any app may send a
trigger: it has no screen, reads nothing of the intent but its action, its sender and whether it was passed on, and
only the trigger app the user connected, pinned by package and signing certificate, can make it delete anything
([ADR 0047](0047-profile-for-phones-that-may-be-searched.md), decision 7; W9, part 1); the two tile services, guarded by
`BIND_QUICK_SETTINGS_TILE`, and the long press's activity for `ACTION_QS_TILE_PREFERENCES`, which reads nothing of its
intent and opens "Now" behind the phone's unlock and Advanced's lock (W9, part 2); from 0.2.1, the home-screen widget's receiver, which accepts nothing from the
intent and only redraws the network part's own numbers ([ADR 0046](0046-live-activity.md), decision 2 (b)); and
`androidx.profileinstaller.ProfileInstallReceiver`, guarded by `DUMP`. The build's list is `allowedExported` for both
editions, with `allowedExportedAdvanced` beside it for Advanced's own: the two tiles and the long press's activity (W9,
part 2). The VpnService is not exported and is guarded by
`BIND_VPN_SERVICE`.

Added by libraries: the `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` pair comes from androidx.core (the
1.17.0 AAR declares `${applicationId}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` as a signature
permission and requests it); androidx.core uses it for receivers registered as not exported below
Android 13 [unverified]. If a debug build ever gets an application ID suffix, the name follows it.
Basic's packaged release manifest (built 2026-11-08) shows only this pair and the
`ProfileInstallReceiver`; androidx.window adds two optional `<uses-library>` entries, which are not
permissions. WorkManager 2.10.0 would add `WAKE_LOCK`, `ACCESS_NETWORK_STATE`, `RECEIVE_BOOT_COMPLETED`
and `FOREGROUND_SERVICE`. Any such addition fails the build and is either removed with
`tools:node="remove"` and a comment saying why the library works without it, or added here by an
amendment.

## Consequences

- **The build check** of W1 is an allowlist over permissions, permission definitions, `<queries>` and
  exported components, not only a deny list.
- **What users read.** The privacy policy, the store texts and F-Droid's listing name the network part's seven
  permissions (one only on Android 10 and 11, one only on 17, one granted only over USB) plus AndroidX's internal one, and say
  that the network part can see the apps that
  have an icon, to name the user's tool and the apps the user picks, and keeps no list of them beyond
  the chain's own settings: the tool it last went through and the apps the user picked. Since W9's threat model's
  fixes it also reads, for Android 17's local-network rule, the grant of each package of an app that reaches the local
  network, which it sees through `QUERY_ALL_PACKAGES` whether or not the app has an icon. ADR
  0045's sentence (decision 4) stays true as written.
- **Requirements this ADR puts on the engine (W2, W3):** call `establish()` at once; give the tunnel a
  /32 and a /128 address with the rewritten address and the in-tunnel DNS address outside them; send
  the queries for the network's resolver (the fallback and local names, ADR 0042) through `DnsResolver` on
  the network under the tunnel; forward local-network flows only for apps that hold their own grant, and
  record refusals. The last is a release gate of 0.2.0 ([ADR 0041](0041-visibility-and-coexistence.md),
  decision 4), built in W9's threat model's fixes (M1, point 5 above).
- **Onboarding (W9)** asks for the local-network permission on Android 17 and says that each app still
  needs its own; asks for notifications in context; recommends always-on with "Block connections
  without VPN"; opens the battery settings and the vendor guides. As built in W9's part 2, onboarding asks the questions
  and starts the network part, and the setup checklist after it holds the local network, Private DNS, always-on, the
  battery settings with the makers' guides (`data/battery`) and the tiles ([VPN.md](../VPN.md), "Onboarding, the
  checklist and the tiles").
- **The threat model** (DESIGN §8) gets a line for Advanced's exported components: the launcher, the PanicKit
  responder, the two tiles and the long press's activity, the widget's receiver, and `ProfileInstallReceiver`.
- **Basic on Google Play** has no connection log, as ADR 0031 intends.
- **Without always-on,** the tunnel is off after a restart and perhaps after an update (open question 5).
- **A tool in a work profile or Private Space** cannot be chained: each profile has its own VPN, and
  Android 17 blocks loopback traffic across profiles [doc].
- **Planned amendments if the tests fail:** `<package>` entries, then `QUERY_ALL_PACKAGES` (question
  1); a `systemExempted` foreground service (2); `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` (8).
- **The sensor log and the optional mode:** [ADR 0060](0060-sensor-log-and-the-usb-grant.md), which adds
  `GET_APP_OPS_STATS` (item 7) and refuses `DUMP`.

## Open questions (device tests)

1. **Names.** With only the MAIN/LAUNCHER entry, on the A40 (Android 11) and emulators 11 to 17: does
   `getPackagesForUid` name v2rayNG, NekoBox, Hiddify, Orbot, WireGuard, MahsaNG and Oblivion; a tool
   whose launcher alias is disabled; and what share of the UIDs in W3's ten-app session the network part
   cannot name.
2. **No foreground service.** The network part stays up and every app's traffic flows: started by always-on at
   unlock on 10 to 17; over a 24-hour idle on the A40; through the A56 battery windows of W9; in Doze
   forced with `adb shell dumpsys deviceidle force-idle`; with its task swiped away; on Samsung after
   days without opening Advanced (sleeping apps).
3. **Local network on Android 17** (emulator, and a phone when one is available), with Advanced's grant
   denied: does TCP through the engine work once the tunnel has /32 and /128 addresses, and fail with
   the spike's /24; does the network part's upstream to a LAN host fail while DNS to the router at port 53 works,
   DNS over TLS to it fails, and `DnsResolver` works. For an app that targets 37 without the grant: do
   its packets to a LAN address enter the tunnel. How the network part reads another app's grant by UID, the
   implicit grant of apps targeting 36 or lower included. mDNS, SSDP and broadcast with the tunnel's routes.
4. **The tile** turns the tunnel on without a foreground service on 10 to 17, and opens the network screen when
   consent is missing. Answered for 11, 15 and 17 by `scripts/verify-onboarding.sh` (W9, part 2), run on those
   emulators before the push (CI's onboarding shard runs Android 15 only): the tap's `startService` starts it, the panel
   being shown; 10 is not in the onboarding shard.
5. **After an update without always-on:** does the tunnel come back, and could a `MY_PACKAGE_REPLACED`
   receiver (no permission needed) restart it without a foreground service.
6. **Unused-app hibernation** (Android 11 and later): does a running VPN count as use, or are
   `POST_NOTIFICATIONS` and `ACCESS_LOCAL_NETWORK` revoked after months without opening Advanced
   [unverified]. If so, onboarding opens the "pause app activity if unused" switch, which needs no
   permission. **Settled in W9, part 2** [code, device]: PermissionController's `HibernationPolicy` exempts no VPN app,
   always-on or not; a running app is skipped at each run. On the Android 15 emulator, with the job run by hand and a
   threshold of a second, a running tunnel was skipped, Advanced stopped was hibernated, and the user's switch off kept
   it. From 13 `POST_NOTIFICATIONS` is never revoked; on 17 `ACCESS_LOCAL_NETWORK` would be. The setup checklist reads
   the switch and opens it ([VPN.md](../VPN.md)).
7. **Android 10 and 11:** `requestNetwork` reports the network under the tunnel, not the network part's own VPN, and
   brings up no second network, on the A40 and an Android 10 emulator.
8. **The battery exemption** on Samsung: does it change anything for the network part; if it does, request
   `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` by amendment.
9. (Removed.)
10. **Other vendors** (a Pixel, a Xiaomi) for questions 1 to 4, the gap DESIGN §13.2 already names.

## Sources

All read on 2026-11-09.

Android documentation:

- Foreground service types: https://developer.android.com/develop/background-work/services/fgs/service-types
- Restrictions on starting foreground services from the background: https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start
- Task Manager and user stopping: https://developer.android.com/develop/background-work/services/fgs/handle-user-stopping
- Local network permission: https://developer.android.com/privacy-and-security/local-network-permission
- Local network definition: https://developer.android.com/privacy-and-security/local-network-definition
- `Manifest.permission` reference (`ACCESS_LOCAL_NETWORK`, `ACCESS_NETWORK_STATE`, `BIND_VPN_SERVICE`, `BIND_QUICK_SETTINGS_TILE`): https://developer.android.com/reference/android/Manifest.permission
- Apps visible automatically: https://developer.android.com/training/package-visibility/automatic
- Declaring package visibility: https://developer.android.com/training/package-visibility/declaring
- Notification permission: https://developer.android.com/develop/ui/views/notifications/notification-permission
- `VpnService` reference: https://developer.android.com/reference/android/net/VpnService
- `ConnectivityManager` reference: https://developer.android.com/reference/android/net/ConnectivityManager
- Quick Settings tiles: https://developer.android.com/develop/ui/views/quicksettings-tiles
- `TileService` reference: https://developer.android.com/reference/android/service/quicksettings/TileService
- Doze and App Standby: https://developer.android.com/training/monitoring-device-state/doze-standby
- Photo picker: https://developer.android.com/training/data-storage/shared/photo-picker
- Custom permissions risks (also cites CVE-2019-2200 and the February 2020 bulletin): https://developer.android.com/privacy-and-security/risks/custom-permissions
- Defining custom permissions: https://developer.android.com/guide/topics/permissions/defining
- Android 17 changes for apps targeting it: https://developer.android.com/about/versions/17/behavior-changes-17
- Android 17 changes for all apps: https://developer.android.com/about/versions/17/behavior-changes-all

AOSP source, tag `android-17.0.0_r1` unless marked "main":

- `ACCESS_LOCAL_NETWORK` definition: https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-17.0.0_r1/core/res/AndroidManifest.xml
- Visibility by intent and provider, exported components only: https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-17.0.0_r1/services/core/java/com/android/server/pm/AppsFilterUtils.java
- Force-queryable packages and visibility through a requested permission: https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-17.0.0_r1/services/core/java/com/android/server/pm/AppsFilterImpl.java and (main, 1cdfff555f4a) https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/core/java/com/android/server/pm/AppsFilterBase.java
- Grants re-checked when a permission's defining package is installed (main, 1cdfff555f4a): https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/core/java/com/android/server/pm/permission/PermissionManagerServiceImpl.java
- Network access in Doze for the bound-foreground-service state: https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-17.0.0_r1/core/java/android/net/NetworkPolicyManager.java
- VpnService bound with `BIND_FOREGROUND_SERVICE`; always-on start with a 60 s allowance: https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-17.0.0_r1/services/core/java/com/android/server/connectivity/Vpn.java
- Always-on restarted at unlock and after an update: https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-17.0.0_r1/services/core/java/com/android/server/VpnManagerService.java
- `getConnectionOwnerUid`, `LISTEN_FOR_BEST`, local prefixes per interface (VPN and cellular: own subnets only): https://android.googlesource.com/platform/packages/modules/Connectivity/+/refs/tags/android-17.0.0_r1/service/src/com/android/server/ConnectivityService.java
- The local-network check by socket UID and interface, system DNS exempt: https://android.googlesource.com/platform/packages/modules/Connectivity/+/refs/tags/android-17.0.0_r1/bpf/progs/netd.c

Other apps' sources:

- WireGuard Android (e7b3a3c11883): https://github.com/WireGuard/wireguard-android/blob/e7b3a3c11883/ui/src/main/AndroidManifest.xml, https://github.com/WireGuard/wireguard-android/blob/e7b3a3c11883/tunnel/src/main/AndroidManifest.xml, https://github.com/WireGuard/wireguard-android/blob/e7b3a3c11883/tunnel/src/main/java/com/wireguard/android/backend/GoBackend.java
- NetGuard (166df969c3ce): https://github.com/M66B/NetGuard/blob/166df969c3ce/app/src/main/AndroidManifest.xml
- PCAPdroid (135b32d77169): https://github.com/emanuele-f/PCAPdroid/blob/135b32d77169/app/src/main/AndroidManifest.xml
- RethinkDNS (07fe5373f8ae): https://github.com/celzero/rethink-app/blob/07fe5373f8ae/app/src/main/AndroidManifest.xml
- Mullvad VPN (95bc5f5cdeca): https://github.com/mullvad/mullvadvpn-app/blob/95bc5f5cdeca/android/app/src/main/AndroidManifest.xml
- Proton VPN (deb11fef4092): https://github.com/ProtonVPN/android-app/blob/deb11fef4092/app/src/main/AndroidManifest.xml
- sing-box for Android (a9e27320e8bf): https://github.com/SagerNet/sing-box-for-android/blob/a9e27320e8bf/app/src/main/AndroidManifest.xml, https://github.com/SagerNet/sing-box-for-android/blob/a9e27320e8bf/app/src/main/java/io/nekohasekai/sfa/bg/DefaultNetworkListener.kt

Library manifests (Google's Maven repository):

- androidx.core 1.17.0: https://dl.google.com/android/maven2/androidx/core/core/1.17.0/core-1.17.0.aar
- androidx.work work-runtime 2.10.0: https://dl.google.com/android/maven2/androidx/work/work-runtime/2.10.0/work-runtime-2.10.0.aar

This repository: [ADR 0012](0012-packet-engine.md), [ADR 0014](0014-v0.1-permissions.md),
[ADR 0024](0024-fake-copies-of-datapavan.md), [ADR 0045](0045-three-editions-of-one-app.md),
[ADR 0031](0031-datapavan-basic-on-google-play.md), [DESIGN.md §13.2](../DESIGN.md),
[VPN.md](../VPN.md), the [M2 spike](../spikes/2026-10-m2-access.md), the
[packet-engine spike](../spikes/2026-11-packet-engine.md), and Basic's packaged release
manifest under `android/app/build/intermediates/packaged_manifests/`.

## Amended by the maintainer on 2026-12-22: the tunnel starts again by itself

«بله، روشن شود» ("yes, let it start"), to the coordinator's proposal. This amendment was drafted with AI help.

**Why.** When the network part's process dies, or an update replaces Advanced, the tunnel is gone and every app goes out
directly, the ones sent through a tool or a WireGuard configuration among them. On Google's emulators of Android 12, 14
and 15 the tunnel did not come back within a minute after its process was killed, with Android's always-on VPN set; after an
update it came back in 1.7 to 1.9 s with always-on, and not at all without (`lab/handover`, run 51042026108). Read in AOSP (`Vpn.java`,
Android 10 to 16): Android starts an always-on VPN when it is set, at the user's first unlock and once its package was
replaced, never after a death; and not after an update either where it still takes the old tunnel for connected (added on 2026-12-23,
by a second reading). The network part asked Android for no start either (`START_NOT_STICKY`).

**What it does** (`Return.kt`).
- **After a death:** a second service of the network part's runs beside the tunnel's, in the same process and for as long
  (`Return.Keeper`). It is started, sticky and bound by nothing, so Android makes it again, about a second later, and it brings
  the tunnel back.
  - **Why the tunnel's own service cannot do it.** *Seen:* sticky as first built, it did not come back on Android 10, 12, 14 and
    15, with always-on or without (run 51065722188). *Read:* Android binds a VPN's service
    itself, and lets go of it as the tunnel's interface goes, before it knows that the process ended; it then no longer counts it
    among the services that ran there, and makes none again. That was traced first, in AOSP 12 and 15, by onixus/Rust-trustvpn
    ([pull request 12](https://github.com/onixus/Rust-trustvpn/pull/12), merged on 2026-10-04), and read by us in Android 10 and
    14 (`Vpn.interfaceRemoved`, `ActiveServices.serviceProcessGoneLocked`). A foreground service would be forgotten the same way,
    and shows a notification of its own. Reported to Google on 2026-12-22 ([issue
    599500888](https://issuetracker.google.com/issues/599500888)).
  - **On Android 10 to 13 it returns as it is made**, not at the start that Android tells it of after. *Seen:* on 10 and 12 the
    second service was made again after a second and ended 20 ms later, "due to app idle", and nothing came back (run
    51076539201); from its creation it brings the tunnel back on 10 and 12 too, after 1.5 to 2.4 s (run 51109419413). *Read:* where the app has no other process, these versions take it as idle the
    moment the new one begins, and end its started services before their start is told; from 14 on, not one just started
    (`OomAdjuster`, whose method is `updateUidsLSP` from 12 on). The service is made all the same, and its process stays.
  - **Each return starts it anew.** *Seen:* after a second crash within a minute Android 14 waited 30 minutes, not some seconds,
    and after a third 14 and 15 an hour (the same run). *Read:* Android counts a service's crashes in its record
    (`ActiveServices.scheduleServiceRestartLocked`, Android 10 to 16); a new record begins at one second, or at twice the age of a
    start that was not finished yet.
- **After an update:** a receiver that is not exported hears `MY_PACKAGE_REPLACED` and starts the service. Where Android lets
  no app start one from the background, as on Android 10 and 11, the app binds its own, which makes it too.
- **Where neither came:** the job that Android holds while the tunnel runs (ADR 0047, decision 7) goes with the tunnel's end, so
  one that runs with no tunnel says that nobody told its end. It is due twenty minutes after it was last made anew. It shows the
  notice first, and has the tunnel come back, unless the user saw it off meanwhile.
  - *Seen* on Android 15 in run 51109419413: the process crashed, and the new one crashed 0.9 s after it began, before its first
    line. Android made no third, and for 68 s, until the lab started the tunnel, nothing said that it was off.
  - *Read in that run's kept log* (corrected on 2026-12-23, after a second reading of Android's code): **it was not the rule that this record
    had named,** by which Android gives up a process that crashed twice within a minute. It says so in its log then, and shows no dialog
    (`AppErrors`, read in 15); here it showed one and said nothing of the kind. That rule forgets the first crash at each start that is not
    marked as the background's (`FLAG_FROM_BACKGROUND`), and a service's restart is not: it is met where a broadcast starts the process.
    From Android 12 on twelve crashes in twelve hours give a process up as well. Nor was a restart put off by 30 minutes, as after a second
    crash: Android writes down each one that it plans, and wrote none. What it had done: the second process ended before its service had
    begun in it, and the service went on waiting for a process that nobody started. As the lab opened the network screen 65 s later,
    Android made it in that new process, a second after it began, and it asked for the tunnel.
  - *Read,* the same: **in a process given up Android runs no job, on any version** (`JobSchedulerService`, which asks `isAppBad`; 10 to 17). So
    the job, then the network part's own, would not come in one, though in that run it was not given up.
  - So the job runs in a process of its own, `:returns`, which holds nothing else and lives for the job alone; a binding by the app
    itself makes the other good again. **That helps from Android 12 on.** On 10 and 11 the mark is the whole app's, so that one given
    up has no job at all until something is started for its user, as by opening it.
- **On a phone** (2026-12-24, a Samsung Galaxy A40 with Android 11, the lab's build of 0.2.2, `am crash` in place of a kill, which that phone
  refuses the app's own shell): the tunnel was away for 2.4 and 2.5 s after a crash, with every name as before, and for 12.2 s around an
  update. A crash before onboarding was done brought it back with every app held, which the screen says. A second crash within a minute
  had Android show its own window, "keeps stopping"; while that stood, the engine went on carrying. Once it was closed Android planned no
  restart, and the job of twenty minutes did what it is for: 17 min 58 s after the end it showed the notice and brought the tunnel back,
  in Android 11 too, whose mark on a process given up would have stopped it: this one had not been given up. "Now" said each time and why.
- **After the user's Off and On at once:** the stop ended the service with the start that waited, and the tunnel stayed off (seen on
  Android 10 in the same run). A stop now ends only the starts it has seen.
- Neither needs a permission, a foreground service or an exported component.
- **Not taken:** an alarm or a job as the first watch, which finds a death only at its next turn, minutes later; a binding held
  by the audit's process, which would have to live as long as the tunnel and is made again no sooner.

**Around an update, Android's own filter** (`TunnelRoutes`, `UpdateComing`; built on 2026-12-22). Android lets the apps
inside a VPN receive nothing but what comes from its tunnel, and leaves the VPN's own app out. Told of that app's own install while
its tunnel is up, it puts the app under the filter too: the network part's connections then get no answer, for every app, until the
phone restarts or another VPN was up in between. *Read:* it is so in the releases of Android 10 to 16 (`PermissionMonitor.onPackageAdded`; on 10
and 11 told by `ConnectivityService`), and no longer in 17; nothing an app may call lifts it. *A second reading, 2026-12-23, adds:*
- from Android 12 on this code is in a module that Google Play updates, so a phone of 12 to 16 may have 17's repair, and nothing says
  whether it has: the halves below are then made for nothing, at their cost;
- on 13 to 16 an install of Advanced that is told while its routes are in halves ends an older fault too, so that such a phone is well again
  after the next announced update; on 10 to 12 it stays;
- the other VPN must have Advanced inside it, and on 10 to 12 bring the filter itself, as one with a default route does;
- an Android 10 whose kernel has no eBPF has no such filter.

*Seen by others:* Mullvad reported it on Android 16 for several VPN apps, after 5 to
10 % of the updates ([issue 441315112](https://issuetracker.google.com/issues/441315112)). There are two ways into it:
- **The tunnel of before the update.** *Seen* in run 51109419413, with always-on: Android ended the process for the update, told
  itself of the install, and only then took the tunnel down, 1 ms later on Android 12 and 165 ms later on 10. The filter held
  Advanced, and none of 5 connections was answered. Which comes first is chance, so the same update passed in the same run without
  always-on; and nothing done after the update can help.
- **The tunnel of after it,** where Android tells of the install late: 2 to 14 s after the tunnel's start in three runs on Android 14
  ([CI flakes](../ci-flakes.md), "Known failures of Android"). Run 51076539201 on Android 12, where the filter held Advanced after an
  update, does not say which of the two it was.

**So below Android 17 the routes are in halves around an update:** 0.0.0.0/1 and 128.0.0.0/1, ::/1 and 8000::/1. They send every
address into the tunnel, as one default route each does, and Android sets the filter only for a VPN that has a default route: on 10 of
either IP version, from 11 on of both.
- **Before it:** Android tells every app of the sessions in which packages are installed (`PackageInstaller.registerSessionCallback`,
  no permission; from 13 on only those that can see the package, as Advanced sees itself). One in which Advanced would be installed has the
  running tunnel set up again with halves (`UpdateComing`):
  - *only of an installer that could update Advanced anyway:* the one that installed it, or one that holds the permission to install
    packages, as Google Play and Android's own installer do. Any other app may make such a session too, with no permission and
    nothing shown, and would else choose when every app in the VPN can be reached (the review of 2026-12-23);
  - *from when it is opened to be written,* not from when it is made, so that an update that waits for Wi-Fi costs nothing. Not
    only from its commit: Android tells of that without waiting for anyone, so nothing says that the setup would be over before
    the package is replaced;
  - *for an hour a day at the most,* all such sessions together, by the time since boot.

  Other sessions are kept in memory by their number alone. An update whose session names no package, as `adb install` makes one, or
  that comes from an installer of neither kind, keeps the chance above.
- **After it:** every tunnel set up within five minutes of an install or update, always-on's and the user's own among them.
- **Whole again** (amended on 2026-12-23): by one setup, for the routes alone, once five minutes have passed or the update is given up,
  whatever the screen does. It waits for five seconds in which nothing moved: for ten minutes, in any app; after that, where an app
  goes through a tool or a WireGuard configuration, in those alone. Until then it had been made at once where no app does, as if no
  other had anything to lose. An alarm of Android's asks for it, whose broadcast holds the phone awake for those seconds, so that
  it comes while the phone sleeps too.
- **How long at the worst,** where no quiet moment came: ten minutes after those five where no app goes through a tool or a
  configuration, and to the end of the hour after the update where one does. In the last half a minute of either the first still
  second will do. The bound is shorter where no app would go out past its tool: what the setup breaks off then may be a call, or an
  upload that cannot go on, but until it is made the network beneath can reach every app that listens. Before the update, the hour
  of the update itself.
- **The bound, as the maintainer accepted it on 2026-12-23:** "After an update the routes are whole again within a quarter of an hour on a
  phone in use, and within some two minutes more on one that sleeps; in deep sleep on Android 10 and 11 up to nine minutes more." Where an
  app goes through a tool or a configuration and no quiet moment comes, the hour above stands in place of the quarter.
- **Android's alarms come late,** by up to three quarters of the time they were asked for ahead (read in Android 10 and 16; by some
  three minutes on Android 14 in run 51343215397, the phone awake). Until then the ten minutes had counted from the late look, so that
  the end could come 19 minutes after an update. So on a phone that is awake the network part looks by itself as the five minutes are
  over; the ten count from then, whatever brings the first look, with forty seconds at the least left for a quiet moment; and the
  later alarms are asked for so much sooner. With that the end holds on a phone in use, and within two minutes on one that sleeps.
  In deep Doze Android 10 and 11 bring such an alarm once in nine minutes, so that it can come that much later there, while hardly
  anything on the phone moves. *Not taken:* an exact alarm, which from Android 12 on asks for a permission that a new install does
  not have from 14 on, and which comes no sooner in deep Doze on 10 and 11.
- **What it costs.** Each of the two setups lets apps out for a moment, as every one does (2 to 38 ms by run 51076539201), and can
  cut open TCP connections, though the engine keeps them all ([ADR 0044](0044-udp-mapping-and-budgets.md), unit 12b; not said here
  until 2026-12-23): an app's segment sent in that moment leaves on the network beneath with the tunnel's address as its source, and
  where something there answers it with a reset, the connection ends. The emulators' router does: all 30 such segments on Android 12
  in run 51343215397. In that run a connection whose app sent broke off in 11 of 24 setups on Android 12, 14 and 15 and in none of 8 on
  10, and one that rested in none of 7. How often a real network does is not measured. UDP sockets live on, less what they
  send in that moment, so that a call over UDP loses some hundredths of a second. While the routes are in halves, Android's filter is off for the apps too, and the network beneath can send them packets, as with no VPN:
  - *an app that listens on a port,* as one that shares files on the home network does, can be reached there, and **its answers leave
    directly, past the tunnel,** also those of an app sent through a tool: Android marks what comes in on a network, and the
    connection accepted from it, as no VPN's to hold (netd's `modifyIncomingPacketMark`, `tcp_fwmark_accept`; read in 10, 12, 14 and
    16). By whom: anyone who could reach the phone with no VPN, so on Wi-Fi who is on the same network, and where the phone has a
    public IPv6 address that nothing before it filters, any host on the internet;
  - *the connections that apps opened through the tunnel,* on Android 10 to 14, can be probed at the tunnel's own address: which are open,
    and segments forged into them, as in CVE-2019-14899 (encryption within them is not broken). By whom: who can put a packet on the phone's own
    link, on Wi-Fi the access point and who is on the same network, on mobile data the operator; no other host, since the address is
    private. Not on 15 and 16 (corrected on 2026-12-23, by a second reading): there Android itself drops what comes to a VPN's address by any
    interface but the VPN's, whatever its routes are (`updateIngressToVpnAddressFiltering`), on a kernel from 4.19 on, where no other
    network has that address and nobody switched it off from afar; a phone of 13 or 14 may have it by an update of the same module;
  - no app is made to send anything by it, and what it opens itself goes into the tunnel as before.
- **Not taken:** apps told by the engine to stop sending just before the setup, by a TCP window of zero, which would spare those
  connections and keep the segments off the network beneath: the engine would have to know each connection's last numbers, which it
  does not keep, and it is worth that only if a phone shows that real networks answer such segments. Halves for good, which would
  leave the apps open to that on every day; waiting for Android's word before the tunnel comes up, since no app is given it and the
  tunnel of before is not helped; `allowBypass`, which avoids the filter too, but lets
  any app pass the tunnel; an own app outside its tunnel, which the filter would not find, but the engine cannot do without ([ADR
  0012](0012-packet-engine.md)).

**Only where the tunnel was meant to run:**
- it ran in this boot, and the user did not stop it; and before an update its job is still there (`TunnelState.meantToRun`). Every
  end that the app knows of takes the job away, and so does a "Force stop" in Android's settings, of which the app is told
  nothing; a death and an update keep it (`JobSchedulerService`, read in Android 10, 12, 14 and 16). As first built, an update after a
  "Force stop" started the tunnel unless the network screen had been opened (the review of 2026-12-23);
- no other VPN took the slot: `VpnService.prepare` is not called, and Android gives a tunnel only to the app that holds it;
- onboarding is done, but after a wipe while the tunnel ran, where a death alone brings it back, with the wipe's copy or
  holding every app (ADR 0047, decision 7, amended the same day);
- with sealed settings that do not open, or were lost, after a death alone, and every app is then held as at any start (ADR
  0047).

A restart of the phone changes nothing: without always-on the tunnel stays off, as above.

**At most three starts in a row,** each about a second after the death. A row ends when the user or
Android's always-on VPN starts the tunnel, or when it ran for ten minutes. After the third the tunnel stays off, and one
notification says that Datapavan's VPN is off and that every app goes to the internet directly meanwhile, unless Android blocks
connections without a VPN.

**Whatever happens, a tunnel that was meant to run and is off is said.** The same notification is the first thing a process does
that Android makes again after a death, before it opens anything that could end it once more. Before the first start in a row it
makes no sound and goes as the tunnel is up; before the next ones it sounds, and goes once the tunnel ran for ten seconds; and never
before the second service runs again beside the tunnel, which would tell the next death. It is shown too where a running tunnel
could not be set up again, and where an update ended the tunnel and the sealed settings do not open. From Android 13 it needs the
user's leave for notifications. The count is on the disk, or, while the sealed settings do not open and after a wipe, in the job.

**What is kept:** the starts in a row, one number, beside the boot the tunnel last ran in, which was kept already
(`network_state`, sealed; ADR 0047), with no time and no cause; and whether Android took the
running tunnel's job. A wipe takes all three.

**What stays.** Apps go out directly until the tunnel is back: some seconds, which `lab/handover` measures on each version. Android
spaces the restarts of all apps' services by ten seconds, and from 13 on waits longer while memory is short, so this one may wait its turn. A
"Force stop" in Android's settings is the user's own stop, and nothing starts after it. A process that dies twice before its first
line runs says nothing until the job does, some twenty minutes later, and later still where Android holds back the jobs of an app
it gave up. Phones whose makers end background apps in ways of their own are not measured.

**Where that filter holds Advanced all the same, the user is told once in a run of the tunnel: "This phone needs a restart"**
(`OwnFilter`, the engine's `own_filter`; the maintainer, 2026-12-23). An update that kept the chance above cuts every app off until the phone restarts, and from
the outside that looks like any network without an answer. The phone alone is asked:
- **How.** The network part sends three datagrams to the all-hosts group, with a time to live of 0, by a socket on the network beneath. The
  kernel gives a copy back to that socket by the network's own interface, and lets none out (`ip_mc_output`, `ip6_finish_output2`). The filter
  drops the copies by their interface, and the socket counts what was dropped. A fourth datagram goes by the loopback, which the filter
  lets through: it brings the count, and shows that the socket works. *Read* in Linux 4.9 and 6.12 and in Android 10 to 16, and tried on
  Linux 7.3 with a filter that does the same.
- **What counts as a yes:** all three missing and counted as dropped, on a socket that works, twice in a row, two seconds apart. One
  wrong yes costs a restart for nothing. What cannot be told is not said: with no network it waits for one, and where IPv4 says nothing it asks
  by IPv6.
- **When:** ten seconds, one minute and six minutes after a start of the tunnel, below Android 17, until the phone's first restart after an
  install or update of Advanced, be it weeks later: a user who turned the VPN off for the fault has no notice any more; and wherever the
  notice of a run before still stands.
- **The notice** names nothing that the user chose, so ADR 0047's profile does not silence it, as it does not that of [ADR
  0066](0066-android-10s-lost-descriptors.md). After a wipe none comes. It goes with the tunnel, or once the phone says no. Swiped away, it does
  not come back in that run of the tunnel. From Android 13 it needs the user's leave for notifications, and without it nothing says it.
- **Not taken:** whole routes at once on a phone that has 17's repair by its module. This test alone could tell, by a no after an install that
  Android told of with the routes whole; but to find out takes the very risk that the halves avoid, and no app is told when Android has
  heard of an install.

**A connection that an app opened while the tunnel was off** goes on after it is back (run 51109419413, Android 10, 12, 14 and 15): an
open UDP socket's datagrams go through Advanced like the app's others. A TCP connection opened in the last moments stalled, since
the tunnel knows nothing of its beginning; what the app wrote into it waited, and left directly where TCP tried again while the
tunnel was off the next time.
- **Since 2026-12-23 the engine resets it at its next segment,** and the app opens a new one, through the tunnel. An app that only
  waits for an answer in it goes on waiting until it sends again. Android ends the apps' connections as a tunnel comes up, and an app that
  opens a new one at once can still find the way past it. How often other apps do is not measured: the lab's opens its next one within
  some milliseconds.
  - *Seen* without the reset: at the end of 7 of 27 cases on Android 12 (run 51351879651) and of 8 of 30 on 15 (run 51357545187), without an
    answer for up to 105 s, the case's own end.
  - *Seen* with it: at the end of none of 32 cases on each version of run 51376852176, in at least 19, 20, 22 and 21 of which, on Android 10,
    12, 14 and 15, the app had opened one so. Seen on emulators of Android 10, 12, 14 and 15, not on 11, 13, 16, 17 or a maker's phone; and by
    IPv4, which is all that the lab's app speaks: by IPv6 it is tested in the engine alone.
- **What else the engine does not know at a start** (read in the engine): the connections of the tunnel before, after a death or for
  another list, which come from the tunnel's address and were reset already ([ADR 0044](0044-udp-mapping-and-budgets.md), unit 12). None of them
  could go on, since the engine that held them is gone. After a change of the tunnel's addresses nothing is left to reset: once the old address
  is gone the phone sends nothing more of the connections on it (tried on Linux 7.3), and Android ends them itself (ADR 0044, "What netd does").

**The check** (`lab/handover`, always-on off and on): the tunnel comes back by itself after a death, after an update, after Off and
On at once, and by the job where the second service is gone or Android gave the network part's process up; its routes are in halves
once an update is announced; it stays off after the user's stop and a death, after a "Force stop" and an update, while the
lab's own VPN holds the slot through a death and an update, and where that VPN takes the slot before the tunnel is back; in a crash
loop it comes back three times, and then the notification stands; no notification says that the VPN is off once it is on again;
and after the first install, each update and the setup that makes the routes whole, the app that Advanced passes on is answered
and Android's filter does not hold Advanced. In every case nothing leaves outside the tunnel from 1.5 s after it is back to the case's
end: so it was on Android 10, 12, 14 and 15 in runs 51109419413 and 51171190050, judged again by this rule. An app with no permission
that keeps a session open in which Advanced would be installed halves nothing; and the routes come to be whole by the network part's
own alarm. Since 2026-12-23 it shows too that this setup waits while an app sends, with an app routed and with none, that it comes at
the end of its time all the same, and that a connection that rests lives through it, once by the network part's own five minutes.
In run 51343215397, on Android 10, 12, 14 and 15, such a session halved nothing, and the tunnel stayed off after a "Force stop",
Advanced's launcher alone and an update; the routes came to be whole by themselves on 10, 14 and 15, and on 12 not in the lab's
time, since an app of the case before had gone on sending; with the wait counted anew they did on all four, some five minutes after
the update (run 51357545187). And it brings Android's fault on purpose, by the broadcast of an install that root sends, and on Android 10,
where that brought no filter, by the rule itself, which root gives netd: the network part's own test must say no before and yes after, the
notice must show, after each update the test must say what Android's own map says, and none of its datagrams may leave the phone. So it was
in run 51376852176: seen on emulators of Android 10, 12, 14 and 15, not on 11, 13, 16, 17 or a maker's phone.
