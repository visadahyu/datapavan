//! Thin JNI bridge between the Android app and [`datapavan_engine`].
//!
//! Every export here is a boundary where data crosses between the JVM and Rust. Keep each one
//! small: convert the arguments, call the engine, convert the result. All logic belongs in the
//! engine crate, which contains no unsafe code.
//!
//! Errors are turned into a Java `RuntimeException` by the chosen error policy. In debug builds,
//! `EnvUnowned::with_env` catches panics so they never unwind into the JVM; release builds use
//! `panic = "abort"`, which ends the process first.

use datapavan_engine::attestation::{self, SecurityLevel, VerifiedBootState};
use datapavan_engine::datapack;
use datapavan_engine::trackers::Signatures;
use datapavan_engine::transparency::{self, Question};
use jni::EnvUnowned;
use jni::errors::{Error, ThrowRuntimeExAndDefault};
use jni::objects::{JByteArray, JClass, JIntArray, JLongArray, JString};
use jni::sys::{jint, jlong};
use std::sync::{Arc, RwLock};

/// The tracker signatures that `loadTrackers` read, shared by every `scanDex` call.
static TRACKERS: RwLock<Option<Arc<Signatures>>> = RwLock::new(None);

/// `org.visadahyu.datapavan.core.NativeCore.version()`: the engine version string.
// SAFETY: `no_mangle` exports this function under the JNI-mangled name the JVM resolves for
// `NativeCore.version`. The name is unique within this library, so it cannot clash with another
// symbol, and the signature matches the static Kotlin declaration `external fun version(): String`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_core_NativeCore_version<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) -> JString<'caller> {
    unowned_env
        .with_env(|env| -> Result<_, Error> { JString::from_str(env, datapavan_engine::version()) })
        .resolve::<ThrowRuntimeExAndDefault>()
}

/// `org.visadahyu.datapavan.core.NativeCore.parseAttestation(byte[])`: decodes the `KeyDescription`
/// extension of an attestation certificate, exactly as `X509Certificate.getExtensionValue` returns
/// it; malformed input throws a `RuntimeException`. The result is the record [`encode`] writes.
/// `securityLevel` is the weaker of the attestation's and the key's levels. The values after it come
/// from the hardware-enforced list when it is 1 or 2, and from the software-enforced list only when
/// it is 0, so a value the hardware left out is absent even where the system wrote one into the
/// other list (see the engine's `attestation` module). So do the attested IDs; the serial and the
/// IMEI never reach the record, since the engine does not decode them.
// SAFETY: `no_mangle` exports this function under the JNI-mangled name the JVM resolves for
// `NativeCore.parseAttestation`. The name is unique within this library, and the signature matches
// the static Kotlin declaration `external fun parseAttestation(extension: ByteArray): ByteArray`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_core_NativeCore_parseAttestation<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    extension: JByteArray<'caller>,
) -> JByteArray<'caller> {
    unowned_env
        .with_env(|env| -> Result<_, Error> {
            let bytes = env.convert_byte_array(&extension)?;
            let description = attestation::parse_key_description(&bytes)
                .map_err(|e| Error::ParseFailed(e.to_string()))?;
            env.byte_array_from_slice(&encode(&description))
        })
        .resolve::<ThrowRuntimeExAndDefault>()
}

/// Format of the record [`encode`] writes, which `AttestationFields.decode` in the app checks.
const ATTESTATION_RECORD: u8 = 2;

/// Writes a `KeyDescription` as the record `AttestationFields.decode` reads, big-endian: the format
/// byte; eight 64-bit integers, -1 where absent: attestationVersion, securityLevel (0 software,
/// 1 trusted environment, 2 `StrongBox`), deviceLocked (0 or 1), verifiedBoot (0 verified,
/// 1 self-signed, 2 unverified, 3 failed), osVersion, then the OS, vendor and boot patch levels as
/// `YYYYMM`; then eight byte strings, each a 32-bit length, -1 where absent, and its bytes:
/// attestationChallenge, verifiedBootKey, verifiedBootHash, then the attested brand, device,
/// product, manufacturer and model (format 2, the identity unit; each 1 to
/// [`attestation::MAX_ID_BYTES`] bytes).
fn encode(description: &attestation::KeyDescription<'_>) -> Vec<u8> {
    let level = match description.security_level {
        SecurityLevel::Software => 0,
        SecurityLevel::TrustedEnvironment => 1,
        SecurityLevel::StrongBox => 2,
    };
    let root = description.root_of_trust;
    let boot = root.map_or(-1, |root| match root.verified_boot {
        VerifiedBootState::Verified => 0,
        VerifiedBootState::SelfSigned => 1,
        VerifiedBootState::Unverified => 2,
        VerifiedBootState::Failed => 3,
    });
    let number = |value: Option<u32>| value.map_or(-1, i64::from);
    let mut out = vec![ATTESTATION_RECORD];
    for value in [
        i64::from(description.attestation_version),
        level,
        root.map_or(-1, |root| i64::from(root.device_locked)),
        boot,
        number(description.os_version),
        number(description.os_patch_level),
        number(description.vendor_patch_level),
        number(description.boot_patch_level),
    ] {
        out.extend(value.to_be_bytes());
    }
    let ids = description.attestation_ids;
    for bytes in [
        Some(description.attestation_challenge),
        root.map(|root| root.verified_boot_key),
        root.and_then(|root| root.verified_boot_hash),
        ids.brand,
        ids.device,
        ids.product,
        ids.manufacturer,
        ids.model,
    ] {
        // An extension is far shorter than 2 GiB, so every length fits.
        let length = bytes.map_or(-1, |b| i32::try_from(b.len()).unwrap_or(i32::MAX));
        out.extend(length.to_be_bytes());
        out.extend(bytes.unwrap_or_default());
    }
    out
}

/// `org.visadahyu.datapavan.core.NativeCore.loadTrackers(String)`: reads the tracker signatures
/// (`data/exodus/trackers.tsv`) and keeps them for `scanDex`, replacing any loaded before. Returns
/// the number of trackers; malformed data throws a `RuntimeException`.
// SAFETY: `no_mangle` exports this function under the JNI-mangled name the JVM resolves for
// `NativeCore.loadTrackers`. The name is unique within this library, and the signature matches the
// static Kotlin declaration `external fun loadTrackers(tsv: String): Int`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_core_NativeCore_loadTrackers<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    tsv: JString<'caller>,
) -> jint {
    unowned_env
        .with_env(|env| -> Result<_, Error> {
            let signatures = Signatures::parse(&tsv.try_to_string(env)?)
                .map_err(|e| Error::ParseFailed(e.to_string()))?;
            let count = jint::try_from(signatures.trackers().len()).unwrap_or(jint::MAX);
            let mut slot = TRACKERS
                .write()
                .map_err(|_| Error::ParseFailed("tracker signatures are unavailable".to_owned()))?;
            *slot = Some(Arc::new(signatures));
            Ok(count)
        })
        .resolve::<ThrowRuntimeExAndDefault>()
}

/// `org.visadahyu.datapavan.core.NativeCore.scanDex(byte[])`: finds the loaded trackers in one DEX
/// file. The result is described on [`scan_result`].
// SAFETY: `no_mangle` exports this function under the JNI-mangled name the JVM resolves for
// `NativeCore.scanDex`. The name is unique within this library, and the signature matches the
// static Kotlin declaration `external fun scanDex(dex: ByteArray): IntArray`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_core_NativeCore_scanDex<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    dex: JByteArray<'caller>,
) -> JIntArray<'caller> {
    unowned_env
        .with_env(|env| -> Result<_, Error> {
            let bytes = env.convert_byte_array(&dex)?;
            scan_result(env, &bytes)
        })
        .resolve::<ThrowRuntimeExAndDefault>()
}

/// `org.visadahyu.datapavan.core.NativeCore.scanMappedDex(long, int)`: finds the loaded trackers in
/// one DEX file that the caller mapped read-only from an APK, `length` bytes at `address`. Only the
/// pages the parser touches are read from storage. The result is described on [`scan_result`].
// SAFETY: `no_mangle` exports this function under the JNI-mangled name the JVM resolves for
// `NativeCore.scanMappedDex`. The name is unique within this library, and the signature matches the
// static Kotlin declaration `external fun scanMappedDex(address: Long, length: Int): IntArray`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_core_NativeCore_scanMappedDex<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    address: jlong,
    length: jint,
) -> JIntArray<'caller> {
    unowned_env
        .with_env(|env| -> Result<_, Error> {
            let (Ok(address), Ok(length)) = (usize::try_from(address), usize::try_from(length))
            else {
                return Err(Error::ParseFailed("invalid DEX mapping".to_owned()));
            };
            if address == 0 {
                return Err(Error::ParseFailed("invalid DEX mapping".to_owned()));
            }
            // SAFETY: the Kotlin caller maps `length` bytes at `address` with `Os.mmap` (read-only,
            // private) and unmaps them only after this call returns, so the memory stays valid and
            // nothing writes to it while the slice exists. It maps only a range that it checked lies
            // within the file, an installed APK, which Android replaces by a new file rather than
            // truncating, so every page stays readable. Bytes need no alignment.
            let bytes = unsafe { std::slice::from_raw_parts(address as *const u8, length) };
            scan_result(env, bytes)
        })
        .resolve::<ThrowRuntimeExAndDefault>()
}

/// Scans one DEX file with the loaded signatures. The result is `[n, e1..en, r1..rm]`: the number
/// of embedded trackers, their εxodus ids, then the ids of the referenced ones, which include the
/// embedded. A malformed file, or no loaded signatures, is an error that becomes a
/// `RuntimeException`.
fn scan_result<'local>(env: &mut jni::Env<'local>, dex: &[u8]) -> Result<JIntArray<'local>, Error> {
    let signatures = TRACKERS
        .read()
        .ok()
        .and_then(|slot| slot.clone())
        .ok_or_else(|| Error::ParseFailed("no tracker signatures loaded".to_owned()))?;
    let scan = signatures
        .scan_dex(dex)
        .map_err(|e| Error::ParseFailed(e.to_string()))?;
    let to_jint = |id: &u32| jint::try_from(*id).unwrap_or(jint::MAX);
    let mut result = Vec::with_capacity(1 + scan.embedded.len() + scan.referenced.len());
    result.push(jint::try_from(scan.embedded.len()).unwrap_or(jint::MAX));
    result.extend(scan.embedded.iter().map(to_jint));
    result.extend(scan.referenced.iter().map(to_jint));
    let array = JIntArray::new(env, result.len())?;
    array.set_region(env, 0, &result)?;
    Ok(array)
}

/// `org.visadahyu.datapavan.core.NativeCore.readDataPack(byte[], String)`: checks the signature of
/// a data pack against the trusted keys (`signify` public key lines separated by `\n`) and only
/// then reads its header. The result is described on [`datapack::layout`].
// SAFETY: `no_mangle` exports this function under the JNI-mangled name the JVM resolves for
// `NativeCore.readDataPack`. The name is unique within this library, and the signature matches the
// static Kotlin declaration `external fun readDataPack(pack: ByteArray, keys: String): IntArray`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_core_NativeCore_readDataPack<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    pack: JByteArray<'caller>,
    keys: JString<'caller>,
) -> JIntArray<'caller> {
    unowned_env
        .with_env(|env| -> Result<_, Error> {
            let bytes = env.convert_byte_array(&pack)?;
            let keys = keys.try_to_string(env)?;
            int_array(env, &datapack::read_signed(&bytes, &keys))
        })
        .resolve::<ThrowRuntimeExAndDefault>()
}

/// `org.visadahyu.datapavan.core.NativeCore.readDataPayload(byte[])`: reads the header of a bare
/// payload, the app's own copy from the APK. The result is described on [`datapack::layout`].
// SAFETY: `no_mangle` exports this function under the JNI-mangled name the JVM resolves for
// `NativeCore.readDataPayload`. The name is unique within this library, and the signature matches
// the static Kotlin declaration `external fun readDataPayload(payload: ByteArray): IntArray`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_core_NativeCore_readDataPayload<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    payload: JByteArray<'caller>,
) -> JIntArray<'caller> {
    unowned_env
        .with_env(|env| -> Result<_, Error> {
            let bytes = env.convert_byte_array(&payload)?;
            int_array(env, &datapack::read_payload(&bytes))
        })
        .resolve::<ThrowRuntimeExAndDefault>()
}

/// `org.visadahyu.datapavan.core.NativeCore.checkProofs(byte[], byte[], String, byte[], byte[], String)`: checks a proof
/// of the public record of releases, or a list of them (ADR 0062). The question's parts are the fields of [`Question`],
/// and the result is described on [`transparency::answer`].
// SAFETY: `no_mangle` exports this function under the JNI-mangled name the JVM resolves for
// `NativeCore.checkProofs`. The name is unique within this library, and the signature matches the static Kotlin
// declaration `external fun checkProofs(text: ByteArray, files: ByteArray, names: String, keys: ByteArray, policies:
// ByteArray, table: String): LongArray`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_core_NativeCore_checkProofs<'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    text: JByteArray<'caller>,
    files: JByteArray<'caller>,
    names: JString<'caller>,
    keys: JByteArray<'caller>,
    policies: JByteArray<'caller>,
    table: JString<'caller>,
) -> JLongArray<'caller> {
    unowned_env
        .with_env(|env| -> Result<_, Error> {
            let text = env.convert_byte_array(&text)?;
            let files = env.convert_byte_array(&files)?;
            let keys = env.convert_byte_array(&keys)?;
            let policies = env.convert_byte_array(&policies)?;
            let (names, table) = (names.try_to_string(env)?, table.try_to_string(env)?);
            let question = Question {
                files: &files,
                names: &names,
                keys: &keys,
                policies: &policies,
                table: &table,
            };
            let answer = transparency::answer(&text, &question);
            let array = JLongArray::new(env, answer.len())?;
            array.set_region(env, 0, &answer)?;
            Ok(array)
        })
        .resolve::<ThrowRuntimeExAndDefault>()
}

fn int_array<'local>(
    env: &mut jni::Env<'local>,
    values: &[jint],
) -> Result<JIntArray<'local>, Error> {
    let array = JIntArray::new(env, values.len())?;
    array.set_region(env, 0, values)?;
    Ok(array)
}

#[cfg(test)]
mod tests {
    use super::*;
    use datapavan_engine::attestation::{AttestationIds, KeyDescription, RootOfTrust};

    /// The record `AttestationFieldsTest` in the app decodes: the two tests hold the layout to one
    /// reading on both sides of the bridge.
    const RECORD: &str = concat!(
        "02",
        "000000000000012c",
        "0000000000000001",
        "0000000000000001",
        "0000000000000001",
        "0000000000027100",
        "000000000003170b",
        "0000000000031706",
        "ffffffffffffffff",
        "00000003",
        "616263",
        "00000002",
        "aabb",
        "ffffffff",
        "00000006",
        "676f6f676c65",
        "ffffffff",
        "ffffffff",
        "00000006",
        "476f6f676c65",
        "0000000b",
        "506978656c20392050726f",
    );

    fn hex(bytes: &[u8]) -> String {
        use std::fmt::Write as _;
        bytes.iter().fold(String::new(), |mut out, b| {
            let _ = write!(out, "{b:02x}");
            out
        })
    }

    #[test]
    fn encodes_the_record_the_app_decodes() {
        let description = KeyDescription {
            attestation_version: 300,
            security_level: SecurityLevel::TrustedEnvironment,
            attestation_challenge: b"abc",
            root_of_trust: Some(RootOfTrust {
                verified_boot_key: &[0xaa, 0xbb],
                device_locked: true,
                verified_boot: VerifiedBootState::SelfSigned,
                verified_boot_hash: None,
            }),
            os_version: Some(160_000),
            os_patch_level: Some(202_507),
            vendor_patch_level: Some(202_502),
            boot_patch_level: None,
            attestation_ids: AttestationIds {
                brand: Some(b"google"),
                device: None,
                product: None,
                manufacturer: Some(b"Google"),
                model: Some(b"Pixel 9 Pro"),
            },
        };
        assert_eq!(hex(&encode(&description)), RECORD);
    }

    /// One DER element.
    fn der(tag: &[u8], content: &[u8]) -> Vec<u8> {
        let mut out = tag.to_vec();
        match u8::try_from(content.len()) {
            Ok(short) if short < 0x80 => out.push(short),
            // Long enough for this test's lists: two length bytes.
            _ => {
                out.push(0x82);
                out.extend(
                    u16::try_from(content.len())
                        .unwrap_or(u16::MAX)
                        .to_be_bytes(),
                );
            }
        }
        out.extend_from_slice(content);
        out
    }

    #[test]
    fn carries_the_attested_ids_and_never_the_phones_identifiers() {
        // A trusted environment's attestation whose hardware list holds the five IDs beside the
        // serial, the IMEI, the MEID and the second IMEI ([713] to [715], [723]), each a marker.
        let marker = b"IMEI-MARKER-0001";
        let entry = |tag: u8, value: &[u8]| der(&[0xbf, 0x85, tag], &der(&[0x04], value));
        let hardware = [
            entry(0x46, b"google"),
            entry(0x47, b"caiman"),
            entry(0x48, b"caiman"),
            entry(0x49, marker),
            entry(0x4a, marker),
            entry(0x4b, marker),
            entry(0x4c, b"Google"),
            entry(0x4d, b"Pixel 9 Pro"),
            entry(0x53, marker),
        ]
        .concat();
        let fields = [
            der(&[0x02], &[0x01, 0x90]),
            der(&[0x0a], &[0x01]),
            der(&[0x02], &[0x01, 0x90]),
            der(&[0x0a], &[0x01]),
            der(&[0x04], b"challenge"),
            der(&[0x04], &[]),
            der(&[0x30], &[]),
            der(&[0x30], &hardware),
        ]
        .concat();
        let extension = der(&[0x04], &der(&[0x30], &fields));
        let description = attestation::parse_key_description(&extension);
        assert!(description.is_ok(), "{description:?}");
        let Ok(description) = description else { return };
        let record = encode(&description);
        assert!(!record.windows(marker.len()).any(|w| w == marker));
        // The five IDs come back as the last byte strings, in their order.
        let mut tail = Vec::new();
        for id in [
            &b"google"[..],
            b"caiman",
            b"caiman",
            b"Google",
            b"Pixel 9 Pro",
        ] {
            tail.extend(u32::try_from(id.len()).unwrap_or_default().to_be_bytes());
            tail.extend_from_slice(id);
        }
        assert!(record.ends_with(&tail), "{}", hex(&record));
    }

    #[test]
    fn encodes_every_level_and_boot_state() {
        let level_and_boot = |level, boot| {
            let description = KeyDescription {
                attestation_version: 1,
                security_level: level,
                attestation_challenge: &[],
                root_of_trust: Some(RootOfTrust {
                    verified_boot_key: &[],
                    device_locked: false,
                    verified_boot: boot,
                    verified_boot_hash: Some(&[]),
                }),
                os_version: None,
                os_patch_level: None,
                vendor_patch_level: None,
                boot_patch_level: None,
                attestation_ids: AttestationIds::default(),
            };
            // The last byte of the level, deviceLocked and verifiedBoot integers.
            let record = encode(&description);
            (
                record.get(16).copied(),
                record.get(24).copied(),
                record.get(32).copied(),
            )
        };
        for (level, value) in [
            (SecurityLevel::Software, 0),
            (SecurityLevel::TrustedEnvironment, 1),
            (SecurityLevel::StrongBox, 2),
        ] {
            assert_eq!(
                level_and_boot(level, VerifiedBootState::Verified).0,
                Some(value)
            );
        }
        for (boot, value) in [
            (VerifiedBootState::Verified, 0),
            (VerifiedBootState::SelfSigned, 1),
            (VerifiedBootState::Unverified, 2),
            (VerifiedBootState::Failed, 3),
        ] {
            let (_, locked, state) = level_and_boot(SecurityLevel::Software, boot);
            assert_eq!((locked, state), (Some(0), Some(value)));
        }
    }
}
