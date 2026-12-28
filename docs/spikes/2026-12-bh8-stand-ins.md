# Spike: stand-in addresses for the lookups Android 10 names no app for (BH8, December 2026)

Option B of [ADR 0058](../decisions/0058-lookups-android-names-no-app-for.md)'s point 9: does it hold, on Android 10, what
its design promises, and at what cost ([ADR 0065](../decisions/0065-stand-ins-for-lookups-android-names-no-app-for.md),
proposed)? "A" is what ships today, "B" the prototype, behind a build feature that only the lab's debug build turns on.

**Status: run on 2026-12-11 and 12 on one local emulator, and three times on 2026-12-22 on GitHub's, with the gate per
lookup, the cap of 4,096 names and the rule for strict Private DNS. The last run (51161379836 at 1cf1aca0) meets every
criterion in all seven jobs** ("The last run", below). The first (51026981333 at e832d8d5) settled the cap, the CPU, the gate
on the project's own apps, and that strict Private DNS works under B; two of its jobs were green over a part that had not run:
the image's own apps, and strict Private DNS once the map was cleared. The second (51049681850 at f8a89996) was red in two
jobs, by causes that were not B's. The A40 has not run.

**Reviewed on 2026-12-23:** what this record says of lost stand-ins and of the tool's way was not shown by the runs ("What the
review found", at the end). One run has measured the prototype since its repairs and on the engine of 0.3.0 (2026-12-27, below), with two of its
seven jobs red, and none since the lab was mended after it.

## Method

`.github/workflows/standins-spike.yml` builds the lab build and the release of the same commit, and runs seven jobs
(`lab/android10-dns/b-job.sh`), each on an emulator of its own: CI's pinned Android 10 image, four cores, 4 GB. The DNS
lab, the WireGuard lab's kernel peers and the project's own apps stand for the network and the apps.
`lab/android10-dns/b_check.py` judges each run by criteria written before it; those corrected after run 51026981333 (below)
judged its files a second time, and the results here are theirs. The experiments keep the numbers of the prototype's plan.
GitHub's emulators are slow and uneven: a time here is a comparison of A and B in one job, never a phone's.

| Job | What it answers |
|---|---|
| first-byte, breakage | 4, the time to the first byte, on five ways |
| breakage | 5, what breaks, and the gate per lookup |
| restart | 6, the engine and its process restarted; 7, the tunnel stopped |
| reconnect | 10, the tool reconnecting and what goes in plain; 11, the CPU |
| memory, memory-no-huge-pages | 11, a full map beside the release build measured in the same job |
| strict | Android's Private DNS in strict mode, its provider at a public address |

## Results, run 51026981333

**The jobs.** Seven passed; `memory` failed, by Android's image and not by B: the release build, which carries nothing of
B, read 37.3 MB with the service alone (35.0 to 39.0 over five cycles) against its budget of 36.

**Memory.** Android 10's image sets its kernel's transparent huge pages to "always". The same release build, in MB:

| | Huge pages always | never |
|---|---|---|
| The release alone, median (range) | 37.3 (35.0 to 39.0) | 27.2 (23.7 to 28.3) |
| Its live native memory | 22.5 to 22.8 | 22.2 to 23.1 |
| A full map adds to the footprint, median: at once, once freed pages were given back | +0.8, +0.6 | +0.8, +1.2 |
| Live memory from 1,024 to 4,096 names, by name | 300 bytes | 259 bytes |
| Release and full map | 38.1 | 28.4 |

- Huge pages cost 10 MB at the median for the same live memory. They are not what makes one process differ from the next:
  the release's five cycles spread by 4.0 MB with them and by 4.6 without, the lab build's by 6.8 and 7.5.
- **The cap of 4,096 names is settled:** a full map is about 1.0 to 1.2 MB of live memory (274 bytes a name on a computer),
  and the sum is 7.6 MB under the budget without huge pages. The worst process of each, added, reads 30.1.
- **The reason first given for lowering it is not.** On 2026-12-11 the old cap of 16,384 names added 6.5 MB and passed the
  budget, on an image whose huge pages alone nearly fill it. By its live size, 4 to 5 MB, it would fit without them. The
  lower cap stays because it costs nothing seen: the most names any run held was 32. *Since then:* 0.2.2 keeps 16,384 names,
  a quarter of them an app's at most (ADR 0038, as amended on 2026-12-24), so that a full map is both rooms, 18,432 names, which the
  next run measures.

**CPU.** Six rounds of A and B in turn on one process, in ticks of 10 ms: 300 connections, B 262 and A 263 at the median;
200 MB downloaded, B 1,953 and A 1,985. No rise. The rounds of connections spread from 208 to 296, so a rise under about
15 % would not have shown there; the downloads' spread 9 %. The last run made ten rounds.

**The first byte,** median of 20 tries, in ms:

| Way | A name used before, A and B | A new name, A and B | Of it the connection, A and B |
|---|---|---|---|
| Directly, by the oblivious way | 8, 8 | 92, 95.5 | 1, 15 |
| Directly, by the default tunnel's server | 5, 5 | 16.5, 15.5 | 3.5, 3 |
| Directly, the oblivious way censored | 22.5, 13.5 | 15, 30.5 | 2, 8.5 |
| In a tunnel | 5, 6 | 16, 14.5 | 2.5, 1.5 |
| Through the tool | 10.5, 11 | 80.5, 91.5 | 2, 2.5 |

- B's own cost is in the connection, where it asks the name again when nothing kept it: +14 ms at a new name on the
  oblivious way, +6.5 on the presets, none where the way keeps the answer. The rest of each difference is the lookup
  before it, which A and B make alike, and the runner's unevenness.
- On 2026-12-11 the oblivious way's second lookup cost 44 ms, on another computer.

**What breaks.** TCP, UDP, a WebView and a tunnel's two names of one address answer as under A. B's two known gaps showed:
of two names of one address on one app socket directly, one is refused and counted; `ping` by name had no answer under A
either, so it says nothing here.

**The gate per lookup.** On each way, an app's own lookup, from its own socket, kept A's way, and a fetch by name at once
after it got its stand-in and its answer. The first gate would have turned B off for that minute.

**Restart.** Over a handover, a change of addresses, the network part's process killed and ADR 0047's clear, no try failed
under A or B. The count of flows to a stand-in the map had lost read 0, and would have read 0 whatever happened (below).

**The tunnel stopped.** One try under B went to a stand-in already without a tunnel and timed out; the next, 2.1 s after it
began, had the real address. Under A none failed. Java's cache holds an answer 2 s, so that is the most an app on it can
meet, and this run met it; that of 2026-12-11 did not.

**The tool.** It reconnected in all five cases, and the names in plain were A's: the tool's own alone, only while
censored.

**Strict Private DNS.** Under B Android looked up its provider's name, got a stand-in, and opened three connections to it
on port 853, none refused; names resolved by the provider. Under A the same, at the provider's own address.

**The network part's process killed** (for the decision on its restart, which is not this spike's): Android's always-on
had not started it within 15 s, in both tries here and both of 2026-12-11; the harness started it 18 to 19 s after the
kill. The app's fetches went out directly meanwhile, all answered.

## The last run, 51161379836

On the encrypted resolver's transport of 2026-12-22 and with the network part's small pages (`docs/network-memory.md`).

**The first byte,** median of 20 tries, in ms; the bar is one more lookup on that way for a new name, 5 ms for a used one:

| Way | A name used before, A and B | A new name, A and B | Its bar, over A | Of it the connection, A and B |
|---|---|---|---|---|
| Directly, by the oblivious way | 16, 17 | 97.5, 147 | 84.5 | 6, 49 |
| Directly, by the default tunnel's server | 10, 11 | 47, 30.5 | 28 | 11.5, 8 |
| Directly, the oblivious way censored | 13, 11 | 13.5, 13.5 | 15 | 2, 4.5 |
| In a tunnel | 10, 11 | 27, 37.5 | 19.5 | 4, 9 |
| Through the tool | 19, 20 | 38.5, 33 | 24 | 12, 10.5 |

- **B's one real cost stays the oblivious way's second lookup at a new name:** +49.5 ms here, +43 of it in the connection.
- In the second run a new name with the oblivious way censored read 56.5 ms over A's, past its bar of 19. This run has +0 on
  the same code of B's: that was read as the runner's unevenness. One pair of 20 tries cannot tell the two apart by itself.
  *Since then:* the measure itself had a part in it (below, "The first run on 0.3.0's engine").

**The image's apps** ran under B, directly and with an app through the tool: 98 lookups of Android's own resolver were B's and
none A's, beside 11 connections the apps opened after lookups of their own, which kept A's way. YouTube and Maps are refused by
their servers under A too, so this says that the gate holds beside real apps, not that each of them works.

**Strict Private DNS after the clear.** With the map cleared and Android's connection to its provider cut, Android opened five
more to the address it held, none refused, and a fresh name resolved over it, under B as under A.

**Memory.** Without huge pages, which judges the cap: the release alone 27.2 MB, a full map +1.34, together 28.5 of 36.
With them the release is within its budget too now, 32.2 MB, since the network part asks for small pages: with a full
map 33.1. A name takes 290 to 349 bytes of live memory.

**CPU,** ten rounds each: 300 connections, B 205.5 ticks and A 192.5 at the median (+6.8 %, p 0.12); 200 MB downloaded,
1,430 and 1,415 (+1.1 %, p 0.46). No rise shown; the rounds of A alone spread from 166 to 246.

**Restart and stop:** the job's criteria were met; the count of lost stand-ins says nothing here either (below). The
tunnel stopped, B's longest time without an answer was 3.2 s and A's 1.1 (the bar 4), by Java's cache of 2 s, as before.

## What was wrong in the runs' own scripts

1. The image's apps were skipped: the check for a working resolver did not know the answer `doh-target`, which is what
   answered on GitHub. The checker only noted it. It now fails a run without them.
2. The step after the clear showed nothing: other apps' lookups kept Android's connection to its provider open, so no new
   one met the cleared map. The lab now cuts that connection, and a run without a new one fails.
3. Recovery was read as the first answer after the stop's command, which still came through the tunnel (90 ms). It is now
   the longest time without an answer, and both kinds of address must have been seen.
4. The bytes a name takes were read from an empty map, while the process still freed parts of its start: 170 and 238. They
   are read from 1,024 names on.

## What the review found (2026-12-23)

One review of the unit, on the code and on trials beside the engine's tests. What it changed here:

- **The count of lost stand-ins** missed every one that the route itself refused, was read right after the event and not after
  the tries, and began at 0 in a new engine. It now counts where any route refuses one, and is read at the tries' end.
- **The checker passed five broken runs:** a chained app dialled directly by the engine; every fixture failing under A and B
  alike; the image's apps given no stand-in; lookups refused by a full map; and a map empty after every event. Each is now an
  expectation, broken once in its self-test. For the first, the test tool's own log is read, and the DNS lab answers the names
  under `far.b-lab.test` with an address that nothing has, while the tool's map knows their server.
- **The prototype itself** told an app names that other apps had looked up; followed a public
  name to a local address; let one app's lookups fill the map for every other, chained apps on every Android version
  among them; and never tried a name's second address. The ADR says what it does now, and what is left.
- **The next run may fail where the last one passed:** Java holds an answer for 2 s, so over the clear or the process's
  death a try may meet a stand-in that is gone, be refused and be answered at the next. The criterion was written before
  any run and stays; if it fails so, what it should be is a decision, not a repair.

**On the engine of 0.3.0 (2026-12-27).** 0.2.2 gave each chained app stand-ins of its own (ADR 0038, as amended on
2026-12-24), so the prototype's names now have a room beside those, are no app's own, and take none of the chain's over. Its
way also keeps what the engine learned since: a connection whose ends another socket took meanwhile goes nowhere (ADR 0044, "A
port an app lets go"), one that Android names no app for keeps to the default tunnel on the local network, and with "Only
Oblivious DoH" no name of no known app's goes into a tunnel. Each has a test; none has been run on Android. The lab fills both
rooms as they are now, which the debug build's own switch had refused since the review's repairs.

## The first run on 0.3.0's engine, 52082536132 (2026-12-27)

Five of its seven jobs passed. The other two:

- **A new name with the oblivious way censored: B 31.5 ms, A 6,** past the bar of 10. The two were not measured alike. The
  app's tries began as Android started it; A's first lookup waited the censored ways out, so that its other 19 ran on a quiet
  device, and B's 20 ran in the app's first moments. In the run of 2026-12-11, whose tries are kept, A's second began 11.5 s
  after its first and B's 15 ms after. In all four runs on GitHub, A's own connections were quicker in this case than at new
  names on any other way (1 to 4 ms against 4 to 55, at the 90th percentile), though they are the same work. The engine adds one
  lookup there and, with the censored ways held, no wait [test]. That the app's start is what slows B's tries is inferred: the log had no try's own times.
  Every case's tries now begin 5 s after the app's screen was made, the checker asks for it, and the log has each try. So the
  earlier numbers of this one row, here and in the ADR, hold more than B's own cost.
- **One of A's 40 downloads was not answered,** with B off, so it says nothing of B; why is open (`docs/ci-flakes.md`).

**The native library** for arm64, built as a release with the prototype in it: 2,103,760 bytes, 6,608 over its budget of
2,097,152. The same commit's release without it has 2,041,432, so the prototype weighs 62,328.

## What stays open

- **What only the A40 can tell** (`lab/android10-dns/A40.md`): which real, current apps break, since the image's YouTube
  and Maps are refused by their own servers under A too; how many names a phone's day holds and how often two of one
  address meet on one socket; whether UID 1051 asks anything on Android 11; the memory and the CPU on a phone, whose
  kernel may treat huge pages otherwise.
- **What neither can:** Chrome past its first screen, whose terms are the maintainer's to accept, and with it Local
  Network Access; Android 10 itself on a real phone; names with IPv6 addresses alone, which no run met.
