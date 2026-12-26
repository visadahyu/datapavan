# 0058. Lookups Android names no app for

- Status: Accepted (by the maintainer on 2026-12-10, «Yes, accept both», after the frontier research of that day;
  its decision A accepted on 2026-12-09, «الف حالا، ب بعدا»; revised the same
  day after its audit, whose two critical findings change it; point 4's plain rung for the tool's own server names
  accepted by the maintainer the same evening, «بله، فقط نام ابزار»)
- Amended by the maintainer on 2026-12-25 («بله، هر سه», "yes, all three"), built on 2026-12-26: with "Only Oblivious DoH"
  ([ADR 0042](0042-dns-of-apps-that-go-directly.md), decision 5) decision 3 does not hold, and decisions 4 and 8 change
- Date: 2026-12-09
- Decided by: the maintainer, 2026-12-09, on the options of F.2's second matrix run: A for 0.2.0, B after it. This
  record was drafted with AI help.
- Builds on: ADRs [0035](0035-wireguard-upstream.md) (question 7), [0038](0038-dns-of-chained-apps.md),
  [0047](0047-profile-for-phones-that-may-be-searched.md) (decision 7), [0052](0052-apps-built-in-proxies.md) and
  [0053](0053-tracker-blocking.md).

## Context

The network part names each flow's app with `getConnectionOwnerUid()`, and routes, blocks and names a lookup by that
app. Android's resolver does not always let it:
- **On Android 10** it sends every app's lookups from sockets it owns: each lookup to the network part's DNS address
  is owned by UID 1051 (AID_DNS), never by the app that asked. Android 11 changed that (DnsResolver's
  `resolv_tag_socket` gives the socket to the asking app's UID from API 30), and the change was kept off Android 10 on
  purpose in July 2020 (DnsResolver fc9aa724 and 6a9603a1: not compatible with Q's eBPF VPN isolation). An
  up-to-date Android 10 phone behaves as the emulator does.
- **On every version,** Android's own encrypted DNS (Private DNS, DNS over TLS on port 853) is owned by Android's
  resolver, and a maker's `enforceDnsUid` setting keeps plain DNS on UID 1051 too on Android 11 and later.

What the engine does with these flows depends on whether any app is routed:
- **No app routed:** they go the direct way. The emulator checks on Android 10 saw this (F.2, 2026-12-09): a tunnelled
  app could not resolve a name only its configuration's DNS server knows, and a chained app's name only the tool's side
  knows failed.
- **Any app sent through a tunnel or the tool the user's way:** the network part hands the engine every installed
  app's UID, and the engine refuses each flow of a UID no package holds until the network part says where it goes
  (the maintainer's rule of 2026-11-20). For UID 1051 the network part can say nothing, so its flows are refused. So,
  read from the code by the record's audit and the coordinator, and not yet run:
  - on Android 10, no app resolves any name while an app is routed;
  - on every version, Android's Private DNS in strict mode is refused while an app is routed, and the phone resolves
    no name.

  The emulator checks never met this: they set routes through the debug dump, which names no apps, so the engine
  refuses nothing there.
- **Tracker blocking** answers such a lookup as one of no app (ADR 0053, 5 b). The app's connection is still decided
  by the address tied to the name, and for a direct app by its hello. A tunnelled app is blocked only at its own
  lookups (ADR 0053, 4 f), so on Android 10 it keeps only the address ties.
- **A fake-TLS proxy** is not inferred where the network part never sees the messenger's own lookups (ADR 0052).

ADR 0035's question 7 settles the same case for other flows: a flow Android names no owner for goes through the
tunnel while any app is chosen, never directly.

## Decision

1. **The flows in question,** decided by the engine before its rule for apps it was not told of (`Tunnels::newcomer`),
   and never refused for having no package:
   - (a) a lookup Android names no app for: a flow to the network part's own DNS address, on port 53 over UDP or TCP,
     owned by UID 1051;
   - (b) Android's encrypted DNS: a flow to an address that is not the network part's, owned by UID 1051 on port 853
     (DNS over TLS) or 443 (DNS over HTTPS, from Android 13, over TCP or QUIC), or by UID 0 on port 853, which owns
     Android 10's DNS over TLS (seen on dp-api29). Port 853 of the network part's own address stays refused (ADR
     0038's W8 part 1, point 9).

   While every app is held (ADR 0047, decision 7, and the hold while the configurations' state cannot be opened), they
   are held too, as now. Android 17's local-network rule (ADR 0034, point 5) does not apply to them: Android's resolver
   can hold no grant.
2. **Android's encrypted DNS** (1 b) goes directly, as ADR 0038 accepted for the chain before the rule of 2026-11-20:
   it is encrypted to the provider the user chose in Android's settings, and refusing it leaves the phone without
   names.
3. **A lookup Android names no app for, while any app goes through a tunnel:** through the default tunnel to its
   configuration's DNS server, as question 7 sends a flow of no app (`Tunnels::route_of(None)`). While the default
   tunnel does not answer, or no configuration is set, it goes by point 4's way instead. Never to the network's
   resolver in plain.

   **Not with "Only Oblivious DoH", amended on 2026-12-25 by the maintainer's word.** The tunnel's provider sees the phone's
   address, so on Android 10 it would see the names of the apps that go directly with it. While the switch is on, such a lookup
   goes by point 4's way whatever the tunnel does. So does one whose owner Android does not name at all, over UDP and TCP,
   which ADR 0035's question 7 sends through the default tunnel otherwise: on Android 10 that is each of them once Android is no
   longer asked (ADR 0066). A flow of no owner to another port of the network part's DNS address, DNS over TLS among them, goes
   nowhere, as point 1 has it for Android's resolver's. An app's own lookups on Android 11 and later stay with its tunnel.
   **What it costs:** a name that only the tunnel's own server knows is not found; a relay sees the phone's address for the
   tunnel's apps, without their names; and where the relays are blocked and the tunnel works, the tunnel's apps lose their names
   too. ODoH through the tunnel would end that last one, and is a later unit.
4. **Such a lookup while the chain sends any app through the tool,** or by point 3:
   - first the network part's encrypted ways directly, in ADR 0042's order, and in it, since 2026-12-24, ODoH through the
     tool, before the ways whose operator sees address and name (below);
   - after about a second with no answer, also the tool's path, the chain's own for questions other than A and AAAA
     (ADR 0038), with the real answer: no stand-in, which only the tool can reach and which would break every direct
     app's connection and the tool's own;
   - the network's resolver in plain, outside strict, only for a name the tool's own flows connected to in this run.
     These names are learned from the tool's direct flows named by DNS and kept in memory only. On Android 10 the
     tool's own lookups are the resolver's too, and a tool that reconnects where the encrypted ways are blocked must
     still find its server, whose address the network sees when it connects anyway;
   - every other name, never in plain.

   With "Only Oblivious DoH" the first and the second hold the pairs alone, directly and through the tool, and there is no
   third: strict is a part of the switch.

   This holds also for a chain of every app, where such lookups get stand-ins today.

   **ODoH through the tool, amended on 2026-12-24 by the maintainer's word.** As first decided, such a lookup's ladder left
   that step out, since the lookup may be the tool's own, of the server it has yet to reach, which it cannot carry. So on
   Android 10, where a network reset the relays' connections, every name went to the first target's own DoH, whose
   operator sees address and names, though the tool was on; with the relays dropped the tool's path answered the first
   lookup, and the later ones went there too. 0.2.1 does so (seen in CI run 51585185826). Now:
   - the step is asked in its place, where a tool is on, but not for a name the tool's own flows connected to in this run;
   - the pairs through the tool have two seconds together, from when the first is asked, and end three seconds after the
     lookup began at the latest: the tool's path has asked the tool too by then, and the ways below still have their
     time before Android asks again. An app's own lookup, on Android 11 and later, waits for them as for any step;
   - the second of those pairs is asked 0.8 s after the first, unless that failed sooner, and a pair that has said nothing
     for a second or more at the end is held at once, not when its exchange runs out. So a tool that is on without a
     connection costs one lookup two seconds, and then one second whenever a hold has ended. A late answer ends the hold;
   - the same holds where the tool is on and none of its apps is installed, when the lookup goes as a direct app's: the
     tool's path is asked beside the ladder after a second there too, and what no way answers still goes as decision 5 says;
   - a name the tool's own flows connected to finds the direct pairs on trial where the network drops the relays. Where a
     way below them, the tool's pairs among them, answered since they last did, it waits for them one second, and goes on to
     the targets' own DoH: it would otherwise wait them out, and outside strict go in plain after three.

   **What stays open:** a tool that takes longer than that at every exchange does not carry the names, and they go to the
   targets' own DoH; the network screen names it. With one of 1.4 s an exchange, and the tests' double, each of eight
   lookups five seconds apart on a network that resets the relays asked such an operator too before this change, and none
   does now. A tool that is not connected yet, on a network that resets the relays, has its server's address up to two
   seconds later in the first lookup. Where the network drops the targets' own DoH as well, those seconds are missing for
   the ways below: with the double, lookups five seconds apart and the keys here, a preset came to a tool's first name
   14.3 s after the first lookup, and 8.3 s before this change; with the keys to fetch, or the relays dropped, no later than
   before.
5. **Else,** as today: the direct way, with its fallback as the user's strict setting says.
6. **Local names** (`home.arpa`, the network's own search domains) keep going to the network's resolver, as today and
   also under strict: they name the devices of the network the phone is on. The screen's line below says so.
7. **Blocking** (ADR 0053) and **proxies** (ADR 0052): unchanged. The costs below say what Android 10 loses.
8. **The screens.** On Android 10, or on a newer phone where lookups to the network part's DNS address came only from
   UID 1051 in the last minute, the network screen says so in one line under the routes, while a tunnel or the tool
   carries some apps:
   - with a tunnel: "Android 10 does not say which app a lookup is for, so every app's lookups go through the tunnel
     <name>, and through Datapavan's encrypted way while the tunnel does not answer.";
   - with the tool: "Android 10 does not say which app a lookup is for, so every app's lookups go by Datapavan's
     encrypted way, and through your tool when it does not answer. Only your tool's own server names may go to the
     network unencrypted, when nothing else answers.";
   - with a tunnel and the tool both: "Android 10 does not say which app a lookup is for, so every app's lookups go
     through the tunnel <name>. While the tunnel does not answer, they go by Datapavan's encrypted way, and through your
     tool when that does not answer either. Only your tool's own server names may go to the network unencrypted, when
     nothing else answers." (point 3 then falls back to point 4's way, with its plain rung);
   - every line ends: "Names on this network, such as a printer's, still go to the network."

   The tunnel's line named the tunnel by "it", and there was no line for both; the translation round's review found
   both (2026-12-10).

   With "Only Oblivious DoH" (since 2026-12-26) none of these lines is so, and others take their place: "Android 10 does not say
   which app a lookup is for, so every app's lookups go by Oblivious DoH or get no answer. Names on this network, such as a
   printer's, still go to the network."; in the switch's pause, that they may go by the other encrypted ways too; and with a
   tunnel, that this holds for its apps too, with what it costs. Once Android 10 is no longer asked and every connection goes
   through the tool, with the switch or without it, the stop's own line stands there instead (ADR 0066, decision 5): each lookup
   then goes with it, and the tool's own to the network.

   On a newer phone the lines say "Android on this phone" instead of "Android 10". The six strings went through the
   translation round of [ADR 0030](0030-more-languages-reviewed-by-independent-models.md) on 2026-12-10, in the seven
   other languages.
9. **B, after 0.2.0, in its own ADR:** a stand-in address for each such lookup while a tunnel or the tool carries some
   apps, and the route decided at the connection, by the connecting app's UID, with the name resolved then on that
   app's way (directly, in its tunnel, or by the tool). That is RethinkDNS's way, and sing-box's fake-IP; it makes
   routing, blocking and the proxy inference exact per app on Android 10. Before it, a study measured on Android 10:
   - how its shared DNS cache keeps answers of no time;
   - which of W3's ten apps break on synthetic addresses;
   - the delay of resolving a name at the connection;
   - the destination's rewriting in the tunnels' path, and IPv6.

## Costs

On Android 10, while some apps are routed:
- **A tunnel:** every app's lookups go to the default configuration's DNS server. Its provider learns the direct
  apps' names and the tool's server name, and their answers come from the tunnel's place. With several
  configurations, an app of another one loses the names only its own server knows, and its names reach the default's
  provider.
- **The tool:** a chained app's lookups go by the encrypted way outside the tool, as a direct app's do. The network
  beneath sees an encrypted lookup to the way's relay or resolver, not the name. Where the user chose a resolver that
  is not oblivious, that resolver sees the chained apps' names with the phone's address. A name only the tool's side
  knows, which the tool resolves through a stand-in on Android 11 and later, does not resolve until B. Chained apps
  get real IPv6 answers, so IPv6 goes through the tool, slowly where the tool has none.
- **Plain DNS:** the tool's own server names may go to the network's resolver in plain, outside strict, when no
  encrypted way and no tool answers. No other name does.
- **Blocking:** a tunnelled app's trackers are blocked only by the address ties, which hold for a company's own
  networks and not for shared clouds. A tracker hidden behind a CNAME on a shared cloud goes unblocked for a direct
  app too: only the lookup's chain names the tracker, while the hello names the site's own subdomain and the address
  is the cloud's. The option that blocks the tool's own SDK lookups (ADR 0053, 5 c) does
  nothing.
- **Proxies:** a fake-TLS proxy's flows are kept as ordinary flows, with the cover name and the proxy's address, also
  with the switch "Log where apps connect through your tool, WireGuard or a proxy" off. On a phone that may be
  searched, that address in the log is evidence.

On every version, the rule reaches UID 1051 wherever it asks, so a maker's `enforceDnsUid` gets it too.

## How this stands against the field

Apps that make a VPN network per tunnel (WireGuard's own app, Mullvad, Proton VPN) route such lookups by app on
Android 10 by construction, since the resolver's socket carries the app's network. Among apps that run one VPN for
every app, as Datapavan does, NetGuard and TrackerControl name UID 1051 "DNS daemon", allow its lookups and block at
the connection, and PCAPdroid names a resolver's lookup after the app that connects to its answer. RethinkDNS
answers with a synthetic address and decides at the connection, from Android 11 by default and below it behind an
advanced setting. This record's A keeps every such lookup but the tool's own server names off the network in plain,
and says so on the screen; B is the field's best, and is planned.

## Checks

- **The engine's tests:**
  - a lookup of UID 1051 is decided before the rule for apps it was not told of, with the network part's known apps
    set, and stays held while every app is held;
  - while a tunnel carries an app, it goes through the default tunnel; while that tunnel does not answer, by point
    4's way;
  - while the chain carries an app, it goes by the encrypted way first, then also the tool's path, with the real
    answer and no stand-in; where the relays are reset, by ODoH through the tool and to no operator that sees address and
    name, also with a tool of 1.4 s an exchange; past a silent tool within two seconds, once, then at once; it goes plain
    only for a name the tool's own flows connected to; with a chain of every app, it gets no stand-in;
  - with no app routed, as today;
  - an app's own UID keeps its route;
  - Android's DNS over TLS of UID 1051 or 0 to a provider goes directly while apps are routed; to the network part's
    own address it stays refused;
  - DNS over TCP, and a lookup flow that later carries another app's lookups, by the same rules.
- **The emulator checks** set routes the user's way, through the store with the known apps handed, and no longer
  through the debug dump alone. On Android 10 (dp-api29) they expect:
  - wireguard's tunnelled lookup reaches the peer's DNS server;
  - blocking answers the lookup and refuses the connection;
  - the chain's lookup by name answers by the encrypted way, never by the network's resolver;
  - proxies infers no fake-TLS proxy.
- **A check with Android's Private DNS in strict mode,** to the DNS lab's DNS-over-TLS server, and an app routed:
  names resolve, on Android 10, 11 and 15.
