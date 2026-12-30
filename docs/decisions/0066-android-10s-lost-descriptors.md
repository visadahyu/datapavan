# 0066. Android 10's lost descriptors: what is still asked of it, and until when

- Status: Accepted (by the maintainer on 2026-12-23, with the strings of its screens: «بله، هر شش», "yes, all six"; its core on
  2026-12-22, «بله، ساخته شود», and decision 5's way through the tool the same day, «بله، از ابزار»)
- Amended: 2026-12-23. A second reading of Android's code that day found the repair in fewer releases than this record said:
  the Context is corrected, and with it the order and the words of decision 7, which the maintainer accepted the same day
  («بله، خوب است», "yes, it is good")
- Amended by [ADR 0067](0067-internet-per-app.md), once that is accepted: an app whose internet the user limited is one more rule that needs a
  flow's app (decision 3), and past the stop it does not hold (decision 4)
- Date: 2026-12-22
- Decided by: the maintainer, on the options and measurements of 2026-12-22. This record was drafted with AI help.
- Builds on: ADRs [0003](0003-minimum-android-10.md), [0035](0035-wireguard-upstream.md) (question 7),
  [0038](0038-dns-of-chained-apps.md), [0047](0047-profile-for-phones-that-may-be-searched.md),
  [0053](0053-tracker-blocking.md) and [0058](0058-lookups-android-names-no-app-for.md).

## Context

The network part asks Android whose a connection is about once for each new flow (`getConnectionOwnerUid`). Android 10
opens a socket in its system process for each question and never closes it. Google repaired it in March 2020 (bug
141603906), but in its own quarterly releases alone, android-10.0.0_r30 to r45. The repair is not in r46 and r47, nor in the
tags read of `android-security-10.0.0_r48` to `r75` (six of the 28, the first and the last among them), the line Android 10's
monthly security updates come from. So many makers' phones may never get it by an update of Android 10: that is read from the
lines of the code, not counted on phones. Android 11 to 17 have it, each read at its first release. A maker's Android 10 may be
built from either line, and neither its version nor its patch level says which.

Measured on GitHub's emulators (runs 51058827498, 51065094649 and 51073287719; `lab/owner-descriptors`):

- one descriptor lost at each question, of three kinds and at two rates, on Android 10; none on Android 11;
- on the image users have, no descriptor left after about 32,480 questions, and nothing refused before that;
- there, the first window that comes to the front ends Android's system process, and Android starts again by itself: its
  lock screen came 6 s after the touch, and the emergency dialer's screen 13.7 s after it. The descriptors come back with
  that start. The third run was red for one check alone, the phone app's before the questions.

How long that takes depends on the phone: 17 days for the lab's idle A40 by its own count, four for an idle phone with a
hundred apps by published counts; about two for a phone in ordinary use, an estimate. An app's UDP that goes nowhere, as
through a tool whose UDP is off, cost a question for each datagram until 2026-12-24: at 50 a second, as in a call, the room
would be used up in about eleven minutes (reckoned from 699 questions for 700 datagrams in the network lab, not run on a
phone). Now it asks as often as UDP that is carried; and through a tool that fails with its UDP on, once a second at most, with
as many questions about the tool's port where the tool answers but refuses UDP (ADR 0044, "Android is asked again").

## Decision

1. **The phone's own code says which it is.** `OwnerLeak` reads the method in `services.jar`, or in the `.vdex` beside it,
   once for each build of the system. What follows holds on Android 10 alone, where the code loses the descriptor or
   cannot be told not to; every other phone asks as before, and so does this one for the milliseconds of the first reading.
2. **The questions are counted** since Android's system process started, across Datapavan's own restarts, by the boot count
   Android raises at each such start. The count of Datapavan's own is never too low. A tunnel that stops leaves it exact; a
   process that ends without a word leaves it too high by as many as that process asked, 32 at least and 1,024 at most, and
   several such ends add up. It is kept sealed, with when it began, until when it speaks, how long nobody counted (6), what
   this phone asks in a day, when the phone started, and what the user was told; after ADR 0047's wipe nothing of it is
   written or shown again.
3. **Three stages.**
   - To 16,000 questions every flow is asked about, but for a lookup to Datapavan's own DNS address while no app is sent
     through a tool or a WireGuard configuration: it is taken for Android's resolver's, which on Android 10 sends every
     app's (ADR 0058).
   - From 16,000 only while a rule needs a flow's app: a tool, a configuration, tracker blocking, or an app whose internet
     is limited (ADR 0067), with which a lookup to Datapavan's own DNS address is asked about too. Without one, new flows
     go on as before and have no name.
   - From 24,000 nothing is asked, but the tool's port and a search for the tool (5), and that to 30,000 at most.
   What comes with the stop is made ready from 23,000 on, and the questions go on past 24,000 until the engine was told of it,
   so that no flow meets a rule the engine does not have yet.
4. **After the stop no rule is loosened silently.** Flows without a name are blocked as one covered app where tracker
   blocking is on, as at every stage since 2026-12-23 (ADR 0053, 5 (b)), and "Now" shows what was blocked in them. Where apps are sent through a WireGuard configuration, they go
   through the default one, as ADR 0035's question 7 has it. An app whose internet the user limited cannot be told from the others any more:
   its limit does not hold until the phone is restarted, and the screen says so (ADR 0067, 2 (g)); refusing what has no name, as before the
   stop, would take every app's internet.
5. **After the stop, with a tool, they go through the tool** (the maintainer, 2026-12-22), as a chained app's do: held or
   refused while it does not answer or carries no UDP, never directly, their lookups with them.
   - The tool's own app is left out of the tunnel from 23,000 on, by one set-up of it, so that its connections do not come
     back into it. That set-up waits for a quiet moment, as a changed list of the apps left out does (ADR 0041): one in
     which no app that goes through the tool sends anything for some seconds. It is made at once where the questions stop
     before one came, and so is the one that takes the tool in again. It is known by its UID: another tool on the same
     port, which the next question about the port names, or the same installed anew, is left out in its turn, and from
     when it is found until then flows without a name go nowhere.
   - With a tool and a configuration both in use, they are refused: through the tool would break the configuration's apps'
     way, and through the configuration the tool's apps'.
   - With "Block connections without VPN" on, they are refused too: Android gives an app left out of the tunnel no
     connection then, so that the tool stays inside, where its own connections cannot be told from the apps'. The user is
     told so beforehand. Android tells no app when that switch is turned, so that it is read once a minute.
   - The tool's port is still asked about. Android names no app that is left out, so the tool has no name there: a named
     app on the port is refused as before, and none is taken for the tool. An answer holds for a minute.
   - A search for the tool is still let ask: under ADR 0047's profile no tool is known when Datapavan's process starts again,
     and the chosen apps would else be held until the phone's restart.
   - With the chain on and no app chosen, no flow can be a chained app's, and all go directly, on every Android.
6. **What nobody counted** cannot be known, only for how long it was: another VPN app's questions, while one is on the phone
   and the tunnel did not run; and Datapavan's own in a version before the count, after an update without a restart, or
   before its data went. That time is taken at the phone's own rate, read once from the first whole day of one run; until
   then at 16,000 a day, and for 16,000 at most, so that nothing is stopped by a guess. Above 2,000 the screens say that the
   count is not whole and advise a restart. Not asking at all until the restart was weighed: the user's tool is itself such
   an app, so every user of one would have had no connection until then. Accepted by the maintainer on 2026-12-23 («بله، ادامه
   پیدا کند», "yes, let it go on") for the update from 0.2.1 without a restart: a phone up for more than a day is told at once to
   restart and has 8,000 questions left. What it costs: a phone that 0.2.1 had brought near the limit can still reach it
   once, and Android then starts again by itself, as with 0.2.1.
7. **The user is told once,** at 16,000 questions or two days before the stop at the phone's own rate, whichever comes first,
   and once more when it comes: one notification, and lines in "Now" and the checklist. They say why, then the
   restart, which every such phone can have, by what day, and on the screens what the stop changes for this user's choices;
   and last the repair, a newer Android. Until 2026-12-23 the repair stood first, as something a system update may hold. The notification names no tool, configuration or switch, ADR 0047's profile on or off; none comes after a
   wipe, and it goes with the tunnel.
8. **After the phone's restart,** or Android's own, all is as before by itself.

## What is lost

- **An app that sends its own lookups to Datapavan's address,** past Android's resolver, while no app is routed: its name
  in the log and in "Now", and the block at the lookup. Its connection is still blocked by its name or address. While an
  app is routed such lookups are asked about, so that none goes a looser way than its app's.
- **After the stop:** app names in the log and "Now"; "Allowed" and "not in browsers" in tracker blocking, since an unnamed
  tracker's connection is blocked wherever it comes from; and each app's own configuration, where there are several. All
  flows without a name share one app's places in the engine (ADR 0044): a quarter of what it holds for UDP and for
  connections being opened, so that one app that opens very many can hold up the others.
- **After the stop, apps the user left out** still go directly: they are outside the tunnel, as before.
- **After the stop, with a tool:**
  - apps that went directly go through the tool;
  - an app sent through it can learn the names that the others look up from then on (ADR 0038, "What remains"), and a
    connection to a stand-in given before the stop is refused, so that the app looks the name up again;
  - what apps send over UDP, as many calls do, has no connection in any app, unless the user turned the tool's UDP on,
    which is off until then (ADR 0041, decision 5);
  - at the one set-up that leaves the tool out, the moment every set-up for another list has, in which Android lets apps
    inside the tunnel out directly;
  - the tool's own lookups go to the network's resolver as Android sends them, also under "strict";
  - for up to a minute an app that took the tool's port could receive what goes there, where each session was checked
    before, and another tool there would get its own connections back until it is found; and an app the user left out, or one of another user of the phone, that took the port is not told from the tool;
  - a tool that moves to another port is not found again until the phone's restart, since Android names it nowhere.
- **With no tool possible after the stop** (5: a configuration beside it, or Android's block), all apps in the tunnel have no
  connection until the phone's restart, or until the user turns one of the two off.
- **The count can be too low** where another VPN app asked and was removed since, or asked far more than this phone's own
  rate; the 8,768 questions between the stop and Android's limit stand for that.
- **Not seen on a phone:** the reading's time, and how many makers' phones lose descriptors.

## Checks

- The JVM tests hold each bound on its edge, the stages, the ways, the order in which the engine is told and the tunnel set
  up, what nobody counted, the forecast, the lines' order, the notification's words and the port's rule; and, in the
  sources, that the service does each at its place. The engine's hold each path of blocking for unnamed flows, and their way
  through the tool or nowhere, with a tool that stopped, one without UDP and a configuration beside it.
- `scripts/verify-owner-stages.sh` walks every stage on an emulator with lowered bounds, with the lab's test tool, and has a
  shard of its own on Android 10, in the versions lane. It first ran, and passed, on 2026-12-23 (CI run 51209061008).
