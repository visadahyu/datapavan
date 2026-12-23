# 0028. Ranges for kinds of app, from the project's lab

- Status: Accepted (by the maintainer on 2026-12-15, «Yes, accept all», after their audit and the two choices of the
  same day); drafted in 0.2.2, and no range ships until the lab's equipment, its pilot and its legal review exist
- The release's number: what this record calls 0.2.2 is **0.3.0** since 2026-12-23 (the maintainer); 0.2.2 is now a small
  update that comes first and holds none of this ([DESIGN §13.3](../DESIGN.md#133-v030-behaviour)). The text below keeps the
  number of its day.
- Date: 2026-12-15
- Decided by: the maintainer, 2026-12-13, on 0.2.2's plan (DESIGN §13.3): this record is drafted in 0.2.2 and the
  ranges come later, with no purchase now («بدون خرید», the plan's decision 6, option A); device tests stay on Samsung
  phones and the emulators until then. This record was drafted with AI help.
- Builds on: ADRs [0016](0016-no-user-data.md), [0017](0017-data-pack-format.md), [0018](0018-app-signing-certificates.md),
  [0022](0022-network-use-and-unused-apps.md), [0025](0025-guided-check-and-traffic-facts.md) (point 5, which asks for this
  record) and [0030](0030-more-languages-reviewed-by-independent-models.md); the lab plan,
  [docs/LAB.md](../LAB.md). The number 0028 was kept for this record (the index's note).
- Amends, with the first range and not before (decision 7): ADR [0017](0017-data-pack-format.md), decision 4 (the
  datasets whose date the app reads gain `data/ranges/`); ADR [0015](0015-dataset-licences.md), decisions 2 and 7 (the
  project's own CC0 lists and the record of every dataset gain it). Decision 6 names the change to ADR 0016 that reports
  from users would need, and leaves it to ADR 0016's own procedure.

## Context

ADR 0025's guided check shows a user how much an app received and sent during one activity they declared, on their
own phone. Whether that is much or little for this app and activity cannot be judged from the app itself, and no
published study measures bytes per app and activity with repeated runs (ADR 0025's research, 2026-10-31). ROADMAP's
v0.2 asks that uploads be "compared with lab reference measurements", and that ranges for kinds of app come from the
project's own lab, "measured on its own phones, published with every run, and compared with a user's guided check,
which can be repeated and reported; they get their own ADR first".

ADR 0025, point 5, sets what this record must settle before any range ships:
- a lab plan with at least two vendors' phones, and the counters checked against a capture;
- test methods in this order of preference, never evading a service's bot detection: no interaction, a person
  following a timed script, logged-out use, and automation only with the service's written permission;
- makers asked for comment before a range that names their app ships, objections logged, and a public corrections
  route;
- a decision on user reports that name an app, which ADR 0016 does not allow today.

LAB.md holds the lab plan: what each run records, the scenarios, the equipment, the method and its controls, ranges and
comparisons, the comparison on the phone, reports from users and publication. Its first steps are two phones that count
with eBPF and a capture access point, a pilot of five apps and three scenarios, this record, then the legal review and
the notices to makers. None of the equipment is in the lab: it is spending, and the maintainer's decision of 2026-12-13
is no purchase now. The A40 counts with `xt_qtaguid`, whose sent bytes include resent packets 10 to 29 % above what was
moved (ADR 0025's spike), so it serves comparisons, not ranges.

## Decision

### 1. What a range is

For one scenario of LAB.md, one app version (its version code, with its signing certificate telling the genuine app,
ADR 0018), and one kind of phone: the lowest to the highest of the lab's runs, with the number of runs, the phones, their Android versions and kernel
accounting, and the dates. Distributions of traffic are skewed, so the lab works on a logarithmic scale and keeps the
spread between phones apart from the spread between runs. **Sent bytes come first:** in scenarios that only receive,
what an app sends depends far less on the account's content, the region's ads or the network than what it receives.
Received bytes are shown, and compared only with care. **What a range is of:** sent bytes per minute for every
scenario, and, for the scenarios that only receive, sent bytes as a share of received bytes, the measure ADR 0025's
check already shows; received bytes are given beside them, never compared.

**A kind of phone** is its kernel's accounting (eBPF or `xt_qtaguid`, which counts resent packets in sent bytes, ADR
0025's spike) and its Android version, with each maker's runs kept apart as the spread between phones; the pilot sets
whether neighbouring versions can share a range. How many users' phones a range then covers is not known until the
pilot: it is reported with the pilot, from the lab's own makers and versions against public figures of Android
versions in use, and every check on a kind the lab did not run says "not compared", never a guess.

A range for a kind of app, rather than one app, is published only
as the set of its apps' ranges, never as one number that stands for apps the lab did not run.

### 2. Where a range is used: the guided check only

A range is compared with a user's numbers **only in ADR 0025's guided check**, where the user declared the scenario.
Never on a passive view: "Now", the history, an app's page, ADR 0046's flags and ADR 0061's split and shapes do not
know what the user was doing, so a range would compare unlike with unlike. The check gains the lab's range for the same
scenario when the pack has one, else it says that the lab has none:
- the user's numbers first, then the range and where it comes from, for example: "In our lab, while scrolling, this
  app sent 1 to 3 % of what it received (20 runs, 2 phones, version X, date). On your phone, in this check: 10 %, about
  three times the top of our range." Then ADR 0025's limits;
- **outside the range** is said only when both hold: the user's value is more than a set multiple of the range's top,
  and above it by more than a set absolute amount; both numbers come from the lab's measured spread and are printed with
  the result;
- a range older than six months, measured on an app version far from the user's (a rule the pilot sets), on a kind of
  phone the lab did not run, or for a copy not signed with the app's recorded certificate, is shown as **not compared**,
  with the reason; a modified copy is never compared with the genuine app's runs;
- **ADR 0025's exclusions hold:** no comparison, with the reason, for proxy and VPN apps, apps that share a UID, system
  components, a check with less than 1 MB received, and kernels older than 4.9, where sent bytes include resent packets
  more than elsewhere (ADR 0025, decision 2); and, as ADR 0025 point 5 says, the traffic of VPN and proxy apps beyond
  their own overhead gets no range here: Advanced's network part sees it, and a range for it would need its own method.

### 3. A second run before anything else

When a result is outside the range, the check offers to run again with stricter instructions for the scenario (for
scrolling: only scroll, at a steady pace; do not post, reply, like, upload or open messages; stay on the same network;
wait until any upload in the app has finished), and shows both runs side by side. A one-off cause rarely repeats; what
repeats is a difference of account, region, phone or app version, which the lab cannot see. Nothing is kept: both runs
live in memory while the screen is open (ADR 0025, decision 2).

### 4. Words

ADR 0025 decision 4 holds in every language: "outside the range we measured", "about N times the top"; never a
warning, a judgement, a colour or a rank, and no word that implies intent or content. The strings go through ADR 0030's
translation and review, the comprehension test with real users (ADR 0046, decision 6, item 11), and the legal review of
decision 7 before the first range ships.

### 5. The lab plan

LAB.md's plan is the lab's method, and this record makes these parts binding:
- **Phones:** at least two vendors whose phones count with eBPF, with a clean image each to return to; the A40 for
  comparisons with `xt_qtaguid` only. Later a heavily customised maker's phone and a recent Samsung.
- **The counters checked in every session** against a capture on a Wi-Fi access point the lab controls, and against
  `scripts/traffic-lab`'s calibration amounts; a phone whose counts drift is set aside until understood. Mobile data is
  measured with Android's counts only, and its ranges say so.
- **Who drives the app,** in ADR 0025's order, never evading a service's bot detection: no interaction; a person
  following a timed script, where the service's terms forbid automation; logged-out use where the service allows it;
  automation only with the service's written permission.
- **Accounts:** one test account per service and phone, created under the service's rules on identity, never a person's
  own; whether to create each, and accepting its terms, is the maintainer's decision, case by case.
- **Controls** (after Gui et al., ICSE 2015, and Wehner et al., MMSys 2025, as LAB.md cites them): pinned app versions,
  cold and warm runs apart, scenarios in random order with a random start offset, runs over at least three days; 10 runs
  per scenario on each phone.
- **Nothing is decrypted** in a range's runs. The lab's own decryption of its own test traffic (VPN.md, "Lab reference")
  is a separate study, never an input of a range.
- **Lane:** every run uses ordinary apps from their own stores on the lab's phones, which is lane 1 ([ADR
  0051](0051-two-lanes-and-an-analysis-machine.md)); an app suspected of being hostile is never run for a range outside
  the analysis machine.

### 6. Reports from users: not in the first ranges

ADR 0016 allows only reports that name no app the user installed. A report of a guided check outside the range names
one. So **the first ranges ship with no reporting:** the check shows the comparison and nothing leaves the phone. A
report as LAB.md sketches it (readable before it is sent, the user's own channel through the share sheet, only the
app's package, version and certificate fingerprint, the scenario, both runs, the phone model, Android version and kernel
accounting, the versions of Datapavan and the pack, the date, and a country only if the user picks one) needs ADR 0016
changed by its decision 5's procedure: the maintainer's word, after a legal review and a published threat assessment
for users in restricted regions, written into ADR 0016 itself. Until then reports are not offered. Reports would be leads,
never findings: only what the lab reproduces is published, after the maker has been asked.

### 7. Publication, makers and the law

- **Every run** is published as a dataset under CC0 with the method, the phones, the versions, the dates and a
  changelog.
- **Ranges reach phones only in signed data packs** (ADR 0017), as a dataset of their own (`data/ranges/`, with its
  `LICENSE`, CC0, and `SOURCE`); its `SOURCE` dates each range, and ADR 0017 decision 4's rule for dated datasets, so
  far the attestation revocation list, gains it, so that the app can tell a range's age. ADR 0015's record of datasets
  (decision 7) and its list of the project's own CC0 lists (decision 2) gain it before it ships.
- **Makers are asked for comment** before a range that names their app ships, with a set time to answer; objections
  are logged and answered, and anyone, the maker included, disputes an entry through `data/CORRECTIONS.md`, as ADR 0015
  decision 10 sets for every entry that names a company. A range states a measurement, never a judgement of the app.
- **A lawyer reviews** the strings in every language, the dataset and the notices to makers before the first range
  ships. A finding of the lab against lab (a change between app versions beyond the spread between runs) is published
  only after the same review and the maker's chance to comment.

### 8. When the first range may ship

All of these, in order, each recorded in `docs/spikes/` or the dataset's changelog:
1. the equipment of decision 5, which needs the maintainer's word on spending;
2. the pilot of LAB.md (five apps, three scenarios, ten runs each on both phones, Android's counts checked against the
   capture), published;
3. the rule for "far from the user's version" and the multiple and absolute amount of decision 2, set from the pilot's
   spread;
4. the legal review and the notices to makers of decision 7;
5. the strings through ADR 0030 and the comprehension test.

Until then the guided check shows no range, and says that the lab has none yet. ADR 0025's two facts that need no
range, and ADR 0061's split, are the comparisons 0.2.2 ships.

## Against the field, and the verdict

No tool or project found publishes per-version ranges of app traffic in fixed scenarios with an open method, or
compares a user's own check with them (LAB.md's survey; ADR 0025's research of 2026-10-31). **Verdict:** it would lead
the field, and it is not in 0.2.2. **Frontier research is needed, and the ranges wait on it** where they meet users'
phones: how far a lab range carries over to a user's phone (accounts, regions, makers); how to see differences between
regions from sparse reports with statistical confidence and without harming privacy, once reports exist; and how people
read bytes and shares, which is the comprehension test's. The first is the research lane's, by the maintainer's
decision of 2026-12-13, with ground truth from the lab's own phones; until it is answered, decision 2's words say that a
range is the lab's, on its phones, and not a rule for every phone.

## Settled by the maintainer on 2026-12-15

With the acceptance («Yes, accept all»): the equipment (two phones that count with eBPF, of two makers, and a capture
access point), the test accounts and their terms, and reports from users all wait, with no purchase now. Until then
decision 8's steps do not start, and the guided check says that the lab has no range yet.

## Consequences

- **Nothing ships in 0.2.2 from this record;** the guided check says that the lab has no range yet.
- **The lab becomes a release dependency** for ranges: phones, a capture point, runs over days, a lawyer and makers'
  answers. It is a funding item, as ADR 0016 says of the lab.
- **The data pack gains a dataset** when the first range ships, read by the guided check only.
- **Users get a comparison they can repeat and read,** never a verdict; the project gets lab findings between app
  versions that it can publish after the maker's comment.

## Sources

[docs/LAB.md](../LAB.md) and its cited method papers (Gui et al., ICSE 2015; Wehner et al., MMSys 2025); ADR 0025's
research and spike ([docs/spikes/2026-11-guided-check.md](../spikes/2026-11-guided-check.md)); ADRs 0015, 0016, 0017 and
0025 as linked above.
