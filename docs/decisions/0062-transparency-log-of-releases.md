# 0062. The transparency log of releases: Sigsum, proofs delivered apart, checked on the phone with no network

- Status: Accepted (by the maintainer on 2026-12-15, «Yes, accept all», after their audit and the two choices of the same day)
- The release's number: what this record calls 0.2.2 is **0.3.0** since 2026-12-23 (the maintainer); 0.2.2 is now a small
  update that comes first and holds none of this ([DESIGN §13.3](../DESIGN.md#133-v030-behaviour)). The text below keeps the
  number of its day.
- Date: 2026-12-15
- Amended on 2026-12-26, for its build (BH9), after the build's design and its one audit: the section "Amended on
  2026-12-26" below, which decides over the text above it. The maintainer's own words that day, «بله، هر سه» ("yes, all
  three"), are for the three matters it names; the rest is what the audit settled.
- Decided by: the maintainer, 2026-11-30 (decision D3 of W9's part 4: Sigsum comes with 0.2.2, under a record that adds
  checking its proofs in the app and a monitor of the log), and 2026-12-13, on 0.2.2's plan (DESIGN §13.3): every
  recommendation taken, among them (the plan's decision 9) proofs delivered both as a file beside each release and in
  the next data pack, with ADR 0017 amended; the key that submits to the log kept offline beside ADR 0049's keys; the
  Sigsum project's maintained policy, its witnesses pinned in the app and replaceable by a signed data pack; the monitor
  as a scheduled CI job that opens an issue, the project's server as a second monitor later; a copy's own proof checked
  only once one has been delivered; Basic on Google Play left out, pointed to its code transparency. And on 2026-12-15,
  after this record's audit, «Yes, both»: the check from outside the copy (decision 5): each edition checks the other
  edition's installed APK against its proof, the computer route is published on the website, the Verifier's second
  phone is named among the checks that hold against changed code, and the self-check is a sign in ADR 0040's terms. This
  record was drafted with AI help.
- Builds on: ADRs [0024](0024-fake-copies-of-datapavan.md), [0040](0040-own-safety-in-an-untrusted-environment.md),
  [0049](0049-signing-keys-of-the-editions.md) (decision 6: one Sigsum entry for each file a user runs or the app reads)
  and [0057](0057-code-transparency-on-google-play.md).
- Amends (each change in the section "Amends", made in the amended texts on its acceptance, 2026-12-15): ADR
  [0043](0043-release-integrity-and-repository-controls.md) (decisions 2 and 6), ADR [0017](0017-data-pack-format.md) (a
  dataset of proofs, the pinned policies, decision 8's transparency, a second dependency), ADR 0049 (decisions 4 and 6,
  "What this does not decide"), ADR [0015](0015-dataset-licences.md) (decisions 2 and 7), DESIGN §8 (and §13.3's BH9,
  BH9's "done when", decision 5),
  [docs/RELEASE.md](../RELEASE.md), [docs/DATA-PACKS.md](../DATA-PACKS.md) and [PRIVACY.md](../../PRIVACY.md).

## Context

ADR 0043 decision 2 publishes the hash of each release and each data pack to a Sigsum log, so that a build or a pack
made for a few people shows up, or fails to verify. ADR 0049 decision 6 asks for one entry for each file a user runs or
the app reads: each APK, the data pack and the release notes. Neither said who holds the key that submits, how a phone
learns that its copy is in the log, or who watches the log. 0.2.0 and 0.2.1 shipped without it; DESIGN §13.3's BH9
brings it in 0.2.2.

**What Sigsum is** (sources at the end, read on 2026-12-15):
- A submitter signs a checksum with an Ed25519 key and submits it to a log; the log returns a proof. The checksum is
  `H(message)`, and for a file the message is `H(file)`, with H SHA-256 (Sigsum's proof specification, version 2).
- The proof is plain text in three blocks: the log's key hash and the leaf (the submitter's key hash and signature); a
  tree head (its size, root hash, the log's signature, and one or more witnesses' cosignatures, each with a timestamp);
  and the inclusion proof (the leaf's index and the hashes along its path).
- A verifier checks, with no network: the leaf's signature by a submitter key it knows, the log's signature by a log key
  it knows, enough witnesses' cosignatures by its policy, and the inclusion of the leaf in the tree head. Witnesses
  cosign only a tree head consistent with the ones they saw before, which is what stops a log from showing one
  history to one phone and another to the rest.
- A policy lists the known logs and witnesses and a quorum rule. `sigsum-generic-2025-1`, in sigsum-go since v0.13.0
  (2025-12-08), is "the first builtin policy that uses production logs and witnesses": two logs, `seasalp.glasklar.is`
  and `ginkgo.tlog.mullvad.net`, and three witnesses, `witness.glasklar.is`, `witness.mullvad.net` and
  `tillitis.se/tillitis-witness-1`, with a quorum of two of the three. New generic policies are added beside it, not in
  its place.
- `sigsum-submit -k` can sign requests alone, and submit them later from another computer. Logs may limit submissions
  by a token whose key is published in a DNS TXT record under the domain's `_sigsum_v1` label.
- sigsum-go is under the BSD 2-Clause licence.

**The circularity.** A proof covers a file's checksum, so it cannot travel inside the file it proves: putting it in the
APK changes the APK, and in the APK Signing Block it changes the SHA-256 that `scripts/compare-hashes.py` and F-Droid's
reproducible check compare (ADR 0043, decision 1). The data pack inside an APK, and a pack's own header, have the same
circularity.

**What a phone can check of itself.** Datapavan's copies from GitHub, the website and Obtainium are the bytes the
project signed and published, and so are F-Droid's: its recipes publish the project's own APK once F-Droid's build
matches it (`Binaries:` and `AllowedAPKSigningKeys` in `docs/fdroid/`). An app can read its own installed APK
(`ApplicationInfo.sourceDir`) and hash it; whether Android keeps the installed file byte for byte as installed, on every
version and maker, is checked by BH9's tests [unverified]. Basic on Google Play is built and signed by Google from the
project's bundle (ADR 0031), so its bytes are not the logged ones.

## Decision

### 1. What is logged

For each release, the files of the tag that a user runs or the app reads (ADR 0049, decision 6): each edition's signed
APK, the data pack, and `notes.txt`; and each data pack published between releases. Each is logged **before it is
published**: a file is published only with its proof. Never logged: debug builds, release candidates that are never
published, and Basic on Google Play's APKs, which are Google's (decision 6). A withdrawn release's entries stay in the
log, as every entry does; the project's list of releases (decision 5) marks them withdrawn.

### 2. The key that submits

- **An Ed25519 key of its own, made offline** in the signing ceremony's system, kept on Basic's key stick beside the
  data-signing and release-notes keys, and in ADR 0049's backup sticks of every key (decision 4 since 2026-12-05). Never
  an APK key, the data-signing key or the code transparency key; never on an online computer; CI and AI assistants never
  touch it. Its public key and its fingerprint are published where ADR 0049 publishes the others, and pinned in both
  editions.
- **Signed offline, submitted online.** At each signing ceremony, after the APKs are signed, the offline system signs
  one request for each file of decision 1 (`sigsum-submit -k`, which signs only); the requests leave on the medium the
  signed files leave on, and an online computer submits them and collects the proofs. A signature is public, so carrying
  it out exposes nothing. A stolen CI token or a compromised development computer cannot then log a checksum under the
  project's key; with the key in CI, it could, and the phones would accept its proof.
- **A rate-limit token,** if the policy's logs ask for one: a separate key used for nothing else, kept on the computer
  that submits, its public key in a TXT record under `_sigsum_v1.datapavan.org`. It can only spend the project's share of
  a log's submissions, never log anything, since every leaf needs the submit key. Whether the logs ask for it is checked
  before the first ceremony.
- **Pinned in the app's code, changed only by an app release.** The submit key is a constant of each edition's build,
  never a dataset: no data pack can add, replace or revoke it. A pack signed by the data key could otherwise make phones
  trust a submit key of its signer's own, unseen by the monitor, which reads entries under the keys it knows.
- **One stick holds it with other keys,** said plainly: Basic's key stick holds the submit key beside Basic's APK key,
  the data-signing key and the release-notes key (ADR 0049, decision 4), and each backup stick holds them all. Whoever
  takes that stick and its passphrases can sign a Basic APK and log it under the project's submit key, and the phones
  would accept its proof. Transparency still catches it, only because every leaf is public and watched: the monitor
  (decision 7) sees the entry and opens an issue. It does not prevent it.
- **Its loss or theft:** a stolen submit key can log checksums under the project's name; the monitor sees each one, and
  an entry the project did not make is ADR 0049 decision 3's sign of a compromise. The key is replaced by a new one, made
  offline as above, published with its date and pinned in the next release of both editions. That release also lists,
  in its code, the SHA-256 of each file the project logged under the old key that it still accepts; any other proof under
  the old key fails. Until a phone updates, it still accepts the old key's proofs, as it still accepts an update signed
  with a leaked APK key (DESIGN §8.2, A15): the race the monitor's issue starts.

### 3. The policy, pinned

Both editions pin `sigsum-generic-2025-1` as the Sigsum project vetted it: its two logs, its three witnesses and its
quorum of two of three, as a dataset of the data pack (`data/transparency/policy`), so that it rides in the APK's own
payload under the APK's signature. An imported pack may replace it, as a **trust change** that the app shows change by
change before it is taken, as it shows a changed key or root today (DESIGN §8.2, A10), and the user may keep the policy
in use. A pack is the way to follow the Sigsum project's next generic policy, or to drop a log or witness that stops.
Since the data-signing key shares a stick with the submit key (decision 2), a pack signed by whoever holds that stick
could bring a policy of logs and witnesses of their own, where the monitor does not read; the trust change shown before
it is taken, which the user may refuse, is then the guard, as it is for a new data-signing key today.

**Each policy is kept by its name.** Sigsum gives each new generic policy a new name and leaves the old one unchanged
(its policy maintenance document), and a proof is cosigned under the policy of its time. So the app keeps every policy
it was given, by name; the proofs dataset (decision 4) records for each proof the policy it was collected under; and a
proof is checked against that policy, so that an earlier release's valid proof does not fail once a later policy is
pinned. A pack may add a policy (a trust change) or mark one no longer accepted for new proofs; it never alters a
named one.

### 4. How a proof reaches the phone, apart from the file it proves

Both ways, so that neither waits for the other:
- **A proof file beside each published file:** `<file>.proof`, Sigsum's plain text, in the tag's assets and on the
  website. It is not listed in `SHA256SUMS`, which is written on the offline system before any proof exists (ADR
  0049, decision 6); a proof needs no sums, since the log's and the witnesses' signatures authenticate it. On the page "Is this copy genuine?" (ADR 0024, ADR 0040), the user can import it
  from the documents screen, which needs no permission; Basic has no internet and needs none for this.
- **In a later data pack:** a dataset of proofs, `data/transparency/proofs`, one text file holding, for each logged file
  of the releases and packs before it, the file's name, its SHA-256, the policy's name it was collected under, and its
  proof. A pack carries the proofs of every
  file published before it, back two years (the maintainer, 2026-12-15), a bound the dataset's `SOURCE` states,
  never its own. So the APK of release N carries, in its own payload, the proofs of the releases before N; the proof of
  N itself arrives with the next pack the user imports (a pack published between releases, or release N+1's), or as
  N's proof file.

### 5. How both editions check, with no network

On "Is this copy genuine?", in each edition:
- **This copy, as a sign:** the app hashes its own installed APK, then, given a proof for that hash (imported, or in an
  imported pack's proofs), checks it as Sigsum's specification sets: the leaf's signature by the pinned submit key over
  `H(H(file))`; the tree head's signature by a key of the policy the proof names; the cosignatures of at least two of
  that policy's three witnesses; and the leaf's inclusion. The page says the result in plain words, as one of ADR 0040
  decision 4's signs about the app's own copy, "never as proof": "A sign that this copy's bytes are in the public log of
  Datapavan's releases: signed by the project's key, and seen by two independent witnesses by [date]". The date is the
  time by which the quorum had cosigned: of the valid cosignatures, the second earliest, since only then had two
  witnesses seen the log. **Until a proof for this copy has arrived, it says that none has,** and how to get one: the
  proof file beside the release, or a later pack.
- **Why it is a sign and not a proof** (this record's audit, major 3): the copy checks itself. A copy built for a few
  people and signed with a leaked APK key (DESIGN §8.2, A15) runs its own code, which decides what this page says, so it
  can show a pass whatever its bytes are. The check does catch a copy whose code is honest and whose bytes differ, such
  as a targeted build that changed only its bundled data. What holds against changed code is a check from outside the
  copy: the APK pulled from the phone (`adb shell pm path`, then `adb pull`) and checked with `sigsum-verify`, the
  project's key and the policy on a computer, as anyone can today; and, once it is built, the Verifier's second phone (ADR
  0040, decision 6).
- **The other edition, from outside** (the maintainer, 2026-12-15). Each edition also hashes the other edition's
  installed APK (`ApplicationInfo.sourceDir`, which each can read with the package visibility it already has) and checks
  it against that APK's proof, the same way: Basic checks Advanced, as ADR 0045 decision 2 already has it check
  Advanced from outside, and Advanced checks Basic; Basic on Google Play checks Advanced. The two editions are signed
  with separate keys (ADR 0049), so a copy changed and signed with one edition's leaked key cannot write the other
  edition's verdict about it. The other edition's page says the result as a fact about that app, with its date as
  above; until the other edition's proof has arrived (its own proof file, or a pack that carries it), it says that
  none has. With one edition installed, the page says that the check from outside needs the other edition, the
  computer or the Verifier.
- **The computer route, on the website:** a page says how to pull the APK from the phone and check it with
  `sigsum-verify`, the project's submit key and the policy, step by step, the check that holds for a user with one
  edition.
- **The data pack in use:** a pack the user imported is checked the same way against its own proof, from a proof file
  or from a later pack's proofs. The APK's own payload needs none: the APK's proof covers it.
- **What a pass says, and does not:** that these exact bytes were published in the open, where anyone can see them and
  the monitor watches; not that the release is good, nor that it is the newest. When an imported pack carries the proofs
  of this copy's version and none of them is for this copy's bytes, the page says so, calmly, as a sign that the copy may
  have been made for a few people.
- **The reader is hostile input:** a proof is parsed before anything about it is verified, so it is read in the isolated
  `:parser` process with the other hostile parsers (ADR 0045, decision 9), which holds none of the app's permissions and
  hands back only the verdict and the date. It parses in the engine's Rust (`core/engine`), with `unsafe` forbidden,
  fuzzed with the other parsers, its signatures by `ed25519-compact` (ADR 0017) and SHA-256 by RustCrypto's `sha2`. That
  is a second dependency of Basic's native library, which has had one (ADR 0017's Consequences): `sha2` is already in the
  workspace's lock for the network part and under ADR 0044's review, and keeping the Merkle path's hashing beside the
  signatures in Rust spares a crossing of the JNI boundary for each node, where Kotlin's `MessageDigest` would need no
  dependency; `cargo deny` checks it as any other, and it is no network crate, so Basic's rule holds (ADR 0045, decision
  9).
- **What is kept:** an imported proof file is kept in app-private storage beside the imported packs, so that the check
  need not be imported again; it says only which version of the app is installed, which the phone shows anyway. Under
  the profile it is kept, as data packs are (ADR 0047, decision 3), and wipes keep it as they keep packs. A proof altered by one byte, one signed by another key, one for other bytes, one with one witness only,
  and one whose inclusion path is cut all fail in a test, and every verdict is compared with `sigsum-verify`'s on the
  same proofs, valid and altered.
- **Debug builds** pin Sigsum's test policy (`sigsum-test1-2025`) and a test submit key from `scripts/testdata`, so the
  check runs end to end on emulators in CI; release builds never contain them (as ADR 0017, decision 7).

### 6. Basic on Google Play

Its bytes are Google's, so no Sigsum check of its own APK: its page says so, plainly, and points to its code
transparency file (ADR 0057), which proves its code files, not the whole APK. It still checks an imported pack's proof,
since packs are the project's bytes.

### 7. The monitor

- **A scheduled CI job,** daily, reads every log of every policy the app has pinned for entries under every submit key
  ever pinned (`sigsum-monitor`, or the same reads), and compares each entry's checksum with the project's list of what it published:
  `transparency/published.tsv` in the repository, one row per logged file (name, SHA-256, release or pack, date, and
  whether withdrawn), written in a commit made after the signing and before the submission, since the tag is pushed
  before signing (DESIGN §8.2, A12) and the signed files' hashes exist only after it, and checked in RELEASE.md's steps
  against the tag's `SHA256SUMS`; so the monitor never meets the project's own entry before its row. **An entry not in the list opens an issue** at once, and is handled as ADR 0049 decision 3's suspected
  compromise. The job keeps where it stopped in each log, and a read that fails is retried and, after a day, opens an
  issue of its own, so that a silent monitor is seen.
- **The project's server as a second monitor after 0.2.2,** so that one compromised account cannot silence both; a
  monitor run by an outside party is invited.
- **Anyone can monitor:** the submit key and the list are public, and the website says how.

## Amends

1. **ADR 0043,** decision 2, becomes: "**A public transparency log.** The hash of each release's files that a user runs
   or the app reads, and of each data pack, is logged to Sigsum before it is published, under a submit key kept offline;
   each file's proof is published beside it, and later packs carry the proofs of the files before them; both editions
   check a proof with no network against keys pinned in the app, and a monitor reports any entry the project did not
   publish ([ADR 0062](0062-transparency-log-of-releases.md))." Decision 6's list of code for the outside reviewer gains
   "Sigsum proofs and their check". Its Consequences' "Sigsum and provenance add public
   records" adds: "and a TXT record under `_sigsum_v1.datapavan.org` if the logs ask for a rate-limit token".
2. **ADR 0017:**
   - decision 2 is unchanged (the pack's format keeps its version 1: proofs and the policy are datasets, not header
     lines);
   - decision 8's "small form of transparency" (fingerprints published and shown) adds: "and every pack is logged to
     Sigsum; a pack's proof reaches the phone in a later pack or as a file (ADR 0062)";
   - a new rule beside decision 5: the transparency policies (`transparency/policy`, each kept by its name) are a
     trusted setting, and an imported pack that adds one or marks one no longer accepted makes a trust change shown
     before it is taken; a pack never changes the submit key, which only an app release does, and never carries its own
     proof;
   - its Consequences' "The engine has its first dependency" gains: "`sha2` is its second, for the transparency proofs
     (ADR 0062)".
3. **ADR 0049,** "What this does not decide": the line "The key that signs Sigsum entries, which ADR 0043's build decides"
   is replaced by "The key that signs Sigsum entries: ADR 0062, an Ed25519 key on Basic's key stick and in the backups";
   decision 4's list of what Basic's key stick holds adds it, with the sentence that one stick's theft gives the APK key,
   the data key and the submit key together; decision 6's "One `SHA256SUMS` lists every file of the tag except itself"
   adds "and the proofs, which are added after signing and authenticated by their own signatures (ADR 0062)", and its
   Sigsum bullet links ADR 0062.
4. **DESIGN §8.1,** the release keys' row adds "the Sigsum submit key"; the channels' row adds the proof files, the
   published list and the monitor. **§8.2:** A10 adds to its mitigation "a proof of each published file in a public log,
   checked on the phone once delivered (ADR 0062)", and to its limit "a copy checked before its proof arrives is only as
   good as its channel; Basic on Play is not checked"; A12 adds "a build made for a few people and signed would have no
   proof unless it is logged, where the monitor sees it". A14 lists proofs among the parsed input.
5. **docs/RELEASE.md:** "Once" gains the submit key's making and pinning and, if needed, the rate-limit token and its TXT
   record; "Every release" gains, after signing, the requests signed offline, `published.tsv` written in a commit before
   the submission, the submission, the proofs checked with `sigsum-verify` and published beside the files, and
   publishing only after both proofs and files are in place.
6. **docs/DATA-PACKS.md:** the two datasets, `transparency/policy` and `transparency/proofs`, and that a pack is logged
   before it is published.
7. **PRIVACY.md:** both editions read their own APK and the other edition's, where it is installed, to hash them, and read proofs and packs the user imports, with no
   network; an imported proof is kept beside the packs, under the profile too; nothing is sent.
8. **ADR 0015:** decision 7's record of datasets gains `transparency/policy`, copied from sigsum-go's builtin policy
   under the BSD 2-Clause licence, whose notice travels with it in its `LICENSE` and SPDX line, and
   `transparency/proofs`, the project's own compilation under CC0 (decision 2's list gains it); whether the logs state
   terms for the tree heads and signatures the proofs repeat is checked before it ships [unverified].
9. **DESIGN §13.3's BH9,** "Both editions check, with no network, a proof they are given against the checksum of their
   own installed APK or of the pack they import", becomes: "Each edition checks, with no network, a proof it is given
   against the checksum of the other edition's installed APK, where it is installed, and of the pack it imports, and
   says the result; its check of its own APK is shown as a sign (ADR 0040). Basic on Google Play checks Advanced's.
   The website says how to check an APK pulled from the phone with `sigsum-verify`, and the Verifier's second phone is
   named among the checks that hold against changed code (ADR 0062)." Its test adds a proof for the other edition's
   bytes that fails against a changed copy of it.
10. **The website** gains the page of the computer route (decision 5).

## Against the field, and the verdict

| Reference | What it does |
|---|---|
| Pixel Binary Transparency | Logs each Pixel factory image's build fingerprint and VBMeta digest; a Pixel owner extracts those from an image and looks for them in the log, per [Google's page](https://developers.google.com/android/binary_transparency/pixel_overview), read 2026-12-15; no check by an app on the phone is described there |
| F-Droid's binary transparency log | A git-based record of the repository's signed indexes, so that anyone can check that a file they got was publicly released (F-Droid's "All our APIs" page, by search on 2026-12-15) |
| Sigsum's own tools | `sigsum-verify` checks a proof offline on a computer |

**Verdict: S-tier, above the field,** on the check from outside the copy. The log, the offline submit key, the witnesses
and the monitor are at the field's standard, and the monitor is what catches a targeted build signed with a stolen key.
On the phone, each edition checks the other's installed APK offline against its proof, under the other edition's key,
which none of the references read does on the phone; the computer route and, once built, the Verifier's second phone
cover a user with one edition and what no check on the same phone can reach. A copy's check of itself stays a sign: it
catches a copy with honest code and changed bytes, not a copy with changed code. Basic on Google Play's own APK is
outside the check, and says so; it still checks Advanced's. **No frontier research is needed:** Sigsum,
witnessing and monitoring are documented practice; the work is the build and the ceremony's steps.

## Settled by the maintainer on 2026-12-15

With the acceptance («Yes, accept all»):
- **Proofs in a pack reach back two years** (decision 4).
- **The TXT record under `_sigsum_v1.datapavan.org`** is the maintainer's to add, checked against the policy's two logs
  before the first ceremony (decision 2).
- **The second monitor, on the project's server,** comes after 0.2.2; a monitor run by an outside party is invited, and
  the website says how (decision 7).

## Amended on 2026-12-26

BH9's design read Sigsum's texts and code again (sigsum-go v1.0.0), and its audit found one critical fault and five major
ones in it. What follows is as the audit has it, and as it is built.

**By the maintainer:**
- **Sigsum's own tools** (`sigsum-verify`, `sigsum-submit`, and `sigsum-c-verify` by another hand) are Debian's packages:
  installed on the project's computer, and fetched by a weekly CI job, held to their SHA-256.
- **When the submit key is made:** in boots of its own, after 0.2.2 is signed and before 0.3.0's tag.
- **An urgent repair while no log answers** may go out after six hours without its proof, at the maintainer's word each
  time, for a flaw that is being used. The proof must exist before the next data pack is built. Every other release waits.

**Decision 2, the requests.** The submit key is a `signify` key with a passphrase, and `signify` signs each request offline:
56 bytes, the text `sigsum.org/v1/tree-leaf`, a zero byte and the checksum. `sigsum-submit` checks each request again before it
sends it. The other way, `sigsum-submit -k`, would bring a new program to the offline system, and a key that is unencrypted
or behind an agent.

**Decision 3, the policies.**
- A named policy's bytes never change: where the APK and a pack differ, the APK's are used. Its end can only come earlier:
  the earlier `until` of the two counts. A pack cannot drop a policy the APK holds. An `until` serves a policy that is
  replaced; where its witnesses' keys were stolen, the thief writes the time too, and only an app release that drops the
  policy helps.
- Under a policy with an `until`, a proof passes only if the time at which its quorum was complete is not after that day.
- A policy that fewer than two witnesses could meet is refused, whatever its form.
- The files are `transparency/policy-<name>.txt`, listed in `transparency/policies.tsv`.

**Decision 4, the proofs.**
- The pack's list is `transparency/proofs.txt`. In it a proof keeps only its policy's witnesses' lines, which every
  verifier still takes, and so does the published `.proof` file: a log with over 64 cosignatures would otherwise make a new
  proof unreadable for an older version. The list holds the files that were published or withdrawn, and
  `scripts/check-published.py` refuses a pack whose list lacks one of its two years.
- One file for a release, `datapavan-<version>.proofs`, in the list's form, is published beside the `.proof` files, so that
  one import serves both editions and the pack. Its names and hashes are signed by nobody, so it can only confirm, never
  warn.

**Decision 5, the check on the phone.**
- **A copy with other parts is never confirmed.** The project publishes one APK for each edition, so a genuine copy has no
  split. Android lets a split be added to an installed app under the same package, version code and signing key; its code
  runs in the app, and `base.apk` stays as published, byte for byte. So whoever holds a leaked APK key, without the submit
  key, could have been told "genuine". Before any verdict on a copy its parts are read, with the hash and again after it;
  with a split nothing is confirmed, whatever the proof says.
- **What a pass says:** "A sign that this copy is in the public record of releases. The entry for its bytes is signed with the
  project's key, and two witnesses outside the project had seen it by [date]", and under every pass, the other edition's and
  the pack's too: "This does not say that the version is safe, or that it is the newest." The record shows that the bytes were
  entered and seen, not that the project published them. "Witnesses outside the project", in the place of "independent
  witnesses": Glasklar, Mullvad VPN and Tillitis share funders and one country, which `/check/` says.
- **The date** is the time at which the policy's quorum was first complete, its valid cosignatures taken by time: for two of
  three the second earliest, as before, and right for nested groups too. A time outside 2026 to 2099 counts for the quorum
  and is not told.
- **The policy.** A proof does not name its policy: a file imported alone is tried under each policy held that knows its log,
  the last row of the table first; a record of the pack's list names its own, and is tried under that one alone.
- **A state "not in the list".** Where the signed data in use lists releases of an edition older and newer than the installed
  one, and not that one, the page says so. Another signing key, another part, a version name the project does not use, and a
  version before 0.3.0 each have words of their own.
- **A key the project stopped using** counts for the files listed with it in the app's code alone.
- **The reader's process** is an isolated one of its own, started for this and ended with it: the parsers' process has just
  read the other edition's APK, and one that a crafted copy subverted could answer for itself. The app checks the range of
  every number that comes back.
- **`sha2` is not one crate** but brings seven more with it: `digest`, `block-buffer`, `crypto-common`, `hybrid-array`,
  `typenum`, `cpufeatures` and, on arm64, `libc`. All are in the network part, and reviewed there.
- **Debug builds** trust a made-up log of the project's own with public, thrown-away keys, in the place of Sigsum's test log:
  CI makes a proof for each new APK with no network. `verifyApkRelease` fails for a release that holds either.
- **Three readings,** by different hands, of each vector: the engine's, `sigsum-verify` (Go) and `sigsum-c-verify` (C), and a
  fourth of the project's own in Python with OpenSSL. They differ on purpose where the vectors' tables say so; one difference
  to know: the engine takes a signature whose R was moved by a point of small order, which only the key's holder can make,
  and the others do not.

**Decision 7, the list and the monitor.**
- `log-submit.sh --submit` runs in step 8, after every check of step 7 has passed, and asks for its record. A row's state is
  `published`, `withdrawn` (published, then taken back), `unpublished` (logged, never published) or `unsent` (never
  submitted). For the monitor the first three are known entries; an entry for an `unsent` row is a finding, and only
  `published` and `withdrawn` rows are looked for in the logs. The phone's list holds `published` and `withdrawn` alone. A
  release signed a second time gets new rows; no row is ever deleted. An edition's published versions only go up, which
  `check-published.py` holds: a phone calls a version between the oldest and the newest on its list, and not on it, none of the
  project's, so a lower one published after a higher one would be warned about on every phone whose list is older.
- **The monitor is the project's own small program** (`scripts/log-monitor.py`), not `sigsum-monitor`: it reads every entry
  and works the signed root out of them, so that it needs no other proof that it saw them all. Four times a day. Its place is
  `transparency/watch.tsv`, moved by a commit with each release; once a week it reads from the first entry, so that a changed
  place steps over nothing.
- **What counts as told.** An issue counts as opened only if its author is the workflow's own bot account; titles, labels and
  the state of others' issues count for nothing. One run opens at most one issue for each kind of finding, with the first 20
  entries and the number of the rest; later runs add a comment to the bot's open issue, and a new entry after it was closed
  opens a new one. Each entry says one of: *signature valid* (the key was used: ADR 0049's suspected compromise); *not valid
  by OpenSSL* (a faulty log, or the difference above, which a phone may accept: looked at the same day, no public notice
  before that). The issue names the maintainer's account, so that a mail goes out.
- **Its silence is seen elsewhere:** it rewrites one issue with its last whole run and the number of known entries, and CI's
  weekly run fails when that is older than three days.

**The verdict, corrected.** "None of the references read does on the phone" was not true of proofs on a phone as such: since
2026-09-17 Mullvad's app checks its relay list against a Sigsum log, on Android too. What was found nowhere is an app that
checks a sibling's installed APK offline against a public log. Against whom it helps: a thief of Advanced's key, yes, since
no proof can fit their copy, but the person learns it only by importing the proof, or one release later; a thief of Basic's
stick, which holds the submit key too, only by the monitor; a computer that changed the code before signing, not at all,
which is what the three builders are for.

## Consequences

- **The signing ceremony gains a step** (the requests) and a key; publishing waits for the proofs, about ten seconds a
  file by Sigsum's guide, which measured it on its test policy, not the production logs, and a release waits for them when they do not.
- **A public record per file,** naming no person, as ADR 0043 already accepts.
- **A user who never imports a proof or a pack is not checked:** the page says that no proof has arrived. The check from
  outside needs both editions installed, or the computer, or the Verifier once built. The check is a
  user's to ask for, as every other check of the copy's genuineness is.
- **A dependence on two logs and three witnesses run by others,** which a pack can add to or retire, as a trust change; a log that stops leaves
  its past proofs valid, since they are checked offline.
- **New parsers and datasets,** fuzzed and tested, in both editions; the engine gains `sha2`, reviewed already.

## Sources

Read on 2026-12-15: Sigsum, "Getting started", https://www.sigsum.org/getting-started/; sigsum-go's proof format,
https://git.glasklar.is/sigsum/core/sigsum-go/-/raw/main/doc/sigsum-proof.md; its policy format,
https://git.glasklar.is/sigsum/core/sigsum-go/-/raw/main/doc/policy.md; its tools,
https://git.glasklar.is/sigsum/core/sigsum-go/-/raw/main/doc/tools.md; the builtin policy,
https://git.glasklar.is/sigsum/core/sigsum-go/-/raw/main/pkg/policy/builtin/sigsum-generic-2025-1.builtin-policy; the
v0.13.0 announcement, https://lists.sigsum.org/mailman3/hyperkitty/list/sigsum-announce@lists.sigsum.org/2025/12/; the
licence, https://git.glasklar.is/sigsum/core/sigsum-go/-/raw/main/LICENSE. Google, "Pixel Binary Transparency",
https://developers.google.com/android/binary_transparency/pixel_overview. F-Droid, "All our APIs",
https://f-droid.org/en/docs/All_our_APIs/ (by search). This repository: `docs/fdroid/`, ADRs 0017, 0031, 0043, 0049 and
0057.
