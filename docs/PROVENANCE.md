# Build provenance and the hash check before signing

Status: built for 0.2.0 (ADR 0043, decisions 1 and 3; ADR 0039, gate 2). The workflow has not run on a real tag yet: its first
run is the release candidate's, and a run by hand with "attest" ticked is its dry run (below).

## What is built, by whom

The workflow [`release-build.yml`](../.github/workflows/release-build.yml) runs on every `v*` tag and, for any commit, on
demand (Actions, "Release build", the commit's SHA). On a clean runner, with no cache, it builds with
[`scripts/release-build.sh`](../scripts/release-build.sh) the unsigned release files of one commit:

- `datapavan-basic-<version>-unsigned.apk` and `datapavan-advanced-<version>-unsigned.apk`, each edition in a Gradle run of
  its own, as [`scripts/reproducible.sh`](../scripts/reproducible.sh) and F-Droid build them;
- `datapavan-basic-play-<version>-unsigned.aab`, the Play bundle of Basic.

It prints the SHA-256 of each in the run's summary, which the maintainer reads on the phone while signing, and keeps the
files for 90 days as the artifact `release-files`.

Three builders must agree on each APK before anything is signed, and a difference stops the release
([`scripts/compare-hashes.py`](../scripts/compare-hashes.py) lists them side by side):

| Builder | Command | Shares with the others |
| --- | --- | --- |
| CI | the workflow above | nothing of the development computer |
| the development computer | `scripts/reproducible.sh <commit> <Basic> <Advanced> <bundle> <SHA256SUMS file>` | the source |
| F-Droid's build-server image | `scripts/fdroid-image-build.sh <commit>` | the source; it fetches its own toolchains, the NDK checked against a pinned SHA-256 |

CI is the one builder independent of the development computer; the image build is a second independent one where it has run.
The bundle is built by CI and by the development computer (`scripts/reproducible.sh` when asked for it, as
`scripts/prepare-signing.sh` does), not by F-Droid; Google re-signs the APKs it derives from it.

## What the attestation covers

On a tag the workflow's second job attests the three unsigned files with GitHub's `actions/attest-build-provenance`: a
signed statement (SLSA provenance, in Sigstore's format) of which commit, which workflow and which runner made each file's
exact bytes. `gh attestation verify <file> --repo visadahyu/datapavan` checks it.

It covers **CI's unsigned files, and only those.** It does not cover:

- the signed APK a user installs, which is another file (the signing block is added offline);
- the data pack, the release notes and their signatures, which are made and signed offline;
- the APKs Google derives and signs for Play users;
- anything about what the code does: it says where the bytes came from, not that they are good.

An attestation of a public repository goes to Sigstore's public log: a public record that names the repository and the
workflow, and no person (ADR 0043, consequences).

## Checking a released file

A user holds the signed `datapavan-basic-<version>.apk`. To tie it to CI's attested build:

1. Get CI's unsigned file of the release's commit (the notes name it): the run's artifact `release-files`, or build it with
   `scripts/reproducible.sh <commit>`, whose hash must be the one in the run's summary.
2. `gh attestation verify datapavan-basic-<version>-unsigned.apk --repo visadahyu/datapavan` checks that CI made it, from that
   commit and workflow.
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

A tag's path is run without a tag by Actions, "Release build", with a commit and "attest" ticked: it builds, prints the
hashes and attests, on the branch's ref. Check it with `gh attestation verify` on a downloaded file, then compare the
file's SHA-256 with the summary's. The attestation of a dry run names the branch and the commit and says so; it is not
a release's. (Not yet run: the workflow is on a branch that is not pushed.)
