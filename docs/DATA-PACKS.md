# Data packs

Datapavan Basic has no network permission, and Datapavan Advanced uses its own only for apps' traffic and to look
up names, so Datapavan's data reaches the phone in two ways only: inside the APK, and in **data packs** that the user
imports as files. A pack holds every dataset under [`data/`](../data): the εxodus tracker signatures, the attestation
roots and revocation list, and the project's own lists, such as the official signing certificates of apps, the table
of tools and the table of trackers to block. Each dataset keeps its `LICENSE` and `SOURCE` files.

Every pack is signed with the project's data-signing key. Anyone can get a pack from the release page with
any browser, from a mirror, or from another phone over Bluetooth, a messenger or a USB stick, and the
phone still knows whether the project made it. The reasons are in [ADR 0015](decisions/0015-dataset-licences.md)
(decision 11), and the format and trust rules are decided in
[ADR 0017](decisions/0017-data-pack-format.md).

## Format

A pack is a file in the **embedded-signature format of OpenBSD's `signify`**, the format that
`signify -S -e` writes:

```
untrusted comment: verify with datapavan-data.pub
RWSaKiYnaFJUiXmnLJxTebUYXxhrpLboOAb9haqCTHF8afIDvkT00q+m2bIesJul5wlDiVT2/BGHYLBvnd39jCotIHt9qL6W0gE=
datapavan-data-pack 1
sequence 2
date 2026-10-30
key RWSaKiYnaFJUifZRfEPxHyXNGoBK8ZRt44B2pqafPP6DCPmmnxA7fyPR
file exodus/LICENSE 1209
file exodus/SOURCE 418
file exodus/trackers.tsv 48463
end
<the bytes of each file, in the order listed, with nothing between them>
```

- **Line 1** is a comment that nothing checks.
- **Line 2** is base64 of `Ed`, the eight-byte number of the signing key, and the 64-byte Ed25519 signature
  over everything after line 2: the **payload**.
- **The payload** starts with a header of text lines, each ending in `\n` and in this order:
  - `datapavan-data-pack 1`, the format and its version;
  - `sequence N`, a number from 1 to 2³¹−1 that is raised by one for every published pack;
  - `date YYYY-MM-DD`, the day the pack was made;
  - `key K` lines, the public keys that may sign later packs (the second line of a `signify` public key
    file), at most 16;
  - `revoked K` lines, keys that must no longer be trusted, at most 16;
  - `file PATH SIZE` lines, at most 256, with paths in strictly ascending byte order;
  - `end`.

  The files follow the header, and their sizes must add up to the rest of the payload exactly.

The reader is strict, so every pack has one canonical form:
- Numbers have no leading zeros.
- Base64 has no spare bits.
- A path is plain names of letters, digits, `.`, `_` and `-`, separated by `/`, at most 128 bytes. No
  name is empty or starts with `.`.
- The header is at most 64 KiB and the whole pack at most 32 MiB.

Anything else is refused. A pack in a later format (`datapavan-data-pack 2`) is refused with a message
that a newer version of the app is needed.

The **APK's own copy** is the bare payload, `assets/data/bundled.payload`, which the APK's signature
already covers. `BundledDataTask` in `android/app/build.gradle.kts` builds it from `data/`. The header
values come from [`data/PACK`](../data/PACK), and files are sorted by path, so the same data always gives
the same bytes.

## The transparency datasets

From 0.3.0 ([ADR 0062](decisions/0062-transparency-log-of-releases.md), built in DESIGN §13.3's BH9), every pack is
logged to Sigsum before it is published, and two datasets serve the check of proofs on the phone; the format keeps its
version 1:
- **`transparency/policy-<name>.txt`:** the Sigsum project's vetted trust policies, each kept by its name (first
  `sigsum-generic-2025-1`), under the BSD 2-Clause licence of sigsum-go, from which they are copied byte for byte.
  **`transparency/policies.tsv`** lists them, oldest first: the name, the file's SHA-256, and the last day on which a proof
  made under it counts, or `-`. A named policy never changes: where a pack and the APK differ, the APK's file is used.
  An end can only come earlier, and a pack cannot drop a policy that the APK holds. A pack that changes which policies
  are held, or until when, makes a trust change that the app shows before it is taken.
- **`transparency/proofs.txt`:** for each file the project published in the two years before the pack, its name, its
  SHA-256, the policy it was logged under and its proof, CC0. A proof keeps only the lines of its policy's witnesses
  there; the whole one is in `transparency/proofs/`. `scripts/check-published.py --write` writes the list from
  `transparency/published.tsv`, and the repository's checks refuse one that lacks a published file. A pack never carries
  its own proof; its proof comes in a later pack, or as the file beside it.

  ```
  datapavan-proofs 1
  file datapavan-basic-0.3.0.apk <SHA-256> sigsum-generic-2025-1 2512
  <the 2512 bytes of its proof>
  end
  ```

  Names stand in strictly ascending order and no SHA-256 twice; at most 1,024 files, 16 KiB a proof and 4 MiB in all.
  The same form, `datapavan-<version>.proofs`, is published beside a release's files.

A pack never changes the Sigsum submit key: only an app release does.

## How the app checks a pack

The Rust engine (`core/engine/src/datapack.rs`) reads every pack, and it is fuzzed like the other parsers.
The signature library is also tested against Project Wycheproof's Ed25519 vectors
(`core/engine/testdata/wycheproof`).
1. **Signature first.** It finds the trusted keys whose number matches the signature's, and checks the
   Ed25519 signature over the whole payload (the `ed25519-compact` crate). Nothing in the payload is read
   until the signature matches.
2. **Then the header**, by the rules above.
3. **Then the app's rules** (`DataPackRules` in the app):
   - The pack must be newer than the one in use. An old pack with known errors cannot be brought back,
     and replaying a pack changes nothing.
   - **Dated lists.** A pack that holds the attestation dataset must date it: its `SOURCE` needs a
     `retrieved:` line that starts with a date, since the app shows the age of the list of revoked keys and
     warns when it is old (ADR 0040); otherwise the pack is refused with "This pack does not say when its
     list of revoked keys was made". The date must also be no later than the pack's own `date`, since no
     pack holds data fetched after it was made, and a later date would keep the list fresh for ever;
     otherwise the pack is refused with "This pack dates its list of revoked keys after the day the pack
     itself was made". The build of a pack to publish holds every dataset to this (below), so a pack the
     project publishes is never refused for it.
   - **Trusted keys** are those named by the APK's pack (the pinned keys) and by the imported pack in
     use, minus every key either one revokes.
   - For each imported pack the app records its **chain**: the key that signed it and the keys that
     introduced that key, back to a pinned one.

**Fingerprint.** The *Data sources* screen shows the SHA-256 of the payload in use. The same fingerprint
is published with every pack, and anyone can compute it: `tail -n +3 datapavan-data-N.pack | sha256sum`.
A pack that someone signed with a stolen key and gave to a few people matches no published fingerprint.

**A pack that changes trust** (W9's threat model's fixes, M10; the audit's J13). A good signature says only that
the pack was signed with the data key: whoever holds that key could make one that changes what the app trusts. So
an import is three steps (`DataPackStore.verify`, then the screen's warning, then `DataPackStore.write`): the pack is
checked as above, then compared, file by file as the app reads them (the imported pack's file, else the APK's), with
the data in use (`datapack/TrustChanges.kt`), and before it is taken the *Data sources* screen says, each in its own
words, whether it:
- changes any file of `odoh/` (the relays, the targets, their keys, and the operator, person, jurisdiction and
  network facts the pair rule reads), in Datapavan Advanced only, since Basic never resolves a name;
- changes any file of `dns-presets/` (each DoH and DoT service's endpoint, bootstrap addresses and pins, and what the
  network screen says of it), in Datapavan Advanced only: a preset the user chose sees their address and every name
  their apps look up through it (the threat model's fixes, review O J1);
- changes the attestation roots (`attestation/google-roots.pem`), compared as the set of the keys the hardware check
  trusts, so that their order, line ends and a root reissued with the same key do not count. The check and the
  warning read the file one way (`datapack/AttestationRoots.kt`): plain `CERTIFICATE` blocks with white space between,
  each block one certificate; a file in any other form (a PKCS#7 bag, an `X509 CERTIFICATE` or `TRUSTED CERTIFICATE`
  block, text outside the blocks), which Android's certificate factory would read otherwise, is a change, and the check
  trusts no root from it (review O-C1);
- takes serials off the attestation revocation list (`attestation/revoked-serials.txt`), read as the hardware check
  reads it; adding serials is not a change of trust;
- takes keys off the system signing keys that cannot be trusted (`system-keys/keys.tsv`: makers' leaked keys, AOSP's
  test keys, Google's development keys), read as the audit reads them (`datapack/SystemKeyRows.kt`), so that the apps
  they sign would no longer be named; adding keys is not a change of trust;
- makes a data-signing key trusted that was not before: a new key announced, or one the pack in use revoked and this
  one does not.

The user may take the pack ("Use this pack") or keep the data in use. Taking it checks it again against the data in
use then, and a pack that would change more than the user was shown is shown again. The project's own packs make
these changes too, now and then (a new list of revoked keys, a rotation, a new relay), so the warning says to take
such a pack only from the project's release page or from someone the user trusts. Every other dataset changes without
a warning: the official signers of apps and tools (`app-signers/`), the
blocking grades and lists (`blocking/`), the trackers and SDKs the audit names (`exodus/`, `sdks/`, `sdk-needs/`), who
owns what (`owners/`), the public suffix list the names' rules read (`public-suffix/`), the apps the plan never
touches (`remediation/`), the battery managers' steps (`battery/`) and Android's labels (`android-labels/`); and in Basic, which
uses neither, `odoh/` and `dns-presets/`. A key holder can still change them, which DESIGN §8 states as a limit (A10).

**Carried, and not read from a pack.** `tools/` (the tools' facts, ports and per-tool guides) is in every pack, but Advanced reads it
from its own APK. An imported pack therefore changes no guide and no address in one; only a new version does.

**Old data.** The app cannot know whether a newer pack exists, or whether someone keeps it from the
user. When the pack in use is more than six months old, the overview says so and links to the *Data
sources* screen.

An imported pack is stored as it arrived, in app-private storage that backups exclude, and its signature
is checked again every time the app loads it. After an app update, an imported pack stays in use only
when all of these hold:
- it is newer than the APK's pack;
- its chain starts at a key that the new build still pins;
- the chain contains no key the new build revokes.

Otherwise the app uses its own pack again.

## Keys

**The maintainer made the data-signing key offline on 2026-11-06, and it stays offline.** Its public half
is [keys/datapavan-data-1.pub](../keys/datapavan-data-1.pub), and `data/PACK` names it, so release
builds accept the packs it signs. The key is never on the development computer: that computer is online
and runs build tools and AI agents, so a key there would be only as safe as the computer.

No second computer is needed. The development computer can start a live USB system, for example Debian
Live, with networking off and with the `signify-openbsd` package copied onto the stick. The key is made
there and kept on encrypted USB media that never goes into an online computer. Signing a
pack works the same way: start the live system, bring the payload in on a USB stick, sign it, and take
the pack out.

```sh
# In the offline system, with signify (Debian: signify-openbsd):
signify-openbsd -G -c "Datapavan data-signing key 1" -p datapavan-data-1.pub -s datapavan-data-1.sec
```

The secret key is encrypted with a passphrase (bcrypt-pbkdf). It stays on the offline media and, once they are made,
their encrypted backups, and never enters the repository, CI or an online computer. The public key's second line goes
into `data/PACK` as a `key` line, and the whole `.pub` file is published with the releases, so that anyone can check a
pack with `signify` itself.

**Rotation.** A new key is announced in a pack signed by the old one, which names both keys. The next
app release pins the new key, and a later pack can revoke the old one. A **compromised** key cannot be
handled by a pack alone, because whoever holds it can sign packs too. An app update revokes the key: the
new build lists it in a `revoked` line, and drops every imported pack whose chain contains it. The
build's own data then replaces those packs, so a fake pack with a very high sequence number cannot block
real updates.

**The test key** in `scripts/testdata/` is public, secret half included. **Debug builds trust it**, so
that imports can be tested on emulators and phones (`scripts/verify-datapack.sh`), and **release builds
never do**. `scripts/datapack-test.py` signs packs with it. It uses OpenSSL, because CI has no
`signify`, and its output is byte for byte what `signify -S -e` writes, since Ed25519 signatures are
deterministic. The engine's test pack, `core/engine/testdata/test.pack`, was signed by `signify`
itself.

## Publishing a pack

1. Update the datasets with their `update.py` converters and review the diff (ADR 0015).
2. In `data/PACK`, raise `sequence` by one and set `date`. Commit.
3. Build the payload: `cd android && ./gradlew :app:dataPayload`. The build refuses a pack dated before
   any dataset it holds was retrieved (the `retrieved:` line of each `SOURCE`), and names the datasets, so
   a date left from the last pack fails here and not on every phone. It is written to
   `android/app/build/datapack/data/bundled.payload`; the release APK built from the same commit carries
   the same bytes.
4. Carry the payload to the offline computer and sign it:
   `signify-openbsd -S -e -s datapavan-data-1.sec -m bundled.payload -x datapavan-data-N.pack`.
5. Check it on a second computer with the published public key:
   `signify-openbsd -V -e -p datapavan-data-1.pub -x datapavan-data-N.pack -m /dev/null`.
6. Publish `datapavan-data-N.pack` with the release, together with its fingerprint
   (`tail -n +3 datapavan-data-N.pack | sha256sum`), and import it on a test phone with a release build.
   The fingerprint on the *Data sources* screen must match.

## What a pack does not do

- **It cannot run code or change the app.** It holds data that the app's own parsers read.
- **It does not hide what it contains.** Packs are public, as the ODbL requires for εxodus data, and
  signing restricts no one's rights to the data (ADR 0015).
- **It does not reveal who uses it.** The app never fetches packs, so nobody learns which phones import
  which pack (ADR 0016).
