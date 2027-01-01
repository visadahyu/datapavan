# How to review Datapavan

Datapavan is a privacy app for Android that people may use when someone watches them. Its code is public so that
anyone can check what it claims. This page is for security researchers and anyone else who wants to review it: where
to start, how to build it, how to check a released file, and how to report what you find.

## Where it stands

**No one outside the project has reviewed Datapavan's code or its security yet.** There has been no independent
audit. That is why both editions, Datapavan Basic and Datapavan Advanced, are published as previews from 0.2.1
([ADR 0039](decisions/0039-release-gates.md), as amended on 2026-11-30), and why each release's notes name the release
gates it has not met. An independent review is the first thing the project will pay for once it has funding (the
maintainer, 2026-11-30). Until then, a review by anyone who reads this page is welcome, in part or in full.

The project has one maintainer, and much of its code and documentation is drafted with AI assistance and reviewed by
the maintainer ([README](../README.md#how-this-project-is-built)). Please weigh what you read with that in mind.

## What to look at first

The threat model says what the apps hold, who may want it, what protects it and what nothing protects:
[DESIGN.md §8](DESIGN.md#8-threat-model). [SECURITY.md](../SECURITY.md#scope) says what is in scope.

[ADR 0043](decisions/0043-release-integrity-and-repository-controls.md), decision 6, names the code paths that most
need a reviewer from outside, those that parse hostile input or guard secrets:

| Path | Where | Decision |
|---|---|---|
| Packet and DNS parsing | `core/net/src/packet.rs`, `dns.rs`, `fragments.rs` | [ADR 0044](decisions/0044-udp-mapping-and-budgets.md) |
| TLS and QUIC names | `core/net/src/tls.rs`, `quic.rs` | |
| SOCKS5, towards the user's circumvention tool | `core/net/src/socks5.rs`, `proxies.rs` | [ADR 0041](decisions/0041-visibility-and-coexistence.md), decision 5 |
| The DEX scanner, run in an isolated process | `core/engine/src/dex.rs`, `android/app/.../audit/ParserService.kt` | |
| Key attestation | `core/engine/src/attestation.rs`, `android/app/.../audit/AttestationChain.kt` | [ADR 0040](decisions/0040-own-safety-in-an-untrusted-environment.md) |
| Data-pack signatures | `core/engine/src/datapack.rs` | [DATA-PACKS.md](DATA-PACKS.md) |
| The connection log's sealing | `android/network/.../log/Sealer.kt`, `LogKeys.kt` | [ADR 0037](decisions/0037-connection-log-storage.md) |
| The JNI boundary | `core/jni/src/lib.rs`, `core/network-jni/src/lib.rs` | |

`android/app/...` stands for `android/app/src/main/java/org/visadahyu/datapavan/`, and `android/network/...` for
`android/network/src/main/java/org/visadahyu/datapavan/network/`.

Then, by part:

- **The network part** (Datapavan Advanced only, `android/network`): the VPN service, the chain through the user's
  tool, WireGuard, encrypted DNS and tracker blocking. Its permissions are in
  [ADR 0034](decisions/0034-network-permissions.md), and each edition's manifest is held to an allowlist by the
  build (`android/app/build.gradle.kts`): Basic may never ask for the internet, and Advanced never for the camera, the
  microphone, location, contacts, messages or the call log ([ADR 0045](decisions/0045-three-editions-of-one-app.md),
  decision 4). [VPN.md](VPN.md) describes the design, and
  [ADR 0041](decisions/0041-visibility-and-coexistence.md) what other apps can see of it.
- **The engine** (`core/net`, Rust): every app's traffic passes through it in Advanced. WireGuard is in
  `core/net/src/wireguard` ([ADR 0035](decisions/0035-wireguard-upstream.md)), Oblivious DoH in `odoh.rs` and
  `hpke.rs` ([ADR 0042](decisions/0042-dns-of-apps-that-go-directly.md)), and blocking in `blocking.rs`
  ([ADR 0053](decisions/0053-tracker-blocking.md)). Every parser has a fuzz target in `core/fuzz`, run by
  `scripts/fuzz.sh` and weekly in CI (`.github/workflows/fuzz.yml`).
- **Datapavan's own safety** (both editions, `android/shared/.../safety` and `android/network/.../lock`): screen
  protection, Advanced's own code, "Keep nothing on this phone" and the panic app
  ([ADR 0040](decisions/0040-own-safety-in-an-untrusted-environment.md),
  [ADR 0047](decisions/0047-profile-for-phones-that-may-be-searched.md)).
- **The signing:** one key for each edition, made and kept offline and ready to rotate, and backed up on an encrypted
  offline stick (backup 1, made and checked on 2027-01-01, before the public record's key, which joins it after 0.3.0; the second comes once both editions are stable; 0.2.0 to 0.2.2
  were signed before it, at the maintainer's word; [ADR 0024](decisions/0024-fake-copies-of-datapavan.md), [ADR
  0049](decisions/0049-signing-keys-of-the-editions.md), [keys/](../keys/README.md)), and the app's own check of its
  copy (`android/app/.../ui/OwnCopy.kt`). Google Play's Basic is signed by Google, with a code transparency file of
  the project's ([ADR 0057](decisions/0057-code-transparency-on-google-play.md), accepted by the maintainer on
  2026-12-09): its key was made offline on 2026-12-08, and its certificate is published in [keys/](../keys/README.md).
- **The release:** [RELEASE.md](RELEASE.md) and [PROVENANCE.md](PROVENANCE.md): the builds that must match before
  anything is signed (CI's, the development computer's and F-Droid's image's), the attestation, the signed notes and
  `scripts/verify-signed.py`, which checks what the offline steps signed.

The file names above are those of 0.2.2's commit. Each release's notes name the commit it was built from.

## How to build it

The README's [Building](../README.md#building) section gives the tools and their pinned versions. `scripts/check.sh`
runs every gate CI runs; `scripts/reproducible.sh <commit>` builds both editions twice from clean checkouts and fails
unless each pair is identical.

## How to check a released file

[PROVENANCE.md, "Checking a released file"](PROVENANCE.md#checking-a-released-file): build the commit the notes name,
or take CI's unsigned file (CI keeps it for 90 days), check GitHub's attestation for it, and compare it with the signed APK with
`apksigcopier compare`. [keys/](../keys/README.md) has each edition's certificate and the key that signs the notes,
with the commands that check them.

## How to report what you find

Privately, please, for anything that could hurt a user: through GitHub's
[private vulnerability reporting](https://github.com/visadahyu/datapavan/security/advisories/new), or by e-mail to
security@datapavan.org, which has no OpenPGP key, so send a first contact without the details.
[SECURITY.md](../SECURITY.md) says what happens next, and the safe harbour for research done in good faith.
Everything else, including a finding you think the app shows wrongly, can go to the
[issue tracker](https://github.com/visadahyu/datapavan/issues).

Reporters are credited in the release notes, unless they prefer otherwise.
