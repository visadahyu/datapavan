# 0056. The phone's identity in the audit

- Status: Accepted (by the maintainer on 2026-12-09, «بله، هر سه»; a comparison with GrapheneOS's Auditor, which
  pins a phone's attestation key across checks, follows 0.2.0)
- Date: 2026-11-28
- Decided by: the maintainer, 2026-11-26 («همه تایید», the research's decisions 1 to 4: Basic's part as one unit
  with an ADR, after the lab; the severity and the words as proposed) and 2026-11-28 («بله، بدون TAC»: items 2, 3
  and 5 to 8; item 1 open; item 4 dropped). This record was drafted with AI help from the strategy repository's
  research (`research/2026-11-tampered-imei/`: REPORT.md, the lab's EMULATOR.md, A40.md and TACDB.md, the build plan
  I-PLAN.md and its one audit, audit-I-plan.md), and from the coordinator's run of the identity probe on a Galaxy
  A56, recorded there as `lab/A56.md`.
- Builds on:
  - [0016](0016-no-user-data.md): nothing is kept;
  - [0025](0025-guided-check-and-traffic-facts.md), decision 4: the words a finding never uses, extended below;
  - [0040](0040-own-safety-in-an-untrusted-environment.md): the hardware check, its lab record and its open items;
  - [0047](0047-profile-for-phones-that-may-be-searched.md), decision 1: no country is named or chosen;
  - [0054](0054-android-labels-read-from-the-phone.md): the button to Android's Developer options.

## Context

- **What the unit is for.** A phone's identity can be changed after it leaves the factory: its IMEI written again
  or copied from another phone, its system replaced, its properties edited. The research asked what Basic's audit
  can say about that offline, with no new permission, in both editions.
- **What an ordinary app cannot read.** Android keeps the IMEI and the serial number from apps without a privileged
  permission, and the one check of the IMEI backed by the secure hardware (ID attestation of the IMEI) is
  privileged too. The IMEI lives in the modem, outside verified boot, so a modem-only change on a phone that stays
  locked and verified passes every check an app can run.
- **What an app can ask.** From Android 12 (API 31), an app may ask the keystore to attest the device's properties
  (`setDevicePropertiesAttestationIncluded`): the secure environment compares the brand, device, product,
  manufacturer and model the framework sends with its factory copy, and refuses the key (`CANNOT_ATTEST_IDS`,
  public code 8) when they differ or when it holds none.
- **What the lab measured.**
  - Both emulators (Android 15 and 17) refuse that key with code 8; their KeyMint runs in software. On Android 17,
    the exception's message echoes the IDs sent, the challenge and the package.
  - The Galaxy A40 (Android 11) cannot ask for it.
  - A Galaxy A56 (launched with Android 15, now Android 17, stock, locked and verified) attests all five IDs in
    its hardware list, equal to `Build`'s, in 71 ms, although `android.software.device_id_attestation` reads 0.
  - The A56 runs an Android 17 system (`CP2A.260605.016`) over Android 15 vendor and odm build IDs
    (`AP3A.240905.015.A2`), with one incremental (`A566BXXUEDZJ1`); the A40's and the A56's partitions name other
    products than `Build.FINGERPRINT`, and so does Google's Android 17 image.
  - Samsung's integrity extension (1.3.6.1.4.1.236.11.3.23.7) is in no certificate an ordinary app gets, on the
    A40, the A56 or either emulator.
- **The TAC.** Osmocom's open table of type allocation codes stops around 2016 (22,527 rows, none of the A40's two
  codes), so a check of the IMEI's first eight digits against the model has no open source to stand on.

## Decision

1. **Item 1, the TAC check, is not built, and stays open.** What would reopen it: an open source of type allocation
   codes that covers the phones of the last years under a licence the project can ship. With it gone, Basic reads
   no digit of the IMEI.
2. **Item 2, the maker and model as the hardware confirms them.** After the hardware check's first key, inside its
   lock, a second throwaway key with the device's properties, on Android 12 and later and only where the first
   answer is confirmed (Google's root, a hardware level); a model "confirmed" under another root or in software
   would be the system's word. Its chain, challenge and level are checked as the first's. The result, `ModelCheck`:
   `Confirmed(manufacturer, model)` (Google's root, level 1 or 2, attestation version 100 or later, both IDs in the
   list the hardware enforces), `NotConfirmed` (anything else, an exception and a Keymaster's answer included),
   `Unavailable` (Android 10 and 11), `NotRun`. It is not gated on `android.software.device_id_attestation`, which
   the A56 does not declare. The phone's page says "The
   secure hardware confirms this phone's maker and model", "could not confirm ... Many phones do not offer this",
   or "needs Android 12 or later"; a failure says no more, since "not offered", "not provisioned" and "another
   value sent" fail alike.
3. **The parser and the record.** The engine reads tags 710, 711, 712, 716 and 717 by its rules (the authoritative
   list only, a repeated entry only when its copies agree, an OCTET STRING of 1 to 256 bytes, anything else
   absent: a sound keystore never attests an empty ID). The fuzz target holds those bounds on every input, and the
   app holds them again on the record, which comes from another process. The serial, the IMEI, the MEID and the
   second IMEI (713, 714, 715, 723) are never decoded: no identifier of the phone itself crosses into the app. The
   JNI record goes to format 2; the app reads each ID as strict UTF-8.
4. **Item 3, the boot's words.** The unlocked bootloader's and the boot not verified's cards stay high and keep
   their translated bodies; one string appended after both says: "Rooting or installing another system leaves a
   phone this way. So do some repair services, including those that change a phone's IMEI." Both cards, and the
   three below, open "The phone's identity", each button named in TalkBack with its card's title, so that up to
   five buttons of the same words are told apart.
5. **Item 5, three contradictions, at medium, behind one gate.** Each is told only where Google's root confirms a
   hardware answer that states an unlocked bootloader, or a boot not verified or failed (`Rules.bootOpen`), and is
   silent elsewhere:
   - **the model** (`MODEL_NOT_AS_ATTESTED`): a confirmed model whose manufacturer or model differs from
     `Build.MANUFACTURER` or `Build.MODEL`, trimmed, without case, in no locale, and without the characters the
     page does not show (control, format, separator, surrogate, private-use and unassigned), so that no card shows
     the same name on both sides;
   - **the security patch** (`PATCH_NOT_AS_ATTESTED`): the attested OS patch level against
     `Build.VERSION.SECURITY_PATCH`, to the month;
   - **the system's build** (`SYSTEM_NOT_FROM_VENDOR_BUILD`): the system partition's incremental against the vendor
     partition's, from `Build.getFingerprintedPartitions()`, without the characters the page does not show.
   Why the gate (the audit's M1 to M3): on a phone the hardware confirms locked and verified, every partition is
   one the maker signed, so a difference is the maker's own. From Android 14 the framework sends for attestation
   `ro.product.<id>_for_attestation`, else the vendor partition's names, which may differ from the product
   partition's `ro.product.model`; the attested OS patch level is, on AOSP-derived secure environments (Trusty,
   the Rust KeyMint HAL), the system's own `ro.build.version.security_patch`, given at boot; and Treble lets a
   maker update the system and vendor parts apart (`Build.isBuildConsistent()` compares the two only on devices
   without Treble). Where the check is not confirmed, both sides are the system's word. On a locked, verified phone
   the system's other names and patch are shown on the phone's page, not judged, which keeps a relay to another
   phone of another model visible. A phone locked with its owner's key is verified, so not open here. Medium stays
   as decided on 2026-11-26, with this narrower trigger.
   Only the incremental is compared, never the build ID or the products: the A56 runs one incremental under two
   build IDs, and its partitions, the A40's and Google's Android 17 image's name other products.
6. **Item 6, developer options**, at information, when `development_settings_enabled` is "1" ("0", absent or
   anything else is off), beside USB and wireless debugging, which stay their own facts; its button opens Android's
   Developer options under Android's own label. No plan item.
7. **Item 7, "The phone's identity"**, a page of the app: the IMEI, what Datapavan can and cannot see, what the
   owner can check (the box, the invoice, the seller, the registration where they live, the maker's authorised
   service), bringing back the maker's system (installing it does not always lock the bootloader again: lock it
   only once the maker's own system is fully back, as the maker's guide says), and that nothing is kept or sent.
   The IMEI is one per SIM slot, and the network can ask for it when the phone registers. What the page says is
   compared is what decision 5 compares, and only behind its gate. Static text, no reads, no links out,
   no country named, nothing chosen from the SIM, the location or the language (ADR 0047). The registries' list
   (the research's decision 5) and per-maker restore guides (decision 6) wait for their own decisions.
8. **Item 8, nothing kept.** `ModelCheck`, the patch, the partitions' builds and developer options live in the
   device's facts of one audit, in memory. No store, journal entry or data pack holds them, so ADR 0047's profile
   gains no row. The debug build's lab record, behind its switch (ADR 0040), logs of the second key only its
   outcome's name, the keystore's numeric codes and what was kept, never an exception's text or its chain; while the
   switch is on, the second key also runs where the first answer is not confirmed, for the record alone, so that
   its failure path is checked on the emulator.
9. **Item 4, Samsung's warranty fuse, is dropped**: its own condition, Samsung's integrity extension in the chain an
   ordinary app gets, failed on the A40 and the A56 and on both emulators.
10. **The words.** ADR 0025's forbidden list is extended for these strings: tampered, cloned, fake, counterfeit,
    illegal, smuggled, stolen, fraud; "your IMEI was changed" and any word that makes the owner the actor; any
    country or region. The facts are about the phone, never the person; no finding states a legal fact. The
    strings wait in `strings_untranslated.xml` for [ADR 0030](0030-more-languages-reviewed-by-independent-models.md)'s
    round.

## Consequences

- **What Basic says, and does not.** It never says whether the IMEI is the factory's. With item 1 open, a changed
  IMEI is not seen at all, copied from another model or the same. A modem-only change on a phone that stays locked
  and verified passes every check here. The page says so.
- **The confirmed model.** Measured on one phone (the A56, KeyMint) and the parser tested on Google's two corpus
  leaves that attest IDs (the Pixel 9 Pro's, at KeyMint 4's version 400, and the Xperia 10 III's, at Keymaster 4's
  version 3, which cannot confirm). On Android 12 and 13 the framework sends `Build`'s own values, so the model's
  contradiction cannot arise there. VTS requires ID attestation where the vendor API level is 33 or later with
  KeyMint 2 or later, not by the release a phone launched with: a phone upgraded over an older vendor part need not
  offer it. On Keymaster-era secure environments (attestation versions 3 and 4, as the Xperia 10 III's), whether
  the IDs are compared with a factory copy is the maker's: VTS's mismatch checks are KeyMint's, and a Keymaster may
  echo the values the framework sent. So "confirms" needs KeyMint's attestation version (100 or later, KeyMint 1);
  below it the page says "could not confirm", with no string of its own, as for the Xperia 10 III's leaf (tested at
  versions 3, 4, 100, 200, 300 and 400; the review's m4). A hook can force a failure, which falls back to "could not
  confirm".
- **The patch.** Where the secure environment takes its patch level from the system at boot, an edit of the build's
  properties is attested as edited, and the rule catches only a change made after that, or a system and boot image
  from different updates where the level comes from the bootloader. Neither rate is measured. ADR 0040's open item
  of a comparison of the OS patch level with the system's is closed by this; `osVersion` and the vendor level stay
  open.
- **The build.** Both sides are the system's word. Comparing the incremental alone misses a system built with the
  vendor part's incremental; it is what one stock phone of a second maker allows. More makers' stock firmware would
  tell whether the build ID can be compared too.
- **Developer options** is the system's word; root can hide it.
- **On a phone that may be searched** ([ADR 0047](0047-profile-for-phones-that-may-be-searched.md), its second
  scenario, a manual search): the sentence appended after the unlocked bootloader's and the boot not verified's
  bodies names repair services that change a phone's IMEI on each such card, where a searcher who opens the audit
  reads it. It names no actor and no country, and stays as the maintainer approved it. ADR 0047's profile is not
  built in Basic yet; when it is, whether the profile leaves that sentence to the identity page alone is a decision
  of its own (the review's n7).
- **The emulator's check** (`scripts/verify-identity.sh`, in the audit-data shard since W9's threat model's fixes).
  Beside the lab record's grammar, it reads the app's whole log for the run, every line of each of its processes under any tag, since the framework's
  code runs in the app's process: none may hold what Android 17's keystore echoes in its exception's message (its
  parameters' names, `CANNOT_ATTEST_IDS`, "Unable to attest", an ID the system sent as Android 14 and later sends
  it, `ro.product.<id>_for_attestation`, else the vendor partition's, as text or as the keystore's decimal bytes, or
  the package as those bytes). CI's emulator is Android 15 (API 35), whose message holds only the cause chain, so
  the echo itself is met only on Android 17, and that run is local (`--avd dp-api37-16k`; passed on 2026-11-28,
  89 s, beside the API 35 row).
- **What Android itself logs, a limit.** Where the second key fails, Android's keystore daemon (keystore2) writes
  to the system log, in its own process, beyond the app's reach: on the Android 15 emulator one line with KeyMint's
  code (`CANNOT_ATTEST_IDS`); on Android 17 two lines with the key's parameters, the five IDs the system sent and
  the package among them (measured on both emulators, 2026-11-28). Other apps cannot read that log; adb, a bug
  report or root can. It names the model, never the phone: no IMEI or serial is sent. On a phone that may be
  searched (ADR 0047) it shows that Datapavan asked, as the activity manager's own lines show that it ran.
- **Time.** The second key took 71 ms on the A56, and 55 to 1,385 ms to fail on the emulators, behind the app list.
- **Sizes.** The network part's library does not change: Advanced's release `libdatapavan_network.so` is byte for
  byte main's on all three ABIs (built with Gradle, `:app:assembleRelease`, from main at `6973b135` and from this
  unit), and stays so after the review's fixes, whose one change to the engine is the parser's reading of an empty
  ID (built again with Gradle and compared on all three ABIs, 2026-11-28). The audit's library, `libdatapavan.so`,
  grows by 624 bytes on arm64-v8a, 240 on armeabi-v7a and 736 on x86_64 with the parser and the record, as measured
  before those fixes. No budget applies to it.
- **What would make it stronger:** the Verifier (ADR 0040, decision 6), which would close a hook's forced
  failures; ID attestation of the IMEI verified outside the phone (Enterprise, stage 2); and a measured sample of
  makers' stock firmware for `_for_attestation`, the partitions' builds and device-properties attestation.
