# The network part's memory

Status: built in W9 part 4 (2026-12-02), on the plan the maintainer approved and its audit's twelve findings. The
budget is 36 MB of footprint, set by the maintainer on 2026-12-03 from the series below: about 1.25 times the median
with the screen open (28.2 MB), and over Android 17's 33.1 MB with 16 KB pages.

## What is measured

Datapavan Advanced's release build, as users get it (R8, the optimised Rust library), on the emulator of CI's image
(`scripts/verify-network-release.sh`, CI's activity shard) and on a real phone (`scripts/network-memory.sh`). The
network part runs in its own process, `org.visadahyu.datapavan.advanced:network`; its screen, "Now" and the VPN
service live there.

- **The measure:** the private footprint, Private Dirty + SwapPss Dirty of `dumpsys meminfo -d`'s TOTAL line: the
  memory that is the process's own and that no other process would free. Private Clean is file-backed and reclaimable,
  and pages swapped to zram leave USS, so neither is budgeted (the field's practice: Chromium's private memory
  footprint). PSS, Private Clean, RSS and the App Summary's parts are reported beside it.
- **The points,** in each cycle:
  - `open`: the network screen open, once it shows "Turn off" (its first frame drawn) and 5 s more;
  - `alone`: the service alone, 60 s after the screen closed, unforced. The read 15 s after it, as the check took it
    until now, catches a passing peak: the garbage collector has turned 4.7 MB of the Java heap and 2 MB of `.art`
    pages from dirty to clean, and the native heap gives 5 MB back only between 15 and 60 s;
  - `load`: right after a fixed workload, with "Now" open: 16 connections at once from the shell, through the tunnel,
    to the check's own test server, 64 MB in all;
  - `after`: 60 s after the workload, "Now" and the network screen closed;
  - `trim`: 10 s after a forced `am send-trim-memory <pid> RUNNING_LOW`, reported apart with the command's own words
    and never gated: no code of the app handles `onTrimMemory`, and the process is already past that level.
- **The audit's process,** whose code pages the network process shares: at `alone` and `after` its screen is in front
  and its process alive, read with `pidof`, and recorded in `audit.tsv`; a cycle in any other state fails.
- **Five cycles,** each from a force-stop; the medians across them and their spread (range and MAD). One process read
  three times would not reduce the noise between runs.

The results of a run go to `build/network-memory/<time>-release/`: `cycles.tsv` (every value), `summary.tsv`,
`report.md`, `verdicts.txt`, `audit.tsv`, `trim.txt`, `env.tsv` (the commit, the APK, the image's
`ro.build.fingerprint`, the emulator's version, the device's memory and screen) and every dump. CI writes the report
and the verdicts to the job's summary and keeps the folder as the artifact `network-memory` for 90 days.

## The gates

`scripts/network-memory.py gate`, on the medians:

1. **The budget:** the footprint at `open` and at `alone` within `NETWORK_FOOTPRINT_BUDGET_MB` (36, the
   maintainer's number of 2026-12-03).
2. **The return after the load:** 60 s after it, the footprint no more than 15 % over its value before it (the median of
   each cycle's `after` minus its `alone`; ten runs of main read 1.8 to 8.3 %).
3. **The baseline** (`scripts/testdata/network-memory-baseline.tsv`): the footprint at each of the four unforced points
   fails when its median rises over the baseline by more than max(10 %, 3 × MAD), the MAD (unscaled) taken from the
   runs that set the baseline. A median as far below it says to lower the baseline, in a commit that says why (the
   ratchet). A baseline measured on another image, emulator or device (the fingerprint, the emulator's build, the
   memory and the screen, each kept with it) reads "baseline stale" and gates nothing: a new image is not a regression.
   PSS is reported against its own baseline row and not gated.

The emulator is pinned in ci.yml (`emulator-build`) to the build the local `dp-api35-ci` runs, and the local AVD has
CI's hardware: the `pixel_7` profile (1080 × 2400 at 420 dpi, a Java heap of 228 MB), 4096 MB and four cores, and
`scripts/emulator-shards.sh` resizes only an AVD whose display is not CI's. The system image is the SDK's newest of
its line on CI; its fingerprint decides whether the baseline applies.

**The signed check** runs on this computer (RELEASE.md step 7), where absolute numbers are not CI's, so it is gated
relatively: `scripts/verify-signed-release.sh <directory> advanced` measures the signed APK against the same commit's
unsigned release from `to-sign-advanced/`, which must hold the same files, in turn on the same emulator, A B B A, two
cycles a block (`scripts/network-memory.sh --compare`). It fails when the rank-sum test of ADR 0053's speed work says
the signed release is higher: z of 1.96 or more, with its median beyond the unsigned release's range.

**`profileable`** is refused in every release gate: `check.sh android` reads both editions' release APKs and bundles,
`scripts/release-rehearsal.sh` the signed APK, and `verify-network-release.sh` the APK it measures. A diagnostic
variant for heapprofd may be profileable; its numbers are never the release's. None was needed: `dumpsys meminfo -d`,
`showmap` and `smaps_rollup` on the emulator found the cause (below).

## The real phone

```sh
ANDROID_SERIAL=<serial> NETWORK_TEST_HOST=<this computer on the phone's Wi-Fi> scripts/network-memory.sh --signed <apk>
```

The same points and cycles on a phone, Advanced's release installed in place of the Advanced there (uninstalled before
and after, with its log), nothing else touched; before every input the script reads the call state and sends nothing
during a call. It reads `dumpsys meminfo -d` only (no `showmap`, which needs root on a user build). The verdicts are
reported, not gated: the budget and the baseline are the emulator's. Where the phone cannot reach the computer's test
server (the computer's firewall, opened for 8790 and 8791), the load and after-load points are left out and the run
says so. The A40 runs at each release candidate, a series per release in the release's record; `dp-api37-16k` (16 KB
pages, which raise resident memory) runs the release check once per release. The A56 only at the maintainer's word.

## The cause, found before the build (2026-12-02)

`dp-api35-ci` then had 2 GB and a 320 × 640 display at 160 dpi with a 32 MB Java heap; main 703e9aca's release check
read 43 to 45 MB of PSS with the screen open and 47 to 48 MB 15 s after it closed, against 48. A throwaway copy of the
check read the network process at four points: no leak. The 4.7 MB of "Private Other" that appeared after the screen
closed were Java heap and `.art` pages the collector had made clean; between 15 and 60 s the native heap gave back
5 MB. At 60 s PSS was 38.7 MB (CI read 39) and the footprint 19.4 MB, against 29.7 MB with the screen open; the forced
trim changed nothing.

## The record

**2026-12-02, main 703e9aca, Advanced's unsigned release (the baseline).** Ten runs of `verify-network-release.sh`
(`scripts/emulator-shards.sh --alone activity:verify-network-release.sh`) on `dp-api35-ci` with CI's hardware, image
`AE3A.240806.043` (revision 9), Android Emulator 37.3.10 (build 16970787), one emulator at a time; another project's
database containers ran beside them (load 5 to 12). Each run took 1,094 to 1,116 s, of which the five cycles took
about 15 minutes. The median across runs of each run's median over its five cycles, in MB, with the range across runs
and their MAD:

| Point | Footprint | Range | MAD | PSS | Range |
|---|---|---|---|---|---|
| `open` | 28.2 | 27.1 to 28.8 | 0.54 | 40.1 | 39.2 to 41.3 |
| `alone` (60 s) | 25.8 | 25.0 to 26.6 | 0.40 | 43.4 | 38.2 to 44.9 |
| `load` | 31.1 | 28.6 to 32.6 | 1.48 | 49.2 | 43.6 to 55.6 |
| `after` (60 s) | 27.2 | 26.8 to 27.5 | 0.19 | 46.7 | 41.4 to 47.3 |
| `trim` (forced, apart) | 21.5 | 21.2 to 22.8 | 0.10 | 38.5 | 33.1 to 38.9 |

- **Within a run** the cycles' MAD was 0.2 to 0.9 MB (medians across runs). With the screen open, 6 of the 50 cycles
  read about 60 MB: 30 MB more of Java heap pages, freed by the collector but not yet given back while the screen is in
  front (the heap itself about 12 MB). The median of five is not moved by them; what allocates that burst at the
  screen's start is open.
- **PSS** moves with Private Clean, 1.4 or 7 MB at `alone` from run to run, the Java heap and `.art` pages the
  collector has or has not yet made clean: PSS at `alone` ranged 38.2 to 44.9 MB, the footprint 25.0 to 26.6. The
  former gate of 48 MB on PSS 15 s after the screen closed sat at that edge.
- **The return after the load:** 60 s after it the footprint stayed 1.8 to 8.3 % over its value before (the medians of
  each run), mostly Java heap that no collection has needed to reclaim.
- **The forced trim** is not a no-op on this hardware: `RUNNING_LOW` gives back about 5 MB of native heap, the
  renderer's caches of the network screen, by all appearances. Within 60 s Android sent the process no trim of its own:
  with 4 GB there is no memory pressure, and a process that a foreground service holds is probably never sent
  `TRIM_MEMORY_UI_HIDDEN` (as AOSP's process states read; not checked in a dump). On the former 2 GB AVD the same 5 MB
  went between 15 and 60 s.
- **The thresholds** (max(10 %, 3 × MAD)): 2.8 MB at `open`, 2.6 at `alone`, 4.4 at `load` (its MAD) and 2.7 at
  `after`. An eleventh run, the check with the baseline in place, passed: 28.6, 26.7, 32.9 and 27.2 MB.

**2026-12-02, the A40 (SM-A405FN, Android 11, a user build), the same APK signed with a throwaway key,
`scripts/network-memory.sh`, five cycles.** The phone did not reach this computer's test server (the firewall was not
open for 8790), so the load points were left out. Footprint: `open` 76.6 MB (60.4 to 77.5 across cycles), where the
App Summary gives 29.3 MB to Graphics (the GPU's buffers, which the emulator's software renderer does not have) and
27.9 MB to the Java heap; `alone` 25.5 MB (25.0 to 27.7); `trim` 24.7 MB. PSS: 100.8, 57.4 and 52.2 MB. The trim gives back little here.

**2026-12-02, `dp-api37-16k` (Android 17 with 16 KB pages, image `CE2A.260420.051.A2`, a user build), main 703e9aca,
one run of the release check.** Footprint, the median of five cycles: `open` 33.1 MB, `alone` 29.6, `load` 34.9,
`after` 34.6, `trim` 30.6; PSS 45.2, 42.7, 48.7, 47.1 and 40.9. About 4 to 5 MB over Android 15's, as 16 KB pages
predict for resident memory. Its image differs from the baseline's, so it reads "baseline stale", as it should.

**2026-12-02, the relative gate, tried on itself.** `scripts/network-memory.sh --compare` on `dp-api35-ci`: main
703e9aca's unsigned release signed with one throwaway key (A) against the same release signed apart with another, v2
and v3 only (B), A B B A, two cycles a block. It passed: the footprint's rank-sum |z| was 1.44 at most (open 27.9
against 28.0 MB, alone 25.0 against 24.9, load 28.7 against 30.5, after 26.9 against 26.5). PSS read B higher at
`alone` and `after` (z +2.02 and +2.31, about 3 MB): the two copies' files are laid out apart, and PSS counts the
mapped APK's pages, one more reason it is reported and not gated.
