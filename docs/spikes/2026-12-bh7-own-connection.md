# Spike: apps that keep a connection of their own (BH7, December 2026)

DESIGN §13.3's BH7 asks, before an app's page and "Now" state that an app kept a connection of its own open in the
background, for a spike: through a forced Doze night, is a lab app that keeps a WebSocket open stated, with its rhythm, and
is one that relies on the system's push service never stated?

**Status: run once, on 2026-12-22, on Android 10, 12, 15 and 16, one emulator each (51005703202, at ad447a85). A second run is
to come: the rule was corrected in two places on the first, and has not met data it was not corrected on.** In all four
nights the two apps that kept a WebSocket in a foreground service were stated at each reading once ten minutes had passed, and
none of the five that only look like it ever was. All four jobs were red, for reasons told apart below: the run's own, the
check's, a limit of the log, and two faults of the rule. What the first run already answers is under "Results".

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

| App | What holds it in the background | Exempt | What it does |
|---|---|---|---|
| `fgs` | a foreground service, its notification allowed | no | a WebSocket, a ping every 30 s; the server drops the connection every 7 min |
| `fgsx` | a foreground service, its notification not allowed | yes | a WebSocket, a message of its own every 60 s; the server sends one now and then |
| `none` | nothing | no | a WebSocket, a ping every 30 s |
| `nonex` | nothing | yes | the same |
| `svcx` | a service with no notification | yes | a WebSocket, an empty text every 240 s, as long as a ping |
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

Set before the first run and corrected in two places after it (`check.py`; "What the rule got wrong"). Of one app and one
destination, at one moment:

- an **exchange** is the bytes of one connection less than 5 s apart; the one that ends the connection is none;
- a connection is **kept** when, while the app was not in use (ADR 0046: with its notification, or in the background), it
  carried at least three exchanges in which the app sent something, each begun 10 s or more after the connection opened; half of
  them at most 2 kB, both ways together; and it was quiet for nine tenths of the time from the first to the last;
- its **rhythm** is the gap between exchanges, to within a tenth, that fills the most time, where it fills half of it or more; else
  it has none;
- the app **kept a connection of its own open** when its kept connections to that destination lasted ten minutes together, each
  from its opening, or from when the app was no longer in use, to its last such exchange. They are taken together only where one
  rhythm runs through them; without one, each must last the ten minutes alone.

Why so:

- **The app must have sent something.** An app that Android cut off from the network sends nothing, while its connection may
  still be open in the engine and the server may still send. So the time ends at the app's last exchange, never at the moment
  of the reading.
- **Three exchanges, each after the opening.** A request on a new connection, and the bytes of its end, are two at most.
- **Small, and mostly quiet.** A download is one long exchange; a player's buffer is quiet between its parts, and large.
- **Together, where they share a rhythm.** A server or a network that drops connections every few minutes must not hide an app
  that opens each one again. Short connections with no rhythm between them are ordinary requests.
- **The gap that fills the time,** not the most frequent one: a message between two signs of life makes two short gaps of one.

A connection on which the app sends nothing and its TCP stack does is told apart by the log's own counts, packets with no
byte of the app's, and is not stated by the rule above.

A poller whose server keeps its connection open (`pollk`) does keep a connection of its own open, with small exchanges in a
rhythm. By what the engine sees it is the same thing, and the statement is true of it. So the words must state the
connection and its rhythm, never why it is kept.

### The check (`lab/own-connection/check.py`)

It reads the rule every five minutes of the night, as "Now" could be opened at any time. Judged, each with a test that breaks it
in the self-test:

| Expectation | Holds when |
|---|---|
| `log` | each connection the server had is one flow of the log, of its app, under its name, with its start and its end |
| `stated` | an app whose connection the server saw kept for ten minutes is stated, under its name; one whose connection it did not is not |
| `length`, `rhythm`, `size` | the time stated is the server's, to a minute or 5 %; the rhythm is the one the app was set to, to 2 s or 5 %; the bytes of an exchange are those its frames make in TLS |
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
#   ... and so for fgsx, none, nonex, svcx, stack, pollk, push, poll, download, stream, idle, pool, pushes and reader.
# The run; ADDRESS is this computer's on the phone's Wi-Fi.
lab/own-connection/run.sh --phone --installed --serial SERIAL --bind ADDRESS \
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

The first run, 51005703202, read again with the corrected check, which passes on its files on all four versions. That is no
test of the rule's two corrections: they were made on these files.

### Why the first run was red on all four

- **The run's own hand, on 15 and 16.** It drained the engine's trace after each phase by `dumpsys activity service`, and that
  command lifts Android's freezer for every app while it runs: the image's log says `freezer override set to true` at each of the
  run's calls and at no other time, and every frozen app was thawed in those seconds. `nonex` and `svcx` opened their
  connection again there, eight seconds each time, and in no other moment of the night. The run now asks nothing of Advanced
  until the night is over, and the check does not judge a night in which the freezer was lifted. The apps in a foreground
  service were never frozen, so what the first run says of them stands. The logs of 10 and 12 show no lift.
- **The check, on `stack`** (10, 12, 15). It left out the log's last record, which is cut when the log is exported, 12 s after the
  night, and so missed 14 of 49 minutes.
- **The log, on `svcx`** (10, 12). An app that left the screen while its connection was quiet stays "in use" in that connection's
  record until two minutes before its next byte: the engine puts at most 120 s of a quiet stretch in the new state (ADR 0046, "How
  it is built"). With a sign of life every four minutes the record was 88 s late. The check now expects the log to say no more
  than that; the time stated is then too short, never too long.
- **Two faults of the rule,** below.

### What the rule got wrong

1. **A connection's end was counted as a sign of life.** TLS's closing alert takes 24 bytes of the app's, or 31. `fgs`, whose
   server drops it every seven minutes, was stated 30 s longer for each connection, and Google Play services on Android 10,
   which let two connections to `android.clients.google.com` go after five idle minutes each, 21.9 minutes instead of 11.9. *Was:*
   every exchange in which the app sent something, 10 s after the opening. *Now:* the one that ends the connection is none.
2. **Short connections were added up whatever ran through them.** With the first corrected, those two connections, 4 and 8 minutes
   of requests at uneven times, still came to 11.9 minutes, and two of the Google app's to `www.google.com` on Android 12 to 10.5.
   That is an HTTP client's ordinary use, kept open by nothing. *Was:* all kept connections to one destination together. *Now:*
   together only where one rhythm runs through them, else each must last ten minutes alone.

The second costs something: an app whose connections all end within ten minutes, with signs of life at no steady rhythm, is not
stated. `pool` repeats Play services' own times in the next run, and the image's apps will have others.

### 1. What the connection log sees

- **Each connection's life, whole.** All 200 connections the server had in the four nights (45, 45, 55 and 55) are in the log under
  their app and name, their start within 0.6 s of the server's. `fgs`'s seven drops show as seven ends and seven new
  connections, 2.0 to 2.5 s later.
- **The rhythm and the size, exact,** in the trace: `fgs`'s pings 30.0 s apart in all four nights, on both sides of each step of Doze, 28
  bytes sent and 24 received; `svcx`'s 239.9 to 240.1 s. The log's own records hold the bytes by quarter hour and no rhythm.
- **Who keeps a connection through the night:**

| | Android 10 | Android 12 | Android 15 | Android 16 |
|---|---|---|---|---|
| `fgs`, `fgsx`: a foreground service, exempt or not | all night | all night | all night | all night |
| `nonex`: exempt, nothing holding it | all night | all night | cut 11 s after it was left | cut 13 s after |
| `svcx`: exempt, a service with no notification | all night | all night | cut 11 s after | cut 12 s after |
| `none`: neither | cut as Doze began; back for a moment in light Doze and at the end | cut as Doze began; back in deep Doze's window and at the end | cut 5 s after, never back | cut 5 s after, never back |

- **On 15 and 16 the exemption alone keeps nothing.** Android froze each app without a foreground service 11 to 13 s after it left
  the screen, the exempt ones too, and their connections ended in the same second, with the device awake. `none` had lost its own
  6 s before that: from 15 an app out of its lifecycle has no network ("What was known"), and an exempt one still has.
  Both nights were disturbed by the run (above); the next run shows them undisturbed.
- **Android 12's image marked `nonex` and `svcx` frozen after ten minutes, and both went on** with every sign of life to the end. Why
  its freezer did not hold them was not looked into; a phone's may.
- **An app cut off may stay open in the log.** On 10, `none` lost its connection as light Doze began; the log held it open 84 s more,
  until the server gave it up. This is why the rule ends the time at the app's last exchange.
- **The app's state** is as ADR 0046 has it: `fgsx`, whose notification is not allowed, was "with its notification" on 10 and 12 and
  "in the background" on 15 and 16.

### 2. The rule

- **Stated every time:** `fgs` and `fgsx` at all 8 readings after the tenth minute, on all four versions, `nonex` and `svcx` on 10 and
  12, each under its name with its rhythm and its bytes. `fgsx`, with 17 of the server's messages between its own signs of
  life, still had its minute: the gap filled 71 % of the time, against the half the rule asks.
- **Never:** `push`, `poll`, `download`, `stream` and `idle` at none of the 10 readings, on all four.
- **The edge, `pollk`:** stated on all four, "open for 47.0 min, one about every 180 s".
- **Of the image's own apps** the corrected rule states one, and it is the system's push service itself: Google Play services'
  connection to `mtalk.google.com`, port 5228, on 12, 15 and 16, every 560 s on the last two and in no steady rhythm on 12. The product
  must name it as that, not as an app with a connection of its own.

### 3. The manifest and Android

- **Push services.** On all four versions the call names the one app that declares each of the eleven components, though Google's and
  the others' services are not exported. For Google's, the service's action alone misses many of the image's own apps, 3 found
  of 16 on Android 10 and 12 of 16 on 16: the rest declare only the receiver that Google's sender may reach. So the audit must
  read both. The receiver's action alone also names Android itself (`android`).
- **The exemption.** The call gave exactly the apps the run exempted, before and after, and for every other app of the image the
  same answer as the shell's own list, on all four.
- **A foreground service.** Usage events named exactly the eight apps that ran one.

### 4. Kinds of keep-alive

- **TCP's own** is in the log by its packets alone: 49.4 to 49.6 minutes of 49.6 to 49.8, 96 to 98 packets of 52 bytes, one
  every 30 to 31 s, and not a byte of the app's. With the records cut every five seconds the packets fall 28 to 33 s apart.
- **A ping and an empty text of the app's own** are the same to the byte, 28 sent and 24 received, on 10 and 12, where both ran.

## Not covered

- **A real night.** Android's own Doze has windows an hour apart and more, alarms of its own and, on a phone, a processor
  that sleeps. The A40's run and BH5's idle night are for that.
- **UDP.** An app that keeps a QUIC connection, or one of its own protocol over UDP. The rule reads TCP alone; the engine ends a
  UDP flow 120 s after its last datagram.
- **A push through Google Play services,** and an app registered with any push service (above).
- **Makers' own limits** on apps in the background (Samsung's sleeping apps, Xiaomi's and others' lists), and Android 17.
- **Many destinations at once,** a connection shared by several libraries (HTTP/2), and an app whose keep-alive changes its rhythm
  with the network.
