//! Arbitrary bytes as the inside of an answer that another phone gave to a check (ADR 0071): the reader must
//! return, never panic, overflow or hang. What it reads is exactly what stands there: the certificates fill
//! the bytes to the last one, each within its bounds, and written again by the layout they are the same
//! bytes, so that an answer has one form.
//!
//! Random bytes seldom carry lengths that add up, so the same bytes are also cut into certificates by lengths
//! taken from their start, made into an answer of each kind and way, and then read whole, cut short and with
//! a byte more.
#![no_main]

use datapavan_engine::answer::{
    Answer, Error, Kind, MAX_BYTES, MAX_CERTIFICATE_BYTES, MAX_CERTIFICATES, MAX_SIGNATURE_BYTES,
    Way, layout,
};
use libfuzzer_sys::fuzz_target;

/// The layout, as the app writes it: `head`, the lengths of `certificates`, they themselves, and `signature`.
fn write(head: &[u8], certificates: &[&[u8]], signature: &[u8]) -> Vec<u8> {
    let mut out = head.to_vec();
    for certificate in certificates {
        out.extend((certificate.len() as u16).to_be_bytes());
    }
    out.extend(certificates.concat());
    out.extend(signature);
    out
}

fn read(inside: &[u8]) -> Result<Answer, Error> {
    let answer = Answer::read(inside);
    let numbers = layout(inside);
    match &answer {
        Ok(read) => {
            assert!(inside.len() <= MAX_BYTES);
            let fresh = read.certificates.len();
            assert!((1..=MAX_CERTIFICATES).contains(&fresh));
            let mut head = vec![read.kind as u8, read.edition as u8];
            let mut ranges = read.certificates.clone();
            let mut signature = &[][..];
            // An answer for now only is tied to nothing, and each other one is.
            assert_eq!(read.tie.is_none(), read.kind == Kind::ForNow);
            if let Some(tie) = &read.tie {
                head.extend([tie.way as u8, fresh as u8]);
                assert_eq!(tie.lasting.is_empty(), read.kind == Kind::Later);
                assert!(tie.lasting.len() <= MAX_CERTIFICATES);
                if read.kind == Kind::First {
                    head.push(tie.lasting.len() as u8);
                }
                ranges.extend(tie.lasting.iter().cloned());
                // What an attest key signs has no certificate above it, and nothing is signed behind it.
                assert!(tie.way == Way::Signs || fresh == 1);
                assert_eq!(tie.signature.is_some(), tie.way == Way::Signs);
                if let Some(range) = &tie.signature {
                    assert!((1..=MAX_SIGNATURE_BYTES).contains(&range.len()));
                    signature = &inside[range.clone()];
                }
            } else {
                head.push(fresh as u8);
            }
            let certificates: Vec<&[u8]> =
                ranges.iter().map(|range| &inside[range.clone()]).collect();
            for certificate in &certificates {
                assert!((1..=MAX_CERTIFICATE_BYTES).contains(&certificate.len()));
            }
            assert_eq!(write(&head, &certificates, signature), inside);
            let tied = if read.tie.is_some() { 2 } else { 0 };
            assert_eq!(numbers.len(), 2 + tied + 2 * certificates.len());
        }
        Err(error) => assert_eq!(numbers, [error.code()]),
    }
    answer
}

fuzz_target!(|data: &[u8]| {
    let _ = read(data);

    let Some((&[form, count, a, b, c, signed], mut rest)) = data.split_first_chunk() else {
        return;
    };
    let mut certificates = Vec::new();
    for share in [a, b, c].into_iter().take(usize::from(count % 4)) {
        let (certificate, after) = rest.split_at(rest.len() * usize::from(share) / 255);
        certificates.push(certificate);
        rest = after;
    }
    certificates.push(rest);
    let all = certificates.len() as u8;
    let edition = 1 + form % 3;
    // Each kind and way in turn, the certificates shared between the two keys where there are two.
    let (head, counted, signs) = match form / 3 % 5 {
        0 => (vec![1, edition, all], true, false),
        1 => (vec![3, edition, 1, all], all == 1, false),
        2 => (vec![3, edition, 2, all], true, true),
        3 => (vec![2, edition, 1, 1, all - 1], all > 1, false),
        _ => (vec![2, edition, 2, all - 1, 1], all > 1, true),
    };
    let signature = vec![7; if signs { usize::from(signed) } else { 0 }];
    let whole = write(&head, &certificates, &signature);
    let sound = counted
        && (!signs || (1..=MAX_SIGNATURE_BYTES).contains(&signature.len()))
        && whole.len() <= MAX_BYTES
        && certificates
            .iter()
            .all(|certificate| (1..=MAX_CERTIFICATE_BYTES).contains(&certificate.len()));
    assert_eq!(read(&whole).is_ok(), sound);
    if sound && !signs {
        assert_eq!(read(&whole[..whole.len() - 1]), Err(Error::Truncated));
        let longer = [&whole[..], &[0]].concat();
        assert!(matches!(
            read(&longer),
            Err(Error::ExtraData | Error::TooLarge)
        ));
    }
    if sound && signs {
        // Without its signature it is none, and with one too long neither.
        let bare = &whole[..whole.len() - signature.len()];
        assert_eq!(read(bare), Err(Error::InvalidSignature));
        let longer = [bare, &[7; MAX_SIGNATURE_BYTES + 1]].concat();
        assert!(matches!(
            read(&longer),
            Err(Error::InvalidSignature | Error::TooLarge)
        ));
    }
});
