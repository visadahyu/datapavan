# 0065. A stand-in address for each lookup Android names no app for

- Status: Proposed (option B of ADR 0058's point 9; its acceptance is the maintainer's, after the runs that "What
  stays open" lists)
- Date: 2026-12-22
- Decided by: nobody yet. The maintainer chose on 2026-12-09 to have option A in 0.2.0 and B after it, in a record of
  its own («الف حالا، ب بعدا»). This draft was written with AI help, from the prototype's runs of 2026-12-11, 12 and
  22 and BH8's first unit ([record](../spikes/2026-12-bh8-stand-ins.md)), and corrected on 2026-12-23 after that unit's
  one review, whose findings the prototype now answers in its code and tests, and on 2026-12-27, when the prototype was
  brought onto the engine of 0.3.0. One run has measured it since the review ([52082536132](https://github.com/visadahyu/datapavan/actions/runs/52082536132), 2026-12-27; two of its
  seven jobs red), and **none since the lab was mended after that run**.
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
here and on 2026-12-22 on GitHub (runs 51026981333 and 51161379836), by `lab/android10-dns/b-run.sh`, all before the
review's repairs; **[test]** held by the engine's tests; **[code]** read from the code; **[source]** read in the named
project's source in the research of 2026-12-10; **[open]** not measured.

## Decision

1. **The gate is per lookup.** B answers a lookup when Android names no app for it (UID 1051, to the network part's
   own DNS address) and a tunnel or the tool carries some app. Nothing else is asked: not the Android version, and not
   who else looked something up. A lookup an app makes under its own UID keeps its app's way.

   The prototype's first gate turned B off for a minute at any app's own lookup. On Android 10 Chrome and the Google
   app make lookups of their own, so B answered none in either case with the image's apps [run]. Per lookup, a name
   fetched right after an app's own lookup gets its stand-in, directly, in a tunnel and through the tool [run].
   Once the network part no longer asks Android whose flows are, on an Android 10 that loses descriptors ([ADR
   0066](0066-android-10s-lost-descriptors.md)), no lookup is seen as Android's resolver's, so B answers none, by whatever
   way it goes [test]; a flow to a stand-in given before goes as any flow of no named app. A TCP connection among them keeps
   to the default tunnel on the local network too, and with "Only Oblivious DoH" its name is asked by the pairs and never in
   the tunnel, as its lookup would be (ADR 0058, decision 3) [test].
2. **The answer.** An A question gets a stand-in from ADR 0038's range, 198.18.0.0/15, to live 0 seconds; AAAA gets
   "no data" where the name's A question gets a stand-in, and its real answer else, so that a home server's name with a
   local IPv4 address keeps its public IPv6 one [test]; HTTPS and SVCB lose their address hints and keep the rest. **A
   stand-in's reverse lookup gets "no such name"** [test]: Android does not say who asks, and ADR 0038 tells an app no name
   but its own.
3. **Only where A's own way gave an address.** The real answer is fetched first, exactly as A would, so the lookup sends
   no name anywhere A's would not; the connection does (below, "Which servers see the names"). A failed lookup, a name
   that does not exist and a blocked name reach the app as they are. Giving the stand-in before any answer saves that
   fetch (44 to 53 ms directly, 70 to 82 through the tool, on new names alone [run]), but turns "no such name" into a
   refused connection, which apps read differently; it stays a lab variant.
4. **Always the real answer:** local names and the network's search domains; answers whose addresses are all local, so
   that printers and casting work; the tool's own server names (ADR 0058, decision 4); the connectivity checks of the
   systems and browsers and some time, STUN and TURN servers, by a short list in the code; and any name with a label
   `stun`, `stuns`, `turn` or `turns`, or a first label `time` or `ntp`, a number after it or not. That pattern is wider
   than its purpose: a tracker at `turn.tracker.example` keeps A's looser blocking.
5. **The connection goes by its app's route, and every check that reads an address runs again on the real one** before
   anything leaves: Android 17's local-network rule, tracker blocking's address ties, "local network directly", the
   network's own proxy. The route, and the hold on every app, are read again before each address is dialled [test].
   - A direct app's is dialled by name, resolved again on A's way: from the answer kept there, or asked again. IPv4
     addresses are tried first.
   - A tunnelled app's goes into its own tunnel, resolved by that tunnel's DNS server.
   - A chained app's goes to the tool with the name, as on Android 11 and later [test].
   - One to a stand-in the map does not hold is refused, so that the app looks the name up again; and so is one to a
     stand-in of another app's own (ADR 0038).
   - **No local address is dialled for a name** [test]: not the phone's loopback, not its network, over TCP or UDP. A
     stand-in is given only to a name with a public address, so a local one came since, or beside it: a site that points
     its name at the phone or the router, for a browser that believes it is still at the site. Only a tunnel's "local
     network directly" chooses one. What a tunnel's own DNS server answers goes into that tunnel, whatever it is.
   - **A name's other addresses are tried**, since the app holds one stand-in and cannot do it itself. Directly, the next
     is dialled 250 ms after the last, or at once when one fails (RFC 8305), at most eight, all within the 60 s that one
     address of a direct connection has [test]. In a tunnel, the app's own repeated SYN, a second after its first, goes to
     the next address, and a refusal goes there at once [test]. A UDP flow goes to the first alone: nothing tells the
     engine that it is silent.
6. **The map** is ADR 0038's, in memory only and never logged, in two rooms:
   - **The chain's** is as ADR 0038 has it since 0.2.2, with nothing of this record in it: a stand-in of its own for each
     chained app's name, told to that app alone, 16,384 names at most and a quarter of them one app's, the oldest giving way,
     so that a chained app's lookup always gets its stand-in, on every Android version [test].
   - **This record's** holds 2,048 names, which are no app's own, since the asker is not known: any app's connection to one is
     dialled by its name [test]. It lets none go within 2 minutes of its last use: a lookup that finds it full of younger names
     gets A's answer. One zone, a name's last two labels, holds at most 128 of them, since one app with a wildcard domain could
     else fill the room and put every app's new names back on A's answer. It takes sixteen such zones now, which an app that
     means to can find: it costs the others B's gains, never an answer [test].
   - A reverse lookup is no use of a name.
   - **Addresses come in an order drawn at random** for each run, and anew each time that half of the range is used up (ADR
     0038). None tells which name was looked up before which, nor where the next is, and one that an app kept from the run
     before meets "unknown" and not another name, but for a chance of the names held in 131,070 [test].
   - **An app that meets more than eight stand-ins the map never gave**, within ten minutes, is refused every stand-in for
     ten minutes (32 in the map's first two minutes, when apps still hold the last run's) [test]. One the map gave and let
     go counts for nothing, and neither does a flow Android names no app for, since it can be held against none.
7. **Android's Private DNS in strict mode keeps working** (found by BH8's first unit; the prototype broke it). Android
   10 looks its provider's own name up at the network part's DNS address and holds the answer for as long as the
   network lasts. Given a stand-in, its encrypted lookups went to one and were refused as those of a UID no package
   holds [test], which leaves the phone without any name, as before ADR 0058. So Android's own encrypted DNS over TCP
   to a stand-in (ports 853 and 443, by the UIDs of ADR 0058's decision 1) is dialled by name, directly: names then
   resolve by the provider, as under A [run]. The map keeps that one stand-in through every clear and past its cap
   [test], from Android's first connection to it on. A clear between Android's lookup and that connection, as the screen
   turning on at a new network, still takes it, and strict Private DNS is then refused for as long as the network lasts
   [code]. Android tells an app the provider's name (`LinkProperties.getPrivateDnsServerName`): given to the engine, it
   always gets its real address, and the pin goes (decision 9).
8. **The tool's server name** is learned from the tool's own connection to its stand-in, under the conditions A learns
   it by, so what may go in plain stays what A allows: that name alone, when nothing else answers. As under A, it is
   not learned while some app made a lookup of its own in the last minute, a browser for one. B could learn it then
   too, since a stand-in stands for one name; that would widen what goes in plain, so it is left to a later decision.
9. **Not in a release until four things are built:** the connection log and "Now" show the address a flow really went
   to, in place of the stand-in; two names of one address on one app socket are both carried directly (UDP); the
   lines of ADR 0058's decision 8 say what B does; and the engine is given the Private DNS provider's name (decision 7).
   Those lines have others in their place with "Only Oblivious DoH" since 2026-12-26, which say of Android 10 that every
   app's lookups go by Oblivious DoH. A tunnelled app's name would go to its tunnel's DNS server too, at the connection, as
   that app's own lookups do on Android 11 and later with the switch on: the words would say so, or the name would be asked by
   the pairs there, which is still to be decided.

## What each app gains and loses, on Android 10 while some app is routed

| | Gains | Loses |
|---|---|---|
| A tunnelled app | Its own tunnel's DNS server decides its addresses, also with several tunnels; tracker blocking by name, for TCP and UDP | A name with IPv6 addresses alone does not connect; up to one lookup in the tunnel at the first connection; where a name's first address is silent, a second or more before the next is tried, for each connection, and none for UDP |
| A chained app | The tool gets the name and resolves it where its traffic leaves, as on Android 11 | Nothing measured: B adds no time through the tool [run] |
| A direct app | Exact names for its flows, also behind shared addresses; tracker blocking by name before the connection | Its connections now depend on Datapavan's map, which ADR 0038 refused for direct apps; UDP to a name with IPv6 addresses alone does not connect; no IPv6 where a name has both; where a name's first address is silent, 250 ms before the next is tried, and none for UDP; at a new name, the name asked again at the connection: 14 to 44 ms more in the connection on the oblivious way, 2.5 to 7 on the presets, and 49.5 ms more over the whole fetch on the oblivious way in the last run; nothing measurable where the answer is kept [run] |
| Every app | A fake-TLS proxy can be inferred as on Android 11, once the real address is given to that check too (decision 9) | Its names resolve to 198.18.0.0/15, which any app can read as "a tool that uses stand-ins runs here"; any app can have Datapavan read a stand-in back, slowly (below, "What an app can still learn"); `ping` by name is refused; an app that hands an address to another device or compares it with its own list gets a stand-in |
| Every browser and WebView | Nothing | Its guard of the local network, at every page reached at a stand-in (below) |
| The circumvention tool | Reconnects wherever it does under A [run] | Nothing new |

**Which servers see the names.** The lookup's fetch goes A's way, so with a tunnel its provider still learns the direct
apps' names, and a name that only the tool's far end or a second tunnel's server knows still fails, as its fetch does. ADR
0058's Costs expected B to end that; with the fetch it does not. **At the connection B sends the name further than A does:**
a tunnelled app's to its own tunnel's DNS server, which with several tunnels is a second provider beside the default's, and a
chained app's to the tool and its far end, which under A get an address alone. That is B's purpose, and what Android 11 and
later have today; but it is a name to one more party. Two ways to spare the fetch later, neither taken here: a stand-in also
for a name that A's way says does not exist, which gives direct apps a refused connection instead of "no such name"; or the
names' zones given with the tunnel, from its configuration.

**What a browser loses, in both directions [open].** The draft of Local Network Access
([WICG](https://wicg.github.io/local-network-access/), read on 2026-12-23), which Chrome ships, puts 198.18.0.0/15 with
the device's own loopback addresses.
- **A page reached at a stand-in counts as on the device itself,** so that the browser's guard of the local network does not
  stand before its requests, in every browser and WebView. That is the worse one. Decision 5 closes one half: Datapavan does
  not follow the site's own name to a local address. The other half is the browser's own and stays.
- **A page reached at a real address,** from Chrome's own lookup, that loads a part from a name answered with a stand-in
  makes such a request where there is none, which Chrome asks the user about or blocks.

How often Chrome uses Android's resolver is not known.
**This is a condition of this record's acceptance:** measured in a current Chrome and a WebView, and then either
taken as a cost by the maintainer or answered, as by a range that browsers count as public.

**What an app can still learn.** The map cannot know who asked for a name of this record's room, so its stand-ins are open to
any app, and one that comes upon them can find a name out. With addresses at random and decision 6's limit that is a blind
search: with 300 names held, one address in some 440 is a name's, and at nine tries in ten minutes an app meets one in about
eight hours; with the room full, one in 64, less than one an hour (arithmetic, not a run). It learns that some app on the
phone looked the name up, not which, and cannot choose the name. Under A it learns nothing of this kind, nor of the names in
the chain's room, each of which is one app's own (ADR 0038).

## What a searcher finds in memory

- **The phone unlocked, and every screen of Datapavan's:** nothing of the map. No screen, log or release dump shows
  it.
- **The memory of the running network part,** read by an extraction that can (DESIGN §8.2, A4 (c)): up to 2,048 names
  that any app looked up through Android's resolver, the last ones used, each with the moment of its last use. Under A
  the same memory holds much of it: the names given to up to 8,192 addresses, kept from an hour to a day. B adds the
  names' order and times, and names that were looked up and never connected to.
  Beside the map, each tunnel keeps the answers to the names of its apps' connections to stand-ins, for their time to live, as
  it keeps those of tunnelled apps' own lookups on Android 11 and later.
- **Under the profile** (ADR 0047) the map and each tunnel's answers are cleared at each screen-off and screen-on, but for
  the names of flows still open and for the name of the Private DNS provider, which Android's own settings show. A clear
  frees the names' memory and does not overwrite it [code].
- **In another app's files or logs:** an address of 198.18.0.0/15 and no name. While the same run of the network part goes on
  and the map still holds it, any app that connects to the address has Datapavan reach the name it stood for (above); after
  that, nothing reads it back. Addresses come in an order of each run, so they do not tell which name was looked up first.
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

RethinkDNS is the only tool of the field's that does this on Android 10. This record asks for no name that A does not,
keeps the map off the disk, and leaves alone every phone and app that does not need it. It is behind both in one thing,
IPv6-only names, and behind sing-box in another: it does not read the name a connection itself sends to route an app
under strict Private DNS, where every lookup is encrypted past Datapavan, so there A stays.

## What was measured

On Android 10 emulators [run]; the [record](../spikes/2026-12-bh8-stand-ins.md) has the method, every number and what
the runs' own scripts had wrong.

**All of it was measured before the review's repairs of 2026-12-23**, which change the lookup's answers, the map, the
dial and the checker itself. The status rests on the last run; the first one's numbers stand beside it where they
differ.

| Question | 2026-12-11 and 12, here | 2026-12-22, the last run on GitHub (51161379836), with this record's gate, cap and Private DNS rule | The first there (51026981333), where it differs |
|---|---|---|---|
| The whole fetch of a name used before, against A | +0 to +1 ms at the median, five ways | +1 ms on four ways, 2 less on the fifth | +0 to +1 on four, 9 less on the fifth |
| Of a new name on the oblivious way: the whole fetch; the connection alone | not kept; +44 ms | +49.5 ms; +43 ms | +3.5; +14 |
| The same on the presets, the oblivious way censored | not kept; +7 ms | +0 ms; +2.5 ms | +15.5; +6.5 |
| A handover, a change of addresses, the process killed, ADR 0047's clear | No failed try, under A or B | The jobs' criteria met | No failed try |
| The tunnel stopped: the longest time without an answer | No try went to a stand-in after it | B 3.2 s, A 1.1 s | B 2.1 s, after one try that went to a stand-in |
| Names in plain | The tool's own alone, where A sends it | The same | |
| A full map of 4,096 names | +1.2 to 1.6 MB | +1.34 MB; with the release alone 28.5 of 36 MB | +1.2; 28.4 |
| CPU, connections | 22 ticks against 21, 100 fetches | 205.5 against 192.5, +6.8 % (p 0.12), A's own rounds from 166 to 246 | 262 against 263 |
| CPU, downloads | not run | 1,430 against 1,415, +1.1 % (p 0.46) | 1,953 against 1,985 |
| Strict Private DNS, its provider at a public address | Not run | Names resolve by the provider, over connections to its stand-in | |

- **"No flow met a stand-in the map had lost" is not shown.** The runs' counter did not count one that the route refused, and
  was read before the tries that could meet it (the review's M3). For the first run on GitHub the tries themselves say it, of
  the one app that made them; of the last run only the counter was kept.
- **"Through the tool" was "answered while routed to the tool":** nothing in the runs would have shown a chained app's
  connection that the engine dialled directly. The engine's tests hold that it does not; the checker now asks the tool's own
  log, and for a name whose server only the tool knows.
- **At a new name on the presets, B's numbers hold more than its own cost** (+15.5, +0, and +25.5 ms in run 52082536132): its
  tries ran as Android started the app that makes them, and A's after that. The lab begins both alike since 2026-12-27; what B
  adds there in the engine is one lookup and no wait [test], and the next run says how long that is.
- **No rise of the CPU was shown,** which is not that there is none: these runners show nothing under about 15 %.
- **The memory's budget** is judged with the kernel's huge pages off. Android 10's emulator image has them on, and
  there the release alone, with nothing of B, reads 37.3 MB for the same live memory.
- **The cap** of the chain's names in these runs, 4,096, is not the one that ships. It was lowered on 2026-12-11 because 16,384
  names passed the budget on that image; by its live size, 4 to 5 MB, the old map would fit without huge pages, and no run held
  more than 32 names. 0.2.2 keeps 16,384 with a quarter of them an app's at most (ADR 0038, as amended on 2026-12-24). Both
  rooms then hold 18,432 names together: at the 290 to 349 bytes a name of the last run 5.1 to 6.1 MB, so 32 to 33 of 36 MB
  (arithmetic; the next run measures it, and says whether the cap or the budget is the one to move).
- **The native library** with the prototype, before the repairs: 46 KB more on arm64 (1.95 of 2.10 MB allowed), 35 on
  armv7, 57 on x86_64 (2.19 of 2.36 MB). With the repairs, on 0.3.0's engine (2026-12-27): 62,328 bytes more on arm64,
  2,103,760 in all, which is 6,608 over the 2,097,152 allowed. A release that turns this record on needs that room first.

## Checks

- **The engine's tests** run with the prototype and without it, and without it the engine is the one shipped
  (`scripts/check.sh rust`).
- **No byte of the prototype in a release:** its build refuses a release variant, each library is checked against its
  features, and `verifyApkRelease` fails a release APK that names it, or holds a name that only the engine's part has.
- **The runs again, with this record's gate and cap,** on Android 10 on GitHub's emulators
  (`.github/workflows/standins-spike.yml`), judged by `lab/android10-dns/b_check.py`:
  - time to first byte: under 5 ms more at a known name; at a new one, one lookup of the app's way; through the tool, each
    answered try in the tool's own log;
  - breakage: each of the project's fixtures answered under A and as under A; a name whose server only the tool knows,
    answered through it and nowhere else; the gate's own case, an app's own lookup followed at once by a fetch by name; and
    no lookup that met a full map;
  - restart: no flow to a stand-in the map had lost, counted to the end of the tries, and every name kept over a handover;
    stale stand-ins, the tool reconnecting and the names in plain, as before;
  - memory: the release build measured in the same job plus both rooms full, within 36 MB, once as the emulator's image is
    and once with its kernel's huge pages off; the second judges the cap, and both say the live allocation;
  - CPU: no rise of 5 % or more that a rank test confirms. On these runners a rise under about 15 % would not be seen;
  - strict Private DNS with its provider at a public address, under A and under B, also over a connection made after a
    clear.
- **On the A40** (Android 11), `auto` and `forced-all`: `lab/android10-dns/A40.md`.

## What stays open

1. The runs again on GitHub with the lab as mended after run 52082536132, the first with the repairs of 2026-12-23, the engine of 0.3.0 and the
   checker that sees what the review found it blind to.
2. What only the A40 can tell: which real, current apps break; how many names a phone's day holds, and how often two
   of one address meet on one socket; whether UID 1051 asks anything on Android 11; the memory and the CPU on a phone. No
   real app was shown to work yet: the image's YouTube and Maps are refused under A too.
3. Local Network Access in a current Chrome and a WebView, in both directions, which the acceptance waits for; and Chrome past
   its first screen, whose terms are the maintainer's to accept: ordinary sites, a call in the browser.
4. IPv6-only names, never met in a run.

The run of 2026-12-22 (51161379836) met every criterion as they were then: the image's own apps, strict Private DNS over a
connection made after a clear, and the times on the encrypted resolver's new transport
([record](../spikes/2026-12-bh8-stand-ins.md), "The last run").

## Consequences

If accepted: on Android 10, routing, blocking and names become exact for each app, as on newer phones, but for the
limits above. Direct apps' connections then depend on Datapavan's map while any app is routed, which they do not
today; every app can search that map slowly, and browsers lose their guard of the local network. The network part
carries more code in its most delicate paths, on every phone, for a gate that opens on few.

If not: A stays, with the costs ADR 0058 names, and the prototype is removed.
