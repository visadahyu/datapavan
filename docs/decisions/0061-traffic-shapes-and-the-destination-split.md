# 0061. Traffic shapes and the split by kind of destination

- Status: Accepted (by the maintainer on 2026-12-15, «Yes, accept all», after their audit and the two choices of the same day)
- The release's number: what this record calls 0.2.2 is **0.3.0** since 2026-12-23 (the maintainer); 0.2.2 is now a small
  update that comes first and holds none of this ([DESIGN §13.3](../DESIGN.md#133-v030-behaviour)). The text below keeps the
  number of its day.
- Date: 2026-12-15
- Decided by: the maintainer, 2026-12-13, on 0.2.2's plan (DESIGN §13.3): every recommendation taken, among them a
  handful of numbers per app for comparisons with its own past, with no time of day and no destination (the plan's
  decision 5); the counting for proxy-like behaviour built now and its flag shipped only when its two runs are in
  (decision 7); fingerprints of TLS hellos internal only, by a hash of the project's own (decision 8); the two frontier
  questions routed to the research lane, with no partner (decision 14). This record was drafted with AI help.
- Builds on: ADRs [0020](0020-same-company-trackers.md), [0036](0036-ip-to-organisation-dataset.md),
  [0044](0044-udp-mapping-and-budgets.md), [0052](0052-apps-built-in-proxies.md) and
  [0060](0060-sensor-log-and-the-usb-grant.md) (the sensor log; no line of this record joins it to an app's bytes,
  decision 3a).
- Amends (each change in the section "Amends", made in the amended texts on its acceptance, 2026-12-15): ADR
  [0046](0046-live-activity.md), decisions 2 (d), 3 and 4 (its two flags and its minimal baseline), which this record
  extends; ADR [0047](0047-profile-for-phones-that-may-be-searched.md), decision 3's baseline row and decision 11's
  test; DESIGN §8.1; [PRIVACY.md](../../PRIVACY.md); [VPN.md](../VPN.md), "Behaviour analysis".
- Amended by the maintainer on 2026-12-23: the four flags made exact, and what is marked apart from what the page states; an
  upload that is "kept up" in place of a steady rhythm; and no sentence that joins the microphone to what an app sent
  (decisions 1, 3, 3a, 4, 7 and 8; «بله، هر پنج», "yes, all five", to the coordinator's five proposals after one audit; the
  section "Amended by the maintainer on 2026-12-23"). It stands on ADR 0060's amendment of the same day.
- Its sentences were settled on 2026-12-27, after all of 0.3.0's texts on it were read whole beside the code: five had said less or
  more than the code does (the amounts, the days learned, what a shorter log lacks, the app's own bound), and what is not marked
  stands under a heading of its own. No rule and no amount changed (decisions 3 and 4).

## Context

ROADMAP's v0.2 asks that "what each app sends is compared with its own past on the device", that "a steady upload is
stated by its rhythm and size ... never by what it may carry", and that "because a learned baseline only detects
change, uploads are also split by destination (content, analytics, advertising)". DESIGN §13.3 places this in 0.2.2's
milestone BH6, after ADR 0046's lab run and flags (BH5), and asks for this record before BH2.

What exists:
- **The engine counts each flow's bytes each way as they pass,** in one-second marks per flow, placed in the app's
  state (in use, with its notification, in the background), and keeps per app the minutes of the last hour by state
  ([ADR 0046](0046-live-activity.md), "How it is built", W5's parts 2 and 3). A count costs 12.5 to 13.2 ns on the
  development machine, and a count that notes a second's mark 106 to 116 ns (the same section).
- **Each destination is marked** from the εxodus network signatures of the data pack, or told as the same company as
  the app by ADR 0020's tables, as ADR 0046 decision 2 (d) settled it. The εxodus table gives each tracker its kinds.
  Only the 260 of its 432 trackers that have a network signature can mark a destination; of those, 120 are marked
  Analytics, 58 Advertisement, 33 Location, 27 Profiling, 13 Identification and 3 Crash reporting, and 86 have no kind
  (`data/exodus/trackers.tsv`, counted on 2026-12-15; a tracker may have several).
- **ADR 0046's two flags compare an app only with itself:** its first send in the background in the days kept, and a
  day above its own most. Their history is the log kept seven days or more, or a minimal baseline the user turns on,
  one number per app: its most sent in the background in a day.
- **ADR 0025's words** bar anything that implies intent or content (decision 4), and keep the share of sent to
  received bytes to the guided check, where the user declared that the activity only receives (decision 2).

What the field and research say. Voice codecs send small packets at a fixed rhythm (Opus, RFC 6716, codes frames of 2.5 to 60 ms
at 6 to 510 kbit/s; with 20 ms frames, a common choice, that is about 50 packets a second; how each app packs and sends
them is not verified). Deviation detection against an app's own network behaviour was shown in a lab (Shabtai et al.,
"Mobile malware detection through analysis of deviations in application network behavior", Computers & Security 43,
2014; abstract read); on-device monitoring through a VPN exists in research (AntMonitor, Shuba et al.; ReCon, Ren et
al., MobiSys 2016; named by 0.2.2's audit, not read here). No study read measures how often such a statement is wrong on
ordinary users' phones over weeks. Panoptispy (Pan et al., PoPETs 2018, 17,260 apps; abstract read 2026-12-13) found
no app secretly sending microphone audio: the base rate is low, which is ADR 0025's reason for facts, never alerts.

## Decision

### 1. What the engine counts, in memory

Per app and state, beside ADR 0046's bytes, for each second: the **packets** each way, and the packets sent that are
**small** (a payload at or under decision 3's `SMALL`, first 700 bytes; 300 until the amendment of 2026-12-23). And per
app, state and minute, the bytes sent to each **kind of destination** (decision 2), for the windows "Now" shows (the
minutes of the last hour, as ADR 0046 keeps bytes by state), and the same since the screen came on. Nothing new is
written to the log (as built, one thing is: the sums of the days that are over, ADR 0037, decision 1): the log's records already carry each flow's destination, from which the split is read again
(decision 2), and the statements of decision 3 are live only.

**Bounds** (each held by a test at its edge): the per-second counts for the last 60 seconds of each app, for decision
3's statement, at most 512 apps as ADR 0046's windows, under 1 KB an app (under 0.5 MB in all). The bytes by kind are
kept sparsely, one entry for each minute, state and kind that holds bytes, 8 bytes each (the minute, state and kind in
4, the bytes in 4); held densely, 60 minutes, three states and ten kinds would be 14.4 KB an app at 8 bytes a count,
about 7.4 MB for 512 apps, a fifth of the memory gate, so the entries have a bound of their own: at most 65,536 in all
(512 KB), each app at most a quarter of them, as ADR 0046 shares its other bounds. Past its share an app gives up its
oldest minutes; past the bound of all, the app with bytes the longest ago does. The window since the screen came on
keeps each app's ten kinds by its three states, 240 bytes an app (123 KB for 512). Worst case for this record: under 1.2
MB, held by a test at the bounds. The window while the screen was off keeps no kinds: the summary needs none.

**Budgets.** The network part stays within its memory gate, 36 MB of footprint at `open` and `alone`, and its baseline
([docs/network-memory.md](../network-memory.md), `scripts/verify-network-release.sh`), with the counters on, on the
emulator and on the A40. Its CPU stays within W2's bar (DESIGN §13.2: the engine's CPU time for the spike's download on
the A40 at or below the spike's system engine), measured on the A40 with the counters off and on; a count's cost on the
development machine's bench is measured and written in the build's notes, as ADR 0046's was. The battery is BH11's
paired run, the new work's cost below a tenth of the network part's own share.

### 2. The split by kind of destination

Every byte an app sends is counted under the kinds of its destination, ten in all, from the marks ADR 0046 already
makes:
- **the εxodus kinds** of the tracker its destination matches (Analytics, Advertisement, Profiling, Identification,
  Location, Crash reporting), and "a tracker of no stated kind" for the 86 with none; a tracker with several kinds
  counts its bytes under each, so the kinds' bytes may add up to more than the total, and the view says so;
- **the same company group as the app,** where ADR 0046 decision 2 (d) tells the destination so (ADR 0020: the group can
  combine this data with what its other apps collect; never a discount);
- **no name seen:** a flow whose name Datapavan could not read (no DNS answer of its own, no server name, or ECH's
  public name alone), named by its organisation only (ADR 0036), which the split cannot place;
- **everything else:** destinations not on the tracker list. ROADMAP and VPN.md call this kind "content"; on screen it
  is "other destinations, not on the tracker list", since a destination off the list may still collect data.

**Shown** on the app's page and in "Now", per state, absolute bytes first: "Sent in the background: 2.1 MB, of which
1.4 MB to analytics trackers, 0.3 MB to the same company group, 0.4 MB to other destinations." In the history it is read
from the log's records of the days kept. It needs no history and no baseline, so it also covers a leak present from an
app's first day, which a baseline learns as its usual. It fails where an app sends everything to one endpoint of its own,
and weakens where names are hidden (ECH, an app's own DNS), and the view says both.

### 3. An upload that is kept up: stated by its rate and size only

(Amended 2026-12-23. The text of 2026-12-15 stated a "steady upload", packets at an even rhythm and mostly of at most
300 bytes. That would miss these senders, each known in its own way:
- one that nearly stops while nobody speaks: Signal, Element Call and apps on LiveKit's defaults [public code, read by
  two readers];
- one with packets over 300 bytes: Telegram's group calls on Android, a packet each 60 ms of up to 338 bytes, would be
  stated in only 24 to 37 % of windows of 30 seconds [public code by two readers, and arithmetic for ordinary talk];
- one that sends few, under the least rate of ten a second with which the research lane first tried that text: on the
  Galaxy A56 the quiet side of a WhatsApp call sent 5.0 to 6.6 packets a second, of about 45 bytes [measured by the
  project: [BH2's spike](../spikes/2026-12-bh2-sensor-log.md), the real calls of 2026-12-21].

And it would state the acknowledgements of a long download over QUIC [public code].)

**Kept up** means that over `WINDOW` an app sends at least `RATE` packets a second on average; at least `FILLED_PACKETS`
packets in `FILLED_SHARE` of the seconds; three in four of them of at most `SMALL` bytes; at least `MEAN` bytes each on
average; and at most `MOST_BITS`. Only packets with a payload count, over TCP too, and not lookups to the tunnel's own
DNS address. Windows that touch are one statement.

**The constants are open** until real calls are measured. BH6 begins with 30 seconds, 5, 2, 8 in 10, 700 bytes, 50 bytes
and 128 kbit/s, which rest on public code and arithmetic for ordinary talk, with no packet of a real call seen. They
would miss the quiet sides measured on the A56: WhatsApp's by its size (about 45 bytes), IMO's by its size and its rate
(about 30 bytes, 4.8 a second). The word **"evenly"** is added only where the spread of the packets per second is under
`SPREAD` as well, open too.

**Words:** "It kept sending for 6 min, mostly in small packets: about 8 a second, 24 kbit/s." With the spread's test,
"It kept sending evenly for 6 min, ...". Where the app's state changed meanwhile it stays one statement and says so:
"for 6 min, 4 of them while its notification could show". **Never a word for what it may carry:** no "voice", "audio",
"call", "video" or "like", in any language (ADR 0025, decision 4). Below it stands one line of limits: "This tells how
the app sent, not what. Calls send this way too, and so do some live connections." (changed on 2026-12-23 after the
acceptance; that day's section says why). **The word "calls" stands on that line alone, by the maintainer's exception of
2026-12-23,** since the likely cause helps a frightened reader. The check with about five people before the release (ADR
0060) shows it under a messenger and under an app that makes no calls; if it is read there as "it sent my voice", the
line becomes "Some live connections send this way too."

**What else it states,** by public code read by two readers and by arithmetic: it speaks of packets and never of speech,
so a call that is muted or in which nobody speaks is stated too; and, with no microphone behind them, a remote desktop
while the far screen moves, watching over WebRTC in a good picture, and a phone used as a pointer by its motion. Games
as a kind cannot be told. In the background neither reader found a harmless sender that it states: none found, which is
not none.

**Where:** always on the app's page; in "Now", on the app's row, when any of it was sent in the background or while the
app's notification could show. No colour, no mark, and no order by it. On a circumvention tool's page it adds "These numbers
include what other apps sent through this tool." The cost, accepted: an ordinary call through an app shows in "Now" once the user
moves to another app, and perhaps while the phone is held to the ear, which is not measured.

It shows while it lasts and for the window "Now" shows. It is never logged in 0.3.0 (called 0.2.2 above): a user who
looks back finds the bytes and the sensor session, not the rate. It never feeds the summary, the widget or the flag
notice: ADR 0025's list of what shows outside the app does not change here. Which uploads are stated, and which are
missed, is measured on the project's own lab apps only; how often it is wrong on real phones is not known until the
research lane measures it, and the release notes say so.

**The share of sent to received bytes** stays where ADR 0025 decision 2 put it, in the guided check: a passive view
cannot know that the user only received.

### 3a. No sentence joins the microphone to what an app sent

(Amended 2026-12-23. The text of 2026-12-15 let decision 3's statement end with "while the microphone was in use".)

"Now" shows the microphone's sessions with their candidates (ADR 0060) and each app's bytes, each in its own place. No
line of an app says that it sent while the microphone was in use, by bytes or by rate, and no session's row holds bytes.
Almost any app would carry such a line at some time: in the research lane's model, no measurement, some app that did not
send the sound sent something in 93 % of sessions of five minutes. And a recorder that keeps the sound and sends it
later would read as clean.

**The view says so.** On the microphone's page: "Datapavan cannot tell whether sound was sent. It sees how much an app
sends, never what, and a recording can be sent later." And each candidate of a session opens that app's own page and
history, as a tap on an app does: a path, the same for every candidate, not a statement. Nothing of this record tells
when a phone's call was (ADR 0060, decision 3).

### 4. Against the app's own past: a handful of numbers

(Rewritten by the amendment of 2026-12-23.) ADR 0046's two flags, an app's
first send in the background and a day above its own most, gain one more comparison, by kind of destination: a first
send to a kind, and a day above its own most to a kind.

All count **bytes sent in the background only**, as ADR 0046's flags do: what the user sent while using an app is the
user's own, and keeping only background bytes keeps a search from learning the user's own posting by kind. All are
**flags of ADR 0046 decision 4**: beside the app they concern, and counted, with nothing named, in the opt-in flag
notice, which ADR 0025 decision 1 already allows ("a count of new flags"); no new surface outside the app. (The rule that follows was taken back on
2026-12-27: "As built in 0.3.0", below.) **The notice
counts them only once their rate was measured on a phone in daily use** (the research lane's study of weeks); until then
it counts the sensor log's events alone, and its switch says "It does not count changes in what apps send yet."

**What the page states, and what is marked, are two things.** An app's page always gives, at any size and with no mark,
what it sent in the background today, its most on another day, and "first seen today", in all and for each kind. A
**mark** (the flag) needs the amounts below, and the view says them: "Datapavan marks a day with 10 KB or more to a
kind of tracker, when none of the days kept before had that much. It marks a first send of 100 KB or more, in all or to
other destinations, trackers of the app's own company included. And it marks a day of more than twice the most before
and at least 1 MB above it. Smaller changes are in the numbers, with no mark. So an app that began with a small day can
go up by about 1 MB a day, and so can one already marked for a tracker. An app that stays just under these amounts has
no mark." The page gives the app's own bound: "Today is marked when all that the app sends in the background comes to
more than 44 MB. Each kind of destination has an amount of its own." And it says that a mark does not mean that the app
did something wrong, and that a missing one says nothing about it. What is not marked stands below, under a heading of
its own.

**The rules,** for all four:
- **A day that counts** is one on which the network part ran six hours or more with usage access, since without it no
  app has a state. The flags keep their own count of such days: with the log, how many whole hours of
  each day could tell the apps' states, gone with that day (ADR 0037, as built); with the baseline, a number for the phone. A comparison needs **seven besides today;** until then
  the view says how many there are ("Datapavan marks a day only after 7 days that count. It has 3 from before this day."). Bytes seen on other days
  still count towards a most.
- **An app is held back** for seven days that count after it was installed (Android's own install date, read and not
  kept; the baseline takes seven calendar days) and after the user took it back into the tunnel. Its kinds are held so
  after its destinations begin to be kept: it left the tool or a WireGuard tunnel, or the user turned on "Log where apps
  connect through your tool, WireGuard or a proxy". The day of such a change is kept with that setting, only while flags
  run, and dropped after the hold; never under the profile.
- **A first send, to the seven tracker kinds:** today reaches `FIRST_TRACKER`, and no other day kept did (repaired on
  2026-12-23, after the acceptance; that day's section says why). Smaller days before it take nothing away. The most that
  is kept says it, so nothing new is kept.
- **A first send, for the rest and in all:** nothing there on the other days kept, and today at least `FIRST_LEAST`. A
  smaller day has no mark and still counts as "sent before": the floor silences a mark and never makes one.
- **A day above its own most:** more than `MARGIN` times the most of the other days **and** at least `ABOVE_LEAST` above it.
- **"Other destinations" and "no name seen" are compared as one kind,** "not on the tracker list, or no name seen",
  since a name goes missing when an app or the user changes the resolver, with no more sent. The split of decision 2
  still shows them apart. So nine kinds and the total are compared: ten numbers.
- **One app and one day are one event,** whatever it raises. A tracker of several kinds is one line that names them, and
  the joined kind's day above its most is left out where the day's total is marked.
- **A new tracker list** starts the learning anew for each kind whose network signatures or company tables it changes,
  and for the joined kind: the baseline drops those numbers for every app. The log needs nothing: its kinds are read
  again, past and today alike.
- **Destinations the user's switch leaves out** have no kind: "X through your tool; where it went is not kept". They are
  in no comparison by kind.

`FIRST_TRACKER`, `FIRST_LEAST`, `MARGIN` and `ABOVE_LEAST` start at **10 KB, 100 KB, 2 and 1 MB. These are choices, not
measurements,** and are open until weeks on a phone in daily use were counted. The rules are pure functions with these
constants by name, shared with the research lane's instrument; a release writes no line about a flag.

**The history** is the log where it is kept for 30 days: a log of seven days holds six besides today, so that choice
serves no flag, and the screen that offers it says so. Or it is **the minimal baseline, by the user's choice and off by
default.** Where the user has both, the log speaks, and the baseline while the log has too few days.

**The baseline** holds for each app the most it sent in the background in one day, in all and to each of the nine kinds,
for each of **two stretches of 30 days that count,** this one and the one before; the older goes when a stretch ends. So
"the most since [date]" stays true, and one very large day, as after a phone's restore, is forgotten after 30 to 60 such
days. It also holds **today's totals so far,** so that a stop of the tunnel in the middle of a day does not make two
days of it; they join the stretch when the day is over. That is at most ten numbers an app for each stretch, ten for what it
sent today and ten for what it may have sent today besides ("As built in 0.3.0"), and for the phone the dates of the stretches and of today and the number of days learned, in all and by kind.
**No time of day, no destination, no day-by-day series.** "Start again" deletes all of it. It is sealed, kept, wiped and
deleted as ADR 0046 decision 4 says, and never kept under the profile. A death of the process loses what was not yet
written, so a most can be too low and a later mark one too many. A search of a phone with it learns, for each app, what
it sent in the background today and the size of its largest day in each of two stretches, in all and to each kind of
destination: which kinds each app reached, and no routine.

**Words.** Each flag names the state it counts, since an app also sends while its notification could show and while it
is used, and "nothing" or "at most" said without it would be false. "In the background" is explained once: "you were not
using the app, and it had no running service whose notification could show".

| | With the log | With the baseline |
|---|---|---|
| First send | "Sent in the background today: 240 KB. On the other days kept, 22 of them long enough to compare, Datapavan saw it send nothing in the background." | "Sent in the background today: 240 KB. From 3 November until yesterday, Datapavan saw it send nothing in the background." |
| First send to a kind | "Sent to analytics trackers in the background today: 240 KB. On the other days kept, 22 of them long enough to compare, Datapavan saw it send nothing there in the background." | the same, "From 3 November until yesterday" |
| To a tracker kind, where smaller days came before | "Sent to analytics trackers in the background today: 900 KB. On the other days kept, 22 of them long enough to compare, at most 9 KB in a day." | "Sent to analytics trackers in the background today: 900 KB. From 3 November until yesterday, at most 9 KB in a day." |
| Above its most, in all or to a kind | "Sent in the background today: 8 MB. On the other days kept, 22 of them long enough to compare, at most 3 MB in a day." | "Sent in the background today: 8 MB. From 3 November until yesterday, at most 3 MB in a day." |
| Always beside it | where there were any, "While its notification could show, it sent up to 500 MB in a day." and "While you used it, up to 3 MB in a day."; for a kind, the same of that kind | "What it sends while you use it, or while its notification could show, is not in this comparison." |
| Where Android's last update of the app is at most seven days old | "The app was updated on 21 December.", a date and never "because" | the same |

Never "unusual", "normal", "expected" or "more than usual"; absolute numbers first; nothing names what an upload carried.

### 5. Proxy-like behaviour and TLS hellos

- **Proxy-like behaviour** (W8, part 2b): the counting above serves it, built in 0.2.2. Its flag ships only when both
  its runs are in, the ordinary apps on the A40 and the proxy SDKs, which are suspect samples and so lane 2; if they land
  before 0.2.2's release, the flag joins it with the maintainer's word on the thresholds.
- **Fingerprints of TLS and QUIC hellos:** the engine may compute, per connection, a hash of the project's own over the
  first hello's fields, in memory, for the lab and as an input of the counting above, kept with its connection only
  while the connection is held and cleared with the live view under the profile. Nothing is shown to the user or
  logged in a release build. Not JA4's: its client fingerprint is BSD 3-Clause, but FoxIO's licence FAQ says "all JA4+
  methods are patent pending" (found by search on 2026-12-13), a status not checked; JA4 only once it is. Naming a
  client library to the user waits for the research lane.

### 6. Under the profile for phones that may be searched

Nothing is kept: no baseline, no comparison with the past, no flag. The split and decision 3's statement, which need no
history, show within the screen-on session and are cleared with the live view at each screen-off and screen-on (ADR
0047, decision 6); the counters of this record, and the hellos' hashes of decision 5, are among those the clear takes.

### 7. What it cannot see, said on the view

"What this view cannot see" (ADR 0046, decision 5) adds: an upload's rate and size do not say what it carries; a
tracker reached under a name Datapavan cannot read, or through the app's own servers, counts as another destination;
traffic sent on an app's behalf counts under the sender (already said).

And since the amendment of 2026-12-23: what an app sends while its notification could show is in no flag, so an app that
runs a service all day has nothing to compare; an upload the user started can go on after they leave the app, and then
counts as sent in the background; an app can send the same data later, more slowly or in larger pieces, and then no line
of decision 3 comes; and a line missing says nothing about the app.

### 8. How it is checked before it ships

**BH6's spike,** recorded in `docs/spikes/`, on the emulators and the A40, with lab apps of the project's: one that
records and uploads voice frames over UDP and over TLS, one that uploads a photo-sized file, one that streams video and
only acknowledges, one that sends small telemetry every second. Since the amendment of 2026-12-23 also a voice sender
that falls silent, one of packets of 120 ms (a case of the lab's; no open program read sends so by default), and a long
download over QUIC. It passes when decision 3's statement comes for every voice session of the lab app within the window
and five seconds more (a window of 30 whole seconds cannot be full sooner), and for none of the telemetry, video,
download and idle sessions over a night; the split puts each lab upload under the kind its destination's row says; every
statement and flag on W3's ten-app session and on the A40's sessions is explained in the notes; and the memory and CPU
budgets of decision 1 hold on the A40.

**Tests:** the bounds at their edges; the split's kinds against a table of every alternative's kinds; the baseline's
file holding at most the numbers of decision 4 and no time or destination; the strings against ADR 0025's list.

**Tests added on 2026-12-23,** each with a case that breaks it: a day under a floor makes no mark, and outside the
tracker kinds no later "first"; to a tracker kind, 9 KB and then 900 KB a day, 2 and 38 KB on the two sides of midnight,
6 KB, 11 KB and then 900 KB, and 1 KB a day for eight days and then 900 KB are each marked once, on the day that reaches
10 KB, with "at most 9 KB in a day" (or what it was) and never "nothing"; 9.9 KB every day is not marked; a day without
usage access, and one of a minute less than six hours, does not count, and its bytes still count towards the most; an
app installed, taken back into the tunnel, or whose destinations begin to be kept is held; a day cut in two by a stop is
one day; the end of a stretch drops the older one alone; a list that changes one kind leaves the others; the two joined
kinds raise nothing when bytes move between them; one app and day is one event; an app that sent under its notification
alone is never said to have sent nothing without that being named; the notice counts no flag; and no screen or string
puts an app's bytes beside a session of the sensor log.

## Amends

(As made on 2026-12-15. What the amendment of 2026-12-23 changed of it, the "eleven numbers" and the "rhythm" among
them, is in that section.)

1. **ADR 0046,** decision 2 (d): "Now"'s rows gain, per app, its bytes sent by kind of destination and the rhythm
   statement of decision 3. Decision 3's table is unchanged: neither leaves the app. Decision 4: the minimal baseline
   holds "at most eleven numbers per app: the most it sent in the background in one day, and the most it sent to each kind
   of destination in one day (ADR 0061)", in place of "one number per app"; its reasoning ("Why this baseline is
   acceptable") adds that a search then learns which kinds of destination each app reached, and still no time, no
   destination and no pattern; the two flags gain the comparison by kind of decision 4 above. Decision 6, item 7, checks
   the baseline's file for eleven numbers an app at most. Decision 5 gains decision 7's lines.
2. **ADR 0047,** decision 3's row on ADR 0046's baseline, "one number per app, the most it sent in the background in a
   day", reads "at most eleven numbers per app: the most it sent in the background in a day, in all and to each kind of
   destination (ADR 0061)"; still never kept. Decision 11's check that the flag notice and the baseline left nothing in
   storage covers the larger baseline, and its scripted session checks that the split's counters and the hellos' hashes
   are gone after the screen-off and screen-on.
3. **DESIGN §8.1:** the live view's row names the new counters among what the clear takes under the profile; a row for
   the minimal baseline (Advanced, sealed under a key that needs an unlocked phone, off by default, never under the
   profile), which §8.1 does not list today.
4. **PRIVACY.md:** "Each app's recent traffic, for the "Now" view" adds the packets counted, the bytes by kind of
   destination and a hash of each connection's first TLS or QUIC hello, all in memory only. PRIVACY.md does not list
   ADR 0046's flags or its minimal baseline today: it gains them, the baseline with the numbers of decision 4, off by
   default and never under "Keep nothing on this phone".
5. **VPN.md,** "Behaviour analysis": "a steady, low-rate upstream of small packets at regular intervals looks like
   compressed audio" becomes "is stated by its rhythm and size, never by what it may carry (ADR 0061)".

## Against the field, and the verdict

| Reference | What it does |
|---|---|
| TrackerControl | Tracker companies and purposes per app, in real time ([trackercontrol.org](https://trackercontrol.org/), read 2026-11-14 for ADR 0046) |
| GlassWire for Android | Per-app use and graphs, alerts on new network use (ADR 0046's table) |
| Shabtai et al. 2014 | Deviation detection on the device, in a lab |
| AntMonitor, ReCon | On-device monitoring through a VPN, in research (not read here) |

**Verdict.**
- **The destination split: at least at the field's level.** Bytes sent per kind of destination, per app and state, on the
  phone, with no decryption: TrackerControl names the companies and purposes; whether it shows the bytes sent to each was not
  checked for this record.
- **Comparisons with the app's own past and the rhythm statement: S-tier in design, unproven in accuracy** (corrected on
  2026-12-23: not called S-tier while their error is unknown; that section's verdict stands in its place). Facts against
  the app's own past, and a steady small-packet upload stated beside the sensor log, which nothing in the field read
  combines; but its error on real phones is unknown, and no label of kind ships.
- **Frontier research is needed, and this record waits on it for two things** (the maintainer's decision of 2026-12-13,
  routed to the research lane, with no partner and ground truth from the project's own lab apps): how often a learned
  per-app shape is wrong on users' phones; and whether a steady small-packet upload can be told from other steady
  uploads (telemetry, live location) with a known error, on the device and without decrypting. Until then: no word of
  kind, and the notes say that the statement's error is not known. Naming a client library under ECH is the research
  lane's too. How people read these facts is the product's comprehension test of March 2027 (ADR 0046, decision 6,
  item 11), not a paper's study.

## Settled by the maintainer on 2026-12-15

With the acceptance («Yes, accept all»):
- **The fourth kind is named "other destinations, not on the tracker list"** on screen; ROADMAP's "content" follows.
- **The rhythm statement** (since 2026-12-23, decision 3's "kept up") **is not logged in the history** until BH6's
  measurements; a later record may add it beside the sensor session, with the user's retention.

## Consequences

- **A few counters on the hot path and a few kilobytes per app,** inside the existing budgets, held by the memory gate,
  W2's bar and BH11's paired battery run.
- **More words held to ADR 0025's list,** in eight languages, and in the comprehension test of March 2027.
- **The baseline grows from one number per app** to at most ten for each of two stretches of 30 days and twenty for today
  (at most eleven until the amendment of 2026-12-23), only for users who turn it on, never under the profile.
- **The split depends on the tracker list's coverage** and on names being seen; ECH and an app's own DNS weaken it.
- **Nothing here is a ground truth.** The research lane's measurements decide whether a later record may say more.

## Amended by the maintainer on 2026-12-23: the flags made exact, "kept up", and the microphone

«بله، هر پنج» ("yes, all five"), to the coordinator's five proposals, each as recommended, after one audit of the text.
Nothing of it is built. Drafted with AI help.

**Why.** Before the build of BH5 and BH6 the research lane ran the four flags as worded on made-up phones, a model whose
rates of ordinary life are guesses, and read public code of calling apps. **Every rate in this section is the model's,
never a measurement,** and none is the product's error. Three things do not hang on the guesses:
- with no margin, a day like the others is above the 29 before it once in 30, whatever the app does;
- a log of seven days holds six besides today;
- a most that never falls is blinded for good by one very large day.

And the audit found two sentences that would have been false: "saw it send nothing" of an app that had sent under its
notification, and of days on which Datapavan had no usage access.

**The five decisions.**
1. **The microphone** (decision 3a): no sentence joins it to what an app sent, and the clause of 2026-12-15 goes. The
   microphone's page says what Datapavan cannot tell, and each candidate opens its own page.
2. **What is marked** (decision 4): every size stands on the page; a mark needs 10 KB to a tracker, 100 KB elsewhere, or
   a day more than twice the most and 1 MB above it (repaired the same day, below); "no name seen" is compared with
   "other destinations".
3. **How long the baseline remembers** (decision 4): two stretches of 30 days in place of for ever.
4. **Before it is measured** (decision 4): the marks ship inside the app; the opt-in notice does not count them yet.
5. **An upload that is kept up** (decision 3): its place, and the word "calls" on its line of limits.

**How often, by the model,** for a phone and a day; an event is one app on one day:

| | Log of 30 days | Baseline |
|---|---|---|
| As worded on 2026-12-15 | 6.8 events; 6 % of days with none | 4.4; 7 % |
| Twice and 1 MB, first sends of any size | 1.5; 28 % | 1.1; 40 % |
| As accepted | 0.79; 50 % | 0.58; 61 % |
| **With the repair below** | **0.92; 45 %** | **0.68; 55 %** |
| Three times and 5 MB, first sends from 1 MB | 0.2; 82 % | 0.2; 86 % |

All rows but the first have the two kinds joined and, for the baseline, two stretches. The order follows from the rules;
the figures are the guesses'.

**A repair, found after the maintainer's yes and told to them the same day.** The text as accepted counted any smaller
day as "sent before", for trackers too. So an app whose first contact with a tracker was 9 KB used up its first send,
and from then on only the bound of 1 MB above its most could mark it: it could send that tracker 900 KB every day with
no mark. It needs no hostile app: a first contact is often one small question, and a day ends at midnight wherever the
sending stands. The research lane found it by running the accepted rules, and ran four rules side by side. Taken: **for
the seven tracker kinds, a day that reaches 10 KB is marked when no other day kept did;** everything else as accepted.
By the model, 0.92 marks a day with the log and 0.68 with the baseline, against 0.79 and 0.58; and of the new tracker
contacts that reach 10 KB within 30 days none stays unmarked, against 16 and 17 %. The same rule outside the trackers
would bring 0.30 and 0.24 marks a day more, mostly of ordinary apps whose days lie near 100 KB, so it was not taken
there.

**What the repair leaves,** which the app's page says too:
- outside the trackers a small first day still hides up to about 1 MB a day;
- after a mark, growth to a tracker needs 1 MB above its most, as everything else does;
- 9.9 KB every day has no mark.

**A sentence changed after the maintainer's yes.** The line of limits accepted that day was "Calls and games send this
way too." It rested on a first reading of public code. A second reader found many of that reading's values wrong, and
that games as a kind cannot be told: whether one is stated hangs on the size of its packets. So the line names calls,
which stand, and "some live connections", such as a remote desktop or watching over WebRTC (decision 3). The same
reading corrected the senders named in decision 3: packets of 120 ms are no open program's default, and are not given as
WhatsApp's.

**What it costs.**
- Smaller changes have no mark. By arithmetic, an hour of speech as text is about 54 KB, and 1 MB is 5.6 minutes of
  sound at 24 kbit/s.
- **The bound is right for quiet apps and next to none for busy ones:** in the model, what an app could have sent more
  on one day without a mark is about 1 MB for a quiet one and 20 MB for a messenger. No constant mends that, so the page
  gives each app's own bound.
- An app that begins to hide its names is not marked for it.
- An app that knows the rules stays out: by a running service, by staying under the amounts, or by sending later.
  Decision 7 says so on the view.
- The baseline's file holds up to thirty numbers an app where the text of 2026-12-15 promised eleven.
- "Did it send while it listened?" is answered with "Datapavan cannot tell".

**Not taken:** the microphone's line under every app that sent, which accuses innocent apps; a quieter or a louder set
of amounts; a most that shrinks a little each day, since "at most" would be false; a most kept for ever, with a button
to start again as its only cure; holding the flags back until the study ends; the notice counting them at once, which in
the model could come on about half of all days; and six other days as enough for a log of seven, with 2.7 events a day
in the model.

**What stays open:**
- `FIRST_TRACKER`, `FIRST_LEAST`, `MARGIN`, `ABOVE_LEAST`, the seven days, the six hours and the stretches' length:
  weeks on one phone in daily use, by the research lane. One phone fixes nothing for other people.
- `WINDOW`, `RATE`, `FILLED_PACKETS`, `FILLED_SHARE`, `SMALL`, `MEAN`, `MOST_BITS` and `SPREAD`: BH6's spike, then an
  evening of real calls, an hour of video, a large download over QUIC and online games, counted a second at a time with
  no content. `RATE` and `SMALL` hang on what WhatsApp really sends, which is not settled; `MEAN` on real games, on
  acknowledgements with loss and on the quiet sides of calls; `FILLED_SHARE` on how people pause and on a room's noise.
- How often "kept up" comes in the background: no harmless sender was found by either reader of public code, which is
  "none found" and not a rate. Seven days on a phone in daily use, by app and state, with no times and no destinations.
- The state Android gives an app's call held to the ear, or left for another app.
- The words, with about five people before 0.3.0.
- Whether, with the grant of ADR 0060, the page of the one app Android's record names may say how much it sent in a
  session: a question for a later record. It would say no time of day, and nothing for a session that a phone's call
  touches.

**What it changes elsewhere,** made the same day: ADR 0037 (a mark for each day that counts); ADR 0046, decisions 2 (d),
4, 5 and 6; ADR 0047, decision 3's row on the baseline; ADR 0060, decisions 3 and 6; DESIGN §5's line on changes in
behaviour, §8.1 and §13.3 (BH5, BH6 and the lines on shapes); ROADMAP; README; VPN.md, "Behaviour analysis"; and
PRIVACY.md (the baseline), its translations to follow by ADR 0030's process.

**Against the field** (searched briefly on 2026-12-23). Of the tools read (GlassWire's help, NetGuard's FAQ,
Little Snitch's help; RethinkDNS in part), none was found to compare an app with its own past. The idea is on the market
for a home's devices: Firewalla's "Abnormal Upload", learned from past uploads, and "Large Upload" (by search excerpts,
its page not read). Android's own "has used more data than usual" measures a data plan's limit [code:
`NetworkPolicyManagerService`, android16-release]. In a study with eight people (Shabtai's group, arXiv 1208.0564, read
in part), up to 20 to 25 % of an app's ordinary records deviated from its own model, and more after an update: hence a
margin and the update's date. Not found anywhere: saying how many days a comparison rests on, what is not marked and
what it cannot see. **Not called best in class while its error on real phones is unknown. Frontier research is needed
for that alone,** and is with the research lane.

## As built in 0.3.0 (2026-12-27)

Where the build says a thing more exactly than the decisions above, or found that their words would not hold. Nothing here
widens what is shown, kept or marked, but for the ten numbers of what an app may have sent today, which the baseline holds until the day
ends.

- **Decision 1.** The bytes are kept by place and state, not by kind, since a kind is told only when a view is read, by the
  tracker list of that moment: 1.1 MB at the most, 1.7 with decision 3's counts. Received packets are not counted, since no
  statement uses them.
- **Decision 2.** "Now" splits the two states in which the app was not used; what it sent while it was used is split in the
  history, by day. What no place holds any more is one line, "to places not listed here". Where nothing that was sent has a
  state, all of it is split together. **A flow through a proxy of the app's own, with its destination left out, counts by the
  trackers that the app itself gave, and by those alone:** the names matched otherwise can come from a DNS answer for the
  proxy's own address, which any app can bring about for another's. The log's record says which they are from version 9 on.
  A record from before cannot say so.
- **Decision 3.** `MEAN` begins at 57 bytes in place of 50: a game of the lab's was stated by less than three bytes, and no
  calling app that was read lies between. The length is told from the first packet to the last; packets sent with no answer
  count too; a second with 4,095 packets or more is in no window. The statement stands on the app's history, above the days,
  for the time chosen in "Now", since the app has no other page of its own there. An upload of small packets above
  `MOST_BITS` is still stated for up to 29 seconds at each of its edges, where a window holds part of it alone.
- **Decision 4.** The marked day must itself count, with its six hours; until then the page says so. A day that is over is
  judged by the days kept before it, not by those after it. The six hours are whole hours, added up.
- **Where a name came from marks nothing** (found by the build's review of 2026-12-27). What only a DNS answer names as a tracker, and
  what has no name at all in a WireGuard tunnel, where no hello is read, counts in the total alone, in no kind and not as off the list. By
  what it may have gone to it is kept beside them: on another day it silences a mark, on the day itself it makes none, and "nothing" is
  not said where that is all there was. An app's lookups can silence a kind for another app and never bring a mark on it; the total goes
  on. An app that itself begins to send with no name outside a tunnel can still be marked off the list.
- **No first send to a kind is marked** where blocking refused the app anything on the day or on one that it is compared with: a pause of
  blocking, or an hour's allowance, would be its cause. A day above a most, and the total, go on; the app's row in "Now" says the blocking
  too.
- **An app that is outside the VPN now** has no mark today and no number of days. A copy of an app under another Android user is not
  compared. A day of the log whose key never opens again counts as one that was not kept; one of which a part is lost does not count.
- **The baseline** keeps ten numbers an app for each stretch, ten for what it sent today and ten for what it may have sent today besides,
  and today's hours, from 0 to 6, so that a day in which the process ended counts by its hours; and, while a hold lasts, the counted days left of
  it alone. What may have been, and what had no state, joins the most as its day ends. It marks today only. A tracker that is still blocked in an app
  holds that app's kinds, not its total, since what blocking kept back would read as a first send later.
- **How days are compared stands behind one tap** (the maintainer, 2026-12-28): what is not in the amounts, the rule of the marks and its
  limits are the same on every app's page, and were 256 of its 590 words at its fullest. In sight stay the amounts, why nothing is marked, what "in
  the background" and "may have gone" mean, and that a mark does not mean that the app did something wrong, nor a missing one anything. The
  comprehension test of March 2027 reads it so.
- **The notice** counts marks since the maintainer's decision of 2026-12-27, the largest alone and within a bound that each phone
  holds for itself (ADR 0046, decision 4). Decision 4's "only once their rate was measured on a phone in daily use" is no longer so.
- **Records from before version 9** keep, by kind, what may have gone there: that silences a "first send" and makes none.
- **Decision 5.** Counted for each app over 15 minutes, by the rule that the lab registered before its first session, with no
  threshold: nothing is called anything by these numbers, and nothing in a release reads them.
- **Decision 6.** The hours and returns that wait for the log are forgotten at the profile's switch as well.
- **Not measured yet:** a count's cost on a phone, the rate of the marks and of "kept up" in daily use, and `MEAN`, `RATE` and
  the rest on real calls.

## Sources

ADR 0046 and its "How it is built"; `data/exodus/trackers.tsv` (εxodus, ODbL), counted on 2026-12-15; RFC 6716 (Opus);
Shabtai et al., Computers & Security 43, 2014 (abstract); Pan et al., "Panoptispy", PoPETs 2018 (abstract); FoxIO's JA4+
licence FAQ (by search, 2026-12-13); AntMonitor and ReCon as named by 0.2.2's audit, not read. For the amendment of
2026-12-23, read that day by the research lane, with a second reader: the calling code of Signal (`signalapp/ringrtc`,
b1993c2c, and its copy of libwebrtc, `signalapp/webrtc`, 9e10ebaa), of Telegram (`TelegramMessenger/tgcalls`, ae05179a,
and the engine the app takes, `DrKLO/Telegram`, 4a0740dc), of Element Call (`element-hq/element-call`, a1660239) and
LiveKit's defaults (`livekit/client-sdk-js`, e2af19f5; `livekit/client-sdk-android`, 1f9c8ef2); QUIC's acknowledgements
in quiche (`google/quiche`, 75bf985b); the tools' pages named in that section.
