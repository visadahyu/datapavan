# 0046. What apps sent while the user was not using them, shown live

- Status: Accepted (by the maintainer on 2026-11-15)
- Date: 2026-11-14
- See also: [ADR 0025](0025-guided-check-and-traffic-facts.md) decision 1, for Advanced's live
  surfaces only; [ADR 0034](0034-network-permissions.md), by one exported component (the widget), and its line on
  `PACKAGE_USAGE_STATS`; [ADR 0022](0022-network-use-and-unused-apps.md) decision 2, for Advanced only, which also
  reads the event stream; DESIGN.md's W5 row; the roadmap's line on the widget.
- Amended on 2026-12-15 by [ADR 0060](0060-sensor-log-and-the-usb-grant.md) (the sensor log's line in the summary, the
  flag notice's second input, "What this view cannot see") and [ADR 0061](0061-traffic-shapes-and-the-destination-split.md)
  (bytes by kind of destination and the rhythm statement in "Now", the flags by kind, the baseline of at most eleven
  numbers), both accepted by the maintainer that day; and on 2026-12-19 by ADR 0060's amendment of that day, by the
  maintainer (decision 5's bullet on use on the device: the clipboard's last read); and on 2026-12-22 by its amendment of
  that day (the same bullet, on Android's history, and the next one, on when an app is named); and on 2026-12-23 by ADR
  0061's amendment of that day, by the maintainer (decision 2 (d), an upload that is kept up; decision 4, the flags'
  words, what is marked, the days that count, the baseline of two stretches of 30 days, and the flag notice, which does
  not count flags yet; decisions 5 and 6).
- Amended by the maintainer on 2026-12-23: decision 2 (a), what the line says where no app sent; on 2026-12-24, from that
  change's review, when it says nothing.
- Amended on 2026-12-25 with DESIGN §13.3's BH7: decision 2 (d), a connection that an app kept open while it was not in use,
  and decision 5, what of such connections is missed. Where it is kept, what is kept of a night, and that the server's part
  is told without a number: by the maintainer on 2026-12-23.
- Amended by the maintainer on 2026-12-25, by ADR 0060's amendment of that day on what shows outside the app: decision 2 (a)'s line from the
  sensor log, decision 3's table, decision 4's notice, and checks 2 and 6.
- Amended on 2026-12-26 with DESIGN §13.3's BH4: decision 2 (d), what went outside the tunnel, as Android counted it, with its
  readings among the update rates, and decision 5, what of it is not told. In three parts, the third hidden until it has held on a
  phone, and the second as one sum that names no app: by the maintainer on 2026-12-22 and 2026-12-23.
- See also: [ADR 0053](0053-tracker-blocking.md), decision 1 (e), Proposed, not accepted: it would change decision 4's
  "Trackers are named only from the εxodus network signatures" so that εxodus names the tracker, and its hosts come
  from εxodus's signature or from Datapavan's graded table with a primary source; decision 2 (d)'s same-company rule
  would govern the εxodus marks, never a row of that table.

## Context

Android shows when an app uses the camera, the microphone or location. It shows nothing when an app sends data.
Yet taking data off a phone needs sending it, and sending crosses the network, where the local VPN of
Datapavan Advanced ([ADR 0045](0045-three-editions-of-one-app.md)), its network part, already sees each flow:
- its app, by UID ([VPN.md](../VPN.md), "Which app?");
- its name and where the name came from (W3);
- its destination address and organisation ([ADR 0036](0036-ip-to-organisation-dataset.md));
- its bytes each way, counted as they pass ([ADR 0037](0037-connection-log-storage.md), decision 5);
- its start and end time.

Advanced is one package, so it holds Basic's usage access as well (ADR 0014; the user grants it in Settings). With
it, the network part can tell which app is on screen. A flow from an app that is neither on screen nor recently used
is "in the background": the mark that W5 and the roadmap's log ("foreground or background") already planned.

The network part's tagline says "See where each app on your phone connects." (`network_tagline`). W5, the per-app
view, is a gate of 0.2.0. This ADR says what Advanced shows, and so how the W5 gate is met.

What earlier decisions require of it:

- **Facts, never alerts** ([ADR 0025](0025-guided-check-and-traffic-facts.md), decisions 1 and 4): nothing about an
  app's traffic becomes a notification, a badge, a colour, a score or a rank, and no string calls traffic unusual,
  suspicious, normal or excessive. The reason still holds: real cases are rare, so most flags of even a good
  detector are wrong, and the one consumer precedent (Norton App Advisor, 2016) was called paranoid.
- **No log that becomes evidence by default** ([RESTRICTED-REGIONS.md](../RESTRICTED-REGIONS.md#principles),
  [ADR 0040](0040-own-safety-in-an-untrusted-environment.md) decision 2): retention is the user's choice, none until
  then. Chained apps' destinations are not recorded unless the user turns that on ([VPN.md](../VPN.md)). No
  notification names a VPN or a tool.
- **The log opens only on an unlocked phone** (ADR 0037), and every screen blocks screenshots (ADR 0040).
- **No foreground service** ([ADR 0034](0034-network-permissions.md), what it does not request). Android binds the
  VpnService itself, and the network part calls no `startForeground`. So Android does not require any notification
  of it: a live summary would be a notification that Advanced chooses to post, under `POST_NOTIFICATIONS`, which
  ADR 0034 already lists for the network part's few notices.
- **The roadmap's widget** "shows only its state and the date of the last check, never a count of problems", and
  v0.1 kept a widget out because it "would tell anyone who looks at the phone more than the icon does".

Tags, as in ADR 0034: **[doc]** Android's documentation; **[code]** AOSP source, not tested on a device;
**[device]** measured in a spike; **[source]** another app's published source; **[unverified]** not checked.

## Decision

### 1. The data: what the network part already sees, and the app on screen

**Flows, as today.** The engine counts bytes each way per flow as they pass. It adds one thing: for each app, the
bytes each way in one-second slots over the last minute. When the app's state for a moment is known, those slots
are assigned to that state. A long connection, such as a messenger's own push connection, is cut into segments
where its app's state changes, as ADR 0037 already cuts flows every 15 minutes. So the bytes an app sends after
the user leaves it count as background, even on a connection opened while it was on screen.

**The app's state, from `UsageStatsManager.queryEvents`** (usage access, `PACKAGE_USAGE_STATS`, already granted to
the package for the audit):

| Event | API | What it gives |
|---|---|---|
| `ACTIVITY_RESUMED`, `ACTIVITY_PAUSED` | 29 | An activity of a package came to the foreground or left it, with its class name; one event per activity [doc] |
| `ACTIVITY_STOPPED` | 29 | The activity is no longer visible [doc] |
| `FOREGROUND_SERVICE_START`, `_STOP` | 29 | A foreground service, which shows its own notification, started or stopped [doc] |
| `USER_INTERACTION` | 23 | "A package was interacted with in some way by the user" [doc]; in AOSP, among others, a tap or reply on its notification [code; to test] |
| `SCREEN_INTERACTIVE`, `SCREEN_NON_INTERACTIVE` | 28 | The screen turned on for use, or off (ambient display counts as off) [doc] |
| `KEYGUARD_SHOWN`, `KEYGUARD_HIDDEN` | 28 | The lock screen showed or was dismissed [doc] |
| `DEVICE_SHUTDOWN`, `DEVICE_STARTUP` | 29 | Open intervals across a restart are to be ignored [doc] |

Every event has a time stamp, so a flow is placed by the events' times, not by when the network part read them. Each
flow's app is then in one of three states:

- **in use:** an activity of the app (or of any package sharing its UID) was resumed or visible, or the user
  interacted with it, at that moment or within a grace period before it. The grace covers an upload that finishes
  after the user leaves the app. It starts at 30 seconds, and the lab run of decision 4 sets it;
- **with its notification:** the app ran a foreground service, which Android shows the user (music, navigation,
  an upload it announced), and only where Android shows that notification. From Android 12 it may wait 10 seconds
  before it shows one [doc: Android 12 behavior changes, "UX delay for foreground service notifications"], and from
  Android 13 it shows none in the drawer for an app whose notifications are off, the default for an app until the
  user allows them [doc: "Notification runtime permission"]. So a service counts from 10 seconds after its start on
  Android 12 and later, and only for an app that holds `POST_NOTIFICATIONS` on Android 13 and later, read at each
  reading; otherwise its app is in the background;
- **in the background:** neither. Push syncs, jobs, widgets' updates and anything else the user did not start.

Datapavan's minimum is Android 10 (API 29, ADR 0003), so every event above exists on every supported version.

**How often.** The network part reads events incrementally, only from its last reading: when a flow starts and the last
reading is more than five seconds old, while the screen is on; at most once a minute while the screen is off, and
only when traffic runs. There is no timer that wakes the phone. The screen's state comes from the events and from
`ACTION_SCREEN_ON`/`OFF` broadcasts registered at run time, which need no permission.

**What breaks, and how Advanced says so:**

- **Before the first unlock after a restart, `queryEvents` gives an app an empty record** (Android 11 and later).
  Its documentation speaks of null, but `UsageStatsManager` turns the service's null into an empty result, for
  a user not unlocked yet, for a caller without access and for a range not valid alike [code: `UsageStatsManager`,
  `android-11.0.0_r1` and `main`; `UsageStatsService`]. So the network part asks `UserManager.isUserUnlocked` first,
  and flows of that time get no state, "no events". With always-on, Android starts the network part only after the
  unlock anyway (ADR 0034).
- **Without usage access**, flows have no state. Access taken away between the network part's check and its query
  gives an empty record too, so it asks again after a query that found nothing, and tells such a reading as no
  access. The view then shows each app's traffic without the mark, and offers the grant. The summary of decision 2
  stays off, since it would count nothing. Android 17 locks usage access for apps installed from a file until the
  user allows restricted settings (roadmap, M4 checks); onboarding says so.
- **Events only reach a few days back** ("Events are only kept by the system for a few days" [doc]). The live view
  needs seconds; the history needs only what the network part recorded at the time.
- **Vendors.** Split screen, floating windows (Samsung's pop-up view), picture in picture and vendors' own launchers
  report resumed activities in ways that may differ by vendor [unverified]. Several apps can be in use at once; each
  is. The device tests cover Samsung (A40, A56) and the emulators; other vendors when the lab has them (DESIGN §4).

**No new permission, no overlay, no accessibility service.**

- **No accessibility service.** RethinkDNS knows which app is in front through one (`BackgroundAccessibilityService`
  in its manifest [source]). An accessibility service can read every screen. That is the remote-control access
  that the audit flags in VPN apps ([RESTRICTED-REGIONS.md](../RESTRICTED-REGIONS.md), "Untrusted VPN apps").
  Advanced would become the kind of app it warns about, and ADR 0045's sentence against fakes would weaken.
- **No overlay** (`SYSTEM_ALERT_WINDOW`). The audit flags it too, and a floating counter over other apps shows to
  anyone near the phone and in any screen recording.
- **Nothing else would do.**
  - `getRunningTasks` has been "no longer available to third party applications" since Android 5; it still returns
    "at least the caller's own tasks, and possibly some other tasks such as home that are known to not be
    sensitive" [doc].
  - `getRunningAppProcesses` is documented only as "intended for debugging". In AOSP it returns the caller's own
    processes unless the caller holds `REAL_GET_TASKS` (signature or privileged) or is the recents component
    [code: `ActivityManagerService`, `ProcessList`, `ActivityTaskManagerService.isGetTasksAllowed`].
  - `registerAppUsageObserver` is `@SystemApi` and needs `OBSERVE_APP_USAGE`, whose protection level is
    signature, privileged or role [code: `UsageStatsManager`, `core/res/AndroidManifest.xml`].

  Usage events are the public route. The audit itself reads only totals (`queryAndAggregateUsageStats` and
  `NetworkStatsManager`, ADR 0022, decision 2), never the event stream: only Advanced's network part reads it, as
  ADR 0022, decision 2 says.

### 2. Where it shows

**(a) A summary in a notification, chosen at onboarding.** Advanced posts it while the tunnel runs, on a
channel of its own: low importance, silent, no badge, updated without alerting again. Examples of its text:
- "In the last 10 minutes, 3 apps you were not using sent 2.1 MB."
- "While the screen was off (2 h 10 min), 4 apps you were not using sent 6.3 MB." This form shows for a few
  minutes after the screen comes on, then the first returns.
- "In the last 10 minutes, no app you were not using sent data." Where no app did, but more than the floor was sent with no
  app's name, the line says how much, and that short connections often have none, or that Datapavan no longer asks (ADR
  [0066](0066-android-10s-lost-descriptors.md)). Where an app sent only while its notification could show, or in a state not
  read in time, it says that Datapavan saw no app send in the background. Without usage access, or for a time in which an
  app sent before the first unlock, it says nothing (the maintainer, 2026-12-23; amended on 2026-12-24). Where apps did send, and more than the
  floor was sent with no app's name too, the line says that amount after theirs (the maintainer, 2026-12-24). The tile and "Now"
  say the same, by one rule.
- For five minutes after the phone was unlocked, a line from the sensor log ([ADR
  0060](0060-sensor-log-and-the-usb-grant.md), decision 3, amended 2026-12-25), only after a yes of its own: up to how long the microphone and
  the cameras were in use while the screen was off since the unlock before, in steps, for example "Before you last unlocked the phone, its screen was off for 8 h
  5 min. In that time the microphone was in use for up to 8 h. A use that began or ended in a phone call, or close to one, is not counted here, or only hours later. For one hour after a call, "Now" can show
  it." It stands over the traffic's sentence, or alone where that is not known, as without usage access; no app is named; it never reaches the
  widget or the tile.

Its window starts at 10 minutes, and the lab run of decision 4 sets it. It counts the apps "in the background" that
sent more than a floor set by the lab run (a messenger's keep-alive is not news). A tap opens the "Now" view, behind
Advanced's own lock when the user set one (ADR 0040). It is not a foreground service, so ADR 0034's choice stands. If
ADR 0034's fallback (a `systemExempted` foreground service) is ever taken, the summary moves into that notification.
The user can dismiss it (Android 14 lets users dismiss even ongoing notifications, except while the phone is locked
[doc]); it comes back only when the network part starts again. Onboarding (W9) asks about it together with the
question of the inspection profile (decision 3), with what it shows and who can see it. It is on for users who do not
choose that profile and off for those who do. It is not shown before onboarding has asked. **Built in W9's part 2
(2026-11-30)** as written here: posted by the running tunnel, read each minute while the screen is on and at each
screen-on, its floor 0 until the lab run sets it with "Now"'s, and its battery cost measured in that lab run's paired A40
windows; a user who turns the profile off later finds the summary off, and its switch on the setup checklist.

**(b) An optional home-screen widget, in 0.2.1** (built 2026-12-27 for 0.3.0, its battery cost not measured yet; a tap opens "Now"),
after the lab run, with the same counts and sizes, and the network
part's state. No colour, no badge, no
app name. It is drawn with `RemoteViews`, so no new library (Compose's Glance would be one). It is declared for the
home screen only, never for the lock screen. Its receiver is exported, as widget receivers are, accepts nothing from
the intent and only redraws Advanced's own numbers; ADR 0034's list of exported components and the build's allowlist
grow by it. Whether a non-exported receiver works with every launcher is a device test.

**(c) The Quick Settings tile (W9)** turns the network part on and off, and its subtitle states its state. It shows the
counts only while the phone is unlocked (the tile reads `isLocked()` when the panel opens), since Quick Settings can
be pulled down on a locked phone. **Two tiles, as built in W9's part 2 (2026-11-30):** "Datapavan" and "Pause blocking"
(ADR 0053, decision 6 (c)), since one tile has one tap and the pause's point is one tap. Neither is an active tile, so
that SystemUI draws them from the phone's state each time the panel shows them and keeps none of their state on its
disk; the counts show only unlocked, with the screen on, never under ADR 0047's profile nor before onboarding's question,
and go as the panel closes ([VPN.md](../VPN.md), "Onboarding, the checklist and the tiles").

**(d) "Now", inside the app**, reached from the summary, the tile, the Data use tab and each app's page:
- one row per app that used the network in the window (10 minutes, 1 hour, or since the screen came on), with its
  state, bytes up and down, and its destinations as W3 names them, each with where the name came from; each
  destination shows the name the connection itself sent and, where it differs, the DNS name beside it, in "Now"
  and in the history alike (ADR 0044, decision 4);
- apps "in the background" first, then "with its notification", then "in use"; an app's group is decided by the
  bytes it **sent** in each state, above a floor the lab run sets, 0 until then; bytes received decide no group,
  and apps that sent nothing above the floor come after the three groups, by bytes received; within each group,
  by bytes sent (settled by the maintainer on 2026-11-19; "How it is built", part 3, gives the rule and its
  reason);
- tracker destinations marked from the εxodus network signatures already in `data/exodus/trackers.tsv`, and nothing
  else (W5's plan); no tracker mark where the tracker belongs to the app's own company group, ADR 0020's entities
  held whole or by majority as the audit decides it: the destination is told as the same company as the app
  instead; and where several trackers of one company share one broad signature, one mark names the company
  (settled by the maintainer on 2026-11-19; "How it is built", part 3, gives how a tracker's company is found);
- the flags of decision 4 beside the app they concern;
- per app and state, its bytes sent by kind of destination, and an upload that is kept up, stated by its rate and size
  only ([ADR 0061](0061-traffic-shapes-and-the-destination-split.md), decisions 2 and 3); and, with no bytes beside
  them, the sensor log's sessions with their candidates ([ADR 0060](0060-sensor-log-and-the-usb-grant.md));
- that the app kept a connection open while it was not in use, under its destination: how long, until when, its rhythm or that
  the server began some of it, and its bytes, by the engine's rule
  ([the record](../spikes/2026-12-bh7-own-connection.md)); that the user was not using the app is said only where its
  notification could not show and it ran no foreground service; no notice, no count of such apps and no place in the rows'
  order follows from it; and, once the screen came on, what of it ended while the screen was off, until it next goes off;
- what went outside the tunnel, as Android counted it ([the record](../spikes/2026-12-bh4-byte-count.md)): each app the user left
  out, with what it sent and received while the tunnel ran and from when to when, in a section of its own after the apps' rows, in
  the order of the names; and under each stretch without the tunnel, the least that the apps it carries moved in it together, with
  no app named, or that it is not known. Never that nothing went outside;
- a tap on an app opens its history: W5's "who did this app talk to?" as a timeline from the log, with the state of
  each segment, for the days the user chose to keep.

"Now" reads the engine's live counters in memory, so it works with retention "none" too: what it shows is then gone
when the network part stops. The history reads the log, which opens only on an unlocked phone (ADR 0037). Both are
screens of the network part's process (`:network`), opened by a non-exported intent as the network screen is
(`ui/NetworkEntry.kt`); only a
package name crosses from the audit's app page. Rows keep their order while the view is open, and re-sort only when
the user asks, so nothing moves under a finger or a screen reader's focus.

**Update rates and the battery budget:**

| What | Screen on | Screen off |
|---|---|---|
| Engine's slots | as packets pass (an addition on the existing path) | same |
| Usage events | on a new flow, at most every 5 s | at most once a minute, only with traffic |
| Summary | at most once a minute, when its numbers change | never; once when the screen comes on |
| Widget | at most every 5 minutes, when its numbers change | never; once when the screen comes on |
| Tile | when the panel opens | when the panel opens (state only) |
| "Now" | every second while open | not open |
| Android's count of the apps' traffic (BH4) | two to four times within some 35 s of a start or a stop of the tunnel and of a change of the apps left out; once a minute while "Now" is open and an app is left out | only where the tunnel starts or stops then |

The screen coming on, a clock set, and the network part's start and stop each read at once, so such a reading can
come within 5 seconds of the one before; the screen turning off reads once more, past the readings' margin, at the
screen-on rate; and an ask that comes too soon is made in its turn, not dropped.

Nothing here wakes the phone: work happens while traffic already runs or the screen is on. The budget is the network
part's own, not an addition: the network part with the summary on still meets W9's bar of at most 3 % of a day's
battery (DESIGN §7). A paired measurement on the A40, the same workload with the summary off and on, must show the
difference below a tenth of the network part's own share. The widget is measured the same way before 0.2.1.

### 3. What may show where

Anything on the home screen, the lock screen or in a notification can be seen by whoever holds the phone, and also
by:
- apps with notification access, which read every notification's text;
- Android's notification history;
- a paired smartwatch, unless the notification is marked local only;
- the launcher, which draws a widget's content in its own process;
- accessibility services, and screen recordings: `FLAG_SECURE` covers only the app's own windows.

| Surface | Who can see it | What it may show |
|---|---|---|
| Summary notification | Anyone who unlocks the phone, notification listeners, the notification history | Counts and sizes only, and, after a yes of its own, up to how long the microphone and cameras were in use while the screen was off, in steps and with nothing of a phone call (ADR 0060). Hidden on the lock screen (`VISIBILITY_SECRET`), local only (not sent to a smartwatch) |
| Widget | Anyone at the home screen, the launcher | Counts, sizes and the network part's state |
| Flag notice (opt-in) | As the summary | A count of new flags and of uses of the microphone and cameras while the screen was off, with nothing of a phone call (ADR 0060) only. Hidden on the lock screen, local only |
| Tile | Anyone who pulls down Quick Settings, locked or not | The network part's state; counts only while unlocked |
| "Now" and the history | Whoever unlocks the phone and passes Advanced's own lock, if set | Apps, destinations, sizes, times and flags; blocked from screenshots |

**The rule: outside the app, counts and sizes only, never an app's name and never a destination.** An app's name
outside the app would say which apps the user has, and with a destination, what they do. Inside, the details stay
behind the screen lock and Advanced's own lock, as the log's records do (ADR 0037, ADR 0040).

**Chained apps.** Their destinations are not shown in "Now" either unless the user turned on "Log where these apps
connect" (`chain_log_destinations`). Without it, their rows say only that they went through the user's tool, with
their bytes and state. What the screen shows, a search of an unlocked phone shows too.

**The tool's own row** (the proxy record's R10, built in its unit D; it replaces the rule of 2026-11-19, under which
the switch left the tool's servers out of "Now" too). The maintainer's principle of 2026-11-22, which ADR 0052
decision 8 quotes («چیزی نباید به هیچ دلیلی از زیر چتر نظارتی داتاپاوان در بره حتی با این استدلال که ممکنه گوشی کاربر
بازرسی بشه», "nothing should, for any reason, slip out from under Datapavan's monitoring umbrella, even on the argument
that the user's phone might be searched"), moved the servers into the live view. The maintainer approved R10 with the
proxy record's plan on 2026-11-24, and unit D's choices on 2026-11-25 («تایید شد», "approved", both days).
- **Which tools:** those that can carry traffic inside Datapavan's VPN, each known by its signing key as
  [ADR 0052](0052-apps-built-in-proxies.md) decision 8 tells tools (unit B's B6): a row of the data pack with a proxy mode, Tor
  Browser, its alpha and Briar, and the tool the user chose on the chain screen. A tool that runs only as a VPN cannot
  run its tunnel while Datapavan is the VPN, so its flows then are its own API calls, ads and analytics: it stays an
  ordinary app.
- **Live:** a tool's connections show in "Now" in full, with their address, name and organisation, while each is open
  and for ten minutes after it ends, whatever the switch says. A tool the user sends through a WireGuard tunnel, or
  chains as an app through another tool, is a tunnelled or chained app first, and its row follows that switch. Otherwise
  this covers the chained tool's own servers, and also
  what it sends directly by its own rules for the apps chained through it, mostly domestic sites. After the ten
  minutes the place goes, its bytes stay in the tool's totals, and the row says that some of its connections are no
  longer shown. Nothing an app or the tool sends hides a connection of the tool from "Now" while it is open or in its
  window, but a flood of places: past 128 places of one app, the oldest gives way, the places of what the tool opened
  for the chained apps before its own (ADR 0052, the accepted limits).
- **The log** keeps their app, bytes, times and state. It keeps their addresses only while "Log where apps connect
  through your tool, WireGuard or a proxy" is on, or once the user chose to log where that tool connects for itself,
  one choice per tool, on its row.
- **Under that choice,** the tool's connections that the engine ties to what the chain asked the tool for in the ten
  seconds before stay out of the log, so the choice records the tool's servers and not the chained apps' destinations.
  The engine ties by the address asked, by a name it gave the address, or by the connection's TLS or QUIC hello,
  each at the same port. A connection it cannot tie (a name the tool resolved privately and opened with no readable
  hello, as plain HTTP or behind ECH, one to another port, or one opened later than ten seconds) is logged as the
  tool's own, which the choice's words say.
- **Always kept:** a tool connection whose names match a tracker is kept in full, live and in the log; a blocked
  one keeps its SDK.
- **Unchanged:** the chained apps' own rows.

**The cost, accepted** (the maintainer's caution of 2026-11-24):
- **Who can see:** while a tool runs, and for ten minutes after each of its connections ends, anyone who opens "Now"
  sees where it connects: Orbot's and Tor Browser's bridges, Snowflake's proxies, which are home connections, and the
  servers of the configurations the user added.
- **What a searcher can do with it:** have a bridge or a server blocked for everyone who uses it, and learn what kind
  of tool the user runs.
- **Under ADR 0047's profile:** the same holds within the screen-on session, behind Advanced's own lock. As built in
  W9 (parts 1 and 3; ADR 0047, "How it is built"): the clear at each screen-off and screen-on takes the tools' places,
  the table of their connections' ends and their marks, and the counters that tell a kind of app behaviour; a tool's
  connection still open shows again from its bytes after the clear, as this session's. A tool chosen one by one is
  shown with no window until the screen turns off; the choice is named "Show where TOOL connects for itself" there,
  and its words say that nothing is recorded. It lives in memory only and goes at the screen-off, before the
  engine's clear, and a wipe takes it too. Nothing of it is logged, since the log keeps nothing and "Log where apps
  connect through your tool, WireGuard or a proxy" is off under the profile whatever is stored. Advanced's question
  and switch screens say the cost before the answer (`profile_tool_servers`, ADR 0047 decision 8's fourth limit):
  while the tool runs, "Now" shows its servers, bridges and relays and the sites it reaches directly for the apps sent
  through it, for ten minutes after each connection ends, until the screen turns off, behind Advanced's own code.
- **What is not logged:** nothing of it, unless the user turns on the switch or the tool's choice.
- **Before unit D:** a chained tool's servers were hidden live, and an unchained tool's were logged in full.

**A profile for people whose phones may be searched.** [ADR 0047](0047-profile-for-phones-that-may-be-searched.md)
defines this inspection profile, which the user chooses with one switch, "Keep nothing on this phone": off for
users who do not face searches, on for those who do, decided by the user's own answer and never by country. This
ADR's surfaces must follow it. Under that profile the summary, the flag notice and the widget are off, the tile
shows only the network part's state, and nothing is kept: retention is none and the minimal baseline of decision 4 is not
kept, so "Now" holds only memory and the flags do not run.

### 4. How it is framed, and what is flagged

**Background traffic is mostly ordinary.** Mail syncs, messengers receive pushes, backups run, widgets update. The
words say what ran without the user ("sent while you were not using it"), never "stole", "spied" or "leaked", and
follow ADR 0025's list in every language: absolute numbers first, no word that judges.

**Two flags, stated as facts, whose words show only inside the app:**

1. **An app's first background send:** "Sent in the background today: 240 KB. On the other days kept, 22 of them long enough
   to compare, Datapavan saw it send nothing in the background."
2. **A volume far above the app's own most:** "Sent in the background today: 8 MB. On the other days kept, 22 of them long
   enough to compare, at most 3 MB in a day."

Beside each, where there were any: "While its notification could show, it sent up to 500 MB in a day. While you used it,
up to 3 MB in a day." (Amended 2026-12-23 by [ADR 0061](0061-traffic-shapes-and-the-destination-split.md), decision 4,
which has every sentence, the amounts from which a flag is marked and the rules. The words of 2026-11-14, "while you
were not using it", left out what the app sent while its notification could show, and so could be false.)

Both compare the app only with itself. They need seven days that count besides today: six hours or more of the network part
with usage access. The history comes from one of two places:

- **The log,** when the user keeps it for 30 days; one of seven holds six besides today, and the screen that offers it
  says so. Beside it are kept for the flags, sealed as the log is: which days count, the apps that came back into the VPN, and the sums of the days that
  are over (ADR 0037, decision 1, as built on 2026-12-27).
- **A minimal baseline, by the user's choice,** offered in the settings and off by default, so that flags work with a
  shorter retention or with none. It holds, for each app, the most it sent in the background in one day, in all and to
  each kind of destination, for this stretch of 30 days that count and for the one before, and today's totals so far: at
  most ten numbers for each stretch, ten for what it sent today and ten for what it may have sent today besides ([ADR 0061](0061-traffic-shapes-and-the-destination-split.md),
  decision 4, as amended on 2026-12-23, and "As built in 0.3.0"; one number per app until 2026-12-15, at most eleven until that day). It holds no
  time of day, no date for the app, no destination and no day-by-day series; for the phone, the dates of its stretches
  and of today, how many days it has learned and how many of today's hours count; and of an app that is held back, the counted days left of
  it. A stretch's end drops the older one. With it, flag 2 reads "From 3
  November until yesterday, at most 3 MB in a day", and an app with nothing yet, after the learning days, gives flag 1.
  "Start again" deletes it all. It is kept apart from the log, in Advanced's private storage, sealed with a Keystore key
  that works only while the phone is unlocked (as ADR 0037's private key does); what a locked period adds waits in
  memory and is written at the next unlock. An app's numbers are deleted when the app is removed. The baseline is wiped
  with the log ("Delete the log now", the panic wipe of ADR 0040), its key with it, is never kept under the inspection
  profile, and is deleted when the user turns that profile on.

**Why this baseline is acceptable where a full one was not.** The full baseline set aside earlier would have kept,
past the user's retention and without asking, which apps sent in the background, when, and how much, day by day: a
timeline of the phone's use. A search of a phone with the minimal baseline learns, for each installed app that has
sent in the background, the size of its largest day in each of the last two stretches of 30 days that count, what it sent
today, and when the stretches began. It learns no time of day, no destination and no pattern; with ADR 0061's numbers, also
which kinds of destination each app reached in the background. The app list already shows which apps are installed, and
Android's own data-usage screen already shows each app's background data for the last month to anyone who unlocks
the phone (ADR 0022). So the baseline adds almost nothing that a search finds elsewhere, and only for users who
chose it.

ADR 0061 adds two more flags of the same form, by kind of destination and on background bytes only: an app's first
send to a kind in the days kept, and a day above its own most to a kind. They are flags like these two, beside the app
and counted in the flag notice as these are.

Set aside: comparing with other apps or with lab ranges per kind of app. Those ranges need their own ADR first (ADR
0025, point 5). With neither the log for 30 days nor the baseline, there are no flags, and the view says why and
how to have them.

The floor of what counts as sending in "Now" and the summary, and the grace period, come from a lab run recorded in
`docs/spikes/` before they ship. How many days, from what amount and how far above start as choices, by ADR 0061's
names, and are fixed by weeks on a phone in daily use, since ten apps and one night hold no weeks (amended 2026-12-23).
**Amended 2027-01-01:** 0.3.0 ships the three as they started, chosen and not measured: 30 seconds of grace, a floor of 0
and a window of ten minutes, as 0.2.0 to 0.2.2 did. A floor of 0 errs to one side: an app that sent anything at all is
counted, a messenger's keep-alive too, so the view and the summary name too many and leave out none for its size. The
ten-app session on the A40 comes before the tag and looks for what Advanced breaks and for a mark that nobody can
explain; the idle night and the three values follow it, in `docs/spikes/`, and change in a later release.
The lab run: W3's ten-app session and an idle night on the A40 and the emulators, the same lab W8 plans for proxy-like
behaviour. Every flag on that session is explained in the notes.

**No flag reaches the summary, the widget or the tile.** They show neutral counts, never a count of flags, in no
warning colour. This keeps ADR 0025's reason: a notification about one app, mostly wrong, teaches people to ignore
it or to remove what they need.

**A flag notice, only if the user turns it on.** A separate setting, off by default, lets a new flag raise a silent
notification on a channel of its own: a count only, with no app and no destination named, for example "1 event to
look at. Tap to see it." One app is one event a day, whatever flags it raises. **It counts flags by a yes of their own, and each phone limits itself** (amended by the
maintainer on 2026-12-27, in place of 2026-12-23's "not until their rate was measured on a phone in daily use": one phone in daily
use could only have shown that they come too often, never that they come seldom enough, and nothing of other people's phones):
- it takes the largest flags alone: a first send of 1 MB or more, or a day above three times the most before and at least 5 MB
  above it; those shown in the app stay as ADR 0061 has them;
- it counts none before 30 days that count;
- an app with such flags on three of the last 28 days is left out. This rule comes first, or one app could silence the notice about
  all others;
- once flags still counted came on more than four of the last 28 days, it counts none, and the switch says so. Both end by
  themselves as the days pass. Two apps that work together can bring this about: the flags still show in "Now" and in each app's
  history, and the uses of the microphone and the cameras are never touched by it.

For this it keeps, for 28 days, on which days an app had such a flag (at most four days an app and six for the phone), sealed under
a key of its own, gone with the log's wipe and never kept under the inspection profile. Days older than that go at the process's start and
by the log's job, with no wake-up of their own; on a locked phone the file goes whole by when a day was last written into it. The yes is
taken only where the phone's Keystore keeps the file, and a file that looked at a day after today begins anew. It follows the summary's rules (hidden on the lock screen, local only, no colour, no
badge), opens "Now" behind Advanced's own lock, and never exists under the inspection profile. Its one other input is
the uses of the microphone and the cameras while the screen was off, each once, and one that a phone call began or cut only hours later (ADR
0060, decision 3, amended 2026-12-25); nothing else feeds it. It comes as the phone is unlocked and goes once "Now" showed what it counts; its
channel is there only while it is on. Built first with that input alone, "Microphone and camera events" by its channel's name: the flags
join it by a switch of their own below the first (2026-12-27), since who agreed to the one has not agreed to the other, and its channel is then
called "Events to look at". The words avoid
"unusual", which ADR 0025's list rules out.

**What this changes in ADR 0025.** Decision 1 is amended for Advanced's live surfaces, and only so far as this:
- a count across all apps of those that sent while not in use, with sizes and no app named, may appear in the
  summary notification and the widget;
- a count of new flags, with no app or destination named, may appear in the flag notice, once the user turned it
  on;
- and, by ADR 0060, up to how long the microphone and the cameras were in use while the screen was off, in the summary, and a count of their
  uses in the flag notice, each once the user turned it on, and neither saying anything of a phone call.

Nothing about one app becomes a notification, a badge, a colour, a score or a rank, and decision 4's words hold
everywhere.

**Destinations.** No destination is ever called malicious. Trackers are named only from the εxodus network
signatures, as W5 planned, and an organisation only from the dataset of ADR 0036.

### 5. What the view cannot see, said on the view

A short section "What this view cannot see" sits at the end of "Now", in plain words:

- **Traffic sent on an app's behalf is shown under the sender.** Push messages come through Google Play services,
  downloads through Android's download manager, and some apps send through another app. Their bytes show under
  that sender, not the app that asked. A messenger that fetches a message after a push shows its own fetch, in the
  background, which is ordinary.
- **Content is not seen.** Encrypted traffic shows its size, destination and time, never what was sent.
- **Use on the device is not seen.** Whether an app read contacts, files, photos or messages on the phone: Android's
  history of such access is closed to apps, but for one that holds the permission below and is built to instrument
  itself, on Android 11 to 16, as Datapavan is not. With the optional mode, a permission granted once over USB, Datapavan
  reads only each app's last use of the microphone and cameras, and its last read of the clipboard, never what it holds
  (ADR 0060, amended 2026-12-22). Only the sending shows.
- **Which app records is inferred,** unless the optional mode names it, where Android's record rules out every other;
  a recording Android gave silence is not in that record from Android 12 (ADR 0060, amended 2026-12-22); wake-word listening and
  the system's own recordings are not seen; on some phones face unlock and the torch use a camera; a call is the phone's
  own call, told from Android's audio mode, which only the phone's call stack can set to a call, and a call through an
  app shows as any other use (ADR 0060, amended 2026-12-21).
- **An upload's rate and size do not say what it carries;** a tracker reached under a name Datapavan cannot read, or
  through the app's own servers, counts as another destination (ADR 0061).
- **A connection kept open is stated by a rule that misses some.** It takes ten unbroken minutes and small exchanges at a
  steady rhythm, or some that the server began. Data every few seconds, larger pieces, uneven times of the app's own, and
  QUIC are not told, and an app can easily stay out. The time counts from the VPN's start, the app's last use, or data that
  passed again after a longer pause, so it can be shorter than the whole.
- **What an app sends while its notification could show is in no flag,** so an app that runs a service all day has
  nothing to compare. An upload you started can go on after you leave the app, and then counts as sent in the background
  (ADR 0061, amended 2026-12-23).
- **Some apps cannot be told apart.** Apps that share one UID count together (ADR 0022). Keyboards, live
  wallpapers and other services that the system binds have no activity of their own: a keyboard is counted "in use"
  while the screen is on, since it may be shown, and "in the background" while the screen is off (ADR 0025's
  keyboard spike: Android counts a shown keyboard as foreground). The user's circumvention tool carries the chained
  apps' traffic, so its bytes include theirs; it is marked so and not counted in the summary.
- **Gaps in the tunnel.** Nothing is seen while another VPN holds Android's one VPN slot, for apps the user left out
  (ADR 0041), for apps in a work profile, a private space or another user, which have VPNs of their own, before
  the first unlock after a restart, or when traffic goes around the VPN (DESIGN §7). Traffic between apps over
  loopback never enters the tunnel. Of the apps left out, "Now" has Android's count of their bytes, and no destination.
- **What goes around the running tunnel is not told:** Android 10 and 11 give no app a way to tell it; from 12 on the engine
  counts what a rule would need, and nothing is told until that rule has held on a phone (DESIGN §13.3, BH4). And on most phones a computer that uses the phone's
  connection does not go through the tunnel.
- **Sizes** are what the apps sent and received through the network part. Android's data-usage screen also counts
  headers and resent packets, so it shows a little more. What went outside the tunnel has Android's own sizes.
- **"With its notification" is what Android allows, not what the user saw.** A channel the user turned off, a vendor
  that hides some notifications, and below Android 13 an app whose notifications the user turned off, which another
  app cannot see, still count "with its notification". A media notification shows without the permission, so a player
  not allowed notifications counts in the background while its notification shows. On Android 12 and later a service
  shorter than 10 seconds is in the background, though Android shows some notifications at once.
- **"In use" is what Android records of activities.** Two things real apps meet follow from it. **On some phones the
  feed left of the home screen may count as in the background.** Launcher3 draws it as the Google app's window over
  the launcher, not as an activity of the Google app [source: Launcher3's `LauncherOverlayManager`], and where a
  launcher does so, the feed's traffic while the user scrolls it counts in the background. On the Android 17 Google
  Play emulator image, with the Pixel Launcher and the Google app 17.76.14, the feed is an activity of the Google
  app, `MinusOneActivity`, which holds the focus while it shows, and its traffic counted in use: 82 KB sent and 1.3
  MB received in a minute of scrolling, all in use ([spike](../spikes/2026-11-feed-left-of-home.md), with its script
  and log). On the Galaxy A40 (One UI 3.1, Android 11) the panel left of the home screen is Samsung Free, an activity
  of its own that Android records as resumed while it shows, so its traffic counts in use too; that One UI Home
  offers no Google Discover. Launchers that draw the Google app's feed over themselves are not measured, so "Now"
  keeps the line, scoped to some phones (the maintainer, 2026-11-19). And an app that Android lets start activities
  from the background, such as one with an accessibility service the system binds or with "display over other apps",
  can resume an activity, even an invisible one, just before it sends, so that its sending counts as in use for the
  grace after; such access is what stalkerware holds, and the audit flags it.

### 6. Tests, and when it is done

On the emulators with Android 10, 11, 15 and 17, by script, with debug builds' screenshot switch (ADR 0040):

1. A workload app sends in the background, on a timer and through a long connection opened while it was on screen,
   while another app is on screen. "Now" names it "in the background" with its bytes within 5 % of what it sent; the
   app on screen is "in use"; a foreground service is "with its notification".
2. The summary shows the right count and size; it shows nothing on the lock screen; it is marked local only; it does
   not exist before onboarding has asked, nor under the inspection profile, and is gone with `POST_NOTIFICATIONS`
   denied. The flag notice does not exist until the user turns it on, its channel neither, never under the inspection profile, and
   carries only a count. The sensor log's line is not in the summary without its own yes; with it, a recording through a phone call is told as
   without the call, and one that the call began or cut in neither (`lab/sensor-log/run.sh`, the stage `outside`).
3. The tile shows counts only while unlocked; for 0.2.1, the widget shows the summary's numbers.
4. Nothing outside the app names an app or a destination: the text of every notification, widget and tile is read
   over adb (`dumpsys notification`, the widget's views) and checked against every package and destination of the run.
5. Chained apps' destinations do not appear in "Now" while the switch is off.
6. Without usage access, and before the first unlock after a restart, flows show without a state and the summary says nothing of the traffic:
   it is off, but for the sensor log's line where the user turned that on, which needs no usage access (amended 2026-12-25).
7. The minimal baseline: off by default; with it on and retention "none", flags appear after the learning days; its file
   holds at most the numbers of ADR 0061 decision 4 and no destination or time of day; it cannot be read while the phone
   is locked; it is gone after the log's wipe, after an app's removal (that app's numbers), and when the inspection
   profile is turned on.
8. Battery: the paired A40 measurement of decision 2, and W9's window on the A56 with the summary on; the widget's
   own paired measurement before 0.2.1.
9. The new screens pass the accessibility check in all eight languages and both pseudo-locales
   (`scripts/screenshots.sh`): labels, 48 dp targets, rows that keep their order, destinations isolated as
   left-to-right tokens in right-to-left text. The strings are translated and reviewed as ADR 0030 sets out, against
   ADR 0025's list of words.
10. The lab run of decision 4 is recorded in `docs/spikes/`, with every flag explained, before the flags ship. (Amended
    2027-01-01: the ten-app session, with every flag of it explained, before 0.3.0 is tagged; the idle night, and the
    values that both set, after it: decision 4.)
11. **A test with real users gates the strings.** Before the words are final, a small comprehension test asks
    whether people understand "sent while you were not using it", the summary, the flags and the flag notice
    without fear, and without learning to ignore them. It is part of the redesign's test with real users that
    gates Advanced's first release (ADR 0045, decision 8). How it is run:
    - **Who:** a few people in each language tested, Persian first, among them people at risk, reached through
      organisations that already work with them (digital-security trainers), never through the project's own
      lists.
    - **What:** on a test phone of the project's, with workload apps and never the participant's own phone, each
      person sees the summary, "Now" and a flag, says in their own words what each means and what they would do,
      and then what they would do if it showed every day.
    - **Consent:** each person is told what the test is for, what is noted and that they can stop at any time,
      and agrees before it starts. No name, contact, face, voice or phone data is kept; the notes hold only the
      answers, under a number.
    - **After it:** the English strings are changed where people misread them or were afraid, and the changed
      strings go through ADR 0030's translation and review again. A summary of the findings, with nothing that
      identifies anyone, is recorded in `docs/spikes/`.

On the A40 (Samsung, Android 11), the same as 1 to 3 with split screen and pop-up view.

Done when all of these pass. 0.2.0 meets W5's gate with "Now", the per-app history, the summary and the tile's
counts (the last two with W9). The widget is not in 0.2.0: it follows in 0.2.1, after the lab run, with its own
tests.

### 7. Against the best in the field

Read on 2026-11-14:

| Tool | Live in the app | In use or in the background | Outside the app |
|---|---|---|---|
| PCAPdroid | Each connection with app, name, status and volume | Not shown | A persistent notification with "details about the captured traffic" (a `specialUse` foreground service [source]) |
| NetGuard | Access attempts logged and searchable (Pro) | A rule "allow when screen on"; no in-use state | Optional notice when an app accesses the internet; a speed graph in a notification (Pro) |
| RethinkDNS | A per-app report "on when connections were made, how many were made, and to where" | Rules by "app-foreground / app-background", through an accessibility service [source] | A Quick Settings tile [source] |
| TrackerControl | Tracker companies, destinations and countries in real time | Not shown | Not stated |
| GlassWire for Android | "When an app starts using the network, you can see it immediately"; per-app use and graphs | Reveals apps that connect in the background; no state stated | Not stated. Still on Google Play and free per its FAQ; users in its forum report it unreliable in 2025 and 2026 |
| DuckDuckGo App Tracking Protection | Trackers blocked per app in real time | Not shown | A daily summary notification of blocked tracking attempts |
| Lumen Privacy Monitor (ICSI) | Per-app flows and personal data found, with optional TLS interception | Not shown | Not found. The last release found, 2.2.2, mentions a fix for Android 9 |

**What this combination adds.** No tool read shows, live, which apps sent while the user was not using them, from
the in-use state by the public usage events rather than an accessibility service. None states what may show
outside the app, or keeps destinations off the lock screen and away from notification listeners. None flags only
against the app's own history, with thresholds from a published lab run. None says on the view what it cannot see.
Each piece exists somewhere; together, without decrypting and without new permissions, they are best in class for
an app on stock Android. iOS's App Privacy Report (iOS 15.2 and later), a system feature the user turns on, is the
closest system reference. It is a record of the past seven days, not a live view: when each app accessed data
and sensors such as location, photos, camera, microphone and contacts; the domains each app contacted, itself or
through content in it; the domains contacted by websites in apps; and the most contacted domains. It is kept
encrypted on the device. Apple's page states no sizes and no split by whether the app was in use.

**Frontier research is not needed**, beyond the lab run for thresholds. The data are Android's own and the engine's;
the open questions are measurements, not methods. Detecting what an app took, rather than that it sent, would need
decryption (Lumen) or the operating system (stage 3), and both are out of scope here.

## Consequences

- **The W5 gate is met in Advanced.** DESIGN.md's W5 row links here.
- **ADR 0025 changes for Advanced's live surfaces only,** as decision 4 sets out: a count across apps in the
  summary and the widget, and a count of new flags in the opt-in flag notice, never an app's name. The roadmap's
  widget line ("only its state and the date of the last check") changes to "its state and counts across apps, never
  an app's name or a count of flags", in 0.2.1.
- **ADR 0034 grows by one exported component in 0.2.1,** the widget's receiver, and `POST_NOTIFICATIONS` gains a use
  it did not list. No permission is added.
- **More strings,** in eight languages, held to ADR 0025's words, and a comprehension test with real users before
  they are final. More lab work: the threshold run.
- **Accepted limits:** the summary can be read by any app with notification access, which is why it carries no
  names; flags need history, either a week of the log or the minimal baseline, so users who keep nothing get no
  flags; traffic sent on an app's behalf shows under the sender. While a circumvention tool runs, its servers and
  bridges are in "Now" for anyone who opens it then (decision 3, the tool's own row): a searcher can have them
  blocked, and learns what kind of tool the user runs. An app that sends through a tool's open local proxy, which the
  tool's rules then send directly, keeps its destinations out of the history under the tool's row, live in "Now"
  for their window; Datapavan cannot see the app's side of the phone's loopback.

## Sources

All read on 2026-11-14.

- `UsageEvents.Event`: https://developer.android.com/reference/android/app/usage/UsageEvents.Event
- `UsageStatsManager`: https://developer.android.com/reference/android/app/usage/UsageStatsManager
- Android 14 changes for all apps (dismissible ongoing notifications): https://developer.android.com/about/versions/14/behavior-changes-all
- `ActivityManager` (`getRunningTasks`, `getRunningAppProcesses`): https://developer.android.com/reference/android/app/ActivityManager
- AOSP `main`, read on android.googlesource.com: `services/core/java/com/android/server/am/ActivityManagerService.java`
  (`getRunningAppProcesses`), `services/core/java/com/android/server/am/ProcessList.java`
  (`getRunningAppProcessesLOSP`), `services/core/java/com/android/server/wm/ActivityTaskManagerService.java`
  (`isGetTasksAllowed`), `core/java/android/app/usage/UsageStatsManager.java` (`registerAppUsageObserver`) and
  `core/res/AndroidManifest.xml` (`REAL_GET_TASKS`, `OBSERVE_APP_USAGE`)
- Apple, "About App Privacy Report": https://support.apple.com/en-us/102188
- PCAPdroid quick start: https://emanuele-f.github.io/PCAPdroid/quick_start, and its manifest on GitHub
- NetGuard README: https://github.com/M66B/NetGuard
- RethinkDNS README and manifests: https://github.com/celzero/rethink-app (`app/src/main` and `app/src/full`)
- TrackerControl: https://trackercontrol.org/
- GlassWire FAQ: https://www.glasswire.com/faq/; Help Net Security, 2025-12-16: https://www.helpnetsecurity.com/?p=351239
- DuckDuckGo, "Introducing App Tracking Protection", 2021-11-18: https://spreadprivacy.com/introducing-app-tracking-protection
- Lumen: εxodus report 63789 (https://reports.exodus-privacy.eu.org/en/reports/63789) and APKMirror's listing of
  2.2.2, found by search; the app itself was not tested

## Settled with the maintainer (2026-11-14)

- **The summary's default:** asked at onboarding together with ADR 0047's profile question; on for users who do not
  choose the profile, off for those who do; not shown before onboarding asks (decision 2).
- **The windows:** the summary's starts at 10 minutes and the "in use" grace at 30 seconds; the lab run sets both.
- **A flag notice:** yes, opt-in and off by default, a silent count with nothing named, never under the inspection
  profile (decision 4). The maintainer's example said "1 unusual event"; the string avoids "unusual" because ADR
  0025's list rules it out.
- **The widget:** not in 0.2.0; it follows in 0.2.1, after the lab run.
- **Added at the maintainer's request:** the comprehension test with real users (decision 6, item 11) and the
  minimal baseline, so that flags work without a kept log (decision 4).
- **Checked against the sources below:** the public routes to another app's state (decision 1) and iOS's App
  Privacy Report (decision 7). Both held; `getRunningTasks` may also return the home screen's task (decision 1).

## How it is built

**W5, part 2: the data behind "Now" and the history (2026-11-18, decisions 1 and 2 (d)).** What was chosen where
this ADR left room, and why. Part 3 builds the screens on it.

- **The one-second slots are each flow's own** (`core/net/src/engine/activity.rs`). The first count in each
  second of the wall clock notes a mark: the second, and the flow's counts before it; a second's bytes are the
  counts from its mark to the next. An app's slots are its flows' marks, so an app with no traffic holds none.
  Slots kept per app alone could not cut a flow's segment at the second its app's state changed, which needs that
  flow's own bytes on each side. The mark is taken after the log's cut at the quarter hours (ADR 0037, decision 1),
  so a mark never spans two segments; an app's lookups to the network part's own DNS address are marked the
  same way, under the lock they already take.
- **The cost on the hot path.** Within a second a count adds a division, an addition, a few comparisons and one
  atomic load, and takes no lock; the first count of a second takes the lock of the flow's own marks. Measured on the
  development machine (x86-64, release build, 2026-11-18): a count costs 12.5 to 13.2 ns with states told and
  without, no difference within the measurement; a count that notes a mark costs 45 to 96 ns, the minute's
  readings included (the higher figure while other builds ran on the machine), and 106 to 116 ns since the fix
  round, which counts each app's waiting seconds under a lock for its share, once a second per flow. ADR 0044's
  cost note says the same.
- **A second is placed** once a reading covers all of it: in use if the app was in use at any moment of it, else
  with its notification if it was so at any moment, else in the background, so that a second is in the
  background only when the app was in the background throughout. Where a reading knew nothing, the second has no
  state and its reason: no usage access, no events (as before the first unlock), told too late, no app (a flow
  Android named no app for), or not told (before the tracker's first reading, in a gap a clock set back left, or
  when the network part stopped before a reading came). One byte carries the state and the reason, in the log's
  records and in the snapshot (`states.rs`, `Placed::code`).
- **A segment is cut where its app's state changes,** as far back as its marks reach, where the timeline's state
  changed: the engine walks back over the seconds of the new state, at most 120 of them and never before the
  second after the last it placed in that segment (which a later, overlapping reading may tell otherwise), so that
  a quiet stretch after a change belongs to the new part (fix round 1, engine nit 2). The timeline keeps the 120
  seconds before the end of what was told, for that walk. A segment cut at a quarter hour or at its flow's end before
  its seconds are placed waits, held, and is written once they are, before the live flows' parts of the same reading,
  so that a flow's records reach the log in time order (nit 1); a segment with no count, as a refused connection's,
  takes the state of its last moment, and so does the end of one that goes quiet after its app's state changed: where
  the state of its last moment is known and differs from its last bytes', it is cut where that state began, walking
  back as above, and ends with a part of no bytes in it (fix round 2, the fresh review's m4). Held records are handed
  to the next engine when the tunnel is set up again, and an engine that cannot start writes them as not told at
  once; when the network part stops, its tracker reads once more first, and what is still not told is written as "not
  told". Lookups' records are cut the same way and carry their app's state.
- **The window and each app's share.** Each flow, and each app's lookups, holds at most 120 seconds with counts
  not placed yet, all of them together at most 65,536, and at most 4,096 cut segments wait. Each app may hold a
  quarter of the two bounds, 16,384 seconds and 1,024 segments, so that one app's flood never pushes another's
  states out, as ADR 0044 already shares the engine's other bounds (fix round 1, engine finding 2). Past its share
  of seconds an app gives up its own oldest, only as many as bring it 256 below it (the seconds before its n-th
  oldest, found over its flows, lookups and held segments); past the bound of all, the app that holds the most
  does the same; past its share of segments, its oldest segment is written (fix round 2, the second reviews' N1
  and m1). With the screen off and a reading a minute, one app with 250 busy flows loses none of its states, 280
  lose 7.8 % and 300 lose 14.5 %, near what the share itself allows. What
  an app can still do to itself: past about 273 flows each counting every second with the screen off, or 17
  short flows ending each second, part of its own traffic has no state, "told too late"; never another app's. With
  the screen off and a reading a minute, 400 busy flows lose 38 % of their states, 1,000 lose 78 % and 2,000 lose
  92 % (measured in a release build, fix round 3, R10): a torrent client's peers on one mapping reach such counts.
  A compact mark per flow, a map of its 120 seconds with the counts at the cuts, would let the bound hold far more;
  it is left for the lab run to show the need.
  What is told too late is counted, in the engine's last counter, for all apps together, and by app and window
  as part 3 sets out (below). The engine asks the network part's Kotlin side for a
  reading when a flow opens, at each new second counted and when a segment is held for its states (at most every
  5 seconds, so that a lone burst shorter than 5 seconds asks too; fix round 2, the fresh review's m2), and after
  a reading that left seconds or segments waiting; the tracker reads at most every 5 seconds with the screen on and
  once a minute with it off, and makes an ask that comes sooner in its turn. With no reading at all for 120 seconds,
  as with no tracker, each new second past a flow's window costs one settle of all that waits for each app at the
  window: a pass over the flows, once a second per app (engine nit 4 of the first review, accepted: it needs the tracker
  gone). A wall clock set back by a second or more places every second held at once, and the engine forgets
  the readings of the old clock, whose spans could cover the new clock's next seconds: those wait for readings of
  their own, so that the seconds of two clocks never meet one reading.
- **How long a record waits, and what is lost.** While the network part runs and the phone is awake, a second waits
  at most one reading's period after it, 5 seconds with the screen on and a minute with it off, plus 3 seconds: the 2
  a reading leaves for events not reported yet, and the second itself, since a reading made at once after the
  second's ask may end before it and the next comes a period later. The window of 120 holds twice that, and the
  screen turning off reads once more, so that what was sent while it was on is placed then. A record then waits the
  log's usual 30 seconds of gathering. A flow open but idle is cut at each quarter hour, and its segment asks for its
  state: the reading made at once ends 2 seconds before the cut, so a second follows a reading's period later, two
  readings each quarter hour while such a flow stays open and the phone is awake (fix round 3, the fresh review's
  n2). A UDP flow ended by its timer, 120 seconds after its last datagram, waits the same way for the state of its
  end, and asks (fix round 3, R7). Both go beyond decision 1's "only when traffic runs" (accepted: no alarm, and at
  most a reading a minute with the screen off). In deep sleep nothing runs, since no alarm
  is set, so what waits is placed when the phone wakes. If the network part's process dies meanwhile, what waits is
  lost with it: the held segments and the live flows' open segments, as any record not yet handed to the log is (ADR
  0044's table).
- **The tracker lives in `:network`** (`android/network/.../activity/`), in the network part's process beside the
  engine it feeds: `:network` cannot depend on `:app`, and needs of the audit only the rule of usage access, which
  is in `android/shared` for both. A pure core (`UsageStates`) places the events and is tested on the JVM, one test
  for each rule; `StateTracker` reads them. The rules as built:
  - an activity is visible from its `ACTIVITY_RESUMED` to its `ACTIVITY_STOPPED` (paused but not stopped, as in
    split screen, it still is), while the screen is interactive, and while the lock screen is not over it unless
    the activity was resumed after the lock screen showed (a camera or a call over it);
  - an activity is known by its package and class only, since the instance is `@SystemApi`: a `STOPPED` that
    comes within 30 seconds after a `RESUMED` of the same class that itself followed a `PAUSED`, with no `PAUSED`
    since, is another instance's stop and ends nothing. When a screen starts another of its own class, as AOSP
    Settings opens each sub-page, or Back returns to a first instance, Android pauses the one, resumes the other
    and then stops the first [doc: "Coordinating activities"], once the new one is idle or at its idle timeout,
    10 seconds on a phone, counted after the resume and before the stop's own round trip, so a stop the timeout
    drives always comes after 10 seconds [code: `ActivityTaskSupervisor`, `completeResumeLocked`]: the 30 cover a
    timeout multiplied by two and the round trip (fix round 1, Kotlin finding 1; fix round 3, R1). An activity
    kept so ends when another activity is resumed within 2
    seconds of that stop while it was not paused, as Android resumes the next screen at once when a process dies,
    and when the screen turns off, which stops every screen shown and resumes it after: an app whose process dies
    after a pause and resume of its own screen (a permission dialog, a share sheet), or that kills itself so on
    purpose, stays in use for its grace only, not until the phone restarts (fix round 2, N2). A later resume
    beside it, in another window of a split screen, ends nothing (fix round 3, R1). Events within one millisecond
    keep the order Android gave them, and an event read again in the overlap is matched once by its fields, so that a
    resume read twice does not undo the pause before it;
  - the default keyboard is in use while the screen is interactive and in the background while it is not, as
    decision 5 says, with no grace;
  - the grace is `UsageStates.GRACE_MS`, 30 seconds, one constant for the lab run to set;
  - each reading ends 2 seconds before the wall clock, for events not reported yet, and reads again the last 10
    seconds of the one before: an event late or out of order within them corrects the intervals told, which the
    engine uses for seconds it has not placed yet, for its cuts and for the state now, but not for seconds it
    placed already. For bytes, an event counts only if it was in Android's record 2 seconds after its moment
    (fix round 3, the fresh review's m1). AOSP
    reports usage events to its service as they happen [code: `ActivityTaskManagerService`,
    `UsageStatsService.reportEvent`], and the emulator's check counts those that came later than the margin
    (`activity-late` in the debug dump). Waiting 10 seconds more before placing each second would cost "Now" and
    the log as much, for a case the emulator does not show; the lab run measures it on phones. Past 256 intervals
    of one app in the timeline, the one that ended first gives way (fix round 3, n3). The
    first reading, and the first after one without access or one the engine did not take, reads back to the
    phone's start, at most 30 days, so that a foreground service started before the network part, as a messenger's
    or the user's own tool's, is found (fix round 2, the fresh review's M1), and after a clock set back
    from what the set back carried (fix round 3, R3), while a reading that finds no events keeps what is open. One
    that finds no change of the screen in Android's record takes the screen as the broadcasts last told it, not as
    on (fix round 3, n4);
  - a wall clock set back is found against the time since the phone started, and by `ACTION_TIME_CHANGED`;
    readings begin anew from the moment it was found, carrying what is open with its times moved back by how far
    the clock went, so that the grace of an app just left runs on and the lock screen keeps its order (fix round
    2, m3);
  - it reads when the engine asks, within decision 1's rates, an ask that comes sooner made in its turn; once when
    the screen turns off; and at once when the network part starts, when the screen comes on (the view may open),
    when the clock is set, and when it stops (`ReadingRules` and `Turns`, tested at their edges, with the rule for a
    clock set back and what a reading knows; the two lines that hand them the broadcasts have no JVM test).
    `ACTION_SCREEN_ON`, `ACTION_SCREEN_OFF` and `ACTION_TIME_CHANGED` are received while the tunnel runs. The
    engine's asking adds to decision 1's "when a flow starts" the case of a long connection with no new flow, and of
    seconds a reading left waiting: the same rates. No alarm wakes the phone;
  - each reading reads each package's UID again, since a package installed again gets a new UID in the same boot;
    from Android 15 the query asks for the twelve kinds of event only (`UsageEventsQuery`), and an empty span, as
    just after a set back, is not asked of Android, whose query refuses it.
  Without usage access, or before the first unlock (`UserManager.isUserUnlocked`), it tells the engine that
  nothing is known, and the debug dump and the snapshot say which.
- **The live counters** (`engine/now.rs`) keep each placed second's bytes, as the app sent and received them (a
  little less than Android's count, decision 5), by state in whole minutes and since the screen came on, by the
  time of the `SCREEN_INTERACTIVE` event or the broadcast. The window of 10 minutes is the current minute and the
  9 before, so it reaches back at least 9 and never more than 10 minutes; the hour likewise 59 to 60. Seconds not
  placed yet count apart, "not told yet", so that the view needs no reading to show them. Each destination is the
  flow's name, where it came from, the DNS name beside it and the app's own DNS (by address where it has no name),
  with ECH, the known resolver, came-in, and the organisation behind its network from the offline table, looked
  up out of the engine's locks, at most 64 addresses for one snapshot, and kept for at most 4,096 addresses (fix
  round 1, engine finding 7: looking them all up under the activity lock took 108 ms for 2,048 destinations with
  the real table on the review's machine). A chained app's flow whose
  destination stays out of the log adds to its app's bytes only, marked as through the tool; the tool's own app
  is marked; turning "Log where these apps connect" off, or a chain that leaves an app out, drops its destinations
  at once, from the counts, from its flows and segments still waiting and from the organisations looked up
  (finding 1; fix round 2, N8), and marks the app through the tool only for flows that went through it, not for a
  connection opened directly before the chain, which goes on directly (N3). A TCP connection carries the route its
  connect took into its record, so one whose connect straddles a chain switched on or off is shown, and logged,
  the way it went (fix round 3, R2); any flow through the tool to a destination marks it so (R6). A flow of no app waits for its second
  to be over before it is placed, and a clock set back makes each flow note its next second anew, so that no byte
  counted after it is lost (findings 3 and 4). A clock set back by a second or more forgets the minutes later
  than the new clock's, and with them the bytes the old clock counted in them: the old clock's later minutes
  cannot be told apart from the new clock's (accepted; keying the windows by the time since the phone started,
  which a set back never moves, would keep them, with wall-clock minutes for the labels only). The window "since
  the screen came on" lasts until the screen next comes on, so an app and its destinations stay in memory from
  one screen-on to the next, the night after the phone was put down included. Memory only, kept with retention
  "none", handed to the next engine, gone when the network part stops.
- **Bounds.** At most 512 apps, each with at most 60 minutes of counts (about 4.4 KB); at most 2,048
  destinations, 128 for one app, each with its flow (names at their longest, 253 bytes, about 1 KB) and 60
  minutes (1.4 KB): together about 7 MB at the very worst, and some hundreds of kilobytes on a busy phone. Marks:
  65,536 of 40 bytes, 2.6 MB, and up to twice that in room their deques keep, which they give back once settled;
  held segments: 4,096, each with its flow, under 4 MB with names at their longest. Past a bound, the app or destination
  with bytes the longest ago gives way. A place guarded as an app's own proxy's first hop (ADR 0052, decision 8) gives
  way only after every other place of its app or of all apps, and while the view is built such places have a cap of
  their own of 128, so that a flood of other destinations cannot push an app's own proxy out of "Now" early. The ends
  of those proxies' connections, which time their ten minutes, are kept for at most 128 per app and 2,048 in all.
- **One call for the screens:** `Engine.nativeActivity`, a versioned binary snapshot (`core/net/src/snapshot.rs`,
  version 1), read by `activity/Snapshot.kt`, from a fixture the engine writes; the readings go the other way
  (`core/net/src/states.rs`, version 1), from a fixture the Kotlin side writes, read by the engine's test and
  fuzzed. Building and encoding the snapshot of 100 apps with 20 destinations each, over the hour, took 0.82 ms on
  the development machine (202 KB), without the organisation table; its at most 64 lookups add about 3 ms at the
  review's 53 µs each, with no lock held.
- **Tests.** In the engine, 75 tests: the placing of seconds, each reading's span, the cuts back in time and at a
  quiet end, the window, the bounds and each app's share at their edges, a busy app with the screen off, the clock
  set back, the asking, the counts by window, destinations and their organisations, the chain's switch, the
  snapshot's layout, the log's version 3, and an engine handing what it holds to the next, or failing to start with
  it; the readings' reader is fuzzed (`core/fuzz/fuzz_targets/states.rs`, with seeds): its first run found that it
  read a time the screen came on for a screen not on, which wrote back otherwise, and it refuses one. A model
  test (`core/net/src/engine/model.rs`, in `cargo test`) drives 240 random runs of two apps' flows and flows of no
  app, with counts, ends, readings told from a true timeline of states in tenths of a second, two quarter hours, and
  in one run in six a reading without usage access, and 100 more with clocks set back; it checks against the truth
  each byte's state, where each cut falls, each segment's last state, each flow's records end to end and in time
  order, and "Now"'s hour. In the network part's Kotlin side, 47: one for each rule of the tracker's core, what a
  reading knows and when it is made, the reading rules at their edges, its readings' layout, the snapshot's and the
  log's readers. Hand mutants in cargo-mutants' manner, rerun after fix round 2 on the code as it is: of 114 in the
  engine (this part's 80, the four the second review found surviving, and 30 on the fix rounds' code), all are killed
  but one, argued equivalent (the timeline forgets from the oldest or the newest second held, less 120 seconds: every
  held second lies past what was told, so both are its end). Of 48 in the Kotlin core (this part's, the reviews' and the
  fix rounds'), 43 are killed, one does not build, and four are equivalent: an event at the start of the overlap, or
  at a reading's end, taken once more into the events read, where the overlap's matching keeps one of each and the
  reading's end leaves it for the next; the overlap's start read once more, likewise; and the lock screen kept at a
  restart that clears every activity. (A resume read twice would undo the pause before it; the overlap's matching
  prevents it, and a test holds it.) Each fix of fix round 3, reverted
  alone, fails a test (18 reverts: 7 in the engine, 11 in the tracker's core); the hand mutants were not rerun in
  full for it. The emulator's network shard runs `scripts/verify-activity.sh` (decision 6, items 1 and 6) and checks
  item 5 in `verify-chain.sh`. On the Android 15 emulator, 2026-11-18, every count matched what the workload apps
  logged, to the byte: 75,000 bytes sent in the background, from a job, on a connection opened on screen and on a
  timer; the 3,046 before them in use; 8,000 from a foreground service with its notification; 24,000 from the app on
  screen in use; and without usage access, a flow's bytes in no state. After each fix round the same shard passed
  again on the Android 15 emulator, every count again to the byte (the second at `a094f50`; `b926b94` after it only
  drops a rule of the set back's carry that could no longer matter, held by the JVM tests). After fix round 3 it
  passed again, and two checks were added: the same foreground service, its app's notifications refused, put its
  8,000 bytes in the background and none with its notification; and of the usage events the run read, none came into
  Android's record later than a reading's 2 seconds (`activity-late 0`). The emulators of Android 10, 11 and 17 that
  decision 6 names ran it in part 3 (below); the A40 is still to run it.
- **Accepted limits.** An activity whose `ACTIVITY_STOPPED` never comes stays visible while the screen is on, as
  one whose process died while it was resumed with no pause before. A screen kept by the rule for a second
  instance whose process then dies with no screen resumed within 2 seconds, as in split screen, stays in use until
  the screen turns off. A stop of another instance later than 30 seconds after the resume, as with an idle timeout
  multiplied more than twice, ends the app's use after its grace. No emulator check holds
  the self-kill: the workload app would need a second process to send after its own died; the JVM tests hold the
  sequences. The network part's stop waits up to 2 seconds on its main thread for the tracker's last reading, so that the
  engine has it before its last flush: once, at stop, below Android's limits for a service. An event that comes
  into Android's record more than 2 seconds late does not move bytes already placed, and one more than 10 seconds
  late is not read at all. A second that holds a moment in use is in use whole. A quiet stretch of more than 120
  seconds after a change of state belongs, beyond its last 120 seconds, to the segment before. A reading the engine
  did not take, as in the moment the tunnel is set up again, leaves its span "not told" in the engine, while the
  tracker tells the next one afresh. A foreground service started before the oldest event Android keeps, on a phone
  not restarted since (Android prunes its record of events after some days), is never seen, and its app counts in
  the background while it runs: the record is all an app may read, and the lab run checks whether Android hands an
  app the day-rollover event of a running service (fix round 3, R3). The log's records wait in memory for their
  states, as above, and are lost if the process dies meanwhile.
- **What part 2 left open, and where each stands.**
  - [ADR 0047](0047-profile-for-phones-that-may-be-searched.md), decision 3: under the profile for phones that may
    be searched, this run's flows in memory are cleared also when the screen turns off, and the live counters'
    windows of 10 minutes and an hour, with destinations, need a call that clears them too (the second review of
    W5's second part, Kotlin, nit 11). Built in part 3: the clear call (below), which W9 wires to the profile's
    switch.
  - ADR 0047's clearing takes the window "since the screen came on" too, which keeps apps and destinations until
    the screen next comes on, not for an hour at most, and the window while the screen was off (fix round 2, the
    fresh review's m5). Built in part 3, in the clear call.
  - Decision 2 (a)'s summary "While the screen was off (2 h 10 min), N apps you were not using sent X" needs the
    bytes from the screen turning off to its coming on, by app and state, kept from that screen-on until the next
    screen-off: a window of its own, opened at `SCREEN_NON_INTERACTIVE` and closed at the next screen-on (fix round
    2, the fresh review's m6). Built in part 3 (below); W9's summary reads it.
  - "Now" needs the reason why bytes have no state by app, which the engine's last counter keeps for all apps
    together only (N1). Built in part 3: bytes in no state by why, for each app and window.
  - The feed left of the home screen on Google's launchers (decision 5), and whether Android hands an app its
    day-rollover event for a running foreground service, which would find one older than its record of events.
    Measured in part 3 on one launcher: on the Android 17 Google Play image with the Pixel Launcher the feed counts
    in use (decision 5; the spike's note). Other launchers, the A40's among them, and the day-rollover event are
    left for the lab run.
  - Left for the lab run, with W9, since it needs the phones, not the emulators: on the A40 (Android 11) and the
    A56, how late usage events come into Android's record (the dump's `activity-late`), which decides whether a
    second should wait for the overlap before it is placed (fix round 3, the fresh review's m1); and what the first
    reading costs below Android 15, which reads every kind of event back to the phone's start (R12).

**W5, part 3: "Now", each app's history, and the engine's last pieces (2026-11-19, decisions 2 (d), 3 and 5).**
What was chosen where this ADR left room, and why.

- **The window while the screen was off** (`engine/now.rs`, `Off`). The readings now carry when the screen last
  went off, from the `SCREEN_NON_INTERACTIVE` event or, where the events have not shown it yet, the broadcast
  (`states.rs`, version 2: for a screen whose state is known, and for one on never after it came on, which the
  reader refuses otherwise). The window opens there and closes at the next screen-on; a second counts in it when
  it began in that span, so that each second is in exactly one of the window and the next "since the screen
  came on", and a second placed after the screen came on still counts in it. Each app's bytes by state, and in
  no state by why, are kept from that screen-on until the screen next goes off, which opens a new window in its
  place; a reading that tells the same or an older moment changes nothing. Bounded as the other windows: at most
  512 apps, under 200 bytes each, the app with bytes the longest ago giving way. A clock set back past the
  window's end, or past the start of one still open, forgets it. It holds no destinations, as the summary needs
  none. "Now" shows it as one line above the rows once the screen came on again: how long it was off, how many
  apps sent more than `NowRows.SENT_FLOOR` in the background while it was, and how much; the floor is 0 until
  the lab run sets it with the summary's (decision 2 (a)). The user's tool is not counted in the line, since its
  bytes hold the chained apps' (fix round). The window begins no earlier than the engine began counting, so it
  never claims hours the engine did not see (fix round).
- **Why bytes have no state, by app.** Bytes by why, not the reasons seen: one window often holds two reasons
  (no events before the first unlock, then not told), and only bytes say how much each explains. Each app keeps,
  beside its minutes by state, minutes of bytes by why (no usage access, no events, told too late, no app, not
  told), only for the minutes that hold some, and the same since the screen came on and while it was off; at
  worst 5.3 KB more for an app, 2.7 MB for 512, and nothing for an app whose every byte has a state.
- **The clear call** (`Engine::clear_activity`), for ADR 0047's profile, which W9 wires to its switch at each
  screen-off; debug builds reach it through the dump (`activity-clear`). It forgets every app's bytes in every
  window, the destinations, the window while the screen was off and the organisations looked up, and keeps only
  the moment the screen came on, which names no app. Seconds before the clear that are placed later stay out of
  the view, so nothing earlier shows again, and a reading that tells the forgotten screen-off again does not
  open its window anew. **What it cannot clear:** the flows still open, which the engine needs to carry them
  (their seconds after the clear show again as they count); and the seconds and segments that wait for their
  states, and the records not yet written, which are the log's and go to it as its retention says (none under
  the profile). If W9 clears after the reading that opened a screen-off's window, that window is gone until the
  next screen-off: accepted, since the profile turns the summary off. **W9 must also clear at the screen-on**,
  before the view can open: a clear at the screen-off alone leaves the window while the screen was off, which
  opens after it and fills while the phone lies locked, to show its line to whoever is handed the phone at the
  next screen-on, and ADR 0047 promises that it shows nothing earlier (fix round). "Now" itself keeps no copy
  the clear cannot reach: it drops its snapshot, its trackers and an opened day of the history when it stops,
  and reads them again within a second of coming back (fix round).
- **Snapshot version 2** (`snapshot.rs`): the window's start and end in the head (0 for none, and for an end
  while the screen is still off), four windows of ten columns for each app (no state, the three states, not told
  yet, then the five whys). Both sides ship in one build, so the Kotlin reader refuses version 1; it also refuses
  whys that do not add up to the column of no state, and a window that ends before it began. The fixture, the
  readings' fuzz target and seeds follow; a snapshot has no reader in Rust, so the Kotlin reader is tested
  against every byte of the fixture changed and every length cut.
- **Trackers, from the pack the audit verifies.** Both: what both modules need of the data pack is in
  `android/shared` (`DataPack`, `DataPackStore`, `DataPackRules`, `PackReader`, rules unchanged), and the
  matching is the engine's library's (`core/net/src/trackers.rs`), handed the table's text. The Rust reader that
  checks a pack's signature is injected (`PackNative`): the audit's library in the audit's process, and the
  network part's own (`libdatapavan_network.so`) in its process, which reads packs with the same `core/engine`
  code (`datapack::read_signed`, `read_payload`), so the network part reads the current pack, imported or the
  APK's, with the same checks, not a copy shipped in `:network`; it reads the pack anew when "Now" opens and keeps
  no copy. The network part's library holds the pack reader and ed25519, as `datapavan-engine` does. The signatures
  are Python regular expressions that ETIP applies with `re.search`, so a signature marks a name it matches anywhere
  in; the table uses literal labels, `\.`, `\-`, `.`, `.*`, `[0-9]*`, `|`, and one alternative with a port and a
  path, which is matched by the destination's address and port, since the network part never sees a path (an accepted
  limit: it marks every flow to that address and port). Everything else is refused and counted: in the table of
  2026-10-29 that is one alternative of 631, `data.\altbeacon\.org`, whose `\a` Python reads as the bell character,
  so it never matched a name anyway. Names compare without regard to ASCII case (RFC 4343). A destination is marked
  when its name, its DNS name or its address matches; the history marks its segments the same way. A bar escaped as
  `\|` is part of a literal, as Python reads it, not a split between alternatives (fix round).
- **Tracker marks and the app's own company** (`activity/TrackerMarks.kt`, decision 2 (d) as the maintainer
  settled it on 2026-11-19). The engine tells, for each match, the tracker's id, name and website and the
  alternative that matched (`Engine.nativeTrackersOf`). A tracker's company is the entity of ADR 0020 whose own
  domain, the host of the Digital Asset Links file the owners' table reads its apps from
  (`owners/publisher-sources.tsv`), is the host of the tracker's website in the εxodus table or a domain above
  it: the one link between the two tables that is the company's own word, not a guess from a name. The app's
  company is its publisher by package and signing certificate (`owners/publishers.tsv`), as the audit finds
  it; where packages share a UID, those the table records must lead to one group, or the app has none. Both go up to their company group by `Owners.group` on
  the day the view opens, whole or majority control, as the audit's `OwnerNotes.group` decides it; `Owners`
  is in `android/shared` for it, rules unchanged. The three tables come from the same verified pack as the
  trackers, read in the same pass. Where every tracker a destination matches is of the app's own group, the
  destination says "Same company as the app" with the group's name, and no tracker; where two or more trackers
  of one company match by the same alternative, one mark names the company ("Trackers of Meta Platforms, Inc.
  in the εxodus list" for `\.facebook\.com`, which names seven); every other match is marked by its tracker's
  name. **An app whose publisher the table does not know is never told as the same company as
  anything**, and a tracker whose company it does not know is marked by its name: nothing is guessed, and the
  error left is a mark too many, never one missing. In the table of 2026-10-29, 14 of the 260 trackers with a
  network signature have a company this way (Meta 7, Google 6, Amazon 1); Google's DoubleClick, whose website
  is on a domain of its own, shares signatures with AdMob and keeps both names. `\.google\.com` (Google Ads)
  marks every host under google.com, as `re.search` does; for Google's own apps that is "same company".
  **Amended on 2027-01-02, by the maintainer («بله، عوض شود»):** a map or a sign-in with Google is no advertising, so
  such a host no longer reads "Tracker in the εxodus list: Google Ads". Two trackers of the list have signatures that
  match all that a company has under one domain (`TrackerMarks.TOO_BROAD`: `\.google\.com`; `login\.microsoftonline\.com`
  and `management\.azure\.com`, "Mobile Engagement", for analytics). The mark says: "An address of Google. The εxodus
  list counts every address under google.com as Google Ads." It is true of an advertising host there as of a map. Where
  the same name matches a signature of its own too, as `ads\.google\.com` does, that tracker alone is the mark. The host
  decides, since a signature matches anywhere in a name: `accounts.google.com.example` is a stranger's, and stays as the
  list has it; so do Google's country names, and a proxied flow of which the engine kept the tracker's id and no host.
  Nothing is hidden, and blocking goes by a table of its own (ADR 0053). What an app sends to such an address counts with
  the trackers whose kind the list leaves open, as what goes to Google did; so a sign-in with Microsoft is no longer
  analytics (ADR 0061), though the list states that kind. A day can still be marked as the first on which an app sent to
  a tracker of an open kind for a Google address alone, as before. Of the lists that other apps use, DuckDuckGo's,
  Disconnect's and X-Ray's, none calls all of google.com advertising (read on 2027-01-02); Disconnect names four hosts
  under it as advertising or analytics.
- **"Now"** (`NowActivity`, `ui/NowScreen.kt`, the rules in `activity/NowRows.kt`). Its windows are 10 minutes,
  an hour and since the screen came on. **The order** (the maintainer, 2026-11-19): an app's group is decided by
  the bytes it **sent**, above `NowRows.SENT_FLOOR`, one constant that the lab run of decision 4 sets with the
  summary's floor (a messenger's keep-alive is not news) and that is 0 until then. "In the background" when it
  sent above the floor while the user was not using it and no notification could show, whatever it did
  otherwise; else "with its notification"; else "in use"; then apps that sent above the floor only where their
  state is not known (no state, or not told yet); then, last, apps that sent nothing above the floor, by bytes
  received. Received bytes still show on each row but decide no group: sending is what this view is about, and
  an app that only received while the user was not using it (a push, a download it was asked for) sent nothing
  of the user's. Grouping by the state with the most bytes would hide a messenger that sent 2 MB in use and
  500 KB in the background under "in use", the one fact this view exists to show. Within a group, by bytes sent
  in the group's state, then received, then by name without regard to case and by UID, so the order is total.
  Rows keep their order while the view is open: apps that come are added at the end, and apps that leave the
  window keep their place until the user sorts again, changes the window or chooses all apps. The order, the
  window, the scroll and an opened history are kept across the history and a rotation (fix round). The
  snapshot is read once a second while "Now" is on screen (`repeatOnLifecycle(STARTED)`), not while the history
  is shown and not at all otherwise; names, the trackers, the owners and the log, its lock included, are read on
  a thread of the view's own. An app is named from its UID: the label first in the alphabet of the packages that
  share it, every package listed under it; a UID of an app (10000 and above) that no package holds now is "an
  app since removed", one below it "Android system", and flows Android named no app for are one row of their
  own. Each row says the app's state now, its
  bytes sent and received in each state, its bytes in no state with why, and its destinations with bytes in the
  window, most first, five and then all on request: the name the connection sent or the DNS answer's or the
  network's owner, with where it came from, the DNS name beside it where it differs (ADR 0044, decision 4), the
  organisation, and the tracker's or the company's mark. A chained app whose destinations are not logged says
  only that its traffic went through the user's tool; the tool's row says it carries the chained apps' traffic,
  and shows its own servers only while "Log where these apps connect" is on (decision 3). Without usage access
  the view says so and offers the grant by the audit's route (`openUsageAccess`, in `android/shared`); before
  the first unlock it says states come after it. "What this view cannot see" closes the view, every bullet of
  decision 5, in plain words.
- **Each app's history** (`ui/HistoryScreen.kt`, `activity/History.kt`): a tap on an app's row opens its timeline
  from the log, a day at a time, today first, read on the view's thread: each segment's time, both names, bytes,
  state and why it has none, newest first, at the phone's own 12- or 24-hour time; the names the app looked up
  through the network part, as a count. A segment of a chained app or of the tool whose destination was not logged
  says so and why, not "0.0.0.0" (fix round). Its way back says "Back to Now". The log's
  states are said as the network screen says them: no key yet, open only while the phone is unlocked, open at any
  time on a phone with no screen lock or that refused the key, and a day that cannot be opened now. With
  retention "none" it says Datapavan keeps no record and how to keep one. Records older than the first install of
  the packages now holding the UID are an app's since removed: counted apart, never shown as this app's.
- **Ways in:** a button on the network screen; in Advanced, the audit's page of an app (`AppDetail`'s network
  section), which opens "Now" for that app by a non-exported intent carrying only its package name, by class
  name as `NetworkEntry` opens the network screen. W9's summary and tile take the same entry: `NowActivity`
  (`org.visadahyu.datapavan.network.NowActivity`), with the extra `package` or none. Every screen is protected as
  `MainActivity` is, the debug builds' screenshot switch included. **Advanced's own lock (ADR 0040) is built in W9's
  part 1**: "Now" and the history go behind it, as decision 3's table says, every way in alike, and under ADR 0047's
  profile "Now" opens only once the clear of this screen-on has run (`lock/LockGate.kt`).
- **Strings** of `:network`, and one of `:app` (the audit's button), held to the plain-language gate
  (`scripts/check.sh`) and to ADR 0025's words; destinations, package names and sizes are isolated as
  left-to-right or first-strong tokens (`ui/Bidi.kt`, in `android/shared`). They are written in English in
  `strings_untranslated.xml` first, since two gates need translations: `scripts/check-translations.py` (the data
  gate) and lint's `MissingTranslation` (the Android gate). The separate file keeps both green without a machine
  translation: the first reads `strings.xml` alone, and the second is lifted for that file alone. The seven
  languages come by ADR 0030's process after the review, and the strings then move into `strings.xml` (below,
  "The translations"); a release needs no such file left (RELEASE.md, step 2), and `scripts/prepare-signing.sh`
  refuses an edition while a module it carries has one with entries. No build gate holds it: lint lets the file pass
  on purpose, and CI builds the release before the translations land, so a gate in the build would fail CI until then
  (fix round).
- **The debug dump** prints the window while the screen was off (`activity-off`), the fourth window `off=` and
  the five whys after each window's columns; nothing new reaches logcat, and no destination ever does.
- **Accepted limits of part 3.** The alternative with a port and a path marks every flow to its address and
  port. A tracker is marked from the names a flow shows, so an app that sends a decoy name and resolves its
  addresses elsewhere is not (ADR 0044, decision 4's limit). A screen that went off twice with its screen-on
  between them unseen, both within one reading, keeps only the later window; the bytes of the earlier are in the
  other windows still. Rows that leave the window keep their place, with no bytes, until the user sorts again.
  "Now" names a UID by the packages holding it now: within the hour it shows, an app removed and another
  installed under its UID would show under the new one's name (UIDs are not reused so soon on AOSP); the history
  splits records by the first install time. A day of the history is read whole, as the log keeps it.
- **Tests of part 3.** In the engine, 12 new tests (`core/net`'s unit tests are 383): the window while the screen
  was off at its edges, across one reading, bounded and with the clock set back; the bytes in no state by why in
  each window; the clear call and what it keeps out; every alternative of the table against a name it should and
  one it should not match, the subset's rules and what lies outside it. The model test checks the why of
  every byte against its true timeline too. The readings' fuzz target asserts the screen-off time's rules, with
  two new seeds (a minute, 29 million runs, clean); a new differential target (`network_signatures`, two seeds)
  compares the matcher with a plain backtracking search of the same subset (seven minutes, 320,000 runs, clean;
  slow for a fuzz target, since its seed holds a part of the real table). In the network
  part's Kotlin side, 12 new tests: the order of rows and their keeping, the whys, a destination's names, the history's
  day and days, the names of a UID, the snapshot's version 2 and its refusals, the readings' screen-off time and
  its move at a clock set back. Hand mutants in cargo-mutants' manner on this part's code: of 50 in the engine's
  counters, readings and snapshot, eight lived until tests of the window's edges and of the whys' forgetting were
  added, and all are killed; of 28 in the matcher, 23 are killed, two are equivalent (the longest literal run looked
  for first only spares work, and which of two runs of one length is looked for does not matter), and three
  found checks that changed nothing, which were dropped; of 39 in the Kotlin code, one lived until a test of the tie
  on bytes received was added, and all are killed.
- **Emulator runs of part 3** (2026-11-19, `scripts/verify-activity.sh` as part 3 left it, each on its own
  emulator). On Android 15 (`dp-api35-ci`), 17 (`dp-api37-16k`, Google Play, 16 KB pages), 11 (`dp-api30`) and
  10 (`dp-api29`, an AVD made for this from the installed Google APIs image of Android 10, nothing downloaded;
  Android 10's `dumpsys connectivity` names no VPN's owner, so the check takes a VPN connected and the network
  part's own account that its tunnel runs there, where the other emulator scripts still need Android 11):
  the dump and "Now" read from the screen named the app in the background with the 75,000 bytes it sent there,
  the 3,046 before them in use, the app on screen in use with its 24,000, the service with its notification with
  its 8,000, every count to the byte, and on Android 15 and 17 the service in the background once its app's
  notifications were refused; the window while the screen was off (the screen turned off over adb) held the 40,000 bytes
  the app sent meanwhile (52 to 55 s), in the background, none in use, and "Now" said so in its line; the app's history held
  the run's segments of its connection, in use and in the background, with the destination; the audit's page of
  the app opened "Now" for that app; without usage access, the shell's row had no state and said why; no
  notification of Advanced named an app or a destination of the run; the table of trackers read from the data
  pack in the network part's process held 630 alternatives of 260 trackers, one refused, and named a test's name's two
  trackers; and no usage event came into Android's record later than a reading's 2 seconds (`activity-late 0`).
  On the Android 17 image the feed left of the home screen was checked too (decision 5). The network shard passed
  whole on the Android 15 emulator (`scripts/emulator-shards.sh --alone watch`, as run): the smoke test, the
  engine, the chain, whose "Now" read from the screen showed the picked app as sent through the tool and no place
  it reached while "Log where these apps connect" was off (item 5), the live view's counters as above, the log,
  and Advanced's release build, whose process used 26 MB with the network screen open and 29 MB with the service
  alone, within the budget of 48 (its library holds the pack reader too). `scripts/screenshots.sh --now` took "Now",
  its row of adb's shell and that row's history through the accessibility check (labels, 48 dp targets) in
  English, both pseudo-locales and dark mode, with the destination and the package name isolated as
  left-to-right tokens in the right-to-left pseudo-locale; the eight languages follow the translations (decision
  6, item 9). Not run in this part: the A40, and the lab run of decision 4.

**W5, part 3, fix round (2026-11-19, after review c1 of the engine and of the screens, and the maintainer's two
decisions and two approvals of that day).** Each fix has a test or a check that fails when it is reverted.

- **The engine.** After a clear, a clock set back does not blank "Now" and the window while the screen was off:
  a set back brings the clear's moments down to the new clock (finding 1, major). A window a set back forgot
  stays forgotten when the tracker tells its moments again (2); a minute's whys leave with the minute, so they never
  exceed its column of no state after a set back, which would make the reader refuse the whole snapshot (3);
  an escaped bar does not split a signature, and the fuzz target's oracle splits the same way (4, nit 3); the
  window begins no earlier than counting (6); the readings refuse an off time for a screen on since a moment not
  known (nit 6); the pack reader both bridges share has a test (nit 2); `clear_activity` says that it must not
  run between a snapshot and its organisations' lookup (nit 5). The network part's process reads the data pack
  without ever deleting a file, which is the audit's process's to do (5). The model test turns the screen off and
  on at random, clears, and runs past the hour in one run in ten of the set-back variant, and checks that the
  window while the screen was off holds every byte after a clear, and the whys in every window (8). Finding 7
  is written above and in ADR 0047: W9 clears at the screen-on too.
- **The screens.** `scripts/now-screen.py` does not end a row at a destination with a dot in its name, so item
  5's check reads the chained app's places; its `--self-test`, in the data gate, holds it on a dump with such a
  destination (M1). It finds a row by its whole package name, since a part of one, `…workload`, matched the row
  of `…workload.b` in the one-app check. "Now" keeps its window, order, scroll and an opened history
  across the history and a rotation, checked by a JVM test and on the emulator (M2). A chained app's or the
  tool's segment with no logged destination says so, not "0.0.0.0" (M3). The screenshot setting acts on the
  window on screen once "Now" closed (m1); the line of the window while the screen was off leaves out the tool
  (m2); "What this view cannot see" holds every part of decision 5, in plain words (m3); the feed's line
  is scoped and its measurement kept (m4, the spike's note); tests fail on the rules they hold (m5); the
  one-app view is checked to show no other app, and the off line to equal the dump's apps and bytes (m6);
  RELEASE.md's references follow its step on strings, and the signing script holds it (m7); DESIGN.md has the
  paragraph once (m8); "Now" drops its copies when it stops (m9). Nits: the unused `outOfOrder` is gone (1);
  "Show all apps" sorts anew (2); the snapshot is not read while the history shows (3); the texts say why
  destinations are not shown exactly (4) and "Back to Now" (5); times follow the phone's 24-hour setting (6);
  a UID below 10000 is "Android system" (7); the snapshot reader refuses a UID listed twice (10); the log's lock
  is asked off the main thread (11); the screenshot run keeps the log a week, so the history's entries and
  days' buttons pass the accessibility check, and item 6 checks that usage access is offered (13).
- **Built after the maintainer's approval:** the tracker marks of the app's own company and the one mark for a
  broad signature (decision 2 (d), above), and the tool's servers behind "Log where these apps connect" (decision
  3). The engine says when it leaves the tool's servers out, in a third bit of each app's flags in the snapshot
  (version 2: a reader may ignore the bit, and both sides ship in one build), so that the row says
  why from the engine's word, never from an empty list, which a full table of destinations could also leave.
  The chain's emulator check also asks that the tool's row name none of its servers while the switch is off,
  and say why.
- **Accepted limits and what is left.** Flows of no app near a screen change are left out of the model test's
  check of the window while the screen was off: their seconds are placed when they pass, with no reading to
  wait for, so they may land on either side of a screen-off told later; a few seconds of the "no app" row, and
  never an app's. The item-4 check has no positive control while Advanced posts no notification; W9's summary
  is the first, and the check then reads a real one (nit 8). One app's whys that do not add up still blank the
  view with no word (nit 10): the engine's promise, now held by the model test in every window, is what keeps
  it from happening, and a broken promise should not be drawn half. The flags of decision 4 beside the app wait
  for the lab run that defines them, and the Data use tab as a way into "Now" for W9 (nit 12). The company of a
  tracker is known only where the owners' table holds the company's own domain: 14 of 260 trackers today.
- **Runs of the fix round** (2026-11-19, each emulator alone). The gates passed: `scripts/check.sh` rust (the
  engine's unit tests are 390), android, data (with the screen reader's self-test) and lab. The network shard
  passed whole on Android 15 (`dp-api35-ci`): the chain, whose "Now" read from the screen showed the picked app
  through the tool and the tool's own row as the tool's, saying why its servers are not shown, with neither
  the run's names nor addresses in any text; the live view's counters with the new checks; the log; and the
  release build, at 25 MB with the screen open and 28 MB with the service alone. `verify-activity.sh` passed on
  Android 11 (`dp-api30`) and 17 (`dp-api37-16k`) too: on all three, "The last hour" stayed chosen across an
  app's history and a rotation over it, the network screen allowed screenshots on its own window after "Now"
  closed, the off line equalled the dump's apps and bytes, the one-app view showed no other workload app, and
  "Now" offered usage access without it. The first run of the network shard in the round failed there, on the reader's
  match by a part of a package name, fixed and run again. `scripts/screenshots.sh --now` passed the
  accessibility check in English, both pseudo-locales and dark mode, with the shell's history showing its
  record and the days' buttons. Not run on the A40; its panel left of the home screen was then read by hand (decision 5).
- **The translations (2026-11-19, after part 3's merge, on `w5-strings`).** The 85 strings of `:network` and the one
  of `:app` moved into `strings.xml`, and that part's untranslated files were removed. ADR 0030's process, once: an Opus
  translator per language; Sonnet and Haiku each alone on three chunks of about 30 strings per language (42
  reviews); an Opus settler per language, who accepted or rejected each finding against the English and the code
  (records in the maintainer's notes). One English string was corrected on a reviewer's finding:
  `cannot_see_notification` now says "From Android 12" for a service shorter than 10 seconds, as decision 5 does.
  "Now" stays the screen's name in Latin letters in every language, as the app's strings already called it. The
  German names of a notification channel and the private space are Android's own, read from the Android 15
  emulator's Settings app ("Benachrichtigungskategorie", "Vertrauliches Profil"). `scripts/screenshots.sh --now`
  runs in every UI language, both pseudo-locales, and dark mode in English and Persian, and passed the
  accessibility check in all of them (decision 6, item 9). Left as they are: the English of "What this view cannot
  see" does not say that the summary leaves the tool out (the summary comes with W9), nor that a work profile, a
  private space and another user have VPNs of their own.
