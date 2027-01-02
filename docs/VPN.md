# Local VPN design (v0.2 and v0.3 "Guard", in Datapavan Advanced)

> Status: **design draft.** The packet engine is chosen: the system stack in Rust, accepted on 2026-11-07 ([ADR 0012](decisions/0012-packet-engine.md), [findings](spikes/2026-11-packet-engine.md)). The milestones of the first release, Datapavan Advanced 0.2.0, are in [DESIGN.md §13.2](DESIGN.md#132-v020-datapavan-advanced-the-connection-log-next-to-circumvention-tools).

## What "VPN" means here

The local VPN, planned for v0.2, is the network part of Datapavan Advanced ([ADR 0045](decisions/0045-three-editions-of-one-app.md)); Datapavan Basic never has it. It uses Android's `VpnService` only to see and filter traffic on the device. It is a
**firewall**, not a tunnel:

- No Datapavan server exists, and no traffic is sent to us.
- Traffic leaves the phone towards its real destination, so the user's IP address does not change.
- All analysis happens on the device, in the Rust engine.

## Data path

```
 app ──packets──▶ TUN interface ──fd──▶ Rust engine ──protected socket──▶ real destination
                  (VpnService)          │
                                        ├─ flow table (5-tuple → app UID, domain, counters)
                                        ├─ DNS resolver and IP→hostname cache
                                        ├─ TLS SNI / QUIC Initial parser
                                        ├─ rule engine (allow / block / log)
                                        └─ statistics → encrypted local store
```

1. **Tunnel.** `VpnService.Builder` creates a TUN interface. Routes cover all of IPv4 and IPv6, and DNS points to a virtual address inside the tunnel. Datapavan Advanced itself is inside its own tunnel and calls `protect()` on each upstream socket: the system stack needs this, because Android routes the answers of the engine's listener back through the tunnel only for apps inside it ([spike](spikes/2026-11-packet-engine.md), finding 6). Being inside has a cost: below Android 17, Android told of Datapavan's own install while its tunnel is up drops every answer to it until the phone restarts ([CI flakes](ci-flakes.md), "Known failures of Android"). So since 2026-12-22 the tunnel's routes are in two halves of each IP version, which bring no such filter, from when Android tells of an update being installed until a quiet moment some minutes after it ([ADR 0034](decisions/0034-network-permissions.md), amended that day).
2. **Hand-off.** The TUN file descriptor is passed to the Rust engine over JNI. From then on Kotlin only controls the lifecycle; all packet handling is in Rust.
3. **Which app?** For every new TCP or UDP flow, the engine asks `ConnectivityManager.getConnectionOwnerUid()` (Android 10+, available only to the active VPN app). That is a Java API, so the engine makes one JNI upcall per new flow; the answer is cached for the lifetime of the flow.
4. **Which destination?** In order of preference:
   1. the server name the connection itself sent: the TLS ClientHello SNI, or the QUIC Initial's;
   2. for a flow through a proxy the app set itself, SOCKS or HTTP, the destination the app asked the proxy for,
      read from its first bytes ([ADR 0052](decisions/0052-apps-built-in-proxies.md));
   3. the DNS answers we served (IP → hostname cache), whose name is kept beside the connection's own where the two
      differ; for a flow through an app's own proxy it names the proxy;
   4. an offline IP → ASN/organisation database.
   When none applies, the UI says "unknown" plainly. A DNS answer is tied to a flow by its address alone, and either
   name can be wrong ([ADR 0044](decisions/0044-udp-mapping-and-budgets.md), decision 4).
5. **Decision.** The rule engine returns allow, block or log-only.
6. **Forwarding.** Android's own TCP stack, reached through rewritten addresses, terminates each connection locally ([ADR 0012](decisions/0012-packet-engine.md)). The app's SYN is held until the owner lookup and the real, `protect()`-ed connection to the destination are done, then bytes are relayed. UDP leaves through one mapping per app socket, whatever the destination: one protected socket, or for an app chained through the user's tool one SOCKS5 `UDP ASSOCIATE`, each datagram with a header that names its destination. Answers come in only from addresses that app sent to; through the tool, the header of each answer says where it came from (endpoint-independent mapping with address-dependent filtering, [ADR 0044](decisions/0044-udp-mapping-and-budgets.md)). A mapping silent both ways for two minutes ends, and so does one that the chain, set again, sends another way. Each destination is still its own flow in the log, and a new flow's first datagrams wait in it, in order, while its owner is found and its socket opened off the event loop.
7. **Recording.** Per-flow statistics go to app-private, encrypted SQLite (key in the Android Keystore). Retention is the user's choice at onboarding: none, 1 day, 7 days or 30 days, with no default and none kept until the user chooses ([ADR 0040](decisions/0040-own-safety-in-an-untrusted-environment.md)), and a one-tap wipe. Flows chained through a circumvention proxy are counted but their destinations are **not** recorded by default, because a log of them is evidence in a phone search. With [ADR 0047](decisions/0047-profile-for-phones-that-may-be-searched.md)'s profile, "Keep nothing on this phone" (W9, part 1), the log keeps nothing whatever the retention says, the live view's memory is cleared at each screen-off and screen-on, and every screen of the network part is behind Advanced's own code, a code of its own that the phone's unlock code does not open, checked through a key in the phone's Keystore. The lock is a gate, not encryption: the tunnel reads the chain and the configurations while Advanced is locked, at boot included.

## Policies

| Topic | Policy |
|---|---|
| DNS | Our resolver answers inside the tunnel. For apps that go directly the default is Oblivious DoH (RFC 9230): each query is sealed in the engine to a target's key and sent through a relay of another operator, jurisdiction and network, so that neither sees both who asks and what ([ADR 0042](decisions/0042-dns-of-apps-that-go-directly.md), built in W8's part 1). Targets change their keys about daily, so the first target's is fetched at each start, through the user's tool where that answers, and the first names wait for it, 3.4 s at most before they go on to the next way (point 5). The user can choose a DoH or DoT resolver instead: a preset with its card, or their own. When the first way does not answer, the next in the order of privacy does: ODoH through the user's tool while it is on, DoH to the targets' own operators, the presets that filter nothing; the network's resolver last, only outside the **strict** setting, and the network screen says so while it lasts (a notification too, if the user turns it on). "Only Oblivious DoH" (from 0.3.0, off by default) allows ODoH alone, directly or through the tool: other names get no answer. In strict a name no encrypted way answers gets "server failure" at once (recommended in restricted regions, where that fallback would hand every query to the censor). Local names (`home.arpa`, the private reverse zones, single labels) go to the network's resolver in either setting; a name under the network's own search domain goes there only when the encrypted way says the internet does not know it, and a search domain that is a public suffix is ignored. With the user's own resolver chosen, ODoH comes next when it fails, unless the user chose "only this resolver". DoH, ODoH's HTTP and DoT run on Android's own TLS from the network part's Kotlin side, from sockets it protects and binds to the network beneath; servers are reached at the data pack's addresses, never looked up; directly first, and only when they cannot be reached directly, by address, through the network's own proxy, or where the network has none, through a proxy set for the whole phone, and that one only once direct connections to two servers failed at the connection itself with none made since, so that its operator learns of the resolver only where the network lets nothing through directly; never through a PAC file or a proxy on the phone itself ([ADR 0042](decisions/0042-dns-of-apps-that-go-directly.md), "Android's proxy"), and the same settle hands the network's own proxy to the engine for direct apps' TCP ([ADR 0052](decisions/0052-apps-built-in-proxies.md), decision 11); queries carry no client subnet and are padded to 128-byte blocks. Port 853 at Datapavan's DNS address is refused, so Android's opportunistic DNS over TLS asks Datapavan on port 53; DNS over TCP to Datapavan goes the same ways. Tracker blocking (W8, part 3a, [ADR 0053](decisions/0053-tracker-blocking.md), off until the user turns it on) decides first, before the cache, for every record type: a name a row of Datapavan's graded table blocks for the app gets "no data" with an SOA kept for no time, and asks no one; every answer for a name a row may block reaches every app with a time to live of 0, since Android keeps one cache per network for all apps; each name of a CNAME chain is matched. Apps chained through a circumvention tool never use the network's resolver: their A and AAAA lookups get stand-ins whose names go to the tool, and their other questions go the encrypted ways through the tool. On Android 10, which names no app for a lookup, every app's lookups go the encrypted ways while any app is chained, ODoH through the tool among them, and the network's resolver, outside strict, is asked for the tool's own server names alone, beside local names ([ADR 0058](decisions/0058-lookups-android-names-no-app-for.md), decision 4). |
| QUIC | Its first packets show the server's name, which Datapavan reads. A setting that blocks QUIC (UDP 443), so that apps fall back to TCP and TLS, was planned and is not built. |
| Connectivity and fail mode | Datapavan never breaks connectivity through its own policy decisions, but for what the user set: an app whose internet they limited ([ADR 0067](decisions/0067-internet-per-app.md)), and beside it, unless they let it through, what Android names no app for. The one deliberate exception is an engine crash under Android's *Always-on VPN* with *Block connections without VPN*: traffic then stops until the network part starts its tunnel again, instead of silently bypassing the firewall (fail-closed, see [ADR 0006](decisions/0006-rust-engine-unsafe-forbidden.md)). The setup checklist recommends this mode where Advanced is the phone's one VPN, and names this break (W9, part 2: "Onboarding, the checklist and the tiles" below). Under the block, an app left out of the VPN cannot reach the internet at all: Android exempts from it only the VPN's own app and an allowlist that its settings do not offer (AOSP's `Vpn.setVpnForcedLocked`, read, not run). So with apps left out the checklist says so, and takes always-on without the block as needing no look either (W9 part 2's review K2). |
| Private DNS | If Android Private DNS is in strict mode, Android sends every app's lookups encrypted to that provider, past Datapavan's resolver: Datapavan's choice of resolver then does not apply, and the network screen says so. On "automatic", Android's DNS over TLS to Datapavan's address is refused and its lookups come to Datapavan on port 53, which then sends them its encrypted ways; Datapavan's fallback to the network's resolver goes through Android's own resolver on the network beneath, encrypted where that network's resolver speaks DNS over TLS. The setup checklist says what each mode means for what Advanced names, and never asks for strict to be turned off (W9, part 2). |
| Network changes | Wi-Fi ↔ mobile switches re-bind upstream sockets without dropping the tunnel. |
| IPv6 | First-class. Never leak IPv6 around the tunnel. |
| Encrypted content | Never decrypted: Datapavan installs no certificate authority and does not intercept TLS. Apps that bypass our resolver (their own encrypted DNS, hard-coded IPs) are flagged. Naming the client library behind a connection by its TLS ClientHello is planned and not built. |

## Behaviour analysis

- **Accounting cross-check.** Android counts each app's traffic itself (`NetworkStatsManager`). The engine compares that with the bytes it saw for the same app; a surplus on Android's side is traffic that bypassed the tunnel. From 0.3.0 the UI says it of the apps you left out and of times without the VPN; of the time while the tunnel runs it says nothing yet, so its silence there does not mean that nothing went around ([ADR 0046](decisions/0046-live-activity.md)).
- **Traffic shape.** Content stays encrypted, but shape does not. A low-rate upstream of mostly small packets that is kept up is stated by its rate and size, never by what it may carry; no line joins it to the microphone's use ([ADR 0061](decisions/0061-traffic-shapes-and-the-destination-split.md), amended 2026-12-23). Each app is compared only with its own past, by the log kept for 30 days or a few numbers kept by the user's choice, in the background, in all and by kind of destination, as facts on its page, never as warnings; the share of sent to received bytes stays in the guided check (ADR 0025). All of this stays on the device.
- **A learned baseline only detects change.** If an app leaks with every request from the first day, the leak becomes its "normal". Three more layers cover that case:
  1. **Destination split.** Upload bytes are split by kind of destination (the εxodus kinds of tracker, the app's own company group, no name seen, and other destinations, not on the tracker list; ADR 0061) using our resolver, the server names and the tracker lists. This needs no baseline. It fails only when an app sends everything over one channel.
  2. **Lab reference.** The project measures apps on its own lab phones, where decrypting its own test traffic is legitimate research, and compares each action with a privacy-respecting equivalent (for example the web version of the same service in a privacy browser). The results ship as a signed reference list, like the tracker lists, and as public reports. Legal advice comes first.
  3. **Declared against observed.** Google Play shows a data-safety label that each developer fills in; Google writes that its review is not designed to check whether it is complete. To hold it against what an app sends, the contents have to be read, and Datapavan sees only where a connection goes: seen by that alone, most labels that are wrong would look right. So this is the lab's work, on the project's own phones, with labels read by hand, since Google's terms do not allow collecting them automatically (ADR 0015). In the app, the letter to an app's maker says what a label can be asked about ([ADR 0068](decisions/0068-asking-an-apps-maker-what-was-sent.md), decision 5).

## Coexistence with other VPNs

Android allows **one active VPN at a time**. This matters most where people depend on circumvention
tools. Datapavan Advanced therefore supports **chaining**: its upstream sockets can go through a local SOCKS5
proxy offered by another app in its proxy-only mode (for example v2rayNG, NekoBox, Hiddify or Orbot).
The user keeps both their circumvention tool and Datapavan Advanced. Some tools have no proxy mode and run only as
a VPN: WireGuard's own app, Outline, Psiphon and Lantern's released app. For providers that hand out
a WireGuard configuration (Proton VPN, also on its free plan, Mullvad and others), Advanced carries it
as its own upstream (0.2.0, W7, [ADR 0035](decisions/0035-wireguard-upstream.md)). Each app has one route:
directly, through the user's tool, or through one WireGuard configuration; several configurations run at
once, and the tool's chain beside them, for different apps. Datapavan does **not** implement circumvention
itself.

Chaining also contains an untrusted tool (see [RESTRICTED-REGIONS.md](RESTRICTED-REGIONS.md)):

- **No inbound path.** SOCKS5 `CONNECT` only carries connections the phone opens, so the phone gets no address in the VPN provider's network. The engine accepts packets only from addresses a local app sent to, UDP replies included, and drops everything else. Through the tool's UDP relay, each answer's SOCKS5 header names where it came from: one from an address the app did not send to is dropped and counted, and a stand-in's name, which the tool resolved, is bound to the first answer from the port the app asked that carries what the app's own datagram asked it to carry, where the protocol carries it: a DNS query's ID and question, a STUN transaction ID, a QUIC connection ID or the Initial keys that derive from it, an NTP request's timestamp ([ADR 0044](decisions/0044-udp-mapping-and-budgets.md), decision 2 and unit 9b). Several stand-ins on one port each take their own answer by it, and an identifier the app also sent another destination there moves no answer away from where that destination answers. A stand-in whose protocol carries none is bound to the first answer from its port, and when it would wait beside another on that port, or carries the same identifier as another, it gets a `UDP ASSOCIATE` of its own, which its datagrams always leave by, since nothing else could tell their answers apart; a stranger who learns where the tool's relay sends from can still answer such a stand-in first, as none of the relays read for this filters by sender. Where a relay labels an answer with a name, as Xray and sing-box do for every answer from the address their first destination resolved to, a label is read as the address it stands for, by the rules an address is read by. What comes under it is the first name's destination on that port while one lives there, and then the stand-in first bound beside it there by its identifier; the first name gets it again once the app sends to it again. An answer that carries another stand-in's identifier goes to that one, waiting or bound beside on its port. For five seconds after a stand-in without identifiers began to wait on the port, the label's answers are dropped, as for an address a stand-in was bound to, since the tool may have resolved that name there too; spared are those that carry an identifier the holder was sent, among them QUIC packets to its client's source ID where that has 4 bytes or more (Chromium's and Cronet's is empty, and their answers are dropped while it lasts). As the address behind a label is unknown, an answer under it that names in the clear what the app sent (a STUN, DNS or NTP identifier) goes to the label's holder if the holder was sent it, else to the one destination that was, or to no one where several were; a QUIC answer, which names what it answers only under keys, goes by its keys among the stand-ins that wait on its port or are bound beside on it, else by the label. A relay elsewhere than on the phone or at the proxy's own address is refused. SOCKS5 `BIND` is never used.
- **The tool's own traffic is visible.** In proxy mode the tool is an ordinary app inside Advanced's tunnel. Its own connections, to its servers and anywhere else, are attributed to it like any other app's. The own connections of any circumvention tool that can carry traffic inside the VPN (a proxy-mode tool, Tor Browser, Briar, and the one you chain through) show in "Now" in full while each is open and for ten minutes after it ends, and are logged with their addresses only with "Log where apps connect through your tool, WireGuard or a proxy" on, or once you choose to log that tool's own connections (ADR 0046, decision 3). For the tool you chain through, what it sends directly for the chained apps by its own rules shows under its row too; under that choice, the connections Advanced ties to what it asked the tool for in the ten seconds before are not logged, and those it cannot tie are logged as the tool's own. They are forwarded directly, never back into the proxy, which also prevents loops. Advanced never excludes the tool from its tunnel, but on an Android 10 near or past its last question ([ADR 0066](decisions/0066-android-10s-lost-descriptors.md)): Android names a connection's owner to a VPN only for the apps that VPN covers. So the network screen does not let the chain's tool be left out, and says why on its row; a tool left out before W9's threat model's fixes holds the chain, every session refused, and the chain section says to take it back in (C1, the audit's J2).
- **Which app is behind the port.** Advanced connects to the proxy port and asks Android who owns the other end of that loopback connection. On 2026-11-08 this gave the listening app's UID on a Samsung phone with Android 11 and on Android 17's emulator, for a port bound to 127.0.0.1, 0.0.0.0 or `::` alike, and nothing for an app outside the tunnel ([spike](spikes/2026-11-packet-engine.md)). A port number alone is only a hint: several tools share 10808, 9050 or 2080.
- **No byte to a port that is not the tool's** (W9, the threat model's fixes, C1; the audit's K1, K2, J1 to J3). An app that takes the tool's port while the tool is not listening would otherwise receive the chained apps' destinations and the password. So every SOCKS5 session, a chained app's connection, its lookups through the tool, a UDP relay's control connection (`core/net/src/engine/chain.rs`, `connect_proxy`) and the network part's own ODoH and other questions through the tool (`dns/ToolSocket.kt`), asks Android who owns the port's end right after the TCP connect and before its first byte, the tool's end as `local`: one lookup per session, never cached, so a port taken while the tool restarts is seen at the next session (on an Android 10 near or past its last question an answer holds for a minute, [ADR 0066](decisions/0066-android-10s-lost-descriptors.md)). Root's 0, which Android gives a half-open end, is asked again five times, 20 ms apart. Only the tool's UID gets the handshake; another app's UID, or none, closes the connection with nothing sent, counted apart, and wakes a search for the tool. That refusal is the hold: the chained apps wait, as when the tool stops, and go on by themselves once the tool listens on its port again. The search greets no port whose owner is not the tool's while the VPN is up, and a tool found then is used only with its owner named; at a start the remembered tool is handed to the engine only once such a search, run once the VPN's network is up, confirms it; meanwhile the chained apps are held on a port nothing answers on, and the remembered tool's own UID is handed with it, so that its own connections go directly and wait for no search (the fix round's E4). Another app found on the tool's port is said in one calm line in the chain section until the VPN stops (E9). A proxy that is not on the phone can never be confirmed, since Android names owners only on the phone: it is refused. Measured on 2026-12-01 with the project's test tool and its port stranger (`scripts/measure-tool-port.sh`, 30 connections each): on Android 11, 15 and 17's emulators and on the Galaxy A40 (Android 11), the listener's UID inside the VPN every time, the tool's or the stranger's, and none for either left out; root's 0 first in 1 of 30 on Android 15 and 17, named on the next ask, never on Android 11; a lookup takes 0.1 ms on the emulators and about 2.5 ms on the A40 (`scripts/verify-tool-port.sh` in the proxies shard holds it, with the tool moved to another port while the stranger takes its first, the search the refusal wakes finding it there with no restart). While apps go through a tool, the network screen lets no circumvention tool installed that they could go through be left out of the VPN, and a tool left out before holds the chain with a line saying to take it back in: by the tool the chain went through where it is known, else, as under ADR 0047's profile, by the table's installed tools (K J-3).
- **An app is told its own names alone** ([ADR 0038](decisions/0038-dns-of-chained-apps.md)). Of the names that apps sent through the tool look up, each app is told those it looked up itself. In 0.2.1 an app could learn which names the others had looked up. On an Android 10 that is no longer asked whose a connection is ([ADR 0066](decisions/0066-android-10s-lost-descriptors.md)) it can still learn those looked up from then on.
- **A connection keeps to its own app's way** ([ADR 0044](decisions/0044-udp-mapping-and-budgets.md)). In 0.2.1 a new connection could be taken for another app's that had used the same server shortly before. Over TCP it no longer is. Over UDP a part stays open: for thirty seconds at most, what an app sends to a server that another app just used can go that app's way.
- **Advanced must not become the leak.** When the tool stops, or a WireGuard server stops answering, the apps sent through it wait and Datapavan says so; they never go directly, which would show the network every destination from the user's own address. Under ADR 0047's profile the tool, its host and port are not kept, and are found again at each start: until then the chosen apps are held, never direct. A wipe while the tunnel runs (the button, or the connected PanicKit app) keeps the chain, the configurations' routes, the choices to send apps through a network's own proxy and blocking's settings in memory until the tunnel stops, an app installed after the wipe included. After it stops, the next start finds the stores empty, and onboarding's file gone with them. Where the network process ends while its tunnel runs, the tunnel comes back and goes on as it was, from a copy that Android keeps in its own memory, never on the disk and never a WireGuard configuration (ADR 0047, decision 7, amended on 2026-12-22); without that copy every app is held. A start the user did not make after the tunnel stopped, as Android's always-on VPN at a boot, holds every app but Advanced's own until onboarding's start step is passed: the chain's held way over every installed app, no configuration's route, an app installed meanwhile held the same way and no app left out, so that every flow is refused and none goes directly; the network screen and onboarding say so in their first line, behind the code, and the ongoing notification stays as it is. No marker of the wipe is kept on disk: the absent file is the only sign there. While the frozen copy runs, every network screen says only "Turn the VPN off to see its settings.", neutral words that still tell someone who knows Advanced that something was erased while the VPN ran, until it stops ([DESIGN.md](DESIGN.md) §8, A2). The user's own start (onboarding's start step, the network screen's switch, the tile) runs with nothing chained, as without Datapavan, until the user chooses again; onboarding's start step, by "Start" or "Not now", ends a hold the same way (N5, the maintainer's decision of 2026-11-30, [ADR 0047](decisions/0047-profile-for-phones-that-may-be-searched.md), decision 7; `scripts/verify-held-start.sh`). UDP of a chained app goes through the proxy, once the user allows it, or not at all. Checks that the chain works use the address Android itself checks connectivity with, never a Datapavan host, so the tool's operator learns nothing about the user.
- **The proxy port is a door.** Many tools leave their local proxy open with no password, so any app on the phone, even one kept out of the tunnel, can use it to reach the tool's servers and learn their address. The network screen says whether the tool's proxy asked it for a password, and what an open one lets other apps do. It offers a generated password where the tool supports one, with a user name made with it (12 random letters and digits, since W9's threat model's fixes, M11, so that the tool's own settings do not name Datapavan; a password made before that keeps `datapavan`, which the user typed in the tool, and Hiddify its own `hiddify`), opens no unauthenticated port of its own, and never writes SOCKS credentials to its log. A password does not cover UDP: no tool is known to keep other apps off its UDP relay, so the chosen apps' UDP goes through the tool only once the user turns that on, and otherwise goes nowhere ([ADR 0041](decisions/0041-visibility-and-coexistence.md), decision 5).
- **Apps' own proxies are named** (W8, part 2a, [ADR 0052](decisions/0052-apps-built-in-proxies.md)). A SOCKS5, SOCKS4
  or HTTP proxy an app set itself is read from the connection's first bytes: the flow is named by the destination the
  app asked for, once the proxy's reply confirmed the handshake, the proxy's place beside it ("an address in the
  network of X; who runs it is not known", or "on your local network"), with whether it is Android's proxy setting,
  shared by the apps that follow it, and whether a password crossed unencrypted; the password itself is never kept,
  and the bytes it passed through in the relay are zeroed. A request the server does not confirm names nothing, and a
  plain request in absolute form, which origin servers take too, keeps its flow's own address and names. Telegram's
  MTProto, WhatsApp's and Signal's proxies are inferred from where and how the app connects, each only while the app
  reaches its maker's own network by no TCP connection (substitution, on the time since the phone started), and a
  direct connection within ten minutes takes a name back whole, in the log too; a hello counts as a fake-TLS cover
  only where no answer Datapavan holds gave its name the address, the app did not look the name up through Datapavan,
  and Datapavan sees the app's lookups at all (Private DNS not strict), and a cover never names the flow. Signal's fronting
  counts as going directly, and what its web view opens after a payment's host is not its proxy. The tool's own flows
  and the apps chained or tunnelled through it are not read: they carry the tool's traffic. An app's own proxy's first
  hop (its address, name and network, and a messenger's cover name) is shown in "Now" while the connection is open and
  for ten minutes after it ends, whatever the switch (ADR 0052, decision 8). It is logged, with the destination asked
  for, only under the one switch "Log where apps connect through your tool, WireGuard or a proxy", or for an app the
  user chose on its row or its page, "Log where APP connects through a proxy" (the proxy record's unit C, R3), which
  the engine decides per flow and does not apply to a flow it reads as through Android's setting or a local proxy, nor
  to a tool's or Android's PAC proxy (a PAC file's proxies, and the setting given by name, can escape that reading:
  ADR 0052's limits for the choice);
  otherwise the log keeps its kind, the facts that name nothing and its trackers' marks, matched on its names before
  they were left out, and the destination is not shown either. The choice is kept by package and first install time,
  never by UID, so a reinstall or a package that joins the app's UID ends it. The switch is on the network screen wherever a row points to it. Under [ADR 0047](decisions/0047-profile-for-phones-that-may-be-searched.md)'s profile the switch is off whatever is stored: drawn off and greyed with the line that the profile sets it, handed to the engine as off at once when the profile turns on, with the chain and the routes otherwise as they were (never a chain turned off, which would send the chained apps out directly), and its stored value set off, which turning the profile off does not restore; so a first hop keeps its ten minutes, and chained and tunnelled apps' destinations are never shown (W9, part 3). There the choice for one app is "Show in full where APP connects through a proxy", lasts until the screen turns off and records nothing, and the clear at each screen-off and screen-on also sets back to nought the counters that tell a kind of app behaviour, the proxies' and blocking's among them. Proxies inside
  TLS or QUIC, and those on the phone itself, whose loopback never enters the tunnel, are not seen, but for Android's
  PAC proxy, whose connections for other apps, left-out apps included, come into the tunnel under its own name and
  say so.
- **The facts of an app's own proxy** (the proxy record's unit B, ADR 0052 decisions 4 and 9), kept whatever the switch:
  whether it is Android's own setting, matched by its address or a name Android's resolver gave it and never by an
  app's own resolver's answer; whether it is on the user's own network, decided once by the network beneath's on-link
  prefixes and kept in the log's version 7; and, on a messenger's record the engine took back or never named for
  substitution, that Datapavan could not tell. A plain request to Android's setting is left out of the record as a
  confirmed proxy's, and shown in "Now" for its window. A circumvention tool's own proxy rows say so, the tool known by
  its signing key, never its package name. "Now" says which of Android's own proxy settings is set, the whole phone's
  first.
- **An app's own SOCKS5 relay** (the proxy record's unit U, ADR 0052): once an app's own SOCKS5 server confirms its
  `UDP ASSOCIATE`, and while that control connection is open, the app's UDP that goes directly to that same server at
  the port its reply names, or comes in from that server, is the app's own proxy's, with its first hop: shown in "Now"
  for its window, and logged under the switch alone, as for its TCP. The tie is at the server whose own bytes
  confirmed, never at an address the reply names: a reply naming another address ties nothing there, and that address
  stays in the log, as before. On a flow the app began, the first datagram's SOCKS5 header gives the trackers' marks
  and, with the switch on, where the app asked to go; a fragment or a header that does not parse gives none, later
  datagrams on the flow are not read, and no hello names the flow, only marks it. At most 16 associations for each
  app and 256 in all are tied at once; an association ends with its connection, and none crosses a restart of the
  tunnel.
- **The network's own proxy** (the proxy record's unit S2, [ADR 0052](decisions/0052-apps-built-in-proxies.md),
  decision 11): where the network beneath names a direct HTTP proxy in its own settings, the engine sends a direct
  app's TCP that cannot connect directly through it by `CONNECT`, by address first, as Android would have given the app
  the proxy without the VPN; with the switch "Send apps through this proxy" in "Now" on, the proxy is their only way.
  Chained apps still go only to the tool and tunnelled apps into their tunnel: nothing of a chained app, and nothing
  a tunnel carries, reaches that proxy, and on a network that requires its proxy a WireGuard tunnel's UDP fails, as without Datapavan. The tool's own
  connections are a direct app's: they may go through the proxy by address, never by name (not yet measured with a real
  tool). The VPN's link gets no proxy. A proxy on the phone itself is never used; where its port is a known tool's,
  "Now" names the tool and offers the chain.
- **Proxy-like behaviour** is to be flagged and, later, blocked (both planned, neither built): many distinct destinations in a short time, sustained upload, or activity while the screen is off. Thresholds come from measurements, and a flag says what was seen instead of accusing the app. Detection counts destinations in memory, so it does not need the destination log that is off by default for chained flows.
- **Per-app choice.** The user decides which apps go through the tool, and which through which WireGuard
  configuration. Everything else goes directly or is blocked.
- **WireGuard upstreams** (W7, ADR 0035). A chosen app's own IP packets go into the WireGuard session with the
  configuration's address as their source, their checksums updated, so its TCP runs end to end with the
  server; no second TCP stack, no upstream socket of Advanced's for it. Back from the tunnel a packet passes only
  from inside the peer's `AllowedIPs`, to the configuration's address, on a flow a local app started; anything
  else is dropped and counted, so a tunnel opens no inbound path either. ICMP errors are passed on with their
  quote swapped back. The chosen app's lookups to Datapavan's DNS address go to the configuration's DNS server
  through the tunnel; its names never reach the network's resolver. A destination the tunnel cannot carry,
  outside a narrower `AllowedIPs`, or IPv6 when the configuration has no IPv6 address, is refused at once;
  "Local network directly", per configuration and off by default, lets the chosen apps reach a printer or a
  NAS. Flows Android names no app for, and every app's ping, go through the default configuration, the one the
  user chose, while any app goes through one. Its "Local network directly" holds for what such flows send over UDP, whose app Android
  often does not name (on Android 17 they are refused there, since no app's own permission is known). Their TCP connections go through the default
  configuration to the local network too, since they are not known to be a chosen app's. The network screen says so
  whenever a configuration exists, and while the
  default cannot be opened they are refused, never sent through another configuration. While a tunnel's server does not answer, or its configuration is not set, its apps wait and
  Datapavan says so; they never go directly. On a network switch the tunnel's own protected socket is made anew and
  the server told at once, so the chosen apps' connections go on. A server given by name is looked up by
  Datapavan's own encrypted resolver (ODoH by default, W8's part 1); only outside the strict setting, when no
  encrypted way answers, does the network's resolver, and then Datapavan says the network could learn which provider
  the user chose. The tunnel keeps the TUN's MTU: a tunnelled SYN's MSS is clamped to the
  configuration's MTU, and a larger packet gets "fragmentation needed" or "packet too big", as from a router.
  Their destinations are logged only under "Log where apps connect through your tool, WireGuard or a proxy", as chained apps' are.
- **The way in** (W7, part 2, ADR 0035). A configuration comes from a file (Android's documents screen, no storage
  permission) or a QR code: a photo the phone's own camera takes for Advanced, which never holds `CAMERA`, or a
  picture picked in the photo picker, read with ZXing's core in an isolated process with no permissions. Before
  anything is saved, Datapavan shows what it does and never a key: the server, the addresses, the DNS server, whether
  only some destinations go through it, whether it has a preshared key; the apps it names become a proposed choice
  to confirm, never applied silently. Since any app can put a file into Downloads under a provider's name, it asks to compare
  the server's address with the page where the configuration was made, and says that the file's name proves nothing
  ([ADR 0072](decisions/0072-a-providers-wireguard-file.md)). Once the configuration had its first handshake, a button deletes the
  chosen file, whose copy of the private key anyone who can read it could use: only a file in the phone's own storage, picked from
  Downloads or from the phone's folders, only the very bytes that were read, and only while the page is open, since nothing of it is written down. Advanced keeps at most eight, each wrapped with AES-256-GCM under an Android
  Keystore key, in StrongBox where the phone has one; the text is opened only to be handed to the engine, and
  zeroed. Each app's way, directly, through the tool or through one configuration, is set in one place on the network
  screen; removing a configuration asks whether its apps wait or go their other way, never directly unasked.
- **Tracker blocking** (W8, part 3a, [ADR 0053](decisions/0053-tracker-blocking.md)), off until the user turns it on.
  Only hosts of Datapavan's own graded table (`data/blocking`) are blocked, each graded by what it does (only
  tracking: blocked; also the app's own sign-in, storage or push: kept; both, as `graph.facebook.com`: decided by the
  app's own code), the same in every app, the tracker's own company's included. A blocked lookup gets "no data"; a
  connection's first bytes are held while they read as an unfinished TLS or QUIC hello or HTTP request head, and a
  blocked one is reset (QUIC: "port unreachable") before any byte of its payload leaves, to the server or the user's
  tool; an address is blocked by itself only when an answer Datapavan passed tied it to blocked names alone, outside any
  CDN or cloud. Browsers are left out unless the user includes them; preinstalled apps, Android itself and Play
  services are not covered. What goes through a WireGuard configuration runs end to end inside it, and no hello is read
  there: a tracker is blocked by its lookup alone, and over TCP by an address tied to blocked names alone. Connections
  Android names no app for are covered whichever app they come from, since nobody can tell; while any app goes through a
  configuration they go through the default one, and are blocked no further than what else goes there; a host whose grade
  depends on the app stays reachable in them. A circumvention tool's connections, the user's or
  another known one's, are never blocked where Android names it, since they may show any popular host's name; the user's
  tool's own tracker lookups only by an option. One Android names no app for may be a tool's, and is left alone where it
  goes to a server that a tool looked up through Android. Datapavan cannot know a server set by its address, one the tool
  looked up its own way, or any on Android 10, whose lookups have no app's name: such a connection is blocked if the name it
  shows is a tracker's. One tap in "Now" allows an app's trackers for an hour, one tap blocks them again, and a ten-minute pause
  lifts every block; it works within seconds, since apps keep a failed lookup for a moment.
- **Internet per app** (Guard, [ADR 0067](decisions/0067-internet-per-app.md)), nothing limited until the user chooses it on an app's page: "No
  internet", "Internet only while you use it", and "Not on mobile data" or "Not on Wi-Fi" under the choices that leave it some. It is decided by the app alone where
  a connection's way is chosen, before a tool, a tunnel, a cache or a tracker's row: a lookup gets the empty answer, a TCP connection a reset, a
  datagram "port unreachable", and nothing of it leaves the phone, no handshake either; what is open ends as the choice is made and as the phone changes to a
  network the app is kept off. "While you use it" is what "Now" calls in use, on screen or left at most 30 seconds ago, asked of Android's record at the moment a
  connection opens, with no accessibility service; it needs usage access. While any app is limited, Android is asked whose a connection is before anything
  is dialled, and what it names no app for is refused, unless the user lets it through. One tap allows an app for an hour. It holds only while
  the VPN is on, and not in the moments when Android sets it up again; what another app fetches for it still comes; past Android 10's
  budget of questions ([ADR 0066](decisions/0066-android-10s-lost-descriptors.md)) it does not hold until the phone is restarted.
- **Proxy mode, step by step** (W8, part 3b; [ADR 0041](decisions/0041-visibility-and-coexistence.md), "How the
  per-tool guides are built"). Every tool of the table has a page (`data/tools/guides.tsv`): the steps to run it in its
  proxy mode, read from its source at a release tag with a line of code for every step and label; or, for a tool that
  runs only as a VPN, that Advanced cannot run beside it, with W7's import where its provider issues WireGuard files; or
  that its steps wait until it is tried with Advanced, where its code is closed or its source does not settle them. A page says
  where the switch is, the listener and its port, whether a password can be set, what the tool asks for, what Datapavan
  does next and how to go back. Where the tool's profile sets its listener (Clash Meta for Android, sing-box), the page
  has the user set a port it names, 7890 and 2080, and Advanced's finder greets that port: no port is typed into Datapavan.
  The tool's labels are quoted from the installed tool itself, by their resource names, in its language, the phone's
  or Datapavan's; a label it keeps elsewhere is the data's. Android hides a VPN's owner, so the chain section links the
  guide of every installed tool of the table; the website has the same text under `docs/site/guides/`, and onboarding
  (W9) links them. They never link to a download and never recommend a tool. The order follows the maintainer's tool
  usage matrix, then the table; tools other than the four tried on 2026-11-11 wait for a device check.

## Onboarding, the checklist and the tiles (W9, part 2)

Built on `w9-onboarding`, 2026-11-30, from W9's second brief and its audit (2 critical, 7 major, 6 minor) with the
S-tier verdict's two checks (a TalkBack walk, and the screens in a right-to-left language).

**Onboarding** (`network/setup/`) opens at Advanced's first start, before the network screen, and again from Settings
("Set up again"); a step left unfinished resumes where it was, and every answer can be changed later. It asks the
questions and starts the network part, nothing more: (1) what Advanced does and what other apps can see (ADR 0041,
decision 1); (2) ADR 0047's question, the one screen both editions compose (`safety/ProfileQuestion.kt`), with ADR
0046 (a)'s summary below it, and the summary's line on the microphone and the cameras, off until turned on (from 0.3.0), "Yes" and "I'm not sure" asking for Advanced's own code first; (3) how long the log keeps
flows, none chosen in advance and the step left out under the profile; (4) the tool found and every installed tool's
guide; (5) the start, with Android's notifications asked in its context. While ADR 0047's switch is unasked and no code
is set, the first two steps, the only ones shown then, are not behind Advanced's lock, since nothing is kept then and the
question must come before any code; from the answer on every step is, from the moment the answer is stored ("I'm not
sure"'s screen of costs included), a code set while the switch is unasked guards the question too, and the setup
checklist always is guarded, so that before the answer it asks for the code first as every other network screen does
(W9 part 1's review K1; part 2's review O3 and O4). Behind the lock onboarding reads nothing of its stores until the lock
is open, and a rotation hands its count over as every guarded screen's (part 2's review O2). A wipe deletes
onboarding's file (ADR 0047, decision 7), so onboarding runs again after it, behind the code the wipe keeps; until its
start step is passed, a start Android makes on its own holds every app, and each of its pages says so in its first line
once the code is typed (N5). No screen names a country, and nothing reads the phone's location, SIM or language to guess an answer.

**The VPN slot is never taken behind the user's back.** `VpnService.prepare` does not only ask: for an app that holds
consent it makes that app the prepared VPN at once, which tears down the VPN that runs (AOSP's `Vpn.prepare` calls
`prepareInternal` for a pre-consented package). On the Android 15 emulator, the tile's first build, which called it to
learn whether consent was held, took the lab's own VPN's slot with no dialog, and its apps would have gone out directly.
So the start, the network screen's switch and the tile first read whether a VPN that is not Advanced's is up (the
active network's transports, and every network Advanced sees); while one is, they say "Another VPN is on. Starting
Datapavan turns it off, and the apps it carried would go out directly. Put your tool in proxy mode first.", link the
installed tools' guides, and call `prepare` only after a second, explicit tap. A tool that is prepared but has not
set up its VPN yet (one still connecting, a VPN built into Android) has no VPN network to be seen; so the tile decides
its tap without `prepare` and calls it only after the phone's unlock, for a start decided again then, and once Android
has taken the slot from Advanced's run (`onRevoke`: another app's VPN, or the user in Android's settings, which the app
cannot tell apart) it opens the network screen rather than start, until the user's own start or stop. The screen then
says that the VPN was last turned off by another VPN app or in Android's settings, and that if another VPN is on or
still connecting, starting turns it off (W9 part 2's review T2).

**The setup checklist** follows the start, and is reachable from Settings and the network screen, which counts its
items that need a look: notifications, the summary's own switch, under it from 0.3.0 that of its line on the microphone and the cameras and that
of the notice of their uses, and under that one the notice's switch for marks, none recommended nor on beforehand, Android 17's local-network grant (sharing "Now"'s flag
that Android was asked once), Private DNS by mode (strict named as sending every lookup to the provider past Advanced,
never asked to be turned off, a look needed only where a tool's chain needs off or automatic; before the tunnel only
strict can be known, and under it automatic's encryption is refused, ADR 0042 decision 9), always-on with "Block
connections without VPN", the battery manager, the tiles, and the retention again when the profile is turned off.

**Always-on after Advanced's own stop.** AOSP's `Vpn` (read at android-11.0.0_r48 and android-17.0.0_r1) starts an
always-on VPN only when the setting is made, when its package is replaced, and at a user's first unlock after a boot
(`VpnManagerService.startAlwaysOnVpn`); when the app closes its tunnel, `interfaceRemoved` disconnects it and nothing
starts it again, and under lockdown no app has traffic until it starts. On the Android 15 emulator, with always-on and
lockdown set through secure settings and a reboot, Advanced read both (`isAlwaysOn`, `isLockdownEnabled`, which Android
answers only to the VPN's own app while its tunnel is established), and stopped by Advanced the tunnel stayed down for
the 95 seconds watched; an install of a new build started it again, as `onPackageReplaced` says. So under lockdown the
tile's and the screen's Off first say that no app will reach the internet until it starts again, and stop only on a tap.
Android does not start a running VPN again when the user turns always-on or lockdown on in its settings
(`Vpn.setAlwaysOnPackageInternal` leaves an app that is already prepared as it is), so the start's reading would go
stale: the tile's Off, the screen's stop and the checklist read both again from the running tunnel at each decision
(W9 part 2's review T1).
Since 2026-12-22 the network part starts its tunnel again by itself after its process died and after an update of
Advanced, only where the tunnel was meant to run, never after the user's stop, over another VPN or before onboarding, and three times in
a row at the most ([ADR 0034](decisions/0034-network-permissions.md), amended that day).
A restart without always-on leaves the tunnel off, and the tile says "Off until you turn it on", from the boot count the
running tunnel keeps (`network_state`).

**"Pause app activity if unused" exempts no VPN app.** PermissionController's `HibernationPolicy` (read at
android-13, 15 and 17 tags, and Android 11's `AutoRevokePermissions`) exempts input methods, notification listeners,
accessibility services, wallpapers, voice services, print services, dreams, autofill and device admins, among others,
but nothing for a VPN, always-on or not; a running app is skipped at a run, and "unused" is the last time Advanced was
visible or a component of it was used. On the Android 15 emulator, with the threshold set to a second and the job run by
hand: a running tunnel was skipped; Advanced stopped was hibernated (Android 12 and later stop a hibernated app); the
user's switch off for Advanced kept it from hibernation. Android 11 only revokes runtime permissions, of which Advanced
holds none there; from 13, `POST_NOTIFICATIONS` is never revoked; on 17, `ACCESS_LOCAL_NETWORK` would be. So from
Android 12 the checklist reads the switch (`isAutoRevokeWhitelisted`) and opens it for Advanced
(`ACTION_AUTO_REVOKE_PERMISSIONS`), with Android's own label, saying that Android would stop Advanced and, from 17,
take back its local-network grant; on Android 11 it shows nothing of it (W9 part 2's claims review). ADR 0034's open
question 6 is settled.

**Battery.** The checklist says, without a permission, whether Advanced is in Android's "not optimised" list (said, not
asked for: the network part keeps network access without it, ADR 0034), whether its background use is restricted, and
whether it is in the restricted standby bucket, which stops the log's expiry job; it opens Android's list, never the
one-app dialog. Then the maker's own battery manager, by `Build.MANUFACTURER` and the Android version, from
`data/battery/steps.tsv`: Samsung's (One UI 2's "App power management"; from One UI 3 "Background usage limits" with
"Put unused apps to sleep", "Sleeping apps", "Deep sleeping apps" and "Never auto sleeping apps", as the Galaxy A40's
screens showed them on One UI 3.1, the step naming Samsung's older "Never sleeping apps" too, since the name follows
the version of Samsung's Device care app; the rows for Android 15 and later marked for the maintainer's look on the
A56), Xiaomi's (MIUI 14 on Android 12 and 13, HyperOS from 14), Huawei's (EMUI, Android 10 to 12), realme's and vivo's
(Funtouch OS, Android 10 to 13), every step with its source, the maker's own help page first and dontkillmyapp.com (CC
BY 4.0, credited in NOTICE) only where none gives it, each range stopping where its source stops. Oppo and OnePlus have
none: no page of their own could be read or found, and dontkillmyapp.com's steps for them name no version Advanced runs
on (Oppo's are for Android 9, OnePlus's of the OnePlus 6 era, with no OxygenOS version; W9 part 2's review K3). `scripts/battery-guides.py` holds every row to its source and licence.

**The summary notification** (ADR 0046 (a)) is posted by the running tunnel, on a channel of its own, low, silent, no
badge, hidden on the lock screen and local only (`FLAG_LOCAL_ONLY`, which Wear OS's bridge honours: not sent to a
paired Wear OS watch), kept nowhere by Datapavan (Android's notification history, where the user turned it on, keeps
it 24 hours, as it keeps every notification): "In the last 10 minutes, N apps you were not using sent
X", or for five minutes after the screen comes on, while it was off, and after it how much more was sent with no app's name.
Where no app did but more than the floor went out with no app's name, it says how much, and that short connections often
have none, or, on an Android 10 that is no longer asked, that Datapavan does not ask (ADR 0066). Where an app sent only while its notification could show, or its state was not read
in time, or an app was left out of the VPN at any moment of it, or the VPN was not up for all of it, so that Datapavan did not see
everything, it says that Datapavan saw no app send in the background, and that no app sent where nothing but apps in use did.
Without usage access, or for a time in which an app sent before the first unlock, it says nothing. The tile and "Now" say the
same from the same numbers; counts and sizes only, the tool not counted, its
floor 0 until the lab run sets it with "Now"'s, and the A40's paired battery measurement is that lab run's. It is posted
only after the question was answered "No" with it left on, never under the profile; a tap opens "Now" behind the lock;
dismissed, it comes back at the next start.

**What shows of the sensor log outside the app** (from 0.3.0; ADR 0060, decision 3, amended 2026-12-25), each after a yes of its own and neither
saying anything of a phone call. For five minutes after an unlock the summary first says up to how long the microphone and the cameras were in
use while the screen was off since the unlock before, in steps, over the traffic's sentence or, without usage access, alone. The log works it out
once, as SystemUI tells of the unlock (`ACTION_USER_PRESENT`) or, with no lock, as the screen comes on, and only then asks for the summary's
reading (`SensorWatch`), so that the line neither comes a minute late nor changes while it stands: Android's notification history keeps each
change of a text with its time. And a notice of its own, on a channel that is there only while its switch is on, gives the number of uses since
"Now" last showed them; where Android does not show it, by the switch for all of Datapavan's notifications or by the channel's, nothing is posted,
the number goes on, and the checklist says so with the way to Android's page. By a third yes the notice counts the apps
with a mark too, in the same number. Turning "Keep nothing on this phone" on takes all three yeses away.

**Two Quick Settings tiles,** "Datapavan" and "Pause blocking" (ADR 0046 (c); ADR 0053 decision 6 (c): one tile has one
tap, and the pause's point is one tap), in the network process, exported with `BIND_QUICK_SETTINGS_TILE`, accepting
nothing from any intent. They are not active tiles: SystemUI binds them each time the panel shows them, they draw from
the phone's state then and once more without a count as it closes. An active tile is drawn only when its app asks, and
Advanced has no boot receiver, so after a restart SystemUI showed the state it had saved before ("On" for a tunnel that
was off), and Android 12 and later keep only an active tile's last state on their disk (`CustomTileStatePersister`).
Counts show only while the phone is unlocked and the screen on, never under the profile nor before the question. A tap
that opens a screen goes to SystemUI at once, which asks for the phone's unlock before it shows it (onboarding before
the question, the consent, another VPN's words, lockdown's confirmation); a start, a stop or a pause runs only after
the unlock (`unlockAndRun`), decided again then. The pause goes through the network screen's own handover to the
engine, a second tap resumes, and the tile counts its minutes down. A long press opens "Now" through an exported
activity for `ACTION_QS_TILE_PREFERENCES` that reads nothing of its intent, after the phone's unlock and behind
Advanced's lock.

Checked by the JVM tests (`setup/`, `tiles/`, `summary/`), `scripts/battery-guides.py` in `check.sh data`, and
`scripts/verify-onboarding.sh` in the onboarding shard: CI runs it on the Android 15 emulator, and
`scripts/emulator-shards.sh` on the Android 11 and 17 emulators too before a push.

## Engineering constraints

- **Battery:** one engine thread, event-driven, no busy loops, batched reads. Target: ≤ 3 % extra battery per day, measured on the Galaxy A40.
- **Memory safety:** with the Rust stack of ADR 0012, every parser (IP, TCP, UDP, DNS, TLS, QUIC) lives in the packet engine's crate, `datapavan-net`, where `unsafe` is forbidden, and is fuzzed with `cargo fuzz`.
- **Size:** the network part's native library (`libdatapavan_network.so`), stripped as Advanced's release APK ships it, stays within 2 MB on arm64 and armv7 and 2.25 MB on x86_64, held by a gate in `scripts/check.sh android` (the maintainer, 2026-11-19, after W7's spike, and 2026-12-09 for x86_64: [ADR 0035](decisions/0035-wireguard-upstream.md), question 3). Before WireGuard the library was 1.38 MB on arm64 (1.22 on armv7, 1.59 on x86_64); WireGuard's core adds about 0.13 to 0.21 MB.
- **Samsung and other OEM battery managers:** the setup checklist's battery item, with the makers' own steps from `data/battery` (W9, part 2, below).
- **Interoperation:** Advanced's WireGuard is checked through its own engine against both reference implementations,
  the Linux kernel's WireGuard and wireguard-go, never against its own core alone: `scripts/check.sh wglab` and the
  emulator's `wireguard` shard, on CI where the WireGuard code or its checks change and every week, the weekly run
  with a rekey, keepalives and a cookie reply under load; on CI a check that cannot find its peer fails
  ([ADR 0035](decisions/0035-wireguard-upstream.md), "How it is built (W7, part 3a)").

## The spike

Done in November 2026: three engines measured on emulators and the Galaxy A40, with an idle night on
all of the A40's apps. Findings in [spikes/2026-11-packet-engine.md](spikes/2026-11-packet-engine.md),
the choice in [ADR 0012](decisions/0012-packet-engine.md).

## Licence hygiene

Several existing Android firewalls (NetGuard, TrackerControl) are GPL-licensed. We study their ideas
and publications, but we do not copy their code into this Apache-2.0 project.
