# 0049. A signing key for each edition, ready to rotate, backed up on encrypted sticks

- Status: Accepted (by the maintainer on 2026-11-15)
- Date: 2026-11-14
- Decided by: the maintainer, 2026-11-14 (decisions 1 to 6); decision 4 replaced at the maintainer's word on
  2026-12-05, the split backup by encrypted backup sticks of every key (the Record, 2026-12-05); drafted with AI help.
- Amended on 2026-12-15 by [ADR 0062](0062-transparency-log-of-releases.md), accepted by the maintainer that day: the
  Sigsum submit key on Basic's key stick and in the backups (decision 4), the proofs outside `SHA256SUMS` and the
  key that signs the entries (decision 6).
- Builds on: ADRs [0018](0018-app-signing-certificates.md), [0024](0024-fake-copies-of-datapavan.md),
  [0031](0031-datapavan-basic-on-google-play.md), [0039](0039-release-gates.md),
  [0043](0043-release-integrity-and-repository-controls.md) and [0045](0045-three-editions-of-one-app.md).
- See also: [docs/RELEASE.md](../RELEASE.md), whose first steps, "Once, before 0.2.0", "Restoring a key stick" and
  "Rotating a key" hold the procedures below; the
  README's "Checking a copy", which says that each edition has a key of its own and shows both fingerprints, Advanced's
  since its key was made on 2026-12-08 (the Record); ADR 0018's matching of a signing history (decision 5).

## Context

Datapavan Basic 0.1.2 is signed with one key. The maintainer made it on 2026-11-06 on a live Debian system with
networking off: RSA 4096, PKCS12, valid for 50 years, certificate fingerprint `FA:6A:24:04:…:4C:B1:FA:84`
([keys/](../../keys/README.md), [RELEASE.md](../RELEASE.md)). The data-signing key and the release-notes key were
made in the same session and are separate from it. Its backups are whole copies on encrypted offline media.

Datapavan Advanced's first release, 0.2.0, comes from the same commit as Datapavan Basic 0.2.0, since the two
share one version line. Nothing yet says which key signs it. The scripts already prepare and rehearse Advanced
(`scripts/prepare-signing.sh`, `scripts/release-rehearsal.sh`), and RELEASE.md's step 4 shows one keystore,
`datapavan-release.p12`, for either edition.

Four things need deciding before that release:
- **Basic judges Advanced from outside** ([ADR 0045](0045-three-editions-of-one-app.md), decision 2), first by its
  signing key. That holds only if Basic's key is not also Advanced's. With one key, whoever holds it can forge
  updates of both, and the judge falls with the judged.
- **No way to replace a key.** RELEASE.md says that if the key leaks, "the project must say so publicly and ask
  users to reinstall". APK Signature Scheme v3 lets an update move an installed app to a new key. Nobody has
  rehearsed it here, and it has limits on Android 10 to 12 (decision 3).
- **The backups are whole copies.** Each copy is the key, protected by its passphrase alone, and the backup works
  only while the maintainer remembers that passphrase. The second key holder that ADR 0039 requires for 1.0 has no
  way in.
- **One release, two editions.** `prepare-signing.sh` writes a `notes.txt` and a `SHA256SUMS` for one edition in a
  directory of its own. Two such sets in one release would collide.

## Decision

### 1. A separate offline key for Datapavan Advanced

- **Made and kept as Basic's is.** The maintainer makes it on a live USB system with networking off, with
  RELEASE.md's step 1:
  - `keytool -genkeypair -keystore datapavan-advanced-release.p12 -storetype PKCS12 -alias datapavan-advanced
    -keyalg RSA -keysize 4096 -validity 18250 -dname "CN=Datapavan Advanced, O=Visadahyu"`;
  - its own encrypted offline medium and its own passphrase, never Basic's;
  - never on an online computer. CI and AI assistants never touch it. This ADR made no key.
- **Each edition is signed in its own boot of the offline system,** with only that edition's medium attached.
  Both keys still pass through the same live system image. A compromised offline system would reach both, and
  this decision does not cover that. It covers the leak of one medium, one passphrase or one holder.
- **Why.** Basic is the offline app that checks Advanced from outside, so the two must not fall to one secret.
  A shared key would buy nothing:
  - the editions have no signature-level interface, since Advanced reads its own log (ADR 0045, decision 10);
  - `android:sharedUserId` is refused (decision 9);
  - neither defines a signature permission for the other.

  Separate keys also keep the editions clear of a platform bug that apksigner describes for Android 11 and earlier:
  when apps share a signer in their lineages, capabilities set for it in one app's lineage are applied to the
  others. Two editions that share no signer cannot meet it.
- **Unchanged:**
  - **Basic on Google Play** keeps its own package, `org.visadahyu.datapavan.lite`, under Google's key
    ([ADR 0031](0031-datapavan-basic-on-google-play.md)).
  - **The data-signing key and the release-notes key** stay one each, shared by both editions. They sign data and
    notes that name both editions. Neither APK key can forge what they sign, which decision 3 relies on.
  - **Enterprise's key** is decided with stage 2.

### 2. Each edition knows the other's certificate

- **`data/app-signers` gains Advanced's rows,** for `org.visadahyu.datapavan.advanced`:
  - `apps.tsv`: "Datapavan Advanced", closed (one developer key on every channel);
  - `signers.tsv`: grade 1, controller `developer`;
  - `sources.tsv`: the published fingerprint.

  They are added in the commit that publishes the fingerprint, before 0.2.0, so that both editions' 0.2.0 builds
  carry them. Basic's rows are there already.
- **What this gives:**
  - Basic shows a copy of Advanced under any other key as modified (ADR 0018, decision 6: closed, grade 1,
    fresh).
  - Advanced's self-check ([ADR 0024](0024-fake-copies-of-datapavan.md), point 5) reads its own row.
  - Advanced knows Basic's certificate.
  - Either certificate under the other edition's package is a modified copy. Under any other package it is a
    disguised Datapavan, as Basic's is today.
- **Both fingerprints are published wherever Basic's is today:**
  - the README's "Checking a copy";
  - `keys/` (`datapavan-advanced-release.pem` and keys/README.md);
  - the website: `site/hugo.toml` and the pages in `docs/site/`, in every language;
  - Advanced's own F-Droid recipe (`AllowedAPKSigningKeys`);
  - every release's signed notes;
  - an entry for AppVerifier.

  SECURITY.md lists no fingerprint (checked on 2026-11-14), so it gains none. `scripts/check-keys.py` compares every
  place with both certificate files.

### 3. Ready to rotate

**What Android does** (sources at the end):
- **v3 rotation.** Since Android 9, a v3 signature can carry a *proof-of-rotation*: a lineage of certificates in
  which each one signs the next. An update signed with the newest key and carrying the lineage replaces an
  installed copy signed with an older one. `apksigner rotate` makes the lineage.
- **Capabilities of the old key.** These are set at rotation:
  - installed data, without which the app's data does not move to the new key;
  - shared UID;
  - signature permissions;
  - authenticator access;
  - rollback.

  apksigner warns that rollback "effectively removes any benefit of signing certificate rotation since a
  compromised key could retake control of an app".
- **A rotation is signed by the key it replaces.** `--old-signer` must be the lineage's newest certificate, so a
  lost key cannot be rotated away afterwards.
- **v3.1, Android 13.** It changes what "Android 9 and later honour it" means in practice:
  - **Signing.** By default, apksigner puts a rotated key into a v3.1 block, which only Android 13 and later read.
    Android 9 to 12 then keep verifying the original signer in the v3.0 block. With `--rotation-min-sdk-version`
    of 32 or lower, the rotated signer goes into the v3.0 block, which every version from Android 9 reads.
  - **Google's advice.** It states that "APK key rotation is not recommended for Android 12 (API level 31) and
    earlier", and that v3.1 "addresses some of the known issues" of v3 rotation. Neither page lists those issues.
    The one apksigner names, the shared-signer bug above, does not apply here.
  - **v2 needs the oldest key.** If v1 or v2 signing stays on, apksigner needs the lineage's oldest signer to make
    them. The old key would then go on signing every release.

  So for Datapavan, whose minimum is Android 10, with the default targeting a rotation would leave phones on
  Android 10, 11 and 12 trusting the old key for as long as a v3.0 block is signed with it. After a compromise or a
  change of holder, that is the case that matters.

**The decision:**
- **Rotation covers every supported version.** The rotated release is signed with
  `--rotation-min-sdk-version 29`, and v2 is turned off from that release on. After the rotation, the old key signs
  nothing.
  - Android 10 and later check the v3 signature. v2 served Android 7 and 8 and outside tools that read only v2,
    which then can no longer check a release.
  - Because Google advises against rotation on Android 12 and earlier, the rehearsal below must pass on the Android
    10, 12 and 13 emulators and on the newest one.
  - If it finds a fault on 10 to 12 that cannot be worked around, the fallback is the default targeting. The
    release notes and the website then say plainly that phones on Android 10 to 12 keep trusting the old key, and,
    after a compromise, that their users must reinstall from a checked source.
- **The old key's capabilities:** installed data on, everything else off: `--set-installed-data true
  --set-shared-uid false --set-permission false --set-rollback false --set-auth false`. Each flag is named, so that
  apksigner's defaults decide nothing. The rehearsal checks that both editions still update and work with these
  settings.
- **No permission of the editions' own** (the maintainer, 2026-11-30, «بله، راه ب», after the rehearsal's finding in
  the record below). Android lets an update redefine a permission the app defines only if the old key keeps the
  permission capability, so an app that defines one cannot take that capability from a key that leaked. The editions
  therefore define none, and a rotation revokes every capability of the old key but installed data, on each phone
  that installs the rotated release; a phone not yet updated still trusts the old key in full (the race, step 4 of
  the rehearsal below):
  - androidx.core's `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` is removed from both editions' manifests, and
    `allowedPermissionDefinitions` in the build is empty, so that a library cannot bring a permission back unnoticed;
  - every receiver registered at run time goes through `SystemBroadcasts.register` and takes only protected system
    broadcasts, which no app can send (AOSP's `protected-broadcast` list): not exported from Android 13, or exported
    where the system's sender is another process (SystemUI's USER_PRESENT); below 13, with no permission, which is
    safe only for such broadcasts;
  - `scripts/check-receivers.py`, part of `scripts/check.sh`, fails the build for a registration anywhere else, for an
    action outside that list or one that AOSP's list (as recorded in `scripts/testdata/aosp-protected-broadcasts.txt`)
    does not protect, and for a release APK that still names the permission or holds the code that builds it; a
    self-test plants each.
- **What triggers a rotation:**
  - **A suspected compromise.** Any sign that a private key or its passphrase left the offline media: a key medium
    that left custody while either passphrase may be known (a paper lost, seen, photographed or kept with it, or a
    passphrase typed anywhere but the offline system), a medium seen, an APK under the key that the project did not
    release (found in the transparency log, by a user or by a channel), or a signing nobody remembers making. The
    rotation is started at once. If the key's medium is gone, decision 4 restores it first and the rotation follows
    from the restored medium, since a rotation is signed by the key it replaces.
  - **A change of key holder.** Someone who held a key, or a backup of it with the backup's passphrase (two of its
    shares, before 2026-12-05), leaves that role. A holder who joins needs no rotation.
  - **The algorithm's age.** Once a year, at the year's first release, the keys are checked against NIST's
    transition guidance (SP 800-131A) and what Android and the stores accept. A key is rotated when RSA 4096 with
    SHA-256 is deprecated for signatures, or no longer accepted by Android or by a store the edition ships through.
  - **Not a trigger:**
    - the loss of a backup stick whose papers stayed safe: a new backup is made from the key sticks (decision 4);
    - the loss of the working medium while a backup remains, when it does not count as a compromise (above): a
      dead medium that never left custody, or a lost one whose papers stayed safe. The key is restored from a
      backup (decision 4, "The restore").

    A key lost with no backup left, or whose passphrase is lost with its paper, cannot be rotated. Installed copies
    then get no update, and their users must install a new app, as RELEASE.md says today.

**The procedure, for either key.** RELEASE.md takes it when this ADR is accepted. In the offline system:
1. **Make the new key** as in decision 1, named with its number (`datapavan-release-2.p12`,
   `datapavan-advanced-release-2.p12`). Copy it onto every backup stick (decision 4, `ceremony.sh --backup
   --reformat`) before anything is signed with it.
2. **Make the lineage:**

   ```sh
   apksigner rotate --out <edition>-lineage-2.bin \
       --old-signer --ks <old>.p12 --set-installed-data true --set-shared-uid false \
           --set-permission false --set-rollback false --set-auth false \
       --new-signer --ks <new>.p12
   apksigner lineage --in <edition>-lineage-2.bin --print-certs
   ```

   The lineage holds certificates and signatures, no secret. It is published in `keys/` beside the new
   certificate.
3. **Record the new certificate** in `data/app-signers` and everywhere decision 2 lists, in the release commit.
   After a compromise, the old certificate is marked compromised (below).
4. **Sign the rotated release:**

   ```sh
   apksigner sign --ks <new>.p12 --lineage <edition>-lineage-2.bin --rotation-min-sdk-version 29 \
       --v1-signing-enabled false --v2-signing-enabled false --v3-signing-enabled true \
       --v4-signing-enabled false --out datapavan-<edition>-<version>.apk datapavan-<edition>-<version>-unsigned.apk
   apksigner verify --verbose --print-certs datapavan-<edition>-<version>.apk
   apksigner lineage --in datapavan-<edition>-<version>.apk --print-certs
   ```

   `verify` must show the new certificate as the signer, with v3 true. `lineage` must show the old certificate,
   then the new one. The rehearsal settles the exact flags before any real use.
5. **The notes** give the new certificate as "Signing certificate SHA-256" and add "Rotated from:" with the old
   one. `scripts/verify-signed.py` reads the APK's lineage: every earlier signer must hold installed data alone and
   be recorded for the same edition's package in the release commit (the review of 2026-12-02, K-3).
6. **After a compromise, also:**
   - a public notice in the README, on the website and in the notes: which key, since when, and what to do;
   - a data pack that marks the old certificate. It is signed with the data key, which the leaked APK key cannot
     forge, so it reaches Basic without an app update, once the user imports it ([DATA-PACKS.md](../DATA-PACKS.md)).

**How `data/app-signers` and the Verifier treat a lineage:**
- **One row per certificate.** A package keeps a row for every certificate in its lineage, as Signal's two rows do
  today. `update.py` already records a lineage's older certificates.
- **After a planned rotation,** the old row stays valid. A copy signed with the old key (an earlier release), or
  one whose history holds it, is genuine (ADR 0018, decision 5).
- **The transition.** A Basic whose data predates the new row shows a rotated Advanced as "genuine, only an older
  key matched" until its data or the app is updated.
- **A compromised certificate gets a mark** in `signers.tsv`. The build decides its format: a column, or a value
  with the date. A leak belongs to a key, so the mark is on every row that holds the certificate, whatever the
  package (the review of 2026-12-02, K-2). Then:
  - **A copy whose current signer is that certificate** is no longer shown as genuine: "signed with a key its
    developer reported as leaked from <date>; this copy cannot be confirmed; update, or reinstall from a checked
    source". *(Since 2026-12-30, with the first such mark, on Lantern: the date is Datapavan's, "Datapavan counts it as leaked from <date>", as a developer may
    give none; and no update is promised to end the warning, as a developer may go on signing with the key for a while.)* An app under another package name signed with it may be a build under another name or anything
    whoever holds the key made, and is told so in words of its own (the review of 2026-12-02, C-8). It is not shown
    in red as modified, since genuine earlier releases carry the same key.
  - **A copy whose current signer is unknown** is never made genuine by a compromised certificate in its history.
    Whoever holds the old key can make a lineage to a key of their own, and can extend any published lineage
    through it. So the newest recorded certificate of the history decides, found by walking back from the current
    signer and passing over certificates the list does not hold: if it is compromised, the copy is not genuine,
    whatever sound certificates come before it; if not, the copy is genuine, "only an older key matched". This is
    the change to ADR 0018 named above (the review of 2026-12-02, K-1, found that an earlier, unleaked certificate
    first in the history was enough).
  - The self-check reads the same rows.
- **The Verifier** ([ADR 0040](0040-own-safety-in-an-untrusted-environment.md); a mode of Basic) applies the same
  rules wherever it compares an edition's signing certificate. It pins a certificate between checks. When that
  certificate changes, the change is accepted only if the new certificate is the recorded successor of the pinned
  one in the lineage, and it is shown as a rotation with its date. Any other change is reported.
- **Outside tools.** AppVerifier compares one value, which fails after a rotation (ADR 0018). Its entry changes with
  the rotated release, and the notes say that copies not yet updated still show the old value. F-Droid's recipe
  lists the new certificate. Whether F-Droid's client, and its copying of the developer's signature onto its own
  reproducible build, handle a lineage is checked before a rotation. Neither edition is on F-Droid before
  2027-01-28.

**The rehearsal, a gate of Datapavan Advanced 0.2.0** (with ADR 0039's gates), and of every release after a
change to these procedures. `scripts/release-rehearsal.sh` gains a rotation mode, run for each edition with
throwaway keys on the Android 10, 12 and 13 emulators and the newest one:
1. **Before:** release N, signed with key A as today, installed, with data of its own (an audit run).
2. **The rotation:** A to B with the flags above. Release N+1 is signed with B, targeted at API 29, without v2.
   `adb install -r` must keep the app and its data, and Android must report B as the signer, with A in the history.
3. **The old key alone:** an N+2 signed with A alone is refused on every emulator.
4. **A forged lineage:** an N+2 signed with a third key C, over a lineage A to C:
   - refused on a phone that already has N+1;
   - accepted on a phone still at N.

   The second result is shown in the output on purpose: after a compromise, phones that have not yet updated are
   in a race, which is why the notice and the data pack matter.
5. **The self-check, on N+1:**
   - with both A and B in the data: genuine;
   - with A alone: genuine, "only an older key matched";
   - with A marked compromised: N shown as not confirmed, and C's copy as modified.
6. **The default targeting,** run once too, to record what Android 10 to 12 do with it.
7. **A recovery from shares** of a throwaway keystore (decision 4 until 2026-12-05). The backup sticks that replaced
   the shares, and the restore from them, are rehearsed in the strategy repository's QEMU harness on real-size
   throwaway keys; this step stays in `scripts/rotation-rehearsal.sh` until the rehearsal is next changed.

The result and its date go into RELEASE.md, as the rehearsal of 2026-11-05 did.

### 4. Encrypted backup sticks of every key

Replaced on 2026-12-05 at the maintainer's word: the split backup decided on 2026-11-14 was too heavy for one person
to keep (the Record, 2026-12-05). Its text stays below, under "Decision 4 until 2026-12-05", for the history; where
it and this section differ, this section holds.

- **Two key sticks, as decision 1 makes them.** Basic's (LUKS with no label, ext4 `datapavan-keys`) holds Basic's
  APK key, the data-signing and release-notes keys, Play's upload key, once it is made, the code transparency
  key (ADR 0057), and from 0.3.0 the Sigsum submit key (ADR 0062). Whoever takes that stick and its passphrases holds
  Basic's APK key, the data key and the submit key together, and could sign a Basic APK and log it; only the monitor of
  the log, which sees every entry, catches it (ADR 0062, decision 2). Advanced's (LUKS `datapavan-advanced`, ext4 `dp-advanced-keys`) holds Advanced's APK key.
- **Backup sticks of every key.** An encrypted stick (LUKS2 and ext4, both labelled `dp-backup-1` or `dp-backup-2`)
  holds every file of both key sticks: `basic/` and `advanced/`, each exactly as on its key stick with that stick's
  own `SHA256SUMS`, and `BACKUP.txt`, a record of what came from where (each stick's labels, its files and their
  SHA-256s, its certificates' fingerprints), all three listed in `BACKUP-SHA256SUMS`. It holds no passphrase: each
  key's stays on that key's paper, and the backup's on the backup's own paper.
  - **One now, a second once both editions are stable,** each kept in a place of its own, apart from the key sticks
    and from the other backup.
  - **Made soon after Advanced's key and its pin exist:** until then Basic's keys have one copy, on Basic's key stick,
    and `--backup` needs both key sticks.
  - **Written again** when a key is added (Play's code transparency key, which comes after this amendment) or a key
    rotated; a key stick restored without a rotation holds the same files, so the backups need no change:
    `ceremony.sh --backup --reformat`, which writes only a stick with the chosen backup's label that opens with that
    backup's passphrase, and first reads the old backup: if any file of it is not the same on the key sticks now (keys
    may be added, never changed or dropped), or if it does not check, it shows what and stops unless `REPLACE` is
    typed.
  - **Its `BACKUP-SHA256SUMS`'s own SHA-256** is printed when it is written and recorded off the stick; each yearly
    check prints it again.
  - **Checked once a year,** read-only: `ceremony.sh --backup --check` opens the stick with its paper's passphrase,
    writes nothing to it, checks every file against its `SHA256SUMS` and each certificate against `sign.sh`'s pins,
    and says that it passed or exactly what differs. A backup that fails is made again from the key sticks.
  - **Never a key stick.** `sign.sh`, `shares.sh` and `ceremony.sh`'s other modes refuse a stick labelled
    `dp-backup-*` before it is opened; and a backup has no `SHA256SUMS` at its top, so `sign.sh` and `play-sign.sh`
    stop on it even once it is opened: it is never signed from, and `play-sign.sh --make-upload-key` never writes to
    it.
- **How a backup is made.** `ceremony.sh --backup`, in one boot of the offline system, with the care of the restore
  below: only a USB device that is mass storage alone is let in; Basic's key stick, then Advanced's, each asked for
  alone, recognised by its labels, set read-only in the kernel and opened read-only with its own passphrase from its
  own paper; every file copied into a tmpfs, never a disk, and checked against the stick's `SHA256SUMS`. The new
  stick is refused if it holds a key, a share, an encrypted volume or a filesystem of an unknown kind, and is erased
  only after `ERASE`. Success is said only after the stick is closed, opened again read-only with its passphrase typed
  once more from its paper, and every byte compared, and after each certificate is compared with `sign.sh`'s pins.
  Both APK keys' pins must be there before any stick is read. A certificate whose pin is empty stops the run, as does
  one that is not its pin or a pinned one that is missing: an unpinned key cannot be told from a substituted one, so
  an empty pin is accepted only for a key not yet made. The public files are compared with stick A's `public/`, which
  `stage-tools.sh` fills from `keys/`: the anchor of the data and notes keys, which `sign.sh` pins nowhere. The
  report on stick A holds labels, files, SHA-256s and fingerprints, never a passphrase or a private key, and once a
  key has been read every end of the run powers the computer off.
- **The passphrases:** six random words or more for each new passphrase, as for Basic's ceremony of 2026-11-06; no
  dice and no printed word list (the maintainer, 2026-12-05). Each key, each key stick and each backup has its own,
  written on paper and never typed on an online computer. The scripts count the words and refuse fewer than six, and
  refuse a backup passphrase that is one of the key sticks' they have just read; they cannot judge how the words were
  chosen. Words a person chooses are weaker than six rolled with dice (about 77 bits); by how much depends on the
  person. What protects a key is the chain: the backup stick, its paper, and then each key's own passphrase.
- **The papers are now what has no replacement.** A backup holds no passphrase, so a key whose paper is lost cannot
  be opened from any stick. The places: each backup's paper apart from that backup and from the key sticks, and a
  second copy of each key's paper (each key's and each key stick's passphrase) kept with it. The loss of any one place,
  the key sticks' with their papers included, then leaves a backup in another place and, in a third, the papers that
  open it and the keys in it. No paper lies beside the stick it opens.
- **The restore.** When a key stick is lost or dead, `ceremony.sh --restore --from-backup` (`--advanced` for
  Advanced's) rebuilds it onto a new stick, in one boot, from either backup, with the restore's care as "Decision 4
  until 2026-12-05" says it (the USB gate, the edition's APK key pin required before anything is read, the
  maintainer comparing the fingerprint with the ceremony paper, the new stick proven from its paper, `DESTROY` after
  three failures, `--reformat` after a power cut, `--rotate` when the leak rule says so). The edition's folder is
  checked against its `SHA256SUMS` and its line in `BACKUP-SHA256SUMS`, and each certificate against `sign.sh`'s
  pins, by the backup's rule (a certificate whose pin is empty stops it); only that folder decides whether a backup
  is taken, and a damaged file of the other edition's is reported for a new backup. The new stick gets the lost one's labels, files and `SHA256SUMS`, so that `sign.sh` and `play-sign.sh`
  cannot tell it from the lost one. A backup holds no key's passphrase, so the restored keys are proven by their bytes
  and their pinned certificates, not by signing; `sign.sh` opens each with its paper's passphrase at the next release,
  and `--rotate` asks the old APK key's passphrase from its paper. The leak rule and "always restore first" stand as
  written below.
- **What one backup leaves.** One backup in one place is a single point of loss: a fire, a flood or a theft that
  takes the place of a key stick and of its only backup takes the key, and a stick can fail unseen. The second
  backup, the separate places and the yearly check answer it: until the second exists, each key has two copies, its
  key stick and backup 1, in two places.
- **What the split gave that this does not.** One share revealed nothing of the keys; a backup stick with its paper
  gives every keystore of both editions, still under each key's own passphrase. The shares carried each key's
  passphrase, so two of them recovered a key without anyone's memory; a backup does not, so a key whose paper is lost
  is lost (its stick and its backups keep it, under a passphrase nobody has). And a share could be handed to a second
  key holder (ADR 0039) without the key: that choice now waits for 1.0 with the holder. The maintainer weighed these
  against keeping three share media in tamper-evident bags, with dice, alone.
- **The share tooling** (`scripts/key-shares.mjs`, its vendored library and its tests; `shares.sh` and the share path
  of `ceremony.sh --restore` in the strategy repository) stays as built and tested until a change of its own removes
  it; the start files no longer tell the maintainer to use it.

### Decision 4 until 2026-12-05: a split backup

- **Each APK signing key's medium is split 2-of-3**, with every key on it ("What is split", below), with Shamir's
  secret sharing, on the offline system. There are three shares in three separate places, never online. One share
  alone reveals nothing of the keys. Basic's medium is split in the session in which Advanced's key is made.
- **The tool.** Privy's `shamir-secret-sharing`: TypeScript, Apache-2.0, with no runtime dependencies.
  - **Audits:** Cure53 audited it in February 2023 and found one high-severity flaw (the polynomial's degree could
    fall below *t*−1), which release 0.0.1 changed; 0.0.4 reverts that change, on purpose (see the Record,
    2026-11-30). Zellic's audit is linked from its README. Release 0.0.3 adds
    "additional safety checks from second wave of audits".
  - **The version:** pinned exactly, with its npm integrity hash recorded. The diff between that version and the
    audited code is read before use. 0.0.4, of 2025-01-10, is the latest.
  - **On the live system** it runs under Node.js from Debian's own `nodejs` package. Both are copied onto the stick,
    as the JDK and apksigner are today.
  - **A short script of the project** splits and combines files with the library: `scripts/key-shares.mjs`, still
    to write and review. It uses no network and no other dependency. CI tests it with fixed vectors and round trips.

  No audited implementation is packaged by Debian (searched on 2026-11-14):
  - `ssss` takes at most 128 ASCII characters, so its documentation advises encrypting a larger secret and sharing
    the key;
  - `gfsplit` (`libgfshare-bin`) splits whole files, but no audit of it was found.

  Privy's library is the only audited implementation found that splits arbitrary bytes. The price is Node on the
  stick.
- **What is split.** For each key's medium, one bundle (a tar file): every file on the medium, as the medium's own
  `SHA256SUMS` lists them, that `SHA256SUMS`, each private key's passphrase, and a short text on how to restore.
  Basic's medium holds five keys, so Basic's bundle carries all five with their passphrases: the APK signing key,
  the data-signing and release-notes keys, Play's upload key and the code transparency key (ADR 0057). Advanced's
  bundle carries its APK key alone. (The maintainer, 2026-12-02, before Basic's first real split; until then those
  four keys had one copy, on Basic's medium.) The bundle is made in the live system's memory (tmpfs) and never
  written unencrypted to any medium. Each share is one file. It carries a plain header (the key's name, the share's
  number, the date, the tool and its version, the bundle's SHA-256) and the share's bytes. The library does not
  verify what it reconstructs, so the script compares the SHA-256 after combining.
- **The passphrase:**
  - each keystore has its own: at least six words from the EFF's long Diceware list, rolled with physical dice
    (about 77 bits);
  - it is never typed on an online computer;
  - keytool and apksigner read it from their prompt, never as `pass:` on a command line.

  It goes into the bundle, so that two shares recover the key without anyone's memory, which is the case the
  backup exists for. The threshold protects the shares. The maintainer's working medium keeps the passphrase's
  protection.
- **The places.** Shares of both keys may lie in the same three places. Two places then give both keys: the one
  failure that decision 1's separation does not cover. It is accepted, since it needs the theft of two separate
  places. Which places they are is private and not recorded here.
- **The media.** Each share is proven as RELEASE.md's backup rule says:
  1. close the medium and open it again read-only;
  2. combine each of the three pairs from the media themselves;
  3. sign a test file with the recovered keystore and compare its certificate.

  Once a year each share is read and its hash compared with its header. A share that fails is replaced by splitting
  again: new shares, and the old ones destroyed where they can be reached.
- **Recovery is rehearsed once** with throwaway keys in Basic's shape, end to end on the live system, before the
  real keys are split: split, write to three media, combine each pair, sign. The rehearsal script repeats the round
  trip.
- **The other keys** of Basic's medium come back with it, from Basic's bundle (above). A leaked one is still
  replaced: the data-signing and release-notes keys by a new key and an app update (DATA-PACKS.md, "Rotation"),
  Play's upload key through Play Console's reset, the code transparency key for the next release (ADR 0057).
- **The restore.** When a key's working medium is lost or dead and two shares remain, `ceremony.sh --restore`
  (`--advanced` for Advanced's) rebuilds it in one boot of the offline system, from the strategy repository's
  `RESTORE-START-fa.md`:
  - only a USB device that is mass storage alone is let in; the share media are set read-only before they are
    read, and each share is checked against its medium's `SHA256SUMS`, its header and stick A's record;
  - the bundle is recovered in a tmpfs of its own, its members checked before extraction, and every key in it must
    open with its passphrase and sign; the APK key's certificate, and for Basic the upload and code transparency
    certificates, must be the fingerprints pinned in `sign.sh`, the APK key's also the record's, and the maintainer
    compares its groups with the ceremony paper;
  - **the pins:** `sign.sh` on stick A must carry them: Basic's APK, upload and code transparency fingerprints, or
    Advanced's. They are written as soon as the keys exist (RELEASE.md, "Once, before 0.2.0", step 8). If one is
    empty, the run stops before any share is read. `shares.sh` splits only a medium whose every certificate matches
    its pin, so that no split makes shares the restore would refuse, and its yearly check compares the record with
    them. The drill restores the rehearsal's throwaway keys against pins of their own, which `shares.sh --rehearse`
    writes beside `sign.sh`, so that it runs the same checks, Basic's file set included;
  - a new medium gets the same labels, files and `SHA256SUMS`, under a new medium passphrase from dice and new
    paper, typed again from the paper to open it read-only before success; each key on it then signs a test file;
  - after a power cut, `--restore --reformat` finishes the half-made medium: one with the same label (none, for
    Basic's) that opens with the new paper's passphrase. A half-made medium holds the real key;
  - if the passphrase typed from the paper does not open the new medium three times, the medium holds every key
    under a passphrase the paper does not give, perhaps one slip from it: after a typed `DESTROY` its key slots and
    header are erased while it is still attached, and the restore starts again on new paper.

  **Always restore first.** The leak rule decides only whether a rotation follows at once:
  - **leaked:** the medium left custody and either passphrase may be known (a paper lost, seen, photographed or kept
    with it, or a passphrase typed anywhere but the offline system), or any sign of decision 3's compromise. Then
    `--restore --rotate` restores, proves the medium, and makes on it the new key (`<key>-2`) and the lineage the
    old key signs, with decision 3's flags, the new key's passphrase typed again from its own paper. What needs the
    main system or a release (the new key's shares, the publication, the mark, the rotated release) follows as
    RELEASE.md says. Rotated signing is not built yet: until it is, `sign.sh` and `shares.sh` refuse a rotated
    medium (the Record, 2026-12-02);
  - **not leaked:** a dead medium that never left custody (destroyed after the restore, never sent for data
    recovery), or a lost medium whose papers stayed safe (recorded);
  - a medium found again is never plugged in: it is destroyed. A share medium lost with it is replaced by splitting
    again from the restored medium. Two lost media take two restores.

  The share media are to be kept in tamper-evident bags whose serials are written on the paper. The whole restore
  is drilled on real hardware with the rehearsal's shares, once, then yearly.
- **The second key holder** of ADR 0039 can be handed a share without being handed a key. Who holds which share is
  decided at 1.0.

### 5. A hardware token is a separate decision

- **Spending needs the maintainer's word,** so no token is chosen here.
- **If one is ever chosen, its key must have an encrypted backup** (a split one, when this was written). The
  SmartCard-HSM and the Nitrokey HSM export a key wrapped under a DKEK, and the password of a DKEK share can itself be split n-of-m (OpenSC's
  `sc-hsm-tool`). Otherwise the rotation path must cover the token's loss.
- **A rotation cannot be made after the loss,** since it is signed by the key it replaces. Covering a loss means a
  rotation made in advance: while the token works, it signs a lineage entry to a spare key, made offline, backed up
  as decision 4 says and kept unused until needed.
- **Either way, a copy of equal power exists outside the token.** A token protects the key while it signs, not its
  backup.
- **apksigner can sign through PKCS #11** (`--ks NONE` with a provider), so a token would change the signing
  command only.

### 6. One tag, two editions

From 0.2.0 on, each tag `v<version>` holds both editions. They come from one commit, and an edition with no change
is still built and signed from it.
- **The files:**
  - `datapavan-basic-<version>.apk` and `datapavan-advanced-<version>.apk`;
  - one data pack, `datapavan-data-<sequence>.pack`, which both read;
  - `notes.txt` and `notes.txt.sig`;
  - `SHA256SUMS`.

  The 0.1.x tags keep their files, and the copy on Google Play is not in the tag.
- **One notes file, signed once** with the release-notes key. Its first line is "Datapavan Basic and Datapavan
  Advanced <version>". Then come, once each, the commit, the data pack and its fingerprint. Then one block for
  each edition:
  - the edition's name;
  - the APK's name;
  - its SHA-256;
  - its signing certificate's SHA-256, and after a rotation "Rotated from:".

  The store changelog and the sentence to teach (which already names both) close it. `prepare-signing.sh` prepares
  both editions in one directory, and `verify-signed.py` reads both blocks. The edition argument stays for the
  rehearsals.
- **One `SHA256SUMS`** lists every file of the tag except itself and the Sigsum proofs, which are added to the tag after
  signing and are authenticated by their own signatures (ADR 0062). It is written on the offline system after
  signing. It is not signed. The notes are, and they name each APK's and the pack's hash. `verify-signed.py`
  checks that the list agrees with them.
- **One Sigsum entry for each file a user runs or the app reads** ([ADR 0043](0043-release-integrity-and-repository-controls.md),
  decision 2): each APK, the data pack, and the notes. A build of one edition made for a few people then shows up
  even when the other edition's is honest. The entries are signed offline with the Sigsum submit key, an Ed25519 key of
  its own, and submitted from an online computer ([ADR 0062](0062-transparency-log-of-releases.md)). It is never an APK
  key.

## Against the field

- **At the standard:** a separate key for each trust domain. NIST SP 800-57 Part 1 Rev. 5, section 5.2, holds that
  a key is used for one purpose only. Basic, as the checker, and Advanced, as the checked, are two purposes.
- **Above the usual standard for app developers:** a rotation procedure, rehearsed on each supported Android
  version before it is needed, together with a transparency log for each file. Most app developers keep one key
  with one backup, or leave it to Google. Few say what their rotation does on Android 10 to 12.
- **At the standard for the backup, since 2026-12-05:** whole encrypted copies offline, two of them in separate
  places once both editions are stable, each proven by reopening and checked yearly. The 2-of-3 split with an audited
  tool, which this replaced, was above it (decision 4 says what it gave).
- **Below some high-assurance projects, on purpose for now:** no hardware token (decision 5).
- **No frontier research is needed.** Each piece is documented practice. The work is the rehearsal.

## Consequences

- **Two APK keys to keep:** two key sticks and their passphrases, one backup stick of both and later a second
  (six shares, until 2026-12-05), two boots of the offline system per release,
  and two fingerprints to publish, check and teach. AppVerifier, F-Droid and the website get an entry each.
- **More to build before 0.2.0:**
  - Advanced's rows in `data/app-signers`;
  - `check-keys.py` for both certificates;
  - the compromised mark and the history rule;
  - one notes file for both editions;
  - the rotation mode of the rehearsal;
  - `scripts/key-shares.mjs` and its tests.

  The maintainer has two offline sessions: the throwaway rehearsal of the shares, then the real keys.
- **Rehearsals cost emulator time:** four versions, two editions, the forged lineage and the default targeting.
  They are what make a rotation something the project has done, not only read about.
- **A rotation drops v2 for good,** so tools that read only v2 can no longer check a rotated release.
- **Each backup holds both editions' keys:** whoever takes a backup stick and its paper holds both editions'
  keystores, still under each key's own passphrase, an accepted limit (decision 4). Under the split it was two places.
- **The words change.** "Every genuine copy, on every channel, is signed with one key" becomes one key for each
  edition, published side by side. Each edition's page says which fingerprint is its own.
- **A compromise is still a race** for phones that have not updated. The data pack shortens it for Basic's
  verdicts. Nothing shortens it for Android's own check.

## What this does not decide

- **The hardware token,** its purchase and its model (decision 5).
- **Enterprise's key,** with stage 2.
- **A Play listing for Advanced,** and the key Google would hold for it.
- **The backups' places,** which stay private. The second key holder, and what is handed to them, at 1.0 (ADR 0039).
- **The key that signs Sigsum entries:** decided in [ADR 0062](0062-transparency-log-of-releases.md), an Ed25519 key
  on Basic's key stick and in the backups.

## How it is built

In the product, for 0.2.0 (branch `adr-0049`, 2026-11-30); the offline half, in the strategy repository's scripts:
- **Decision 2:** `scripts/check-keys.py` compares both certificates with every place this decision lists, and refuses
  a place that names a key for Advanced before `keys/datapavan-advanced-release.pem` exists; `scripts/check-keys-test.py`
  plants each mismatch with a throwaway certificate. Advanced's F-Droid recipe is
  `docs/fdroid/org.visadahyu.datapavan.advanced.yml`, its `AllowedAPKSigningKeys` added with the certificate.
- **Decision 3:** the compromised mark is the last column of `signers.tsv`, a date or `-`, written by `update.py` from
  `data/app-signers/compromised.tsv` (`--marks-only` without the network); last, since the app reads the columns by
  position and 0.1.2 reads only the first six, so 0.1.2 ignores it. The three rules are in `AppSigners.judge`
  (`SignatureVerdict.Compromised`, the finding "Signed with a key that leaked", medium), the self-check's sentences,
  and `AppSigners.pinnedChange`, the Verifier's rule for a pinned certificate, ready for the Verifier of ADR 0040,
  which is not built yet. The rehearsal is `scripts/release-rehearsal.sh --rotate`; its record is in RELEASE.md.
- **Decision 4:** until 2026-12-05, `scripts/key-shares.mjs`, with the library kept in `scripts/vendor/` (the record
  below), and `scripts/key-shares-test.mjs`, which stay, tested, until a change of their own removes them; the
  rotation rehearsal's step 7 still uses them. Since 2026-12-05, the strategy repository's `ceremony.sh --backup`,
  `--backup --check` and `--restore --from-backup`, with their QEMU harness cases.
- **Decision 6:** `scripts/prepare-signing.sh` prepares both editions and Basic's Play bundle in one run, in the three
  folders stick A carries (`to-sign/`, `to-sign-advanced/`, `to-sign-play/`), with one notes file written by
  `scripts/release-notes.sh`; `scripts/verify-signed.py` reads both blocks and the tag's `SHA256SUMS`;
  `scripts/verify-signed-release.sh advanced` runs Advanced's signed APK on an emulator.

## Record

**2026-11-30, the library of decision 4, fetched and read** (0.2.0's build of this ADR; the download with the
maintainer's word of the same day):
- **What was fetched.** `shamir-secret-sharing` 0.0.4 from the npm registry, the version this ADR names. The
  tarball's integrity, as the registry records it and as computed from the file:
  `sha512-ui8u/cIg2j16b9on/LH3V/glL6wHdwiTo/Iajzqx0STniBvuOzl6VYUxhrow3waF0dggovJfYiBZSWfTAN4XLQ==` (SHA-256
  `55afc13e8c2da556d4779073c3339dda77f98cbf12cccd94ce574f574eb4d152`). Its `gitHead` is commit `ab8673658aee`, tagged
  `v0.0.4`. Its `src/`, `LICENSE` and `package.json` are the repository's at that commit, byte for byte. It declares
  no dependency and no install script.
- **What runs.** Node loads the CommonJS build, `index.js`, which takes its randomness from `csprng.node.js`
  (`crypto.randomBytes`). Read against `src/index.ts`, it is the same code: the same tables, which are the powers of
  `0xe5` modulo x⁸ + x⁴ + x³ + x + 1 and their logarithms (checked), the same checks and the same arithmetic. These
  files, with `package.json` and `LICENSE`, are kept unchanged in `scripts/vendor/shamir-secret-sharing-0.0.4/`.
  `scripts/key-shares.mjs` pins each one's SHA-256 and refuses a changed one.
- **The diff from the audited code.** The finding of Cure53's audit (February 2023) named in the context was answered
  by commit `d02a027` (2023-02-27, "Ensure coefficient at t-1 is non-zero", merged from a branch named
  `PVY-01-002`), released in 0.0.1. The audited code is taken here as the release before that fix, `0.0.1-beta.6`
  (commit `3383ad9`, 2023-01-27); the report's own statement of the commit it read was not checked. From `3383ad9` to
  0.0.4, `src/` changed in five ways:
  - the random source moved into modules of its own: Node's `crypto.randomBytes`, or the browser's
    `crypto.getRandomValues`, as before;
  - every GF(2⁸) operation checks that its inputs are bytes;
  - evaluating the secret polynomial at x = 0 throws, where it returned the secret;
  - comments explain that the shuffle of the x coordinates is biased, which Shamir's scheme does not need to be
    otherwise;
  - **PVY-01-002's change is reverted** (commit `3333451`, 2025-01-10, "Revert '8d6d39d: Merge pull request #2 from
    privy-io/PVY-01-002'", released in 0.0.4). The top coefficient is again drawn, like every other, from all 256
    values, zero included, as in the audited code.
- **What the revert means.** The commit gives no reason. Read here: Shamir's scheme keeps a share independent of the
  secret only if the coefficients are uniformly random. A top coefficient forced to be non-zero tells the holder of
  one share of a 2-of-3 split that each byte of the secret differs from that share's byte, a small leak in every
  byte. So the revert restores the scheme, and decision 4's words then, "found one high-severity flaw …, which
  release 0.0.1 fixed", did not describe 0.0.4: its coefficients are drawn as in the code Cure53 read (decision 4
  says so since the review of 2026-12-02, C-7). Zellic's audit,
  linked from the README, was not read for this record. The bias of the shuffle changes which x coordinates the
  shares get, not what one share reveals.
- **What the library leaves to its user.** It does not check what it reconstructs, so `key-shares.mjs` compares the
  bundle's SHA-256 after combining, as decision 4 says. Its README also advises that a secret that is not uniformly
  random be encrypted first and its key split. With uniform coefficients, one share says nothing of any secret,
  uniform or not, so the bundle is split as decision 4 says, with no encryption of its own.
- **The share files** carry the header decision 4 lists, plus the share's own SHA-256 and length for the yearly
  check, and the share's bytes in base64, so that a share can also be printed. The bundle's SHA-256 in the header
  has a cost: whoever holds one share, or reads its header, can test a guess of the whole bundle offline, so one
  share's secrecy rests on SHA-256 and on a bundle beyond guessing, which an RSA 4096 private key is: computational,
  not information-theoretic (the review of 2026-12-02, K-9). `key-shares.mjs` refuses a bundle, or a combined
  bundle's folder, that `/proc/self/mounts` does not place on tmpfs or ramfs. `scripts/key-shares-test.mjs`, part
  of `scripts/check.sh`, holds fixed vectors made with this version, which every pair must recover through the
  library and through the test's own interpolation, and round trips through files. A share is the bundle's size plus
  one byte, a third more in base64: the rehearsal's bundle, an uncompressed tar of an RSA 4096 keystore, its
  certificate, passphrase and text, was 20 KB, its share file 28 KB. Compressing the tar would make a share small
  enough for a few printed QR codes.

**2026-11-30, the rotation rehearsal of decision 3: the decided flags are refused on every version tried.**
`scripts/release-rehearsal.sh --rotate` ran with throwaway keys for both editions on the Android 10, 12, 14 and 17
emulators; Android 13's image was not on the computer, and 14 stood in for it. Its record is in RELEASE.md.
- **What passed:** the builds, the lineages, the signatures, `verify-signed.py` on the notes of N and of the rotated
  N+1 with its "Rotated from:" lines, and step 7's recovery from shares.
- **What Android refused:** N+1 signed with B over the lineage A to B with this decision's flags, on every emulator,
  for both editions: `INSTALL_FAILED_DUPLICATE_PERMISSION: Package org.visadahyu.datapavan attempting to redeclare
  permission org.visadahyu.datapavan.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION already owned by
  org.visadahyu.datapavan`. Each edition defines one permission of its own, the signature permission AndroidX core
  adds for `ContextCompat.registerReceiver` with `RECEIVER_NOT_EXPORTED` (`allowedPermissionDefinitions` in
  `android/app/build.gradle.kts` pins it as the only one). Android lets an update redefine it only if the lineage gives
  the old signer the permission capability, which `--set-permission false` takes away. The default targeting, the
  fallback this decision names, fails the same way on Android 14 and 17, where B signs through v3.1; on 10 and 12 it
  installs only because A still signs.
- **With A's permission capability kept** (`--set-permission true`, every other flag as decided), N+1 installs over
  N on every emulator with the first install time kept (and the app's files, where the emulator lets them be read),
  and Android reports B as the signer with A's capabilities 5 (installed data and permission). Then on every emulator
  and for both editions: N+2 signed with A alone is refused; N+2 over a forged lineage A to C is refused over N+1 and
  accepted over N (the race, shown on purpose); the self-check says genuine with A and B in the data, genuine with
  "only an earlier key" with A alone, "leaked on" for N with A marked, and not genuine for C's copy.
- **What the permission capability would give A:** an app signed with A could be granted the editions' signature
  permissions. The only one guards dynamic receivers whose broadcasts are all protected ones that only the system
  sends (screen on and off, package changes, the proxy's change, the user present, the time set), so today it
  would give such an app nothing it could use; a permission added later would be shared with A too.
- **A decision for the maintainer,** before 0.2.0, since this gate is not met as decided: (a) keep A's permission
  capability in decision 3, with a build check that the editions define no other permission; or (b) stop defining
  the permission (register those receivers without AndroidX's permission, since their broadcasts are protected) and
  rehearse again with the flags as decided; or (c) another way.
- **Decided the same day: (b)** («بله، راه ب»), so that a rotation revokes every capability of a key that leaked but
  installed data, on each phone that installs the rotated release (worded so by the review of 2026-12-02, C-9);
  decision 3 now says how ("No permission of the editions' own"). The rehearsal requires every step
  with the decided flags again, the default targeting included, and its new record is in RELEASE.md.

**2026-12-02, the restore, and every key of Basic's medium into its bundle.** The plan to restore a key from two
shares onto a new medium was audited (2 critical, 5 major, 4 minor). Two findings changed this ADR. A rotation cannot
follow the loss of the only medium, since it is signed by the key it replaces, and decision 3 listed "a medium lost"
as a trigger while saying that losing the working medium was not one: now the key is always restored first, and the
leak rule decides only whether a rotation follows at once (decision 4, "The restore"). And a restored Basic medium
could not make a release, since its other keys existed once only, on that medium: the maintainer decided the same day
(«تایید شد») that Basic's bundle carries every key on Basic's medium with its passphrase, before Basic's first real
split. `shares.sh`, `ceremony.sh --restore` and their QEMU harness cases are in the strategy repository. Later, each
with its own ADR and the maintainer's word: a second holder or witness for one share, and keys on hardware tokens.

What stays open:
- `--restore --rotate` stops once the new key and its lineage are proven on the restored medium. The new key's
  shares, the publication, the mark and the rotated release follow outside that boot, and `sign.sh` cannot yet sign
  a rotated release: rotated signing is a change of its own, open. Until it is built, `sign.sh` refuses a medium
  that holds a lineage, and `shares.sh` one that holds a certificate no pin names, as the new key's is, so the new key
  stays on the restored medium alone and nothing is signed with it.
- **The pins after a rotation:** until rotated signing is built, `sign.sh`'s pin stays the certificate of the key as
  first made (`<key>.pem`), and the restore compares the bundle's `<key>.pem` with it, a rotated bundle's too.
  Rotated signing pins the new key, and decides with it how the restore and `shares.sh` check a rotated medium.
- The tamper-evident bags, which are spending, and the first drill on real hardware are the maintainer's, still to
  do.

The review round of the same day (the scripts: 3 major, 7 minor; the documents and the harness: 2 major, 9 minor)
changed what is built: the pins above are checked at the split and at the yearly check, not only on the day; the
drill checks the rehearsal's own pins; only the restored key's share decides whether a share medium is taken, and a
damaged share of another key is only reported; a new medium that the paper does not open is erased after `DESTROY`;
the rotated key's passphrase is typed again from its paper; a failure anywhere says so and, once a share was read,
powers the computer off.

**2026-12-05, decision 4 replaced: encrypted backup sticks instead of shares.** Before the first real split, the
maintainer dropped the split backup as too heavy for one person: three share media in three places, each in a
tamper-evident bag whose serial goes on the paper, passphrases rolled with dice from a printed word list, and a
yearly check of every share. In their place: passphrases of six random words or more, as for Basic's ceremony of
2026-11-06, without dice or a printed list; Basic's key stick and Advanced's own key stick as before; and encrypted
backup sticks holding every key of the three editions (Basic, Advanced and Play's), one now and a second once both
editions are stable, each in a place of its own apart from the key sticks and from each other, checked once a year
read-only. Decision 4 now says so; its earlier text stays under it. The trade, written there honestly: one backup in
one place is a single point of loss until the second exists; a backup stick with its paper gives every keystore,
where one share gave nothing; and a lost key paper now loses its key, which the shares, carrying the passphrases,
did not. `ceremony.sh --backup`, `--backup --check` and `--restore --from-backup` were built the same day in the
strategy repository, with QEMU harness cases on real-size throwaway keys; the start files there were rewritten
without shares or dice. `shares.sh`, the share path of `ceremony.sh --restore` and `scripts/key-shares.mjs` stay,
tested and unused by the start files, until a change of their own removes them. Play's code transparency key, still
to be made, is added to the backup with `--backup --reformat` when it is. The security review of the same day changed
what is built: a certificate whose pin is empty now stops the backup, its check and the restore (the upload key's pin,
empty in `sign.sh` though the key existed since 2026-11-30, was written in), and both APK pins are needed before a
backup; `--backup --reformat` compares the old backup with the key sticks before erasing it; the papers' places are
written into decision 4; the published `keys/` reach stick A's `public/` as an anchor for the data and notes keys.

**2026-12-08, Datapavan Advanced's key made (decision 1).** The maintainer ran `ceremony.sh --advanced` in an offline
boot of the live system, with stick A and the new stick only. A first run stopped at its questions, unconfirmed,
having changed nothing; the second made the key: RSA 4096, alias `datapavan-advanced`, `CN=Datapavan Advanced,
O=Visadahyu`, valid until 2076, on the new encrypted stick under its own passphrase, on Advanced's own paper. The stick
was closed and opened again read-only, every file matching its hash, and the certificate was read from the copy on it.
Stick A held no proof APK, so nothing was signed with the copy that day; the backup's check and the first signing read
it again. The certificate is [keys/datapavan-advanced-release.pem](../../keys/datapavan-advanced-release.pem), SHA-256
`73:D9:D0:8A:38:26:3D:DC:0A:9C:7C:B2:F1:13:BD:28:F7:4B:E2:F1:14:76:BE:BC:58:E4:CC:51:F2:BA:94:03`, recomputed from the
file on the main system. It is published in every place decision 2 lists, and `scripts/check-keys.py` compares each
with the file. The maintainer's step left: Advanced's package under Android developer verification in Play Console,
with this fingerprint.

## Sources

All read on 2026-11-14.

- apksigner: https://developer.android.com/tools/apksigner (`--rotation-min-sdk-version`, `rotate`, `--ks NONE`
  for PKCS #11), and the help of `apksigner rotate` and `apksigner sign` in apksigner 0.9 (build-tools 37.0.0): the
  capability flags, the rollback warning, the shared-signer bug before Android 12, and the oldest signer needed for
  v1 and v2
- APK Signature Scheme v3: https://source.android.com/docs/security/features/apksigning/v3
- APK Signature Scheme v3.1: https://source.android.com/docs/security/features/apksigning/v3-1
- Android 13 features, "APK Signature Scheme v3.1": https://developer.android.com/about/versions/13/features
- Privy, `shamir-secret-sharing`: https://github.com/privy-io/shamir-secret-sharing, its releases, and the npm
  registry's record (https://registry.npmjs.org/shamir-secret-sharing); for the record, read on 2026-11-30: the
  registry's record of 0.0.4, its tarball, and the repository's history from `3383ad9` to `v0.0.4`
- Cure53, "Audit-Report Privy.io Shamir Secret Sharing 02.2023":
  https://cure53.de/audit-report_privy-sss-library.pdf
- `ssss`: https://sources.debian.org/data/main/s/ssss/0.5-5/doc.html
- `libgfshare-bin`: https://packages.debian.org/sid/libgfshare-bin
- EFF dice-generated passphrases: https://www.eff.org/dice
- OpenSC, SmartCard-HSM (DKEK shares, n-of-m for a share's password): https://github.com/OpenSC/OpenSC/wiki/SmartCardHSM
- NIST SP 800-57 Part 1 Rev. 5, Recommendation for Key Management: Part 1 – General (May 2020):
  https://csrc.nist.gov/pubs/sp/800/57/pt1/r5/final
- NIST SP 800-131A, Transitioning the Use of Cryptographic Algorithms and Key Lengths; Rev. 3 was an initial public
  draft on 2024-10-21: https://csrc.nist.gov/pubs/sp/800/131/a/r3/ipd. The yearly check reads the revision then
  current.
