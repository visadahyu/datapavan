# Spike: Android's own count of an app's bytes, inside and outside the tunnel (BH4, December 2026)

DESIGN §13.3's BH4 asks, before Advanced states a surplus, for a spike: does Android's own count of an app's bytes, read
between two readings by [ADR 0025](../decisions/0025-guided-check-and-traffic-facts.md)'s method, let the product say that
traffic went around its tunnel, on each Android version; and where it does not, that no surplus is stated there.

**Status: built, not run yet.** The lab apps, the cases, the check with its self-test and the workflow
(`.github/workflows/bytes-spike.yml`) are here. Nothing below says yet what Android does on 10, 12, 13, 14 or 16; the
results are to be filled from the workflow's runs.

## The questions

1. How does each version count an app's bytes inside and outside the VPN: which network and which UID carry an inside
   app's bytes, and the tunnel's own?
2. An app left out of the tunnel ([ADR 0041](../decisions/0041-visibility-and-coexistence.md)): are its bytes outside
   within 5 % of the lab server's own count?
3. An app inside, over a session of 10 MB: is the surplus outside at most 1 % or 64 KB, whichever is larger?
4. How late are the counts after the traffic, and what do two readings at the tunnel's start and end miss: the edges of
   Android's records, a poll's delay, a restart of the network part between them?
5. What does Android itself send for an app (DownloadManager, lookups, push), and under whose UID is it counted, so that it
   can be named and never called a surplus?

## What was known

- **W4, on Android 11, 15 and 17** (DESIGN, W4, 2026-11-09 and 2026-11-10): Android keeps an app's traffic through a VPN on
  the VPN's network, with an entry per app, in IP bytes, equal to the tunnel's own count to within 0.05 %. Android 11 also
  repeats the same traffic under the network beneath, so that adding up every network counts it twice. W4 asked whether
  Wi-Fi and mobile totals, the only ones an app may read, then hold an inside app's traffic from Android 12 on; it did not
  measure it.
- **Android's code moves a VPN's traffic back to the apps** (`NetworkStats.migrateTun`; read in `main` for
  [battery-windows.md](../battery-windows.md) and in android14-release for this record): what the VPN app moved on the
  network beneath is given to the apps in the tunnel by their share, never more to an app than it moved in the tunnel, and
  the VPN app keeps the rest. Read alone, that says an inside app's bytes are repeated beneath on 14 too. The runs decide.
- **The public call has two networks.** `NetworkStatsManager.createTemplate` takes mobile data and Wi-Fi and refuses any
  other type (android14-release): the product cannot ask for the VPN's own network. So where the bytes are repeated beneath,
  the public count alone cannot tell an inside app's bytes from bytes that went around.

## Method

### Three counts of the same traffic (`lab/byte-count/run.sh`)

Around each case, a snapshot of: Android's count by the shell (`dumpsys netstats`, polled first), split into the VPN's
network and those beneath; Android's count by the call the product makes (`querySummary` for Wi-Fi and mobile data, ADR 0022,
with a period that starts at a two-hour boundary a day before and ends in the future, ADR 0025); and the tunnel's own, the
IP bytes of each app in Advanced's connection log. The truth is the lab server's own count of the payload.

### The lab's apps and server

`lab/byte-count/fixture`: one source under three packages: `in` stays inside the tunnel, `out` is left out of it, and
`reader` alone holds usage access and only reads. They move made-up bytes to and from `lab/byte-count/server.py` over TCP and
UDP, both ways, fetch a file through Android's DownloadManager, and look up names that do not exist. Each says in its log
which network Android gave it, so that a case that ran on the wrong side of the tunnel is not counted.

Advanced is its debug build, unchanged: its debug commands already leave an app out and print the log. No product code is
added, so no released APK changes.

### The surplus

The case `inside` says which kind of version it is; the rule follows from it:

- **kept apart** (at most 5 % of an inside app's bytes show outside the VPN): the surplus is the app's count outside;
- **repeated beneath** (at least 90 %): the surplus is the app's count outside, less the tunnel's own count of the app;
- anything between fails: no rule holds.

Each direction is taken on its own, so that one cannot hide the other.

### The cases (`check.py --cases emulator`)

| Case | What it does |
|---|---|
| plain | the 10 MB session (TCP 4 MB down, 3 MB up; UDP 1 MB down, 2 MB up) with no tunnel |
| inside, left-out, together | the same by the app inside, by the one left out, and by both at once |
| around | the control: 8 MB inside, and between them 2 MB that do go around the running tunnel (the app left out for that moment) |
| late | 300 kB each, below the 2 MB at which Android counts by itself; then readings at once, after some seconds, and 16 s after the last query |
| restart-slow, restart-quick | a reading before the tunnel's end and one after its start, with 1 MB between with no tunnel; the start's reading 16 s after the last query, or at once |
| download-in, download-out, dns-in, dns-out | a 2 MB file by DownloadManager, and 60 lookups, for each app: whose count grows |
| tag-own | the app left out puts the tag of Android's downloads on its own socket, as any app may: whether a tag proves who moved the bytes |
| mobile, switch | smaller sessions on mobile data; then the network beneath changing to Wi-Fi during a session |
| edge | a session across a two-hour edge of Android's records, the emulator's clock set just before one |

### The check (`lab/byte-count/check.py`)

Judged, each with a test that breaks it in the self-test: `kind`, `left-out` (question 2), `inside` (question 3), `around` (the
2 MB are shown, and as no more than they were), `call` (the product's call gives what the shell's dump holds), `tunnel` (where
the bytes are repeated, the tunnel's own count is within 5 % of Android's), `fresh` (a reading 16 s after the last query holds
the traffic), `restart` (the slow case has no surplus inside either window) and `named` (what Android fetched for an inside
app leaves no surplus once its own tags are named).

Told as facts and not judged: the quick restart, a pair of readings that spans a restart, the network's change, the edge, who
holds Android's own traffic, and whether an app can wear Android's tag. A fact above the bound says so in capitals.

A tag names what Android fetched for an app, but `TrafficStats.setThreadStatsTag` lets an app set any tag on its own sockets.
If `tag-own` shows that Android records it, the product may say of such bytes "tagged as Android's downloads", beside the
app's count, and never leave them out.

**The verdict** of a version: it passes, or it fails and the summary says why, or the run was not whole and it is not judged.
A version that fails gets no surplus stated.

### Where

`.github/workflows/bytes-spike.yml`: one build, then one job per version, Android 10, 12, 13, 14 and 16, and 11 to show how its
double count is told, on a push to `bh4-spike` that changes what it runs, or by hand. Each image is pinned by
`lab/byte-count/emulator-images.tsv`. A job is green only where its version passes; its verdict is in the job's summary, and
its files are the artifact `byte-log-android-N`. Android 15 and 17 are W4's record, and are not run.

### The A40 (commands written, not run)

It needs the maintainer's word, Advanced 0.2.1's tunnel off for its length, and this computer's firewall open to the phone on
port 8798, TCP and UDP. The run changes no setting, so `mobile`, `switch` and `edge` are left out; it keeps the counts of the
project's own apps alone, and stops if a call is up or a VPN is on.

```sh
# The lab's build beside 0.2.1, and the lab-phone fixtures.
cd android && ./gradlew --no-daemon -Pdatapavan.edition=advanced -Pdatapavan.labPackage=true -Pdatapavan.rustRelease=true \
    --project-cache-dir .gradle-advanced :app:assembleDebug && cd ..
lab/byte-count/fixture/build.sh --lab-phone
# From the maintainer's own terminal, one at a time (the lane guard reads each path):
adb -s SERIAL install -r android/app/build-advanced/outputs/apk/debug/app-debug.apk
adb -s SERIAL install -r build/byte-fixture-lab-phone/byte-fixture-lab-phone-in.apk
adb -s SERIAL install -r build/byte-fixture-lab-phone/byte-fixture-lab-phone-out.apk
adb -s SERIAL install -r build/byte-fixture-lab-phone/byte-fixture-lab-phone-reader.apk
# The run; ADDRESS is this computer's on the phone's Wi-Fi.
lab/byte-count/run.sh --phone --installed --serial SERIAL --bind ADDRESS \
    --package org.visadahyu.datapavan.advanced.lab --out build/byte-log/a40
```

The A40's kernel counts with `xt_qtaguid`, which counted sent bytes 10 to 29 % above what was moved
([the guided check's spike](2026-11-guided-check.md)): `left-out` may fail there on the sent side for that reason alone.

## Results

None yet.

## Not covered

- **Other users and profiles.** An app with usage access reads its own user's apps only (ADR 0022). The spike runs in the main
  user alone: a work profile, a private space or a second user is not measured, and the product must name them as not seen.
- **Push.** A message pushed through Google's service comes over a connection that Google Play services keeps, not the app.
  Showing whose count it enters needs an app registered with Firebase and is not run; the runs list Google Play services'
  UID, and an app's own traffic once woken is its own.
- **Apps through a chosen tool or a WireGuard tunnel** (W6, W7). Android repeats beneath only what Advanced itself moved there;
  through a tool, the tool's UID moves it. By the rule for "repeated" that could hide a surplus and not make one up, by
  reading the code; it is not measured.
- IPv6, which the emulators' network does not carry end to end; phones, until the A40 runs; Android 15 and 17 beyond W4's
  record, which holds no app left out and no reading by the product's call.
