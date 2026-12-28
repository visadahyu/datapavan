# 0039. Release gates, previews before an independent review, and what 1.0 means

- Status: Accepted (by the maintainer on 2026-11-12)
- Date: 2026-11-12
- Amended on 2026-11-23: gate 9 of 0.2.0, accessibility (the accessibility unit, approved by the maintainer).
- Amended on 2026-11-30: 0.2.0 of both editions is published for everyone as a preview (the maintainer's decision,
  below).
- Amended on 2026-12-03: each gate 0.2.0 does not meet is named in its notes with a plan and a target month (the
  maintainer, below).
- Amended on 2026-12-11: 0.2.0 was tagged and never released, its signing held at the maintainer's word for the flaw
  of ADR 0042's point 6; what this decision says of 0.2.0, Advanced's first release and its notes, holds for 0.2.1.
- What 0.2.2 meets of it, on 2026-12-26: gate 3 in part, since CI runs its emulator checks on Android 10, 12, 14 and 15;
  the other gates that 0.2.1 had not met are not met yet, and 0.2.2's notes (`docs/changelogs/notes/0.2.2.txt`) name each.
- What 0.3.0's work meets of it, on 2026-12-28: gate 7's way to say that a finding is wrong, built and not released
  ("How a user says that a finding is wrong", below).

## Context

Until now the roadmap listed features and milestones, each with a "done when". It had no gates that a
release as a whole must pass. Datapavan Advanced will carry all of a phone's traffic, often for people who may be at risk.
Several conditions decide whether a release of it is safe:
- whether it shows what it cannot see;
- whether it works with the apps people depend on;
- whether anyone outside the project has reviewed it;
- whether its safety texts were read by native speakers.

None of these was a condition of release. A re-audit of the project against the field's best on 2026-11-12
found that the features stand at or above the field. The assurance around them stands below it: outside
review, staged release, compatibility, testing with people, and native review. It also found public documents
that stated as true what was not, with no step that checked them.

The bar the maintainer set on 2026-11-11 is best in class. A release that cannot show it meets that bar says
so, and does not reach the public as if it did.

## Decision

**Gates for every release of either edition (Basic and Advanced):**
1. **A truth check.** Every statement of state in the public documents is read against the code and the
   record before the release: versions, channels, mirrors, what is built, what is planned. A script checks
   what it can (SECURITY.md's version against the latest tag, the ADR table against `docs/decisions/`, the
   roadmap's status date), and RELEASE.md's checklist carries the rest.
2. **Build integrity.** As [ADR 0043](0043-release-integrity-and-repository-controls.md) sets it: the hash
   built in CI and the hash built from F-Droid's build image match before anything is signed.
3. **The CI matrix is green** on every Android version the release promises, from Android 10 up.
4. **Native review of care and safety texts.** Every string that warns about someone who may be watching the
   user, or tells a person at risk what to do, is read by a native speaker of each UI language before release.
   Model review (ADR 0030) stays for the other strings.
5. **Licences and SBOM.** The licence statements match what ships, and each release carries its software bill
   of materials.

**Gates for Advanced's first release, 0.2.0, on top of those:**
1. Advanced says plainly what other apps can see while it runs, and lets the user leave an app out of the tunnel
   ([ADR 0041](0041-visibility-and-coexistence.md)).
2. The forwarding path's known gaps are closed. Calls and peer-to-peer apps keep their direct paths. No one app
   can use up the sockets and ports of every app. Flows on shared CDN addresses are not given another site's
   name. Ping works.
3. Android 17's local-network rule is built (ADR 0034 and ADR 0041).
4. Tools whose proxy takes no password, or whose UDP relay accepts other apps, are handled as ADR 0041 says.
5. Advanced's own safety, as [ADR 0040](0040-own-safety-in-an-untrusted-environment.md) sets it.
6. The compatibility matrix is published and kept current (ADR 0041).
7. Four things the user meets directly:
   - a page that says what Advanced cannot see;
   - a speed and battery budget, measured per release;
   - wording tested with people who are not experts;
   - a way for the user to flag a finding they think is wrong.
8. A second way to get the editions exists besides GitHub and the website.
9. **Accessibility** ([ACCESSIBILITY.md](../ACCESSIBILITY.md), added on 2026-11-23). Advanced's screens pass every
   check that page lists, a TalkBack walk of every screen in English, Persian and Arabic among them, with nothing
   left unlabelled. The test with real users of gate 7 includes at least one person who uses a screen reader every
   day, and one who uses large text or magnification.

**A preview before outside review.** An Advanced build that has not had an independent security review goes only
to testers who have identified themselves to the project, each told that it is not yet reviewed. It is not
published as a release for everyone. Public release comes after the review, and its findings are fixed or
stated.

**1.0, of both editions**, means:
- all the gates above;
- an independent review of both editions;
- published compatibility and device matrices;
- native review of every UI language;
- a second holder of the signing keys.

**0.2.0, a preview for everyone (the maintainer, 2026-11-30).** No free route to an independent review was found
before 0.2.0. So both editions of 0.2.0 are published openly, on GitHub, the website and through Obtainium, each
called a preview in words: Datapavan Advanced's first run and both editions' About page say that no one outside the
project has reviewed their code yet, and so do the store texts, the website and the release notes. The release has no
GitHub pre-release flag, so that Obtainium's default still finds it. The independent review is the project's first
cost once funding comes. Every gate above that 0.2.0 does not meet is named in its notes
(`docs/changelogs/notes/0.2.0.txt`), each with its plan and a target month, which the maintainer approved on
2026-12-03: gate 3's CI images, gate 9's walk of every screen and gate 7's way to flag a finding in January 2027; gate
6's matrix in February 2027; gate 7's wording test and gate 9's test with real users in March 2027, which depend on
finding the people; gate 4's native review in December 2026 for Persian and by June 2027 for the six other languages,
which depends on volunteers. The test with real users is also a condition for Advanced to leave preview. This takes the place, for 0.2.0, of the paragraph above that keeps an
unreviewed build of Advanced to identified testers.

## Consequences

- **The roadmap changes shape.** It lists features with their gates, and 1.0 is reached by the gates, not by a
  feature count. ROADMAP.md and DESIGN.md §13.2 point here.
- **Releases may come later.** Each gate costs time, people or outside help, and the project says so rather
  than shipping around them. A gate that cannot be met yet is named in the release's notes. It is never
  silently skipped.
- **The second key holder ties 1.0 to people as well as code.**
- **Two limits stay named.** A second human reviewer on every security change is not possible with one
  maintainer; the outside review before public release covers part of it. Hiding Advanced from other apps is not
  possible on stock Android (ADR 0041).

## How a user says that a finding is wrong (gate 7, 2026-12-28)

The pages of both editions that say what Datapavan found have one line, "Did Datapavan get something wrong?", and it opens one
page, "If Datapavan is wrong". The page says what helps the project, where to write, and from which phone not to.
**Datapavan hands nothing over.** It writes no report, opens no other app and copies nothing; no address on the page is a link.
The user writes, from wherever they choose, and says as much as they want to.

**Why so little.** The first design wrote a text with the app's name and handed it to the phone's mail app. Its audit found three
harms in that:
- [ADR 0016](0016-no-user-data.md), decision 4, allows a report the user sends only without the apps that the user installed. A
  report on a finding would name them, a circumvention tool among them.
- Opening a mail app from Datapavan can leave a trace on the phone before anything is sent, such as a draft. An answer weeks later is
  a new one, at a time that the person does not choose.
- An app's name and version are its maker's words, so a maker could write into the text.

**What holds:**
- The page names no app, no amount, no time and nothing that was found, and is the same from everywhere. So it stands under
  [ADR 0047](0047-profile-for-phones-that-may-be-searched.md)'s profile too.
- Its subject is Datapavan's mistake, never what may go on on the phone (ADR 0025): under a page on the microphone, "Is something
  wrong here?" would read as an alarm.
- Words of care stand above the address: someone whose phone or mail may be watched should not write from there, but from a device
  and a mail address that are both out of that person's reach, since an answer can come weeks later. The page says that the project
  cannot see who used the phone and cannot help in danger. They are safety texts under gate 4.
- The page gives the address its own rules (SECURITY.md): mail to it is not encrypted from end to end, and a mistake that could be used
  against people belongs in a mail and not in an issue. It names the page of the privacy policy that says what happens to such mail.
- One line can be selected by hand, for the project to know which Datapavan it was: the edition, its version and code, the number of
  the data pack in use and Android's version. Never the phone's maker or model.
- The address is the one that [SECURITY.md](../../SECURITY.md) and [REVIEW.md](../REVIEW.md) name, so a changed copy that shows
  another can be told.

**Where the line stands:** in both editions on an app's page, under the plan's card, on "Phone" and on "Is this copy genuine?"; in
Basic in the card on what is in use now; in Advanced in "Now" and on an app's history, before the apps and the connections, of which
there can be hundreds; on "Microphone" and "Cameras"; and in the names' section, under what is said of where names go. "Data use"
has it in both editions, since it names apps: how much each sent, and which were not opened for a long time. The widget, the tiles and the
notifications lead to "Now". Three places say what was found and have none of their own: the list "Apps", whose every row leads to an
app's page; and the guided check and the page on the phone's identity, each of which opens from a page that has it and leads back
there. The unit tests hold each page to its line by the page's own list of sections (`SayWrongPlacesTest`
in both parts, `SensorPageTest`), so that a page or a section added later comes by them.

**Back leads to where it was tapped,** since the reader comes back to quote what Datapavan said. The audit's pages keep what they had
read and the plan's session its card, which is read again where it had opened one of Android's pages. "Now", an app's history and the
sensor log's pages keep what they showed for as long as the page is on the screen over them; Home, a screen-off, a wipe or the profile
turned on takes it. Under the profile they keep nothing, as whenever they leave the screen: they read again, and the line comes back
into view, but numbers that the reader had stopped are gone. A rotation while that page is open does the same.

**The price:** fewer people will write than if a tap did it. The other parts of gate 7 are as they were: the test of the wording
with people who are not experts is not done.

## The speed budget of direct apps' names (W8, part 1, 2026-11-20)

Gate 7's "speed budget, measured per release" begins with the names of the apps that go directly
([ADR 0042](0042-dns-of-apps-that-go-directly.md)). Measured on 2026-11-20, on one residential network, warm, 30
public names, one connection per way kept open as Advanced keeps it (`scripts/dns-latency.py`, clients independent of
the app, endpoints and addresses from the data pack):

| Way | p50 | p95 |
|---|---|---|
| Plain DNS to the network's resolver (the baseline) | 45 ms | 230 ms |
| ODoH, Numa to Cloudflare (first default) | 147 ms | 171 ms |
| ODoH, crypto.sx on Fastly to dnscry.pt fra01 (second) | 135 ms | 282 ms |
| DoH to Cloudflare, the first target's operator | 146 ms | 203 ms |
| DoH to dnscry.pt fra01 | 123 ms | 128 ms |
| DoT presets: Cloudflare, Quad9 without blocking | 42, 57 ms | 145, 227 ms |

**The budget:** on the same network, the default way's warm p50 at most 150 ms above plain DNS's, and its p95 at
most 250 ms above it (measured: +102 ms and −59 ms), checked by `scripts/dns-latency.py` before each release that
carries Advanced (docs/RELEASE.md, step 3), which exits non-zero over the budget or when the default pair or plain DNS
does not answer; and Advanced's own cost of each way, where every server is a few milliseconds away (the DNS lab), in
the same form, against plain DNS timed in the same step: each way's p50 at most 100 ms above plain DNS's, its p95 at
most 250 ms above plain DNS's, and plain DNS's own p50 through Advanced at most 100 ms, held by `scripts/verify-dns.sh`
on CI's dns shard (below). The first query of a way opens its TLS connection: 250 to 300 ms on the internet for an
ODoH pair, which Android's cache and Advanced's own then hide for each name's time to live. Battery on a phone is W9's.

**How the lab holds it (2026-11-21).** An absolute bound over every exchange of the check, p50 at most 100 ms and
p95 at most 250 ms (measured on the Android 15 emulator over every exchange: ODoH 7 and 124 ms, DoH 2 and 7 ms,
DoT 1 and 5 ms), failed on CI about every other run (runs 44899858955, 44905337897, 44910873200 and 44910928225,
`docs/ci-flakes.md`): the p50 within, 11 to 23 ms, the p95 over, 301 to 542 ms, and the same build passing its rerun
at 57 to 122 ms. The engine keeps the last 256 durations of each carry for the whole check, a carry had 20 to 250 of
them, and so the "p95" was its largest one to three, which one stall of CI's emulator decided; and those stalls hold
every process on the emulator, not Advanced alone. So the check measures as the budget on real networks is written:

- **Only the step's own exchanges.** A debug build's command (`dns-times-clear`) clears the engine's durations before
  each way, after one lookup that opens the way's connection, since the budget on real networks is warm.
- **Enough of them.** The project's workload app looks up 100 fresh names of the way in one process, one after the
  other, so that the p95 of some 200 exchanges (an A and an AAAA question for each) is about its tenth largest.
- **A baseline from the same moments.** Each of those lookups is followed by one of a fresh local name under
  `home.arpa`, which only the network's resolver answers: plain DNS, through the network part's engine and the same Kotlin
  exchanger, without encryption (the lab's resolver answers NXDOMAIN, which the engine times as an answer: held by a
  unit test, and the check fails with fewer than 100 such exchanges). A stall of the emulator then falls on both
  carries alike.
- **The bounds.** Each way against plain DNS, as above, and plain DNS's p50 at most 100 ms, so that a slowness
  common to every carry still fails. The message gives both carries' figures. No retry.

It is not a looser budget: what is bounded is still Advanced's own cost of a way, its time above plain DNS's at the
same moments, by margins no wider than on real networks (100 ms on the p50, where they allow 150; 250 ms on the
p95), and an absolute bound stays, on plain DNS's p50. Measured on the Android 15 emulator (emulated x86_64, three
runs in a row, each on a freshly booted emulator; p50 and p95, plain DNS's in the same step in brackets): ODoH 10 to
11 and 49 to 52 ms (0 to 1 and 1 to 10 ms), DoH 1 and 3 to 7 ms (0 and 3 to 4 ms), DoT 0 to 1 and 2 to 9 ms (0 to 2
and 5 to 11 ms). A debug build whose engine waited 150 ms before each encrypted exchange, a local edit for this test
alone, failed the check at its first way: ODoH p50 154 ms and p95 200 ms, against plain DNS's 1 and 1 ms. The network part's
process spent 1 to 5 ms of CPU per lookup in the lab, the local lookups among them (15 to 24 ms as measured before,
when each lookup was a new start of the workload app).
