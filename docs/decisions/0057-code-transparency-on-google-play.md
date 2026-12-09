# 0057. Code transparency for Datapavan Basic on Google Play

- Status: Accepted (by the maintainer on 2026-12-09, «بله، هر سه»)
- Date: 2026-11-30
- Decided by: the maintainer, 2026-11-30 (decision D5 of W9's part 4, «بله، بپذیر»: code transparency in 0.2.0, its
  key made on Basic's key stick in the session of Play's upload key, kept beside the other keys, `bundletool
  add-transparency` in the offline Play boot and the bundle's transparency file checked after). This record was
  drafted with AI help, to be read by the maintainer before that session.
- Builds on: ADRs [0024](0024-fake-copies-of-datapavan.md), [0031](0031-datapavan-basic-on-google-play.md),
  [0043](0043-release-integrity-and-repository-controls.md) and [0049](0049-signing-keys-of-the-editions.md).
- See also: [docs/RELEASE.md](../RELEASE.md), whose "Once" and "Every release" hold the steps below;
  `scripts/play-transparency.sh` and `scripts/bundletool.sh`; the certificate, made on 2026-12-08 (the Record):
  [keys/datapavan-play-transparency.pem](../../keys/datapavan-play-transparency.pem).

## Context

Datapavan Basic is on Google Play as `org.visadahyu.datapavan.lite` under Play App Signing ([ADR
0031](0031-datapavan-basic-on-google-play.md)): the project uploads a bundle signed with its upload key, and Google
builds the APKs each phone gets and signs them with an app signing key that Google holds. A user who installs Basic
from Play cannot compare its signing certificate with the project's, as on the other channels ([ADR
0024](0024-fake-copies-of-datapavan.md)), since that certificate is Google's. Nothing a user can check then says that
the code Play serves is the code the project built.

Code transparency is Android's answer for app bundles: the developer adds to the bundle a file, signed with a key
that only the developer holds, that lists a hash of each file of the app's code. Play carries the file into the APKs
it serves, and anyone can check those APKs against the file and the file against the developer's published
certificate. bundletool, Google's tool for app bundles, writes and checks it. The build already pins bundletool
1.18.3, which the Android Gradle plugin uses: `com.android.tools.build:bundletool:1.18.3`, whose jar
`bundletool-1.18.3.jar` has the SHA-256 `ccad18514fd97db010856b2bbed40f481f8ba9349368c97ae54d72e3567d0171` in
`android/gradle/verification-metadata.xml`, and is in Gradle's cache on the development computer.

## Decision

### 1. What it proves

A pass of `bundletool check-transparency` on the APKs a phone got from Play proves that their code files, the DEX
files and the native libraries, are the ones listed in a code transparency file signed with the project's code
transparency key. Google holds Basic's app signing key on Play but never this key, so Google, or anyone inside Play's
pipeline, cannot change the app's code without the check failing. With the bundle built twice with equal bytes from
the release commit (`scripts/reproducible.sh`, ADR 0049), the hashes in the file can also be compared with a bundle
built from the tag.

### 2. What it does not prove

- **Only the code.** The manifest, the resources and the assets are not in the file. A Play-served APK whose manifest
  asks for another permission, or whose bundled data pack differs, passes. Basic's own self-check still reads its
  permissions (ADR 0024, ADR 0045), and its data is checked by the data pack's signature only when a pack is
  imported.
- **Nothing at install.** Android does not check the file. It proves something only when someone runs the check.
- **Not the version, nor that everyone gets the same.** Play may serve an older release, or hold an update back.
  Each copy is checked on its own phone.
- **Not the source.** The file says what the project signed, not what it was built from; the reproducible bundle and
  the tag answer that.
- **Not the APK's signer.** The APKs are signed with Google's keys; `check-transparency` prints that certificate.
  `data/app-signers` records Google's three certificates for Basic's package since 2026-12-09, read in Play Console
  and from a copy Play installed (ADR 0031's record, ADR 0018).

### 3. The key

- **Made offline** in the session in which Play's upload key is made (step E.1 of 0.2.0), on the live system with
  networking off, on Basic's key stick beside the upload key and the other keys, never on an online computer;
  CI and AI assistants never touch it:

  ```sh
  keytool -genkeypair -keystore datapavan-play-transparency.p12 -storetype PKCS12 -alias datapavan-play-transparency \
      -keyalg RSA -keysize 4096 -validity 18250 -dname "CN=Datapavan Play code transparency, O=Visadahyu"
  keytool -exportcert -rfc -keystore datapavan-play-transparency.p12 -alias datapavan-play-transparency \
      -file datapavan-play-transparency.pem
  ```

  bundletool refuses an RSA key under 3072 bits for code transparency ("Minimum required key length is 3072 bits");
  RSA 4096 matches the APK keys.
- **Never the upload key, never an APK key.** It has its own passphrase (six random words or more, as ADR 0049's
  keys since 2026-12-05; Diceware words before), read from the prompt, never `pass:` on a command line.
- **Its backup** is ADR 0049's backup sticks of every key (decision 4, replaced on 2026-12-05; until then Basic's
  bundle of shares): each backup is written again with `ceremony.sh --backup --reformat` once the key exists, and a
  restore of Basic's key stick brings it back with the rest of that stick. Its passphrase stays on its paper. Its
  fingerprint is pinned in `sign.sh` (`PUBLISHED_FP_TRANSPARENCY`) as soon as it exists: the backup, its yearly check
  and the restore each refuse a certificate that is not the pin (RELEASE.md, "Once, before 0.2.0", step 8). A
  leaked key is replaced by a new one for the next release, published with its date; there is no lineage to keep,
  since the check compares a certificate that people read.
- **Published** like the APK certificates: `keys/datapavan-play-transparency.pem`, its SHA-256 fingerprint in the
  README's "Checking a copy", in `keys/README.md` and in each release's signed notes. `scripts/check-keys.py`
  compares them with the file once it exists.

### 4. The offline Play boot

In Basic's boot of the offline system (ADR 0049, decision 1; one boot for all of Basic's stick), after the APK and
before the notes:
1. `bundletool add-transparency --bundle=to-sign-play/datapavan-basic-play-<version>-unsigned.aab
   --output=<memory>/datapavan-basic-play-<version>-transparent.aab --ks=datapavan-play-transparency.p12
   --ks-key-alias=datapavan-play-transparency --dex-merging-choice=reject`, the passphrase at the prompt;
2. `bundletool check-transparency --mode=bundle` on it, with the certificate, in memory;
3. the upload key's signature, as now (`jarsigner`): the transparency file covers the code files, which the upload
   key's signature does not change;
4. the signed bundle written to `signed-play/datapavan-basic-play-<version>.aab`, and the transparency certificate's
   SHA-256 written to the boot's report.

bundletool runs on the live system from the same jars, copied to stick A with their hashes by
`scripts/bundletool.sh --copy`, under the JDK already there.

### 5. The checks

- **On the main system, before the upload:** `scripts/play-transparency.sh check-bundle
  signed-play/datapavan-basic-play-<version>.aab`, from `keys/datapavan-play-transparency.pem`.
- **After Play serves it, by anyone:** with Basic installed from Play and the phone connected over adb,
  `scripts/play-transparency.sh check-phone` (bundletool's `check-transparency --mode=connected_device`, which
  reads the APKs installed for `org.visadahyu.datapavan.lite`), or `check-apks` on the phone's APKs pulled and
  zipped, `base.apk` and `split_*.apk` as the phone names them. Without the repository: `bundletool
  check-transparency --mode=connected_device --package-name=org.visadahyu.datapavan.lite`, then compare the
  fingerprint it prints with the published one. The website and the notes say how. The project runs it on a copy
  installed from the closed track's first 0.2.0 build, before production.
- **Read what bundletool prints, not its exit status.** bundletool 1.18.3 exits 0 when a check fails ("Verification
  failed because code was modified …", "… the provided public key certificate does not match the code transparency
  file", seen 2026-11-30). The script passes only on its two lines "Code transparency signature verified for the
  provided code transparency key certificate." and "Code transparency verified: code related file contents match the
  code transparency file."; anyone who runs bundletool alone reads them too.
- **Where the file is:** `BUNDLE-METADATA/com.android.tools.build.bundletool/code_transparency_signed.jwt` in the
  bundle, and `META-INF/code_transparency_signed.jwt` in the base APK that bundletool, as Play, makes from it.
- **Rehearsed:** `scripts/play-transparency.sh rehearse <unsigned bundle>` runs the whole path with throwaway keys:
  the file added, then the upload key's signature; the bundle checked; refused against another certificate; the APKs
  made from it for a phone, as Play makes them, checked; a changed `classes.dex` with every APK signed again with one
  key, as Play could, refused by name; and an RSA 2048 key refused ("Minimum required key length is 3072 bits").
  It passed on 2026-11-30 on a Play bundle of the branch `adr-0049` built by Gradle.

## Against the field

- **Above the usual standard for apps on Play:** few apps add code transparency; most leave the code's integrity on
  Play to Google. Signal publishes reproducible builds for Play; code transparency adds a check of the very APKs Play
  served, which a reproducible build alone does not give a user of Play.
- **At its limit:** the file covers code only (decision 2), which is how Android defines it. Nothing better exists for
  a Play-signed app; the other channels' APKs keep the project's own signature.
- **No frontier research is needed.** It is a documented feature of bundletool and Play.

## Consequences

- **One more long-lived key** in the offline session and on Basic's key stick, one more fingerprint to publish and
  check.
- **One more step in Basic's boot** (decision 4), written in `sign.sh` with the Play bundle's signing.
- **A check anyone can run** on a copy from Play, which the project names in its notes and on the website.
- **bundletool on stick A**, from the jars the build already pins, with no download.

## Record

**2026-12-08, the key made and the first bundle signed with it (decisions 3 and 4).** The maintainer ran
`play-sign.sh --make-upload-key` in an offline boot of the live system, with stick A and Basic's key stick only, the
upload key already on it since 2026-11-30. Four runs stopped before anything was made or written: two because the
stick did not open with the passphrase typed, two at the new passphrase's rules. The fifth made the key: RSA 4096,
alias `datapavan-play-transparency`, `CN=Datapavan Play code transparency, O=Visadahyu`, valid until 2076, on Basic's
key stick beside the upload key, under its own passphrase. The stick was closed and opened again read-only, every
earlier file unchanged and the new key the one made. The same run added the transparency file to the 0.2.0-ct2 bundle
that CI's run 47553161529 built from c2dd089b (SHA-256 `e2a43275…`, checked against that run's own hash when stick A
was prepared and again by the script), checked it against the certificate in memory, and signed it with the upload
key.

Back on the main system, on 2026-12-09: the signed bundle (`a7eddb6d…`) holds the unsigned bundle's 112 entries
unchanged, plus the transparency file and the upload key's signature; `jarsigner -verify` passes with the upload
certificate; `scripts/play-transparency.sh check-bundle` passes with the published certificate, and bundletool refuses
the bundle against the upload certificate. The certificate is
[keys/datapavan-play-transparency.pem](../../keys/datapavan-play-transparency.pem), SHA-256
`09:05:BE:50:54:09:EB:9B:95:8E:F4:5E:9D:26:FF:FD:66:2B:65:36:DB:42:82:E1:E2:1F:86:7E:64:C4:54:4E`, recomputed from the
file. The README's "Checking a copy" and `keys/README.md` show it, `scripts/check-keys.py` compares both with the file,
and `sign.sh` pins it. Left: the key, like every key until the first backup stick is written, has one copy (ADR 0049,
decision 4); the check of a copy Play serves (decision 5) follows the closed-track upload.

## Sources

Read on 2026-11-30.

- Android developers, "Code transparency for app bundles":
  https://developer.android.com/guide/app-bundle/code-transparency
- bundletool 1.18.3's own help, `bundletool help add-transparency` and `bundletool help check-transparency`, run
  from the jars in Gradle's cache through `scripts/bundletool.sh`
- The rehearsal of 2026-11-30 (`scripts/play-transparency.sh rehearse`), decision 5, and its record in RELEASE.md
