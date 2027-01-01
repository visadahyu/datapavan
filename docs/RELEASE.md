# Releasing Datapavan

Status: v0.1.0 and v0.1.1 were signed and published as pre-releases on 2026-11-06 and 2026-11-07, v0.1.2, Datapavan Basic 0.1.2, as the first full release on 2026-11-07 (its build is dated 2026-11-08, the day it was planned for), v0.2.1, Datapavan Basic and Datapavan Advanced 0.2.1, tagged on 2026-12-11 and published on 2026-12-13, after v0.2.0 was tagged and never released, and v0.2.2, Datapavan Basic and Datapavan Advanced 0.2.2, tagged on 2026-12-26 and published on 2026-12-27. This file says what the maintainer does by
hand, once before the first release and then for every release, and what the repository checks by
itself. The keys never touch an online computer ([DATA-PACKS.md](DATA-PACKS.md#keys), ADR 0024).

## Once, before the first release

These steps need the maintainer in person and an offline system. CI, the development computer's own
system and AI assistants never touch the keys.

Steps 1 to 3 were done on 2026-11-06, on a live Debian system with networking off. The public halves are
in [keys/](../keys/README.md), and the certificate's fingerprint is `FA:6A:24:04:2A:BC:AC:8B:D0:09:01:10:F7:04:FF:EF:E7:DA:D3:AD:F5:DB:38:FB:07:38:90:AB:4C:B1:FA:84`.
Datapavan Advanced's APK signing key was made on 2026-12-08 the same way, with `ceremony.sh --advanced` (ADR 0049,
decision 1), and its certificate's fingerprint is
`73:D9:D0:8A:38:26:3D:DC:0A:9C:7C:B2:F1:13:BD:28:F7:4B:E2:F1:14:76:BE:BC:58:E4:CC:51:F2:BA:94:03`.
The steps stay here for the day a key must be replaced. Step 4 was done on the same day, when the repository went public.

1. **The APK signing key**, made offline like the data-signing key: start a live USB system with
   networking off (for example Debian Live), with a JDK and the Android SDK's `apksigner` copied onto
   the stick, and make the key there:

   ```sh
   keytool -genkeypair -keystore datapavan-release.p12 -storetype PKCS12 -alias datapavan \
       -keyalg RSA -keysize 4096 -validity 18250 -dname "CN=Datapavan, O=Visadahyu"
   ```

   RSA 4096 is accepted by every Android version Datapavan supports and by every store. The keystore
   stays on encrypted offline media. A backup copy is proven before it is relied on: close the media, open it again
   read-only, compare every file, and sign something with the copy on it. A check of a copy in memory passes with no media at
   all, which is how the first set of keys was lost on 2026-11-05, before anything was signed with them. The key's certificate is what users and other apps
   compare, so it must outlive the project's releases: 18,250 days is 50 years. If the key is ever lost,
   no update can reach an installed copy (ADR 0024, point 1), unless a backup stick of it remains (step 8 below), from
   which "Restoring a key stick" rebuilds it; if it leaks, it is rotated as "Rotating a key" says, and the project
   says so publicly.
2. **The data-signing key**, as [DATA-PACKS.md](DATA-PACKS.md#keys) describes, and **a key for
   release notes**, in the same offline session. They are separate, so that a leak of one cannot
   forge what the other signs:

   ```sh
   signify-openbsd -G -c "Datapavan release notes key 1" -p datapavan-notes-1.pub -s datapavan-notes-1.sec
   ```

   The data key's public key's second line goes into `data/PACK` as a `key` line; both `.pub` files
   are published with the first release and in the README.
3. **The certificate's fingerprint**, read offline:

   ```sh
   keytool -list -v -keystore datapavan-release.p12 -alias datapavan | grep SHA256
   ```

   It goes into `data/app-signers` as Datapavan's own row (developer key, closed), so that the app's
   self-check ("Is this copy genuine?") and partner tools can judge a copy (ADR 0024, point 4), and
   into the README and the website.
4. **Private vulnerability reporting** turned on in the repository's settings when it goes public, as
   [SECURITY.md](../SECURITY.md) says. An e-mail address with an OpenPGP key waits for 1.0: its private
   key needs a device of its own, and until then mail to the project is not encrypted from end to end.

## Once, before 0.2.0: Advanced's key, the backups and Play's keys

From 0.2.0 each edition has a signing key of its own, every key is copied onto encrypted backup sticks (step 8; backup
1 was made on 2027-01-01 and read again, every file by its hash, after a whole loss of power the same day; 0.2.0, 0.2.1
and 0.2.2 were signed before it, at the maintainer's word), a rotation is rehearsed before it is
needed ([ADR 0049](decisions/0049-signing-keys-of-the-editions.md)), and Basic's bundle for Google Play carries a code
transparency file ([ADR 0057](decisions/0057-code-transparency-on-google-play.md)). These steps need the maintainer in
person and the offline system, in the strategy repository's start files, one command each. Bundletool's jars go to
stick A beside the JDK (`scripts/bundletool.sh --copy`), with their hashes. Every new passphrase is six random words
or more, written on paper, never typed on an online computer; no dice and no printed word list (the maintainer,
2026-12-05).

5. **Play's upload key and the code transparency key** (ADR 0031, ADR 0057), in one session, on Basic's key stick
   beside Basic's other keys, each with its own passphrase:

   ```sh
   keytool -genkeypair -keystore datapavan-play-transparency.p12 -storetype PKCS12 -alias datapavan-play-transparency \
       -keyalg RSA -keysize 4096 -validity 18250 -dname "CN=Datapavan Play code transparency, O=Visadahyu"
   ```

   Its certificate (`keytool -exportcert -rfc`) becomes `keys/datapavan-play-transparency.pem`. The code transparency
   key is never the upload key. Like every key on Basic's key stick, it is copied onto every backup stick (step 8),
   which is written again for it with `ceremony.sh --backup --reformat`. **Done:** the upload key on 2026-11-30, the
   code transparency key on 2026-12-08 in the boot that signed the 0.2.0-ct2 bundle (`play-sign.sh
   --make-upload-key`, which adds only the keys the stick lacks). Its fingerprint is in
   [keys/README.md](../keys/README.md).
6. **No shares.** The 2-of-3 shares this step rehearsed (`scripts/key-shares.mjs`, `shares.sh --rehearse`) were
   dropped by the maintainer on 2026-12-05, before the first real split: the backup sticks of step 8 replace them (ADR
   0049, decision 4). The backup and the restore from it are rehearsed in the strategy repository's QEMU harness on
   real-size throwaway keys.
7. **Datapavan Advanced's key**, on its own new encrypted stick with its own passphrase, on its own paper, never
   Basic's, as ADR 0049's decision 1 says:

   ```sh
   keytool -genkeypair -keystore datapavan-advanced-release.p12 -storetype PKCS12 -alias datapavan-advanced \
       -keyalg RSA -keysize 4096 -validity 18250 -dname "CN=Datapavan Advanced, O=Visadahyu"
   ```

   `ceremony.sh --advanced` makes it. Since it can erase a stick, `ceremony.sh` goes onto stick A only on the day
   it runs (`stage-tools.sh --ceremony-day`, which takes it only as committed and prints the commit) and removes
   itself after a success. The copy is proven as step 1 says: the stick closed, opened again read-only, and something
   signed with the copy on it. **Done on 2026-12-08** (its fingerprint is above): the stick was closed, opened again
   read-only with every file matching its hash, and the certificate read from the copy on it; stick A held no proof
   APK, so nothing was signed with it that day, and the backup's check and the first signing read it again.
8. **The pins, then the backup.** As soon as the keys exist, back on the main system, the fingerprints are written in
   `sign.sh` on stick A from the ceremonies' reports: `PUBLISHED_FP_ADVANCED`, `PUBLISHED_FP_UPLOAD` and
   `PUBLISHED_FP_TRANSPARENCY` beside Basic's `PUBLISHED_FP`. `ceremony.sh --backup` and its yearly check stop before
   any stick is read if either APK key's pin is empty, and stop before anything is written if a certificate they find
   has an empty pin or is not its pin, or if a pinned certificate is missing; an empty pin is accepted only for a key
   not yet made. `ceremony.sh --restore --from-backup` applies the same rule to its edition. `stage-tools.sh` also puts
   the product's `keys/` into stick A's `public/`, against which the sticks' public files, the data and notes keys'
   among them, are compared (one `public/` lacks is said as not compared). Then the backup, soon after Advanced's key
   and its pin exist, since Basic's keys have one copy until then, in one boot with `ceremony.sh` put on stick A for
   that day (`stage-tools.sh --ceremony-day`): `sudo bash ceremony.sh --backup` asks which backup (1 or 2), then
   Basic's key stick and Advanced's key stick one at a time, each opened read-only with its own passphrase and copied
   into memory, then the new backup stick, which it erases after `ERASE` and encrypts under the backup's own passphrase
   (labelled `dp-backup-1` or `dp-backup-2`). It writes `basic/` and `advanced/` as on the key sticks, each with its
   `SHA256SUMS`, and the record `BACKUP.txt`, and says success only after reopening the stick read-only from its paper
   and comparing every byte. It prints `BACKUP-SHA256SUMS`'s own SHA-256, which is recorded off the stick and printed
   again by each yearly check. A backup holds no passphrase. Backup 1 now, backup 2 once both editions are stable,
   each kept in a place of its own, apart from the key sticks and from the other backup; each backup's paper is kept
   apart from that backup and from the key sticks, with a second copy of each key's paper beside it, so that the loss of
   one place leaves a backup and the papers that open it and its keys. When a key is added (the code transparency
   key) or rotated, each backup is written again: `ceremony.sh --backup --reformat`, which first reads the old backup
   and stops, unless `REPLACE` is typed, if any file of it is not the same on the key sticks now or if it does not
   check. Once a year each is checked, read-only: `ceremony.sh --backup --check` writes nothing to it and says that it
   passed, or exactly what differs; a backup that fails is made again. `sign.sh`, `play-sign.sh` and `ceremony.sh`'s
   other modes refuse a backup stick as a key stick.
9. **The certificates published**, in one commit before the release: `keys/datapavan-advanced-release.pem` and
   `keys/datapavan-play-transparency.pem`; Advanced's rows in `data/app-signers` (`apps.tsv`: "Datapavan Advanced",
   closed; `signers.tsv`: grade 1, developer; `sources.tsv`: the published fingerprint); both fingerprints in the
   README's "Checking a copy", `keys/README.md`, this file, `site/hugo.toml` and the built pages; Advanced's
   `AllowedAPKSigningKeys`. `scripts/check-keys.py` compares every place with the files.
10. **The rotation rehearsal**, a gate of 0.2.0 and of every release after a change to these procedures:
    `scripts/release-rehearsal.sh --rotate`, with throwaway keys, both editions, on the Android 10, 12 and 13
    emulators and the newest one. Its result and date go into "The rotation rehearsal" below.
11. **Before 0.3.0: the submit key of the public record** ([ADR 0062](decisions/0062-transparency-log-of-releases.md),
    decision 2 and its amendment of 2026-12-26). A `signify` key of its own with a passphrase, made offline on Basic's key
    stick in a boot of its own after 0.2.2 is signed, never an APK key, the data key or the code transparency key; then the
    backup again with it (`ceremony.sh --backup --reformat`), compared with its public half on stick A. On the main system the
    public half goes into `keys/` as `datapavan-record-1.pub`, into `SubmitKeys.kt`, `keys/README.md` and the website, in
    the release commit with the monitor's first place (`scripts/log-monitor.py --from-zero --write-place`). The TXT
    record of the rate-limit token's key stands under `_sigsum_v1.datapavan.org`, whose value `sigsum-token record`
    prints; its private half stays on the computer that submits and can only spend the day's share. A release build that pins
    no submit key is no 0.3.0. Debug builds pin a made-up log's keys from `scripts/testdata` instead. *The key was made on
    2027-01-01, and the TXT record stands since 2026-12-30. The backup is written again after 0.3.0's publication: until
    then this key has one copy.*

## Every release

1. **Version.** Raise `versionCode` by one and set `versionName` and `RELEASE_DATE` in
   `android/app/build.gradle.kts`, and on the lines of Advanced and of the Play edition their own `versionCode` and
   the same `versionName` (one version line, ADR 0045 and ADR 0049, decision 6); move the changelog's "Unreleased"
   items under the new version, with the same date; write
   `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` (500 characters at most) and its
   translations, and Advanced's changelog, `docs/changelogs/advanced/<its versionCode>.txt` (500 characters at most;
   in the notes and the GitHub release only, until Advanced's F-Droid recipe gives it a store place); and the
   release's own statement, `docs/changelogs/notes/<version>.txt`, which `scripts/prepare-signing.sh` puts in the
   notes after the sentence to teach: what changed in that sentence, that the editions are previews until an
   independent review, and each release gate of ADR 0039 the release has not met, by name, with its plan (ADR 0039:
   "A gate that cannot be met yet is named in the release's notes"). If the interface changed, take the store images again with `scripts/store-images.sh`
   on an emulator with CI's image (`dp-api35-ci`) at a phone's size (`wm size 1080x2400; wm density 420`): the icon from the launcher
   icon's layers, and six screenshots per language in SystemUI's demo mode.
2. **Strings.** No `strings_untranslated.xml` is left under `android/*/src/main/res/values/`: strings added in
   English only wait there for ADR 0030's translations and review, and move into `strings.xml` with them, where
   `scripts/check-translations.py` holds them to every language (W5's third part). `scripts/prepare-signing.sh`
   refuses an edition while a module it carries still has one with entries. No build gate holds this: lint lets
   the file pass on purpose, and CI builds the release before the translations land.
3. **Checks.** `scripts/check.sh all`, the emulator scripts (`smoke.sh`, `verify-audit.sh`,
   `verify-plan.sh`, `verify-shortcuts.sh`, `verify-datapack.sh`, `verify-labels.sh`, `screenshots.sh`) on the CI image
   `dp-api35-ci`, and `scripts/reproducible.sh`, which builds the release twice from clean checkouts in
   different directories and fails unless the two unsigned APKs are identical. Then
   `scripts/release-rehearsal.sh --install` runs steps 5 and 6 for Basic with throwaway keys and puts the signed
   release build, the only one R8 shrinks, through the smoke test and the shortcut check on the
   emulator; `scripts/release-rehearsal.sh advanced` runs steps 5 and 6 for Advanced, whose
   release build `scripts/verify-network-release.sh` runs on the emulator. CI's emulator cannot run 32-bit ARM
   code, so the 32-bit build is tried by hand on the Android 11 emulator (`dp-api30`), which translates ARM code:
   `INSTALL_ABI=armeabi-v7a scripts/smoke.sh`, then `verify-audit.sh`, `verify-plan.sh` and `verify-shortcuts.sh`. The data pack scripts stay on
   CI's image: Android 11's file picker there would not pick a file that adb had put in Downloads
   (2026-11-07, with the 64-bit build too). For a release of Datapavan Advanced, `python3 -I scripts/dns-latency.py`
   on a residential network measures the names of direct apps against plain DNS and fails when the default ODoH pair
   is over the speed budget of [ADR 0039](decisions/0039-release-gates.md) or does not answer; its output goes into
   the release notes' record. CI must be green on the release commit, every emulator shard on Android 10, 12, 14 and
   15 among it (gate 3 of [ADR 0039](decisions/0039-release-gates.md)). Gate 3's evidence is a run of the workflow
   started by hand on the release commit, which runs every shard on every version whatever changed, and the release's
   record names that run. The runs of the branch main follows (`gate2`) are not that evidence: they skip what an earlier
   tree passed, so a documents-only commit's run carries nothing and rests on an earlier tree's proof. The notes name
   gate 3 as partly met, Android 11, 13, 16 and 17 not being in CI, and name each `KNOWN FAILURE` line of that run (listed
   in its jobs' summaries), with its version: Android 12 to 14 deleting the lock's key with the screen lock, and
   refusing a key tied to the screen lock while the phone has none ([ci-flakes.md](ci-flakes.md), "Known failures of
   Android"). Android 17 left CI's emulator checks on 2026-12-17, once CI's pinned Android 17 image lost its package
   service to its emulator's graphics on every shard under two GPU modes; it comes back with a newer emulator build for
   Android 17 alone, another GPU mode such as `guest`, or a google_apis 37 image that does not abort, each proved by a
   run of every shard ([ci-flakes.md](ci-flakes.md), run 50055542414). A CI check that failed
   while nothing it tests had changed goes into [ci-flakes.md](ci-flakes.md), with the run, the check, its
   cause and its fix, before the run is repeated.

   **The documents match the code** ([ADR 0039](decisions/0039-release-gates.md)). `scripts/check-truth.py`,
   part of `check.sh`, checks what a machine can read (below). Everything else that states how things
   stand is read against the code and the record by a reviewer other than its author, an independent
   model at least and a person when one is available. That covers versions, channels, mirrors, backups
   and what is built, in SECURITY.md, RESTRICTED-REGIONS.md, DATA-PACKS.md, REMEDIATION.md, CHANNELS.md,
   the datasets' LICENSE files, the roadmap's status and the website. A statement that is not true yet
   is changed or dated before signing, never left for the next release.
4. **Data pack.** Before the freeze, fetch the datasets anew with their converters and read what changed
   (`docs/DATA-PACKS.md`, "Publishing a pack"), Google's list of revoked attestation keys first: a key revoked since
   the last fetch passes the hardware check. If `data/` changed, raise the sequence in `data/PACK`, set its date, and sign the
   pack offline ([DATA-PACKS.md](DATA-PACKS.md#publishing-a-pack)).
5. **Signing, offline** (ADR 0049, decision 6: one tag, both editions, one notes file).
   **The tag first.** The release commit on `origin/main` is tagged `v<version>` and the tag is pushed before
   anything is signed: `release-build.yml` runs on it, and that run is the one compared here and the one attested
   ([PROVENANCE.md](PROVENANCE.md)). Its `SHA256SUMS` is downloaded from the run's artifact `release-files` and
   compared with the run's summary, read on the phone. Then three builders, each of which must agree:
   - **The development computer:** `scripts/prepare-signing.sh <directory> <CI's SHA256SUMS>` checks that the tag
     `v<version>` names the checked-out commit, and runs `scripts/reproducible.sh <commit> <Basic> <Advanced>
     <bundle> <directory>/SHA256SUMS.local`, which builds each file twice and fails unless both builds agree. It
     keeps each file only if CI's `SHA256SUMS` gives the same hash under the same name, and keeps CI's file as
     `<directory>/SHA256SUMS.ci`.
   - **F-Droid's image:** `scripts/fdroid-image-build.sh <commit> --out <image directory>` builds both APKs in
     F-Droid's build-server image, used by its pinned digest, from each edition's recipe as the commit holds it, and
     writes `SHA256SUMS` and `BUILDINFO`. It runs on the development computer's Docker.
   - **All three side by side:** `python3 -I scripts/compare-hashes.py --release ci=<directory>/SHA256SUMS.ci
     local=<directory>/SHA256SUMS.local image=<image directory>/SHA256SUMS` must end in `HASHES MATCH` before
     stick A is filled. A difference stops the release: no file is signed, and the cause is found first.

   `prepare-signing.sh` gathers: `to-sign/` with Basic's unsigned APK, the data pack's payload and `notes.txt`;
   `to-sign-advanced/` with Advanced's unsigned APK; `to-sign-play/` with Basic's Google Play bundle,
   `datapavan-basic-play-<version>-unsigned.aab`; each folder with its `SHA256SUMS`. The notes begin "Datapavan
   Basic and Datapavan Advanced <version>", give the commit, the data pack and its fingerprint once, then a block for
   each edition whose APK hash and certificate the offline boots fill in (`@@BASIC_APK_SHA256@@`,
   `@@BASIC_FINGERPRINT@@`, `@@ADVANCED_APK_SHA256@@`, `@@ADVANCED_FINGERPRINT@@`), and close with each edition's
   changelog and the sentence to teach. `prepare-signing.sh <directory> basic` or `advanced` prepares one edition,
   for rehearsals. Stick A carries the three folders to two boots of the offline system, each with only one key's
   medium attached, Advanced's first. Before asking for the first password, each boot prints the SHA-256 of every
   unsigned file it signs, which the maintainer compares with the tag run's summary, read on the phone.
   - **Advanced's boot**, with Advanced's stick alone:

     ```sh
     apksigner sign --ks datapavan-advanced-release.p12 --ks-key-alias datapavan-advanced \
         --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true \
         --v4-signing-enabled false --out datapavan-advanced-<version>.apk datapavan-advanced-<version>-unsigned.apk
     apksigner verify --verbose --print-certs --min-sdk-version 24 datapavan-advanced-<version>.apk
     ```

     into `signed-advanced/`, with its hash and certificate in the boot's report.
   - **Basic's boot**, with Basic's key stick: Basic's APK the same way (`--ks datapavan-release.p12
     --ks-key-alias datapavan`), the data pack (step 4), the Play bundle (ADR 0057: `bundletool add-transparency`
     with the code transparency key, checked in memory, then the upload key's signature) into `signed-play/`, then
     the notes with both blocks, Advanced's from `signed-advanced/`, which must match its report (step 6), then from 0.3.0 the
     public record's requests, one for each signed APK, the pack and `notes.txt`, into `signed-log/` (step 8), and last
     the tag's `SHA256SUMS` over `datapavan-basic-<version>.apk`, `datapavan-advanced-<version>.apk`, the pack,
     `notes.txt` and `notes.txt.sig`. It is not signed; the notes are, and they name each file's hash.

   The printed SHA-256 must be the edition's published fingerprint, and both v2 and v3 must say `true`. The
   schemes are named because apksigner's defaults depend on the APK: for minSdk 29 it signs with v3
   alone, which tools that read only v2 cannot check, and it writes a v4 `.idsig` file that no channel
   publishes (found by the rehearsal on 2026-11-05). `--min-sdk-version 24` makes `verify` report v2
   too, which it otherwise skips for this minSdk. A release after a rotation is signed as "Rotating a key" says.
   The published 0.1.2 keeps `datapavan-0.1.2.apk` and its notes of one edition.
6. **Release notes, signed.** The notes name the version, the commit, the data pack and its fingerprint, each
   edition's APK, its SHA-256 and its certificate's fingerprint (and "Rotated from:" after a rotation), each
   edition's changelog and the sentence to teach (ADR 0045, decision 4: "Genuine Datapavan Basic never has internet
   access. Genuine Datapavan Advanced uses it only for your apps' traffic and to look up names. …", with a link to
   [PRIVACY.md's list of each connection](../PRIVACY.md#what-datapavan-advanced-connects-to)), then
   the release's statement (step 1) and the build's provenance. They
   are signed once, in Basic's boot, with the release notes key (`signify-openbsd -S -e -s datapavan-notes-1.sec -m
   notes.txt`), so that users and channel operators can check them with `signify -V -e` (ADR 0024, point 3).
7. **Check what came back** on the main system, from the published keys only:
   `python3 -I scripts/verify-signed.py <directory> [<commit>]` checks the signatures of the notes and the data
   pack, that the notes name the release commit and its version, each edition's APK, its hash and its certificate
   against the edition's file in `keys/`, the pack's fingerprint, that the pack holds the data each APK carries,
   and that `SHA256SUMS` lists exactly the tag's files with the hashes the notes give. `scripts/play-transparency.sh
   check-bundle signed-play/datapavan-basic-play-<version>.aab` checks the Play bundle's code transparency file
   against `keys/datapavan-play-transparency.pem`. Then on `dp-api35-ci`, which has CI's emulator build and hardware,
   `scripts/verify-signed-release.sh <directory> basic` and `scripts/verify-signed-release.sh <directory> advanced
   [<to-sign-advanced/datapavan-advanced-<version>-unsigned.apk>]`: each edition must know itself genuine and refuse a
   damaged copy of the pack, and Advanced's network part runs as users get it (`verify-network-release.sh --signed`),
   its memory gated absolutely by the 36 MB budget and the baseline ([network-memory.md](network-memory.md)). Last,
   Advanced's memory is gated relatively too: the signed APK against the same commit's unsigned release from
   `to-sign-advanced/` (found beside `<directory>`, or given), which must hold the same files, measured in turn on the
   same emulator, A B B A, five cycles a block (`scripts/network-memory.sh --compare`, about 65 minutes); it fails when
   the signed release's footprint at `open`, `alone` or `after` is higher by an exact rank-sum test, Holm-adjusted to
   5 % for the run, by 5 % or more. Both gates apply.
   - **"its baseline was not compared"** in the release check's last line: the image, the emulator or the device is not
     the baseline's (`dp-api35-ci` updated by `sdkmanager`, most likely). If CI's activity shard compared the release
     commit and passed, its trend is checked; go on. Otherwise the release's memory has no trend check, only the budget
     and the relative gate: the maintainer decides whether to go on, and a new baseline is set before the next merge,
     as [network-memory.md](network-memory.md) says under "A baseline not compared". A value that could not be read
     fails the check: fix the reading.
   - **A failed relative gate:** identical builds fail it about 1 run in 100, a real 10 % rise at a gated point in 97
     or more. Run `ANDROID_SERIAL=<the emulator> scripts/network-memory.sh --compare <unsigned> <signed>` once more. If
     it passes, the first was a false failure (two in a row happen to identical builds about 1 run in 10,000): go on,
     and keep both runs' verdicts in the record. If it fails again, stop: the signed APK differs from the unsigned one
     in a way the files check does not see (its signing block, its alignment), and the two runs' dumps say where.
   - **The A40:** `ANDROID_SERIAL=<its serial> NETWORK_TEST_HOST=<this computer's address on wlp15s0>
     scripts/network-memory.sh --signed <the signed Advanced APK>`, about 25 minutes. It needs "Stay awake" on in the
     phone's Developer options, and refuses to start without it. Where it says the phone "does not reach this
     computer's test server", the load points are left out: this computer's firewall was opened on 2026-12-03 for the
     A40's address on `wlp15s0` only (TCP 8790 to 8791, UDP 8791), and the phone's address may have changed by DHCP
     (`adb shell ip -4 addr show wlan0`). Opening the rule for the new address needs sudo, so it is the maintainer's;
     or the run goes on without the load points, and the record says so.
   - **16 KB pages,** once per release: `scripts/emulator-shards.sh --alone --avd dp-api37-16k
     activity:verify-network-release.sh`. It measures the working tree's Gradle release
     (`android/app/build-advanced/outputs/apk/release/app-release-unsigned.apk`, signed with a throwaway key), not the
     release's APK: build it at the release commit first (`./gradlew -Pdatapavan.edition=advanced --project-cache-dir
     .gradle-advanced :app:assembleRelease`). Its image is not the baseline's, so the baseline is not compared, and
     the 36 MB budget at `open` and `alone` (33.1 MB at `open` on 2026-12-02) and the return after the load gate it.
   - **The record:** the A40's medians at its points, the 16 KB run's, and the relative gate's verdict lines go into
     [network-memory.md](network-memory.md)'s record, a paragraph for the release, in a commit after it.

   On `dp-api30`, put Basic's signed APK through `INSTALL_ABI=armeabi-v7a scripts/smoke.sh <apk>` and
   `verify-shortcuts.sh`.
8. **Publish.** From 0.3.0 (ADR 0062), first the public record, once every check of step 7 has passed: a log cannot forget,
   and a file that is entered and never published stays there under the project's name. The offline system signed one
   request for each signed APK, the data pack and `notes.txt` in step 5 and left them in `signed-log/`, which
   `scripts/log-submit.sh --check <signed> <signed-log> <version>` read with `verify-signed.py`. Step 7's record is on main
   ("The record", above). The four files' rows go into `transparency/published.tsv` as `published`, in a commit
   that reaches main before the files are entered, so that the monitor never meets the project's own entry first. Then
   `scripts/log-submit.sh --submit <signed> <signed-log> <version> <proofs> --step-7 <its commit> --token <key>` refuses
   until both are on main, enters the files, checks each proof with `sigsum-verify`, the engine and
   `scripts/sigsum_ref.py`, and writes `<file>.proof` for each and `datapavan-<version>.proofs` for the release. Where no log
   answers, nothing is published, and the same command is run again each hour: both logs and all three witnesses mend faults
   in Swedish working hours only, so a release is not planned for a Friday evening or a holiday. An urgent repair of a flaw
   that is being used may go out after six hours without its proof, at the maintainer's word each time, with a line that the
   proof follows; the proof must exist before the next pack is built. The whole proofs go into `transparency/proofs/` and the
   monitor's place forward (`scripts/log-monitor.py --write-place`), in a commit. A release that failed after its rows were
   written keeps them: `unsent` where nothing was entered, `unpublished` where it was; one signed again gets new rows; a
   withdrawn one's become `withdrawn`. An edition's published versions only go up: a repair of an older line after a higher
   version is refused by `scripts/check-published.py`, since phones would warn that the project did not publish it. The proofs
   go beside the files, outside `SHA256SUMS`, which was written before them.
   Then, on the main system, the tag run's attestations: for each of its three unsigned files,
   `gh attestation verify <file> --repo visadahyu/datapavan --signer-workflow
   visadahyu/datapavan/.github/workflows/release-build.yml --source-ref refs/tags/v<version> --source-digest <commit>
   --deny-self-hosted-runners`, and the same with `--predicate-type https://cyclonedx.org/bom` for its SBOM's
   attestation. A file that does not verify stops the publication, since the notes say the attestation exists. Then
   both signed APKs, the data pack, the notes, their signature, `SHA256SUMS`, and the two editions' SBOMs from the
   tag run (`datapavan-basic-<version>.cdx.json`, `datapavan-advanced-<version>.cdx.json`; ADR 0039, gate 5) on
   GitHub Releases under the tag `v<version>`, and under `download/` on the website, where `site/hugo.toml` names the
   current APKs, their hashes, sizes, tag and `release_code`, whose store changelog the download section shows. In the
   same commit the pages that say what Datapavan does beside others are brought to the new release, in all eight languages
   (the maintainer, 2026-12-23: always, with every release): `site/content/compare/` (each cell of the two Datapavan columns,
   "Where Datapavan is behind", and the version in the table's last row) and `site/content/what-apps-send/`; the page
   `/genuine-vpn/` follows `data/app-signers/` by itself. `scripts/check-truth.py` fails while the comparison names another
   version than the website offers. The other makers' columns are read again when their tools changed much, and at least every
   six months. That
   commit's message names the build it replaces, the `build` line of the live site's `/version.txt` read before the
   deploy, so that a withdrawal can find it from public sources ("Withdrawing a release"). After the deploy, open
   `https://datapavan.org/your-number/`: the app's page on the number and the SIM names that address for its sources. The
   tag was pushed in step 5. It is not signed, since none of the offline keys can sign a Git tag. The
   signed notes name the commit, so a tag moved later no longer matches them: compare with
   `git rev-parse v<version>^{commit}`. A key for tags can be added later, if `git verify-tag` should work too.
9. **Google Play.** The bundle from `signed-play/` is uploaded (the maintainer, in Play's console). Its mapping is R8's
   alone, which Play takes for its crash traces; Compose's group-key map is left out so that the bundle reproduces
   ([PROVENANCE.md](PROVENANCE.md)). Once Play serves
   it on the closed track, `scripts/play-transparency.sh check-phone` on a copy installed from Play checks that its
   code is the code the project signed (ADR 0057), before production.
   When Play opens Basic to everyone, the note on `/genuine-vpn/` that it is not yet there goes (`genuine.notes` in
   `site/data/text`, `NOTES` in `scripts/genuine-page.py`), with what the main page and `/compare/` say of it.
10. **F-Droid.** F-Droid builds from the tag. With reproducible builds it publishes the APK signed by
    the project only when its own build matches; each edition's recipe lists its own certificate's fingerprint.
    [fastlane/](../fastlane/) holds Basic's store texts, which F-Droid reads from the repository. Both editions are
    filed from 2027-01-28 ([CHANNELS.md](CHANNELS.md)).

## The website between a release's English and its publication

From the merge that writes a release's English (for 0.2.0, step A.2 of its plan) until step 8 publishes the release,
`main`'s `docs/site` describes a release that is not out, so it is not deployed. A change the live site needs in that
window, such as a news item or a fix, is built from the last published state:

1. **Find the live build's commit.** `curl -s https://datapavan.org/version.txt` gives its `build` line;
   `git log --format=%H -S<build> -- docs/site/version.txt` lists the commits that added or replaced it, and the oldest
   of them made it. Builds deployed before `/version.txt` existed (before 2026-12-03) carry none; for those, the
   maintainer's deploy record names the commit, until the next deploy carries the file.
2. **Change and build there,** on a branch from that commit: the change, then `scripts/build-site.sh`, whose own
   check (`check-site.py`) passes on it. The branch is not merged.
3. **Deploy that branch's `docs/site`,** and make the same change on `main` too, so that the release's site carries it.

## A tag that is never published

A flaw found between the tag (step 5) and the signing holds the release: nothing of it is signed or published, and the
fix comes as the next version, made as "Every release" says, every `versionCode` raised by one again so that no build
of the tag and of the fix share a code. The tag stays where it is, never moved or deleted, since its CI run and its
attestations name it. Its changelog section stays as it was written, marked as Keep a Changelog marks a release pulled
for a serious bug, `## [<version>] - <date> [YANKED]`, with a first paragraph that says it was tagged and never
released, and why; the next release's section and its statement (`docs/changelogs/notes/<version>.txt`) say the same.
`scripts/check-truth.py` then takes the tag as no release: the status lines and the website's download button stay on
the release before it, and the app is never built at its version again. The first was 0.2.0, tagged on 2026-12-10 and
held on 2026-12-11 for the flaw of [ADR 0042](decisions/0042-dns-of-apps-that-go-directly.md)'s point 6; 0.2.1 has the
fix.

## Withdrawing a release

When a published release does harm, such as a flaw that exposes its users or a build that breaks phones, it is
withdrawn: no channel offers it any more, the site no longer offers it and shows a notice, and the notice says why and
what to do. A withdrawal takes one edition or both: a flaw in Datapavan Advanced's network part withdraws Advanced
alone, and Basic stays offered. Android does not let an older version be installed over a newer one, so a withdrawal
stops new installs and updates only; the users who have it get the fix as a new release with a higher `versionCode`,
made as "Every release" says. A key that leaked is "Rotating a key", step 6, not this.

- **Who:** the maintainer decides to withdraw, and says which edition, which release and why. The GitHub and website
  steps are done by the maintainer or by whoever the maintainer names for them; Google Play and F-Droid are the
  maintainer's own, as their accounts are.
- **The notice,** written in advance in [withdrawal-notice.md](withdrawal-notice.md): a copy filled in with the
  edition, the version, the date, the reason in plain words and what to do, before any step below, so that every
  channel says the same. For an edition with no earlier release, as Datapavan Advanced 0.2.1 was, there is nothing to
  go back to, and for Datapavan Advanced 0.2.2 the release before it has the weaknesses that 0.2.2 repairs: the notice
  says to uninstall it, and what that deletes. It is not signed, since the notes key needs an
  offline boot and the notice must not wait for one; it names the version, whose signed notes stay published.
- **GitHub Releases:** the notice goes at the top of the release's text, and the withdrawn edition's APK is taken off
  it; the signed notes, their signature and `SHA256SUMS` stay, so that an installed copy can still be checked. When
  both editions are withdrawn, the release is also marked a pre-release, so that GitHub no longer calls it the latest,
  and the release before it is marked the latest again:

  ```sh
  gh release edit v<version> --notes-file <the filled notice, then the release's text>
  gh release delete-asset v<version> datapavan-<edition>-<version>.apk --yes    # for each edition withdrawn
  gh release edit v<version> --prerelease                                       # both editions only
  gh release edit v<previous> --latest                                          # both editions only
  ```

  The tag stays: the signed notes name its commit. Obtainium leaves pre-releases out unless its user asked for them,
  and finds no APK of a withdrawn edition in the release any more, so it should offer nothing new for it; this has
  not been tried. The notice is also opened as an issue and pinned.
- **The website:** the site stops offering the withdrawn edition and shows the notice, built from the live state as
  "The website between a release's English and its publication" says, never by deploying `main`. On a branch from the
  commit that made the live build (its `/version.txt`):
  - one edition: its `site/hugo.toml` values set empty (`advanced_apk` and the others for Advanced), and the notice;
  - both editions: a branch from the build the release's publication replaced, which the publication commit's message
    names (step 8), and the notice;
  - the notice, as the page `site/content/withdrawn/index.en.md` (the filled notice without its comment, with a
    `title`), and its title in `withdrawn` in `site/hugo.toml`, which every language's main page then shows in place of
    its status line, linking the page.

  Then `scripts/build-site.sh` there, the deploy of that branch's `docs/site`, the withdrawn APKs out of `download/` on
  the server, and `scripts/indexnow.py` as after any deploy. `main` keeps naming the withdrawn version until the fix
  is published: `scripts/check-truth.py` takes the newest tag as the current release and has no notion of a withdrawn
  one, so a commit that put the previous release back on `main` would fail it. The README's status line says, in a
  sentence of its own, that the version is withdrawn, with a link to the notice: the check reads the first date after
  the version's name in its sentence as the day it was published.
- **F-Droid** (from 2027): the maintainer files a merge request to `fdroiddata` that adds `disable:` with the reason to
  the withdrawn build in the withdrawn edition's recipe, and points `CurrentVersion` and `CurrentVersionCode` back at
  the build before. F-Droid offers it until its reviewers merge the request and its index is rebuilt. F-Droid's update
  bot may later point `CurrentVersion` at the withdrawn version's tag again; `disable:` still keeps that build out,
  and the fix's tag moves it on.
- **Google Play** (Datapavan Basic only): the maintainer halts the release in Play Console where Play allows it, and
  sends a release with a higher `versionCode` as soon as there is a fix. Google's help says that a release in a staged
  rollout can be halted; whether one rolled out to everyone can be, confirm in Play Console at the time. Play cannot
  give its users an older version, and Google's signature on Play's copy means only Play can serve it. A release on
  the closed track is replaced there the same way.

## Restoring a key stick

ADR 0049's decision 4, "The restore", when a key stick is lost or dead and a backup stick remains. One boot of the
offline system with stick A, on which `stage-tools.sh --ceremony-day` has put `ceremony.sh` for that day only, as
the strategy repository's `RESTORE-START-fa.md` says:

```sh
sudo bash ceremony.sh --restore --from-backup               # Basic's key stick
sudo bash ceremony.sh --restore --from-backup --advanced    # Datapavan Advanced's key stick
```

1. **Leaked or not.** The key is always restored first. It counts as leaked when the stick left custody and either
   passphrase may be known (a paper lost, seen, photographed or kept with it, or a passphrase typed anywhere but the
   offline system), or at any sign of a compromise ("Rotating a key"). Then `--rotate` is added. A dead stick that
   never left custody, or a lost one whose papers stayed safe, is no leak.
2. **Before the boot:** stick A with `ceremony.sh` put on it that day; one backup stick and its paper; a new stick in
   its sealed pack; a new passphrase of six random words or more on new paper, and with `--rotate` the old APK key's
   paper and a second new paper for the new key; the ceremony paper with the fingerprint; no USB hub, every stick
   straight into the computer. `sign.sh` on stick A must carry the edition's APK key pin, or the run stops before
   anything is read; for Basic, an upload or code transparency certificate on the backup whose pin is empty stops it
   before anything is written.
3. **The backup:** only a USB device that is mass storage alone is let in, and a device already in at the start that
   is not a plain stick is shown for the maintainer to confirm. The backup stick, recognised by its `dp-backup-1` or
   `dp-backup-2` label, is set read-only in the kernel, opened read-only with its paper's passphrase, and taken out
   again once the edition's folder is copied into a tmpfs of its own. Only that folder decides: it is checked against
   its `SHA256SUMS` and that file's line in `BACKUP-SHA256SUMS`; a damaged file of the other edition is reported, for a
   new backup after the restore, and a backup that fails is refused so that the other may serve.
4. **The certificates:** the APK key's, and for Basic the upload and code transparency certificates, must be the pins
   in `sign.sh`, and the public files the same as stick A's `public/`; the maintainer compares the APK key's groups
   with the ceremony paper and types `SAME`. A backup holds no key's passphrase, so the keys are proven by their bytes
   and certificates; `sign.sh` opens each with its paper's passphrase at the next release.
5. **The new stick:** shown, then erased after `ERASE`, with the same LUKS and filesystem labels, file names and
   `SHA256SUMS` as the lost one, under the new passphrase. It is closed, opened read-only with the passphrase typed
   again from the paper, and compared byte for byte, its certificates with the pins again. If the paper does not open
   it three times, it holds the keys under a passphrase the paper does not give: after `DESTROY` its key slots and
   LUKS header are erased while it is still plugged in, and the restore starts again on new paper. After a power cut,
   `--restore --from-backup --reformat` finishes the half-made stick, which holds the real key: it must carry the same
   label (none, for Basic's) and open with the new paper's passphrase.
6. **With `--rotate`:** the old APK key's passphrase is asked from its paper, since a backup holds none. After the
   restored stick is proven, the new key (`<key>-2`) and the lineage of step 2 below are made, the new key's
   passphrase is typed again from its own paper, and both are written on the stick, proven, and their certificate and
   lineage written to stick A's `public/`. The rest of "Rotating a key" follows outside that boot: every backup written
   again from the rotated stick (`ceremony.sh --backup --reformat`) before anything is signed with the new key, the
   publication, and the rotated release. Rotated signing is a change of its own, not built yet: until it is, `sign.sh`
   refuses a stick that holds a lineage, so the new key stays on the restored stick and its backups. For Basic, the
   stick's other keys leaked too, and each is replaced.
7. **After:** the backup stick goes back to its place the same day. The backups need no change without a rotation:
   the restored stick holds the same files. A lost stick found again is destroyed, never plugged in. Once a key has
   been read, every end of the run, a failure too, powers the computer off.

Until 2026-12-05 a key stick was restored from two of three share media (`ceremony.sh --restore`, without
`--from-backup`); that path stays in the script, tested, but no start file uses it (ADR 0049, decision 4).

## Rotating a key

ADR 0049's decision 3, for either APK key, in the offline system, for a suspected compromise, a change of key holder
or the algorithm's age. `<edition>` is `basic` (key `datapavan-release.p12`) or `advanced`
(`datapavan-advanced-release.p12`).

1. **The new key**, made as in step 1 or 7 above, named with its number (`datapavan-release-2.p12`,
   `datapavan-advanced-release-2.p12`), and copied onto every backup stick (`ceremony.sh --backup --reformat`)
   before anything is signed with it.
2. **The lineage**, signed by the key it replaces, with the old key's capabilities each named:

   ```sh
   apksigner rotate --out <edition>-lineage-2.bin \
       --old-signer --ks <old>.p12 --set-installed-data true --set-shared-uid false \
           --set-permission false --set-rollback false --set-auth false \
       --new-signer --ks <new>.p12
   apksigner lineage --in <edition>-lineage-2.bin --print-certs
   ```

   It holds certificates and signatures, no secret, and is published in `keys/` beside the new certificate.
3. **The new certificate recorded** in `data/app-signers` and everywhere step 9 above lists, in the release commit.
   The old certificate keeps its row, and its `.pem` stays in `keys/` under a name of its own: `check-keys.py`
   takes an edition's earlier row only for a certificate kept there, and refuses any fingerprint a published place
   shows that is no certificate in `keys/`.
4. **The rotated release,** for every supported version, with no v2 from then on, so that the old key signs nothing:

   ```sh
   apksigner sign --ks <new>.p12 --lineage <edition>-lineage-2.bin --rotation-min-sdk-version 29 \
       --v1-signing-enabled false --v2-signing-enabled false --v3-signing-enabled true \
       --v4-signing-enabled false --out datapavan-<edition>-<version>.apk datapavan-<edition>-<version>-unsigned.apk
   apksigner verify --verbose --print-certs datapavan-<edition>-<version>.apk
   apksigner lineage --in datapavan-<edition>-<version>.apk --print-certs
   ```

   `verify` must show the new certificate, with v3 true; `lineage`, the old certificate, then the new one. These are
   the flags the rotation rehearsal checks on every emulator (below).
5. **The notes** give the new certificate as the block's "Signing certificate SHA-256", and add "Rotated from:"
   with the old one. `verify-signed.py` checks it against the APK's lineage, which must end in the old certificate,
   then the new one. Every earlier signer in it must hold installed data alone, and must be a recorded row of the
   same edition's package in the release commit's `signers.tsv`, so a lineage made without step 2's flags, or from
   the other edition's key, fails there.
6. **After a compromise, also:** a public notice in the README, on the website and in the notes (which key, since
   when, what to do); the old certificate's row in `data/app-signers/compromised.tsv` with the date and the notice,
   `data/app-signers/update.py --marks-only` to write the mark into `signers.tsv`'s last column, and a data pack
   signed with the data key, which reaches Basic without an app update, once the user imports it. A copy signed with
   a marked key is then
   shown as one that cannot be confirmed, and a lineage through it makes no other key genuine. Releases up to 0.1.2
   read only the first six columns and ignore the mark.

## The rotation rehearsal

`scripts/release-rehearsal.sh --rotate` (`scripts/rotation-rehearsal.sh`) runs ADR 0049's seven steps with
throwaway keys for both editions. It is a gate of the release commit: a run on any other commit is a rehearsal of
the code then, and must run again on the release commit. Its record, newest first.

The two runs of 2026-11-30 were made on branch `adr-0049` before its rebase onto main 6004490f (2026-12-02), on code
without main's first start (Basic's question, Advanced's onboarding). The commits they ran on were never published,
and since the rebase they are on no branch: `c3e6d49c` below cannot be fetched or checked. Both are to run again on
the release commit.

- **2026-12-10, on gate2's `168f384a` (0.2.0's candidate, ADRs 0058 and 0059 in); both editions, on the Android 10,
  12, 14 (for 13) and 17 emulators, one at a time: PASS on steps 1 to 7, and on both editions' signed check.** Steps 1
  to 6 passed for both editions on every emulator, 49 checks; step 4 showed the race as meant (N+2 over a forged
  lineage A, C refused over N+1, accepted over N); step 7's throwaway keystore, split 2-of-3, was recovered by each
  pair. `verify-signed-release.sh` on `dp-api35-ci` passed for Basic and for Advanced, whose network part's memory now
  holds its budget: the open item of 2026-12-02 is closed. The rehearsal needed two fixes of its own first: its clone
  overwrote Advanced's own changelog of 0.2.0 and stopped at its second commit (`bfc07b55`), and it lacked the
  organisation table's submodule (`168f384a`). To run again on the release commit if these procedures change.
- **2026-12-02, on the rebased code, before the review's fixes, to run again on the release commit; commit
  `5fb177f9` of branch `adr-0049` (published); both editions, on the Android 10, 12, 14 (for 13) and 17 emulators,
  one at a time, alone on the computer: PASS on steps 1 to 6 and on Basic's signed check; Advanced's signed check
  failed its memory budget (open).** Steps 1 to 6 passed for both editions on every emulator, the first start (Basic's
  question, Advanced's onboarding) answered by taps after each fresh install; step 4 showed the race as meant (N+2
  over a forged lineage A, C refused over N+1, accepted over N). `verify-signed-release.sh` on `dp-api35-ci`: Basic
  passed; Advanced passed every check but the network part's memory, 46 MB with its screen open and 50 MB with the
  service alone against 48 MB, one reading each (main read 42 and 46 MB on the same computer on 2026-12-01, CI 43 and
  39). The run came before the review's fixes, so it did not check the step added since (Basic's audit judging
  Advanced's C copy) or the self-check's new words.

- **2026-11-30, the second run, before the rebase onto 6004490f, to run again on the release commit; commit
  `c3e6d49c` of branch `adr-0049`, never published; both editions, on the Android 10, 12, 14 (for 13) and 17
  emulators, two at a time: PASS on steps 1 to 7; Advanced's signed check failed its memory budget (open)**, with
  ADR 0049's flags (`--set-permission false` for the old key) after the editions stopped defining a permission of
  their own (the maintainer's way (b), ADR 0049, decision 3):
  - on the host, as in the first run: builds, signatures, lineages, `verify-signed.py` on N and on the rotated N+1,
    step 7;
  - on every emulator, for each edition: N+1 over the lineage A to B updates N and keeps it (the first install time,
    and the app's files on 10, 12 and 14), Android reports B with A in its past signers holding installed data alone
    (capabilities 1); N+2 signed with A alone is refused; N+2 over a forged lineage A to C is refused over N+1 and
    accepted over N (the race after a compromise, shown on purpose); the self-check says genuine with A and B in the
    data, genuine and "only an earlier key of Datapavan matched" with A alone, "leaked on 2026-12-01" for N with A
    marked, and "does not match" for C's copy;
  - the default targeting installs over N everywhere too: Android reports A (v3.0) as the signer on 10 and 12, and B
    (v3.1) on 14 and 17;
  - Advanced's signed check on `dp-api35-ci` (`--signed-check`), with no other emulator of this run up: genuine, the
    pack shown, a damaged copy and the pack again refused, and every network release check but the memory budget
    passed: 44 MB with the screen open and 48 MB with the service alone, against 48 MB, as in the first run with five
    emulators up. `verify-network-release.sh` fails a run over its budget, so this check FAILED, and with it the run
    as `--signed-check` asks it. The budget is `verify-network-release.sh`'s, not this rehearsal's; it is open, for a
    look of its own.
- **2026-11-30, the first run, before the rebase onto 6004490f, branch `adr-0049` at a commit never published, both
  editions, on the Android 10 (`dp-api29`), 12 (`dp-api31`), 14 (`dp-api34`, standing in for 13, whose image was not
  on the computer) and 17 (`dp-api37-16k`) emulators: GATE NOT MET.**
  - Passed on the host: the builds of N, N+1 and N+2 with the three states of the data; N signed with A; N+1 with B
    over the lineage A to B (v3 alone, `--rotation-min-sdk-version 29`); N+2 with A alone and with C over a forged
    lineage A to C; `verify-signed.py --keys` on the notes, the pack, both APKs and `SHA256SUMS` of N, and of N+1 with
    its "Rotated from:" lines, and a changed `SHA256SUMS` refused; step 7, a throwaway keystore split 2-of-3, each
    pair recovering it and signing with its certificate.
  - **Refused on every emulator, for both editions:** N+1 over the lineage with ADR 0049's flags,
    `INSTALL_FAILED_DUPLICATE_PERMISSION`: each edition redefines its own permission,
    `<package>.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` (AndroidX's), which the old key may redefine only with the
    permission capability that `--set-permission false` takes away. The default targeting is refused the same way on
    14 and 17; on 10 and 12 it installs, with A still the signer.
  - **With A's permission capability kept**, on every emulator and for both editions: N+1 updates N and keeps it (the
    first install time, and the app's files on 10, 12 and 14, where root reads them), Android reports B with A in its
    past signers (capabilities 5); N+2 with A alone is refused; N+2 over A to C is refused over N+1 and **accepted
    over N**, the race after a compromise; the self-check says genuine with A and B in the data, genuine and "only an
    earlier key of Datapavan matched" with A alone, "leaked on 2026-12-01" for N with A marked, and "does not match"
    for C's copy.
  - On CI's image (`dp-api35-ci`, `--signed-check`), `verify-signed-release.sh` on the rehearsal's signed N: Basic
    passed. Advanced knew itself genuine, showed the pack, refused a damaged copy and the pack again, and its network
    part passed every release check but its memory: 41 MB with the screen open and 48 MB with the service alone,
    against a budget of 48 MB, so `verify-network-release.sh` failed it, on a computer running five other emulators.
  - The maintainer decided the same day that the editions define no permission of their own (ADR 0049, decision 3),
    and the second run above passed.

## What the repository checks by itself

- The build fails if any component adds the INTERNET permission, and `verifyApkRelease` checks the
  native library and its JNI export.
- `scripts/reproducible.sh` compares two builds of the same commit. `scripts/compare-hashes.py --release` fails
  unless both APKs come from CI, the development computer and F-Droid's image, and the Play bundle from CI and the
  development computer, with one hash and one name each; its self-test, which `check.sh data` runs, plants each
  difference. `scripts/prepare-signing.sh` keeps no file whose hash differs from CI's run on the tag.
- `scripts/sbom.py --check`, after `check.sh android`'s builds, fails if a library on an edition's classpath is not
  listed with its pinned hash and licence, or if the organisation table is missing; `--self-test` runs in
  `check.sh data`.
- `check.sh data` holds the submodule `data/asn-table` to the commit the tree pins and its `asn.bin` to the SHA-256
  both `SOURCE` files give, and `.gitmodules` to each submodule's `path` and `url` alone. A release build of Advanced
  without the table stops.
- `scripts/check-receivers.py` fails if a receiver registered at run time takes anything but a protected system
  broadcast, and, with `--apk` in `check.sh android`, if a release APK holds androidx.core's receiver permission, or
  its dex calls a `registerReceiver` method (on `Context` or any other class) anywhere but inside
  `SystemBroadcasts.register`, or a number of times other than `SystemBroadcasts.kt` makes.
- `scripts/verify-signed.py --self-test`, in `check.sh data`, reads a rotated release's lineage as apksigner prints
  it, each capability and the old signer's row checked, with each fault planted.
- `scripts/check-keys.py` fails if either edition's fingerprint, the code transparency fingerprint or a key in
  the README, the website, an F-Droid recipe, `data/PACK` or `data/app-signers` differs from the files in `keys/`,
  if a place names a certificate for Advanced before `keys/` holds it, if the two editions share a certificate, or if
  `signers.tsv`'s compromised marks are not `compromised.tsv`'s. `scripts/check-keys-test.py` plants each mismatch
  with a throwaway certificate and fails if one goes unseen.
- `scripts/key-shares-test.mjs` checks the script of the split backup that ADR 0049 used until 2026-12-05 (the
  rotation rehearsal still uses it) with fixed vectors of the pinned library, an interpolation of its own and round
  trips through share files.
- `scripts/check-truth.py` fails if a public document disagrees with its source:
  - the release tags against the changelog, the status lines of the README, SECURITY.md, CHANNELS.md and
    this file, the app's version and build date, and the website's download button. Before a release
    candidate's tag, which is pushed just before signing (step 5), the one dated section without a tag may be
    the version the app is built as, newer than the latest tag, with the date built into it. From that tag to
    the publication commit (step 8), the status lines and the download button keep naming the release the
    website offers, the older tag that `site/hugo.toml`'s `release_tag` names;
  - the ADR files against their index and DESIGN.md's table;
  - the roadmap's and DESIGN.md's dates against the newest decision and release;
  - the minimum Android version and the UI languages against the build;
  - the datasets' counts against their rows;
  - the README's milestones against the roadmap.

  `scripts/check-truth-test.py` plants one false statement for each check and fails if it goes unseen.
  CI runs both on every push, documents only included.
- `scripts/release-rehearsal.sh` signs a release build and its notes with throwaway keys and checks
  the schemes, the certificate, the version, the permissions and the notes' signature; with `--rotate`, the key
  rotation above. `scripts/play-transparency.sh rehearse` runs code transparency's path with throwaway keys.
- `ThemeTest`, `scripts/plain-language.py` and `scripts/screenshots.sh` keep the interface's contrast,
  wording and touch targets.
