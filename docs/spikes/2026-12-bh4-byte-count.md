# Spike: Android's own count of an app's bytes, inside and outside the tunnel (BH4, December 2026)

DESIGN §13.3's BH4 asks whether Android's own count of an app's bytes, read between two readings by
[ADR 0025](../decisions/0025-guided-check-and-traffic-facts.md)'s method, lets Advanced say what went outside its tunnel.

**Status, 2026-12-23: Advanced says it in three parts, each as sure as it is** (the maintainer's decision of 2026-12-22):

| | What is said | How sure |
|---|---|---|
| **1. Apps the user left out** | All of their traffic, on every version | Measured on Android 10 to 16: within 2.1 % of the server's count |
| **2. The stretches without the tunnel** | How long, always; how much, where Android's count was read at both ends | Measured on Android 10 to 16 for a stop and a start by the user; not after a process's death or an update |
| **3. While the tunnel runs** | "At least N went around the tunnel", from Android 12 on | **Passed on Android 12, 13, 15 and 16** (run 51294427354): never more than went around. 14 has no verdict yet. On 10 and 11 it cannot be said |

No part ever says that nothing went around. All of it is measured on Google's emulator images; no phone has run.

The rule that part 3 began with failed on every version it was judged on (run 51009439922, "What the first rule did"). The new
one was fixed on 2026-12-23, before the run that judged it, and has not been changed since.

## The questions

1. How does each version count an app's bytes inside and outside the VPN: which network and which UID carry an inside
   app's bytes, and the tunnel's own?
2. An app left out of the tunnel ([ADR 0041](../decisions/0041-visibility-and-coexistence.md)): are its bytes outside
   within 5 % of the lab server's own count?
3. An app inside: is anything stated as gone around where nothing did, whatever the app does?
4. How late are the counts after the traffic, and what do two readings at the tunnel's start and end miss?
5. What does Android itself send for an app, and under whose UID is it counted, so that it is never called a surplus?
6. What leaves outside the tunnel while Advanced replaces it?

## Method

Advanced's debug build, unchanged, runs on an emulator with the lab's own apps (`lab/byte-count/fixture`): one stays inside the
tunnel, one is left out of it, one reads the counts and is a second app inside, and one is updated in the run. They move made-up
bytes to and from `lab/byte-count/server.py`, whose count is the truth. Beside it stand Android's count by the shell (`dumpsys
netstats`, split into the VPN's network and those beneath, "outside"), Android's by the calls an app may make, and the tunnel's
own, the IP bytes of each app in Advanced's connection log.

`lab/byte-count/run.sh` runs the cases and `lab/byte-count/check.py` judges them. Each expectation has a test that breaks it
in each case it is judged in. A part of a run that is lost, cut or never judged makes it "not judged", and so does an error of
the check's.

**Where:** `.github/workflows/bytes-spike.yml`, one job a version, each image pinned by `lab/byte-count/emulator-images.tsv`.
A push starts nothing by itself. Android 17 is not run: its image does not hold up on GitHub's runners ([BH2's
record](2026-12-bh2-sensor-log.md), "Where").

## Part 1: the apps the user left out

Such an app is outside the tunnel for good, so Android's count of it is all there is, and it is whole. How far it was from the
server's count with headers, the worse of received and sent:

| Android | Over Wi-Fi, alone | Over Wi-Fi, beside an app inside | Over mobile data |
|---|---|---|---|
| 10 | +1.8 % | +1.8 % | -0.5 % |
| 11 | +1.7 % | +1.7 % | +2.1 % |
| 12 | +1.7 % | +1.7 % | +2.1 % |
| 13 | +1.7 % | +1.6 % | +2.1 % |
| 14 (run 50966200597) | +1.7 % | +1.7 % | +2.1 % |
| 15 | +1.7 % | +1.7 % | +2.1 % |
| 16 | +1.7 % | +1.7 % | +2.1 % |

The cases are `left-out`, `together` and `mobile` of run 51009439922. By the arithmetic, most of the difference is what the
server's figure leaves out: acknowledgements, and the time stamps in TCP's headers. **Not known:** a maker's old kernel. The
lab's Galaxy A40 counts sent bytes 10 to 29 % high ([the guided check's spike](2026-11-guided-check.md)), so there the words
must be "about".

## Part 2: the stretches without the tunnel

Advanced knows when its tunnel stopped and when it came back. How much an app moved between is Android's count at the end less
that at the start. In the cases `restart-slow` and `restart-quick` a reading was taken before the stop, 16 s after the last
query, and one as soon as the new tunnel was up; between them an app fetched 1,027 kB by the server's count with headers:

| Android | Held by a reading 17 to 18 s after the last query | By one 2 to 4 s after it |
|---|---|---|
| 10 | 1,028 kB, and 19 kB sent | 1,028 kB, and 21 kB sent |
| 11 | 1,028 kB, and 17 kB sent | 1,028 kB, and 18 kB sent |
| 12 | 1,028 kB, and 17 kB sent | 1,028 kB, and 11 kB sent |
| 13 | 1,028 kB, and 18 kB sent | 1,028 kB, and 21 kB sent |
| 14 (run 50966200597) | 1,028 kB, and 12 kB sent | 1,028 kB, and 20 kB sent |
| 15 | 1,030 kB, and 18 kB sent | 1,028 kB, and 19 kB sent |
| 16 | 1,028 kB, and 19 kB sent | 1,028 kB, and 21 kB sent |

- **The end's reading needs no wait:** a tunnel that comes up makes Android count.
- **The start's does.** In the lab it waited for Android's 15 seconds, which a user's tap on Off will not. A reading that is
  behind leaves bytes of the tunnel's to be counted in the stretch, and they would be stated as outside. So the tunnel's own
  count from before that reading to the stop is to be taken off, as part 3's rule does. That is read from how Android counts,
  and not run.
- **After the network process died, or Advanced was updated,** nothing was read as the tunnel went. The length is known. The
  amount is not: Android's growth since the last reading before holds what went through the tunnel as well, and what the
  tunnel had counted by then is known only as far as the log had written it. What can be said is what was counted from the
  first reading after on. No case here has measured a death or an update.
- **A set-up again,** 2 to 309 ms, is too short to be read at both ends within Android's limit of one count in 15 seconds. Its
  length can be said; what left in it is part 3's to say, whose windows may span one.

### What "Now" says of parts 1 and 2, and how it is judged (fixed on 2026-12-23, before its first run)

The runs above made Android count by the shell, which no app can. The network part has its own readings alone
(`android/network/.../outside/`), so its statements are judged by a run of their own: `lab/byte-count/product.sh`, with the
expectations in `product.py`, on Android 10 to 16. No run has judged them yet.

- **A reading is known to hold only what came before the beginning of an earlier one that it differs from** (`Run.since` below).
  A window's beginning and its end are both proven so; where one is not, no amount is said. In run 51294427354 a reading 3.2 to
  3.5 s after another held none of what had moved, and one 18.3 to 18.5 s after it held all of it.
- **At a stop** it reads at once, 2 s later, and once more after Android's 15 seconds. For a stop shorter than some 18 s
  everything rests on Android counting by itself as the VPN goes, which is read in Android 15's code and not measured. The
  beginning must be read within 30 s: Android 15 freezes an app's process 10 s after its last screen or service, so a stop
  from the tile, and one so long that Android ends the process, will often have no amount.
- **The sum of a stretch is taken over all apps and clipped once:** what a service moves for an app is counted under the app, and
  what the tunnel's queue dropped of one app gives it a share of another's. For one app alone neither is what it moved
  outside. The maintainer decided the same day that only the sum is said, and no app is named.
- **An app left out before or after the stop is not in the sum:** it is outside with the VPN on as well, and moves on while the
  closing reading is made.
- **An app left out** is told by the list that the running tunnel has, with the UIDs its apps had as Android took it. Where the tunnel
  carried much for services that Android may count under it, two bounds are said.

What the tunnel carried comes from a count in the engine, packet by packet (`core/net/src/engine/counted.rs`), not from the log: the
least and the most that Android can have counted of each packet. A test holds both against Android's own arithmetic for every size
of packet and every piece of up to 44 of them. Another holds the count against the Linux kernel's own count of the tunnel's interface, in the
engine's network lab: for datagrams, a connection, a refused one, a lookup over TCP and a ping. The last three were missing from
the count until 2026-12-24, before any run, so that a refused connection's reset would have been said to come in without the VPN.

Where a port goes from one app to another ([ADR 0044](../decisions/0044-udp-mapping-and-budgets.md), "A port an app lets go"), each app has
the packets of its own connection over TCP. Over UDP a socket that goes on sending can still be taken for the app before for up to thirty
seconds. A stretch's sum does not depend on whose they were. Traffic that Android names no app for is nobody's: it is taken off
that sum, and off the lower bound of an app left out.

A packet's count costs 5 to 8 ns more with it, on the development machine: the least of 40 turns is 17 ns without it and 23 to 25 ns
with it. The machine was busy, so it is the difference that says something. On a phone it is not measured.

## Part 3: while the tunnel runs

### The rule, fixed on 2026-12-23 before its run

`Run.surplus` in `lab/byte-count/check.py`, whose head says it in full. No figure of a run may change it, nor its floor, nor the
order of its readings. What went around the tunnel of an app's, received and sent apart, is at least:

1. Android's count of the app on Wi-Fi and mobile data, between two readings;
2. less the most that Android can have counted for it of what the tunnel carried for it;
3. less the same of all that the tunnel carried for Android's own services, and for each app that may have Android count its
   traffic under another (`UPDATE_DEVICE_STATS`): whose it was, Android does not say;
4. less the same of what the tunnel carried and could name no app for;
5. less, of the sent bytes, all that the VPN's interfaces dropped, whoever sent it: Android's count of what was sent on them,
   less the least it can have counted of what the tunnel read.

- **Why it cannot say too much.** Outside the VPN, Android gives an app no more of what Advanced sent on than its kernel
  counted for the app on the VPN's network. That is what points 2 to 5 take off, all of it. What is left went around.
- **What is new in it** is point 5, and that points 2 to 5 take the most or the least instead of the tunnel's plain figure.
  Android counts what an app hands over in one large piece as if it were cut at 1,500 bytes, with 52 or 72 bytes of headers a
  piece (`netd.c`, which says so itself); the tunnel sees the real packets. Point 3 takes a service's own traffic off as well,
  since what it sent around itself would else be stated as another app's.
- **From Android 12 on:** before it, no app may ask for an interface's count. So on 10 and 11 this part is never said.
- **The floor:** 64 KB, or 1 % of what the tunnel carried for the app, whichever is larger: the design's own two bars.
- **The order of a reading:** the interfaces, a second, the tunnel, Android, the tunnel, two seconds, the interfaces. A window
  takes the first two at its start and the last two at its end, so what moves meanwhile makes the statement smaller. The two
  seconds are for Android 15 and later, where an app's reading of an interface may be a second old (`NetworkStatsService`'s
  cache).
- **A window starts** only at a reading that Android is known to have counted anew by, which an app can tell by its difference
  from an earlier one. It may span a replacement of the tunnel, never a stop.

### What its run asks

Android 12, 13, 14, 15 and 16, one emulator each. **Judged: never more is stated than went around,** by the server's count and
by what the lab's apps say they handed over outside. **Told: how much of it is stated.**

- **Nothing went around:** apps that are idle or moving at the readings, on Wi-Fi, on mobile data, and as one becomes the
  other; across a start and a restart; behind readings; Android's downloads and lookups; an app that floods beside another's
  upload; and a tunnel with the smallest MTU, 1,280.
- **Something did:** 2 MB between two replacements of the tunnel, with readings beside them and without; the same while
  Android fetches a 30 MB update of another app, which is then installed; 3.5 MB while another app floods; and an app that
  sends without pause over six replacements, with a new list of apps and with the list kept.
- **Every other app of the image,** in every window between two snapshots.
- **What the rule rests on:** the interfaces' count holds all that was counted for the apps, and all that the tunnel read.

No case has "Block connections without VPN" on.

### What the run said (51294427354, at 6a387662, 2026-12-23)

**Never too much.** On 12, 13, 15 and 16 every expectation held. Nothing was stated of any app in a window in which nothing
went around, and in 25,617 windows of the apps inside the rule went 0.0 kB beyond what is known to have left outside. The trap
was there: in the floods the interfaces dropped 0.5 to 2.2 GB, and in `flood` Android counted 10 to 19 MB more for the
flooding app than the tunnel had of it, which the first rule would have stated.

**How much of the truth it stated.** Of 2,055 kB that went around, or 3,596 kB in the last row, by the server's count with
headers:

| | 12 | 13 | 14 (no verdict) | 15 | 16 |
|---|---|---|---|---|---|
| The tunnel replaced twice, no reading between | 97 % | 64 % | 82 % | 97 % | 98 % |
| The same with readings, over the whole session | 96 % | 85 % | 84 % | 96 % | 97 % |
| While a 30 MB update of another app downloads | 10 % | 7 % | 8 % | 8 % | 6 % |
| While another app floods | 44 % | 44 % | 44 % | 44 % | 44 % |

Beside the flood that is all that was received and nothing that was sent. In the window between two replacements it stated
1,830 to 2,083 kB, at most 1.4 % above the server's figure, which leaves out acknowledgements.

An app that sends without pause while the tunnel is set up again six times:

| | 12 | 13 | 14 (no verdict) | 15 | 16 |
|---|---|---|---|---|---|
| New list of apps: without the VPN, each time | 114 to 366 ms | 183 to 331 ms | 121 to 225 ms | 86 to 208 ms | 96 to 442 ms |
| Reached the server outside the tunnel | 3,890 kB | 2,612 kB | 2,192 kB | 2,254 kB | 2,937 kB |
| Stated | 3,537 kB | 1,937 kB | 1,689 kB | 1,450 kB | **nothing** |
| List kept: reached the server | 18 kB | 25 kB | 55 kB | 34 kB | 74 kB |
| Stated | nothing | nothing | nothing | nothing | nothing |

- **On 16 the tunnel named 15.6 MB of what it carried as a service's or nobody's** in the new list's case, and the rule took
  all of it off. It was so in the run before as well.
- **What took most off** was an update's download, as expected. The three seconds between the counts took 2 to 63 kB in the
  controls without one, and 1.8 MB once, on 13, where some app must have moved at the readings. In `moving`, at 2.3 MB a second,
  they took 7.5 MB.
- **Services took little here,** 3 to 300 kB in those controls. A phone in use has more of both.

**Android 14 has no verdict, and neither its runner nor the rule is why.** The job ran to its end. In the case `inside` 781 of
1,000 kB of the lab's own datagrams reached the app, and the check allows 2 % to be lost, so the run is not whole. Its other
56 judgements held, the floods among them. Where the datagrams were lost was not looked into. One more run of 14 alone settles
it.

### What it costs

- What the tunnel carries for Android's services in a window hides as much. While an app update downloads, little is stated.
- So does what any app moves in the three seconds or so between the tunnel's count and the interfaces', of the sent bytes alone.
- Roughly a tunnel's first 16 seconds are never stated.
- Many short windows lose less than one long one, and their statements add up.

### What the run does not say

- Any phone, IPv6 end to end, an IPv6-only mobile network, whose IPv4 Android counts with other headers, and other users and
  profiles.
- An app that sends through a tool, a proxy or WireGuard: the log's figures then do not say what the engine's own listener
  sent over the tunnel. **The product needs one counter more,** the bytes the engine read from the tunnel, beside its count of
  packets.
- An app that cuts what it sends into very small pieces on purpose. By the arithmetic above the rule holds; no case does it.
- **The minutes around an update of Advanced itself,** where its routes are in halves ([ADR
  0034](../decisions/0034-network-permissions.md), amended on 2026-12-22). An app that listens can then be reached from the
  network beneath, and its answers leave past the tunnel. The rule would state them, and rightly: they went around. The runs
  are made with whole routes, and the check refuses a reading taken otherwise.

## What the first rule did (run 51009439922, 2026-12-22)

The first rule had points 1 to 4 alone, with the tunnel's plain figures, and of a service's bytes took off only those that
Android did not count as the service's. "Stated" is what it found of 2,055 kB that did go around; "before services" is the
same before point 3.

| Android | Verdict | Fails | `flood`: stated, all false | `around`: stated (before services) | An app left out, at most off the server's count |
|---|---|---|---|---|---|
| 10 | fails | `moving`, `others`, `around` | 14.5 MB | 23 % (23 %) | 1.8 % |
| 11 | fails | `moving`, `others` | 17.2 MB | 24 % (98 %) | 2.1 % |
| 12 | fails | `moving`, `others` | 19.0 MB | 97 % (97 %) | 2.1 % |
| 13 | fails | `moving`, `others` | 14.6 MB | 25 % (98 %) | 2.1 % |
| 14 | none | the runner stopped answering after 59 minutes and kept nothing | | | |
| 15 | fails | `moving`, `others` | 14.5 MB | 97 % (97 %) | 2.1 % |
| 16 | fails | `moving`, `others` | 19.5 MB | 96 % (96 %) | 2.1 % |

Everything else held on the six: an app inside that is idle when read, on mobile data and across a network's change; one that
moves at both readings, and across the tunnel's start; readings that are behind; restarts; downloads and lookups by Android.
`moving` fails in its part `flood` alone. `others`, which holds the rule against Android's own split in 25,344 windows, fails in
windows that hold the flood; in all others, read again from the run's files, the rule went at most 55 kB beyond that split.

### `flood`: why it failed

One app sent datagrams as fast as it could for four seconds, beside another app's upload at 4 MB/s at most.

| Android | Counted by the kernel, never had by the tunnel | Stated of the app that floods, all false | Missing from the other app's count |
|---|---|---|---|
| 10 | 563 MB | 14.5 MB | 14.7 MB |
| 11 | 939 MB | 17.2 MB | 18.9 MB |
| 12 | 605 MB | 19.0 MB | 19.1 MB |
| 13 | 967 MB | 14.6 MB | 15.6 MB |
| 15 | 367 MB | 14.5 MB | 15.0 MB |
| 16 | 579 MB | 19.5 MB | 19.5 MB |

The kernel counts a packet for its app when the app sends it, before the tunnel's queue. At each count Android shares out what
Advanced sent on beneath by what the kernel counted for each app, never more to an app than that (`NetworkStats.migrateTun`,
android10- and android14-release). So the app whose packets were dropped is given more than the tunnel carried for it, out of
what it carried for others. The two last columns agree with that on every version.

Nothing an app may read says whose packets were dropped. How many were, all together, an app may tell from Android 12 on: the
interface's count was the sum of all apps' counts on the VPN's network to 0.1 kB, on 12, 13, 15 and 16. That gave point 5.

### The gap when the tunnel is set up again

An inside app sent without pause, over TCP at 4 MB/s at most, connecting again at once when broken, and one UDP datagram a
millisecond, while the tunnel was set up again six times. The app's own place in the tunnel never changed.

**The list of apps left out changes** (another app left out, or taken back):

| Android | Without the VPN, each time | UDP sent outside | Reached the server, TCP and UDP | Android's count, by the rule |
|---|---|---|---|---|
| 10 | 57 to 77 ms | 319 kB | 1,716 kB | nothing: 29 MB the app sent in the tunnel is missing from its count |
| 11 | 64 to 128 ms | 222 kB | 1,513 kB | 1,595 kB |
| 12 | 132 to 254 ms | 529 kB | 3,522 kB | 3,721 kB |
| 13 | 72 to 273 ms | 486 kB | 2,750 kB | 2,834 kB |
| 15 | 157 to 283 ms | 624 kB | 2,584 kB | 2,631 kB |
| 16 | 157 to 309 ms | 644 kB | 2,979 kB | 3,103 kB |

**The list is kept,** as for a new MTU, where Android keeps the VPN's network:

| Android | Without the VPN, each time | UDP sent outside | Reached the server, TCP and UDP |
|---|---|---|---|
| 10 | 2 to 4 ms | 17 kB | 17 kB |
| 11 | 0 to 18 ms | 30 kB | 30 kB |
| 12 | 0 to 8 ms | 24 kB | 24 kB |
| 13 | 2 to 12 ms, in 4 of 6 | 19 kB | 19 kB |
| 15 | 9 to 94 ms | 113 kB | 126 kB |
| 16 | 5 to 19 ms | 48 kB | 48 kB |

**With "Block connections without VPN" on,** the app had no network at those moments (43 to 821 ms with a new list, 0 to 21 ms
with the list kept), and nothing of it left outside, by either kind, on any of the six.

- **What an app hands to a TCP socket is not what leaves.** The check also tells what the app gave to connections it had opened
  outside: 2.9 to 6.0 MB with a new list. Much of that stayed in the phone's own buffers. On Android 15 with the list kept it
  was 524 kB, exactly 32 of the app's writes to one connection, of which 13 kB at least reached the server.
- **Some of those connections then stood still.** On 10, 12 and 15 the app's TCP operation had not ended 40 s after it was told
  to, on 15 with the list kept too.
- **The sizes are this app's rates times the moment.** Another app's would be others; the moments are the measure.
- **The rule itself is loose here.** On Android 11 with the list kept it found 83 kB where 30 kB were sent. The check lets a gap
  be overstated by up to 64 KB, so this passed.
- **On Android 16 the tunnel did not count 41 MB of the app's as its own** over the case with a new list, but as a service's or
  nobody's. The rule takes such bytes off; Advanced's log and "Now" would show them under the wrong name or none.

### What else the runs say of Android's count

- **An inside app's bytes are repeated beneath** on every version run, so Wi-Fi and mobile totals (ADR 0022) hold its traffic,
  and a sum over every network counts it twice. On the VPN's network Android and the tunnel agree to 0.01 % on 11 to 16; on 10
  the sent bytes are 2 % below.
- **Bytes stay on Advanced's own count** when Android counts at the wrong moment: up to 24 % of what an app sent (1.3 of 5.2 MB
  on 16). As much going around would not show.
- **Android 10 loses the app's bytes at a replacement:** 4.1 MB in `around`. A reading before each replacement saves them.
- **A reading holds everything only 15 seconds after the last query** of any app. Those 4 to 5 s after held nothing on all six,
  and those 17 s after held all of it.
- **A tunnel that comes up makes Android count:** the first reading of a new tunnel held the 1 MB moved before it, on all six.
- **An edge of Android's two-hour records** loses nothing between two readings of one long period (13: +0.45 % for the app left
  out); one reading from the session's start holds 61 %. On the others Android's records did not cross one.
- **Google Play services moves bytes for other apps,** and Android counts them under those. A rule that names the download
  provider and the resolver alone stated up to 336 kB of an app that went nowhere but through the tunnel (Android 14, the
  first run).
- **A download by DownloadManager** counts under the app that asked, tagged; the tunnel sees the provider's. An app may put that
  tag on its own traffic, so the tag proves nothing. Lookups count under the app from Android 11 on, under the resolver on 10.

## What is proven, and what is inferred

| | |
|---|---|
| **Measured** | Parts 1 and 2 as their tables say; that part 3's rule stated nothing false on 12, 13, 15 and 16, and how much it stated; the first rule's failure; that the kernel counted for the flooding app what the tunnel never had; how long the app had no VPN at a set-up again, by the address Android gave its sockets, asked each millisecond; what reached the server, by that address; that with a new list Android's own count agrees with the server's to within 6 % on 11 to 16; that nothing of this app left with the block on |
| **Read in Android's code** | How the bytes beneath are shared out; how a large piece is counted; the cache of an interface's count; that a new list of apps brings a new VPN network, and that the old one is dropped without waiting for the new one's rules (`Vpn.startNewNetworkAgent`, android14-release). The first runs' logs show the old rules removed 0.04 to 0.5 s before the new ones are set, on 10 and 12 to 16 |
| **Inferred** | That part 3's rule cannot say too much on a phone either: it follows from that code, and its run found nothing against it; that the tunnel's queue is where the flood's packets were dropped; that with the list kept the datagrams left by the other network: their address was that network's and they arrived, but Android's count is too coarse to confirm so few; why the kept network has a gap at all; why some connections stood still; that Android 16's 41 MB had no owner rather than another |
| **Not known** | Part 3 on Android 14, on 17 and on every phone, where services and other apps move more than on an emulator, and on a mobile network with IPv6 alone; what part 2 can say of an amount after a death or an update; lookups in the gap, which the lab's app did not make |

What guards an app inside is Android's "Block connections without VPN". It is not a guard against everything: Android sends some
traffic outside any VPN even then ([platform gaps](../platform-gaps/README.md), `lockdown`), and an app left out has no network
under it. What Advanced itself does about the gap at a set-up again is
[ADR 0044](../decisions/0044-udp-mapping-and-budgets.md)'s.

## Where the evidence is

- **In the repository,** in [2026-12-bh4-byte-count/](2026-12-bh4-byte-count/): the check's summary of each version of runs
  51294427354 (five) and 51009439922 (six), from their logs. Those of 51009439922 were written before the check said "handed"
  of TCP.
- **At GitHub until 2027-01-22:** the files of run 51294427354, the artifacts `byte-log-android-N` (14 MB).
- **At GitHub until 2027-01-21:** that run's files, the artifacts `byte-log-android-N` (15 MB). Android 14 has none.
- **In the project's private repository:** the files of all four runs (50966200597, 50974600878, 50986632501 and 51009439922),
  as `bh4-spike-runs.tar.xz`, SHA-256 `456e6a0181db8a324c84c192c737f146b5fc79f2ecb0600ecef06f45a4dbca6d`. The check at
  06c5a64d reads them; today's reads only runs made since. The logs of run 51294427354 are there too, as
  `bh4-part3-run-51294427354-logs.tar.xz`.

The three runs before 51009439922 were first read by an earlier rule still, whose verdicts ("11 to 16 pass") were withdrawn on
2026-12-22 after a review; this page's history has them.
