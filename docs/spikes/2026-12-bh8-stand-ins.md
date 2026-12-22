# Spike: stand-in addresses for the lookups Android 10 names no app for (BH8, December 2026)

Option B of [ADR 0058](../decisions/0058-lookups-android-names-no-app-for.md)'s point 9: does it hold, on Android 10, what
its design promises, and at what cost ([ADR 0065](../decisions/0065-stand-ins-for-lookups-android-names-no-app-for.md),
proposed)? "A" is what ships today, "B" the prototype, behind a build feature that only the lab's debug build turns on.

**Status: run on 2026-12-11 and 12 on one local emulator, and on 2026-12-22 on GitHub's (run 51026981333 at e832d8d5),
with the gate per lookup, the cap of 4,096 names and the rule for strict Private DNS.** The second settles the cap, the
CPU, the gate on the project's own apps, and that strict Private DNS works under B. Two of its jobs were green over a part
that had not run (below): the image's own apps, and strict Private DNS once the map was cleared. Both are corrected and
wait for a run, on which every time must be read again too: the encrypted resolver's transport changed on 2026-12-22,
under every lookup. The A40 has not run.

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
  lower cap stays because it costs nothing seen: the most names any run held was 32.

**CPU.** Six rounds of A and B in turn on one process, in ticks of 10 ms: 300 connections, B 262 and A 263 at the median;
200 MB downloaded, B 1,953 and A 1,985. No rise. The rounds of connections spread from 208 to 296, so a rise under about
15 % would not have shown there; the downloads' spread 9 %. The next run makes ten rounds.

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
under A or B, and no flow met a stand-in the map had lost.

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

## What was wrong in the runs' own scripts

1. The image's apps were skipped: the check for a working resolver did not know the answer `doh-target`, which is what
   answered on GitHub. The checker only noted it. It now fails a run without them.
2. The step after the clear showed nothing: other apps' lookups kept Android's connection to its provider open, so no new
   one met the cleared map. The lab now cuts that connection, and a run without a new one fails.
3. Recovery was read as the first answer after the stop's command, which still came through the tunnel (90 ms). It is now
   the longest time without an answer, and both kinds of address must have been seen.
4. The bytes a name takes were read from an empty map, while the process still freed parts of its start: 170 and 238. They
   are read from 1,024 names on.

## What stays open

- **The next run on GitHub:** the image's apps (YouTube, Maps, Google's services, the Google app's own lookups beside
  B's); strict Private DNS over a connection made after the clear; every time on the new transport.
- **What only the A40 can tell** (`lab/android10-dns/A40.md`): which real, current apps break, since the image's YouTube
  and Maps are refused by their own servers under A too; how many names a phone's day holds and how often two of one
  address meet on one socket; whether UID 1051 asks anything on Android 11; the memory and the CPU on a phone, whose
  kernel may treat huge pages otherwise.
- **What neither can:** Chrome past its first screen, whose terms are the maintainer's to accept, and with it Local
  Network Access; Android 10 itself on a real phone; names with IPv6 addresses alone, which no run met.
