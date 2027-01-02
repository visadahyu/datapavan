# 0042. DNS of apps that go directly: Oblivious DoH, several jurisdictions

- Status: Accepted (by the maintainer on 2026-11-12), with open questions
- Date: 2026-11-12
- Amended: 2026-12-26, decision 5, "Only Oblivious DoH", as built, by the maintainer's three answers of 2026-12-25

## Context

Apps that Advanced sends through the user's tool have their names resolved by the tool
([ADR 0038](0038-dns-of-chained-apps.md)). Every other app goes directly. For those, the network part's resolver
answers inside the tunnel and asks upstream. Asked as plain DNS from a protected socket to the network's resolver
([VPN.md](../VPN.md), DESIGN.md §13.2, W3), the network sees every name a direct app looks up, unless the user set
Private DNS. W8 adds a DoH or DoT resolver of the user's choice and a strict setting that never falls back to the
network.

Encrypting the questions to one resolver hides them from the network, but hands all of them, with the user's
address, to that resolver's operator. Oblivious DoH (ODoH, RFC 9230) splits the two:
- **A relay** sees the user's address but not the question.
- **A target** sees the question but not the address.

In filtered networks, though, DoH and its relays are often blocked, and a resolver that cannot be reached
leaves every direct app without names.

## Decision

1. **ODoH is the default** upstream for the names of apps that go directly (built in W8, part 1). No single
   server sees both who asks and what.
2. **Several jurisdictions.** Relays and targets are chosen from more than one operator and jurisdiction, and the
   user can see and change them.
3. **The network's resolver is a fallback only,** outside the strict setting. Advanced uses it only when no
   encrypted path answers, and says so on the network screen while it does. With the strict setting, it is never
   used.
4. **The user's own choice stays.** A DoH or DoT resolver of the user's choice, and the strict setting, stay beside
   ODoH ("How it is built", points 6 and 7).
5. **"Only Oblivious DoH", a switch, off by default** (the maintainer, 2026-12-24; its plan's three questions answered on
   2026-12-25, «بله، هر سه», "yes, all three"; built for 0.3.0 on 2026-12-26). As built until then, a lookup that no ODoH
   pair answers goes on to ways whose operator sees both the address and the name ("How it is built", point 6), so that names
   keep working where relays are blocked. With the switch on, a name goes by a pair, directly or through the user's tool, or
   gets no answer. The strict setting is less than this: it leaves out the network's resolver alone. What was decided:
   - **The names of the tool's and of WireGuard configurations' servers are no exception.** By another way one operator would
     learn which address uses which server, which is what a person at risk turns this on to hide. It costs a tool or a tunnel
     that knows its server only by name its connection where the relays are blocked, until the user's pause, and again on each
     such network: the screen says so, a configuration's row says that its server's name has no answer, and offers the pause.
   - **On Android 10 with an app in a tunnel every lookup goes by ODoH** ([ADR
     0058](0058-lookups-android-names-no-app-for.md), decision 3, amended).
   - **The way back is a pause of one hour,** by a clock that runs on while the phone sleeps, its end shown as a time, in the
     app and outside it.

   "Only Oblivious DoH" under "How it is built" says how.

## Open questions

- **Which relays and targets.** Answered by W8's part 1: the datasets and the defaults below, with sh2o out. A
  relay of the project's own, paired only with other operators' targets, adds a jurisdiction; running both halves
  would be collusion by design. The maintainer chose a relay of the project's own on 2026-11-21:
  [ADR 0055](0055-an-odoh-relay-of-the-projects-own.md) (proposed).
- **Fallbacks in filtered networks.** How names keep working where DoH and ODoH are blocked, without falling back
  silently to a resolver the censor controls: the ladder, its holds and strict below. Still open at the frontier,
  and left for later with reasons: DNS over QUIC and DoH3 (no hook for the socket or the resolver in Android's
  HttpEngine), SNI left out and a ClientHello split on retry, per endpoint (no dataset field for them yet), and
  ODoH's reachability in filtered networks, never measured.
- **The cost.** ODoH adds a hop to each uncached name. Its latency is measured against Advanced's speed budget in
  ADR 0039.

## How it is built (W8, part 1)

Decided before the build in its brief and audited once (strategy repository, `research/2026-11-w8/`), revisable by
the maintainer; built on `watch-w8a` on 2026-11-20. Each point as built:

1. **TLS is the platform's, not the engine's.** DoH, ODoH's HTTP and DoT run in Kotlin in `:network`
   (`dns/Exchanger.kt`, `dns/DotClient.kt`) on Android's own TLS (Conscrypt, BoringSSL), whose ClientHello is every
   Android app's: OkHttp 5.5.1, pinned, with HTTP/2; no `User-Agent`, no `Accept-Encoding` (compression would undo
   the padding), no cookies, no cache, no redirects; its `Dns` answers only with the data pack's addresses, so no
   server's name is ever looked up; certificates checked against Android's own roots only (`AndroidCAStore`'s
   `system:` aliases, never a user's or an administrator's, `dns/SystemTrust.kt`), plus each endpoint's pins where
   the dataset gives them; DoT checks the server's name in the handshake; one client, connection pool and TLS
   session cache per network beneath, idle connections closed after 60 s and opened again on demand; Conscrypt sends
   no early data. Every socket is protected from the tunnel and bound to the network beneath, or goes through the
   user's tool (`dns/ToolSocket.kt`, SOCKS5 with its password, the destination by address). The engine hands each
   exchange over (`Platform::exchange`, which returns at once: every step of it, Android's roots, the TLS
   context and the client included, runs on the exchanger's own threads, and is built ahead when the service
   starts and the network changes) and awaits its reply (`Engine::exchanges`), so the packet loop never waits. Each
   exchange carries its own addresses and pins; a socket to the user's tool on the LAN is protected like any other. What the platform does not give, written as it stands: Conscrypt is a Mainline module
   from Android 10, but whether a given image keeps it updated is not verified (the Android 15 emulator image used
   here carries `com.google.android.conscrypt` 350820300, its factory version); the root store is updated apart from
   the system only from Android 14; ECH comes only from Android 17, for apps that target API 37; no source shows
   post-quantum key exchange by default.
   **Android's roots are read from the service's first moment on** (`Exchanger.readAhead`, since 2026-12-26), once and beside
   the tunnel's set-up, which does not wait for them. Until then the reading began once the tunnel was up, and a start's first
   connection waited for all of it: 2.2 and 2.5 s on two slow runners, 0.6 s on another (CI runs 51849376754 and 51850032905).
   Nothing of the app's own is read, so it goes before a wipe left unfinished is done, and under ADR 0047's profile too. With the
   tests' double a start's names all go by ODoH where the roots are there within 3 s of the first name and a key's fetch takes
   0.4 s, or within 2.3 s where it takes a whole second. Where they come later the first fetch is given up at its 3.5 s before it
   can end, and the names until then go to the target's own DoH. The engine is told once the roots are there, where one waited
   3 s for them, and the next name has the key fetched at once, not 15 s later. The direct pairs'
   3.4 s (point 5) still run from the first pair asked: begun only once the roots are there, they brought no name more to ODoH in
   the same trial, and on a network that drops the relays up to five of a start's names to the network's resolver.
2. **The engine keeps** the DNS parsing (its own: `hygiene.rs`, `dns.rs`), the caches (`dnscache.rs`, with RFC
   8767's stale answers), the policy (`ladder.rs`, `engine/resolver.rs`) and ODoH: its framing
   (`odoh.rs`) and its HPKE (`hpke.rs`, RFC 9180 base mode, the one suite) are the engine's own code, over crates the
   library already carries for WireGuard and QUIC: `x25519-dalek` 2, RustCrypto's `hkdf` and `aes-gcm`. The size
   gate is 2,097,152 bytes per ABI; the measures, inside `core`, stripped, are under "The fix round" below. **x86_64,
   the emulators' ABI, stays over it; arm64 and armv7, the phones' ABIs, are within it with 270 and 550 KB to
   spare.** The gate is the maintainer's to keep or to except for x86_64.
3. **Data, signed, in the pack:** `data/odoh` (relays, targets with their bootstrap keys, the default pairs) and
   `data/dns-presets` (the user's choices, each with its card), CC0, every value with its source. `data/resolvers`
   stays a detection list. Either changes without a release; closed services are left out.
4. **ODoH pairs** (`catalogue.rs`): refused on a shared operator, person, jurisdiction, or hosting or CDN network,
   read from the fields; an entry whose person, jurisdictions or hosting the dataset does not know never pairs.
   Defaults, verified again on 2026-11-20: Numa's relay (DE, RO; AS24940) to Cloudflare's target (US, CR; AS13335),
   then crypto.sx's relay on Fastly (FR, US; AS54113) to dnscry.pt's fra01 (DE; AS44486). sh2o is out while its
   operator is unknown. The second pair is asked 400 ms after the first, unless the first failed sooner: above
   the first pair's warm p95 on the internet (171 ms, ADR 0039) and its first query on a cold connection (about
   250 to 300 ms), so the second is asked only when the first is slower than a new connection would be; each
   attempt is sealed afresh. Only unfiltered targets pair. The user sees the pairs on the network screen
   and changes them among those the rule allows.
5. **Target keys** (`targetkeys.rs`; amended on 2026-12-23, by the maintainer's word). A target makes a new key about every
   day: on 2026-12-23 all six targets' keys differed from the pack's of 2026-12-09, `doh-server` makes one at each start
   and every 24 hours and keeps no old one, and Cloudflare's changes at 00:00 UTC. So the pack's copy is no key to ask
   with: a pair has one once its target's was fetched in this run, from `/.well-known/odohconfigs` at the target's own
   addresses (review S-M1).
   - **While no pair has a key that works, the first pair's key is fetched now, and names wait for it,** 2 s at most from
     the fetch's begin: at a start, on a new engine with none, and at a key's change with no pair left. A pair whose wait
     ends without a key is not asked for that name; that another pair's key came in first does not end the wait, since it
     says nothing of the way to that pair's relay. The second pair's key is fetched too where the first pair does not
     answer within the hedge's 400 ms from when it is asked, or has no key after 1.5 s.
   - **The direct pairs have 3.4 s together,** from when a lookup asks the first of them, their waits for a key included:
     then the next step of point 6's order is asked beside them, through the tool first while it is on. It is the time in
     which two silent pairs failed before any waited for a key. As first built, the wait came on top of it: on a network
     that let the fetches through and dropped the relays, a start's first names ran out of their 4.5 s and, outside strict,
     went to the network's resolver (the review of 2026-12-23, with the tests' double; never released).
   - **Where the tool says nothing either, some names still go in plain,** outside strict: what is asked beside the pairs keeps
     its own time, and the lookup's ends first. So it is where the network drops the relays and the tool is on without a
     connection, as at a start or after a change of network. With the tests' double, two lookups of another app, one after the
     other over nine seconds, went to the network's resolver, and the third by the first target's DoH, 12.5 s after the first
     began; in strict the two failed. 0.2.1 does the same. It stays open.
   - **The tool's own lookup is never asked through the tool** (2026-12-24): it may be of the server that the tool is to connect
     to, which it cannot carry. It goes on from the pairs to the target's own DoH after their 3.4 s, in strict too. Until then
     that name was among those that went in plain. **On Android 10,** which names no app for a lookup, the engine knows the
     tool's own only by a name that the tool connected to before in this run. That one waits for no pair through the tool,
     but can still go in plain, outside strict, after three seconds with no answer; any other lookup waits for those pairs
     for two seconds at most (ADR 0058, decision 4).
   - **While another pair carries the names, the fetch waits** a random 2 to 10 minutes, and by a 401 is made at most once
     in 4 hours, also where the pair was asked beside a slow one: what it shows the target, the phone's address, then comes
     apart in time from the name that it refused (review S-C2). The next lookup after that time has it made, and does not
     wait for it: no timer runs, and with no name asked nothing is fetched. Where the first pair takes longer than the
     hedge, that lookup asks the second one moments later. The second target's key at a start waits in the same way.
   - **Through the user's tool while it is on; directly where the tool brings no key,** at once where it refuses, beside it
     after a second where it is silent. A remembered tool carries nothing until a search confirms it, up to two minutes
     after a start. The target then sees the phone's address and no name; without a key the names would go to an operator
     that sees both. A chained app's question has the key fetched through the tool alone, 15 s after one that failed at the
     earliest, and no direct app's name waits for such a fetch.
   - **A 401 takes the key it met, and no other:** the name is asked once more, with the key that has come in since or comes
     now. A 400 to a key older than 10 minutes counts the same: targets of odoh-server-go answer it to a key they no longer
     hold. A key refused within 10 minutes counts as a failed fetch, and a failed fetch is made again after 15 s, 1, 5, 10,
     20 and 40 minutes, then each hour, by the next name that needs it; at once on another network, after a portal's
     sign-in, when a proxy's way opens or the tool changes. So a target that refuses every key has it fetched no more often
     than that, and one that refuses each after its 10 minutes, with no other pair left, once in that time.
   - These times, from the 2 s to the hour, run on while the phone sleeps (ADR 0044's three clocks): a key fetched in the
     evening is an old one in the morning.
   - The keys stay in memory and go to the engine that takes over, by the target's host. Nothing is kept on the phone's
     storage, where a key would tell when the network part last ran, and none comes from a server of the project's, which
     would see phones (ADR 0016).
   - **Measured on 2026-12-23,** from the development computer: a cold fetch of a key took 0.17 to 0.48 s, four times each
     from the targets of the two default pairs.
   - **What stays, an accepted limit:** where no tool brings it, the target of the first pair sees the phone's address at
     each start, and names from the relay moments later: with few people behind that relay it can guess that they belong
     together. And no fetch gives assurance that every user holds the same key. A key feed that every user holds alike,
     accepted when two paths agree, is frontier work (the IETF's consistency drafts expired in 2024).

   Until 2026-12-23 a start asked with the pack's keys. Where both were old, both pairs met a 401 and were held until the
   first of two fetches, each 2 to 10 minutes later, or for 6 hours where the fetch failed or a key changed again within 4
   hours, and every name went to the first target's own DoH, which sees address and names. Presets of other operators were
   first asked for an `odohconfig` parameter in the target's HTTPS record, which no target publishes and RFC 9230 does not
   define; that is gone.
6. **The order, by privacy** (`ladder.rs`; with "Only Oblivious DoH" it ends with the pairs, below): the user's own resolver, a rung of its own; ODoH, first or next after
   the user's resolver failed (review R-M1); then, while the user's tool is on, ODoH through the tool; then DoH to
   the targets' own operators; then the presets that filter nothing; the network's resolver last, never in strict.
   With "only this resolver" the user's resolver is the only step and the network's resolver is never asked for a
   name of the internet either. The engine learns only within a rung (the step that answered last is tried first there)
   and climbs back as soon as a higher step answers again. Holds: 5 s after a timeout, a refusal or an error,
   doubling to 60 s; 360 s after a reset once the TLS hello was out or a certificate that does not check; a missing key holds
   nothing (point 5). **Since 2026-12-25 a name's silence, or an error for an answer, holds nothing by itself:** once a name
   has had no answer by a step for a second, and at once by a step on trial, the engine asks the root's name servers (`.` NS)
   there, one question at a time for each step. The step is held only where both go without an answer, or get an error for
   one: the name to the end of its exchange, the question for 1.5 s, and nothing else was answered there meanwhile. Any
   answer, a late one too, frees it. A pair that another outran is held for no silence, as before. In the exchanger the
   question waits for no turn behind the names. A refused or reset connection and a wrong certificate hold at once, the
   name's or the question's. Until then one name that no server answers, a dead tracker's or one that a web page
   holds, had every app's names go on to the ways below, and outside strict at times to the network's resolver; the name
   itself still does. **What stays open:** where both targets' resolvers answer that question but no name within 3 s, nothing
   is held and no name comes to the presets: outside strict every name goes to the network's resolver, in strict none is
   answered, until they recover. Before, a preset took over after a few names. Accepted for 0.2.2, since it takes both at
   once. The question is the same on every phone and says nothing of the user; a target learns by it that
   someone behind the relay runs Datapavan, and a resolver asked directly sees the phone's address with it, as with a name.
   It goes to no way that a name has not just been asked by. Behind a captive portal, a reset or a certificate that does not check
   holds as a refusal does, and so, since 2026-12-24, through the tool, since the network beneath cannot reach into the
   tool's own connection and a tool that lost its server closes what it took; the holds go when the network becomes validated after a portal or for the
   first time (until 2026-12-11, none while the network was not validated: "A network Android does not validate",
   below); all cleared, with everything learned and the answers kept, on a change
   of network, but kept when only strict, "only" or the choice changed (review R-m1). Nothing of it is stored or keyed
   by a network's name. Since 2026-12-23: a step whose hold has ended is on trial until it answers. Where a way below is
   known to answer (its rung has answered since any rung above it did), the steps on trial have one second together; then
   they are held again and the lookup goes to that way, over steps never asked, but stops first at a pair, directly or
   through the tool, that has no hold. Where none is known to answer, but a second
   rung has failed on this network too, it goes in the same way to the first step that has not failed there: it is then the
   network that stops them, not one relay, and the lookup that waited them out failed after nine seconds without coming to
   the presets (Android 14, CI run 51393811789). With one rung failed alone it waits, since what is below sees more. A late
   answer frees them. A step the
   lookup's deadline cuts off, or that a tool's path outran (ADR 0058), is held once it fails. A failure while a hold runs
   neither shortens nor doubles it, but a reset, which holds longer, replaces it. Until then a lookup waited out each
   step whose hold had ended: up to 11.5 s, measured on Android 10 with ODoH and the targets' own DoH dropped, though a
   preset had answered the lookup before. Also since 2026-12-23, ODoH through the tool goes through the tool for an app
   that goes directly: until then that step asked the relay directly, a second time, and the names went on to the targets'
   own operators. Where the tool has gone meanwhile the step fails; a tool that a search confirms, or another one, has its
   pairs asked again at once, whatever held them before. On a network that lets only a preset through, a start's lookups
   five seconds apart come to it with the third, 13 s after the first (the tests' double, packets dropped for 3 s,
   2026-12-23), and one that finds a failed fetch due again waits for that before, three seconds in all.
7. **Strict:** with no encrypted way answering, "server failure" at once, and the screen says why, since 2026-12-26 only where
   none is left that answers ("Only Oblivious DoH", point 5). Since 2026-12-25
   this holds for a lookup begun before strict was turned on, too. Local names
   (single labels, `home.arpa`, `ipv4only.arpa`, `resolver.arpa`, `localhost`, `local`, the zones of RFC 6303 and
   RFC 7793) go to the network's resolver in either setting, and the screen says so. A name under one of the
   network's search domains goes the encrypted way first, and to the network's resolver only when that way answers
   NXDOMAIN, in strict too; a search domain of one label or a public suffix is ignored (review S-C1, "The fix
   round"). The screen also says what strict cannot cover: Android's own connectivity checks, apps' own encrypted
   DNS, the apps left out of the tunnel, and the moments the network part restarts or is stopped without Always-on.
8. **Hygiene** (`hygiene.rs`): ID 0 (RFC 8484); every EDNS option the app sent dropped (client subnet and cookies
   among them); EDNS(0) padding to 128-byte blocks (RFC 8467), which asks the resolver to pad its answer (RFC 7830);
   the answer made the app's again (its ID and question, a bare OPT record or none, cut to a truncated answer past
   what it takes over UDP, so that it asks again over TCP); answers kept for their time to live and served stale
   for up to a day, with a time to live of 30 s, while a fresh one is asked (RFC 8767); no DNSSEC validation on
   the phone (the resolvers validate; a stub would need DNSKEY and DS chains for each name, more round trips through
   a relay, and a validator, a code class with a long 2026 record of proof bypasses); both address families towards
   the resolvers where the dataset gives them; ADR 0038's per-route caches kept.
9. **The two leaks closed.** Once the resolver is set, every port of the tunnel's DNS address but 53 is refused, TCP
   with a reset and UDP with an ICMP error, so Android's opportunistic DNS over TLS asks on port 53 (seen on the
   emulator: Private DNS on "automatic", the flow to port 853 refused, the names still by ODoH); DNS over TCP at port
   53 goes to the engine's own listener and the same ways (`connect_lookups`); a chained app's other record types go
   the encrypted ways through the tool, never to Quad9 in plain DNS (`lookups.rs`).
10. **W7's endpoint names** (configurations' servers known by name) go the encrypted way (`resolver::endpoint`), not to Android's resolver; outside strict
    the network's resolver answers when nothing else does, and the tunnel's state says plain; in strict nothing does.
11. **The screen** (`ui/DnsSection.kt`) says which way names go now (the relay's and target's operators and
    countries), by what failed when the user's resolver does not answer, the fallback while it lasts, and, if the user
    turns it on and Android lets Datapavan notify, a notification while it lasts (the network part has no tile until
    W9); when Android's strict Private DNS takes the names past the tunnel, that note alone; the choice, one row per
    service with its card in translated words and what happens if it fails; "only this resolver"; the network's own
    domains in use. Nothing of the names is kept or logged: the state names ways, never lookups.
12. **Speed:** ADR 0039's budget, measured on 2026-11-20 (below there).

Checks: the unit tests (the ladder, the pair rule, the hygiene, the catalogue against the shipped tables, the
resolver with a fake Kotlin side: ODoH, hedging, a 401's key, strict, local names, the fallback and its end, TCP,
the tool, endpoint names, the captive portal); HPKE against RFC 9180's A.1.1 vectors, both sides; ODoH against an
implementation of its own in Python, to the byte (`core/net/testdata/odoh/oracle.py`, since RFC 9230 has no
vectors), and against `odoh-rs` both ways; the engine through its tunnel (`core/net/tests/resolver.rs`); the transport on the JVM against the lab's
certificates (DoT, pins, a user's root refused, a certificate for another name refused, the tool's SOCKS5); three
new fuzz targets (`odoh`, `hygiene`, `catalogue`: 4.5, 12.2 and 3.8 million runs, no finding); 31 hand mutants
on the new rules, all killed (six by tests added for them); the DNS lab (`scripts/dnslab.sh`) and the emulator
check (`scripts/verify-dns.sh`), passed on the Android 15 emulator.

**Limits, as they stand:** Android sends its connectivity checks, and DNS of apps excluded from the tunnel, past
Advanced; apps that send DNS themselves (to 8.8.8.8, or their own DoH) are named, not redirected; while the network
part's process (`:network`) is killed or the tunnel is set up anew, Android may resolve outside the tunnel unless
Always-on with "Block connections without VPN" is set (Mullvad, 2024: its getaddrinfo path), which onboarding
recommends; an injected answer reaches whatever the network's resolver answers (local names, and the fallback outside
strict); the target key's fetch above; ODoH does not hide the connection that follows a lookup (its address, and its
server name without ECH); one person curates the public ODoH list and runs a relay and a target; Android's own
validation of the network could not be exercised in the lab (its resolver knows only the lab's names), so the emulator
check tells the engine "behind a captive portal" and "not validated" by debug commands, while "validated" reaches it by
Android's own path where the emulator reaches the internet, and "not validated" where it cannot (an emulator started
with `-dns-server`). No emulator here sits behind a real captive portal.

### The fix round (W8, part 1, 2026-11-20)

One review round (`research/2026-11-w8/review-w8a-security.md`, `review-w8a-screens.md` in the strategy repository)
and its fix brief, whose decisions the coordinator took under the session's grant. Each fix has a test that fails
when the fix is taken back, checked by taking each back by hand: 23 in the engine, 14 on the Kotlin side (two tests
were tightened after it), and the notification's permission on the emulator. What was decided, and why:

- **A network's search domains (S-C1).** DHCP's option 15 is the network's to set, so it cannot decide that a name of
  the internet is local: a hostile Wi-Fi with the domain `com` had every `*.com` name in plain DNS, strict included.
  Now only the special-use zones and single labels go to the network's resolver unasked. A name under a search domain
  goes the encrypted way first and to the network's resolver only on NXDOMAIN (a name the internet does not know is
  the network's own), in strict too, and that NXDOMAIN is never served from the cache. A search domain of one label is
  refused by the engine; one that is a public suffix by the network part's Kotlin side, from the ICANN section of the
  public suffix list in the signed pack (`data/public-suffix`, MPL-2.0, ADR 0015), and none at all without that list.
  The status and the screen show the domains in use; they go when the network changes, before the next one's arrive.
  **What the rule gets wrong:** a split-horizon name, one the internet knows with another answer than the network's (a
  company's intranet under its public domain), gets the internet's answer; the network then learns nothing, which is
  the side to err on. Asking the network first for names under its domain, as Android does, would hand every such name
  to a network that chose the domain; a list of domains the user confirms would serve split horizon, and is left for a
  later unit.
- **A 401 apart from the lookup (S-C2), and the targets' own addresses (S-M1).** Point 5 above, which since 2026-12-23
  fetches a key at once where no pair is left; as built then: the 401 holds that
  pair, the other carries the names; the fetch waits a random 2 to 10 minutes and runs once per target per network
  every 4 hours; records are asked only of operators that run no target in the pairs, through the tool when it is
  on; the direct fetch is the last way; an unchanged key keeps the pair held, so a target cannot tie a chosen query
  to the phone's address with a 401. The targets' address columns are read, and the test double refuses an
  address-less fetch.
- **The user's own resolver (R-M1, S-m3).** It is tested with one query (`example.com`) before it is saved, and the
  screen shows how long it took or what failed; a resolver that does not answer is not saved. When it fails later,
  the screen says so first ("Your resolver does not answer…"), and ODoH carries the names next, then the rest of the
  order. "Only this resolver" asks nothing else, the network's resolver included; the card says what happens if the
  resolver fails. A preset is saved without a test: it comes from the signed pack, and a failure on one network is
  the network's.
- **Words, not the dataset's English (R-M2).** A row is the operator and a translated service name (blocks harmful
  sites, unfiltered, standard), one row per service with its two protocols inside (n3); the card's logging,
  filtering and audit are enumerated columns of `presets.tsv`, each with its source, which the screen turns into
  translated sentences; countries come from `Locale`; the policy link is on the card (n1). The table keeps its
  sourced sentences for the record. The engine does not carry the presets' words.
- **The notification's permission (R-M3).** Turning "Notify me" on asks for Android's leave on Android 13 and later;
  refused, the switch stays off and the screen says why; the emulator check runs that case before it grants.
- **CI (R-M4).** The emulator check has a shard of its own, `dns`, with the lab started before the emulator, and
  `DNSLAB_REQUIRED=1`, which turns a skip, or a check that ends without its last line, into a failure. A debug command
  points the network part's exchanges with the network's resolver at the lab's resolver, so CI's emulators need no
  special start; the precheck after that fails rather than skips. The default path is tested on the JVM: DoH and ODoH
  over OkHttp against OkHttp's own test server with the lab's certificate, over HTTP/2 (the unit tests run OkHttp's
  JVM build of the same version): the request on the wire, a 401, a body over the limit, the pins.
- **The speed budget (R-M5).** `scripts/dns-latency.py` compares against ADR 0039's budget and exits non-zero on a
  breach or a failed default pair; RELEASE.md calls it; in the lab each way's p95 is held at most 250 ms above plain
  DNS's timed in the same step (ADR 0039's section on the speed budget says why).
- **The minors and nits.** A random ID towards the network's resolver (S-m1); the tool's socket protected when the
  tool is not on the loopback (S-m2); "unfiltered only" held in the engine, and a URL's path held to RFC 3986's
  unreserved characters, so no path adds a parameter to the relay's URL (S-m4, and the screen checks a URL as the
  engine reads it, n2); nothing of an exchange on the engine's thread (S-m5); one reply per network exchange, pins
  and addresses per exchange, both record ways asked, a stale answer renewed once at a time (the nits); "Notify me"
  does not reset the resolver, and strict or the choice keep the holds (R-m1); the texts on the connection log,
  the strict limits, "operators" for who runs the relays and targets, the hedge, the key's daily fetch (R-m2 to
  R-m4); the strict Private DNS note alone (R-m5); a selectable custom row, the refusal tied to its field and read
  out, left-to-right fields with a URL keyboard, Persian digits read as ASCII, relay and target in words, and a
  live region that reads the way's kind, not each hedge (R-m6); check steps that can fail (R-m7: at least one flow
  refused at port 853, the injected answer through the fallback asserted, Android's own validation reaching the
  engine where the emulator reaches the internet).
- **The size gate.** The brief asked first for HPKE over aws-lc-rs's primitives, one audited provider: measured, it
  brought aws-lc's X25519, HMAC and AES-GCM into a library that links only its ChaCha20-Poly1305 for WireGuard, and
  grew by 757,320 bytes on arm64, 494,580 on armv7 and 986,888 on x86_64. HPKE was therefore written over
  `x25519-dalek`, `hkdf` and `aes-gcm`, which the library already holds, held to RFC 9180's vectors both ways, the
  Python oracle, `odoh-rs` (now in tests only) and the fuzz target. Measured, stripped, against the gate of 2,097,152
  bytes (arm64 / armv7 / x86_64): before the round 1,836,584 / 1,557,176 / 2,136,152; with the own HPKE 1,817,416 /
  1,539,760 / 2,106,376; with the round's other fixes 1,821,304 / 1,542,192 / 2,109,944; with the presets' words and
  the bridge's texts moved to Kotlin, no cost in speed, 1,819,448 / 1,540,784 / 2,106,872. In Advanced's release APK,
  as `scripts/check.sh android` reads the gate, after the rebase on main: 1,817,800 / 1,539,280 / 2,105,352, x86_64
  8,200 bytes over the gate. Then, at the coordinator's second step: building the DNS path's crypto crates (aes-gcm,
  aes, ghash, polyval, hkdf, sha2 and their traits) with opt-level `z` left x86_64 unchanged and made arm64 864 bytes
  larger, and was taken back; building `ed25519-compact`, which checks a data pack's signature when the pack is read
  and never runs per packet, with its `opt_size` feature (its field arithmetic called rather than inlined; one
  function alone was 133 KB on x86_64) gave **1,695,200 / 1,256,752 / 1,933,072**, x86_64 164,080 bytes under the
  gate, with the gate unchanged. Its cost, on this computer: a signature's check 33 → about 44 µs, and the SHA-512
  over a signed pack about 3.5 times slower (3 MB: 4 → 14 ms; the bundled payload is 0.65 MB). Lookups do not touch
  it: the network part's CPU per lookup on the emulator stayed 19, 17 and 13 ms (ODoH, DoH, DoT, 60 lookups each,
  before and after), the lab's ODoH p50 and p95 10 and 51 ms before, 4 and 49 ms after, and ODoH's seal and open 55.6
  µs and 1.50 µs before, 55.6 to 56.9 µs and 1.50 µs after.

**Release gate for the maintainer:** each volunteer operator whose endpoint is a default (Numa, crypto.sx,
dnscry.pt) is asked before a release ships it; Cloudflare's ODoH page states no logging policy of its own.

### Android's proxy (2026-11-25)

Measurements 7.1 (the strategy repository's `research/2026-11-proxy-record/measurements-7.md`) found that the
resolver's DoH and ODoH exchanges went through a Wi-Fi network's proxy only when the network part's process had
started while that proxy was set. Android gives a process its proxy at its start, and OkHttp asked the process's
`ProxySelector`. The resolver now decides on purpose (`dns/NetworkProxy.kt`, `dns/ProxySocket.kt`); OkHttp itself is
told no proxy.

1. **Directly first, then the network beneath's own direct proxy, or the global one where the network has none.**
   The network's proxy is the one in its `LinkProperties`: a Wi-Fi network's, or a mobile network's APN proxy. Where
   the network has a direct proxy of its own, it is the only one, even when point 4 leaves it out. Where it has none,
   or only a PAC file, the second way is Android's global proxy, the whole phone's, where that is a direct one: a
   device owner's, or one set by `adb` or by an app granted `WRITE_SECURE_SETTINGS` (the maintainer's decision of
   2026-11-25).
   - **Directly first:** no proxy's operator learns when, how often or where the resolver asks while the network lets
     it go directly.
   - **The network's own proxy second:** a network that requires its proxy keeps the encrypted way, at the cost of one
     failed direct try in the first exchanges after each change.
   - **The global proxy, only on a network closed to the resolver** (`dns/NetworkProxy.kt`, `DirectReach`; the global
     proxy's review, M1). It is a third party, not the network, and through it that party would learn when, how often
     and which servers the resolver asks (the plan's audit, M4). So it is a way only once the direct exchanges with two
     servers, at different addresses, found no connection on that network, each failing at the connection itself:
     refused, unreachable, reset, or no TCP connection within the try's time. A TLS failure, a slow or failed HTTP
     answer and a server's own error come after a connection, and never count. A server counts by its exchange, not by
     an address: an address refused beside another that connects, as IPv6 on a network without it, or Happy Eyeballs'
     loser, says nothing, and nor does an exchange during which another connection was made. Any direct connection
     made, or any answer directly, DoT's included, opens the network again, and
     the global proxy is no way until it closes again. Until then an exchange goes directly alone, with the whole
     deadline; the one whose failure closed the network goes through the proxy with what is left. So its operator
     learns of the resolver only where the network lets nothing through directly. That is the managed phone whose
     device owner forces that proxy, and who already sees the phone's traffic; there the resolver keeps the encrypted
     way, rather than falling back to the network's resolver in plain DNS. One server's outage never reaches it.
2. **One deadline per exchange,** 3 s, the engine's own wait being 3.5 s. The first way gets at most 1.5 s of it. Any
   failure with no HTTP answer sends the same exchange the other way with what is left: a refused connection, a
   `CONNECT` refused (a 407 included, since Android's setting carries no credentials), a tunnel that stalls after
   its `200`, or a TLS failure.
3. **A way comes first only after it answered where the other gave nothing,** and then for ten minutes on that network;
   an answer of the default first way restores the order at once. A failure alone teaches nothing, since it may be
   the server's. The global proxy learns to come first only while the network is closed, and only for that closing: a
   direct connection made forgets it. Outcomes through the proxy are the proxy's.
4. **None for a PAC file,** the network's or the global one, told by its URL before its host and port, since Android
   reports a PAC as `localhost` and its handler's port. **None for a proxy on the loopback, on a link-local address or
   on one of the phone's own addresses,** the tunnel's included, for the global proxy as for the network's: such a
   proxy is usually a tool's or a filter's local port, and the tool's path is the engine's choice alone. A server the
   proxy's exclusion list names goes directly, by Android's rules for that list, `*` matching any run of characters;
   the global proxy brings its own list.
5. **By address:** a `CONNECT` to the address the data pack gave, carrying `Host` and nothing else. So no name is ever
   looked up, by the proxy either, the pins hold, and no `User-Agent` names the library. The proxy's connect and its
   answer get 1.2 s; a proxy name's two first addresses are kept, the next tried after one that cannot be reached.
6. **Tied to its network:** the proxy is read for the network of one generation and used only on it. It is read again
   on each change of that network's properties and on Android's proxy broadcast, which Android also sends for a change
   of the global proxy; the same proxy, its addresses in any order, keeps what it learned. The global proxy is read as
   "Now" reads it, once the tunnel is the network part's own default network: before that, Android's answer may be the
   network's own proxy and cannot be told from it, so the global one counts as none until then. With "Only Oblivious DoH" on
   a global proxy given by a name counts as none too (`named` in the dump), since its name is one of the internet; turning
   the switch reads the proxy again. A name, the global
   proxy's too, is resolved only through the network beneath, off the main thread, and a late answer is dropped. The
   phone's own addresses are every interface's: the networks', a hotspot's, USB tethering's, Wi-Fi Direct's and the
   tunnel's. An exchange in flight keeps the route it began with, so a proxy changed or removed meanwhile may still
   get that exchange's one `CONNECT` within its 3 s. When a way through the proxy opens where there was none (a
   network's own proxy set, the global one read on a closed network, or the network found closed while it is set),
   the engine's holds on the encrypted steps go, as on a change of network, so that a step that failed without the
   proxy is tried again at once. The debug dump's `dns-proxy` line says which proxy, `network` or `global`, why there
   is none where there is none, and which way comes first: `direct-first`, `proxy-first`, or `direct-only` for the
   global proxy while the network lets the resolver connect directly.
   - **Measured** on Android 15 alone (`dp-api35-ci`; the strategy repository's `measurements-7.md`, "After the
     resolver's global proxy"): the global proxy read inside the tunnel, read anew on a change with the VPN on, used
     on a network that lets only the proxy through (`scripts/measure-proxy-settings.sh`, pass 6), and left unasked on
     an open network with one server refused at the connection (pass 7). That `defaultProxy` inside the VPN gives the
     global proxy alone was measured on Android 15 and 17 (measurements 7.1). Android 10 to 14 and 16 are not
     measured.
7. **Limits:** DoT stays direct, since most proxies refuse a `CONNECT` to port 853 and DoT is not HTTP; a proxy that
   wants a password is refused, and the exchange goes directly.
8. **One settle for the resolver and the engine** (the proxy record's unit S2, 2026-11-27;
   [ADR 0052](0052-apps-built-in-proxies.md), decision 11). `settleResolverProxy`, which the resolver already followed,
   hands the engine the proxy it settled whenever that changed, and again at each start of the engine, whose setting
   starts empty; a new network and a lost one hand none at once, before any lookup. So the resolver and the engine never
   disagree on the network's proxy. Only the network's own proxy reaches the engine, never the global one, which gives
   it none with the reason `global` (`NetworkProxy.forEngine`), since Android already gives the global proxy to every
   app inside the VPN. On Android 17, a proxy on the local network stays for both ways whether or not the network part
   holds the local-network grant: measured with the grant revoked, the engine's and the resolver's connections to it
   both opened ([ADR 0034](0034-network-permissions.md), decision 5). The grant is advice in "Now" alone
   (`NetworkProxy.withoutGrant`, by ADR 0034's ranges and the network's own prefixes, read at each settle). The
   settle is one pure function, `NetworkProxy.settle`, and the hand-over a class, `BeneathHand`, each held by JVM
   tests (S2's review, m5). The proxy's
   addresses join the network's others, which the tunnel's addresses avoid. The resolver's own order, sockets and
   answers are unchanged; the user's switch "Send apps through this proxy" is the engine's alone. The exclusion list's
   twin in the engine reads it as `NetworkProxy.excluded` does, both held to one table, and both now trim only the code
   points up to U+0020 and fold only ASCII letters.

### A network Android does not validate (2026-12-11)

*Since 2026-12-23 a 401 holds nothing: a pair without its target's key is not asked, and point 5 says when the key is
fetched. What this section says of a 401's hold is as built until then; the sign-in now has a failed fetch made again.*

Until 2026-12-11 the ladder counted no failure while Android said the network beneath was not validated, taking that
for a captive portal. Android leaves a network unvalidated for other reasons too: one that blocks its connectivity check
but carries the internet, as a censor may, is never validated. Measured on 2026-12-11 (the strategy repository's
`research/2026-11-w9/b-prototype-results-2026-12-11.md`, "Found for A, not B"): on an emulator whose network Android
never validated (started with `-dns-server`), with the DNS lab's censor dropping ODoH (the relay and both targets), no
step was ever held, so every lookup waited out the dropped steps until its 4.5 s deadline and failed, never reaching
the presets that answered (0 of 9 tries); on an emulator whose network was validated, the same censor cost nothing (20
of 20, by the presets). The coordinator decided, and the maintainer held the signing of Advanced's first release for
it:

1. **Failures count on every network,** whatever Android says of it. Behind a captive portal
   (`NET_CAPABILITY_CAPTIVE_PORTAL`) a reset or a certificate that does not check holds a step as a refusal does,
   from 5 s doubling to 60 s, not 360 s, since a portal does that to every connection; a 401 holds as anywhere, since
   no portal can give one. The network part hands the engine both what Android says of a portal and whether it
   validated the network (`NET_CAPABILITY_VALIDATED`; `Engine.nativeDnsNetwork(portal, validated, domains)`,
   `Ladder::network`), and the debug dump says both (`dns-validated`, `dns-portal`).
2. **The holds go when the network becomes validated after a portal, or for the first time,** on Android's edge from
   not validated to validated, when Android said the network was behind a portal since it last validated it, or had
   not validated it since the last change of network; on no other change of what Android says. Behind a portal, the
   steps tried in the seconds before Android finds it, and while it lasts, may be held for what the portal did (360 s
   where it answers TLS with its own certificate before it is found), and once the user has signed in they would send
   names to lower rungs for up to minutes; a portal also comes back on a network Android had validated, when a session
   ends there. Validation lost and found again with no portal in between clears nothing: the network can make Android
   check it again (a stall of its traffic) and fail one check, which would free the steps a censor struck inside the
   censor's window. Three things stay:
   - **a 401's hold:** it is the target's own answer, inside TLS that Android's roots checked, which no portal can
     give, and the key's fetch ends it (point 5); cleared, the next lookup through the pair would only meet the 401
     again;
   - **what was learned within each rung:** only a real answer teaches it (TLS checked against Android's roots, ODoH
     sealed to the target), so a portal cannot, and it never puts one rung before another;
   - **the answers kept.**

   An attempt planned before the edge records nothing when it ends (`Ladder::epoch`): its failure may still be the
   portal's. A 401 it meets still holds its pair, since the key's refetch holds it apart from the lookup's record, and
   no portal can give a 401.
3. **A failure never cuts a running hold short** (the review's finding 3): a failure of an attempt already on its way
   when its step was held says nothing new, so a hold that would end later stays as it is, a 401's not cut to a
   timeout's, nor a reset's to a refusal's. Nor does it double the hold, since 2026-12-23 (point 6 above): lookups that
   failed together had each doubled it.

**The fix's review (2026-12-11).** As first written, point 1 counted no failure behind a portal. One independent
review (an engine and security reviewer, Opus) found no critical issue and one major one: the network can make Android
say it is behind a portal, by answering Android's plain-HTTP check, or on Android 11 and later with a capport API
(RFC 8910) that says captive, so a hostile network could have kept every failure from counting, for as long as it
liked, and brought back the 0 of 9 that this section fixes. With the holds now going at the sign-in (point 2), the
exemption was no longer needed: point 1 counts failures behind a portal too, and only shortens what a portal does to
every connection. Its two minor findings became point 2's "no portal in between" and point 3; its notes on this
section's words are taken in above.

**What it leaves:** a network that comes out of a portal without being validated keeps the holds until they end (at
most 60 s for what was held behind the portal, 360 s for what was held before it was found, 6 hours for a 401's, or a
change of network). The holds made before Android found a portal steer the lookups while it lasts. A portal Android does
not report as one holds the steps it breaks for their back-off, as any network that breaks them does. A network that
says it is behind a portal holds what it resets for a minute at most where any other would for six: it can make the
ways it resets be asked again every minute, at the cost of one quick failure each time, since a reset fails at once.

**Checked:** the ladder's unit tests (failures count on a network neither validated nor behind a portal, and behind
a portal, where a reset holds 5 s doubling to a minute and a 401 six hours; the holds but a 401's go on the edge to
validated after a portal, a portal on a network Android had validated included, and at the first validation of a
network or of a new ladder, and not when Android says the same again, when a portal comes or goes, or when validation is
lost and found again with no portal; a later failure never cuts a running hold short; what was learned and the way now
stay; the epoch), which killed every mutant of the rule made by hand: six of the first rule (the old rule, no clearing,
a 401's hold cleared too, no new epoch, what was learned cleared, a clearing on every "validated"), then thirteen of the
review's fixes (the brief reset behind a portal, the running-hold rule, every edge clearing, clearing only after a
portal, the flag of the next validation never set by a portal, never set back, never set by a change of network or for a
new ladder); the resolver's tests through the fake Kotlin side (a network not validated, and one behind a portal, hold
the ways that fail, and the sign-in frees them); and the emulator check, `scripts/verify-dns.sh`. Its step 7 sets the
portal itself: behind it, the resets held six ways and none was held 40 s after the fronts passed again; off it, still
not validated, six held; once validated after the portal, none. Its step 7b drops ODoH on a network not validated and
not behind a portal, in strict. Its control asks the same lookups with the ways started afresh before each, and none is
answered within its deadline, 4.5 s (Android's later tries may be, by what the first try's failures held: 10 to 21 s).
After it, the lookups after the first were answered by a preset within their deadline: on dp-api29 (Android 10) 5 of 6,
at 0.9 to 3.1 s, one at 6.4 s; on dp-api35-ci (Android 15) 6 of 6, at 0.8 to 3.8 s; both told by the debug commands,
on 2026-12-11 at the review's fixes. Before them, on the first rule, the same step answered 6 of 6 on dp-api29 started
with `-dns-server` (Android's own state) and on dp-api35-ci in each of two runs.

### "Only Oblivious DoH" (2026-12-26)

Built from a plan of 2026-12-25 and one audit of it; where the two differed, the audit decided.

**What it means.** While it is on, a name that Datapavan looks up, for an app or for itself, goes by a pair, directly or through
the user's tool, or gets no answer; only names of the network the phone is on go to that network. It is about what **Datapavan**
looks up. Who asks whom, with the switch on:

| Lookup or fetch | Asked | Who sees the address · the name |
|---|---|---|
| An app that goes directly; a lookup of no app with nothing routed | pairs, then pairs through the tool, else "server failure" | relay · target |
| An app through the tool: A, AAAA, the reverse of a stand-in | answered on the phone; the tool gets the name with the connection | the tool and its server: both, as the user chose |
| The same app's other questions | the pairs through the tool | the tool · target |
| An app through WireGuard, from Android 11 | its configuration's DNS server, in the tunnel | that provider: both, as the user chose |
| A lookup of no app while the tool or a tunnel carries some app, or of no owner at all beside a tunnel | pairs, pairs through the tool for a time, then beside them the tool's path, which has the same pairs alone; never the tunnel, never in plain | relay or tool · target |
| Any lookup on Android 10 once Android is no longer asked, with a tool (ADR 0066, decision 5) | through the tool, as a connection of the tool's apps; **the tool's own to the network's resolver**, since it is left out of the VPN | the tool and its server: both; the network: the tool's server. The screen says so in place of the switch's words |
| The tool's own on Android 10 from some time before that, once the tool is left out of the VPN | the network's resolver, by Android | the network: the tool's server. The screen says so in place of the words on the tool's names |
| The tool's own names; a configuration's server's | pairs; the tool's never through the tool | relay · target |
| The name of a provider that Android's Private DNS is set to, which Android looks up through the tunnel | pairs, as an app's | relay · target |
| A target's key | through the tool, else directly; no name in it | target · nobody. The accepted limit of point 5 stays: it could guess that names the relay brings moments later are the phone's, and the switch's own words say so |
| The engine's own question (`.` NS) | by a pair that a name has just been asked by or, while names are out under a provider, by the pair whose turn it is | relay · nothing to see |
| A local name; one under the network's domain that the internet does not know; the name of the network's own proxy | the network's resolver | the network: both |
| Android's global proxy, given by a name | not looked up: it counts as none while the switch is on ("Android's proxy", point 6). Given by an address it stays | nobody |
| A connection that a network's own proxy carries because the address was refused ([ADR 0052](0052-apps-built-in-proxies.md), decision 11) | the proxy, by the one name that the app's own lookup had for that address, never one with ECH | the network: the name. A connection with TLS or plain HTTP shows it that name itself; of one with neither, as for mail or SSH, it would not learn it otherwise. Nothing is looked up by Datapavan |
| The names of proxies of Android's setting, under Private DNS set to a provider | Android's resolver, by that provider | the provider: both, as for every app's names then |
| The test of a resolver that the user types (`example.com`) | that resolver | that resolver |

**Outside it,** and the screen names all but the last: Android's own check of the network and its sign-in page; apps left out; an
app that asks a DNS server of its own, encrypted or in plain, which Datapavan sees and does not stop; the moments in which the VPN
is set up again; Private DNS set to a provider, where the switch does nothing for apps' names and still holds for a
configuration's server's and for the provider's own; apps of another user or a work profile.

1. **One gate.** The list of ways holds the pairs alone (`DnsConfig::setup`), and a way below is asked only while the setting in
   force lets it, read as each exchange is handed over (`Resolver::allows`, in `attempt`), not as the lookup began, up to 4.5 s
   before. The engine's own question to a way below stops there too. What was handed over before runs to its end, 3.5 s at most:
   its answer reaches the app and is not kept (`keep`). Strict is a part of the switch, so the network's resolver has its gate of
   0.2.2. A resolver of the user's own and the switch exclude each other, and the last choice wins; where the engine is told
   both all the same, the switch wins.
2. **Lookups of no app** go through no tunnel: ADR 0058, decision 3, as amended. The tunnels' open flows of them end when the
   switch comes on, since they are in a table of their own, which nothing else of the switch reaches; and no packet of one opened
   a moment before goes on in the tunnel.
3. **Turned on,** it forgets the holds, what was learned, the answers kept and the waits of the keys' fetches, so that it does
   not seem broken for as long as they last. Turned off it forgets nothing. The same setting, handed again at each set-up of the
   tunnel, changes nothing.
4. **With nothing below the pairs,** two times are shorter: a reset holds a pair for 5 s, doubling up to 360 s, not 360 s at once;
   and a fetch that brought no key is made again within a minute. After a key that its target refused point 5's waits stay: a
   target that refuses every key on purpose has a name in hand each time, beside the address that the next fetch shows, six times
   an hour at the most; the shorter wait would have made it sixty.
5. **When names have no answer** is told truly, for strict too: only where a lookup ended without one and no way is left that
   answers (each held or on trial, without its target's key, or without an answer to the engine's own question). A dead name
   fails alone. Until then a page that asked one such name every few seconds had the screen say it of all names, and would have
   shown the button that loosens the switch. Where both targets' resolvers answer the engine's question and no name, it is told
   after names of three domains in a row; three domains of one page's own could still bring that about while no other app asks.
   It ends with any answer of a way that names may go by. A configuration's server's name counts as an app's does.
6. **The pause** (`Pause`): the ways below are asked after the pairs again, still encrypted and never the network's resolver, and
   nothing else changes: a lookup of no app still goes through no tunnel. It ends once a pair answers a name, directly or through
   the tool (not the engine's own question, which a target may answer and no name), on another network, by another setting, at
   the user's word, and after an hour at the latest: on the network that the switch is for, none of the others comes. Its end is
   a moment on `CLOCK_BOOTTIME`, read at the gate, with no timer. It is in memory alone and goes to the engine that takes over;
   a restart of the network part ends it. Under [ADR 0047](0047-profile-for-phones-that-may-be-searched.md)'s profile it ends when
   the screen turns off, since it would tell whoever takes the phone then what was tapped before; after a wipe it runs to its
   end, since one cut at that moment would be a sign of the wipe. Configurations that wait for their server's name ask again as
   it begins, not up to a minute later.
7. **The screen** says all of this from the engine's state, never from the setting (`dns/OnlyOdoh.kt`, one pure function over every
   state): in the names' section and above the apps in "Now", that names have no answer, with the button "Use other encrypted ways
   for one hour"; the pause, until when, and "End the pause". Behind a captive portal the button shows too: a network can make
   Android say so while it carries the internet. Under Private DNS set to a provider it is said too, and notified, in words of its
   own: Android looks the provider's name up through the tunnel ([ci-flakes.md](../ci-flakes.md), 2026-12-13 and 2026-12-15), and
   while that has no answer no app has a name. Until the review of 2026-12-26 nothing was said there, and nothing led back.
   Android asks for that name again only after a wait that doubles, up to ten minutes, and no change of the network beneath ends
   it; so once names may have a way again, by the pause, on another network, or as Android validates this one, Datapavan tells
   Android that the VPN works (`reportNetworkConnectivity`), and it looks at once, or does nothing where it holds so already.
   Where the relays answer again on the same network, hardly anyone but Android asks. **So the engine asks a relay itself** (the
   maintainer, 2026-12-27): while names are out under a provider, one pair its own question, at most once a minute for the phone, the
   first a minute after names went out; only with the screen on and on a network that is no captive portal, never under the profile or
   after a wipe. An answer frees the pair and has Android look; it is no name's answer, and ends no pause. Silence changes nothing. The
   pairs take turns, so that names are back within a minute or two of the relays, and up to four with a tool on. Android is told of an
   answer once a minute at most.
   **That a provider is set** is read from Android's own setting, `private_dns_mode` and `private_dns_specifier`, which Android 10 to 17 let
   every app read, with an observer while the tunnel runs (`PrivateDns.kt`, `PrivateDnsSetting.kt`; 2027-01-02). The networks' link
   properties said it until then. From Android 16 on a network that came up after the setting may never name the provider there, if the provider's name
   gets no answer, and Datapavan then said that names went its own way. The properties still say whether a server encrypts on "automatic", and a
   provider named by the VPN's own network counts also where the setting has none: up to Android 16 a late answer for the provider's name puts
   it back on that one network, for apps' lookups too. Where the setting cannot be read, they answer alone, the network's beneath among them.
   Without a network beneath, as in airplane mode, nothing is said: apps ask for names there too, and the relays are not why none
   has an answer.
8. **The notifications** name no setting, and there is none under the profile or after a wipe: one that names get no answer, after
   ten seconds of it, where the user wants it; one while a pause goes on, always, with a button that ends it, also from a locked
   phone, since that only tightens. The switch turns "Notify me" on, asks for Android's leave, and puts it back as it was when it
   goes off, unless the user set it meanwhile.
9. **In a debug build** the dump's `dns-only-odoh` says `on`, `off` or `paused` with the seconds left; `dns-only-odoh on|off` and
   `dns-pause on|off` set them.

**What it costs beyond the names:** where the relays drop everything, each lookup that finds both pairs' holds ended waits up to
2.9 s for them, again after 5, 10, 20, 40 and then 60 s; those between fail at once. Where both targets answer the engine's question
and no name, nothing is held, and each lookup waits 3.4 s for as long as it lasts.

**What carries it:** two relays, both volunteers'. Relays that a network cannot block by name, and one key proven the same for all
users, stay open (point 5, and "What stays open" under point 6).

**Checked** by the engine's tests: each asker (an app, one through the tool, the tool, Android's resolver, no owner) with nothing, a
tool, a tunnel and both, and nothing down, the relays reset or dropped, no key, or everything down, over UDP and TCP: no name but a
local one at anyone who sees the address too, and an end within 4.5 s; the switch turned on, and a pause ended, every 0.2 s of a
lookup of six kinds; and the rest of the points above. By JVM tests: the screens' words over every state, the setting, the proxy.
`scripts/verify-dns.sh`, step 5b, is its emulator check: green on Android 10, 12, 14 and 15 (run [52267447565](https://github.com/visadahyu/datapavan/actions/runs/52267447565), 2026-12-28).

## Consequences

- **VPN.md's default.** VPN.md's DNS row and DESIGN.md's W3 and W8 rows point here. The network's resolver is not
  the default for direct apps; it is decision 3's fallback.
- **ADR 0034's requirement narrows.** Upstream queries to the network's resolver through `DnsResolver` matter
  only for the fallback.
- **The engine needs HPKE for ODoH, and no TLS client:** the platform's TLS carries DoH, ODoH and DoT from the
  network part's Kotlin side (point 1). The engine's new parsers (ODoH's messages, the hygiene, the datasets) are
  fuzzed, and they, `odoh-rs` and `hpke`, which no one has paid to audit, fall within the outside review (ADR 0039).
