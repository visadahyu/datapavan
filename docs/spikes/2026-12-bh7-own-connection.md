# Spike: apps that keep a connection of their own (BH7, December 2026)

DESIGN §13.3's BH7 asks, before an app's page and "Now" state that an app kept a connection of its own open in the
background, for a spike: through a forced Doze night, is a lab app that keeps a WebSocket open stated, with its rhythm, and
is one that relies on the system's push service never stated?

**The product's rule is another since its audit** ("The rule as corrected after its audit", below), and its first run passed on all four
versions ("The runs that will judge it"). What the product says on the screen is under "On the screen". What follows up to there is the
spike as it was.

**Status of the spike: done on the emulators. Three runs on 2026-12-22, each on Android 10, 12, 15 and 16, one emulator a version; the rule
was corrected on the first two, and the third, which it had not seen, passed on all four.** A review then found four faults
that no night held, by made-up data; they are corrected, and what the rule says of the twelve nights changed in one statement of
62 ("What the review found"). **The corrected parts have met no night yet:** they are conditions
of the product's unit, below. In every one of the twelve
nights the two apps that kept a WebSocket in a foreground service were stated at each reading once ten minutes had passed, and
in the third so was a messenger whose server speaks first at uneven times. In the third night nothing that only looks like
it was stated. Open: the A40, Android 17, and what is under "Not covered".

| Run | Code | Android 10 | Android 12 | Android 15 | Android 16 |
|---|---|---|---|---|---|
| 51005703202 | ad447a85 | red: `length`, `stack` | red: `length`, `stack` | red: `length`, `stack` | red: `length` |
| 51026102324 | d5f1dfb6 | red: `length` | passes | red: `never` | passes |
| 51042342316 | 9e2a4037 | **passes** | **passes** | **passes** | **passes** |

## The questions

1. Through a forced Doze night, light and deep, with its windows, what does Advanced's own connection log see of an app that
   keeps a WebSocket open: the connection's life, the rhythm and size of its keep-alives, its reconnects; in a foreground
   service and with none; exempt from battery optimisation and not?
2. Which rule states "kept a connection of its own open in the background" for that app every time, with its destination, how
   long, its rhythm and its bytes, and never for an app that relies on the system's push service? And on what looks like it
   and is not: a long download, a poll every few minutes, a connection left idle that the server closes?
3. What do an app's manifest and Android tell without the network: whether it is built for the system's push service,
   whether Android exempts it from battery optimisation, whether it ran a foreground service?
4. Can a keep-alive carried by the TCP stack alone, by a WebSocket ping, or by the app's own messages be told apart by what
   the engine sees, and what does the engine not see?

## What was known

- **Doze** takes the network from apps while it lasts, and gives it back in short windows; an app that runs a foreground
  service, or that the user or the maker exempted from battery optimisation, keeps it ([Android: Doze and App
  Standby](https://developer.android.com/training/monitoring-device-state/doze-standby), [power management
  limits](https://developer.android.com/topic/performance/power/power-details)). The first page tells apps that need a
  persistent connection to use Firebase Cloud Messaging instead, and accepts the exemption for messengers that cannot.
- **Android's freezer.** From Android 11 Android can freeze an app that is out of use; from 14 it does so 10 seconds after the
  app is cached, and ends the TCP sockets of an app whose processes are all frozen ([Android: cached apps
  freezer](https://source.android.com/docs/core/perf/cached-apps-freezer)). From 15 an app outside a valid lifecycle gets an
  error when it asks for the network ([Android 15, all
  apps](https://developer.android.com/about/versions/15/behavior-changes-all)). So an app that keeps its own connection needs
  a foreground service or something as strong; the versions run are on both sides of these changes.
- **The engine ends each TCP connection inside the phone** ([ADR 0012](../decisions/0012-packet-engine.md)): Android's own
  stack answers the app, and the engine opens a connection of its own to the server. The app's TCP keep-alives are answered
  there and never leave the phone; the engine's connection has the kernel's, after about two hours
  (`core/net/src/engine/upstream.rs`, `connect_tcp`; `tcp.rs`, `androids_answer`) [code].
- **What the log holds** ([ADR 0037](../decisions/0037-connection-log-storage.md), [ADR
  0046](../decisions/0046-live-activity.md)): a record for each connection and quarter hour, cut where the app's state
  changes, with its name, start, end, bytes, the bytes of the tunnel's packets, and the state. A keep-alive's rhythm is not in
  it: the engine holds each connection's last 120 seconds with a count, no more.

## Method

### The apps (`lab/own-connection/fixture`, one source, one package for each role)

Every app but `push` also takes a partial wake lock as it starts and keeps it, as an app that keeps a connection does: it holds the
processor awake, not the process, and Doze ignores it for an app it restricts. "Nothing" below means nothing but that.

| App | What holds it in the background | Exempt | What it does |
|---|---|---|---|
| `fgs` | a foreground service, its notification allowed | no | a WebSocket, a ping every 30 s; the server drops the connection every 7 min |
| `fgsx` | a foreground service, its notification not allowed | yes | a WebSocket, a message of its own every 60 s; the server sends one now and then |
| `none` | nothing | no | a WebSocket, a ping every 30 s |
| `nonex` | nothing | yes | the same |
| `svcx` | a service with no notification | yes | a WebSocket, an empty text every 240 s, as long as a ping |
| `irregular` | a foreground service | no | a WebSocket on which the server speaks at uneven times, 22 s to 6.7 min apart, and the app only answers (since the second run) |
| `stack` | a foreground service | no | one request, then TCP's own keep-alive every 30 s and nothing else |
| `push` | nothing | no | declares what Google's messaging library declares; keeps nothing; woken five times, it makes one small request |
| `poll` | a foreground service | no | a small request every 3 min; the server closes the connection after 75 s |
| `download` | a foreground service | no | one body with no end, 8 kB a second |
| `stream` | a foreground service | no | 160 kB every 10 s on one connection, as a player fills its buffer |
| `idle` | a foreground service | no | one request, then nothing; the server closes the connection after 11 min; again a minute later |
| `pool` | a foreground service | no | requests at uneven times on one connection, as an app's HTTP client keeps it; the client ends it after 5 idle minutes (since the first run) |
| `pollk` | a foreground service | no | a small request every 3 min on one connection that the server leaves open: the rule's edge, told and not judged |

Two more only answer question 3: `pushes`, which declares the components of the other push services and is never started, and
`reader`, the only one that reads anything of other apps, with the two permissions Datapavan's audit has (seeing the installed
apps, and usage access).

The poller, the download, the stream, the idle connection and the pooled one run in a foreground service, so that nothing but the rule keeps
them from being stated. An app that keeps its own connection opens it again when it ends, after 2 s and then up to 60, and gives
a connection up when a sign of life has no answer in 20 s.

The connections are TLS 1.3 to the lab's own server (`server.py`), each app under a name of its own (`fgs.bh7.invalid`),
which the engine reads from the hello as it does any app's. The server closes a connection that went silent for three signs of
life, as servers do, and logs each connection and each sign of life: that log is the truth.

`push` is registered with no push service: that needs an account at Firebase, and none was made. The lab's broadcast stands for
the push, with the network opened to the app for some seconds as Google's service does. What this leaves out: a message that
really comes through Google Play services, whose own connection carries it.

### The night (`lab/own-connection/run.sh`)

An hour, by Android's own shell commands (`dumpsys deviceidle`): every app opened once and left; the screen off for 6 min with
Doze off; light Doze for 10; its window; deep Doze for 15; its window; deep Doze for 12; and 4 min awake. Every 30 s the run reads
Doze's state and each process's, and asks nothing of Advanced (since the first run, below). After the night it drains the trace
and exports the log, then cuts the log's records every few seconds for two minutes (`log-flush`), so that a keep-alive without
a byte shows its time.

Android's own times are longer: deep Doze's first windows are an hour apart and more. What the hour cannot show is said below.

### What the engine sees

Advanced's debug build with the lab's burst trace (`-Pdatapavan.labTrace=true`), as BH2's spike took it: the log's records
(`log-json`), and for each connection the time and size of each count of the app's bytes. The trace is what the engine could
count in the product; a release build has none. No product code is the spike's own, so no released APK changes.

### The rule

Set before the first run and corrected after it and after the second (`check.py`; "What the rule got wrong"). Of one app and
one destination, at one moment:

- an **exchange** is the bytes of one connection less than 5 s apart; the one that ends the connection is none. The server **began** it
  where its bytes came first and nothing the app had sent was still without an answer;
- a **sign of life** is an exchange in which the app sent something, 10 s or more after the connection opened, while the app was
  not in use (ADR 0046: with its notification, or in the background);
- a connection is **kept,** over one unbroken time out of use, with at least three signs of life, half of them at most 2 kB, both ways
  together, and quiet for nine tenths of the time from the first to the last;
- its **rhythm** is the gap between signs of life, to within a tenth, that fills the most time, where it came at least twice and
  fills half of the time or more; else it has none;
- a **stretch** runs from sign to sign, over one connection or, where they share a rhythm, several to the same destination. It ends where
  the app comes into use, and at a silence of more than 2.5 of the rhythm's gaps. Its time is that in which a connection was open, from its
  opening or from when the app left use, to its last sign of life; two at once count once;
- the app **kept a connection of its own open** in each stretch of ten minutes or more, and in no shorter one;
- **without a rhythm** a stretch is one connection's alone, ends at a silence of ten minutes, and counts only where the server began at
  least two of its exchanges;
- **where the app's own signs of life give nothing,** those in which the server alone spoke count too, if the app's network stack
  acknowledged them and they have a rhythm.

Why so:

- **The app must have sent something, or its stack must have answered.** An app that Android cut off from the network does
  neither, while its connection may still be open in the engine and the server may still send. So the time ends at the last sign
  of life, never at the moment of the reading.
- **Three signs of life, each after the opening.** A request on a new connection, and the bytes of its end, are two at most.
- **Small, and mostly quiet.** A download is one long exchange; a player's buffer is quiet between its parts, and large.
- **A stretch, not a sum.** An app that syncs for a minute each hour keeps nothing, in however many hours. One whose server drops
  it every few minutes does: `fgs`'s signs of life were 62.0 to 62.5 s apart at each drop, in all twelve nights, 2.1 of its 30 s. A sign,
  the drop, the reconnect and the next sign are two gaps and a little; the bound of 2.5 is that.
- **Who speaks first.** A client's requests are begun by the app. On a connection kept for messages the server begins some,
  unasked, and the app answers. An answer that comes late is no beginning. Two, since the end of an idle connection can look
  like one.
- **The gap that fills the time,** not the most frequent one: a message between two signs of life makes two short gaps of one.

A connection on which the app sends nothing and its TCP stack does is told apart by the log's own counts, packets with no
byte of the app's, and is not stated by the rule above.

A poller whose server keeps its connection open (`pollk`) does keep a connection of its own open, with small exchanges in a
rhythm. By what the engine sees it is the same thing, and the statement is true of it. So the words must state the
connection and its rhythm, never why it is kept.

### The check (`lab/own-connection/check.py`)

The truth is not summed as the rule sums: it walks through the signs of life the server heard, in order, on whatever connection,
and adds the time one was open between each two, unless more passed than a reconnect needs. A rule that adds up connections
far apart fails on it. The check reads the rule every five minutes of the night, as "Now" could be opened at any
time. Judged, each with a test that breaks it
in the self-test:

| Expectation | Holds when |
|---|---|
| `log` | each connection the server had is one flow of the log, of its app, under its name, with its start and its end |
| `stated` | an app whose connection the server saw kept for ten minutes is stated, under its name; one whose connection it did not is not |
| `length`, `rhythm`, `size` | the time stated is the server's, to a minute or 5 %; the rhythm is the one the app was set to, to 2 s or 5 %; the bytes of an exchange are those its frames make in TLS |
| `first` | how many exchanges are stated to have been begun by the server is what its log says, to within one |
| `never` | `push`, `poll`, `download`, `stream`, `idle` and `pool` are stated at no reading |
| `stack` | TCP's keep-alive alone is not stated by the app's bytes, and the log's packets give its time, and its rhythm to a fifth |
| `push`, `exempt`, `service` | the reader's calls name exactly the apps that declare each push service's component, that the run exempted, and that ran a foreground service |

Whether `none` and `nonex` keep their connection is for the runs to tell, so the server's log decides at each reading whether they
are to be stated. An app's time out of use begins when its own screen was left, by its own log, with ADR 0046's 30 seconds.
Within a minute of the ten on either side, nothing is judged. Where the server gave an app up as silent, the
log may hold the connection open longer: told, and not judged.

A run is not judged where Doze did not hold (light in half of its phase's samples, deep in four fifths), the engine started anew,
the trace dropped a count, the device's clock was set, the run itself lifted Android's freezer in the night, or an app never
reached the server. Told as facts: each app's signs of life
in each phase, why its connections ended, how long a connection stayed open in the log after its last byte, the processes'
states, the sizes of a ping and of an app's own message, and what the same rule states of the image's own apps.

### Where

`.github/workflows/connection-spike.yml`: one build, then a job each for Android 10, 12, 15 and 16, on a push to `bh7-spike` that
changes what it runs, or by hand. Each image is pinned by `lab/own-connection/emulator-images.tsv`. A job is green only where its
version passes. **Android 17, which the design names, is not run:** its image does not hold up on GitHub's runners
([ci-flakes.md](../ci-flakes.md); [BH2's record](2026-12-bh2-sensor-log.md), "Where").

### The A40 (commands written, not run)

It needs the maintainer's word, an hour in which nobody uses the phone, Advanced 0.2.1's tunnel off, the phone unlocked at the
start with the screen's timeout at ten minutes, and this computer's firewall open to the phone on TCP port 8805. For the hour the
whole phone is in Doze and believes it is off its charger, so its other apps' messages wait. The run gives both back at its
end, keeps the counts of the project's own apps alone, and stops if a call is up or a VPN is on.

```sh
# The lab's build beside 0.2.1, with the trace, and the lab-phone fixtures.
cd android && ./gradlew --no-daemon -Pdatapavan.edition=advanced -Pdatapavan.labPackage=true -Pdatapavan.labTrace=true \
    -Pdatapavan.rustRelease=true --project-cache-dir .gradle-advanced :app:assembleDebug && cd ..
lab/own-connection/fixture/build.sh --lab-phone
# From the maintainer's own terminal, one at a time (the lane guard reads each path): the lab's build, then each fixture.
adb -s SERIAL install -r android/app/build-advanced/outputs/apk/debug/app-debug.apk
adb -s SERIAL install -r build/connection-fixture-lab-phone/connection-fixture-lab-phone-fgs.apk
#   ... and so for each other name that `lab/own-connection/check.py --roles all 0` lists, pushes and reader.
# The run; ADDRESS is this computer's on the phone's Wi-Fi. `--plan visits` for the other one.
lab/own-connection/run.sh --phone --installed --serial SERIAL --bind ADDRESS --plan night \
    --package org.visadahyu.datapavan.advanced.lab --out build/connection-log/a40
```

## What the manifest and Android tell (question 3)

**Built for a push service.** An app that receives messages declares a component for its service's action; Android's package
manager gives the apps that do (`queryIntentServices`, `queryBroadcastReceivers`), with no permission but that of seeing the
installed apps, which the audit has. It also gives components that are not exported, as Google's and Huawei's messaging
services are (Results, question 3).

| Push service | Component and action | Source, read 2026-12-22 |
|---|---|---|
| Google's (Firebase Cloud Messaging) | a service, not exported, for `com.google.firebase.MESSAGING_EVENT`; a receiver for `com.google.android.c2dm.intent.RECEIVE`, guarded by `com.google.android.c2dm.permission.SEND` | [firebase-messaging's own manifest](https://github.com/firebase/firebase-android-sdk/blob/main/firebase-messaging/src/main/AndroidManifest.xml), which the build merges into an app that uses it |
| UnifiedPush, a service of the user's choice | a receiver for `org.unifiedpush.android.connector.MESSAGE`; with the newer library, a service for `org.unifiedpush.android.connector.PUSH_EVENT` | [its specification, AND_3.1.0](https://unifiedpush.org/developers/spec/android/); the service from its library's documents, by search |
| Huawei's | a service, not exported, for `com.huawei.push.action.MESSAGING_EVENT` | [HmsMessageService](https://developer.huawei.com/consumer/en/doc/HMS-References/push-HmsMessageService-cls), by search |
| Amazon's | a receiver for `com.amazon.device.messaging.intent.RECEIVE`, guarded by `com.amazon.device.messaging.permission.SEND` | [Amazon's guide](https://developer.amazon.com/docs/adm/integrate-your-app.html) |
| Xiaomi's | a receiver for `com.xiaomi.mipush.RECEIVE_MESSAGE` | Xiaomi's guide, by search |
| Honor's, OPPO's, vivo's | `com.hihonor.push.action.MESSAGING_EVENT`; `com.heytap.mcs.action.RECEIVE_MCS_MESSAGE` and `com.heytap.msp.push.RECEIVE_MCS_MESSAGE`; `com.vivo.pushclient.action.RECEIVE` | others' integration guides, by search: to be checked against the makers' own before the product names them |

"Built for" is all a declaration says: a library may bring the component into an app that never registers, and an app built for
Google's service may keep a connection of its own besides.

**Exempt from battery optimisation.** `PowerManager.isIgnoringBatteryOptimizations(package)` is public since Android 6 and
answers for any app the caller may see, with no permission (`DeviceIdleController`, `isPowerSaveWhitelistApp`,
android15-release) [code]. The audit calls it for every app already (`Collectors.kt`). It is also true of the apps the maker or
Android exempts, which the user did not choose.

**A foreground service.** Usage events hold its start and its stop, with usage access, from Android 10 (ADR 0046). Basic has
that access too, but reads only totals (ADR 0022, decision 2).

## Kinds of keep-alive (question 4)

By their bytes, before any run:

| | What the engine counts |
|---|---|
| TCP's own keep-alive | packets of 52 bytes each way and not one byte of the app's, in the log's record too |
| A WebSocket ping with nothing in it | 28 bytes sent and 24 received: a frame of 6 and of 2, and 22 of TLS 1.3's record |
| A message of the app's own | its length and the same 28 or 24 bytes; an empty text is as long as an empty ping, to the byte |

So the first is told apart from the others, and those two are not: the frame's kind is inside TLS. `nonex` and `svcx` send one of
each. The words can say "small messages about every 30 s", never "pings".

**Not seen at all:** the apps of another user, a work profile or a private space, which have VPNs of their own; an app left out of
the tunnel (ADR 0041). Of an app that goes through a tool or a WireGuard tunnel of the user's choice, the engine sees the time and
the bytes; the destination is left out unless "Log where these apps connect" is on (ADR 0046, decision 3; `chain.rs`,
`hides`). Its TCP keep-alives go on to the server in a WireGuard tunnel, since its packets do [code, neither run here].

## Results

### The third run: the rule as it stands, on nights it had not seen

Every expectation held on all four versions. The twelve nights read again by the check as it now stands (`check.py --again`, which
leaves out the apps an earlier run did not have yet): ten pass. The first run's nights on 15 and 16 are not judged, since the run
lifted Android's freezer twelve times in each; the guard against that now reads the device's whole log, where the first run's
own list lacks the lifts. That the earlier eight pass proves nothing, since the rule was corrected on them.

| | Android 10 | Android 12 | Android 15 | Android 16 |
|---|---|---|---|---|
| Connections at the server, all of them in the log | 51 | 51 | 49 | 49 |
| Stated at every reading once ten minutes had passed | `fgs`, `fgsx`, `irregular`, `nonex`, `svcx` | the same | `fgs`, `fgsx`, `irregular` | the same |
| `irregular`: open, and exchanges begun by the server | 47.1 min, 18 of 18 | the same | the same | the same |
| `push`, `poll`, `download`, `stream`, `idle`, `pool`: readings stated | 0 of 60 | 0 of 60 | 0 of 60 | 0 of 60 |
| `none`, `nonex`, `svcx`, not kept by the server's log | `none` | `none` | all three | all three |
| Stated of the image's own apps | Google's push connection | the same | the same | the same |

### Why the first run was red on all four

- **The run's own hand, on 15 and 16.** It drained the engine's trace after each phase by `dumpsys activity service`, and that
  command lifts Android's freezer for every app while it runs: the image's log says `freezer override set to true` at each of the
  run's calls and at no other time, and every frozen app was thawed in those seconds. `nonex` and `svcx` opened their
  connection again there, eight seconds each time, and in no other moment of the night. The run now asks nothing of Advanced
  until the night is over, and the check does not judge a night in which the freezer was lifted. The apps in a foreground
  service were never frozen, so what the first run says of them stands. The logs of 10 and 12 show no lift.
- **The check, on `stack`** (10, 12, 15). It left out the log's last record, which is cut when the log is exported, 12 s after the
  night, and so missed 14 of 49 minutes.
- **The log, on `svcx`** (10, 12), below.
- **The rule, on `fgs`** (all four): the first of its faults, below.

### Why the second run was red on 10 and 15

- **The check, on `svcx`** (10): 19.1 minutes stated, 18.0 by the server. It is the log's lag again, and the check's account of it
  was not whole. An app that left the screen while its connection was quiet stays "in use" in that connection's record until two
  minutes before the record's next byte *or its cut at a quarter hour,* whichever is first (ADR 0046, "How it is built": at most 120
  s of a quiet stretch go to the new state). In the first run the byte came first, and the record was 88 s late. Here the quarter
  hour came 140 s after the app was out of use, and the record was 19 s late. The check knew only the byte. The time stated is
  never too long by this, and up to a sign of life's gap too short.
- **The rule as the check applied it, on `pool`** (15): "open for 12.6 min, 6 exchanges, in no steady rhythm" at the last reading. It
  was not a pool of requests that lasted: its last request came after 7.6 minutes, and the sixth exchange was the connection's own
  end, five idle minutes later. The check took only bytes within 5 s of the record's end for the connection's end, and here the
  record ended 27.7 s after them; the engine writes it up to 30 s after its relay ended. The check now also takes an alert's own
  bytes within those 30 s. The engine itself knows when its relay ends, and needs neither.

A pool that asks at uneven times for more than ten minutes on one connection would still have been stated by the rule as it was, though
neither run held one. That is the fourth correction below.

### What the rule got wrong

1. **A connection's end was counted as a sign of life** (first run). TLS's closing alert takes 24 bytes of the app's, or 31. `fgs`,
   whose server drops it every seven minutes, was stated 30 s longer for each connection, and Google Play services on Android 10,
   which let two connections to `android.clients.google.com` go after five idle minutes each, 21.9 minutes instead of 11.9. *Was:*
   every exchange in which the app sent something, 10 s after the opening. *Now:* the one that ends the connection is none.
2. **Short connections were added up whatever ran through them** (first run). With the first corrected, those two connections, 4 and
   8 minutes of requests at uneven times, still came to 11.9 minutes, and two of the Google app's to `www.google.com` on Android 12
   to 10.5. *Was:* all kept connections to one destination together. *Now:* together only where one rhythm runs through them.
3. **One long pause passed for a rhythm** (read again in the first run). Play services' push connection on Android 12 was stated "one
   about every 500 s" at two readings, by a single gap. *Was:* any gap that fills half of the time. *Now:* it must have come twice.
4. **A connection with no rhythm was stated by its length alone** (second run). *Was:* ten minutes on one connection. *Now:* that, and at
   least two exchanges begun by the server.

### What the review found

Four faults, each shown by made-up data and in none of the twelve nights. Each is corrected, with a test in the check's self-test that
fails without the correction.

| | Was | Now |
|---|---|---|
| Time in use counted as background | two minutes in the background, two hours on the screen and one minute more: "open for 123.0 min" | the app coming into use ends the stretch, and its time is taken out |
| Short connections far apart were added up | twelve hourly syncs of a minute: "open for 12.0 min in 12 connections"; and a silence inside a connection counted | only within a stretch, each of ten minutes or more |
| A stream on which only the server speaks was never stated, and this record did not say so | nothing, however long | stated with a steady rhythm, where the app's stack acknowledges it |
| An answer more than 5 s late, with the next request behind it, counted as begun by the server | an uneven pool with two of them: stated at 11.7 min | an answer to what the app had asked is no beginning |

**What changed on the twelve nights, app by app:** `fgs` in the second run on 16, from 9 readings and 45.5 minutes to 8 and 45.0. Its first
record there began with 0.2 s out of use, and the old rule counted the 32 s on the screen after it; the server's log gives 45.0. The other 61
statements are the same to the reading, the tenth of a minute and the count: `fgs` in the other eleven nights, `fgsx` and `pollk` in twelve,
`nonex` and `svcx` in the six on 10 and 12, `irregular` in four, and Google's push connection in ten. No app came to be stated, and none was
lost.

**What parts messages from requests.** The engine sees which side's bytes come first in each exchange. In the twelve nights:

| Connections with a server-begun exchange that the app answered | |
|---|---|
| `fgsx`, whose server sends messages | 15 in each night, exactly the server's own count (2 more fell within 5 s of a sign of life) |
| `irregular`, whose server alone begins (third run) | 18 of 18 in each night |
| Google Play services' push connection | 1 to 4 a night in ten nights; none in the first run on 12, and no such connection there on 10 |
| `pool`, `pollk` and the lab's other requests | none |
| The 1,136 other connections of the image's apps | three, once each: an idle connection that its server ended after four minutes, and the app's answer to that |

So the count parts them, and the "at least two" keeps the end of an idle connection out even where the check did not know it for the
end. What could still pass: a server that keeps an ordinary HTTP/2 connection alive by pings of its own, which the app's library
answers. None did here. No night held a pool of requests that lasted ten minutes on one connection at uneven times, so the
rule's answer to that one, not stated, rests on this count and on made-up data.

### What the rule still misses

- **A messenger that sends seldom and unevenly:** no steady rhythm, and fewer than two exchanges begun by the server on a connection
  that lasts ten minutes. Google's push connection in the first run on Android 12 is one.
- **Uneven connections that each end within ten minutes,** and a stream on which the server alone speaks at uneven times.
- **Messages after something the app sent and got no answer to.** What cannot be told from the bytes: whether the server's next message is
  that answer, and whether what the app then sends is a receipt or a new request. The rule takes the first for an answer and the
  second for a request, so messages behind one count too few. The other way, an answer that comes in parts more than 5 s apart can
  count as one beginning.
- **Anything over UDP,** and a connection whose messages are mostly above 2 kB.
- **An app that means to stay out of it.** It can send unevenly, change its connection or its destination often, use UDP, or fill up
  its messages. The statement is a fact about what was seen, and its absence says nothing.

**The words for "What this view cannot see":** "An app that keeps its own connection is shown once it has kept one open for ten
minutes at a stretch in the background, with small messages at a steady rhythm, or at uneven times where the server began some of
them. Apps that send seldom and unevenly, or over QUIC, can be missed."

### 1. What the connection log sees

- **Each connection's life, whole.** All 597 connections the server had in the twelve nights (45 to 55 each) are in the log under
  their app and name, their start within 0.7 s of the server's. `fgs`'s seven drops show as seven ends and seven new
  connections, 2.0 to 2.5 s later.
- **The rhythm and the size, exact,** in the trace: `fgs`'s pings 30.0 s apart in all nights, on both sides of each step of Doze, 28
  bytes sent and 24 received; `svcx`'s 239.9 to 240.1 s. The log's own records hold the bytes by quarter hour and no rhythm.
- **Who keeps a connection through the night:**

| | Android 10 | Android 12 | Android 15 | Android 16 |
|---|---|---|---|---|
| `fgs`, `fgsx`: a foreground service, exempt or not | all night | all night | all night | all night |
| `nonex`: exempt, nothing holding it | all night | all night | cut 11 to 13 s after it was left | cut 12 to 13 s after |
| `svcx`: exempt, a service with no notification | all night | all night | cut 11 to 13 s after | cut 11 to 13 s after |
| `none`: neither | cut as Doze began; back in some of its windows and at the end | cut as Doze began; back in deep Doze's window and at the end | cut 5 s after, never back | cut 5 s after, never back |

- **On 15 and 16 the exemption alone keeps nothing.** Android froze each app without a foreground service 11 to 13 s after it left
  the screen, the exempt ones too, and their connections ended in the same second, with the device awake. `none` had lost its own
  6 s before that: from 15 an app out of its lifecycle has no network ("What was known"), and an exempt one still has.
  The first run woke them itself (above). In the other two, undisturbed, each was frozen once, 11 to 13 s after it was left, and
  none opened a connection again until the night was over.
- **Android 12's image marked `nonex` and `svcx` frozen after ten minutes, in all three runs, and both went on** with every sign of
  life to the end. Why its freezer did not hold them was not looked into; a phone's may.
- **An app cut off may stay open in the log.** On 10, `none` lost its connection as light Doze began; the log held it open 84 s more,
  until the server gave it up as silent. This is why the rule ends the time at the app's last exchange.
- **The app's state** is as ADR 0046 has it: `fgsx`, whose notification is not allowed, was "with its notification" on 10 and 12 and
  "in the background" on 15 and 16.

### 2. The rule

- **Stated every time:** `fgs` and `fgsx` at every reading after the tenth minute, 8 or 9 a night, on all four versions, `nonex` and
  `svcx` on 10 and 12, each under its name with its rhythm and its bytes. `fgsx`, with 17 of the server's messages
  between its own signs of life, still had its minute: the gap filled 71 % of the time, against the half the rule asks.
- **Never:** `push`, `poll`, `download`, `stream` and `idle` at none of the 10 readings of any night; `pool` at one of 40 in the second
  run, told above, and at none of 40 in the third.
- **The edge, `pollk`:** stated on all four, "open for 47.0 min, one about every 180 s".
- **Of the image's own apps** the rule states one, and it is the system's push service itself: Google Play services' connection to
  `mtalk.google.com`, port 5228, every 530 to 560 s, in ten of the twelve nights. In the third run it went to
  `alt4-mtalk.google.com` and `alt3-mtalk.google.com`, port 443, on 15 and 16.

### 3. The manifest and Android

- **Push services.** On all four versions the call names the one app that declares each of the eleven components, though Google's and
  the others' services are not exported. For Google's, the service's action alone misses many of the image's own apps, 3 found
  of 16 on Android 10 and 12 of 16 on 16: the rest declare only the receiver that Google's sender may reach. So the audit must
  read both. The receiver's action alone also names Android itself (`android`).
- **The exemption.** The call gave exactly the apps the run exempted, before and after, and for every other app of the image the
  same answer as the shell's own list, on all four.
- **A foreground service.** Usage events named exactly the apps that ran one, eight in the first run and ten in the third.

### 4. Kinds of keep-alive

- **TCP's own** is in the log by its packets alone: 49.4 to 49.8 minutes of 49.6 to 49.8, 96 to 99 packets of 52 bytes, one
  every 30 to 31 s, and not a byte of the app's, in all three runs. With the records cut every five seconds the
  packets fall 28 to 33 s apart.
- **A ping and an empty text of the app's own** are the same to the byte, 28 sent and 24 received, on 10 and 12, where both ran.

## What it means for the product

- **The engine must count it as it passes.** The log's records hold no rhythm. For each TCP connection of an app not in use, in memory:
  when it was opened and when its stretch began, its last sign of life, how many there were and how many the server began, whether
  a request still waits, their usual size, and how often each length of gap came. The cost was not measured; ADR 0061's budgets hold for it.
- **The app's state from the tracker, not from the connection's record,** which can lag (above). And the relay's own end, which the
  engine knows at once, instead of the check's guess at it.
- **The time ends at the last exchange,** never at "now": the engine can hold a connection open that Android cut off.
- **Say what was seen, never why.** A poller whose server keeps its connection is stated too, and truly. "Small messages about every
  30 s", never "pings"; "in no steady rhythm, 18 begun by the server" where there is none.
- **Google Play services is named as the system's push service,** by its package: its host and its port change.
- **Built for a push service** is read from the service's action and from the receiver that only the push service may reach, together.
- **From Android 14 on** an app stated here will mostly have a foreground service: its freezer ends the others' connections (the
  page cited above), and on 15 and 16 the exemption alone kept nothing.

### Conditions of the product's unit

No night held these, and the rule's answer to each rests on made-up data alone. The unit builds each as a lab app and passes its
emulator run before the statement ships:

| Lab app | The unit's run must show |
|---|---|
| One that keeps a connection and comes back to the screen, for some minutes and for a moment between two signs of life | the time in use is in no stretch, and two stretches are two |
| One that syncs for a minute, again and again, each time on a new connection | stated at no reading |
| A stream on which the server alone speaks, every 45 s; and the same with the app cut off by Doze | the first stated, with its rhythm; the second only up to when it was cut off |
| A client at uneven times for more than ten minutes on one connection, whose server answers late, twice and more | stated at no reading |

The log's record can miss a short visit to the screen between two bytes, so the first needs the tracker's state, as above.

## The rule as corrected after its audit (2026-12-23)

The product's unit was audited before it was built. The audit fed the rule above made-up connections and found what no night
had shown: a "steady rhythm" is found by chance in ordinary requests, and some of what would have been said on screen was
false. This section is the rule the product has. **It was written, with the roles and the expectations below, before any run
of it.** The sections before this one tell the spike as it was.

**Where it is.** The product's: `core/net/src/engine/standing.rs`, fed from the marks the engine keeps for each second of a
flow, and from the readings of the apps' states. The lab's: `lab/own-connection/rule.py`, the same rule written a
second time by the same hand, so that what both get wrong shows only against the truth of a run. Both answer the same cases, 85 named ones whose answers were set down by hand and 40 made-up ones (`core/net/testdata/standing-cases.txt`, by
`cases.py`), so that a change of one alone fails. On 600 more made-up histories (`cases.py --random 5000 600`), 31,467 readings, they gave
the same answers.

| What was wrong | What the rule does now |
|---|---|
| A gap that came twice and filled half of the time was a rhythm: 3 to 35 of a hundred random clients were stated within an hour | it came four times and fills nine tenths of the time between the beats, or eight times and fills seven tenths; and it is half of the gaps at least |
| One rhythm was looked for over all stretches, and the latest told with an earlier one's | from the newest sign of life backwards, over one stretch, with that stretch's own. Where the rhythm changed, the part with the newest one, once it came eight times: the rule chose that part itself, and chance has more tries there |
| A message of the other side split the gap between two beats | the beats of one side alone make the gaps: the app's, else the server's |
| The bytes told were those of the signs of life | all that the destination's connections carried from the stretch's beginning on |
| "The app sent nothing" could be said where it had sent | each sign of life says whether the app sent |
| "Not using the app" was said of a player and a call | each sign of life has its second's state, and whether the notification could show since the one before |
| A short visit to the screen could be lost behind a later one | each time in use ends the stretch where it falls, in the order of time |

Three more faults came out of the lab's own made-up runs while this was built. Large answers beside a beat pushed it out of a
full list (they are counted now, not listed). A beat that slowed down was told from its first gap's end on, though the
connection was open in that gap. And a message that fell within 5 s of a beat hid it, and with it the stretch's first
minutes.

The review of the product's unit (2026-12-25) found two more, by reading, each now a named case. A connection's last exchange was
taken only when that connection spoke again: after another's, a stretch could be told a beat short, or a pause that the first had
bridged could end it. And that the notification could show was lost where a sign of life that the statement is not of, another
connection's or the server's alone, was the first after it. No other case's answer changed, so the first run stands, and the next is
the first of these.

**How often it is wrong by chance.** One connection on which the app asks at random (exponential gaps, means of 20 s to 15
min, 7,000 of each), read every five minutes from the tenth:

| | Connections stated at one reading or more | Readings that state one |
|---|---|---|
| An hour | 0.8 of a thousand | 0.17 of a thousand |
| An hour, 15 % of the answers late | 0.5 of a thousand | 0.11 of a thousand |
| Eight hours (300 of each) | 5 of a thousand | 0.7 of a thousand |

For the audit's four means (90 to 420 s) it is 1.2 of a thousand hours; the audit's own repair (four times, seven tenths, over
the whole list) gave 7.5. `cargo test` holds
3,500 such hours of each kind to at most 7. **What is wrong then is the rhythm, not the connection:** it was open, and the
app did send. A messenger whose server speaks at uneven times between two bounds is given a rhythm at some reading in 1 to 5
of a hundred hours (gaps drawn evenly from 20 to 600 s, and from 60 to 240 s); with exponential gaps, in 0.3 to 0.5 of a
thousand.

**What it costs.** A beat each 30 or 60 s is told after 11 minutes, as before; each 240 s after 21, not 12; each 550 s after
46, not 28. On the twelve kept nights `fgs`, `fgsx`, `nonex`, `pollk` and `irregular` are stated at every reading they were;
`svcx` at 42 of 48, and Google Play services' push connection at 19 of 50, both told later. Nothing is stated that was not. A
beat each 60 s whose gaps are off by up to 15 % each way is always told; by up to 30 %, in 39 of 200 hours; by up to 50 %, in
6.

**What it misses, however long the connection lasts:** data every four seconds or oftener, which is one exchange without an
end; mostly large messages; an app's own signs of life at uneven times; and anything over UDP. An app that wants to stay out
of it needs one line, a random delay, and pays nothing for it.

**A stall starts the time anew.** A silence of more than two and a half beats ends a stretch, and only the newest is told. In
a forced night on an emulator no network changes; on a phone that moves between networks, a night may be told as its last
part. The A40's night will show how often. What is told then is true, and less than the whole: the connection was open for
that time, up to that moment. So the view must not say that it counts from when the app was last used, without the third
beginning: "or from when data last passed again after a longer pause".

**It cannot end the network part.** The release build ends the process on a panic and on a sum past its type. In the rule's
file every sum saturates and no index is taken unchecked, and the lints that refuse the others are errors there. `cargo test`
feeds the rule arbitrary histories, and the engine arbitrary marks, readings, clears and clocks, set back, ahead, to nought and to
the end of time, with lists that fill. (While it was built, three of the engine's model tests ended in such a sum: their wall
clock is set at every step, so a second came to be told after a later one. Such a second is now told as of the later one.)

### The runs that will judge it

`lab/own-connection/check.py`, on Android 10, 12, 15 and 16, two jobs a version: the **night**, 54 minutes of forced Doze
with 23 apps, and the **visits**, 54 minutes with the screen on, in which one app comes back to the screen twice, for three
minutes and for a moment.

- **The schedules are drawn anew for each run** from a seed that the run says and keeps: when each client asks and how late
  its server is, when a messenger's server speaks, every beat's gap. A run that makes us change the rule is a trial, and the
  next, with other schedules, counts.
- **A run can be red by chance alone:** a client that asks at random is stated, or a rhythm is found where none was set, in 9 of
  3,000 made-up runs (`check.py --chance 0 3000`), so in about one set of eight jobs in forty. It is red all the same, and
  counted as the rule's error; the next run, of other schedules, tells it from a fault, which comes again.
- **The product's own statements are judged,** a reading each five minutes, which the engine's lab build writes down itself,
  since a question over the dump lifts Android's freezer. They are held to the lab server's log, to the bytes its kernel
  counted, to the apps' own lines of when they were on the screen and what they heard, and to rule.py fed from the engine's
  trace.
- **A full list is tried:** the lab build folds its lists at 64 signs of life, half an hour of its fastest beats, where the
  product's hold 256.
- **A run begins once the tunnel's routes are whole.** Some minutes after an install the tunnel is set up again for them,
  which can cut a connection; a run in which that happens is not judged.

| App (new, or drawn anew) | What it does | Expected |
|---|---|---|
| `pool`, `pool2`, `pool3` | a client that asks at random on one connection, for up to 55 minutes | stated at no reading |
| `late` | the same, and three answers in ten come 6 to 18 s late, some with the next request behind them | stated at no reading |
| `syncs` | a minute of small exchanges each 4 to 7 minutes, on a new connection each time | stated at no reading |
| `irregular` | a messenger whose server speaks at random times | stated, with no rhythm |
| `alone`, `alonecut` | the server alone speaks; the second app is held by nothing, and Android cuts it off | stated by the server's rhythm, the app having sent nothing; the second up to where it was cut off |
| `heart`, `pinged` | a server's heartbeat beside the app's own requests; a server that pings an idle connection, which the app's library answers | stated by the server's rhythm, the app having sent |
| `player` | a beat, its notification showing, beside large answers from the same place | stated with its beat, every byte, and its notification |
| `slows` | a beat that gets some two to four times slower after 16 minutes | with its new rhythm, of its new part |
| `returns` (visits) | another rhythm after each time on the screen | each of its three stretches, with its own rhythm |
| `chatty` | a beat each 3 s | told, not judged |

A stretch of five minutes is read beside the ten in the same runs, told and not used, so that the bound under "Keep nothing
on this phone" can be decided from data.

**The first run,** 51543679138 on 17bf02dd (2026-12-24), with the rule and the expectations as they were written before it, passed in all
eight jobs. After the visits a run now also reads the screen (`lab/own-connection/pages.py`), which no run has judged yet.

**Open:** a run with the screen; Android 17; the A40, and on it one night with its usual apps, each statement explained. Until that night
is read, how often the rule is wrong on real phones is not known.

## On the screen (2026-12-25)

**In "Now", in Datapavan Advanced.** Under a destination: that the app kept a connection open, for how long and until when, over how many
connections, with what rhythm and whose, and every byte of these connections in that time. The words are `KeptRows.kt`'s, and a test holds each.

- **"While you were not using the app"** is said only where its notification could not show and it ran no foreground service; else "while
  the app was not on your screen", since a player, a map or a call may have been in use. From Android 13 on, a player's notification
  shows though its app may show none.
- **The server's part** is that it began some of the exchanges, where there is no rhythm. How many is kept out of what the engine hands
  the screen: on a messenger that is close to the number of messages that came in (the maintainer, 2026-12-23).
- **An app that goes through a tool or a tunnel with its destinations left out** is told on its own row, the longest connection of each
  route. Each connection stands alone there, since nothing may say that two went to one place: a messenger whose server ends its
  connection every few minutes is missed.
- **The user's circumvention tool is not told of:** its connections carry other apps' traffic.
- **The night in the morning:** what ended while the screen was off, longer ago than the last hour, stays in memory until the screen next
  goes off, in a list of its own, at most 64 of them. Under "Keep nothing on this phone" it goes as the screen comes on, with everything
  else.
- **A foreground service** is said where the app ran one and may not show notifications (from Android 13 on); where it may, the
  notification's sentence says as much. That there was none is never said: a service that began before Android's record does is unknown.
- **A push service** is told as one beside a connection that it kept open: Google Play services and HMS Core by their signature, another
  app under Google's name as one that cannot be confirmed, and a UnifiedPush distributor as one that says it can be.

**On an app's page of the audit, in both editions,** the card "Push messages and battery": which push services the app is built for, by the
components in the table under question 3 (Honor's, OPPO's and vivo's are left out, their actions being known from others' guides alone),
and whether its battery use is unrestricted. The spike saw on Android 15 and 16 that this alone keeps no connection once the app has left the
screen, so the card says "as long as the app still runs".

**What it takes in memory.** What waits to be told to the lists between two readings, at most 16,384 things of one app, 24 bytes each: an
app that opens and closes connections by the thousand loses its own lists then, no other app's. The lists of all apps together at most 480 kB, held by a test: past it the app whose lists take the most
gives way, its older signs folded into totals, and no other app's list is touched. When 512 apps were in use since the VPN started, the one
of which nothing was told for the longest is forgotten, and nothing before its last use counts for any app from then on.

**What it takes in time,** in release builds on a busy computer, three runs each, on 2026-12-25 (the ignored tests of `standing.rs` and
`activity.rs` print it): a count of bytes costs what it did before the rule, 15 to 17 ns; one that notes a new second 0.25 to 0.32 us, before
the rule 0.20 to 0.26; a reading of a minute in which one app had bytes on 1,000 connections to one place, every five seconds on each, 3.5 to
6.5 ms, and 1.7 ms where the rule follows none; a drawing of "Now" with all lists at their bound 0.85 ms. Until that day such a reading took
seconds, under the lock that the user's traffic waits for: a list now follows 256 connections at once and no more, and finds each by its number.
The review of that day found a like of it: 0.25 to 0.87 s for each minute's reading where one app had large exchanges on 150 connections
beside an old list of 254 signs, since the rule looked at the whole list at each of them. It looks once after each sign of life now, and the
same takes 0.1 to 0.3 ms.
On a phone it is not measured yet: the A40's share of the battery is BH11's.

## Not covered

- **A real night.** Android's own Doze has windows an hour apart and more, alarms of its own and, on a phone, a processor
  that sleeps. The A40's run and BH5's idle night are for that.
- **The A40** (its commands are above) and any real phone.
- **UDP.** An app that keeps a QUIC connection, or one of its own protocol over UDP. The rule reads TCP alone; the engine ends a
  UDP flow 120 s after its last datagram.
- **A push through Google Play services,** and an app registered with any push service (above).
- **Makers' own limits** on apps in the background (Samsung's sleeping apps, Xiaomi's and others' lists), and Android 17.
- **Many destinations at once,** a connection shared by several libraries (HTTP/2), and an app whose keep-alive changes its rhythm
  with the network.
