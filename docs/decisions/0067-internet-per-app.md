# 0067. Internet per app: allowed, only while you use it, or not at all, refused before a byte leaves

- Status: Proposed (2026-12-30). The first record of the milestone "Guard" (DESIGN §5, v0.3), for a release after 0.3.0.
- Date: 2026-12-30
- Decided by: drafted with AI help under the maintainer's word of 2026-12-30 to go on with the roadmap's next parts; the maintainer accepts or changes it.
- Builds on: ADR [0053](0053-tracker-blocking.md) (refusing a flow, the undo, the words), [0046](0046-live-activity.md) (an app's state),
  [0041](0041-visibility-and-coexistence.md) (apps left out), [0058](0058-lookups-android-names-no-app-for.md), [0066](0066-android-10s-lost-descriptors.md) (Android 10's budget of questions),
  [0047](0047-profile-for-phones-that-may-be-searched.md), [0044](0044-udp-mapping-and-budgets.md).
- Amends, once accepted: docs/VPN.md's "Datapavan never breaks connectivity through its own policy decisions", which then holds for all but what the user set here.

## Context

DESIGN §5 asks of Guard: internet per app on or off, on Wi-Fi, on mobile data and in the background; safe defaults; one-tap undo; a way back when an app breaks; and "notifications yes, hidden uploads no". Datapavan can leave an app
*out* of its VPN and block a tracker in it, and cannot cut one app off.

**What the field does.** NetGuard cuts per app on Wi-Fi and mobile data, with "allow when the screen is on", which is not "when I use it". RethinkDNS has a rule for apps not in use that needs an accessibility service, and its users report
that browsers fail under it [forum, a user's guide]. GrapheneOS takes the network permission away and tells the app that the network is down: the best of them, in a system of its own. Android has no such switch in its settings; some
makers have one. Android 15 itself cuts apps off some seconds after they lost their last reason to run, so apps now meet a refusal in the background from Android too, as a name that is not found or a socket that fails
[developer.android.com, behaviour changes of Android 15; code: `NetworkPolicyManagerService`, android-16.0.0_r1, 2 to 20 seconds]. It leaves jobs, pushes and foreground services their network: this record goes further, where the user says so.

**What was measured first** ([spike G0](../spikes/2026-12-guard-app-state.md)): Android's public record of usage, read up to the present moment, says that an app is on screen some 3 to 120 ms after it is, on an Android 11 phone.

## Decision

### 1. The choice

(a) **Three choices for each app,** in these words: "Internet allowed", "Internet only while you use it", "No internet"; and under the first two, "Not on mobile data" and "Not on Wi-Fi". Nothing is cut until the user chooses it.

(b) **"While you use it" is what "Now" calls in use** (ADR 0046, decision 1): on screen, or left at most 30 seconds ago, so that an upload the user just started can finish. One meaning in the whole app. A foreground service, as
music or navigation, is *not* use: any app can start one, and from Android 13 it may show no notification. Under the choice stands one more switch, off until the user turns it on: "Also while it shows a notification, such as music
or directions", by ADR 0046's own rule for such a notification.

(c) **It is set for all apps that share a UID,** each named, since Android tells Datapavan the UID alone.

(d) **Not offered** for Datapavan itself, for UIDs under 10000 (Android's own), and for the circumvention tool while other apps go through it. For Google Play services a question comes first: messages stop coming at once in most apps.

### 2. Refused before a byte leaves

(a) **Ask first.** While any app is cut, the engine asks Android whose a connection is before it dials, as it does while a chain runs; today a direct TCP connection dials beside the question, and its handshake would reach the server.

(b) **What the app gets:** for a lookup, ADR 0053's empty answer (3 (b), kept for no time), so that it fails at once as on a phone with no network; for TCP a reset; for UDP ICMP "port unreachable". Never silence, which makes an app wait
and try again.

(c) **Everything of the app's:** its lookups on every way it is named, TCP, UDP, the local network, and what goes through a tool or a WireGuard configuration, decided before the way is chosen.

(d) **Connections already open** end when the choice is made, when the phone changes to a network it is cut on, and when its time of use ends: at their next byte either way, WireGuard's by their next packet.

(e) **What Android names no app for** is refused while any app is cut, connections and pings alike, as it is while apps go through a tool: otherwise a cut would hold only for apps that let themselves be named. The screen
says so. Lookups that Android names no app for (Android 10; Private DNS set to a provider; some makers) are answered as before, since they are every app's: there the names a cut app asks for still go out, and the screen says that too.
Past Android 10's budget of questions (ADR 0066), when no flow has a name any more, nothing is refused for want of a name; the cut then does not hold, and the screen says it until the phone is restarted.

(f) **From the first packet:** the choices are handed to the engine before the tunnel is set up, with the chain, not after it as blocking's setting is.

### 3. In use, at the moment it is asked

(a) The engine asks the network part when a connection of such an app opens, or a byte comes past the time last granted. The answer is a time: "allowed until", the last moment on screen plus 30 seconds. So an app in use is asked about at
most twice a minute, and nothing is asked with a timer.

(b) The network part reads Android's record **up to now** for this question. If the app is not in use by it, the connection is held and the record read again, for at most 300 ms (the emulators' runs set the bound), and then refused.

(c) With the screen off, and the 30 seconds over, it refuses without asking. Refusals are remembered for 100 ms for each app, so that one that tries in a loop costs no more than ten readings a second while the screen is on.

(d) **Without usage access** the choice "only while you use it" cannot be made: its row says what it needs. If the access is taken away later, such an app is refused, a notice names no app and says that a choice waits, and the network screen
says which. *It fails closed:* the user asked for the cut.

### 4. Wi-Fi and mobile data

By the network beneath the VPN: mobile data where Android calls it cellular, Wi-Fi for every other (cable, a shared Bluetooth connection). The engine is told of the kind with the change of network itself; until it knows, an app cut on one of
them is refused. A Wi-Fi that is a phone's hotspot counts as Wi-Fi: Android's mark for a metered network is offered later, if users ask for it.

### 5. The way back

(a) **One tap on the app's row** in "Now" and on its page: "Allow for an hour", and "No internet again" ends it sooner; decided on the time since the phone started, as ADR 0053's.

(b) **What was refused is told where the user looks:** the app's row in "Now" says "No internet: your choice", with how many times it tried since the screen came on; its page says by which of the choices; the network screen has the list of all
apps with a choice, so that one forgotten for months is found.

(c) **"This app does not work":** its page puts the choices in the order in which they may be the cause (this one, a tracker blocked in it, the way it goes, the resolver), each with its own undo.

(d) The Quick Settings tile "Pause blocking" does not lift a cut: it would give every cut app its internet back at once, for the sake of one.

### 6. What it does not do, said on the screen beside the choice

- It holds only while Datapavan's VPN is on. With Android's "Block connections without VPN" nothing leaves in between either.
- What another app fetches for it is that app's: Android's download service, Google Play services with the messages it brings, a page it opens in the browser. So a message may show, and its text come only once the app is opened.
- An app on the phone that takes other apps' connections in (a proxy on the phone itself) can carry it: that never enters the VPN.
- A copy of the app in a work profile or another user's space is not covered.
- An app left out of the VPN cannot be cut, and one that is cut cannot be left out: choosing one asks before it ends the other.

### 7. What is kept

(a) The choices stand with blocking's settings, sealed, behind Advanced's lock; a wipe takes them, and while the VPN runs on through a wipe they hold in memory until it stops (`Frozen`): a wipe must not give a cut app its internet.

(b) In the connection log a refused connection has an outcome of its own (record version 10), at most one for each app and destination in ten minutes; refused lookups are counted in memory alone. Under ADR 0047's profile the choices are
kept as the apps left out are.

### 8. Size

The arm64 library has 55,720 bytes left under its bound (2026-12-28), and blocking alone took that much. The engine's part therefore joins blocking's own decision, as one more reason before a row is looked up, and may take 16 KiB.

## Checks

Unit tests of each rule above, a mutant for each; the emulator's own shard on Android 10, 12, 14 and 15 with the project's fixture as the app, the lab's server as the witness that no packet of a cut app's reached it, a handshake
included; the state question on Android 17; and on the A40 what a cut costs: battery and wake-ups with an app that tries in a loop.

## Units

1. The engine's cut: "No internet", with the network's kind, open connections, what has no name. 2. The network part: the store, the handover before the tunnel, the row, the page, the list, the undo. 3. "Only while you use it".
4. "This app does not work", and the words with real users (ADR 0046, decision 11). Not in this record: blocking of proxy-like behaviour, and a public list as a lower grade of tracker evidence, each its own.

## Consequences

- The user can cut one app off with no root and no accessibility service, by its use as well as by the network, and undo it in one tap.
- **Accepted:** what has no name is refused while any app is cut; a cut app's battery use can rise if it keeps trying; Android 10 past its budget does not hold a cut; and the limits of decision 6.
