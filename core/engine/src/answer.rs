//! The inside of the answer that a phone gives to another one which checks it (ADR 0071): which kind of
//! answer it is, which edition of Datapavan gave it, and the certificates of the key that it made for the
//! question, leaf first.
//!
//! This is format 1. What stands around it is not read here: the few codes that carry an answer, and its
//! unpacking, whose dictionary belongs to the format as this layout does. Once released, neither changes
//! (ADR 0071, decision 4).
//!
//! | Bytes | Hold |
//! |---|---|
//! | 1 | the kind ([`Kind`]) |
//! | 1 | the edition ([`Edition`]) |
//! | 1 | how many certificates there are, 1 to [`MAX_CERTIFICATES`] |
//! | 2 for each | each certificate's length, big-endian, 1 to [`MAX_CERTIFICATE_BYTES`] |
//! | the rest | the certificates in DER, one after the other: nothing between them, and nothing after |
//!
//! The bytes are a stranger's. So the lengths are all read before any certificate, every one is held to its
//! bound, and what is anything else than this layout is refused, so that an answer has one form only. What
//! is inside a certificate is not looked at: that is for the check of the chain and for
//! [`crate::attestation`].
//!
//! The root is left out: the phone that checks holds Google's, and believes no root that it is handed.

use core::fmt;
use core::ops::Range;

/// The longest inside that is read. The longest real chain without its root is 3,684 bytes in the corpus
/// (a Pixel 3's secure chip, with RSA certificates), and 4,423 with a post-quantum key that Datapavan never
/// asks for, so this leaves room for certificates twice as long. The unpacking stops at the same figure.
pub const MAX_BYTES: usize = 8 << 10;

/// The most certificates. The longest chain that the check of a chain takes is five with its root, as a
/// remotely provisioned key has.
pub const MAX_CERTIFICATES: usize = 4;

/// The longest certificate. Those for the keys that Datapavan makes are under 1,500 bytes in the corpus.
pub const MAX_CERTIFICATE_BYTES: usize = 4 << 10;

/// What kind of answer it is, by its number in the format.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[repr(u8)]
pub enum Kind {
    /// For now only: one fresh key, of which nothing is kept.
    ForNow = 1,
}

/// The first answer of a phone that wants to be recognised, and a later one. Their numbers are taken in the
/// format, and nothing reads them yet.
const KINDS_TO_COME: Range<u8> = 2..4;

/// The edition of Datapavan that says it gave the answer, by its number in the format. The answer only names
/// it; which app asked for the key is in the attestation.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[repr(u8)]
pub enum Edition {
    /// Datapavan Basic.
    Basic = 1,
    /// Datapavan Basic from Google Play, which has a package and keys of its own.
    Play = 2,
    /// Datapavan Advanced.
    Advanced = 3,
}

/// Why the bytes are no answer that can be read.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Error {
    /// It is longer than [`MAX_BYTES`].
    TooLarge,
    /// It ends before all that it announces.
    Truncated,
    /// A kind that the format names and this version does not read.
    KindToCome,
    /// A kind that the format does not name.
    UnknownKind,
    /// An edition that the format does not name.
    UnknownEdition,
    /// No certificate, or more than [`MAX_CERTIFICATES`].
    InvalidCount,
    /// A certificate of no bytes, or of more than [`MAX_CERTIFICATE_BYTES`].
    InvalidLength,
    /// Bytes follow the last certificate.
    ExtraData,
}

impl Error {
    /// A stable number for the error, which the JNI bridge passes to the app.
    #[must_use]
    pub const fn code(self) -> i32 {
        match self {
            Self::TooLarge => 1,
            Self::Truncated => 2,
            Self::KindToCome => 3,
            Self::UnknownKind => 4,
            Self::UnknownEdition => 5,
            Self::InvalidCount => 6,
            Self::InvalidLength => 7,
            Self::ExtraData => 8,
        }
    }
}

impl fmt::Display for Error {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(match self {
            Self::TooLarge => "answer too large",
            Self::Truncated => "truncated answer",
            Self::KindToCome => "an answer of a kind that this version does not read yet",
            Self::UnknownKind => "an answer of an unknown kind",
            Self::UnknownEdition => "an answer of an unknown edition",
            Self::InvalidCount => "no certificate, or too many, in the answer",
            Self::InvalidLength => "a certificate of an invalid length in the answer",
            Self::ExtraData => "unexpected data after the answer",
        })
    }
}

impl std::error::Error for Error {}

/// An answer, its certificates as ranges of the bytes that it was read from.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Answer {
    /// What kind of answer it is.
    pub kind: Kind,
    /// The edition that says it gave it.
    pub edition: Edition,
    /// The certificates, leaf first: 1 to [`MAX_CERTIFICATES`], one after the other, none of them empty.
    pub certificates: Vec<Range<usize>>,
}

impl Answer {
    /// Reads the inside of an answer.
    ///
    /// # Errors
    ///
    /// Returns an [`Error`] for anything but the layout above.
    pub fn read(inside: &[u8]) -> Result<Self, Error> {
        if inside.len() > MAX_BYTES {
            return Err(Error::TooLarge);
        }
        let (&[kind, edition, count], rest) = inside.split_first_chunk().ok_or(Error::Truncated)?;
        let kind = match kind {
            1 => Kind::ForNow,
            other if KINDS_TO_COME.contains(&other) => return Err(Error::KindToCome),
            _ => return Err(Error::UnknownKind),
        };
        let edition = match edition {
            1 => Edition::Basic,
            2 => Edition::Play,
            3 => Edition::Advanced,
            _ => return Err(Error::UnknownEdition),
        };
        let count = usize::from(count);
        if !(1..=MAX_CERTIFICATES).contains(&count) {
            return Err(Error::InvalidCount);
        }
        let (lengths, held) = rest.split_at_checked(2 * count).ok_or(Error::Truncated)?;
        let mut start = inside.len() - held.len();
        let mut certificates = Vec::with_capacity(count);
        for &length in lengths.as_chunks().0 {
            let length = usize::from(u16::from_be_bytes(length));
            if !(1..=MAX_CERTIFICATE_BYTES).contains(&length) {
                return Err(Error::InvalidLength);
            }
            certificates.push(start..start + length);
            start += length;
        }
        match start.cmp(&inside.len()) {
            core::cmp::Ordering::Greater => Err(Error::Truncated),
            core::cmp::Ordering::Less => Err(Error::ExtraData),
            core::cmp::Ordering::Equal => Ok(Self {
                kind,
                edition,
                certificates,
            }),
        }
    }
}

/// What the app is told of `inside`: for an answer its kind, its edition, and where each certificate starts
/// and ends; otherwise the [`Error::code`] alone. `AnswerInside.read` in the app reads it.
#[must_use]
pub fn layout(inside: &[u8]) -> Vec<i32> {
    match Answer::read(inside) {
        Ok(answer) => [answer.kind as i32, answer.edition as i32]
            .into_iter()
            .chain(
                answer
                    .certificates
                    .iter()
                    .flat_map(|range| [range.start, range.end])
                    // At most MAX_BYTES, so every one fits.
                    .map(|at| i32::try_from(at).unwrap_or(i32::MAX)),
            )
            .collect(),
        Err(error) => vec![error.code()],
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// The inside of an answer with `certificates`, as the app writes it (`AnswerInside.write`).
    fn inside(kind: u8, edition: u8, certificates: &[&[u8]]) -> Vec<u8> {
        let mut out = vec![
            kind,
            edition,
            u8::try_from(certificates.len()).unwrap_or(u8::MAX),
        ];
        for certificate in certificates {
            out.extend(
                u16::try_from(certificate.len())
                    .unwrap_or(u16::MAX)
                    .to_be_bytes(),
            );
        }
        out.extend(certificates.concat());
        out
    }

    #[test]
    fn reads_an_answer() {
        let bytes = inside(1, 3, &[b"leaf", b"middle", b"top"]);
        let answer = Answer::read(&bytes);
        assert_eq!(
            answer,
            Ok(Answer {
                kind: Kind::ForNow,
                edition: Edition::Advanced,
                certificates: vec![9..13, 13..19, 19..22],
            })
        );
        assert_eq!(bytes.get(13..19), Some(&b"middle"[..]));
        assert_eq!(layout(&bytes), [1, 3, 9, 13, 13, 19, 19, 22]);
    }

    #[test]
    fn reads_each_edition_and_the_first_kind_alone() {
        for (number, edition) in [
            (1, Edition::Basic),
            (2, Edition::Play),
            (3, Edition::Advanced),
        ] {
            let read = Answer::read(&inside(1, number, &[b"leaf"]));
            assert_eq!(read.map(|answer| answer.edition), Ok(edition));
        }
        for edition in [0, 4, 255] {
            let read = Answer::read(&inside(1, edition, &[b"leaf"]));
            assert_eq!(read, Err(Error::UnknownEdition));
        }
        // The two others are in the format, and refused until something reads them.
        for kind in [2, 3] {
            let read = Answer::read(&inside(kind, 1, &[b"leaf"]));
            assert_eq!(read, Err(Error::KindToCome));
        }
        for kind in [0, 4, 255] {
            let read = Answer::read(&inside(kind, 1, &[b"leaf"]));
            assert_eq!(read, Err(Error::UnknownKind));
        }
    }

    #[test]
    fn refuses_every_cut_and_every_byte_more() {
        let bytes = inside(1, 1, &[b"leaf", b"middle", b"top"]);
        for end in 0..bytes.len() {
            let cut = bytes.get(..end).unwrap_or_default();
            assert_eq!(Answer::read(cut), Err(Error::Truncated), "{end}");
        }
        let longer = [&bytes[..], &[0]].concat();
        assert_eq!(Answer::read(&longer), Err(Error::ExtraData));
    }

    #[test]
    fn holds_the_count_to_its_bounds() {
        let four = inside(1, 1, &[b"a", b"b", b"c", b"d"]);
        assert_eq!(
            Answer::read(&four).map(|answer| answer.certificates.len()),
            Ok(MAX_CERTIFICATES)
        );
        let five = inside(1, 1, &[b"a", b"b", b"c", b"d", b"e"]);
        assert_eq!(Answer::read(&five), Err(Error::InvalidCount));
        assert_eq!(Answer::read(&inside(1, 1, &[])), Err(Error::InvalidCount));
    }

    #[test]
    fn holds_each_length_to_its_bounds() {
        let longest = [7; MAX_CERTIFICATE_BYTES];
        assert!(Answer::read(&inside(1, 1, &[&longest])).is_ok());
        let longer = [7; MAX_CERTIFICATE_BYTES + 1];
        assert_eq!(
            Answer::read(&inside(1, 1, &[&longer])),
            Err(Error::InvalidLength)
        );
        // An empty one is refused wherever it stands, though the rest adds up.
        for certificates in [[&b""[..], b"b"], [b"a", b""]] {
            let read = Answer::read(&inside(1, 1, &certificates));
            assert_eq!(read, Err(Error::InvalidLength));
        }
    }

    #[test]
    fn holds_the_whole_to_its_bound() {
        // Three certificates that fill it to the last byte, and the same with one byte more.
        let room = MAX_BYTES - 3 - 2 * 3 - MAX_CERTIFICATE_BYTES;
        let (first, second) = ([1; MAX_CERTIFICATE_BYTES], vec![2; room - 1]);
        let full = inside(1, 1, &[&first, &second, b"3"]);
        assert_eq!(full.len(), MAX_BYTES);
        assert!(Answer::read(&full).is_ok());
        let over = inside(1, 1, &[&first, &second, b"34"]);
        assert_eq!(Answer::read(&over), Err(Error::TooLarge));
    }

    #[test]
    fn every_error_has_a_code_and_words_of_its_own() {
        let errors = [
            Error::TooLarge,
            Error::Truncated,
            Error::KindToCome,
            Error::UnknownKind,
            Error::UnknownEdition,
            Error::InvalidCount,
            Error::InvalidLength,
            Error::ExtraData,
        ];
        let codes: Vec<i32> = errors.iter().map(|error| error.code()).collect();
        assert_eq!(codes, [1, 2, 3, 4, 5, 6, 7, 8]);
        let words: std::collections::HashSet<String> =
            errors.iter().map(ToString::to_string).collect();
        assert_eq!(words.len(), errors.len());
    }

    /// What the app's tests take for this module's answers (`AnswerInsideTest`), so that its reader and its
    /// writer are held to the same table.
    #[test]
    fn answers_as_the_shared_table_says() {
        let table = include_str!("../testdata/answer/insides.tsv");
        let mut rows = 0;
        for line in table.lines().filter(|line| !line.starts_with('#')) {
            let mut columns = line.split('\t');
            let (name, bytes, expected) = (columns.next(), columns.next(), columns.next());
            let bytes: Vec<u8> = bytes
                .unwrap_or_default()
                .as_bytes()
                .as_chunks::<2>()
                .0
                .iter()
                .filter_map(|pair| u8::from_str_radix(str::from_utf8(pair).ok()?, 16).ok())
                .collect();
            let told = layout(&bytes)
                .iter()
                .map(ToString::to_string)
                .collect::<Vec<_>>()
                .join(" ");
            assert_eq!(Some(told.as_str()), expected, "{name:?}");
            rows += 1;
        }
        assert!(rows >= 12, "{rows} rows");
    }
}
