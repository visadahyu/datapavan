# The network part's memory

Status: built in W9 part 4 (2026-12-02), on the plan the maintainer approved and its audit's twelve findings, and
fixed after its review round (2026-12-03). The budget is 36 MB of footprint, set by the maintainer on 2026-12-03 from
the series below: about 1.25 times the median with the screen open (28.2 MB), and over Android 17's 33.1 MB with 16 KB
pages.

## What is measured

Datapavan Advanced's release build, as users get it (R8, the optimised Rust library), on CI's emulator and the
local `dp-api35-ci`, which has CI's emulator build and hardware (`scripts/verify-network-release.sh`, CI's activity
shard), and on a real phone (`scripts/network-memory.sh`). The network part runs in its own process,
`org.visadahyu.datapavan.advanced:network`; its screen, "Now" and the VPN service live there.

- **The measure:** the private footprint, Private Dirty + SwapPss Dirty of `dumpsys meminfo -d`'s TOTAL line: the
  memory that is the process's own and that no other process would free. Private Clean is file-backed and reclaimable,
  and pages swapped to zram leave USS, so neither is budgeted (the field's practice: Chromium's private memory
  footprint). PSS, Private Clean, RSS and the App Summary's parts are reported beside it. Where the kernel keeps no swap
  PSS, dumpsys names the column "Swap Dirty", and that is read in its place; Android 11 (the A40) and 15 print "SwapPss
  Dirty".
- **The points,** in each cycle:
  - `open`: the network screen open, 5 s after it showed "Turn off" (its first frame drawn), and once the network
    process's Java heap has settled, by a bounded wait that says what it waited for ("The wait at `open`" below);
  - `alone`: the service alone, 60 s after the screen closed, unforced. The read 15 s after it, as the check took it
    until W9 part 4, caught a passing peak: by then the garbage collector had turned 4.7 MB of the Java heap and 2 MB of
    `.art` pages from dirty to clean, and on the former 2 GB AVD the native heap gave 5 MB back only between 15 and
    60 s. On the 4 GB AVD those 5 MB stay until the forced trim (the record below). Since 2026-12-26 it is read once none
    of the resolver's threads is left ("A name asked before the read" below);
  - `load`: 5 s after a fixed workload ends, with "Now" open: 16 connections at once from the shell, through the
    tunnel, to the check's own test server, 4 MB each, 64 MB in all. Every flow must bring its whole answer, and each
    flow's bytes and time are kept in `workload.tsv`;
  - `after`: 60 s after "Now" and the network screen closed, once the workload ended, and as `alone` once none of the
    resolver's threads is left;
  - `trim`: 10 s after a forced `am send-trim-memory <pid> RUNNING_LOW`, reported apart with the command's own words
    and never gated. The app handles `onTrimMemory` only from `TRIM_MEMORY_UI_HIDDEN` up ("Freed pages given back"
    below), so the forced `RUNNING_LOW` still shows what Android's own trim could free, a best case no phone promises.
    What the Java heap loses between `after` and `trim` is by all appearances not the trim's: `dumpsys meminfo` has the
    app collect its heap once the figures are taken (AOSP's `ActivityThread.dumpMemInfo`), so the read at `after` frees
    it (1.2 MB of its regions in the median, 1.9 in the cycles of "A name asked before the read", 2026-12-26).
- **The audit's process,** whose code pages the network process shares: at `alone` and `after` its screen is in front
  and its process alive, read with `pidof`, and recorded in `audit.tsv`; a cycle in any other state fails.
- **Five cycles,** each from a force-stop; the medians across them and their spread (range and MAD). One process read
  three times would not reduce the noise between runs.
- **Screen-open bursts:** in 6 of the baseline's 50 cycles the screen's start held about 30 MB more of freed Java heap
  (57 to 63 MB at `open`, against 27 to 29): freed Java heap of the network part's start, and a look at 5 s came before
  ART gave the pages back (BH1; "The screen-open bursts' cause" below). Since the wait at `open`, a burst is left only
  where the heap still holds them when the wait ends (steady, or at its bound). A cycle whose `open` reads more than 1.5
  times the run's median at `alone`, and whose Java heap still held more than 2 MB beyond its size when the wait ended,
  is such a burst (the ratio was 1.0 to 1.2 otherwise, 2.2 or more in a burst). The heap's part of the rule is of
  2026-12-26: since the app gives its freed pages back, `alone` is 8 MB lower and an ordinary cycle's ratio 1.48 to 1.61
  on Android 15, so that by the ratio alone two ordinary cycles were thrown out and run again in each of 29 runs. On an
  emulator a burst's cycle runs once more, at most two a run, and the cycle run in its place is kept whatever it reads;
  `reruns.txt` and the verdicts say which, and `reruns.tsv` keeps the burst's reads. The reference is the run's median at
  `alone`, not the other cycles' median at `open`, which three bursts of five would make a burst itself. Not on a phone,
  whose screen-open holds its GPU's buffers too (the A40's is three times its `alone`) and whose verdicts gate nothing.

The results of a run go to `build/network-memory/<time>-release/`: `cycles.tsv` (every value), `summary.tsv`,
`report.md`, `verdicts.txt`, `audit.tsv`, `trim.txt`, `workload.tsv`, `quiet.tsv` (the looks before `alone` and
`after`), `reruns.txt` and `reruns.tsv` when a cycle ran again, `env.tsv` (the commit, the APK, the image's
`ro.build.fingerprint`, the emulator's version, read from the SDK
emulator's `source.properties` (`Pkg.Revision`, `Pkg.BuildId`) or else from `emulator -version`, with the first lines
of both as `emulator_said` when it could not be read, the device's memory and screen), every
dump, and the names of the process's threads at each (`dumps/cycle<N>-<point>.threads`). CI writes the report and the
verdicts to the job's summary and keeps the folder as the artifact `network-memory` for 90 days.

### A name asked before the read

2026-12-26, after CI run 51879649557, where the return after the load failed with `after` 3.4 MB over `alone` in two of
the five cycles and 2.9 in a third, on code whose next run passed. Read from the kept dumps of 29 runs since 2026-12-24
(Android 15, 203 cycles; the same on 12 and 14, 160 cycles).

**What it is.** `after` stands 1.3 MB over `alone` in a quiet cycle (0.8 to 1.8) and 2.9 (1.8 to 3.6) where the network
process had just been at work for something outside it. Four parts rise together, against the quiet cycle's medians: the
thread stacks by 0.6 MB, the native heap by 0.5, the Java heap's regions by 0.5 and its large objects by 0.1; 0.3 MB of
the Java heap's rise and 0.4 of the native heap's are live. All 22 cycles that rose by 2.6 MB or more are of this kind.

- **From outside:** every cycle starts the process anew, three minutes after the last, but the work comes by the phone's
  clock: in 18 of the 22 cycles read between 1,000 and 1,100 s of uptime, in none of the 24 between 1,200 and 1,300 or the
  30 between 1,700 and 1,900, and again from 1,900 s on. So the cycle's place in the run goes with it (the first, sixth and
  seventh), and the workload's speed, the runner's and the time between the reads do not.
- **For a minute:** where the stacks were high and the heap had been collected since, so that the work was some 55 s old,
  the stacks fell by 0.3 to 0.5 MB in the next 10 s in five cycles of eight.
- **By the code** that is a name asked through the encrypted resolver: `Exchanger`'s threads (`network-dns`, a cached
  pool) end 60 s after their last exchange, the TLS connection is closed after 60 s idle, OkHttp's own threads a minute
  after that, and what a handshake leaves in the Java heap stays until the next collection. No other pool of the process
  that works with the screens closed keeps its threads for a minute and then ends them. The dumps name no thread, so this
  last step is read, not seen; nor do they say which app asked. Since then each read keeps the names of the threads.

It is no leak: it does not grow with the cycles or the load, and goes within two minutes, what the heap holds uncollected
at the next collection. Only the stacks of the pool's idle threads could go sooner without giving up the connection that
the next name uses, by a shorter life of those threads; that is not built.

**What the check does.** The return after the load compares two reads of one process, so both are taken in one state. After
the 60 s, the threads' names are read from `/proc`, which runs nothing in the process:

- none of the resolver's threads: read;
- some, up to 65 s after the close: their last exchange may have ended before the app gave its freed pages back, 5 s after
  the close, which then took what it left: look again each second, and read once they have ended;
- some still at 65 s: an exchange came after the give-back, and nothing has collected what it left. The network screen is
  opened and closed again, as a user does, the app gives its pages back again, and the read comes 60 s after that; at most
  three times a read and six a run (about 70 s each), then it is read as it is, with a warning.

No cycle is left out for what it reads, no bound moved, and between the close and the read nothing frees memory but the
app's own give-back. Every look is in `quiet.tsv` and the report. On a phone, whose apps ask names all the time and
whose verdicts gate nothing, the screen is not opened again. A list with no thread in it fails the run on an emulator, and
a run whose `open`, just after the start's own work on those threads, shows none of them warns that the wait is blind.

A leak still fails: with the first five cycles of the 29 runs, whose dumps were raised at `after`, none is red as it is, 27
are with 1.5 MB a cycle more, and all with 2 MB; and a leak of the resolver's own threads ends in the warning and the high
read (the self-tests). What remains is the minute after that, with the connection and OkHttp's threads: 2.0 MB over
`alone` (1.0 to 2.3), under the bound of 2.6. At `alone`, by its stacks, most cycles hold the same from the start's own
exchanges.

### The wait at `open`

BH1 (2026-12-13), with its review's fixes (2026-12-15). From 5 s after the screen showed "Turn off", the network
process's `dumpsys meminfo -d` is looked at every 2 s, and its Java heap's `held` read: the Dalvik Heap row's Private
Dirty less its Heap Size. Over 0, it is pages the collector freed and ART has not yet given back; under 0, how far the
heap's dirty pages are under its size (a settled heap on Android 15 reads about -7 MB, on 11 about -5.5, on 17 0 to -4).
The wait ends at the first of:

- **settled:** `held` at most 2 MB;
- **steady:** `held` fallen less than 1 MB since the look 4 s or more before it, so at the third look at the earliest:
  what a heap holds that ART does not give back with the screen open (none seen yet);
- **its bound:** 60 s from the screen's start (`NETWORK_MEMORY_OPEN_WAIT_S`, whole seconds, for a try of the bound
  only; any other value stops the script).

Each look goes to `open-heap.tsv` (the cycle, the seconds, the heap's rows in KB, the decision), and the first look's
dump stays as `dumps/cycle<N>-open-first.txt`. `report.md` lists every cycle's first look and its read (`held`, its
large objects and regions, the seconds and how the wait ended). The verdicts say which cycles waited, and warn, on CI's
page and at the top of its job summary too, when a wait ends past 15 s or a first look holds more than 30 MB: the
start would then free more, or ART give it back later, than it did when this was built. They never fail on how many
cycles waited (CI's run of 2026-12-13 had bursts in 5 of 7 cycles; such a gate would bring the flake back). A dump
with no Java heap's row is a defect of the reading: it fails the run on an emulator, and on a phone, whose verdicts
gate nothing, the read goes on at 5 s and the verdicts say FAIL for it.

**Its numbers.** The margin of 2 MB is above every heap read without a burst on Android 15, 11 (after its return)
and 17 (0 or under) and under every burst's `held` (12.6 MB or more, Android 11's; 21.9 to 23.6 MB on 15). A settled
heap on 15 reads about 7 MB under its size, so the margin accepts up to about 9 MB of pages not given back there;
that has not mattered where measured, since the return came all at once, from the burst's `held` to under 0 by the
next look. The steady rule's 1 MB in 4 s: every return measured had come by the second look (7 or 8 s), on both
versions, and a heap that holds would otherwise wait out the bound. The bound of 60 s is reached only by a heap still
falling by 1 MB or more every 4 s, never seen; it would cost at most 55 s a cycle, about 6.4 minutes for five cycles and
two re-runs, against the activity shard's bound of 50 minutes.

**What it costs, by version.** Measured with the wait on Android 15 and 11, and read from the first look's dumps of the
earlier runs on 10 and 17:

- **Android 15** (`dp-api35-ci`, CI's): a cycle without a burst is read after one look, a `dumpsys` (about 1 s) later
  than before; one with a burst, 2 s and a look more. In BH1's three runs of 2026-12-13, 5 of 15 cycles waited, each
  to 7 s; in the run of 2026-12-15 none held a burst at 5 s.
- **Android 11** (`dp-api30`, RSR1.240422.006): every cycle held 12.6 to 13.2 MB at 5 s, in F.2's 14 cycles of
  2026-12-09 and in this unit's 20; this is a burst of every cycle, not what the heap holds: in each of three cycles of a
  probe that looked every 2 s to 61 s, it was given back by 7 s (24.4 MB of dirty Java heap to 4.7) and the heap stayed
  5.4 to 5.9 MB under its size to the end (`build/network-memory/20261215T072541Z-open-heap-probe-api30/`, local, with
  its script). The review of 2026-12-15 had read it as steady, from reads at 5 s only. With the wait
  (2026-12-15, the record), each of five cycles waited to 7 or 8 s and read 28.5 to 29.0 MB at `open`, against 49.1 to
  49.7 MB in F.2; no cycle was then a burst by the rule, where each of F.2's two runs ran two cycles again. So on 11 the
  wait costs about 2 s and a look a cycle, and saves the two re-runs (about 6 minutes a run).
- **The A40** (Android 11, a phone): 13.4 to 13.5 MB held at 5 s in each cycle of 0.2.1's run, probably the same
  return, not yet measured with the wait. From 0.2.2 on its `open` is read once the heap has given the pages back or
  holds them steady, at about 7 s if it behaves as the emulator does, and then reads less than before at that point of
  its series; the record says so beside each release.
- **Android 10** (F.2, QSR1): 1.1 to 5.7 MB held at 5 s in 4 of 10 cycles, the other six 0 or under; those four wait
  until given back or steady, not yet measured.
- **Android 17** (`dp-api37-16k`): 0 or under in all 20 cycles of F.2 and 0.2.1's runs: read at once.

**Seen on 2026-12-26:** a look has the app collect its Java heap, as every `dumpsys meminfo` does (above). So "given back by
the next look" is, at least in part, the look's own doing, and how long a heap would hold the pages with nobody looking is
not measured by these numbers. The read at `open` is what it was: the heap once collected.

**The baseline is still like for like.** It was read at 5 s without the wait. A cycle without a burst is now read at
the same moment, after one more `dumpsys` (about 1 s), and the median of five was not moved by the baseline's 6 bursts
in 50 cycles; BH1's runs read 26.2 to 26.6 MB at `open` against its 28.2, as 0.2.1's signed release did without the
wait (25.8). A median at `open` below the baseline is no reason to lower it on the wait's account.

## The gates

`scripts/network-memory.py gate`, on the medians:

1. **The budget:** the footprint at `open` and at `alone` within `NETWORK_FOOTPRINT_BUDGET_MB` (36, the
   maintainer's number of 2026-12-03, kept on 2026-12-19 when the app came to give its freed pages back once its
   screens close: «پاکسازی در اپ», "Freed pages given back" below). At `open` it is gated on CI's image alone, the
   image the baseline was taken on, and reported on any other (the maintainer, 2026-12-09, «فقط تصویر CI»). The
   screen-open point reads how the runtime keeps the screen's pages, which differs by Android version: in F.2's runs of
   2026-12-09, `open` read 38.1 MB on
   Android 10 and 49.3 MB on Android 11, where ART held 24.8 MB of the Java heap's pages dirty for a heap of 12 MB, about
   6 MB of it live, as on 10 and 17. Those reads were at 5 s: on Android 11 the pages were given back by 7 s (BH1, "The
   wait at `open`" above), and with the wait `open` read 28.9 MB there. `alone`, the service's own lasting memory, is
   gated on every image: 33.9 and 29.8 MB there. Without a baseline both are gated.
2. **The return after the load:** 60 s after it, the footprint no more than 15 % over its value before it (the median of
   each cycle's `after` minus its `alone`). Neither the plan nor its audit set a number for this gate (the audit's
   finding 5 says to gate the return); 15 % is the builder's, over the ten runs' 1.8 to 8.3 %.
3. **The baseline** (`scripts/testdata/network-memory-baseline.tsv`): the footprint at each of the four unforced points
   fails when its median rises over the baseline by more than max(10 %, 3 × MAD), the MAD (unscaled) taken from the
   runs that set the baseline. A median as far below it says to lower the baseline, in a commit that says why (the
   ratchet). PSS is reported against its own baseline row and not gated.
   - The baseline is compared only on the image, emulator and device it was measured on (the fingerprint, the
     emulator's build, the memory and the screen, each kept with it). On another one it is not compared, and the
     verdicts say so: "baseline not compared at open, alone, load, after: the fingerprint differs from the baseline's
     (…)". A new image is not a regression, so this does not fail.
   - A value of these that could not be read ("unknown", or nothing) fails the check: it is a defect of the
     measurement, since nothing then says whether the baseline applies (the review of 2026-12-03, critical 1, where CI's
     emulator printed its version on a line the check did not read, and the baseline compared nothing).
   - The release check's last line says the memory "holds to its baseline" only when every point was compared and
     passed; otherwise it names what was not compared and why.

The emulator's build is pinned in ci.yml (`emulator-build: 16970787`, Android Emulator 37.3.10) to the build the local
`dp-api35-ci` runs, and the local AVD has CI's hardware: the `pixel_7` profile (1080 × 2400 at 420 dpi, a Java heap of
228 MB), 4096 MB and four cores; `scripts/emulator-shards.sh` resizes only an AVD whose display is not CI's. The system
image was not pinned until BH1's unit 3: on CI it was the SDK's newest of its line. Since then it is pinned by its
revision (`scripts/emulator-images.tsv`: Android 15's google_apis x86_64 image, revision 9, the baseline's
`AE3A.240806.043/12960925`), and the AVD boots that revision whatever sdkmanager fetched (`scripts/emulator-image.sh`).
The activity shard also runs on Android 10, 12 and 14 in CI's versions lane, whose images are not the baseline's:
there the baseline is not compared, and the budget gates as on any image other than CI's (above); the run says so in a
notice, not in the warning that asks for a new baseline, which stays for Android 15's image. CI's first run with the measure (46981266974, 2026-12-02)
ran the baseline's image (the same fingerprint) and device, and read what this computer reads: 27.9, 25.9, 31.7 and
26.7 MB at the four points, against the baseline's 28.2, 25.8, 31.1 and 27.2. So while the image is the same, the one
baseline gates both CI's activity shard and the local `dp-api35-ci`. (That run compared nothing: its emulator's version
was not read, as the bullet above says.)

### A baseline not compared

On CI, "baseline not compared" means that the system image (or the emulator, or the device) has changed since the
baseline was measured, most likely a new revision of the android-35 image. The job does not fail on it; it puts a
warning on the run's page and a line at the top of the job summary, and from then on only the budget and the return
gate CI's memory, until the baseline follows the image. Before the next merge:

1. Read the warning's fingerprint and check that `dp-api35-ci` runs the same image (`sdkmanager` updates it; `adb shell
   getprop ro.build.fingerprint`), or update it.
2. Ten runs of main on that image, one emulator at a time: `scripts/emulator-shards.sh --alone
   activity:verify-network-release.sh`, each run's `build/network-memory/<time>-release/` kept.
3. `python3 -I scripts/network-memory.py baseline <the ten folders> --commit <main's commit>`, written under the
   file's header in `scripts/testdata/network-memory-baseline.tsv`, in a commit that says why (the new fingerprint, and
   the old and new rows).

A value that could not be read is fixed in the reading, never by a new baseline.

### The signed check

The signed release is checked on this computer (RELEASE.md step 7), on `dp-api35-ci`, by two gates, and both apply:

- **Absolutely:** `scripts/verify-signed-release.sh <directory> advanced` first runs `verify-network-release.sh
  --signed` on the signed APK, which gates its memory by the budget and the baseline, as on CI (the baseline is this
  computer's `dp-api35-ci`, CI's emulator build and hardware).
- **Relatively:** then `scripts/network-memory.sh --compare` measures the signed APK against the same commit's unsigned
  release from `to-sign-advanced/`, which must hold the same files, in turn on the same emulator, A B B A, five cycles a
  block, each block from a fresh install. It catches what the files check cannot see, such as the signing block or the
  alignment, and what the baseline's spread hides.

The relative gate (`scripts/network-memory.py compare`, the review of 2026-12-03, major 2):

- At `open`, `alone` and `after`, B's (the signed) footprint against A's by an exact one-sided rank-sum
  (Mann-Whitney) p-value: the share of every split of the 20 cycles into two groups of 10 whose B rank sum is at least
  the one seen, ties at mid-ranks.
- The three p-values are adjusted by Holm's method, so that the chance of any false failure in the run stays within
  5 %. A point fails when its adjusted p is at most 0.05 and B's median is at least 5 % over A's: half the 10 % rise the
  gate is built to catch, so that an offset under 5 % of a block's own (a fresh install, the emulator's state) never
  fails it.
- At `open` each side's screen-open bursts are left out of the test, unless that would leave fewer than half its cycles:
  a rise that most cycles show is a rise, not a burst. The `--compare` blocks do not run a cycle again.
- `load` is reported and not gated here. Its cycles spread too widely (an SD of about 2 MB within a run, against a 10 %
  rise of 3.1 MB) to catch a 10 % rise in 9 runs of 10 with any block size that fits a release day: gated beside the
  other three, with five cycles a block, a 10 % rise there would be caught in about 72 runs of 100 (resampled). The same
  signed APK's release check gates it against the baseline (a rise over 4.4 MB, its threshold by the MAD), just before.
- The rank-sum reading follows ADR 0053's speed work, which read its before and after runs with a rank test and "each
  median after beyond the before runs' spread", with no threshold; the exact p-value, Holm's correction and the 5 %
  least rise are this check's own.

Its false failures and its power, resampled from the baseline's 50 cycles (below), set the five cycles a block: with
four, a 10 % rise at `after` is caught in 89 to 93 runs of 100; with five, in 97 or more, and identical builds fail
about 1 run in 100 or fewer. A run takes about 65 minutes (the record).

**`profileable`** is refused in every release gate: `check.sh android` reads Basic's and Advanced's release APKs and
bundles, `scripts/release-build.sh` the Play edition's bundle, which only it builds, `scripts/release-rehearsal.sh` the
signed APK, and `verify-network-release.sh` the APK it measures. A diagnostic variant for heapprofd may be profileable;
its numbers are never the release's. None was needed: `dumpsys meminfo -d`, `showmap` and `smaps_rollup` on the
emulator found the cause (below).

## The real phone

```sh
ANDROID_SERIAL=<serial> NETWORK_TEST_HOST=<this computer on the phone's Wi-Fi> scripts/network-memory.sh --signed <apk>
```

The same points and cycles on a phone, Advanced's release installed in place of the Advanced there (uninstalled before
and after, with its log), nothing else touched; before every input the script reads the call state and sends nothing
during a call. It reads `dumpsys meminfo -d` only: no `showmap`, which needs root on a user build. Perfetto's
`process_stats`, which the audit's finding 10 named for the A40, is not used either: `dumpsys meminfo -d` already gives
the footprint and its parts there, and a trace would need Perfetto's `trace_processor` on this computer, a download. It
needs "Stay awake" (Developer options, the screen kept on while charging) and refuses to start without it; it never
changes it. The verdicts are reported, not gated: the budget and the baseline are the emulator's.

The phone reaches this computer's test server on its Wi-Fi, at ports 8790 (TCP) and 8791 (TCP and UDP). When it cannot,
for whatever reason (the script asks the server for a ping and does not know why it got none), the load and after-load
points are left out and the run says so. On 2026-12-03 the maintainer opened this computer's firewall on `wlp15s0` for
the A40's address, TCP 8790 to 8791 and UDP 8791; the rule names the address, which DHCP may change (`adb shell ip -4
addr show wlan0`), and opening it again needs sudo, so it is the maintainer's.

The workload runs from the phone's shell with toybox's `nc`. Toybox 0.8.3's netcat (Android 11) half-closes the
connection once its input ends, and when the server's close then arrives with the flow's tail still unread, it can quit
before it has read it all (its loop, as recalled and not read here, reads one more block and stops on the hang-up). On
the A40, `printf … | nc` lost 1,144 to 46,032 bytes at the end of 14 of 96 flows with the tunnel off, and 1 of 96
with it on; with the input held open until the flow ended, none of 32 with the tunnel off and none of 48 with it on
(2026-12-03). So each flow's input stays open until its own flow has ended; `nc -W 60` ends a flow that brings nothing
for 60 s, never a live one (toybox's `-w` bounds only the connect: flows of 17 s ran whole under `-w 15`); a short flow
is named with its bytes and time.

The A40 runs once per release, at RELEASE.md step 7, with the release's signed APK; `dp-api37-16k` (16 KB pages,
which raise resident memory) runs the release check once per release. Their figures go into the record below, a
paragraph per release. From 0.2.2 on, both read `open` after the wait ("The wait at `open`"), so that point moves in
their series: the A40's held 13.4 to 13.5 MB of freed Java heap at 5 s in each cycle of 0.2.1's run, which the wait
leaves out if it gives them back as Android 11's emulator does. The A56 runs only at the maintainer's word.

## The cause, found before the build (2026-12-02)

`dp-api35-ci` then had 2 GB and a 320 × 640 display at 160 dpi with a 32 MB Java heap; main 703e9aca's release check
read 43 to 45 MB of PSS with the screen open and 47 to 48 MB 15 s after it closed, against 48. A throwaway copy of the
check read the network process at four points: no leak. The 4.7 MB of "Private Other" that appeared after the screen
closed were Java heap and `.art` pages the collector had made clean; between 15 and 60 s the native heap gave back
5 MB. At 60 s PSS was 38.7 MB (CI read 39) and the footprint 19.4 MB, against 29.7 MB with the screen open; the forced
trim changed nothing. The `showmap` and `smaps_rollup` outputs of that diagnosis stayed in the session's scratchpad and
are not kept; its figures are in the plan's record (the strategy repository).

## The screen-open bursts' cause (BH1, 2026-12-13)

MB in this section are 1,024 KB, as everywhere in this file; its first version gave the heap's figures in thousands of
KB, and they are corrected here.

**What a burst holds (measured).** In the release check of 2026-12-11 (`dp-api35-ci`, 20261211T090435Z), cycle 4 read
56.9 MB at `open` and cycle 3 26.4. The Java heap made the difference, all of it freed memory: its Private Dirty was
34.9 MB for a heap of 11.3 MB with 5.6 MB allocated, against 4.6 MB for 11.4 MB with 5.7 allocated; of the 30.3 MB
more, 14.0 MB were in the large-object space (`.LOS`, arrays of 12 KB and more: 14.2 against 0.15 MB) and 16.3 MB in
the regions (`.Heap`, smaller objects: 20.3 against 4.0). CI's bursts of 2026-12-13 (run 49080084696, attempt 1: 56.9 to
58.5 MB at `open` in five cycles of seven) are the same size. On Android 11 every cycle holds a smaller one at 5 s
(19.3 MB more dirty Java heap, 9.3 MB of it large objects; "The wait at `open`" above).

**What allocates it: measured, and read from the code.**
- *Measured:* ART counted about 31 MB allocated by the network process between the network screen's open and 1 s
  after the engine's start, in each of three cycles (`Debug.getRuntimeStat("art.gc.bytes-allocated")`, from 11.8 to
  42.8 MB), by temporary probes in a debug build on 2026-12-13. Their patch and output were not kept, so this figure
  cannot be checked or repeated from the record. The burst's 30.3 MB is the same size.
- *Read from the code, not measured:* in that window the network part reads the whole bundled data pack (838,580
  bytes) six times, by design: its store "reads the pack again and is gone with its last reference"
  (`DataPackStore.read`), so that the network process keeps no copy of the pack. The six: the DNS tables for the screen
  (`DnsSettings.tables`, through `catalogue`), Android's labels for the screen (`AndroidLabels.rows`), blocking's facts
  at the handover (`BlockingFacts.read`), the DNS tables again as the engine starts (`DnsSettings.apply`), the public
  suffixes (`DnsSettings.suffixes`) and "Now"'s tables (`NowActivity.loadTables`). Each read allocates the pack twice
  (Kotlin's `InputStream.readBytes` fills a buffer of the asset's length, then copies it out): 1.6 MB of large arrays
  a read, 9.6 MB for the six, about a third of the 31 MB and two thirds of the burst's 14.0 MB of large objects. The
  rest, the burst's other large objects and its 16.3 MB of smaller objects, is put down to each file read out of the
  pack being copied and parsed, with no figure for any of it.
- *Not measured:* what each of the six reads and its parsing allocates. A probe of the runtime's count before and after
  each call, in one debug run, would measure it, for the decision named at the end of this section.

**Why only some cycles (measured).** The collector frees it within the first seconds; ART then gives the freed pages
back with the screen still open, all at once. Whether the read at 5 s came before or after that return made a cycle
a burst. On Android 15, in BH1's first three runs with the wait (2026-12-13, below), five cycles of fifteen held 21.9
to 23.3 MB beyond the heap's size at 5 s, 14.1 to 14.2 MB of it in large objects, and none at 7 s. On Android 11
every cycle still held it at 5 s, and none at 7 s.

**What changed.** The read at `open` waits for that return, bounded, and says what it waited for ("The wait at
`open`" above); the budget and the burst rule are unchanged, and a heap still holding the pages when the wait ends is
read as it is and left to that rule. Not changed: the six reads themselves, which every start of the network part
still makes. A read of the asset into an array of its exact length would halve each, and one read shared by a start's
users would leave one; that is a change of the app's design, named here for a later decision, and not made in BH1.

## Freed pages given back (BH1, 2026-12-19)

The maintainer's decision of 2026-12-19, «پاکسازی در اپ» (a clean-up in the app), after CI run 50458609334, where
Android 10's `alone` read 38.2 MB over the 36 MB budget with the same live memory as the run before, which read 35.2 MB:
the Java heap's objects 4.1 MB and the native heap's allocations 23.2 MB in both, the pages behind them 3 MB more
(docs/ci-flakes.md). When the app's screen closes, the app gives the pages it freed back to the system, and the budget
stays as it is. The other two ways put to the maintainer, the budget as it was with nothing done and a wait in the check
for the allocators to give pages back by themselves, were not taken.

- **When:** 5 s after the last of the network part's screens stops in its process (`FreedPages`, watched from the
  process's first component), dropped if a screen starts again before, as a rotation's new screen does; and at Android's
  `TRIM_MEMORY_UI_HIDDEN` and above (`NetworkVpnService.onTrimMemory`), which Android sends where no foreground service
  holds the process. While the tunnel runs its service holds the process, so the screens' own stop is what tells ("The
  forced trim" in the record below).
- **What:** an explicit collection, so that the screens' Java objects go and, through their cleaners and finalizers,
  the native memory they held; then the native allocator's own purge, bionic's `mallopt(M_PURGE_ALL)` from Android 14
  and `mallopt(M_PURGE)` before it (jemalloc on Android 10, Scudo from 11), through the network part's library
  (`Engine.nativePurgeMemory`). On a thread of its own at the lowest priority, one at a time, never on a path that
  carries traffic; debug builds' dump says `freed-pages given N purge P`.
- **What the check measures is unchanged:** `alone` and `after` are read 60 s after the screen closed, as a user closes
  it, and the give-back comes about 5 s after that close by the app's own doing. No wait was added to the check and no
  gate moved.
- **What it gave back,** in CI run 50472434552 (e357186f), the first with it, against run 50458609334 the day before,
  the medians at `alone`: Android 12 27.8 MB against 30.7; Android 14 22.6 against 29.2; Android 15 17.4 against 25.9,
  its native heap 8.5 MB against 16.4, and `after` 18.9 against 27.2. `open`, read with the screen open, is as before
  (27.4 MB on Android 15). Android 15's `alone` and `after` now sit clearly below the baseline (-8.4 and -8.3 MB, the
  thresholds 2.6 and 2.7), which the gate notes and does not fail: the baseline is to be lowered from runs enough to
  give its spread, in a commit that says why (the ratchet), not from this one run of five cycles.
- **On Android 10 it gives back little, and it holds.** That run read 31.8 MB there against 38.2, which this section
  first put down to the give-back. It was mostly not: read every 3 s on 2026-12-22, the native pages fell by 1.2 MB at
  the give-back (0 to 2.9, 55 cycles) and by 0.15 MB more from then to `alone`. What moves the figure there is the
  next section's.

## Huge pages (2026-12-22)

After CI run 50988501718, where `alone` read 36.9 MB on Android 10 with the give-back in place and the same live
memory as in the runs that passed. Two runs of a workflow made for this, 51007325908 (nine emulators) and 51027332976
(fourteen), read the network process's map beside the release check, itself unchanged; three of the second's emulators
read who holds the memory and what the change costs instead. The workflow and its scripts are not in the tree; commit
65d55efe holds them (`lab/android10-pages/`).

**The cause.** Android 10's pinned image has a kernel (4.14.175) built to give every process transparent huge pages
unasked (`CONFIG_TRANSPARENT_HUGEPAGE_ALWAYS`; Android 11's has none, and 12's, 14's and 15's give them only where a
process asks). There the first byte written in an aligned 2 MB range holds all of it. How many ranges the native heap
touches follows from where its mappings fall, so each start holds another amount, set within its first seconds and
kept to the end. Pages that jemalloc freed and kept, the first thing looked at, are not it: they count in its heap's
size, which the native pages passed in ten of the twenty cycles of the four CI runs before, and `M_PURGE` purges every
arena of Android 10's.

**What changed.** The network process asks the kernel, once, at its first component, for no huge pages: `prctl`'s
`PR_SET_THP_DISABLE` (`SmallPages`). It is one system call; it starts nothing, touches no path that carries traffic,
and changes nothing where the kernel gives none unasked. `verify-network.sh` checks that the kernel holds to it. The
gate, the budget and the check's reads are as they were.

`alone` on Android 10, in MB, over both runs; the native heap's live allocations are 22.1 to 23.5 MB in every arm:

| Build and kernel | Cycles | Footprint: median (range) | Each emulator's median | Cycles over 36 | Native heap in huge pages |
|---|---|---|---|---|---|
| as before | 20 | 32.6 (24.8 to 38.3) | 33.0, 36.5, 31.8, 31.7 | 4 | 2 to 14 |
| **with the call** | 20 | 30.8 (23.4 to 34.1) | 32.9, 29.6, 32.9, 25.5 | 0 | 6 in three, 0 to 2 in one |
| the call as early as an app can make it | 15 | 30.6 (21.0 to 32.0) | 30.7, 30.8, 26.7 | 0 | 4 in two, 0 in one |
| as before, huge pages off in the kernel | 15 | 26.0 (19.9 to 28.2) | 27.7, 24.0, 24.2 | 0 | 0 |
| the same, and Android's zygote started again | 5 | 26.8 (21.7 to 27.3) | 26.8 | 0 | 0 |

So the call takes away the starts that read highest, and moves the median less than the emulators differ among
themselves (one-sided p 0.046 if the cycles were independent, which those of one emulator are not).

**What the call leaves,** up to 6 MB: three of jemalloc's own blocks of bookkeeping, each in a huge page nearly all
zeros. Two come with Android's zygote, of which every app's process begins as a copy: they are there at the first look
at a new process, some within a tenth of a second of its start, on some boots and not on others. The third the process
takes itself before its first component, at some starts (5 of 8 on one emulator). Asked with the first object Android
makes of the app (an `AppComponentFactory`), the process took no huge page of its own in 24 starts of 24, so that
saves up to 2 MB more. It is not built: it would replace androidx's factory in every process of Advanced, the audit's
too, for 2 MB on such kernels alone. Nothing gives such a block back safely: the app cannot tell which of its pages
jemalloc will write next.

**The emulator's own part.** With no huge page at all `alone` still fell in groups about 4 MB apart. malloc debug
names the owner: `QemuPipeStream` of the emulator image's graphics driver, which holds a buffer of 4 MB for each of
the process's two connections to the emulator and, by its source, grows it with `realloc`. Where that moves the
buffer, its 4 MB are copied and held: runs of 4,100 KB, nearly all zeros, of which a start had none, one or two. Less
these and the huge pages the call leaves, every cycle of the second run with huge pages off, or with either call,
reads 18.6 to 21.3 MB. No phone has this driver, and nothing of the app's makes it less. It is the driver's 0, 4 or 8
MB that made the earliest call's arm read higher than the call's in the second run (both buffers held in 11 of its 15
cycles, against 2 of 5), with a zygote that had kept its huge pages on two of its three emulators.

**What it costs.** W2's measure, the network process's CPU time around the release check's workload three times over,
in blocks A B B A on Android 10, eight rounds a build, on two emulators: -0.5 % (p 0.52) and +2.1 % (p 0.14) with the
call, and -1.3 % and +0.9 % from the process's start to the load. No rise shown, by the rule of a rise of 5 % or more
at p 0.05.

**The other versions,** with the call, five cycles each: Android 11 26.4 MB against 26.3 without it in the same run;
Android 12 28.1, 14 22.2 and 15 17.2, against 27.8, 22.4 and 18.1 in CI run 50988501718. The return after the load
passed on each.

**Whether phones have such kernels.** Some do, by the makers' published configurations, read on 2026-12-22: Samsung's
Android 10 source of the Galaxy S20 FE 5G (G781BXXU1ATIG, 4.19.81; read from a copy on GitHub) sets "always", and so
does a Unisoc board's in Motorola's Android 10 branch. Copies of the Exynos Galaxy S20 family's and the F62's do too,
for an Android version not established. The Pixel 2 to 4, OnePlus 6 to 8, Xiaomi's and Motorola's Qualcomm
configurations read, the Galaxy S10 and the A51 leave huge pages out. What the call saves on a phone is not measured,
nor whether a maker's start-up scripts change the setting.

## The record

**2026-12-02, main 703e9aca, Advanced's unsigned release (the baseline).** Ten runs of `verify-network-release.sh`
(`scripts/emulator-shards.sh --alone activity:verify-network-release.sh`) on `dp-api35-ci` with CI's hardware, image
`AE3A.240806.043` (revision 9), Android Emulator 37.3.10 (build 16970787), one emulator at a time; another project's
database containers ran beside them (the host's load was not recorded in the series). Each run took 1,094 to 1,116 s,
of which the five cycles took about 15 minutes. The median across runs of each run's median over its five cycles, in
MB, with the range across runs and their MAD:

| Point | Footprint | Range | MAD | PSS | Range |
|---|---|---|---|---|---|
| `open` | 28.2 | 27.1 to 28.8 | 0.54 | 40.1 | 39.2 to 41.3 |
| `alone` (60 s) | 25.8 | 25.0 to 26.6 | 0.40 | 43.4 | 38.2 to 44.9 |
| `load` | 31.1 | 28.6 to 32.6 | 1.48 | 49.2 | 43.6 to 55.6 |
| `after` (60 s) | 27.2 | 26.8 to 27.5 | 0.19 | 46.7 | 41.4 to 47.3 |
| `trim` (forced, apart) | 21.5 | 21.2 to 22.8 | 0.10 | 38.5 | 33.1 to 38.9 |

- **Within a run** the cycles' MAD was, as the median of the ten runs', 0.22 MB at `open`, 0.38 at `alone`, 0.95 at
  `load`, 0.26 at `after` and 0.37 at `trim`. With the screen open, 6 of the 50 cycles read about 60 MB: 30 MB more of
  Java heap pages, freed by the collector but not yet given back while the screen is in front (the heap itself about
  12 MB). The median of five is not moved by one or two; what allocates that burst at the screen's start was found on
  2026-12-13 ("The screen-open bursts' cause" below).
- **PSS** moves with Private Clean, the Java heap and `.art` pages the collector has or has not yet made clean: at
  `alone` the runs' Private Clean read about 1.4 MB in three runs, 5.3 in one and about 7.0 in six, and PSS ranged 38.2
  to 44.9 MB, the footprint 25.0 to 26.6. The former gate of 48 MB on PSS 15 s after the screen closed sat at that edge.
- **The return after the load:** 60 s after it the footprint stayed 1.8 to 8.3 % over its value before (the medians of
  each run), mostly Java heap that no collection has needed to reclaim.
- **The forced trim** is not a no-op on this hardware: `RUNNING_LOW` gives back about 5 MB of native heap (17.3 MB at
  `open`, 16.1 at `alone`, 11.8 after the trim), the renderer's caches of the network screen, by all appearances. Since
  the native heap stays at its `alone` value until the forced trim, Android seems to send the process no trim of its own
  within 60 s: with 4 GB there is no memory pressure, and a process that a foreground service holds is probably never
  sent `TRIM_MEMORY_UI_HIDDEN` (as AOSP's process states read). This is read from the native heap; no trim callback was
  recorded. On the former 2 GB AVD the same 5 MB went between 15 and 60 s.
- **The thresholds** (max(10 %, 3 × MAD)): 2.8 MB at `open`, 2.6 at `alone`, 4.4 at `load` (its MAD) and 2.7 at
  `after`. An eleventh run, the check with the baseline in place, passed: 28.6, 26.7, 32.9 and 27.2 MB.

**2026-12-02, the A40 (SM-A405FN, Android 11, a user build), the same APK signed with a throwaway key,
`scripts/network-memory.sh`, five cycles.** The phone did not reach this computer's test server (no answer to the
script's ping), so the load points were left out. Footprint: `open` 76.6 MB (60.4 to 77.5 across cycles), where the App
Summary gives 29.3 MB to Graphics (the GPU's buffers, which the emulator's software renderer does not have) and 27.9 MB
to the Java heap; `alone` 25.5 MB (25.0 to 27.7); `trim` 24.7 MB. PSS: 100.8, 57.4 and 52.2 MB. The trim gives back
little here.

**2026-12-03, the A40 again, now with the load points.** The phone reached the test server this time. The coordinator's
run on c22fc2fc failed in its first cycle, after `open` (69.9 MB) and `alone` (26.4 MB): "the workload got 67107368
bytes of 67108864". The phone's netcat lost the tails, not the tunnel (the real phone, above). With the workload fixed,
on branch commit b65917e3 (703e9aca's app code, the same APK signed with a throwaway key), five cycles: footprint `open`
76.7 MB (60.6 to 77.0), `alone` 26.7 (25.4 to 27.2), `load` 60.4 (59.7 to 62.6), `after` 30.3 (29.0 to 33.3) and `trim`
27.9; PSS 100.2, 56.8, 90.7, 61.5 and 53.1. With "Now" open at `load`, Graphics holds 29.3 MB, as the network screen's
does at `open`, and the Java heap 14.9. 60 s after the load the footprint stayed 3.6 MB over `alone` (13.5 %; 7 to 30 %
by cycle, against the emulator's 1.8 to 8.3 %). All 80 flows came whole, in 7.6 to 56.6 s each, where the emulator's
take about 5 s. The verdicts are reported, not gated; the budget's line at `open` reads FAIL for the GPU's buffers, as
on 2026-12-02.

**2026-12-02, `dp-api37-16k` (Android 17 with 16 KB pages, image `CE2A.260420.051.A2`, a user build), main 703e9aca,
one run of the release check.** Footprint, the median of five cycles: `open` 33.1 MB, `alone` 29.6, `load` 34.9,
`after` 34.6, `trim` 30.6; PSS 45.2, 42.7, 48.7, 47.1 and 40.9. Over Android 15's baseline: +4.9 MB at `open`, +3.8 at
`alone` and `load`, +7.4 at `after` and +9.1 at `trim`. That is Android 17 against 15 and a user build against
userdebug as well as 16 KB pages, so it is not the pages' cost alone. Its run was gated against a copy of the baseline
that was not there ("no baseline at …: nothing compared"); under the rule now its fingerprint differs from the
baseline's, and the baseline is not compared.

**2026-12-02, the relative gate's first design, tried on itself.** `scripts/network-memory.sh --compare` on
`dp-api35-ci`: main 703e9aca's unsigned release signed with one throwaway key (A) against the same release signed apart
with another, v2 and v3 only (B), A B B A, two cycles a block. It passed that design's rule (a rank-sum z of 1.96 or
more with B's median beyond A's range): the footprint's |z| was 1.44 at most (open 27.9 against 28.0 MB, alone 25.0
against 24.9, load 28.7 against 30.5, after 26.9 against 26.5). PSS read B higher at `alone` and `after` (z +2.02 and
+2.31, about 3 MB): the two copies' files are laid out apart, and PSS counts the mapped APK's pages, one more reason it
is reported and not gated. The review found that design failing identical builds about 1 run in 10 and blind at `open`;
the design above replaced it.

**2026-12-03, the gates resampled.** Whole cycles drawn from the baseline's 50 (each cycle's four points kept
together), through `scripts/network-memory.py`'s own `compare_cycles` and `gate_cycles`. Three ways of drawing: from
all 50 with replacement, as the review did; from all 50 without; and each block from one run drawn at random, as if
every block of a `--compare` were a run of its own, which adds the runs' own offsets (the most pessimistic). A rise is
every B cycle's value at that point times 1.10.

| The relative gate, 20,000 draws each | Identical builds fail | 10 % more at `open` caught | at `alone` | at `after` |
|---|---|---|---|---|
| three cycles a block | 0.7 to 1.1 % | 97 to 98 % | 98 % | 77 to 79 % |
| four cycles a block | 0.4 to 0.9 % | 99 to 100 % | 99 % | 89 to 93 % |
| **five cycles a block** | **0.2 to 0.9 %** | **99 to 100 %** | **99 to 100 %** | **97 to 98 %** |
| the first design (two a block, z ≥ 1.96, four points; the review's) | 10.3 to 11.8 % | 58 % | 97 % | 70 % |

A 10 % rise at `load` alone fails the relative gate in under 1 run of 100 (it is not gated there).

| The release check's gates at `open`, 100,000 runs of five cycles | Without re-runs | With them |
|---|---|---|
| from all 50 cycles | 1.44 % | 0.03 % |
| each run's cycles from one run (pessimistic: five values drawn with replacement) | 3.46 % | 0.30 % |

With the re-runs, about 4 runs in 10 run one cycle or two again (0.56 to 0.59 cycles a run, under 2 minutes on
average). The rest of the check then fails 0.7 % of the runs drawn from all 50 cycles: the return after the load 0.5 %,
the baseline at `after` 0.3 %. `after` has outliers of its own (7 of the 50 cycles read 29.3 to 31.0 MB, against 26.3
to 28.0), and drawn five at a time from one run with replacement they fail the baseline at `after` in 5 % and the
return in 2 % of the draws; the eleven local runs passed both, and CI's run passed the return and read 26.7 MB at
`after`, under that baseline's threshold. Left for a later look, as the bursts at `open` were.

**2026-12-03, the release check with this round's fixes, on `dp-api35-ci`** (the activity shard alone, branch
b65917e3, 703e9aca's app code). It passed in 1,269 s, the baseline compared at every point: footprint 28.3, 26.1, 30.0
and 27.3 MB against the baseline's 28.2, 25.8, 31.1 and 27.2; the return after the load 1.2 MB. Cycle 5's `open` read a
burst (57.9 MB, 2.2 times the run's median at `alone`) and ran again as cycle 6 (27.0 MB). Every flow of the workload
came whole, 4.5 to 5.4 s each.

**2026-12-03, the relative gate as fixed, tried on itself.** `scripts/network-memory.sh --compare` on `dp-api35-ci`,
alone: 703e9aca's unsigned release signed with a throwaway key (A) against the same release signed apart with another,
v2 and v3 only (B), A B B A, five cycles a block, in 65 minutes. It passed: B's footprint read 26.6 against 27.7 MB at
`open` (one burst left out on each side), 25.3 against 26.1 at `alone` and 26.1 against 27.0 at `after`, 3 to 4 % lower,
one-sided p 0.99 or more; `load` 29.4 against 29.3 (reported). PSS read B 0.6 to 4.7 % higher, none under p 0.05. An
offset of 3 to 4 % between the two sides of identical builds is larger than the runs' own offsets in the baseline's
series (an SD of about 1 % at `open` and `alone`), which the resampling above draws from: had it fallen the other way,
the 5 % least rise is what would have kept it from failing. So the false failures of identical builds may be more than
the resampled 1 in 100 when such offsets come; RELEASE.md step 7 runs a failed gate once more, and more trials of
identical builds would measure the offsets' spread.

**2026-12-13, the wait at `open` (BH1), three runs of `verify-network-release.sh` on `dp-api35-ci`,** one emulator at a
time, gate2 63d0a6d8's app (Advanced's unsigned release), the scripts of eada1c11; another project's tests ran on this
computer that evening, so each run's host load (`uptime`, the 1-minute average on 24 threads) is given at its start and
end. Every run passed with the baseline compared at every point, and no cycle ran again:

| Run | Load | Cycles that held pages at 5 s (held beyond the heap's size) | Given back by | Footprint `open`, `alone`, `load`, `after` |
|---|---|---|---|---|
| 20261213T174226Z | 7.6 to 3.2 | 1 and 4 (23.3 and 23.1 MB) | 7 s | 26.3, 25.4, 29.6, 26.5 |
| 20261213T180302Z | 9.1 to 2.6 | 5 (21.9 MB) | 7 s | 26.6, 25.7, 29.4, 26.5 |
| 20261213T182127Z | 4.5 to 2.7 | 2 and 4 (22.1 and 21.9 MB) | 7 s | 26.2, 25.2, 29.6, 27.1 |

So 5 of 15 cycles would have read a burst at 5 s, about CI's rate that day, and none did with the wait; in each the large
objects held were 14.1 to 14.2 MB. (The held figures were first written in thousands of KB, 23.9 to 22.4, and are
corrected here.)

**2026-12-15, the wait after BH1's review, `verify-network-release.sh` alone on each emulator, one at a time,** gate2
63d0a6d8's app (Advanced's unsigned release), the scripts of 4fcc8448 (the runs' `env.tsv` names 50f7378d, the same
scripts before its message was corrected); another session's work ran on this computer, the 1-minute load 7 to 13 on
24 threads. Folders under `build/network-memory/`, local:

| Run | Emulator | `open` read | Footprint `open`, `alone`, `load`, `after` | The return after the load |
|---|---|---|---|---|
| 20261215T080147Z | `dp-api35-ci` (15) | at once, no cycle held a burst | 26.6, 25.5, 31.8, 27.1 | 1.0 MB of 3.8: passed, the baseline compared at every point |
| 20261215T074006Z | `dp-api30` (11) | after the return, at 7 or 8 s, each cycle | 28.9, 28.0, 30.3, 32.3 | 4.4 MB of 4.2: FAIL |
| 20261215T082308Z | `dp-api30`, `NETWORK_MEMORY_OPEN_WAIT_S=0` | one look at 5 s (13.0 to 13.2 MB held), the read a second or two later, the pages already given back | 29.1, 28.3, 34.1, 32.5 | 4.3 MB of 4.2: FAIL |
| 20261215T084742Z-release-control-63d0a6d8 | `dp-api30`, 63d0a6d8's scripts | at 5 s, no wait: five bursts by the rule, two run again | 48.0, 28.4, 30.5, 31.9 | 3.7 MB of 4.3: passed |

On Android 11 the wait takes the read at `open` from 48 to 29 MB. The return after the load sits at its gate's edge
there: the two runs whose screen stayed open past the return failed it by 0.1 and 0.2 MB, and the run without the wait
passed, but the cycles' own differences overlap (0.8 to 5.3 MB, against 2.4 to 4.2), and F.2's runs of 2026-12-09
read 3.0 and 3.5 of 4.4 and 4.5. One run each does not tell the wait's effect from the runs' spread. Android 11 runs
outside CI; its return after the load is left open here, as an item for a later look, and the gate is unchanged.

**2026-12-12, release 0.2.1, RELEASE.md step 7, on the signed files of the tag v0.2.1 (ce2d9e91).**
- **`dp-api35-ci`, `verify-signed-release.sh advanced`** on the signed APK (9599b6c5…): footprint `open` 25.8 MB and
  `alone` 24.6, within the budget; against the baseline -2.4 MB at `open`, -1.2 at `alone`, -2.7 at `load` and -1.2 at
  `after`, each within its threshold. The relative gate, the signed APK (B) against the tag's unsigned one (A), A B B A,
  five cycles a block, in 66 minutes: `open` 25.6 against 26.7 MB (-4.0 %; four screen-open bursts of A left out),
  `alone` 24.3 against 25.3 (-3.7 %), `after` 25.7 against 26.3 (-2.2 %), one-sided p 0.95 or more, Holm's 1.0; `load`
  29.3 against 28.9 (+1.3 %, reported). Passed (`build/network-memory/20261212T080055Z-compare/`). B lower by 2 to 4 %
  again, as in the trial of identical builds on 2026-12-03 above.
- **`dp-api37-16k`**, the release check on the tag's unsigned Advanced (dcb007b3…) signed with a throwaway key, the
  scripts of gate2 5757ada5: footprint `open` 30.0 MB (29.5 to 32.4), `alone` 31.0 (25.3 to 32.2), `load` 36.4, `after`
  30.9, `trim` 31.1; within the budget at `open` and `alone`, and 60 s after the load 3.4 MB over its value before it
  (allowed 4.7). The baseline is not compared (another image). Against 2026-12-02: -3.1 MB at `open`, +1.4 at `alone`.
- **The A40**, `network-memory.sh --signed` on the signed APK, five cycles. The phone did not reach the test server, so
  the load points were left out: this computer was on Ethernet that day (its Wi-Fi adapter did not start after a kernel
  update), and the firewall's rule for the A40 names the Wi-Fi interface. Footprint `open` 76.0 MB (75.1 to 76.5), where
  the App Summary gives 29.3 MB to Graphics and 27.4 to the Java heap; `alone` 24.6 (24.2 to 25.0); `trim` 23.2. PSS
  98.6, 53.7 and 48.5. Against 2026-12-03 (703e9aca's code): `alone` 26.7 to 24.6 MB. The run first stopped at
  onboarding's first step, whose Next the A40's shorter screen leaves below the text; the harness now scrolls to it
  (f3fa986c).

**2026-12-27, release 0.2.2, RELEASE.md step 7, on the signed files of the tag v0.2.2 (c0669f2c).**
- **`dp-api35-ci`, `verify-signed-release.sh advanced`** on the signed APK (aa298572…): footprint `open` 25.5 MB, `alone`
  16.1, `load` 26.3 and `after` 17.8; against the baseline -2.7 MB at `open`, -9.7 at `alone`, -4.8 at `load` and -9.5 at
  `after`. The last three sit clearly below it: a lower baseline waits for ten runs of its own. The relative gate, the
  signed APK (B) against the tag's unsigned one (A), A B B A, five cycles a block, in 70 minutes: `open` 25.3 against 26.5 MB
  (-4.6 %), `alone` 16.2 against 17.1 (-5.3 %), `after` 18.1 against 18.6 (-2.5 %), Holm's 1.0; `load` 26.7 against 28.9
  (-7.7 %, reported). Passed (`build/network-memory/20261227T071128Z-compare/`). B lower again, as in both earlier trials.
- **`dp-api37-16k`**, the release check on the signed APK itself, not on the tag's unsigned one under a throwaway key as for
  0.2.1: footprint `open` 30.3 MB (30.1 to 31.0), `alone` 24.4 (24.1 to 24.9), `load` 33.3, `after`
  25.8, `trim` 20.2; within the budget at `open` and `alone`, and 60 s after the load 1.7 MB over its value before it
  (allowed 3.7). The baseline is not compared (another image).
- **The A40** was not measured. The maintainer updated the published 0.2.1 on it to 0.2.2 instead: the VPN came back by itself
  within 11 seconds of the update, and the log's 30 days stayed.
