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
  [0060](0060-sensor-log-and-the-usb-grant.md) (the sensor log, beside which a steady upload is stated).
- Amends (each change in the section "Amends", made in the amended texts on its acceptance, 2026-12-15): ADR
  [0046](0046-live-activity.md), decisions 2 (d), 3 and 4 (its two flags and its minimal baseline), which this record
  extends; ADR [0047](0047-profile-for-phones-that-may-be-searched.md), decision 3's baseline row and decision 11's
  test; DESIGN §8.1; [PRIVACY.md](../../PRIVACY.md); [VPN.md](../VPN.md), "Behaviour analysis".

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
**small** (a payload at or under a size BH6's spike sets, first 300 bytes). And per app, state and minute, the bytes sent
to each **kind of destination** (decision 2), for the windows "Now" shows (the minutes of the last hour, as ADR
0046 keeps bytes by state), and the same since the screen came on. Nothing new is written to the log: the log's records already carry each
flow's destination, from which the split is read again (decision 2), and the rhythm statements are live only (decision
3).

**Bounds** (each held by a test at its edge): the per-second counts for the last 60 seconds of each app, for the
rhythm, at most 512 apps as ADR 0046's windows, under 1 KB an app (under 0.5 MB in all). The bytes by kind are kept
sparsely, one entry for each minute, state and kind that holds bytes, 8 bytes each (the minute, state and kind in 4,
the bytes in 4); held densely, 60 minutes, three states and ten kinds would be 14.4 KB an app at 8 bytes a count, about
7.4 MB for 512 apps, a fifth of the memory gate, so the entries have a bound of their own: at most 65,536 in all
(512 KB), each app at most a quarter of them, as ADR 0046 shares its other bounds. Past its share an app gives up its
oldest minutes; past the bound of all, the app with bytes the longest ago does. The window since the screen came on
keeps each app's ten kinds by its three states, 240 bytes an app (123 KB for 512). Worst case for this record: under
1.2 MB, held by a test at the bounds. The window while the screen was off keeps no kinds: the summary needs none.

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

### 3. Shape facts that need no history: stated by rhythm and size only

A **steady upload** is stated when, over a window BH6 sets (first 30 seconds), an app sends packets at a steady rhythm
(the spread of its packets per second below a bound) and mostly small ones, for example: "About 50 small packets a
second, 32 kbit/s, for 6 min, while the microphone was in use." The last clause comes only where ADR 0060's sensor log
holds a session that overlaps; otherwise the app's state is said ("in the background"). **Never a word for what it may
carry:** no "voice", "audio", "call", "video" or "like", in any language (ADR 0025, decision 4). Which steady uploads
are stated, and which are missed, is measured on the project's own lab apps only; how often it is wrong on real phones
is not known until the research lane measures it, and the release notes say so.

The statement shows on the app's page and in "Now" while it lasts and for the window "Now" shows. It is never logged in
0.2.2: a user who looks back finds the bytes and the sensor session, not the rhythm. It never feeds the summary, the
widget or the flag notice: ADR 0025's list of what shows outside the app does not change here.

**The share of sent to received bytes** stays where ADR 0025 decision 2 put it, in the guided check: a passive view
cannot know that the user only received.

### 4. Against the app's own past: a handful of numbers

ADR 0046's two flags stay as they are, with the thresholds BH5's lab run sets. They gain one more comparison, by kind
of destination:
- **first send to a kind:** "First time in the days Datapavan keeps: [app] sent [X] to advertising trackers while you
  were not using it.";
- **a day above its own most to a kind:** "[App] sent [X] to analytics trackers today while you were not using it. On
  the other days Datapavan keeps, it sent at most [Y] in a day."

Both count **bytes sent in the background only**, as ADR 0046's flags do: what the user sent while using an app is the
user's own, and keeping only background bytes keeps a search from learning the user's own posting by kind. Both are
**flags of ADR 0046 decision 4**: beside the app they concern, and counted, with nothing named, in the opt-in flag
notice, which ADR 0025 decision 1 already allows ("a count of new flags"); no new surface outside the app.

Their history is the log kept seven days or more, read as in ADR 0046; or **the minimal baseline, by the user's choice
and off by default,** which now holds per app the day's most sent in the background (as now) and the day's most sent in
the background to each kind of destination: at most eleven numbers an app. **No time of day, no date but when the user turned it on, no
destination, no day-by-day series.** It is sealed, kept, wiped and deleted as ADR 0046 decision 4 keeps its one number,
and never kept under the profile. A search of a phone with it learns, for each app, the size of its largest day to each
kind of destination since the baseline was turned on: which kinds each app reached, and no routine.

**Words:** "compared with what this app sent on the other days Datapavan keeps", never "unusual", "normal", "expected"
or "more than usual"; absolute numbers first; nothing names what an upload carried.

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

Nothing is kept: no baseline, no comparison with the past, no flag. The split and the rhythm statement, which need no
history, show within the screen-on session and are cleared with the live view at each screen-off and screen-on (ADR
0047, decision 6); the counters of this record, and the hellos' hashes of decision 5, are among those the clear takes.

### 7. What it cannot see, said on the view

"What this view cannot see" (ADR 0046, decision 5) adds: an upload's rhythm and size do not say what it carries; a
tracker reached under a name Datapavan cannot read, or through the app's own servers, counts as another destination;
traffic sent on an app's behalf counts under the sender (already said).

### 8. How it is checked before it ships

**BH6's spike,** recorded in `docs/spikes/`, on the emulators and the A40, with lab apps of the project's: one that
records and uploads voice frames over UDP and over TLS, one that uploads a photo-sized file, one that streams video
and only acknowledges, one that sends small telemetry every second. It passes when the rhythm statement comes for every
voice session of the lab app within 30 seconds and for none of the telemetry, video and idle sessions over a night; the
split puts each lab upload under the kind its destination's row says; every statement and flag on W3's ten-app session
and on the A40's sessions is explained in the notes; and the memory and CPU budgets of decision 1 hold on the A40.
**Tests:** the bounds at their edges; the split's kinds against a table of every alternative's kinds; the baseline's
file holding at most eleven numbers an app and no time or destination; the strings against ADR 0025's list.

## Amends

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
- **Comparisons with the app's own past and the rhythm statement: S-tier in design, unproven in accuracy.** Facts
  against the app's own past, and a steady small-packet upload stated beside the sensor log, which nothing in the field
  read combines; but its error on real phones is unknown, and no label of kind ships.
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
- **The rhythm statement is not logged in the history** until BH6's measurements; a later record may add it beside the
  sensor session, with the user's retention.

## Consequences

- **A few counters on the hot path and a few kilobytes per app,** inside the existing budgets, held by the memory gate,
  W2's bar and BH11's paired battery run.
- **More words held to ADR 0025's list,** in eight languages, and in the comprehension test of March 2027.
- **The baseline grows from one number per app to at most eleven,** only for users who turn it on, never under the
  profile.
- **The split depends on the tracker list's coverage** and on names being seen; ECH and an app's own DNS weaken it.
- **Nothing here is a ground truth.** The research lane's measurements decide whether a later record may say more.

## Sources

ADR 0046 and its "How it is built"; `data/exodus/trackers.tsv` (εxodus, ODbL), counted on 2026-12-15; RFC 6716 (Opus);
Shabtai et al., Computers & Security 43, 2014 (abstract); Pan et al., "Panoptispy", PoPETs 2018 (abstract); FoxIO's JA4+
licence FAQ (by search, 2026-12-13); AntMonitor and ReCon as named by 0.2.2's audit, not read.
