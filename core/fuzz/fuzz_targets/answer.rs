//! Arbitrary bytes as the inside of an answer that another phone gave to a check (ADR 0071): the reader must
//! return, never panic, overflow or hang. What it reads is exactly what stands there: the certificates fill
//! the bytes to the last one, each within its bounds, and written again by the layout they are the same
//! bytes, so that an answer has one form.
//!
//! Random bytes seldom carry lengths that add up, so the same bytes are also cut into certificates by lengths
//! taken from their start, and then read whole, cut short and with a byte more.
#![no_main]

use datapavan_engine::answer::{
    Answer, Error, MAX_BYTES, MAX_CERTIFICATE_BYTES, MAX_CERTIFICATES, layout,
};
use libfuzzer_sys::fuzz_target;

/// The layout, as the app writes it.
fn write(kind: u8, edition: u8, certificates: &[&[u8]]) -> Vec<u8> {
    let mut out = vec![kind, edition, certificates.len() as u8];
    for certificate in certificates {
        out.extend((certificate.len() as u16).to_be_bytes());
    }
    out.extend(certificates.concat());
    out
}

fn read(inside: &[u8]) -> Result<Answer, Error> {
    let answer = Answer::read(inside);
    let numbers = layout(inside);
    match &answer {
        Ok(read) => {
            assert!(inside.len() <= MAX_BYTES);
            assert!((1..=MAX_CERTIFICATES).contains(&read.certificates.len()));
            let certificates: Vec<&[u8]> = read
                .certificates
                .iter()
                .map(|range| &inside[range.clone()])
                .collect();
            for certificate in &certificates {
                assert!((1..=MAX_CERTIFICATE_BYTES).contains(&certificate.len()));
            }
            assert_eq!(
                write(read.kind as u8, read.edition as u8, &certificates),
                inside
            );
            assert_eq!(numbers.len(), 2 + 2 * certificates.len());
        }
        Err(error) => assert_eq!(numbers, [error.code()]),
    }
    answer
}

fuzz_target!(|data: &[u8]| {
    let _ = read(data);

    let Some((&[edition, count, a, b, c], mut rest)) = data.split_first_chunk() else {
        return;
    };
    let mut certificates = Vec::new();
    for share in [a, b, c].into_iter().take(usize::from(count % 4)) {
        let (certificate, after) = rest.split_at(rest.len() * usize::from(share) / 255);
        certificates.push(certificate);
        rest = after;
    }
    certificates.push(rest);
    let whole = write(1, 1 + edition % 3, &certificates);
    let sound = whole.len() <= MAX_BYTES
        && certificates
            .iter()
            .all(|certificate| (1..=MAX_CERTIFICATE_BYTES).contains(&certificate.len()));
    assert_eq!(read(&whole).is_ok(), sound);
    if sound {
        assert_eq!(read(&whole[..whole.len() - 1]), Err(Error::Truncated));
        let longer = [&whole[..], &[0]].concat();
        assert!(matches!(
            read(&longer),
            Err(Error::ExtraData | Error::TooLarge)
        ));
    }
});
