# 0067. Internet per app: allowed, only while you use it, or not at all, refused before a byte leaves

- Status: Accepted (by the maintainer on 2026-12-30: «بله، می پذیرم», "yes, I accept", with its four consequences put to them: what has no name is refused while an app is cut, Google Play services are offered with a question,
  the limits said on the screen, and the engine's size). The first record of the milestone "Guard" (DESIGN §5, v0.3), for a release after 0.3.0.
- Date: 2026-12-30
- Decided by: drafted with AI help under the maintainer's word of 2026-12-30 to go on with the roadmap's next parts, and audited once before the build (15 findings, all taken in).
- Builds on: ADR [0053](0053-tracker-blocking.md) (refusing a flow, the undo, the words), [0046](0046-live-activity.md) (an app's state),
  [0041](0041-visibility-and-coexistence.md) (apps left out), [0058](0058-lookups-android-names-no-app-for.md), [0066](0066-android-10s-lost-descriptors.md) (Android 10's budget of questions),
  [0047](0047-profile-for-phones-that-may-be-searched.md), [0044](0044-udp-mapping-and-budgets.md).
- Amends: docs/VPN.md's "Datapavan never breaks connectivity through its own policy decisions", which then holds for all but what the user set here.

## Context

DESIGN §5 asks of Guard: internet per app on or off, on Wi-Fi, on mobile data and in the background; safe defaults; one-tap undo; a way back when an app breaks; and "notifications yes, hidden uploads no". Datapavan can leave an app
*out* of its VPN and block a tracker in it, and cannot cut one app off.

**What the field does.** NetGuard cuts per app on Wi-Fi and mobile data, with "allow when the screen is on", which is not "when I use it". RethinkDNS has a rule for apps not in use that needs an accessibility service, and its users report
that browsers fail under it [forum, a user's guide]. GrapheneOS takes the network permission away and tells the app that the network is down: the best of them, in a system of its own. Android has no such switch in its settings; some
makers have one. Android 15 itself cuts apps off some seconds after they lost their last reason to run, so apps now meet a refusal in the background from Android too, as a name that is not found or a socket that fails
[developer.android.com, behaviour changes of Android 15; code: `NetworkPolicyManagerService`, android-16.0.0_r1, 2 to 20 seconds]. It leaves jobs, pushes and foreground services their network: this record goes further, where the user says so.

**What was measured first** ([spike G0](../spikes/2026-12-guard-app-state.md)): Android's public record of usage, read up to the present moment, says that an app is on screen some 3 ms after its own code first runs, within 31 ms nine times in
ten, on Android 10 to 16; on a busy phone it can come seconds late, and then Android's word on the app's importance, open to the same usage access, was in time.

## Decision

### 1. The choice

(a) **Three choices for each app,** in these words: "Internet allowed", "Internet only while you use it", "No internet"; and under the first two, "Not on mobile data" and "Not on Wi-Fi". Nothing is cut until the user chooses it. A choice for apps
installed from now on is later work.

(b) **"While you use it" is what "Now" calls in use** (ADR 0046, decision 1): on screen, or left at most 30 seconds ago, so that an upload the user just started can finish. One meaning in the whole app. A foreground service, as
music or navigation, is *not* use: any app can start one, and from Android 13 it may show no notification. Under the choice stands one more switch, off until the user turns it on: "Also while it shows a notification, such as music,
directions or a call", by ADR 0046's own rule for such a notification, with the screen off too. A keyboard is in use whenever the screen is on (ADR 0046), so that this choice would leave it its internet all day: it is offered "No internet" alone.

(c) **It is set for all apps that share a UID,** each named, since Android tells Datapavan the UID alone, and kept by package. An app's part that Android runs under a UID beside its own (the SDK Runtime's) counts as the app.

(d) **Not offered** for Datapavan itself, for UIDs under 10000 (Android's own), and for the circumvention tool while other apps go through it; an app that is cut and then chosen as the tool is asked about there. For Google Play services a question
comes first, before each choice that takes their internet, "only while you use it" too, since they hardly ever have a screen: messages stop coming at once in most apps.

### 2. Refused before a byte leaves

(a) **Decided by the app alone, where its way is chosen,** before a chain, a tunnel, a cache or a tracker's row is looked at, on every way: lookups, TCP, UDP, the local network. So it holds with blocking off or paused, and none of blocking's exemptions
reaches it.

(b) **Ask first.** While any app is cut, the engine asks Android whose a connection is before it dials, as it does while a chain runs; today a direct TCP connection dials beside the question, and its handshake would reach the server. And while any app is
cut, a UID that the network part has not named is asked about before its first flow goes: an app installed again has a new one.

(c) **What the app gets:** for a lookup, ADR 0053's empty answer (3 (b), kept for no time), so that it fails at once as on a phone with no network; for TCP a reset; for UDP ICMP "port unreachable". Never silence, which makes an app wait and try again;
but for decision 2 (g).

(d) **Connections already open** end at once when the choice is made and when the phone changes to a network the app is cut on, idle ones too, WireGuard's among them; when its time of use runs out, at their next byte or packet.

(e) **What Android names no app for** is refused while any app is cut, connections and pings alike, as it is while apps go through a tool: a cut that such flows escape is no cut. This can break something in another app: on Android 11 to 17 a socket kept
open was never without a name in the lab, and one closed at once nearly always was ([platform gaps](../platform-gaps/README.md), `short-lived`), as an app sends that wakes a computer or switches a lamp. So the row of unnamed traffic in "Now" says what was
refused; every app's page names it among the causes while any app is cut (5 (c)); and one switch, off until the user turns it on, lets them through, and says what that costs. Lookups that Android's own resolver asks in its own name (Android 10; Private DNS set to a
provider; some makers) are answered as before, since they are every app's: there the names a cut app asks for still go out, and the screen says so. A lookup with no owner at all is refused like the rest, with the empty answer.

(f) **From the tunnel's first packet:** the choices are handed to the engine with the chain, before the tunnel is set up. If they cannot be read, every app that had one is held, as where the chain's settings cannot be opened.

(g) **Android 10's budget of questions** (ADR 0066, amended by this record): each refused try costs one of the 24,000 of a boot. A cut is a rule that needs a flow's app, so Android is asked to the stop; there an app refused again and again gets its reset later and
later, up to 30 seconds, while the held SYN takes its repeats; and past the stop, when no flow has a name, a cut does not hold, nothing is refused for want of a name, and the screen says so until the phone is restarted.

### 3. In use, at the moment it is asked

(a) **The question** is asked when a connection of such an app opens, a lookup among them (an app that opens looks a name up first), or a byte comes on an open one past the time last granted: from a task of its own, never on the engine's loop or under a lock. The
answer is a time left: the last moment in use plus 30 seconds. Once two thirds of it are over, the next byte asks ahead and passes meanwhile, so that a call or a download of an app in use never waits; an app in use is asked about some three times a minute, and nothing
is asked with a timer. On a connection that was quiet for longer the first byte waits: what the app sends is held until the answer, and so is what its server sends on a direct connection over TCP; a datagram from outside, or a packet out of a WireGuard tunnel, is
let fall, which TCP and QUIC send again, and the connection stays. It ends once the answer is "not in use".

(b) **The answer** comes from one reader for the whole phone, which carries the state on from reading to reading as ADR 0046's does, reads Android's record up to now, and answers all that wait at once. If the events do not say "in use", the flow waits: up to three
seconds while Android's word on the app's importance says that it is on screen, else 150 ms (600 where that cannot be asked). Then it is refused.

(c) With the screen off and the time over, it is refused without asking, unless the app has the notification's switch on and runs such a service. One question at a time is out for an app, the next at the earliest 100 ms after a
"no"; who comes while one is out waits for the next, since the user may have opened the app in between; and the reader reads at most ten times a second for all apps together.

(d) **Without usage access** the choice "only while you use it" cannot be made: its row says what it needs. If the access is taken away later, such an app is refused, a notice names no app and says that a choice waits, and the network screen says which. *It
fails closed:* the user asked for the cut.

### 4. Wi-Fi and mobile data

By the network beneath the VPN: mobile data where Android calls it cellular, Wi-Fi for every other (cable, a shared Bluetooth connection). A direct connection of an app with such a choice is bound to the network it was judged for, so that Android's change to another
in between ends it and does not carry it over. Until the kind is known, the app is refused. What goes through a tool or a WireGuard configuration goes by the tool's or the tunnel's own connection, which is every such app's: there the change is seen some
moments late, and the screen's words for the choice say so. A Wi-Fi that is a phone's hotspot counts as Wi-Fi.

### 5. The way back

(a) **One tap on the app's row** in "Now" and on its page: "Allow for an hour", and "No internet again" ends it sooner; decided on the time since the phone started, as ADR 0053's.

(b) **What was refused is told where the user looks:** the app's row in "Now" says "No internet: your choice", with how often it was refused so far (since the choice, or since the VPN last started: Datapavan does not say since when); its page says by which of the choices; the network screen has the list of all apps with a
choice, so that one forgotten for months is found.

(c) **"This app does not work":** its page puts the choices in the order in which they may be the cause (this one, a tracker blocked in it, traffic Android names no app for, the way it goes, the resolver), each with its own undo.
Since ADR [0073](0073-what-datapavan-saw-of-an-app.md) it says before them what Datapavan saw of the app's connections, and it advises turning the VPN off only where no app's way and
no choice of the user's would go with it, and says what the network can see then.

(d) **Said where it matters:** before the first limit, that whoever put the app on the phone may notice; and while the VPN is off, that the choice does not hold now.

(e) The Quick Settings tile "Pause blocking" does not lift a cut: it would give every cut app its internet back at once, for the sake of one.

### 6. What it does not do, said on the screen beside the choice

- **It holds only while Datapavan's VPN is on, and not in the moments when Android takes the VPN away:** some tenths of a second each time it is set up again (another list of apps left out, a network that uses its addresses), and after an update or a crash until it is
  back. Datapavan says how often that was (ADR 0044). Android's "Block connections without VPN" stops connections then, but not every lookup.
- What another app fetches for it is that app's: Android's download service, Google Play services with the messages it brings, a page it opens in the browser. So a message may show, and its text come only once the app is opened.
- An app on the phone that takes other apps' connections in (a proxy on the phone itself) can carry it: that never enters the VPN. Nor do connections of apps that came with the phone and may, by the maker's permission, go around any VPN.
- A copy of the app in a work profile or another user's space is not covered.
- An app left out of the VPN cannot be cut, and one that is cut cannot be left out: choosing one asks before it ends the other. The VPN is then set up again at once, and the app's row says "not yet" until it is.

### 7. What is kept

(a) The choices stand in blocking's section of the sealed settings, behind Advanced's lock; a wipe takes them, and while the VPN runs on through a wipe they hold in memory until it stops (`Frozen`): a wipe must not give a cut app its internet.

(b) In the connection log a refused connection has an outcome of its own (record version 10), at most one for each app and destination in ten minutes; refused lookups are counted in memory alone. Under ADR 0047's profile the choices are
kept as the apps left out are.

### 8. Size

The arm64 library's bound is 2 MiB (2,097,152 bytes). Before the first unit it was 2,066,208 bytes, after it 2,081,960: 15,752 for the engine's cut, and 15,192 left. With all units and both reviews' mends (30 December), after a pass that took out some 5 KB, the engine's part is 26,112 bytes, 1,536 more than the 24 KiB below, and some 4,200 are left under the bound: accepted with this record. (This record's first text said 55,720 left, a size recorded two days earlier, before other work of
0.3.0 came in.) The engine's part may take 24 KiB over all its units, measured at each; past that the maintainer decides what gives way.

## Checks

Unit tests of each rule above, a mutant for each; the emulator's own shard on Android 10, 12, 14 and 15 with the project's fixture as the app, the lab's server as the witness that no packet of a cut app's reached it, a handshake and an acknowledgement
on an idle connection included; an app that tries in a loop, on Android 10 up to its bounds; the state question on Android 17; and on the A40 what a cut costs in battery and wake-ups, and how much of an ordinary day's traffic has no name.

Seen on 30 December 2026 on Android's emulators, by `scripts/verify-internet.sh`, whole on 10, 12, 14 and 15: a cut app gets no address, a refusal and "port unreachable" while the lab hears nothing of it; what an app had open ends at the choice, idle as it was; the hour and its end; "only while you use it", refused 32 or 33
seconds after the app left the screen on 12, 14 and 15, though its foreground service ran on; the notification's switch; "Not on Wi-Fi" on Wi-Fi, on mobile data and back. On Android 10 a refusal said again and again came later and later, as 2 (g) says. On 31 December, on the same four: an app that was left out of the VPN is taken back in by "No internet" on its page, and refused, and the page says so while it is open (decision 6). Not seen yet: Android 17, a real phone, battery, and Android 10 past its budget.

## Units

1. The engine's cut: "No internet", with the network's kind, open connections, what has no name, new UIDs, Android 10's budget. 2. The network part: the store, the handover with the chain, the row, the page, the list, the undo. 3. "Only while you use it".
4. "This app does not work", and the words with real users (ADR 0046, decision 11). Not in this record: blocking of proxy-like behaviour, and a public list as a lower grade of tracker evidence, each its own.

## Consequences

- The user can cut one app off with no root and no accessibility service, by its use as well as by the network, and undo it in one tap.
- **Accepted:** what has no name is refused while any app is cut, unless the user lets it through; a cut app's battery use can rise if it keeps trying; Android 10 past its budget does not hold a cut; a name that any app looked up shortly before is still answered to a cut one, by Android's own store of names and with nothing leaving the phone (seen on Android 12 and 15, 2026-12-30), and the connection to it is refused as every other; and the limits of decision 6.
