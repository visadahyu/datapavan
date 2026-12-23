# The identity probe

A lab app of this project's own for the identity unit ("The IMEI names another model", and the model as the hardware
confirms it): the tampered-IMEI research's decision 2, a lab session on the project's own phones and emulators first.
It reads, as an ordinary app, what Android tells it of the phone's identity, logs one line per result under the tag
`DatapavanIdentityProbe`, then `lines=N done` with how many came before it, and finishes. No network permission; it sends nothing and keeps nothing.

What it reads (each line's format is in `ProbeActivity.java`'s header):

- `tel`: telephony features, modem counts, each slot's SIM state and `getTypeAllocationCode(slot)`, and the calls an
  ordinary app should be refused (`getImei`, `getMeid`, `getDeviceId`, `Build.getSerial`). For those, only "threw" with
  the exception's class, or "returned a value of length N", is logged, never a value.
- `key`: two throwaway P-256 keys with an attestation challenge, made as the hardware check makes them
  (`android/app/.../audit/Collectors.kt`). The second adds `setDevicePropertiesAttestationIncluded(true)` (Android 12
  and later). For each: the outcome (a failure's classes, the keystore's numeric code, and `km=CANNOT_ATTEST_IDS` when
  a message names KeyMint's code), the chain's subject and issuer names as attribute types with their values' lengths,
  signature algorithms and extension OIDs, whether Samsung's integrity extension (1.3.6.1.4.1.236.11.3.23.7) is present
  and its length, and the leaf's key description. The attested brand, device, product, manufacturer and model (tags 710
  to 712, 716, 717) are logged in clear, since they name a model; the serial, IMEI, MEID and second IMEI (713 to 715,
  723) by their length only. The keys are deleted afterwards.
- No exception's message is ever logged: on Android 17 the keystore's message echoes the attestation IDs, the challenge
  and the package. No name's value is logged either: a factory-provisioned intermediate's subject names a serial of
  the phone's secure hardware (ADR 0040, "The lab record").
- `build`: Build's identity fields, and `Build.getFingerprintedPartitions()` against `Build.FINGERPRINT`.
- `setting`: `development_settings_enabled`, `adb_enabled` and `adb_wifi_enabled` from `Settings.Global`.

Build: `scripts/identity-probe/build.sh` (SDK build tools only, no Gradle). It writes five apps under
`build/identity-probe/`, each with its own package name: `identity-probe.apk` (targets API 35),
`-target36.apk`, `-target37.apk`, and `-phone.apk` (API 35) and `-phone37.apk` (API 37), which ask for
`READ_PHONE_STATE`. That permission stays denied until the lab grants it with `pm grant`.

Run (always with `-s <serial>`; install by the APK's literal path):

    adb -s emulator-5650 install -r /home/.../datapavan/build/identity-probe/identity-probe.apk
    adb -s emulator-5650 logcat -b main -c
    adb -s emulator-5650 shell am start -W -n org.visadahyu.datapavan.identityprobe/org.visadahyu.datapavan.identityprobe.ProbeActivity --es label base --es chain true
    adb -s emulator-5650 logcat -d -s DatapavanIdentityProbe:I

`--es chain true` also logs each certificate as base64 DER in parts of 800 characters, names and serials included.
Leave it off on a real phone unless the maintainer has agreed to keep that phone's chain (ADR 0040, "The lab record").
The type allocation code and the MEID's manufacturer code, the first eight digits of an IMEI and a MEID, are logged
as the IMEI is, by length alone: no byte of a phone identifier is logged (ADR 0056 does not build the TAC check).

Beside the probe, a run on a real phone reads with `adb -s <serial> shell getprop` the properties the framework sends
for attestation, which name a model, never the phone: `ro.product.{,vendor.,product.,odm.,system.,system_ext.}`
`{manufacturer,model}`, `ro.product.{brand,device,name,manufacturer,model}_for_attestation`,
`ro.product.first_api_level` and `ro.vendor.api_level`.

`scripts/verify-identity.sh`, in the emulator's `audit` shard, builds the probe and installs it as its fixture: the
probe's `build` and `key` lines are read beside what the audit shows (ADR 0056).

First results, for the Android 15 and 17 emulators: the strategy repository's
`research/2026-11-tampered-imei/lab/EMULATOR.md`.
