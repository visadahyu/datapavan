//! Arbitrary bytes as an attestation extension: the parser must return, never panic, overflow or
//! hang. Overflow checks are on in fuzz builds, as in release builds.
//!
//! Random bytes seldom get past an extension's outer elements, so the same bytes are also put where
//! the parser's inner paths read them, inside a valid extension whose every enclosing length is
//! encoded again: as each authorization list, and as the content of a `rootOfTrust`. There these
//! properties of ADR 0040's decision 5 must hold, whatever the bytes: a trusted environment's values
//! come from its hardware-enforced list alone, a software attestation's from its software-enforced
//! list alone, the list that is not read makes the extension fail exactly when it is not well
//! formed, and a malformed root of trust leaves the rest of the extension readable. On every input,
//! each attested ID returned is 1 to `MAX_ID_BYTES` bytes long (ADR 0056, decision 3).
#![no_main]

use datapavan_engine::attestation::{
    AttestedKey, Error, KeyDescription, MAX_ID_BYTES, MAX_PACKAGE_BYTES, Purpose,
    parse_attested_key, parse_key_description,
};
use libfuzzer_sys::fuzz_target;

/// Panics where `parsed` holds an attested ID that is empty or longer than `MAX_ID_BYTES`.
fn ids_within_bounds(parsed: &Result<KeyDescription<'_>, Error>) {
    if let Ok(description) = parsed {
        let ids = description.attestation_ids;
        for id in [
            ids.brand,
            ids.device,
            ids.product,
            ids.manufacturer,
            ids.model,
        ]
        .into_iter()
        .flatten()
        {
            assert!((1..=MAX_ID_BYTES).contains(&id.len()), "{} bytes", id.len());
        }
    }
}

/// What a second phone reads of a key: the description is the audit's, in every case; and an app's name
/// is within its bounds.
fn attested(extension: &[u8]) -> Result<AttestedKey<'_>, Error> {
    let key = parse_attested_key(extension);
    assert_eq!(
        key.map(|key| key.description),
        parse_key_description(extension)
    );
    if let Ok(AttestedKey {
        application_by_system: Some(application),
        ..
    }) = key
    {
        assert!((1..=MAX_PACKAGE_BYTES).contains(&application.package.len()));
    }
    key
}

/// One DER element, with its length in the shortest form.
fn der(tag: &[u8], content: &[u8]) -> Vec<u8> {
    let mut out = tag.to_vec();
    let length = content.len();
    if let Ok(short) = u8::try_from(length)
        && short < 0x80
    {
        out.push(short);
    } else {
        let digits: Vec<u8> = length
            .to_be_bytes()
            .into_iter()
            .skip_while(|&b| b == 0)
            .collect();
        out.push(0x80 | u8::try_from(digits.len()).unwrap_or_default());
        out.extend(digits);
    }
    out.extend_from_slice(content);
    out
}

/// An extension with attestation version 300 at `level` for both the attestation and the key,
/// whose lists hold the given entries.
fn extension(level: u8, software: &[u8], hardware: &[u8]) -> Vec<u8> {
    let fields = [
        der(&[0x02], &[0x01, 0x2c]),
        der(&[0x0a], &[level]),
        der(&[0x02], &[0x01, 0x2c]),
        der(&[0x0a], &[level]),
        der(&[0x04], b"challenge"),
        der(&[0x04], &[]),
        der(&[0x30], software),
        der(&[0x30], hardware),
    ]
    .concat();
    der(&[0x04], &der(&[0x30], &fields))
}

/// A `[704] rootOfTrust` entry whose SEQUENCE holds `content`.
fn root_of_trust(content: &[u8]) -> Vec<u8> {
    der(&[0xbf, 0x85, 0x40], &der(&[0x30], content))
}

/// The `rootOfTrust` and `osPatchLevel` entries of a list.
fn entries(locked: u8, boot: u8, patch: [u8; 3], ids: [&[u8]; 5]) -> Vec<u8> {
    let root = [
        der(&[0x04], &[0xaa; 32]),
        der(&[0x01], &[locked]),
        der(&[0x0a], &[boot]),
    ]
    .concat();
    let mut list = [
        root_of_trust(&root),
        der(&[0xbf, 0x85, 0x42], &der(&[0x02], &patch)),
    ]
    .concat();
    // The attested brand, device, product, manufacturer and model: [710] to [712], [716], [717].
    for (tag, id) in [0x46, 0x47, 0x48, 0x4c, 0x4d].into_iter().zip(ids) {
        list.extend(der(&[0xbf, 0x85, tag], &der(&[0x04], id)));
    }
    list
}

fuzz_target!(|data: &[u8]| {
    ids_within_bounds(&parse_key_description(data));
    let _ = attested(data);

    // Locked and verified, patched 2025-07, a Pixel 9 Pro's IDs, in hardware; unlocked and
    // unverified, patched 2026-08, other IDs, in software. Each list is also tried empty, so that a
    // value the parser took from the wrong list would show, not only one it preferred over the
    // right list's.
    let hardware = entries(
        0xff,
        0,
        [0x03, 0x17, 0x0b],
        [b"google", b"caiman", b"caiman", b"Google", b"Pixel 9 Pro"],
    );
    let software = entries(
        0x00,
        2,
        [0x03, 0x17, 0x70],
        [
            b"generic",
            b"emu64x",
            b"sdk_x86_64",
            b"unknown",
            b"sdk_gphone",
        ],
    );
    // An extension at `level` whose authoritative list holds `read` and whose other list `other`.
    let build = |level: u8, read: &[u8], other: &[u8]| match level {
        0 => extension(0, read, other),
        _ => extension(level, other, read),
    };
    let as_read_bytes = extension(1, &[], data);
    let as_read = parse_key_description(&as_read_bytes);
    ids_within_bounds(&as_read);
    for (level, read) in [
        (1, &hardware[..]),
        (2, &hardware[..]),
        (1, &[][..]),
        (0, &software[..]),
        (0, &[][..]),
    ] {
        let alone = build(level, read, &[]);
        let expected = parse_key_description(&alone);
        assert!(expected.is_ok());
        // Whatever the other list holds, the values are the authoritative list's; it makes the
        // extension fail only when it is not well formed, and exactly then, as the same bytes do as
        // the list that is read (where a malformed entry is absent, never an error).
        let beside = build(level, read, data);
        let parsed = parse_key_description(&beside);
        ids_within_bounds(&parsed);
        assert!(parsed.is_err() || parsed == expected, "{parsed:?}");
        assert_eq!(parsed.is_err(), as_read.is_err(), "{parsed:?} {as_read:?}");
    }

    // The hardware says that the key signs and was brought in: whatever the system's list holds, the key
    // is no attest key and was not generated there. With the bytes as the hardware's own list too, a
    // purpose is told only once it is read soundly.
    let signs = [
        der(&[0xa1], &der(&[0x31], &der(&[0x02], &[2]))),
        der(&[0xbf, 0x85, 0x3e], &der(&[0x02], &[2])),
    ]
    .concat();
    if let Ok(key) = attested(&extension(1, data, &signs)) {
        assert!(key.purposes.is_some_and(|p| p.is_only(Purpose::Sign)));
        assert!(!key.generated);
    }
    let _ = attested(&as_read_bytes);
    // The bytes as the app's own part, where the parser goes deepest.
    let application = extension(1, &der(&[0xbf, 0x85, 0x45], &der(&[0x04], data)), &[]);
    assert!(attested(&application).is_ok());

    // The bytes as a rootOfTrust: a malformed root of trust is absent, and never makes the rest of
    // the extension fail.
    let with_root = extension(1, &[], &root_of_trust(data));
    let root = parse_key_description(&with_root);
    assert!(root.is_ok(), "{root:?}");
});
