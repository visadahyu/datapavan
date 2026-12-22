# 0065. Android 10's lost descriptors: what is still asked of it, and until when

- Status: Proposed (the maintainer accepted its core on 2026-12-22, «بله، ساخته شود», and decision 5's way through the
  tool the same day, «بله، از ابزار»; the text waits for their reading)
- Date: 2026-12-22
- Decided by: the maintainer, on the options and measurements of 2026-12-22. This record was drafted with AI help.
- Builds on: ADRs [0003](0003-minimum-android-10.md), [0035](0035-wireguard-upstream.md) (question 7),
  [0038](0038-dns-of-chained-apps.md), [0047](0047-profile-for-phones-that-may-be-searched.md),
  [0053](0053-tracker-blocking.md) and [0058](0058-lookups-android-names-no-app-for.md).

## Context

The network part asks Android whose a connection is about once for each new flow (`getConnectionOwnerUid`). Android 10's
first releases open a socket in their system process for each question and never close it. Google repaired it in March
2020 (android-10.0.0_r30, bug 141603906) and in every version since; a maker's Android 10 may be built from either, and
neither its version nor its patch level says which.

Measured on GitHub's emulators (runs 51058827498, 51065094649 and 51073287719; `lab/owner-descriptors`):

- one descriptor lost at each question, of three kinds and at two rates, on Android 10; none on Android 11;
- on the image users have, no descriptor left after about 32,480 questions, and nothing refused before that;
- there, the first window that comes to the front ends Android's system process, and Android starts again by itself: its
  lock screen came 6 s after the touch, and the emergency dialer's screen 13.7 s after it. The descriptors come back with
  that start. The third run was red for one check alone, the phone app's before the questions.

How long that takes depends on the phone: 17 days for the lab's idle A40 by its own count, four for an idle phone with a
hundred apps by published counts; about two for a phone in ordinary use, an estimate.

## Decision

1. **The phone's own code says which it is.** `OwnerLeak` reads the method in `services.jar`, or in the `.vdex` beside it,
   once for each build of the system. What follows holds on Android 10 alone, where the code loses the descriptor or
   cannot be told not to; every other phone asks as before.
2. **The questions are counted** since Android's system process started, across Datapavan's own restarts, by the boot count
   Android raises at each such start. The count is never too low; after a process that ended without a word it is too high
   by at most 1,024. It is kept sealed, with when it began, whether another VPN app may have asked before, and what the
   user was told.
3. **Three stages.**
   - To 16,000 questions every flow is asked about, but for a lookup to Datapavan's own DNS address while no app is sent
     through a tool or a WireGuard configuration: it is taken for Android's resolver's, which on Android 10 sends every
     app's (ADR 0058).
   - From 16,000 only while a rule needs a flow's app: a tool, a configuration or tracker blocking. Without one, new flows
     go on as before and have no name.
   - From 24,000 nothing is asked, but the tool's port (5), and that to 30,000 at most.
4. **After the stop no rule is loosened silently.** Flows without a name are blocked as one covered app where tracker
   blocking is on. Where apps are sent through a WireGuard configuration, they go through the default one, as ADR 0035's
   question 7 has it.
5. **After the stop, with a tool, they go through the tool** (the maintainer, 2026-12-22), as a chained app's do: held or
   refused while it does not answer or carries no UDP, never directly, their lookups with them.
   - The tool's own app is left out of the tunnel from 23,000 on, by one set-up of it, so that its connections do not come
     back into it.
   - With a tool and a configuration both in use, they are refused: through the tool would break the configuration's apps'
     way, and through the configuration the tool's apps'.
   - The tool's port is still asked about. Android names no app that is left out, so the tool has no name there: a named
     app on the port is refused as before, and none is taken for the tool. An answer holds for a minute.
6. **Another VPN app that may have asked before,** which nothing tells: where one is on the phone and Datapavan did not run
   since soon after the phone's start, or lost Android's VPN slot meanwhile, 8,000 questions are added to the count, and
   the screens advise a restart. Not asking at all until the restart was weighed: the user's tool is itself such an app, so
   every user of one would have had no connection until then.
7. **The user is told once,** at 16,000 questions or two days before the stop at the phone's own rate, whichever comes first,
   and once more when it comes: one notification, and the same lines in "Now" and the checklist. The first line is the
   repair: a system update may hold it. Then the restart, by what day, and what the stop changes for this user's choices.
8. **After the phone's restart,** or Android's own, all is as before by itself.

## What is lost

- **An app that sends its own lookups to Datapavan's address,** past Android's resolver, while no app is routed: its name
  in the log and in "Now", and the block at the lookup. Its connection is still blocked by its name or address. While an
  app is routed such lookups are asked about, so that none goes a looser way than its app's.
- **After the stop:** app names in the log and "Now"; "Allowed" and "not in browsers" in tracker blocking, since an unnamed
  tracker's connection is blocked wherever it comes from; and each app's own configuration, where there are several.
- **After the stop, with a tool:**
  - apps that went directly go through the tool;
  - at the one set-up that leaves the tool out, the moment every set-up for another list has, in which Android lets apps
    inside the tunnel out directly;
  - the tool's own lookups go to the network's resolver as Android sends them, also under "strict";
  - for up to a minute an app that took the tool's port could receive what goes there, where each session was checked
    before; and an app the user left out, or one of another user of the phone, that took the port is not told from the tool.
- **Not seen on a phone:** the reading's time, and how many makers' phones lose descriptors.

## Checks

- The JVM tests hold each bound on its edge, the stages, the ways, the forecast, the lines' order and the port's rule; the
  engine's hold blocking of unnamed flows and their way through the tool, with a tool that stopped and one without UDP.
- `scripts/verify-owner-stages.sh` walks every stage on an emulator with lowered bounds, with the lab's test tool.
