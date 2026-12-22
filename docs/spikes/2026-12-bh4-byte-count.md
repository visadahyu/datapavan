# Spike: Android's own count of an app's bytes, inside and outside the tunnel (BH4, December 2026)

DESIGN §13.3's BH4 asks, before Advanced states a surplus, for a spike: does Android's own count of an app's bytes, read
between two readings by [ADR 0025](../decisions/0025-guided-check-and-traffic-facts.md)'s method, let the product say that
traffic went around its tunnel, on each Android version; and where it does not, that no surplus is stated there.

> **Being rewritten (2026-12-22).** A review of the first three runs found that the rule below can state traffic that never
> went around, and that only Android 15 had a whole run. The rule, the check and the cases have changed since:
> `lab/byte-count/check.py` says what they are now. The verdicts, tables and conclusions of this page are the first check's, and
> hold no more until they are rewritten from a run of the new one on all seven versions. By the new check, none of the three runs
> is whole: Android 10 fails `around` as before, and the other six are not judged. Two things the three runs show when read
> again with it:
>
> - naming the download provider and the resolver is not enough. Google Play services moves bytes for other apps too, and
>   Android counts them under those: with it left out, the rule states up to 309, 235 and 336 kB of an app that went nowhere but
>   through the tunnel, on Android 12, 13 and 14. The new rule takes off what the tunnel carried for every app that may have
>   Android count its traffic under another (`UPDATE_DEVICE_STATS`);
> - in 19,219 windows of the apps inside, between any two snapshots of the three runs, the new rule goes at most 1.7 kB beyond
>   what Android's own split leaves outside the VPN, which the shell can see and an app cannot.

**Status, of the first check: Android 11 to 16 pass all that ran on them, each on one emulator, over three runs on 2026-12-22; Android 10 fails
one expectation, `around`, twice, and holds it once a reading is taken before each replacement of the tunnel (`replaced`).**
All seven repeat an inside app's bytes on the network beneath, so one rule serves them: a surplus is Android's count outside
the VPN less the tunnel's own count. It never stated too much. It can state too little, and on Android 10 it showed only 23
and 24 % of what went around when the tunnel was replaced in the same window with no reading (below, "What does not show").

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
| replaced | `around` again, with a reading before each replacement of the tunnel, 16 s after the last query, and one after it |
| late | 300 kB each, below the 2 MB at which Android counts by itself; then readings at once, after some seconds, and 16 s after the last query |
| restart-slow, restart-quick | a reading before the tunnel's end and one after its start, with 1 MB between with no tunnel; the start's reading 16 s after the last query, or at once |
| download-in, download-out, dns-in, dns-out | a 2 MB file by DownloadManager, and 60 lookups, for each app: whose count grows |
| tag-own | the app left out puts the tag of Android's downloads on its own socket, as any app may: whether a tag proves who moved the bytes |
| mobile, switch | smaller sessions on mobile data; then the network beneath changing to Wi-Fi during a session |
| edge | a session across a two-hour edge of Android's records, the emulator's clock set just before one |

### The check (`lab/byte-count/check.py`)

Judged, each with a test that breaks it in the self-test: `kind`, `left-out` (question 2), `inside` (question 3), `around` (of the
2 MB at least 90 % show, and no more than they were), `replaced` (with the readings: the 2 MB within 5 % in the window between
the replacements, no surplus in the windows inside, and at least the floor of `around` over the whole session), `call` (the
product's call gives what the shell's dump holds), `tunnel` (where the bytes are repeated, the tunnel's own count is within
5 % of Android's), `fresh` (a reading 16 s after the last query holds the traffic), `restart` (the slow case has no surplus
inside either window) and `named` (what Android fetched for an inside app leaves no surplus once it is named as its
services').

A snapshot that did not make Android count, or in which an app's count was still growing with nothing moved since, is not
judged; nor is any surplus where the case `inside` could not say which kind of version it is.

Told as facts and not judged: the quick restart, a pair of readings that spans a restart, the network's change, the edge, who
holds Android's own traffic, and whether an app can wear Android's tag. A fact above the bound says so in capitals.

A tag names what Android fetched for an app, but `TrafficStats.setThreadStatsTag` lets an app set any tag on its own sockets.
If `tag-own` shows that Android records it, the product may say of such bytes "tagged as Android's downloads", beside the
app's count, and never leave them out.

**The floor of `around`** follows from the design's two bars, not from the runs: a surplus is made of the count of bytes
outside, which may be 5 % off, and of the count of an app inside, which may be off by 1 % of its session or 64 KB. Of 2,055 kB
in a session of 10 MB that leaves 1,852 kB, 90 %. It was set after the first two runs, whose shares were known; before, `around` asked
only for more than 100 kB, which let 24 % pass. In `replaced`, the window between the replacements holds the 2 MB alone, since
the lab can send an app's bytes around only by leaving it out: bytes that go around beside the app's own in the tunnel are
measured by the sum over the whole session alone.

**The verdict** of a version: it passes, or it fails and the summary says why, or the run was not whole and it is not judged.
A version that fails gets no surplus stated.

### Where

`.github/workflows/bytes-spike.yml`: one build, then one job per version, Android 10, 12, 13, 14 and 16, 11 to show how its
double count is told, and 15, since W4 records no repeat there while 14 and 16 have it, on a push to `bh4-spike` that changes
what it runs, or by hand. Each image is pinned by `lab/byte-count/emulator-images.tsv`. Chosen versions run alone by hand
(`-f android=11`) or by a line `Bytes-spike-versions: 10, 15` in the pushed commit's message. A job is green only where its
version passes; its verdict is in the job's summary, and its files are the artifact `byte-log-android-N`. Android 17 is not
run: its image does not hold up on GitHub's runners ([BH2's record](2026-12-bh2-sensor-log.md), "Where").

### The A40 (commands written, not run)

It needs the maintainer's word, Advanced 0.2.1's tunnel off for its length, and this computer's firewall open to the phone on
port 8798, TCP and UDP. The run changes no setting, so `mobile`, `switch` and `edge` are left out; it keeps the counts of the
project's own apps, and the bytes alone of Android's services that move them for other apps, and stops if a call is up or a VPN is on. The shell may not make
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

Three runs on 2026-12-22, one emulator per version: 50966200597 (at 2b1a1919), read again with the check as it stood after it;
50974600878 (at 871fbdef), Android 10, 11 and 12 alone, whose first attempt on 10 never booted its emulator and was repeated;
and 50986632501 (at 1ebabd38), Android 10 and 15 alone, the first with the case `replaced`. The figures of 10 and 15 are the
third run's, those of 11 and 12 the second's, those of 13, 14 and 16 the first's.

| Android | Verdict | `inside`: repeated beneath, received and sent | An app left out, at most off the server's count | An app inside, 10 MB: surplus | 2 MB around: shown |
|---|---|---|---|---|---|
| 10 | **fails `around`**, holds the rest, `replaced` among it | 100 %, 100 % | 1.8 % | 0 | **23 %**; 102 % between two readings |
| 11 | **passes** | 100 %, 99.9 % | 2.1 % | 0 | 97 % |
| 12 | **passes** | 100 %, 99.4 % | 2.2 % | 0 | 99 % |
| 13 | **passes** | 100 %, 96 % | 2.1 % | 0 | 94 % |
| 14 | **passes** | 99.9 %, 99 % | 2.1 % | 0 | 97 % |
| 15 | **passes** | 99.5 %, 99.1 % | 2.2 % | 0 | 95 %; 102 % between two readings |
| 16 | **passes** | 99 %, 99 % | 2.1 % | 0 | 97 % |

The table reads every run by the floor of `around` as it stands now; the second run's own summary, made before it, says that 10
passes. The case `replaced` has run once on 10 and once on 15, and on no other version. The rule `named` was made from the
first run's files, and 10, 11, 12 and 15 then held it on files it was not made from; 13, 14 and 16 held it only on those it
was made from.

**A reading before each replacement saves Android 10's count.** In `replaced` the tunnel was replaced twice, as in `around`.
Android left 2 kB on Advanced's own count, against 4,117 kB in `around` of the same run; the window between the replacements
showed all of the 2 MB (2,102 of 2,055 kB, +2.3 %), the two windows inside no surplus, and the session as a whole 97 % of
it. The verdict of 10 stays "fails", since `around` is what a product without those readings would state.

**Why the first run was red on all six.**

- **The check's, on all six.** The reader also asked for the fixtures' traffic by Android's tags. Android refuses that to an
  app that asks about another ("cannot access tag information from a different uid"), and the check threw the whole reading
  away with it. `named` had counted on those tags; it now goes by the tunnel's count of Android's own services.
- **The runner's, on 11 and 12.** `run.sh` asked Android to count as the shell and threw the answer away. In the second run
  both images refused the shell, and all their snapshots were made as the image's root. In the first, 902.6 kB of 12's
  session came only in a later snapshot.
- **The case's timing, on 10.** A download began 15 ms before the engine had taken a new tunnel, and stood still after 341 kB.
  The run now waits for the engine. Why that one connection never went on was not looked into.
- **The check's, on 10.** The shell's dump there also lists Android's own notes of what it moved to the apps (`DBG_VPN_IN`,
  `DBG_VPN_OUT`), which the check had added to the traffic.

### 1. Inside and outside the VPN

- **The VPN's network** holds an inside app's bytes under the app's UID, equal to the tunnel's own count to within 0.01 % on
  11 to 16. On 10 the received bytes are equal and the sent ones 1.8 to 2.0 % below.
- **The network beneath holds them again,** under the app's UID, on every version run. Adding up every network counts an
  inside app twice, and the Wi-Fi and mobile totals the audit shows (ADR 0022) hold its traffic.
- **The tunnel's own.** Advanced's UID on the VPN's network holds the engine's own loop through the tunnel, which grows with
  every app's traffic; outside, it holds its own requests and what was not moved to the apps.
- **The product's call** gives exactly what the shell's dump holds outside the VPN. Asked for the VPN's network it returns
  nothing (`null`), on every version.

### 2 and 3. An app left out, an app inside

An app left out is counted outside to within 2.2 % of the server's count, over Wi-Fi and mobile data, alone and beside the
app inside. The app inside had no surplus in any case of the three runs.

### What does not show

Bytes that go around are hidden as far as Android leaves the app's own tunnel bytes out beneath. The worst of each version,
over every case of the run the table above names (of 10, over the second and the third), beside what the app moved that way
in the tunnel:

| Android | Received | Sent |
|---|---|---|
| 10, the tunnel replaced | **4,165 kB beside 8.3 MB** | 30 kB beside 0.1 MB |
| 10, otherwise | 363 kB beside 4.2 MB | 102 kB beside 5.2 MB |
| 11 | 59 kB beside 8.3 MB | 28 kB beside 0.1 MB |
| 11, first run, `inside` and `together`, read by hand | 51 kB beside 5.2 MB | **1,694 kB beside 5.2 MB** |
| 12 | 257 kB beside 4.1 MB | 32 kB beside 0.1 MB |
| 13 | 92 kB beside 8.3 MB | 450 kB beside 5.2 MB |
| 14 | 341 kB beside 4.2 MB | 301 kB beside 5.2 MB |
| 15 | 31 kB beside 5.3 MB | 128 kB beside 0.2 MB |
| 16 | 76 kB beside 8.3 MB | **1,098 kB beside 5.2 MB** |

- **It goes by the moment, not the version.** Android 11 left 1,694 kB of the session's 5.2 MB sent out in the first run (its
  snapshots are void, but the VPN's network held all the tunnel had counted), with 1,723 kB on Advanced's own count; in the
  second it left out 7 kB, with none on Advanced's. The code cited above explains it: at each count Android moves to an app no
  more than Advanced had by then sent on for it, so what the app has just handed over, and Advanced sends a moment later,
  stays with Advanced. When Android counts is its own affair: about each 2 MB, and whenever an app or the system asks.
- **The network beneath changing** in mid-session costs most of the received ones: 257 to 363 kB of 4.2 MB on 10, 12 and 14.
- **Replacing the tunnel, on Android 10.** The list of apps left out changed twice in the case `around`, and 4,113 kB, one
  whole 4 MB download, stayed on Advanced's count; the third run left 4,117 kB there, and the first, though its case stalled, 4,114 kB.
  Android 10 takes the new list of VPNs before it counts the last bytes of the old one, so it no longer knows whose they are
  [code: `NetworkStatsService.java` android10-release, `updateIfaces`; lab: the download ended 0.1 s before the new tunnel,
  with no count between]. On 11 to 16 the same case hid 116 kB at most.
- **Advanced can see most of it.** Of every shortfall of 0.2 MB and more, Advanced's own count outside, which it can read in
  the same window, held at least 79 %, in every run. The smaller ones mostly do not show there.

### 4. How late, and what two readings miss

- **The delay is Android's limit on questions, not on counting.** A reading holds all of the traffic only when no query came
  in the 15 seconds before it. The lab's readings 17 s after the last query, 23 s after the traffic, held all of it on every
  version; those 6 s after it held nothing on 10, 11, 12, 14, 15 and 16, and all of it on 13, where Android had counted by itself.
  Each query starts the 15 seconds again, another app's too, which Advanced cannot see (ADR 0025).
- **A tunnel that comes or goes makes Android count.** A reading as soon as the tunnel was up, 2 to 4 s after the last query,
  already held the 1 MB moved before it, on every version.
- **What this asks of the product's reading times:**
  1. the start's reading once the tunnel is up; it needs no wait;
  2. the end's reading before the tunnel goes down, with no query of Advanced's own in the 15 seconds before it. Where the
     tunnel cannot wait, the window ends at the last good reading;
  3. a tunnel replaced (the apps left out, the addresses) is an end and a start: a window never spans it. On Android 10
     what was moved since the last count is otherwise lost to the app. A reading before the replacement saves it (`replaced`,
     on 10 and 15), as one before a stop does (`restart`, 19 kB short at most);
  4. two readings that span a restart state what moved with no tunnel as a surplus (0.99 to 1.03 MB of the 1 MB here).
- **An edge of Android's two-hour records** loses nothing between two readings of the same long period (13: +0.45 % for the
  app left out, no surplus inside); one reading from the session's start would have held 59 % of it. On the other versions
  the statistics kept the network's time, not the clock set for the case, so no edge was crossed.

### 5. What Android sends for an app

| | Android counts it under | The tunnel sees it as |
|---|---|---|
| A file by DownloadManager | the app that asked, tagged as a download | the download provider's |
| Lookups, Android 11 to 16 | the app, tagged as DNS | the app's |
| Lookups, Android 10 | the resolver (UID 1051) | the resolver's |

- For an inside app, a 2 MB download by DownloadManager is therefore a surplus of 2.1 MB by the plain rule, though all of it
  went through the tunnel. The tunnel's count of the download provider names it, on every version run.
- **Tags cannot name it.** An app may not read another app's tags. They would prove nothing either: an app that put the tag
  of Android's downloads on its own socket had all of it recorded under that tag, on every version run.
- On Android 11, in both runs, DownloadManager could not fetch for the app left out: the provider is inside the tunnel and
  may not use the network beneath ("Binding socket to network 101 failed: EPERM"), and it kept retrying. On the others it
  could.

### What it means for the product

- A surplus is the app's count outside, less the tunnel's own count of it, less what the tunnel carried for Android's own
  services and Android does not count as theirs.
- **It is a lower bound,** on every version run: "at least this much went around" can be said, "nothing went around" cannot.
- When the list of apps left out changes, Android replaces the VPN. On Android 10 the log shows the old one's rules for the
  apps removed before the new one's were set, 0.05 to 0.2 s, each time. No case measured what an inside app sends in that
  moment; if it goes around, a surplus that says so is true.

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
- IPv6, which the emulators' network does not carry end to end; phones, until the A40 runs; and 17 beyond W4's record, which holds no app left out and no reading by the product's call.
