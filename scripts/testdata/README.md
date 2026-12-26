# Test data

`datapack-test.pub` and `datapack-test.sec` are a **public test key** for data packs, secret half
included on purpose. Debug builds trust it, so that imports can be tested (`scripts/verify-datapack.sh`,
`scripts/datapack-test.py`); release builds never do. It was made with
`signify-openbsd -G -n`, so it has no passphrase. The project's real data-signing key is kept offline
and never enters this repository; see [docs/DATA-PACKS.md](../../docs/DATA-PACKS.md).

`aosp-platform.pk8` and `aosp-platform.x509.pem` are AOSP's **public platform test key**
(`build/make/target/product/security/platform.*` in the Android Open Source Project, Apache-2.0,
downloaded 2026-10-31; certificate SHA-256 `c8a2e9bc…192ab8`, serial `b3998086d056cffa`). Any phone
that trusts this key as its platform key trusts code that anyone can sign. `scripts/verify-audit.sh`
signs the test fixture with it, so that Datapavan must report an app signed with a public system key
(ADR 0023).

`android-labels-aosp.tsv` is the **Android Open Source Project's text** (Apache-2.0) of each of Android's own labels
that `data/android-labels/labels.tsv` names, at the last tag of each release from Android 10 to 17, in Datapavan's
eight languages, as `scripts/android-labels.py --fetch` read it from android.googlesource.com on 2026-11-22. The data
check holds the `android_label_*` fallback strings to it, and `scripts/verify-labels.sh` the labels an emulator gives
(ADR 0054).

`network-memory-baseline.tsv` is the **network part's memory baseline** (W9 part 4, [docs/network-memory.md](../../docs/network-memory.md)):
for each of the four unforced points of `scripts/verify-network-release.sh`'s memory cycles (`open`, `alone`, `load`,
`after`; the forced trim has no row), the footprint and PSS that ten runs of main measured on `dp-api35-ci` with CI's
hardware, with the MAD of the runs, the commit, the image's fingerprint, the emulator's build and the device. The
release check fails when the footprint rises over its row by max(10 %, 3 × MAD); PSS is reported against its row and
never gated. On another image, emulator or device the rows are not compared, and the check says so. It moves only in a
commit that says why.

`public-record-test.tsv` holds the **public, thrown-away keys of a made-up log** in the form of Sigsum's, with its witnesses
and submitters (ADR 0062), seeds included on purpose, and `policy-datapavan-test.txt` the policy that names them. Debug
builds trust both, so that proofs can be made and checked with no network (`scripts/sigsum_ref.py --prove`); release builds
never do. `scripts/sigsum_ref.py --vectors` writes the policy and the vectors of `core/engine/testdata/transparency`.
