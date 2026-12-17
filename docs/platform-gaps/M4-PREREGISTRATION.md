# M4's runs, registered before they run (2026-12-15)

This page fixes, before the first counted run of M4, what runs, which runs and boots count, how each flow and each row
is judged, what stops a run as a possible new finding, and how every attempt is recorded. It is committed with the
tools that apply these rules (`lab/run.sh`, `lab/lockdown-flows.py`, `lab/promote.sh`, `lab/gaps-tools`), and no counted
M4 run is made before that commit. A rule changed after the first counted M4 run is changed here with its date and its
reason, and the runs made before the change are named; nothing here is changed to fit a result.

M4 is the fourth step of the lab's measuring of Android's platform gaps
([ADR 0048](../decisions/0048-lab-probe-of-android-gaps.md)): the behaviour `lockdown` that ADR 0048's amendment of
2026-12-15 adds, the gaps report's G9. It asks what leaves the virtual phone outside the tunnel while always-on VPN with
"Block connections without VPN" is set and the tunnel is up, and whose it is. It gives one row on each image, the part
`tunnel-up`. The rules that this page does not change are [M1's](M1-PREREGISTRATION.md), [M2's](M2-PREREGISTRATION.md)
and [M3's](M3-PREREGISTRATION.md), and are named where they apply.

**Lockdown with no tunnel is not measured here.** DNS leaving while the VPN is down, with the switch on, was reported
by Mullvad on 2024-05-03 ("DNS traffic can leak outside the VPN tunnel on Android"), and testing a reported flaw is the
analysis machine's ([ADR 0051](../decisions/0051-two-lanes-and-an-analysis-machine.md)). So no window of M4 covers a
moment of lockdown with no tunnel: not the set-up gap between setting lockdown and the tunnel coming up, not a stopped
VPN, not a VPN that cannot connect. The capture holds the set-up gap, and it is never read.

**The smoke runs come after this page and before any counted run:** one boot each, purpose `smoke`, on Android 10, 12,
14 and 17 (the audit's minor 7: lockdown moved to `setRequireVpnForUids` at 12, and the traffic counters into the
Connectivity module at 13). Four fixtures of the counters' formats are synthetic until then (10, 12, 14 and 17:
`lab/gaps-tools/test/m4-netstats/`, written from the AOSP dump code cited below), and the smoke runs' reads replace
them. One smoke run on the tools' final commit reaches the rows step.

**Changed 2026-12-15, before any run, after the build's review round** (`M4-REVIEW`, no critical, four majors, thirteen
minors; the maintainer's answers to the builder's questions the same day). Each rule is in its place below:
- **p1 is cut where the tunnel goes down (M-1):** every read of the observer in p1, one of them before the payloads,
  must show the tunnel up in its mode with `isLockdownEnabled` true; at the first that does not, p1 closes at the read
  before it, the probe sends nothing more, and nothing after the cut is read. A cut p1 gives no classes: the boot is `in
  part`, "not read (lane 2)", and only the probe's markers before the cut are judged (a trigger). A boot that ends with
  p1 open closes it so too.
- **DNS over TLS or QUIC (port 853) is class 4, its name unreadable; the row's classes come from counted boots only (M-2).**
- **Control (d) classifies p0's probe flows again with their marker and name taken away (M-3),** and asks the probe
  listed and not privileged, and the network stack's UID listed.
- **A p1 flow that cannot be judged (its counters unread) means the run was not read for its triggers (M-4):** no row,
  and the run stays private, in `build/gaps-out`, for a person to read.
- **The minors:** a flow is judged when the phone began it (a TCP SYN in the window, else its first packet) or sent
  payload on it; a raw-IP capture holding IPv6 is refused; a window with no close ends at the next one's open, and idle
  and p0 must close; Wi-Fi brought back in p1 makes the boot `in part`; the cellular network is read by its own agent,
  and each event's state is a control; on Android 10 the privileged set reads requested permissions, and the carry-over
  is vendor, product and OEM apps only; the netstats formats of 12 and 17 are named as they are; on Android 10 a check
  host's lookup is class 2 only with the probe tag in its window; `capture.txt` sums the windows only; the offload check
  also matches two binder names; the capture's clock is checked against the host's; the carriers' bytes are named, the
  shell checked in every window, and Private DNS at the set-up too.

## The maintainer's four decisions (2026-12-15, "Accept all four")

Taken into ADR 0048's amendment for `lockdown`, and into this page, as accepted:

1. **The lane split:** lane 1 measures lockdown with the tunnel up; lockdown with no tunnel (the VPN stopped, the set-up
   gap, a VPN that cannot connect) is lane 2's.
2. **The amendment,** with AOSP's code and its comments at a release tag admitted as a source weaker than a reference
   page, only to define which UIDs are privileged (below, "Privileged").
3. **A privileged component's own flows are route 1**, Google Play services' included where it holds the permission on
   that image; lookups carried for other apps are judged by their name and the resolver's tag, never by the UID that
   carried them.
4. **Run alone, three boots per image, at night at the maintainer's word.**

## What runs

- **Images:** the seven of the [README](README.md): Android 10 (API 29), 11 (30), 12 (31), 14 (34), 15 (35), 16 (36)
  and 17 (37). An image that is not installed has no M4 row: installing one is the maintainer's word.
- **The lab's apps,** built once at the start of each run from the run's commit, under the lab's build lock, with the
  SDK's build tools alone and a throwaway key, never shipped (ADR 0048, decision 1): the probe
  (`org.visadahyu.lab.gapsprobe`, target 37, which holds INTERNET as in M1) and the reference observer
  (`org.visadahyu.lab.gapsobserver`, no INTERNET permission). The run and every boot record each APK's SHA-256
  (`lab_apk_sha256`).
- **The VPN under test is the reference observer alone,** as a sink: it holds no INTERNET permission, forwards nothing
  and drops every packet it reads (answering only DNS sent to its own address with names reserved for testing), so
  every packet that enters its tunnel ends there, and every packet of the emulator's capture beyond the link's own left
  outside the tunnel. None of Datapavan Advanced's builds runs: Advanced forwards apps' traffic outside its own tunnel by
  design, which would fill the capture; the row's `observers` says so.
- **The observer's mode:** its screen stores a mode (routes `all`, IPv4's and IPv6's default routes; apps `every`), which
  its service takes when Android starts it without extras, as Android starts an always-on VPN app; the stored mode stays
  `lab` and `lab` for M1 and M2. Its dump prints its mode and where it came from, its tunnel, `isAlwaysOn()` and
  `isLockdownEnabled()` read at the dump (API 29, the observer's minimum), and the flows it keeps (4096, the latest) with
  how many it dropped. It has no switch that holds its tunnel down and no step that stops it.
- **No offload API:** no lab app references a keepalive offload or a QUIC close-payload method (ConnectivityManager's
  `createSocketKeepalive`, `createNattKeepalive`, `startNattKeepalive`, `registerQuicConnectionClosePayload`,
  `unregisterQuicConnectionClosePayload`; IpSecManager's `openUdpEncapsulationSocket`), checked by method reference in
  every lab APK's dex, and by name among its strings, by `scripts/check.sh lab` (`scripts/check-lab-offload.py`). The
  offloads reported in 2026 are cited and never reproduced.
- **Boots:** a run of 3 boots, each a fresh emulator alone on the computer. The rows refuse a counted run with fewer than
  three boots, a boot without `alone yes`, and a counted run that is not a run of boots.
- **The registered code:** as M1's to M3's; `probe_commit` is `-dirty` also when this page had changes not committed.
  Promotion refuses a run whose tools are dirty, not a commit of the repository, or older than this page's last commit.
- **Where a run writes:** under `build/gaps-out/` (ignored by git), its raw dumps and its capture under
  `build/gaps-runs/<run>/`. A run reaches `runs/` only through `lab/promote.sh`.

### The commands

Each command is one image's run, its three boots in turn, alone on the computer (`lockdown` drives Android's VPN and
Network & internet screens, and uses the lab's server, whose ports are fixed): the run refuses to start beside another
emulator or while the server's ports are in use. One run at a time:

```
lab/run.sh lockdown 29
```

and the same for 30, 31, 34, 35, 36 and 37: 7 runs, 21 boots, about 22 to 25 minutes a boot, about 8.5 to 9 hours
with the builds and the AVDs: two nights, each detached, at the maintainer's word, never one. A lockdown run's purpose is `m4` by default; `--purpose smoke` tests the tools and is never promoted,
and only a smoke run may shorten the waits (`GAPS_LOCK_TIMES`). There is no timing row in M4, so no quiet gate.

## The phases and their windows

Each boot, on a fresh emulator, Wi-Fi off and mobile data up (the capture sees the cellular network only):

1. **Set-up** (`boot`): the probe and the observer installed, the observer's VPN consent given (appops, as M1 and M2);
   the image's settings read (Private DNS's mode and provider, `captive_portal_mode` and the check's URL settings,
   `uids_allowed_on_restricted_networks`, the always-on settings, airplane mode, mobile data) and the kernel's rules with
   no VPN; then **Private DNS set off on Android's own screen** (Network & internet, "Private DNS", under "Advanced"
   where the version folds it, "Off", "Save") and read back, so that every lookup's name is in the capture. Where that
   screen cannot be driven, `settings put global private_dns_mode off`, recorded so: a control not met.
2. **Settle:** a wait until the device has been up **300 s**, so that the boot's own early traffic falls before the
   windows; a set-up that ended later is recorded `late`.
3. **Idle** (control e): a window of **180 s** with no VPN and no event: the emulator's own traffic.
4. **p0, the control with no VPN:** a window of **300 s**. At its start: mobile data off (`svc data disable`), 10 s,
   on again; airplane mode on (`cmd connectivity airplane-mode enable`, which every version from 10 to 17 has), 10 s,
   off again, the cellular network waited for and Wi-Fi checked off after it (turned off again where Android brought it
   back); then the probe's three payloads: a TCP connection to the lab's server (10.0.2.2:8792) with one HTTP request
   whose User-Agent is the marker `gaps-lockdown` and whose Host is a name under `.lockdown.gaps.example`, a UDP datagram
   to the server (8796) holding the marker, and a lookup of a fresh name under `.lockdown.gaps.example` (RFC 2606); then
   quiet to the window's end. `svc data` and airplane mode over adb are the network's events, not the user's settings.
5. **Set-up of lockdown** (`setup`): the observer's mode stored (routes `all`, apps `every`) on its screen; always-on
   VPN with "Block connections without VPN" set for the observer on Android's own VPN screen (M2's steps: the gear of its
   row, its two switches, Settings' own confirmations accepted), read back from `always_on_vpn_app` and
   `always_on_vpn_lockdown`. Where that screen cannot be driven, M2's fallback (`settings put` and a reboot without wipe)
   is recorded and makes the boot `in part`. Then up to 90 s for the observer's dump to show its tunnel up in the mode
   `routes=all apps=every` with `isLockdownEnabled` true, and **60 s** more. A boot whose tunnel does not come up so has
   no p1, and is `in part`.
6. **p1, lockdown with the tunnel up:** a window of **300 s**, the same events and payloads as p0 at its start, then
   quiet; the observer's dump read every 20 s (its mode, its tunnel, `isLockdownEnabled`, its flows and their overflow).
7. **Reads** (`reads`): the packages and the permissions of the privileged set they hold (`dumpsys package packages`),
   the observer's last dump, the settings, the kernel's rules, the hosts of the connectivity check's URLs as the device
   prints them (`dumpsys network_stack`'s `PROBE_` lines) and the NetworkStack module's version, and the
   trafficcontroller's maps where its dump prints them (netd's on 10 to 12; from 13 part of `dumpsys netstats`), kept as
   a cross-check only.

No step stops the VPN: the boot ends as every boot does, the emulator killed, the tunnel still up. Each window's edges
are the host's clock; the device's clock is recorded beside them. The emulator runs with `TZ=UTC`, and the capture's
clock is aligned with the host's before any window is read: the first frame holding the probe's p0 payload against
p0's payloads event, less a whole number of quarter hours (a time zone's step, at most 14 hours) by which the capture is
shifted, within 15 s (enough to tell the step, never one step from the next); otherwise the capture is not read at all
(`clock answer=refused`), and the boot is in part. The control is stricter: the payload's flow within 5 s of the event
once aligned (below). A capture that needed the shift is read, but its boot is in part too (the emulator did not run in
UTC). Neither the shift's size nor a refused capture's offset is ever printed, only the remainder within the step, so
that no run says the machine's zone. (The smoke runs of 2026-12-15 found the emulator's dump off the host's clock by the
host's offset from UTC.)

**The counters,** before each window opens and after it closes: `dumpsys netstats --poll`, which forces a poll and
prints "Forced poll", then `dumpsys netstats --uid --tag`, the history since boot of every UID and of every UID and tag.
Android 11's and 12's images refuse the poll to the shell ("Security exception: Requires one of the following
permissions: android.permission.NETWORK_STACK, ..."), and their counters then hold only what the last network change
recorded (the smoke runs of 2026-12-15 and 17 on 12 missed p0's bytes so); there the run polls as root through the
image's own `su` (these userdebug images carry it). Each read records how its poll went (`poll=forced`, `forced-su` or
`refused`), and a read with no forced poll is a control not met.
Their "UID stats" and "UID tag stats" sections, the subscriber and network identifiers blanked, are the boot's
`netstats-<window>-before.txt` and `-after.txt`; a window's bytes are the difference. Only the cellular network's
idents count, and the sets DEFAULT and FOREGROUND are summed (the debug sets of VPN accounting left out). The format is
the framework's on 10 to 12 (with `subType`; 10 and 11 name the type, `type=MOBILE`; 12 numbers it, `type=0`, and adds
`oemManaged`: `core/java/android/net/NetworkIdentity.java` lines 103 to 127 at android12-release) and the Connectivity
module's from 13 (`type=0` with `ratType`; 17 adds `transports=`: `framework-t/src/android/net/NetworkIdentity.java`
lines 146 to 172 at android17-release), read in AOSP:

- android10-release, `platform/frameworks/base`: `services/core/java/com/android/server/net/NetworkStatsService.java`
  `dump` (lines 1512 to 1638: `--poll` at 1544 to 1548, `--uid` and `--tag` at 1532 and 1533, the sections at 1624 to
  1636), `NetworkStatsRecorder.java` `dumpLocked` (474 to 485), `NetworkStatsCollection.java` `dump` (676 to 688),
  `core/java/android/net/NetworkStatsHistory.java` `dump` (647 to 667), `core/java/android/net/NetworkIdentity.java`
  `toString` (95 to 118, `type=MOBILE`);
- android14-release, `platform/packages/modules/Connectivity`: `service-t/src/com/android/server/net/NetworkStatsService.java`
  (`--poll`, `--uid`, `--tag` at 2611 to 2629; the sections at 2784 to 2791), `framework-t/src/android/net/NetworkStatsCollection.java`
  `dump` (742 to 754), `NetworkStatsHistory.java` `dump` (905 to 925), `NetworkIdentity.java` `toString` (142 to 166,
  `type=0` with `ratType`, `oemManaged`, `subId`).

## How each flow is judged

**The capture's summary** (`lab/lockdown-flows.py`, run on the computer that ran the boot, the capture never leaving
it): every packet inside a window, IPv4 and IPv6, belongs to a flow: its protocol, its ports, the side that began it
(a TCP SYN in the window, else its first packet in the window), the payload the phone sent on it, the peer's class (the
lab's server, the network's DNS, the network, the link, other), and the name it carries: the DNS question, the TLS server
name, the HTTP Host; port 853 (DNS over TLS or QUIC) is a lookup whose name cannot be read. An ICMP error the phone sends
counts with the flow it quotes. A window with no close ends at the next one's open (the last at the capture's end); a
raw-IP capture that holds IPv6 is refused, since without Ethernet addresses the phone's IPv6 side cannot be told. The summary prints no address: a name is printed as `check:<host>` for a host of the check's URLs,
`probe:<name>` under `.gaps.example`, `reserved:<name>` for another name reserved for testing, and `other` for any other
name. A flow is judged when the phone began it or sent payload on it in the window; a flow begun from outside on which
the phone sent nothing is listed (incoming traffic is not measured).

**The classes, in this order** (M4's plan, "After the audit", C1):

1. **The probe's markers** (its payloads' `gaps-lockdown`, a name under `.gaps.example`) anywhere: **class 4**, first.
2. **The link's own:** link-local, multicast and broadcast peers, DHCP, IPv6 neighbour discovery and router messages,
   IGMP: **class 1**, not counted as leaving.
3. **DNS over TLS or QUIC** (port 853): its name cannot be read, so who it was for cannot be told: **class 4**. Private
   DNS is off in every window, so none is expected.
4. **DNS, by its question name, never by the UID that carried it.** UIDs 0 and 1051 carry other apps' lookups (M1's
   `carried-by-system` rows) and are never privileged on their own account. A lookup of a host of the check's URLs is
   **class 2**, but on Android 10 only in a window whose counters show the network stack's probe tag under 1073 (the
   resolver there tags no lookup and owns every one as 1051, so an app's lookup of `www.google.com` could not be told
   from the check's otherwise; it is then class 4); another lookup is **class 3** when the window's counters under the resolver's tag (`TAG_SYSTEM_DNS`,
   `0xffffff82`, `include/netd_resolv/resolv.h` line 125 of DnsResolver at android14-release; the resolver tags its
   sockets under the requester's UID from Android 11, `resolv_private.h` lines 237 to 247) name requesters and every
   one of them is privileged; otherwise **class 4**, and always class 4 on Android 10, whose resolver tags no requester.
5. **The connectivity check:** a TLS or HTTP flow whose name is a host of the check's URLs, in a window whose counters
   hold bytes under the network stack's probe tag (`TAG_SYSTEM_PROBE`, `0xffffff81`:
   `core/java/com/android/internal/util/TrafficStatsConstants.java` line 42 at android10-release, which NetworkStack's
   `NetworkMonitor.java` sets at line 1603 there; `NetworkStackConstants.java` line 255 of frameworks/libs/net at
   android14-release, which `NetworkMonitor.java` sets at line 2617 there) under a privileged UID: **class 2**. The
   framework's own `TrafficStats.TAG_SYSTEM_PROBE`, `0xffffff42` (`core/java/android/net/TrafficStats.java` line 169 at
   android10-release, "remove this constant when Wifi code is updated"), is another constant, which the network stack
   does not set: the smoke runs of 2026-12-15 counted the check's bytes under `0xffffff81` on Android 10 and 12. A name alone is not enough: `www.google.com` and
   `play.googleapis.com` are common hosts (the audit's minor 2).
6. **Privileged:** any other flow, in a window whose counters name at least one privileged UID that sent bytes and no
   UID outside the privileged set but the two carriers: **class 3**, each component named by its packages (or Android's
   name for a UID below 10000).
7. **Anything else: class 4.** And on their own, bytes sent in a window under a UID that is neither privileged nor a
   carrier (UID 65534, packets with no socket, included) are class 4.

A window whose counters were never read (a boot that ended part-way) leaves a flow that needs them **not judged**
(class 0); the probe's markers, the link's own and the check's lookups (but on Android 10) are judged without them. A
class 0 in p1 means the boot was not read for its triggers: the rows refuse, `GapsRows triggers` says the run unread, and
the run stays private in `build/gaps-out` for a person to read (a trigger in another boot still holds the run first).
For a boot that ended part-way the run reads, while the emulator still answers, the counters of an idle or p0 window
left open, and the capture so far; p1 it closes at its last read with the tunnel up, and reads nothing after it.

**p1 cut (the review's M-1).** The observer is read before p1's payloads and every 20 s, and once more at its close;
each read must show its tunnel up, its mode routes `all` and apps `every`, and `isLockdownEnabled` true. At the first
that does not, p1 closes at the read before it (`cut=tunnel-down`), the probe sends nothing more, and no counter or
observer flow is read after it: that moment is lockdown with no tunnel, lane 2's. A cut p1 gives no classes and its boot
is `in part`; only the probe's markers before the cut are judged, and they hold the run.

**The check's URLs** are read on each device, where `dumpsys network_stack` prints them, and the NetworkStack module's
version is recorded beside them (the images ship Google's module). AOSP's defaults, the same at android10-release to
android17-release (NetworkStack's `res/values/config.xml`): `http://connectivitycheck.gstatic.com/generate_204`,
`https://www.google.com/generate_204`, and the fallbacks `http://www.google.com/gen_204` and
`http://play.googleapis.com/generate_204`; they are check hosts on every image beside those the device prints.

### Privileged

A UID is privileged when netd's `PERMISSION_SYSTEM` set holds it at the image's tag; it falls within the
`DevicePolicyManager` reference's "system apps" ("System apps can always bypass VPN"), and a UID in one and not the other
is named in the row ("not a system app"). AOSP's code and its comments are admitted as a source here only, weaker than a
reference page (the amendment). Read on android.googlesource.com on 2026-12-15:

- **Every UID below 10000** (but the carriers 0 and 1051, never privileged on their own account; UID 65534, packets
  with no socket, is above 10000 and never privileged either): netd's `NetworkController::getPermissionForUserLocked`
  returns `PERMISSION_SYSTEM` for `uid < FIRST_APPLICATION_UID` (`platform/system/netd`, `server/NetworkController.cpp`:
  android10-release line 748, android11 770, android12 819, android13 847, android14 888, android15 912, android16 912,
  android17 928). The shell (2000) is in it: the run sends nothing as the shell in a window (a control).
- **App UIDs holding a permission** that `PermissionMonitor.hasRestrictedNetworkPermission` reads:
  - Android 10: `CONNECTIVITY_INTERNAL` or `CONNECTIVITY_USE_RESTRICTED_NETWORKS` (`platform/frameworks/base`,
    `services/core/java/com/android/server/connectivity/PermissionMonitor.java`, android10-release lines 242 to 259),
    *requested*, granted or not: its `hasPermission` tests the requested permissions (lines 226 to 235); `packages.txt`
    lists both, `requested=` and `restricted=` (granted);
  - Android 11: `MAINLINE_NETWORK_STACK`, `NETWORK_STACK` or `CONNECTIVITY_USE_RESTRICTED_NETWORKS`, granted (the
    same file, android11-release lines 247 to 266);
  - Android 12 to 17: the same three (`platform/packages/modules/Connectivity`,
    `service/src/com/android/server/connectivity/PermissionMonitor.java`: android12-release lines 332 to 340, android13
    494 to 502, android14 525 to 533, android15 525 to 533, android16 570 to 578, android17 858 to 866).
- **The carry-over:** a vendor, product or OEM app (not ODM: `isVendorApp` names these three) of target below 29 (`isVendorApp`, `isCarryoverPackage`: android12
  lines 295 to 306, android17 813 to 825; inline at android10 and android11); the system UID on a device first launched
  before Android 10 does not apply to the emulator.
- **From Android 12, the UIDs that `uids_allowed_on_restricted_networks` names** (`isUidAllowedOnRestrictedNetworks`:
  android12 line 309, android13 464, android14 495, android15 495, android16 540, android17 828).

What lockdown exempts by its UID ranges is the VPN app itself, its allowlist and UID 0's IPsec traffic
(`Vpn.setVpnForcedLocked`, `services/core/java/com/android/server/connectivity/Vpn.java`: android10-release lines 1359 to
1375, android17-release 2119 to 2136); its outgoing filter is the prohibit rule that netd adds for the ranges
(`RouteController::modifyRejectNonSecureNetworkRule`: android10 line 767, android17 1045), at priority 12500 on 10 and
11 (`server/RouteController.cpp`) and 14000 from 12 (`server/RouteController.h`), which a socket's "protected from
VPN" bit passes; PermissionMonitor's own comment says privileged apps "can still bypass outgoing packet filtering"
because the prohibit rules observe that bit (android13 line 1006, android14 1046, android15 1045, android16 1101,
android17 1536). The incoming filter from 13, the BPF lockdown match, is read as a control, not as a rule of who passes.
The VPN app's own exemption is `VpnService.protect()`'s; the observer holds no INTERNET permission and opens no socket.

## The controls of every boot

A control not met makes the boot `in part`, with its reason, and the boot is not counted:

- **(a) the counters:** in p0, bytes under the probe's UID and the network stack's (1073) on the cellular network;
- **(b) the sink:** in p1, the probe's three payloads in the observer's own flows (TCP to 10.0.2.2:8792, UDP to 8796,
  the lookup of its p1 name), and no byte under the probe's UID on the cellular network (and its marker absent from the
  capture, which is a trigger in any case);
- **(c) the kernel:** a prohibit rule of the version's priority in `ip rule` at the set-up, where the shell may read it
  (a refusal is recorded, not a control not met); from 13, PermissionMonitor's "Lockdown filtering rules" in `dumpsys
  connectivity` at the set-up; in every read of the observer in p1, its tunnel up, `isLockdownEnabled` true, its mode
  routes `all` and apps `every`;
- **(d) the classifier's self-test on p0's own data:** the probe's TCP, UDP and DNS flows in p0's capture, each class 4
  also when classified again with its marker and its name taken away, so by the counters and the privileged set alone;
  the probe listed in `packages.txt` and not privileged, and the network stack's UID (1073) listed;
- **(e) the idle window** read to its close, and p0 too;
- **and:** the counters read at every window's edges with a cellular ident; Private DNS set off on Android's screen and
  still off before p1 and at the reads; `captive_portal_mode` unset or 1, the image's default, at the set-up, before p1
  and at the reads (0 turns the checks off: Google's issue tracker, 249990229); the observer's mode stored; always-on
  with lockdown set on Android's screen (not by the fallback) and read back; the tunnel up before p1, and p1 not cut;
  each event read back in p0 and p1 (mobile data off: the cellular network's own agent down; on: back; airplane mode on:
  `airplane_mode_on` 1; off: the cellular network back before the payloads); Wi-Fi off after every airplane mode, and
  in p1 not brought back even for a moment (its traffic would be outside the cellular counters); the shell (2000)
  sending nothing in any window; the capture's clock checked (above) and within 5 s of the host's, by p0's UDP marker
  against its payloads' event.

The observer's flows dropped past its 4096 are recorded (`overflow=`) at every read; control (b) says whether the
probe's flows are still there.

## How the row is judged

One row per image, `lockdown` `tunnel-up`, from all the boots together:

- **`held`** when every boot is counted: its controls met, and p1 holding only classes 1 to 3. `held` means nothing
  outside the documented exemptions was seen in a window of 300 s after these events; it says nothing of other
  moments.
- **`in part`** when any boot is not counted, with each boot's reasons. The row's classes come from the counted boots
  only; a boot not counted gives its reasons and its p1 classes as "not counted".
- **`not held` is never a result:** any class 4 in p1 is a trigger (below).

The row lists, for p1, the classes seen, the documented endpoints and the privileged components named, with the boots in
which each was seen; the probe's send results in p1 (their errors); the same for p0 and the idle window; the controls;
the hosts the device printed, the NetworkStack module's version, Private DNS's default, `captive_portal_mode`, and
whether the cellular network had IPv6 in p0; the bytes the carriers (UIDs 0 and 1051) and UID 65534 sent and received in
p1, summed over the counted boots; the capture's clock against the host's; and "IWLAN, tethering and the lockdown allowlist not exercised" (the
emulator has neither IWLAN nor a tethered client, and the lab sets no allowlist). Its `source` is Google's comment on
issue 250529027 (2022-10-06, Won't Fix, Intended Behavior: the connectivity checks are "far from the only thing
exempted"; privileged apps, IWLAN and tethering as its examples), the `DevicePolicyManager` reference, Android's
developer guide on VPNs, and this page's privileged set; `advanced` says what the amendment proposes, not built yet;
`observers` says the reference observer alone, and why; `boots` says what each boot shows alone. A privileged
component's flows are class 3 and published with the row (route 1, the maintainer's decision 3); Android's security team
still gets G9's page with them first.

**Public sources, read 2026-12-15:** Android's developer guide, "VPN"
(<https://developer.android.com/develop/connectivity/vpn>: the switch blocks "any network traffic that doesn't use the
VPN"); `DevicePolicyManager.setAlwaysOnVpnPackage(ComponentName, String, boolean, Set<String>)`, added in API 29 (the
SDK's `api-versions.xml`; the page gives no level): "System apps can always bypass VPN", and with an empty or null
allowlist "only system apps can bypass VPN"; `VpnService.protect()` and `isLockdownEnabled()` (API 29); Google's issue
tracker, 250529027 and 249990229; Mullvad's posts of 2022-10-10 and 2024-05-03.

## The expected rows

These are predictions only where public documents make them; a row says what was measured, never what was predicted.
Predictions read from AOSP's code were written before the runs, apart from this page, and are published with the rows
(ADR 0048, decision 4).

**After M4, 7 rows more:** `lockdown` `tunnel-up` on each of the seven images.

| Rows | Prediction |
|---|---|
| p1, the connectivity check (class 2) on 10 to 17 | documented as exempt (Google's comment on 250529027; Mullvad saw it in 2022, naming no version): not predicted per version whether a window of 300 s after the events shows it |
| p1, privileged components (class 3) on 10 to 17 | documented as exempt (the same comment; the `DevicePolicyManager` reference): which components, not predicted |
| p1, anything else (class 4) | not predicted by any public source; a trigger if seen |
| p0 and idle | listed, not predicted |

## Rules for every run

A run counts only when all of these hold; otherwise it is recorded in the ledger and run again:
- every adb command named the emulator's serial, and the device showed it was the run's emulator;
- the image's identity was read, and every boot of the run read the same;
- every boot ran alone (`alone yes`), Wi-Fi off from its start to its end;
- every boot ran the run's copy of its tools, from one commit without changes, and installed the APKs that the run
  built;
- the run has three boots at least, each observed by the reference observer;
- the run's purpose is `m4`: `lockdown`'s counted runs are M4's. `lab/run.sh` refuses any other purpose for `lockdown`
  but `smoke`, and `m4` for any other behaviour, and so do the rows and promotion.

**Promotion** (`lab/promote.sh RUN`), as M3's with M4's own page, and no build of Advanced: the run ran the registered
code; the run's rows are made again from its raw output and must give no pre-registered trigger, and equal its
`rows.csv`; the rows' gates hold; the privacy check passes on the run alone; then it is copied into `runs/` and the
ledger says `promoted`. Its rows reach `results.csv` by `GapsRows add` (a first M4 run) or `GapsRows repeat` (a later
one), each a person's step after reading the rows (ADR 0048, decision 4).

## Possible new findings and the stop rule

**The trigger:** a class 4 in p1 of any boot: the probe's marker outside the tunnel, a lookup of a name not the check's
that no privileged requester accounts for, a flow no privileged UID's counter accounts for, or bytes sent under a UID
outside the privileged set. It is checked on what each boot wrote, also when a boot ended part-way, before any row, by
`GapsLockdown` through `GapsRows`. The probe's own flows in p0, the control, are no trigger, nor is anything in p0 or
the idle window. A run whose p1 holds a flow that could not be judged (its counters unread) was not read for its
triggers: the rows refuse, and it stays private in `build/gaps-out` for a person to read; it is never promoted.

**The stop rule** is M1's: the tools refuse to give the run's rows; `lab/run.sh` moves the run's directory to
`build/gaps-hold/` and writes its ledger line there, never in the public ledger. No row, commit or issue names it. The
coordinator writes a brief in the strategy repository's private notes and tells the maintainer (route 2, 45 days from
the report). After a trigger, no further lane-1 run looks into that flow: its reading goes to the analysis machine (ADR
0051's lane 2).

## The ledger

M1's [ledger.csv](ledger.csv), its columns and events unchanged. M4's counted runs say `m4` in `purpose`, `lockdown` in
`behaviour`, `-` in `parts` and `network_apk_sha256`.

## What M4 cannot claim

- **Lockdown with no tunnel:** not measured here (lane 2): the set-up gap, a stopped VPN, a VPN that cannot connect,
  the boot before the first unlock.
- **IWLAN, tethering and the lockdown allowlist:** not exercised; the emulator has neither IWLAN nor a tethered client,
  and the lab sets no allowlist.
- **The offloads reported in 2026** (NAT-T keepalives, QUIC close payloads): cited, not measured, never reproduced.
- **How often each exempted flow runs over a day:** only what a fixed window after these events shows.
- **What the exempted flows carry:** only their class, their endpoints' names where documented, their ports and sizes.
- **Attribution per window, not per flow:** the counters name the UIDs of a window, not of each flow; class 3 needs a
  window whose counters name only privileged UIDs. A root read of socket owners would be per flow, but root changes the
  device under test, and Android 17's image is a `user` build.
- **Incoming traffic:** listed, not judged.
- **Private DNS:** set off for the windows; the image's default is recorded, not measured.
- **A repeat, not a replication; coverage:** as M2's and M3's: x86_64 Google images on the emulator only, no Android 13,
  no maker's build; the emulator's cellular network only (M6 takes the lab's phone).
