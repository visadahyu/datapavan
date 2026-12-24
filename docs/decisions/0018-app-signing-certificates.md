# 0018. Official signing certificates of VPN, proxy and circumvention apps

- Status: Accepted
- Date: 2026-10-30
- Decided by: mehdashti

## Context
Datapavan is a privacy and security tool for people anywhere. Many of them use VPN, proxy or
circumvention apps: for privacy, for work, or because their internet is filtered. Datapavan has to work
alongside those apps (see [VPN.md](../VPN.md)). A modified copy of such an app sees all of its user's
traffic, so a copy that its developer did not sign is one of the most serious things the audit can
find. ADR 0015 decided that Datapavan keeps its own list of official signing certificates under CC0.
This record decides how that list is built and how the app judges a copy.

A review of usage data across countries, the channels and keys of more than forty apps, documented
fake and repackaged copies, and existing verifiers found:
- **Most projects publish nothing to check against.** Only six publish their certificate fingerprint:
  Psiphon, Proton VPN, Signal, Exclave, ByeByeDPI and WG Tunnel. For the others, the certificate has to
  be read from APKs from official channels.
- **One app often has several legitimate keys.** There are separate keys for Google Play (Play App
  Signing, and since 2026 one key per range of Android versions), for F-Droid's own builds, and for
  each flavour. Keys are also rotated, either through a signing lineage (Signal) or without one. On
  IzzyOnDroid, 2.35% of apps changed key, none of them maliciously. For almost every app, the key of the
  Play copy is unknown.
- **A package name proves nothing.** Forks reuse names, stores in some countries carry uploads by third
  parties under the developer's package name, and Lantern's disguised builds use random names.
- **A certificate check catches repackaged copies, not lookalikes.** It catches copies that keep the
  package name and change the key, such as the trojanised Psiphon builds on record and most apps in
  "modded" markets. It does not catch apps under their own names that imitate a known one, which is
  the usual pattern of state-run campaigns, nor installers that bring a genuine app along with
  something else.
- **Existing verifiers** (AppVerifier, Verified Apps) compare only the newest key, which fails after a
  rotation. Their databases are small or of unclear licence, so they serve for cross-checks only.

The research behind this record is kept in the maintainer's private repository.

## Decision
1. **An app is identified by its package name and its set of signing certificates**, never by its name
   alone. The list can also be searched by certificate, so that a genuine build under another name is
   still recognised.
2. **The dataset `data/app-signers/`** is CC0. It holds one row per package and certificate, with:
   - the channel (website, GitHub, Google Play, F-Droid, a repository such as IzzyOnDroid or the
     Guardian Project's);
   - the party that controls the key (developer, Google, F-Droid, or a third party since a given date);
   - an evidence grade, the source URL and the date of the check.

   The collector marks Android debug certificates. One row per package records whether its key set is
   **closed**, meaning every official channel is covered.
3. **Evidence grades**, from strongest:
   1. a fingerprint the developer publishes on its own channel;
   2. a developer key pinned in reviewed public metadata (F-Droid's `AllowedAPKSigningKeys`) or recorded
      in a repository index whose signature was checked against the repository's published key;
   3. a redistributor that checks the author's key (IzzyOnDroid), or an APK verified with the
      developer's OpenPGP signature;
   4. a certificate read from APKs of official channels that agree across at least two channels or
      fetches;
   5. a single reading.

   A key that F-Droid holds identifies only F-Droid's build. A value proposed by a third party is grade
   5.
4. **Collection happens off the phone**, with `data/app-signers/update.py`:
   - every APK goes through `apksigner verify` across Datapavan's range of Android versions (10 to 17),
     so that every signer some phone would see is recorded, together with its lineage. Since 2026-12-09 it
     reads Android 10 to 16 and Android 17 apart: from Android 17 a phone verifies an APK Signature Scheme
     v3.2 block, a hybrid of a classical and an ML-DSA signer that Google Play gives new apps by default
     ("quantum-ready" signing), while older phones verify another classical key, and apksigner prints only
     the signers of the newest block that applies to the range it is given. Android 17 then reports the
     ML-DSA key as the app's one current signer, after the older classical key and the hybrid block's
     classical key in its history (seen on 2026-12-09 on Android 15 and 17 with a fixture signed that way;
     Datapavan Basic's own copy from Play carries such a block);
   - an OpenPGP signature is checked first wherever the project offers one;
   - repository indexes are used only after their signature is checked against the published
     repository key.

   Play copies are read from devices on which they were installed from Play.
5. **Matching on the phone.** For an app with one signer, any certificate in its signing history may
   match a recorded key, but for one marked compromised, which never makes a copy with an unknown current
   signer genuine ([ADR 0049](0049-signing-keys-of-the-editions.md)); the app says when only an older one did. For an app with several signers,
   the set must match exactly. Install source adds detail but never decides a verdict, because adb and
   other installers can set it.
6. **Verdicts:**
   - **Genuine:** the key matches a record. The verdict names the controlling party (developer, Google
     Play, F-Droid).
   - **Genuine key, channel no longer the developer's:** the key matches a record that is marked as
     taken over by someone else. A neutral note names the official channel. No channel is marked yet.
   - **Key not known yet:** the package is listed, nothing matches, and the evidence does not allow
     more. This is shown in grey, never as a warning. It shows the fingerprint so that the user can
     compare it with the developer's page, and says where to get a copy that can be confirmed. This is
     the default.
   - **Modified copy:** shown in red, and only on positive evidence. Either the package's key set is
     closed, its rows are grade 1 to 4, and the data is fresh; or the certificate is the Android debug
     certificate and the package's official builds are never debug-signed.

   When the data is more than six months old, "modified" falls back to "key not known yet", because
   keys change.
7. **Disguised builds stay disguised.** When a certificate identifies a genuine app under another name,
   the app's brand is shown only after a tap, because the disguise protects people whose phones are
   searched.
8. **Lookalikes:** an app that is not listed but uses the name or icon of a listed one gets an
   informational note in a later release. It is never a "modified" verdict.

## Consequences
- The first release covers the apps with the strongest evidence and the widest use across countries:
  Psiphon, Tor Browser, Orbot, Proton VPN, v2rayNG, Lantern, WARP, Outline, Hiddify and Amnezia, then
  the proxy clients. Only a few key sets can be closed today (Proton, Signal, Briar, Exclave), so most
  copies with an unknown key are shown in grey, by design.
- The keys of Play copies need test devices with Google Play in each range of Android versions, on
  which someone signs in to Play by hand.
- Asking each project to publish its fingerprint is the cheapest way to raise many entries to grade 1.
  Such requests are sent only with the maintainer's approval.
- The list decays: keys and channels change. Its date shows on the *Data sources* screen, and stale
  data turns red verdicts grey.
- The list names products, not companies, and judges only whether a copy carries its developer's key,
  not whether the product is trustworthy. Disputes go through `data/CORRECTIONS.md` (ADR 0015).

## Amendments

**Amended 2026-12-23, at the maintainer's request** for pages that answer what people ask, in search engines and of AI
assistants. **The list is a page of the website too,** `/genuine-vpn/`, "Is this VPN app genuine?", for people who do not
have the app: each app's name and package, the SHA-256 of each certificate, the places its copies come from, how it is
known (decision 3's grades, in words) and the day it was read. A program writes it from `data/app-signers/` at each build
(`scripts/genuine-page.py`); the app carries the list of its own release, so the two can differ by what was read since.

The page gives no verdict, and its words keep to decision 6. A certificate that is not on it is "not a warning by itself",
since for most packages not every key is known; only for a package whose key set is closed does it say that another key
most likely means a changed copy. A match shows who signed a copy, and not that the app deserves trust. Before it speaks of
removing an app, it says what that deletes. Apps known from a single reading (grade 5) stand in a table of their own.
Where the app softens its verdict after six months, the page names the day after which it is not to be relied on, and the
check fails from thirty days before it. Left out by name, with the reason in the script: an app signed with a build's debug
key, and an app whose developer also gives out disguised builds, since a page that search engines read would name such a
build by its certificate, which decision 7 keeps behind a tap. No row has an anchor, and the page says that its address stays
in the browser's history.

The list was already public, in the repository and in every release since 0.1.0; the page adds readers and advice, not
data. ADR 0015's decision 12, a lawyer's review, is still open for the list, on the page as in the app. This amendment was
drafted with AI help and audited once by a second model before the page was built.
