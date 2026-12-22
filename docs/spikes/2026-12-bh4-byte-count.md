# Spike: Android's own count of an app's bytes, inside and outside the tunnel (BH4, December 2026)

DESIGN §13.3's BH4 asks, before Advanced states a surplus, for a spike: does Android's own count of an app's bytes, read
between two readings by [ADR 0025](../decisions/0025-guided-check-and-traffic-facts.md)'s method, let the product say that
traffic went around its tunnel, on each Android version; and where it does not, that no surplus is stated there.

**Status: run once, on 2026-12-22 (run 50966200597).** Android 13, 14 and 16 pass; 10, 11 and 12 are not judged yet, for
faults of the lab's that are fixed since, and need a second run. Every version read so far repeats an inside app's bytes on
the network beneath, so a surplus can only be told with the tunnel's own count beside Android's; what is stated that way is
never too much in these runs, and can be too little (below, "What it means").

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

Around each case, a snapshot of: Android's count by the shell (`dumpsys netstats`, once Android was made to count, which each
snapshot says how: by the shell, by the image's root where it refuses the shell, or by the reader's own query), split into the
VPN's network and those beneath; Android's count by the call the product makes (`querySummary` for Wi-Fi and mobile data, ADR 0022,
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
- anything between fails. The 90 % is this spike's own bar, not the design's.

What Android's own services fetch for an app is counted under the app by Android and under the service by the tunnel. So a
surplus is named as theirs as far as the tunnel carried bytes for the download provider or the resolver that Android does not
count as theirs.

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
app leaves no surplus once it is named as its services').

A snapshot that did not make Android count, or in which an app's count was still growing with nothing moved since, is not
judged; nor is any surplus where the case `inside` could not say which kind of version it is.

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
`lab/byte-count/emulator-images.tsv`. Chosen versions run alone by hand (`-f android=11`) or by a line
`Bytes-spike-versions: 10 11 12` in the pushed commit's message. A job is green only where its version passes; its verdict is in the job's summary, and
its files are the artifact `byte-log-android-N`. Android 15 and 17 are W4's record, and are not run.

### The A40 (commands written, not run)

It needs the maintainer's word, Advanced 0.2.1's tunnel off for its length, and this computer's firewall open to the phone on
port 8798, TCP and UDP. The run changes no setting, so `mobile`, `switch` and `edge` are left out; it keeps the counts of the
project's own apps and of Android's download provider alone, and stops if a call is up or a VPN is on. The shell may not make
Android 11 count, so there each snapshot waits for the reader's own query.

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

Run 50966200597 (2026-12-22, at 2b1a1919), one emulator per version, from its artifacts, read again with the check as it now
stands (copies; the artifacts are as they came). Its six jobs were red.

| Android | Verdict | An inside app's bytes repeated beneath (`inside`) | Left out, against the server | Inside, 10 MB: surplus | 2 MB around: shown |
|---|---|---|---|---|---|
| 10 | **not judged**: the control case stalled (ours) | 100 % received, 100 % sent | +1.7 % | 0 | not measured |
| 11 | **not judged**: Android not made to count (ours) | read by hand: 99 %, 67 % | not measured | not measured | not measured |
| 12 | **not judged**: Android not made to count (ours) | not measured | not measured | not measured | not measured |
| 13 | **passes** | 100 %, 96 % | +1.7 % | 0 | 94 % |
| 14 | **passes** | 100 %, 99 % | +1.7 % | 0 | 97 % |
| 16 | **passes** | 99 %, 99 % | +1.7 % | 0 | 97 % |

"Left out" is the case `left-out`, with headers; every case of an app left out lay within 2.1 % (10, 13, 14, 16).

**Why each job was red, and whose it is.**

- **All six: the check's.** The reader also asked for the fixtures' traffic by Android's tags. Android refuses that to an app
  that asks about another ("cannot access tag information from a different uid"), on all six versions, and the check threw
  the whole reading away with it. The refusal is a finding (question 5); the counts beside it were whole. With it came a rule
  that could not work: `named` had counted on those tags. It now goes by the tunnel's count of Android's own services. That
  rule was made from this run's files, so 13, 14 and 16 pass `named` on the data it was made from; the second run tests it.
- **Android 12's `tunnel` line: the runner's.** `run.sh` asked Android to count as the shell and threw the answer
  away. The gaps lab saw Android 11's and 12's images refuse that on 2026-12-17 (`NETWORK_STACK`), and the files fit it: the
  snapshot held what Android had last counted by itself, and 902.6 kB of the session's last datagrams came only in a later
  one. The run now asks as the image's root where the shell may not, writes down how each snapshot was made, and the check
  refuses one that was not.
- **Android 11's `kind` line: Android's.** The same refusal voids 11's snapshots, but this one can be read by hand: the VPN's
  network held all the tunnel had counted (5,202.8 kB sent), while beneath only 3,509.2 kB were the app's and 1,723.2 kB
  stayed on Advanced's own count, which together are the whole. This is Android moving a VPN's traffic to the apps in part
  (next section). Whether 11 fails `kind` is for the second run.
- **Android 10's control case: the case's timing.** The tunnel is set up again when an app is left out or taken back. The
  download that followed began 15 ms before the engine had taken the new tunnel, and stood still after 341 kB. The run now
  waits for the engine. Why that one connection never went on was not looked into.
- **Android 10's shell dump: the check's.** It also lists Android's own notes of what it moved to the apps (`DBG_VPN_IN`,
  `DBG_VPN_OUT`), which the check had added to the traffic.

### 1. Inside and outside the VPN

- **The VPN's network** holds an inside app's bytes under the app's UID, equal to the tunnel's own count to within 0.01 % on
  13, 14 and 16. On 10 the received bytes are equal and the sent ones 1.8 % below.
- **The network beneath holds them again,** under the app's UID, on 10, 13, 14 and 16 as W4 saw on 11. Adding up every network
  counts an inside app twice on each of them, and the Wi-Fi and mobile totals the audit shows (ADR 0022) hold its traffic.
- **Not always whole.** Sent bytes fall short most: by 1.8 % (10), 3.9 and 8.7 % (13), 0.8 and 5.8 % (14), 1.0 and 21.1 %
  (16) in the cases `inside` and `together`, and by a third in 11's `inside`; received ones by 1 % at most there. The large
  shortfalls, 0.2 MB and more, stood on Advanced's own count instead, to within 6 %; the small ones, up to 60 kB, mostly did
  not. The code cited above explains the large ones: at each count Android moves to an app no more than Advanced had by then
  sent on for it, so what the app has just handed to the tunnel, and Advanced sends a moment later, stays with Advanced.
- **The tunnel's own.** Advanced's UID on the VPN's network holds the engine's own loop through the tunnel, which grows with
  every app's traffic; outside, it holds its own requests and what was not moved to the apps.
- **The product's call** gives exactly what the shell's dump holds outside the VPN. Asked for the VPN's network it returns
  nothing (`null`), on every version.

### 2 and 3. An app left out, an app inside, and the control

An app left out is counted outside to within 2.1 % of the server's count, over Wi-Fi and mobile data, alone and beside the
app inside. The app inside had no surplus in any case, by the rule for bytes repeated beneath. Of the 2 MB that did go around
the running tunnel, that rule showed 94 to 97 % on 13, 14 and 16.

When the list of apps left out changes, Android replaces the VPN. On Android 10 the log shows the old one's rules for the apps
removed 0.2 s before the new one's were set, both times. No case measured what an inside app sends in that moment; if it goes
around, a surplus that says so is true.

### 4. How late, and what two readings miss

- **A poll's delay.** A reading within Android's 15 seconds of the last query mostly holds nothing of the traffic just made
  (0 % after 6 s on 10, 14 and 16; on 13 Android had counted by itself). A reading 16 s after the last query held all of it.
- **A restart of the network part.** With a reading before the tunnel's end and one after its start, neither window had a
  surplus, even where the start's reading came 2 to 4 s after the last query: Android counts by itself when a VPN comes or
  goes. Two readings that span the restart would state the 1 MB moved with no tunnel, nearly whole, as a surplus. So the
  product reads at each start and end, and never across one.
- **An edge of Android's two-hour records** loses nothing between two readings of the same long period (13: +0.45 % for the
  app left out, no surplus inside); one reading from the session's start would have held 59 % of it. On 10, 14 and 16 the
  statistics kept the network's time, not the clock set for the case, so no edge was crossed.
- **The network beneath changing** from mobile data to Wi-Fi in the middle of a session left no surplus.

### 5. What Android sends for an app

| | Android counts it under | The tunnel sees it as |
|---|---|---|
| A file by DownloadManager | the app that asked, tagged as a download | the download provider's |
| Lookups, Android 13, 14 and 16 | the app, tagged as DNS | the app's |
| Lookups, Android 10 | the resolver (UID 1051) | the resolver's |

- For an inside app, a 2 MB download by DownloadManager is therefore a surplus of 2.1 MB by the plain rule, though all of it
  went through the tunnel. The tunnel's count of the download provider names it.
- **Tags cannot name it.** An app may not read another app's tags. They would prove nothing either: an app that put the tag
  of Android's downloads on its own socket had all of it recorded under that tag, on 10, 13, 14 and 16.
- On Android 11, DownloadManager could not fetch for the app left out: the provider is inside the tunnel and may not use the
  network beneath ("Binding socket to network 100 failed: EPERM"), and it kept retrying. On 10, 13, 14 and 16 it could.

### What it means for the product

- A surplus is the app's count outside, less the tunnel's own count of it, less what the tunnel carried for Android's own
  services and Android does not count as theirs.
- **It is a lower bound.** Bytes that did go around are hidden as far as Android left the app's own bytes out beneath: up to
  1.7 MB beside a 10 MB session in this run (11, read by hand; 1.1 MB on 16). Where that is much, Advanced's own count
  outside shows most of it, and Advanced can read that in the same window. So "at least this much went around" can be said,
  and "nothing went around" cannot.

## Not covered

- **Other users and profiles.** An app with usage access reads its own user's apps only (ADR 0022). The spike runs in the main
  user alone: a work profile, a private space or a second user is not measured, and the product must name them as not seen.
- **What naming can hide.** The download provider works for every app, so while it fetches, a true surplus of the same size in
  the same window would be named as its work.
- **Push.** A message pushed through Google's service comes over a connection that Google Play services keeps, not the app.
  Showing whose count it enters needs an app registered with Firebase and is not run; the runs list Google Play services'
  UID, and an app's own traffic once woken is its own.
- **Apps through a chosen tool or a WireGuard tunnel** (W6, W7). Android repeats beneath only what Advanced itself moved there;
  through a tool, the tool's UID moves it. By the rule for "repeated" that could hide a surplus and not make one up, by
  reading the code; it is not measured.
- IPv6, which the emulators' network does not carry end to end; phones, until the A40 runs; Android 15 and 17 beyond W4's
  record, which holds no app left out and no reading by the product's call.
