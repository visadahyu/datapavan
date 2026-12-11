# Build provenance and the hash check before signing

Status: built for 0.2.0 (ADR 0043, decisions 1 and 3; ADR 0039, gates 2 and 5). Its first run, a dry run by hand on
2026-12-05 (run 47528268463, main's 2acb424a; attempt 1 failed on Maven Central's 429, attempt 2 passed), built both
editions' APKs byte for byte as the development computer's
`scripts/reproducible.sh` did. The Play bundle did not reproduce: the Compose plugin's group-key map, appended to R8's
mapping in no fixed order, and the resource source pool, numbered by where the checkout lies. Since 4a0eee5e the
bundle's mapping is R8's alone and its resources hold no source pool, and the bundle comes out the same on either side
of the Gradle home's path: the dry run on 6d6a5f31 (run 47538973099) built all three files as the development
computer's `scripts/reproducible.sh` did, the bundle included. Its attestations were tried on a test tag the same
day (below); the first attested release is the first release tag's.

## What is built, by whom

The workflow [`release-build.yml`](../.github/workflows/release-build.yml) runs on every `v*` tag and, on demand, for a
commit given by its full 40-character SHA (Actions, "Release build"). On a clean runner, with no cache and with Temurin
21.0.13+9, it first fetches every Gradle module the build needs, from Maven Central or, when Maven Central does not give
them all in three tries, from Google's mirror of Maven Central; every file is checked against the SHA-256 in
`android/gradle/verification-metadata.xml` wherever it came from, and the run's summary names the source; and the
crates from crates.io, checked against `core/Cargo.lock`. Then it builds offline, Gradle and cargo both, with
[`scripts/release-build.sh`](../scripts/release-build.sh), the unsigned release files of one commit:

- `datapavan-basic-<version>-unsigned.apk` and `datapavan-advanced-<version>-unsigned.apk`, each edition in a Gradle run of
  its own, as [`scripts/reproducible.sh`](../scripts/reproducible.sh) and F-Droid build them;
- `datapavan-basic-play-<version>-unsigned.aab`, the Play bundle of Basic;
- each of these files' software bill of materials (below).

It prints the SHA-256 of each in the run's summary and keeps the files for 90 days as the artifact `release-files`.

The release tag is pushed before signing ([RELEASE.md](RELEASE.md), step 5). The tag's run is the one compared and the
one attested, so the files set beside the other builders' are the files the attestation names.

Three builders must agree on each APK before anything is signed, and a difference stops the release.
[`scripts/compare-hashes.py`](../scripts/compare-hashes.py) `--release ci=… local=… image=…` lists them side by side,
and fails unless both APKs come from all three and the bundle from CI and the development computer, under the same names:

| Builder | Command | Runs on |
| --- | --- | --- |
| CI | the workflow above, on the tag | GitHub's hosted runner |
| the development computer | `scripts/reproducible.sh <commit> <Basic> <Advanced> <bundle> <SHA256SUMS file>`, which `scripts/prepare-signing.sh` runs | the development computer |
| F-Droid's build-server image | `scripts/fdroid-image-build.sh <commit>` | the development computer's Docker |

Two of the three builders share one computer. The image build uses F-Droid's image, its fdroidserver and its own
toolchains, with the NDK checked against a pinned SHA-256, so it is independent of the development computer's
toolchains; it runs as root on that computer's Docker daemon and kernel, so it is not independent of the computer
itself. CI is the one builder that does not run on the development computer. The bundle is built by CI and by the
development computer, not by F-Droid; Google re-signs the APKs it derives from it. Its mapping is R8's alone, which Play
uses to deobfuscate crash traces; the Compose plugin's group-key map is left out (`includeComposeMappingFile`), so Play
cannot name the composables in Compose's own group-key traces.

`scripts/prepare-signing.sh` takes the tag run's `SHA256SUMS` as well: it refuses to keep a file for signing whose hash
differs from CI's under the same name.

## The software bills of materials

Each edition's file has its own CycloneDX 1.6 bill (`scripts/sbom.py`), written by `release-build.sh` next to it:
`datapavan-basic-<version>.cdx.json`, `datapavan-advanced-<version>.cdx.json` and
`datapavan-basic-play-<version>.cdx.json`. A bill lists:

- the Java and Kotlin libraries of the edition's runtime classpath, each with the SHA-256 the build pins for its archive;
- the Rust crates in its native libraries, each with the SHA-256 `core/Cargo.lock` pins;
- Rust's standard library and the Android NDK at their pinned versions (no hash: their pins are versions);
- the data it bundles: each dataset of the data pack, and in Advanced the organisation table (`data/asn-table/asn.bin`,
  with its SHA-256 and the commit of the submodule) and the tables compiled into the network part's engine;
- the unsigned file it describes, with its SHA-256, the SHA-256 of each native library inside it (signing leaves them
  as they are), and the commit as a vcs reference.

The release publishes the two editions' bills on GitHub Releases; the Play edition's describes the bundle uploaded to
Play.

## What the attestation covers

Only a tag's run attests. Its second job first checks that the commit built is the tag's own commit (`github.sha`),
then attests the three unsigned files with GitHub's `actions/attest-build-provenance`: a signed statement (SLSA
provenance, in Sigstore's format) naming the repository, the workflow, the tag, its commit and the runner that made each
file's exact bytes. It also attests each file's bill with `actions/attest` (its `sbom-path`; 0.2.1 and earlier
with `actions/attest-sbom`, deprecated in its favour, since a tag's run uses the workflow at the tag's commit).

To check a file:

```sh
gh attestation verify <file> --repo visadahyu/datapavan \
    --signer-workflow visadahyu/datapavan/.github/workflows/release-build.yml \
    --source-ref refs/tags/v<version> --source-digest <commit> --deny-self-hosted-runners
```

`--repo` checks the repository only. `--signer-workflow` checks that `release-build.yml` made the attestation,
`--source-ref` that it ran on the tag, `--source-digest` that the commit is the one the signed notes name, and
`--deny-self-hosted-runners` that it ran on a GitHub-hosted runner. Add `--predicate-type https://cyclonedx.org/bom` to
check a file's bill instead of its provenance. On success the command prints nothing when its output is not a
terminal; `--format json` gives the statement it checked. `gh attestation verify --help` lists your version's flags.

Tried on 2026-12-05, before any release, on a test tag `v0-attest-test-20261205` at main's 022aab42 (run 47544933722,
the tag deleted afterwards; its attestations stay in Sigstore's log): with gh 2.106.1, the command above passed for
both APKs and the bundle, each in the one provenance statement's three subjects, and for each file's bill; it failed
with another commit given to `--source-digest`, naming the commit attested, and found no attestation for a copy
with a few bytes added.

It covers **CI's unsigned files and their bills, and only those.** It does not cover:

- the signed APK a user installs, which is another file (the signing block is added offline);
- the data pack, the release notes and their signatures, which are made and signed offline;
- the APKs Google derives and signs for Play users;
- anything about what the code does: it says where the bytes came from, not that they are good.

An attestation of a public repository goes to Sigstore's public log: a public record that names the repository and the
workflow, and no person (ADR 0043, consequences).

## Checking a released file

A user holds the signed `datapavan-basic-<version>.apk`. To tie it to CI's attested build:

1. Get CI's unsigned file of the release's commit (the notes name it): the tag run's artifact `release-files`, or build
   it with `scripts/reproducible.sh <commit> <Basic file> <Advanced file> "" <SHA256SUMS file>`, whose hashes must be the
   ones in the run's summary.
2. Check it with the `gh attestation verify` command above, with the tag and the commit the notes name.
3. [`apksigcopier`](https://github.com/obfusk/apksigcopier) takes the signature off the signed file and puts it on the
   unsigned one: `apksigcopier compare datapavan-basic-<version>.apk --unsigned datapavan-basic-<version>-unsigned.apk`
   succeeds only if the two files differ in nothing but the signature (the same check F-Droid makes of a reproducible build;
   `apksigcopier compare --help` of your version shows the flags). Then the signed APK is the attested bytes plus the
   maintainer's signature, and the certificate is the one published in `keys/` and the README.

Apksigcopier was not run for this document (it is not installed on the development computer; installing it is a download).
The first release candidate's signed file is the first real test of step 3.

## Text for the release notes

> Build provenance: CI built this release's unsigned APKs from the commit above, and GitHub's attestation for them can be
> checked with `gh attestation verify`. It covers CI's unsigned files only. To tie this signed APK to them, compare it with CI's
> unsigned file by `apksigcopier compare`; docs/PROVENANCE.md has the steps. CI is the one builder independent of the
> developer's computer; nothing here says the code was reviewed by anyone outside the project.

## The dry run

Actions, "Release build", started by hand with a commit's full SHA, runs the build job alone: it builds, prints the hashes
and keeps the files, and attests nothing, since an attestation of such a run would name the ref it was started from
rather than the commit built. It shows that the build works and what its hashes are before a tag exists; a release
compares and attests the tag's run, never a dry run's. (Not yet run: a workflow started by hand must be on the default
branch first.)
