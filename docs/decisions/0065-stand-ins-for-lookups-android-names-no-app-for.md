# 0065. A stand-in address for each lookup Android names no app for

- Status: Proposed (option B of ADR 0058's point 9; its acceptance is the maintainer's, after the runs that "What
  stays open" lists)
- Date: 2026-12-22
- Decided by: nobody yet. The maintainer chose on 2026-12-09 to have option A in 0.2.0 and B after it, in a record of
  its own («الف حالا، ب بعدا»). This draft was written with AI help, from the prototype's runs of 2026-12-11, 12 and
  22 and BH8's first unit ([record](../spikes/2026-12-bh8-stand-ins.md)).
- Builds on: ADRs [0035](0035-wireguard-upstream.md) (question 7), [0038](0038-dns-of-chained-apps.md) (the
  stand-ins), [0042](0042-dns-of-apps-that-go-directly.md) (the encrypted ways),
  [0044](0044-udp-mapping-and-budgets.md), [0047](0047-profile-for-phones-that-may-be-searched.md) (the clears),
  [0052](0052-apps-built-in-proxies.md), [0053](0053-tracker-blocking.md) and
  [0058](0058-lookups-android-names-no-app-for.md), whose decisions 1 to 7 stay as they are and are called A here.
- Would amend, on its acceptance: ADR 0058 (decision 8's lines on the screen, decision 9, Costs), ADR 0038 (the map
  also holds these names) and ADR 0047 (the row on the engine's answers); DESIGN §8.2 (A4 (c)) and §13.3 (BH8);
  PRIVACY.md.

## Context

On Android 10 the system's resolver asks for every app from its own UID, 1051, so the network part cannot tell whose a
lookup is. A sends each such lookup by a way that is safe for all: the default tunnel while a tunnel carries some app,
else Datapavan's encrypted ways and then the tool. It gives the app the real address, and routes the connection by the
connecting app's UID, which Android does name. What A cannot do on Android 10, it says itself (ADR 0058, Costs): a
tunnelled app's trackers are blocked only by address; an app of a second tunnel gets the first one's answers; a
chained app connects by address, not by name; a fake-TLS proxy is not inferred.

B answers such a lookup with an address of Datapavan's own, a stand-in, and remembers the name. When an app connects
to it, Android names the app, and only then is the route decided, for the name: directly, in its tunnel or by the
tool.

A prototype of B exists in the engine, behind a build feature that only the lab's debug build turns on
(`core/net/src/engine/standins_b.rs`). Tags below: **[run]** measured on the Android 10 emulator, on 2026-12-11 and 12
here and on 2026-12-22 on GitHub (run 51026981333), by `lab/android10-dns/b-run.sh`; **[test]** held by the engine's
tests; **[code]** read from the code; **[source]** read in the named project's source in the research of 2026-12-10;
**[open]** not measured.

## Decision

1. **The gate is per lookup.** B answers a lookup when Android names no app for it (UID 1051, to the network part's
   own DNS address) and a tunnel or the tool carries some app. Nothing else is asked: not the Android version, and not
   who else looked something up. A lookup an app makes under its own UID keeps its app's way.

   The prototype's first gate turned B off for a minute at any app's own lookup. On Android 10 Chrome and the Google
   app make lookups of their own, so B answered none in either case with the image's apps [run]. Per lookup, a name
   fetched right after an app's own lookup gets its stand-in, directly, in a tunnel and through the tool [run].
2. **The answer.** An A question gets a stand-in from ADR 0038's range, 198.18.0.0/15, to live 0 seconds; AAAA gets
   "no data"; HTTPS and SVCB lose their address hints and keep the rest; a stand-in's reverse lookup gets its name.
3. **Only where A's own way gave an address.** The real answer is fetched first, exactly as A would, so B sends no
   name anywhere A would not. A failed lookup, a name that does not exist and a blocked name reach the app as they
   are. Giving the stand-in before any answer saves that fetch (44 to 53 ms directly, 70 to 82 through the tool, on
   new names alone [run]), but turns "no such name" into a refused connection, which apps read differently; it stays a
   lab variant.
4. **Always the real answer:** local names and the network's search domains; answers whose addresses are all local, so
   that printers and casting work; the tool's own server names (ADR 0058, decision 4); time servers, STUN and TURN,
   and the connectivity checks of the systems and browsers, by a short list in the code.
5. **The connection goes by its app's route, and every check that reads an address runs again on the real one** before
   anything leaves: Android 17's local-network rule, tracker blocking's address ties, "local network directly", the
   network's own proxy.
   - A direct app's is dialled by name, resolved again on A's way: from the answer kept there, or asked again. IPv4
     addresses are tried first.
   - A tunnelled app's goes into its own tunnel, resolved by that tunnel's DNS server.
   - A chained app's goes to the tool with the name, as on Android 11 and later.
   - One to a stand-in the map does not hold is refused, so that the app looks the name up again.
6. **The map** is ADR 0038's, shared with the chained apps' names. It holds at most 4,096 names, each stored once, and
   lets no name go within 2 minutes of its last use: a lookup that finds it full of younger names gets A's answer. It
   is in memory only and is never logged. The cap alone is already in the code that ships: the chained apps' map on
   every Android version has it from 0.2.2 (16,384 before).
7. **Android's Private DNS in strict mode keeps working** (found by BH8's first unit; the prototype broke it). Android
   10 looks its provider's own name up at the network part's DNS address and holds the answer for as long as the
   network lasts. Given a stand-in, its encrypted lookups went to one and were refused as those of a UID no package
   holds [test], which leaves the phone without any name, as before ADR 0058. So Android's own encrypted DNS over TCP
   to a stand-in (ports 853 and 443, by the UIDs of ADR 0058's decision 1) is dialled by name, directly: names then
   resolve by the provider, as under A [run]. The map keeps that one stand-in through every clear and past its cap
   [test].
8. **The tool's server name** is learned from the tool's own connection to its stand-in, under the conditions A learns
   it by, so what may go in plain stays what A allows: that name alone, when nothing else answers. As under A, it is
   not learned while some app made a lookup of its own in the last minute, a browser for one. B could learn it then
   too, since a stand-in stands for one name; that would widen what goes in plain, so it is left to a later decision.
9. **Not in a release until three things are built:** the connection log and "Now" show the address a flow really went
   to, in place of the stand-in; two names of one address on one app socket are both carried directly (UDP); and the
   lines of ADR 0058's decision 8 say what B does.

## What each app gains and loses, on Android 10 while some app is routed

| | Gains | Loses |
|---|---|---|
| A tunnelled app | Its own tunnel's DNS server decides its addresses, also with several tunnels; tracker blocking by name, for TCP and UDP | A name with IPv6 addresses alone does not connect; up to one lookup in the tunnel at the first connection |
| A chained app | The tool gets the name and resolves it where its traffic leaves, as on Android 11 | Nothing measured: B adds no time through the tool [run] |
| A direct app | Exact names for its flows, also behind shared addresses; tracker blocking by name before the connection | Its connections now depend on Datapavan's map, which ADR 0038 refused for direct apps; UDP to a name with IPv6 addresses alone does not connect; no IPv6 where a name has both; at a new name, the name asked again at the connection: 14 to 44 ms more on the oblivious way, about 7 on the presets, nothing measurable where the answer is kept [run] |
| Every app | A fake-TLS proxy can be inferred as on Android 11, once the real address is given to that check too (decision 9) | Its names resolve to 198.18.0.0/15, which any app can read as "a tool that uses stand-ins runs here"; `ping` by name is refused; an app that hands an address to another device or compares it with its own list gets a stand-in |
| The circumvention tool | Reconnects wherever it does under A [run] | Nothing new |

**What B does not change:** which servers see the names. The fetch goes A's way, so with a tunnel its provider still
learns the direct apps' names, and a name that only the tool's far end or a second tunnel's server knows still fails,
as its fetch does. ADR 0058's Costs expected B to end that; with the fetch it does not. Two ways to do it later,
neither taken here: a stand-in also for a name that A's way says does not exist, which gives direct apps a refused
connection instead of "no such name"; or the names' zones given with the tunnel, from its configuration.

**What a browser may meet [open].** Chrome counts 198.18.0.0/15 as the device's own addresses (Local Network Access).
A page reached at a real address, from Chrome's own lookup, that loads a part from a name Android's resolver answered
with a stand-in would be such a request, which Chrome asks the user about or blocks. The gate per lookup allows that
mix, which the prototype's first gate mostly kept out. How often Chrome falls back to Android's resolver is not known;
it must be measured in a current Chrome before B is on.

## What a searcher finds in memory

- **The phone unlocked, and every screen of Datapavan's:** nothing of the map. No screen, log or release dump shows
  it.
- **The memory of the running network part,** read by an extraction that can (DESIGN §8.2, A4 (c)): up to 4,096 names
  that any app looked up through Android's resolver, the last ones used, each with the moment of its last use. Under A
  the same memory holds much of it: the names given to up to 8,192 addresses, kept from an hour to a day. B adds the
  names' order and times, and names that were looked up and never connected to.
- **Under the profile** (ADR 0047) the map is cleared at each screen-off and screen-on, but for the names of flows
  still open and for the name of the Private DNS provider, which Android's own settings show. A clear frees the names'
  memory and does not overwrite it [code].
- **In another app's files or logs:** an address of 198.18.0.0/15 and no name; without the map it cannot be read back.
  Addresses are given in order from the start of the network part, so two of them tell which name was looked up first.
- **After the network part ends** nothing of the map is left. It is written nowhere.

## How this stands against the field

| | RethinkDNS [source] | sing-box, and the tools built on it [source] | This record |
|---|---|---|---|
| When | A setting, on by itself from Android 11, behind an advanced one below it | Always, for the whole tunnel | Only while some app is routed, and only for the lookups Android names no app for |
| Which app a lookup is for, on Android 10 | Decided at the connection | Not told: apps are left out of the VPN instead | Decided at the connection |
| The real answer fetched first | Yes | No | Yes, and only on the way A uses |
| Time to live; a name kept | 0 s; at least 8 s, and 2 minutes more at each use | 600 s; written to a file if set | 0 s; at least 2 minutes after its last use, in memory alone |
| Ranges | 100.64.0.0/10 and an IPv6 one | 198.18.0.0/15 and an IPv6 one | 198.18.0.0/15 |
| Tunnels | Every connection ends in its own network stack and is made again | The same | The packet's address is changed on its way, with no second network stack |

RethinkDNS is the only tool of the field's that does this on Android 10. This record sends fewer names out, keeps the
map off the disk, and leaves alone every phone and app that does not need it. It is behind both in one thing,
IPv6-only names, and behind sing-box in another: it does not read the name a connection itself sends to route an app
under strict Private DNS, where every lookup is encrypted past Datapavan, so there A stays.

## What was measured

On Android 10 emulators [run]; the [record](../spikes/2026-12-bh8-stand-ins.md) has the method, every number and what
the runs' own scripts had wrong.

| Question | 2026-12-11 and 12, here | 2026-12-22, on GitHub, with this record's gate, cap and Private DNS rule |
|---|---|---|
| The whole fetch of a name used before, against A | +0 to +1 ms at the median, five ways | +0 to +1 ms on four ways, 9 less on the fifth |
| Of a new name, the connection alone | +44 ms on the oblivious way, +7 on the presets | +14 and +6.5 |
| A handover, a change of addresses, the process killed, ADR 0047's clear | No failed try, under A or B | The same |
| The tunnel stopped | No try went to a stand-in after it | One did and timed out; the next, 2.1 s later, was answered |
| Names in plain | The tool's own alone, where A sends it | The same |
| A full map of 4,096 names | +1.2 to 1.6 MB | +1.2 MB; with the release alone 28.4 of 36 MB |
| CPU | 22 ticks against 21, 100 fetches | Connections 262 against 263, downloads 1,953 against 1,985 |
| Strict Private DNS, its provider at a public address | Not run | Names resolve by the provider, over connections to its stand-in |

- **The memory's budget** is judged with the kernel's huge pages off. Android 10's emulator image has them on, and
  there the release alone, with nothing of B, reads 37.3 MB for the same live memory.
- **The cap** was lowered on 2026-12-11 because 16,384 names passed the budget on that image. By its live size, 4 to 5
  MB, the old map would fit without huge pages. The lower cap is kept because it costs nothing seen: no run held more
  than 32 names.
- **The native library** with the prototype: 46 KB more on arm64 (1.95 of 2.10 MB allowed), 35 on armv7, 57 on x86_64
  (2.19 of 2.36 MB).

## Checks

- **The engine's tests** run with the prototype and without it, and without it the engine is the one shipped
  (`scripts/check.sh rust`).
- **No byte of the prototype in a release:** its build refuses a release variant, each library is checked against its
  features, and `verifyApkRelease` fails a release APK that names it.
- **The runs again, with this record's gate and cap,** on Android 10 on GitHub's emulators
  (`.github/workflows/standins-spike.yml`), judged by `lab/android10-dns/b_check.py`:
  - time to first byte: under 5 ms more at a known name; at a new one, one lookup of the app's way;
  - breakage: each of the project's fixtures as under A, and the gate's own case, an app's own lookup followed at once
    by a fetch by name;
  - restart, stale stand-ins, the tool reconnecting and the names in plain, as before;  - memory: the release build
    measured in the same job plus a full map, within 36 MB, once as the emulator's image is and once with its kernel's
    huge pages off; the second judges the cap, and both say the live allocation; CPU: no rise of 5 % or more that a
    rank test confirms;
  - strict Private DNS with its provider at a public address, under A and under B, also over a connection made after a
    clear.
- **On the A40** (Android 11), `auto` and `forced-all`: `lab/android10-dns/A40.md`.

## What stays open

1. One more run on GitHub: the image's own apps (Google's services, YouTube, Maps, the Google app with its own lookups
   beside B's), which the run of 2026-12-22 skipped by a fault of its script; strict Private DNS over a connection
   made after a clear, which it did not reach; and the times again, since the encrypted resolver's transport has
   changed.
2. What only the A40 can tell: which real, current apps break; how many names a phone's day holds, and how often two
   of one address meet on one socket; whether UID 1051 asks anything on Android 11; the memory and the CPU on a phone.
3. Chrome past its first screen, whose terms are the maintainer's to accept: ordinary sites, Local Network Access, a
   call in the browser.
4. IPv6-only names, never met in a run.

## Consequences

If accepted: on Android 10, routing, blocking and names become exact for each app, as on newer phones, but for the
limits above. Direct apps' connections then depend on Datapavan's map while any app is routed, which they do not
today. The network part carries more code in its most delicate paths, on every phone, for a gate that opens on few.

If not: A stays, with the costs ADR 0058 names, and the prototype is removed.
