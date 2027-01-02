# Architecture decision records

Each file records one lasting decision as it stands: its context, the decision, and its consequences.
Decisions are made and approved by the maintainer; drafting is AI-assisted, which is disclosed (see
[CONTRIBUTING.md](../../CONTRIBUTING.md)).

When a decision changes, its record is edited to state the decision as it now stands, and a record whose
decision no longer holds is deleted. Git keeps the history (the maintainer, 2026-11-22). A record's number is
never used again, and its numbered decisions, points and questions keep their numbers, since the code cites
them: an item that no longer holds stays as "N. (Removed.)" (the numbering rule of the editions cleanup's brief).
The numbers 0002 and 0029 are not used; 0028 was kept for the ranges of kinds of app from the lab (ADR 0025,
point 5), and holds them.

| # | Decision | Status |
|---|---|---|
| [0001](0001-apache-2-licence.md) | Apache-2.0 licence | Accepted |
| 0002 | Not used | – |
| [0003](0003-minimum-android-10.md) | Minimum Android version 10 (API 29) | Accepted |
| [0004](0004-ui-languages-and-rtl.md) | UI languages, eight with ADR 0030; RTL from the first commit | Accepted |
| [0005](0005-english-documentation.md) | Documentation in English only | Accepted |
| [0006](0006-rust-engine-unsafe-forbidden.md) | Rust engine with `unsafe` forbidden; separate JNI crate | Accepted |
| [0007](0007-direct-jni-over-uniffi.md) | Direct JNI instead of UniFFI | Accepted |
| [0008](0008-gradle-dependency-verification.md) | Gradle dependency verification, generated from an empty Gradle home | Accepted |
| [0009](0009-no-automatic-jdk-download.md) | Gradle daemon pinned to JDK 21, no automatic JDK download | Accepted |
| [0010](0010-cuneiform-brand-marks.md) | Old Persian cuneiform signs as brand marks | Accepted |
| [0011](0011-m1-test-devices.md) | M1 tested on emulators and the Galaxy A40 only | Accepted |
| [0012](0012-packet-engine.md) | Packet engine for the local VPN: Android's own TCP stack through rewritten addresses, in Rust | Accepted |
| [0013](0013-github-as-home.md) | GitHub as the only home, not Codeberg | Accepted |
| [0014](0014-v0.1-permissions.md) | Permissions for v0.1 "Audit" | Accepted |
| [0015](0015-dataset-licences.md) | Licences of bundled datasets | Accepted |
| [0016](0016-no-user-data.md) | No data from users; learning happens in the lab | Accepted |
| [0017](0017-data-pack-format.md) | Data packs in signify's format, checked with ed25519-compact | Accepted |
| [0018](0018-app-signing-certificates.md) | Official signing certificates of VPN, proxy and circumvention apps | Accepted |
| [0019](0019-traffic-sharing-remote-support-sdks.md) | Traffic-sharing, remote-support and screen-recording SDKs | Accepted |
| [0020](0020-same-company-trackers.md) | Trackers from the app's own company group | Accepted |
| [0021](0021-service-dependent-capabilities.md) | Tracker capabilities that need a service the phone lacks | Accepted |
| [0022](0022-network-use-and-unused-apps.md) | Network use per app and apps not opened, from Android's own records | Accepted |
| [0023](0023-maker-software-and-system-keys.md) | The phone maker's software and leaked system keys | Accepted |
| [0024](0024-fake-copies-of-datapavan.md) | Fake copies of Datapavan | Accepted |
| [0025](0025-guided-check-and-traffic-facts.md) | The guided check of one activity, and two traffic facts that need no comparison | Accepted |
| [0026](0026-remediation-plan-v0.1.md) | The remediation plan's part for v0.1 | Accepted |
| [0027](0027-app-structure-and-settings.md) | The app's structure and settings | Accepted |
| [0028](0028-ranges-for-kinds-of-app-from-the-lab.md) | Ranges for kinds of app, from the project's lab | Accepted |
| 0029 | Not used | – |
| [0030](0030-more-languages-reviewed-by-independent-models.md) | Spanish, Russian, Chinese and Arabic at launch, reviewed by independent models | Accepted |
| [0031](0031-datapavan-basic-on-google-play.md) | Datapavan Basic on Google Play: its own package and key | Accepted, being built |
| [0032](0032-expert-tool-for-preinstalled-apps.md) | An expert tool of Datapavan's own for preinstalled apps | Proposed |
| [0033](0033-organisational-edition-beside-a-suite.md) | The organisational edition beside a device-management suite | Accepted, not built yet |
| [0034](0034-network-permissions.md) | Permissions for Advanced's network part: seven, one only on Android 10 and 11, one only on 17 and one granted only over USB, and the build's allowlist | Accepted |
| [0035](0035-wireguard-upstream.md) | WireGuard upstream: GotaTun's protocol core in the engine, raw packets forwarded | Accepted |
| [0036](0036-ip-to-organisation-dataset.md) | The IP-to-organisation dataset: DB-IP Lite, checked against iptoasn | Accepted |
| [0037](0037-connection-log-storage.md) | The connection log: records sealed one by one, a key for each day, readable only on an unlocked phone | Accepted |
| [0038](0038-dns-of-chained-apps.md) | DNS of chained apps: stand-in addresses, names to the tool | Accepted |
| [0039](0039-release-gates.md) | Release gates, previews before an independent review, and what 1.0 means | Accepted |
| [0040](0040-own-safety-in-an-untrusted-environment.md) | Datapavan's own safety in an untrusted environment | Accepted |
| [0041](0041-visibility-and-coexistence.md) | What other apps see of Datapavan Advanced, and working beside every app | Accepted |
| [0042](0042-dns-of-apps-that-go-directly.md) | DNS of apps that go directly: Oblivious DoH, several jurisdictions | Accepted, with open questions |
| [0043](0043-release-integrity-and-repository-controls.md) | Release integrity, repository controls and continuous fuzzing | Accepted |
| [0044](0044-udp-mapping-and-budgets.md) | UDP mapping, budgets for each app, and the engine's smaller gaps | Accepted |
| [0045](0045-three-editions-of-one-app.md) | Three editions of one app: Basic, Advanced and Enterprise | Accepted |
| [0046](0046-live-activity.md) | What apps sent while the user was not using them, shown live | Accepted |
| [0047](0047-profile-for-phones-that-may-be-searched.md) | A profile for phones that may be searched: nothing of use kept | Accepted |
| [0048](0048-lab-probe-of-android-gaps.md) | A lab probe of where stock Android leaves privacy tools blind or exposed | Accepted |
| [0049](0049-signing-keys-of-the-editions.md) | A signing key for each edition, ready to rotate, backed up on encrypted sticks | Accepted |
| [0050](0050-operators-and-sim-cards.md) | Mobile operators and SIM cards: what the phone installed, what the SIM can do, what to tell users | Accepted |
| [0051](0051-two-lanes-and-an-analysis-machine.md) | Two lanes of work, and an isolated machine for suspect apps | Accepted |
| [0052](0052-apps-built-in-proxies.md) | Apps' built-in proxies named: read from the connection, or inferred with substitution | Accepted |
| [0053](0053-tracker-blocking.md) | Tracker blocking: hosts graded by what they do, the same in every app, refused before a byte leaves, undone in one tap | Accepted |
| [0054](0054-android-labels-read-from-the-phone.md) | Android's own labels, read from the phone | Accepted |
| [0055](0055-an-odoh-relay-of-the-projects-own.md) | An Oblivious DoH relay of the project's own, and a bounded exception to ADR 0016 | Proposed |
| [0056](0056-the-phones-identity-in-the-audit.md) | The phone's identity in the audit | Accepted |
| [0057](0057-code-transparency-on-google-play.md) | Code transparency for Datapavan Basic on Google Play | Accepted |
| [0058](0058-lookups-android-names-no-app-for.md) | Lookups Android names no app for | Accepted |
| [0059](0059-special-access-android-10-cannot-read.md) | Special access Android 10 does not let the audit read | Accepted |
| [0060](0060-sensor-log-and-the-usb-grant.md) | The sensor log, and Android's record of each app's last use through a grant made once over USB | Accepted |
| [0061](0061-traffic-shapes-and-the-destination-split.md) | Traffic shapes and the split by kind of destination | Accepted |
| [0062](0062-transparency-log-of-releases.md) | The transparency log of releases: Sigsum, proofs delivered apart, checked on the phone with no network | Accepted |
| [0063](0063-the-websites-news.md) | The website's news: what becomes an item, how often, how it is corrected, and how it is shown | Accepted |
| [0064](0064-findings-in-other-makers-apps.md) | Findings in other makers' apps: who is told, and when they are published | Accepted |
| [0065](0065-stand-ins-for-lookups-android-names-no-app-for.md) | A stand-in address for each lookup Android names no app for | Proposed |
| [0066](0066-android-10s-lost-descriptors.md) | Android 10's lost descriptors: what is still asked of it, and until when | Accepted |
| [0067](0067-internet-per-app.md) | Internet per app: allowed, only while you use it, or not at all, refused before a byte leaves | Accepted |
| [0068](0068-asking-an-apps-maker-what-was-sent.md) | Asking an app's maker what was sent: one letter, which the user sends | Accepted |
| [0069](0069-the-last-seven-days.md) | The last seven days: a page that says first what it did not see | Accepted |
| [0070](0070-apps-installed-from-now-on.md) | Apps installed from now on: the user's choice of internet holds from an app's first packet | Accepted |
| [0071](0071-the-verifier.md) | The Verifier: a second phone checks what this phone's hardware says | Accepted |
| [0072](0072-a-providers-wireguard-file.md) | A provider's WireGuard file: a shorter way in, and the copy left behind | Accepted |
| [0073](0073-what-datapavan-saw-of-an-app.md) | "This app does not work" says what Datapavan saw: whether data came back, and never why not | Accepted |

## Template

```markdown
# NNNN. Title

- Status: Proposed | Accepted
- Date: YYYY-MM-DD
- Decided by: name or pseudonym

## Context
Why a decision is needed; the forces and constraints.

## Decision
What we decided.

## Consequences
What becomes easier or harder, and what we accept in return.
```
