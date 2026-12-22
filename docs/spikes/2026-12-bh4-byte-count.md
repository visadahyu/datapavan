# Spike: Android's own count of an app's bytes, inside and outside the tunnel (BH4, December 2026)

DESIGN §13.3's BH4 asks, before Advanced states a surplus, for a spike: does Android's own count of an app's bytes, read
between two readings by [ADR 0025](../decisions/0025-guided-check-and-traffic-facts.md)'s method, let the product say that
traffic went around its tunnel, on each Android version; and where it does not, that no surplus is stated there.

**Status: the spike fails on the six versions it judged, and no surplus may be stated on any** (run 51009439922, 2026-12-22,
Google's emulator images, no phone). Android 14 has no verdict, since its runner stopped answering, and so does not pass.

- **Why:** an app that sends faster than the tunnel takes in has packets dropped that Android has already counted. Android
  then gives the app a share of another app's bytes, and the rule states 14 to 20 MB that never went around.
- **What else the run found:** when Advanced sets its tunnel up again, apps inside send outside it, on all six versions. With
  "Block connections without VPN" on, nothing of the lab's app did (below, "The gap when the tunnel is set up again").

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

### Three counts of the same traffic (`lab/byte-count/run.sh`)

Android's count by the shell (`dumpsys netstats`), split into the VPN's network and those beneath, "outside"; Android's by the
call the product makes (`querySummary` for Wi-Fi and mobile data, ADR 0022, over one long period, ADR 0025), which has the
outside alone; and the tunnel's own, the IP bytes of each app in Advanced's connection log, read before and after each reading
of Android's. The truth is the lab server's own count. Advanced is its debug build, unchanged; no released APK changes.

`lab/byte-count/fixture` is one source under three packages: one app stays inside the tunnel, one is left out of it, and one
only reads. They move made-up bytes to and from `lab/byte-count/server.py`. An operation that goes on says of each connection
and datagram, by its local address, whether it left by the VPN or beside it, and the server counts the bytes by that.

### The rule (`lab/byte-count/check.py`, `Run.surplus`)

What went around the tunnel, received and sent apart, is at least: Android's count of the app outside, between two readings; less
the tunnel's own count of the app, over a window that holds Android's at both ends; less what the tunnel carried for Android's
services, and for each app that may have Android count its traffic under another (`UPDATE_DEVICE_STATS`), and Android does not
count as theirs; less what the tunnel could name no app for. It is stated from 64 KB on, the design's own floor.

- **A window starts only at a reading that Android is known to have counted anew,** which an app can tell by its difference from
  an earlier one. So roughly the first 16 seconds of each tunnel are never stated.
- **Android's own UIDs and its download provider are named,** and never have a surplus.

The rule was fixed before the run. Each expectation has a test that breaks it, in each case it is judged in; a part of a run
that is lost, cut or never judged makes it "not judged", and so does an error of the check's own.

### Where

`.github/workflows/bytes-spike.yml`, one job per version, each image pinned by `lab/byte-count/emulator-images.tsv`. Android 17 is
not run: its image does not hold up on GitHub's runners ([BH2's record](2026-12-bh2-sensor-log.md), "Where"). The A40's commands
are in this page's history (06c5a64d); with this result there is no reason to run them.

## Results

Run 51009439922, at 06c5a64d. "Stated" is what the rule finds of 2,055 kB that did go around; "before services" is the same
before what the tunnel carried for Android's services is taken off.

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
`moving` fails in its part `flood` alone. `others`, which holds the rule against Android's own split in 25,344 windows, was
furthest off in windows that hold the flood; the run's logs do not say whether any other window failed (below, "What is
proven").

### `flood`, and why no rule here passes it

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

**Can a rule with what an app may read tell a dropped packet from one that went around?**

- **For one app, no.** Nothing an app may read says whose packets were dropped, and Android's count of the app holds both.
- **In total, yes, from Android 12 on.** `TrafficStats.getTxBytes` gives any app the count of the VPN's interface. In this run it
  was the sum of all apps' counts on the VPN's network to 0.1 kB, on 12, 13, 15 and 16. Less the tunnel's own total, that is what
  was dropped; taken off every app's sent bytes, it leaves nothing stated in `flood` on those four. By Android's code such a rule
  cannot state a dropped packet. **It is not a passed rule:** it was found in this run, by arithmetic on it, and has had no run of
  its own. The check tells its result beside the verdict and does not judge by it.
- **On Android 10 and 11, not for sent bytes.** That call is not open to apps there.
- **Received bytes do not have the fault:** the kernel counts one when the app's socket takes it, after the tunnel wrote it. In
  the six runs' windows of the lab's apps where nothing went around, received bytes alone gave 0.1 kB at most. A rule on them
  alone has had no run either, and hides an upload: of the gap's 1.5 to 3.5 MB sent it would have found 35 to 82 kB on 11 to
  16, and nothing on 10.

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

**With "Block connections without VPN" on,** the app had no network at those moments (43 to 821 ms with a new list, 0 to 21 ms with
the list kept), and nothing of it left outside, by either kind, on any of the six.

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

- **An inside app's bytes are repeated beneath** on every version run, so Wi-Fi and mobile totals (ADR 0022) hold its traffic, and
  a sum over every network counts it twice. On the VPN's network Android and the tunnel agree to 0.01 % on 11 to 16; on 10 the
  sent bytes are 2 % below.
- **Bytes stay on Advanced's own count** when Android counts at the wrong moment: up to 24 % of what an app sent (1.3 of 5.2 MB
  on 16). As much going around would not show.
- **Android 10 loses the app's bytes at a replacement:** 4.1 MB in `around`. A reading before each replacement saves them.
- **A reading holds everything only 15 seconds after the last query** of any app. Those 4 to 5 s after held nothing on all six,
  and those 17 s after held all of it.
- **A tunnel that comes up makes Android count:** the first reading of a new tunnel held the 1 MB moved before it, on all six.
- **An edge of Android's two-hour records** loses nothing between two readings of one long period (13: +0.45 % for the app left
  out); one reading from the session's start holds 61 %. On the others Android's records did not cross one.
- **Google Play services moves bytes for other apps,** and Android counts them under those. A rule that names the download provider
  and the resolver alone stated up to 336 kB of an app that went nowhere but through the tunnel (Android 14, the first run).
- **A download by DownloadManager** counts under the app that asked, tagged; the tunnel sees the provider's. An app may put that
  tag on its own traffic, so the tag proves nothing. Lookups count under the app from Android 11 on, under the resolver on 10.

## What is proven, and what is inferred

| | |
|---|---|
| **Measured** | The verdicts; that the kernel counted for the flooding app what the tunnel never had; how long the app had no VPN, by the address Android gave its sockets, asked each millisecond; what reached the server, by that address; that with a new list Android's own count agrees with the server's to within 6 % on 11 to 16; that nothing of this app left with the block on |
| **Read in Android's code** | How the bytes beneath are shared out; that a new list of apps brings a new VPN network, and that the old one is dropped without waiting for the new one's rules (`Vpn.startNewNetworkAgent`, android14-release). The first runs' logs show the old rules removed 0.04 to 0.5 s before the new ones are set, on 10 and 12 to 16 |
| **Inferred** | That the tunnel's queue is where the flood's packets were dropped; that with the list kept the datagrams left by the other network: their address was that network's and they arrived, but Android's count is too coarse to confirm so few; why the kept network has a gap at all; why some connections stood still; that Android 16's 41 MB had no owner rather than another |
| **Not known** | Android 14, 17 and every phone; whether `others` failed in any window without the flood, which the run's files can say and its logs do not; lookups in the gap, which the lab's app did not make; IPv6; apps sent through a tool or WireGuard, which run the same set-up; other users and profiles |

## What it means

- **No surplus is stated,** by the design's own sentence: "A version where the spike fails gets no surplus stated". What the view
  says instead is the maintainer's to decide.
- **What guards an app inside is "Block connections without VPN".** It is not a guard against everything: Android sends some
  traffic outside any VPN even then ([platform gaps](../platform-gaps/README.md), `lockdown`), and an app left out has no network
  under it.
- **DESIGN and ADR 0044 say that nothing leaves while the tunnel is set up again.** That is untrue for both kinds, in the released
  0.2.1 too.

### For the fix of the gap

- **The measure is ready:** `lab/byte-count/run.sh --cases gap-list,gap-kept,gap-list-locked,gap-kept-locked`, on an emulator. The
  check then says "not judged", since the other cases did not run; the facts of the four are in its summary. `left_out` and
  `set_up_again` are the two ways it replaces the tunnel.
- **What to hold it to:** the fixture's `turn` lines (when the app's way out changed) and the server's count by way. Not the rule,
  which is blind on Android 10 and loose by tens of kB elsewhere, and not what the app handed to TCP.
- **What it does not cover:** a lookup in the gap, a chained or tunnelled app, an address clash, a first start.

## Part 3's rule (unfinished: a design, not in the check yet, and with no run)

The maintainer decided on 2026-12-22 that Advanced says what went outside the tunnel in three parts. The third, "at least N went
around the tunnel" while it runs, from Android 12 on, needs a rule fixed before a run of its own. What it is to be:

- **The rule above, less, from the sent side, all that the VPN's interface dropped in the window,** whoever sent it. An app is given
  beneath at most what the kernel counted for it on the VPN's network: what the tunnel had of it, what was charged to it, what the
  tunnel could not name, and what was dropped. So with all four taken off, what is left went around.
- **What was dropped:** the growth of `TrafficStats`' sent count, over every `tun` interface by name, less the growth of all that the
  tunnel read. By name, since a replacement brings the other of two names, and a name's count goes on when it comes back.
- **All that the tunnel read,** from the log: every flow's sent bytes, and TCP's received ones once more, which the engine's own
  listener sends over the tunnel to be handed to the app. In run 51009439922 that left 0 to 2 kB unaccounted for in most windows
  whose apps were idle at both ends, and all of the flood's drops (`flood-b`). It is short by megabytes across a replacement,
  where the reader read one interface's name alone.
- **The order of a reading:** the interface, the tunnel, Android, the tunnel, the interface. A window takes the first two at its
  start and the last two at its end, so that what moves meanwhile makes the statement smaller and never larger.
- **The floor stays 64 KB,** from the design. No figure of a run may change the rule once it is fixed.

## Where the evidence is

- **In the repository:** the check's summary of each of the six versions of run 51009439922, from its logs, in
  [2026-12-bh4-byte-count/](2026-12-bh4-byte-count/). They were written before the check said "handed" of TCP.
- **At GitHub until 2027-01-21:** that run's files, the artifacts `byte-log-android-N` (15 MB). Android 14 has none.
- **On the maintainer's computer alone:** the files of the three runs before (50966200597, 50974600878, 50986632501; 91 MB),
  `build/bytes-ci/` of the worktree `datapavan-bh4`. They are not in git, and go with that folder.

The three earlier runs were read by an earlier rule, whose verdicts ("11 to 16 pass") were withdrawn on 2026-12-22 after a review;
this page's history has them. Read again with the rule above, none of them is whole; in their 19,219 windows, none of which holds
a flood, the rule goes at most 1.7 kB beyond Android's own split.
