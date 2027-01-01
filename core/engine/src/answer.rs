//! The inside of the answer that a phone gives to another one which checks it (ADR 0071): which kind of
//! answer it is, which edition of Datapavan gave it, and the certificates of the key that it made for the
//! question, leaf first. An answer of a phone that wants to be recognised later also says how that fresh
//! key is tied to the lasting one (decision 5).
//!
//! This is format 1. What stands around it is not read here: the few codes that carry an answer, and its
//! unpacking, whose dictionary belongs to the format as this layout does. Once released, neither changes
//! (ADR 0071, decision 4).
//!
//! | Bytes | Hold |
//! |---|---|
//! | 1 | the kind ([`Kind`]) |
//! | 1 | the edition ([`Edition`]) |
//! | 1, but for an answer for now only | the way of the lasting key ([`Way`]) |
//! | 1 | how many certificates the fresh key has, 1 to [`MAX_CERTIFICATES`]; 1 where the lasting key attests |
//! | 1, in a first answer alone | how many the lasting key has, 1 to [`MAX_CERTIFICATES`] |
//! | 2 for each | each certificate's length, big-endian, 1 to [`MAX_CERTIFICATE_BYTES`]: the fresh key's first |
//! | their sum | the certificates in DER, one after the other, with nothing between them |
//! | the rest, where the lasting key signs | its signature over all that stands before it, 1 to [`MAX_SIGNATURE_BYTES`]; else nothing follows |
//!
//! The bytes are a stranger's. So the lengths are all read before any certificate, every one is held to its
//! bound, and what is anything else than this layout is refused, so that an answer has one form only. What
//! is inside a certificate or a signature is not looked at: that is for the check of the chain and for
//! [`crate::attestation`].
//!
//! The roots are left out: the phone that checks holds Google's, and believes no root that it is handed. Nor
//! does a later answer bring the lasting key's certificates, or a fresh one's that such a key attests those
//! above it: the phone that checks remembers the key, and believes no other.

use core::fmt;
use core::ops::Range;

/// The longest inside that is read. The longest real chain without its root is 3,684 bytes in the corpus
/// (a Pixel 3's secure chip, with RSA certificates), and 4,423 with a post-quantum key that Datapavan never
/// asks for, so this leaves room for certificates twice as long. The unpacking stops at the same figure.
pub const MAX_BYTES: usize = 8 << 10;

/// The most certificates of one key. The longest chain that the check of a chain takes is five with its root,
/// as a remotely provisioned key has.
pub const MAX_CERTIFICATES: usize = 4;

/// The longest certificate. Those for the keys that Datapavan makes are under 1,500 bytes in the corpus.
pub const MAX_CERTIFICATE_BYTES: usize = 4 << 10;

/// The longest signature: an ECDSA one of a P-256 key, as Datapavan's lasting keys are, in DER.
pub const MAX_SIGNATURE_BYTES: usize = 72;

/// What kind of answer it is, by its number in the format.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[repr(u8)]
pub enum Kind {
    /// For now only: one fresh key, of which nothing is kept.
    ForNow = 1,
    /// The first of a phone that wants to be recognised: a lasting key as well, with its certificates.
    First = 2,
    /// A later one of such a phone: a fresh key, tied to the lasting one that the other phone remembers.
    Later = 3,
}

/// How the lasting key vouches for the fresh one, by its number in the format (ADR 0071, decision 5).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[repr(u8)]
pub enum Way {
    /// It signs the hardware's statement about the fresh key, and can sign nothing else.
    Attests = 1,
    /// It signs the whole answer, whose fresh key has certificates of its own.
    Signs = 2,
}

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
    /// A kind that the format does not name.
    UnknownKind,
    /// An edition that the format does not name.
    UnknownEdition,
    /// A key with no certificate, with more than [`MAX_CERTIFICATES`], or with others beside the one that the
    /// lasting key attests.
    InvalidCount,
    /// A certificate of no bytes, or of more than [`MAX_CERTIFICATE_BYTES`].
    InvalidLength,
    /// Bytes follow where nothing may.
    ExtraData,
    /// A way of the lasting key that the format does not name.
    UnknownWay,
    /// No signature where the lasting key signs, or one of more than [`MAX_SIGNATURE_BYTES`].
    InvalidSignature,
}

impl Error {
    /// A stable number for the error, which the JNI bridge passes to the app. 3 was a kind that no version
    /// read yet, and is not given again.
    #[must_use]
    pub const fn code(self) -> i32 {
        match self {
            Self::TooLarge => 1,
            Self::Truncated => 2,
            Self::UnknownKind => 4,
            Self::UnknownEdition => 5,
            Self::InvalidCount => 6,
            Self::InvalidLength => 7,
            Self::ExtraData => 8,
            Self::UnknownWay => 9,
            Self::InvalidSignature => 10,
        }
    }
}

impl fmt::Display for Error {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(match self {
            Self::TooLarge => "answer too large",
            Self::Truncated => "truncated answer",
            Self::UnknownKind => "an answer of an unknown kind",
            Self::UnknownEdition => "an answer of an unknown edition",
            Self::InvalidCount => "no certificate, or too many, in the answer",
            Self::InvalidLength => "a certificate of an invalid length in the answer",
            Self::ExtraData => "unexpected data after the answer",
            Self::UnknownWay => "a lasting key of an unknown kind in the answer",
            Self::InvalidSignature => "no signature, or one too long, in the answer",
        })
    }
}

impl std::error::Error for Error {}

/// What an answer shows of a lasting key.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Tie {
    /// How the lasting key vouches for the fresh one.
    pub way: Way,
    /// The lasting key's own certificates, leaf first, right behind the fresh key's: 1 to
    /// [`MAX_CERTIFICATES`] in a first answer, and none in a later one.
    pub lasting: Vec<Range<usize>>,
    /// Where its signature stands, to the last byte, over all that stands before it: with [`Way::Signs`]
    /// alone.
    pub signature: Option<Range<usize>>,
}

/// An answer, its parts as ranges of the bytes that it was read from.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Answer {
    /// What kind of answer it is.
    pub kind: Kind,
    /// The edition that says it gave it.
    pub edition: Edition,
    /// The fresh key's certificates, leaf first: 1 to [`MAX_CERTIFICATES`], one after the other, none of them
    /// empty.
    pub certificates: Vec<Range<usize>>,
    /// The tie to a lasting key: none in an answer for now only, and one in each other.
    pub tie: Option<Tie>,
}

/// The next byte of `rest`, which then begins after it.
fn byte(rest: &mut &[u8]) -> Result<u8, Error> {
    let (&first, after) = rest.split_first().ok_or(Error::Truncated)?;
    *rest = after;
    Ok(first)
}

/// How many certificates a key has.
fn count(rest: &mut &[u8]) -> Result<usize, Error> {
    let count = usize::from(byte(rest)?);
    if (1..=MAX_CERTIFICATES).contains(&count) {
        Ok(count)
    } else {
        Err(Error::InvalidCount)
    }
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
        let mut rest = inside;
        let kind = match byte(&mut rest)? {
            1 => Kind::ForNow,
            2 => Kind::First,
            3 => Kind::Later,
            _ => return Err(Error::UnknownKind),
        };
        let edition = match byte(&mut rest)? {
            1 => Edition::Basic,
            2 => Edition::Play,
            3 => Edition::Advanced,
            _ => return Err(Error::UnknownEdition),
        };
        let way = match kind {
            Kind::ForNow => None,
            Kind::First | Kind::Later => Some(match byte(&mut rest)? {
                1 => Way::Attests,
                2 => Way::Signs,
                _ => return Err(Error::UnknownWay),
            }),
        };
        let fresh = count(&mut rest)?;
        if way == Some(Way::Attests) && fresh != 1 {
            return Err(Error::InvalidCount);
        }
        let lasting = match kind {
            Kind::First => count(&mut rest)?,
            Kind::ForNow | Kind::Later => 0,
        };
        let (lengths, held) = rest
            .split_at_checked(2 * (fresh + lasting))
            .ok_or(Error::Truncated)?;
        let mut start = inside.len() - held.len();
        let mut certificates = Vec::with_capacity(fresh + lasting);
        for &length in lengths.as_chunks().0 {
            let length = usize::from(u16::from_be_bytes(length));
            if !(1..=MAX_CERTIFICATE_BYTES).contains(&length) {
                return Err(Error::InvalidLength);
            }
            certificates.push(start..start + length);
            start += length;
        }
        let after = inside.len().checked_sub(start).ok_or(Error::Truncated)?;
        let signature = match way {
            Some(Way::Signs) if !(1..=MAX_SIGNATURE_BYTES).contains(&after) => {
                return Err(Error::InvalidSignature);
            }
            Some(Way::Signs) => Some(start..inside.len()),
            _ if after > 0 => return Err(Error::ExtraData),
            _ => None,
        };
        let lasting = certificates.split_off(fresh);
        Ok(Self {
            kind,
            edition,
            certificates,
            tie: way.map(|way| Tie {
                way,
                lasting,
                signature,
            }),
        })
    }
}

/// What the app is told of `inside`: for an answer its kind, its edition, with a lasting key its way and how
/// many of the certificates are the fresh key's, and where each certificate starts and ends; otherwise the
/// [`Error::code`] alone. A signature is what follows the last certificate. `AnswerInside.read` in the app
/// reads it.
#[must_use]
pub fn layout(inside: &[u8]) -> Vec<i32> {
    // At most MAX_BYTES, so every one fits.
    let number = |at: usize| i32::try_from(at).unwrap_or(i32::MAX);
    match Answer::read(inside) {
        Ok(answer) => {
            let mut numbers = vec![answer.kind as i32, answer.edition as i32];
            let lasting = answer.tie.map(|tie| {
                numbers.extend([tie.way as i32, number(answer.certificates.len())]);
                tie.lasting
            });
            let certificates = answer
                .certificates
                .into_iter()
                .chain(lasting.into_iter().flatten());
            numbers.extend(certificates.flat_map(|range| [number(range.start), number(range.end)]));
            numbers
        }
        Err(error) => vec![error.code()],
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// The inside of an answer for now only with `certificates`, as the app writes it (`AnswerInside.write`).
    fn inside(kind: u8, edition: u8, certificates: &[&[u8]]) -> Vec<u8> {
        let count = u8::try_from(certificates.len()).unwrap_or(u8::MAX);
        with_head(&[kind, edition, count], certificates)
    }

    /// `head`, then the lengths of `certificates` and they themselves.
    fn with_head(head: &[u8], certificates: &[&[u8]]) -> Vec<u8> {
        let mut out = head.to_vec();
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
                tie: None,
            })
        );
        assert_eq!(bytes.get(13..19), Some(&b"middle"[..]));
        assert_eq!(layout(&bytes), [1, 3, 9, 13, 13, 19, 19, 22]);
    }

    #[test]
    fn reads_an_answer_tied_to_a_lasting_key() {
        let signature = [7; MAX_SIGNATURE_BYTES];
        let alone = |range: Range<usize>| vec![range];
        // A first answer: the fresh key's certificates, then the lasting key's.
        let first = with_head(&[2, 1, 1, 1, 2], &[b"fresh", b"lasting", b"top"]);
        let tie = |way, lasting, signature| {
            Some(Tie {
                way,
                lasting,
                signature,
            })
        };
        let read =
            Answer::read(&first).map(|answer| (answer.kind, answer.certificates, answer.tie));
        let attests = tie(Way::Attests, vec![16..23, 23..26], None);
        assert_eq!(read, Ok((Kind::First, alone(11..16), attests)));
        assert_eq!(layout(&first), [2, 1, 1, 1, 11, 16, 16, 23, 23, 26]);
        let signed = [
            with_head(&[2, 3, 2, 2, 1], &[b"fresh", b"above", b"lasting"]),
            signature.to_vec(),
        ]
        .concat();
        let read = Answer::read(&signed).map(|answer| (answer.certificates, answer.tie));
        let signs = tie(Way::Signs, alone(21..28), Some(28..100));
        assert_eq!(read, Ok((vec![11..16, 16..21], signs)));
        assert_eq!(layout(&signed), [2, 3, 2, 2, 11, 16, 16, 21, 21, 28]);
        // A later one brings nothing of the lasting key but its signature, on the fresh certificate or behind all.
        let later = with_head(&[3, 1, 1, 1], &[b"fresh"]);
        let read =
            Answer::read(&later).map(|answer| (answer.kind, answer.certificates, answer.tie));
        let attests = tie(Way::Attests, vec![], None);
        assert_eq!(read, Ok((Kind::Later, alone(6..11), attests)));
        assert_eq!(layout(&later), [3, 1, 1, 1, 6, 11]);
        let signed = [with_head(&[3, 1, 2, 1], &[b"fresh"]), b"s".to_vec()].concat();
        let read = Answer::read(&signed).map(|answer| answer.tie);
        assert_eq!(read, Ok(tie(Way::Signs, vec![], Some(11..12))));
    }

    #[test]
    fn holds_an_answer_with_a_lasting_key_to_its_form() {
        for way in [0, 3, 255] {
            let read = Answer::read(&with_head(&[3, 1, way, 1], &[b"fresh"]));
            assert_eq!(read, Err(Error::UnknownWay));
        }
        // The one certificate that an attest key signs has none above it: they would be believed by nobody.
        let attests =
            |head: &[u8], count: usize| Answer::read(&with_head(head, &vec![&b"x"[..]; count]));
        assert_eq!(attests(&[3, 1, 1, 2], 2), Err(Error::InvalidCount));
        assert_eq!(attests(&[2, 1, 1, 2, 1], 3), Err(Error::InvalidCount));
        // A first answer has the lasting key's certificates, and not more than a chain has.
        assert_eq!(attests(&[2, 1, 1, 1, 0], 1), Err(Error::InvalidCount));
        assert_eq!(attests(&[2, 1, 1, 1, 5], 6), Err(Error::InvalidCount));
        assert!(attests(&[2, 1, 1, 1, 4], 5).is_ok());
        // A signature stands where the lasting key signs, and nowhere else.
        for (way, longest) in [(1, 0), (2, MAX_SIGNATURE_BYTES)] {
            for (head, count) in [(vec![3, 1, way, 1], 1), (vec![2, 1, way, 1, 1], 2)] {
                let whole = with_head(&head, &vec![&b"x"[..]; count]);
                for more in [0, 1, 71, 72, 73, 200] {
                    let read = Answer::read(&[whole.clone(), vec![7; more]].concat());
                    let expected = match way {
                        1 if more > 0 => Some(Error::ExtraData),
                        2 if more == 0 || more > longest => Some(Error::InvalidSignature),
                        _ => None,
                    };
                    assert_eq!(read.err(), expected, "{way} {more}");
                }
            }
        }
    }

    #[test]
    fn reads_each_edition_and_each_kind() {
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
        for kind in [0, 4, 255] {
            let read = Answer::read(&inside(kind, 1, &[b"leaf"]));
            assert_eq!(read, Err(Error::UnknownKind));
        }
    }

    #[test]
    fn refuses_every_cut_and_every_byte_more() {
        for bytes in [
            inside(1, 1, &[b"leaf", b"middle", b"top"]),
            with_head(&[2, 1, 1, 1, 2], &[b"fresh", b"lasting", b"top"]),
            with_head(&[3, 1, 1, 1], &[b"fresh"]),
        ] {
            for end in 0..bytes.len() {
                let cut = bytes.get(..end).unwrap_or_default();
                assert_eq!(Answer::read(cut), Err(Error::Truncated), "{end}");
            }
            let longer = [&bytes[..], &[0]].concat();
            assert_eq!(Answer::read(&longer), Err(Error::ExtraData));
        }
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
            Error::UnknownKind,
            Error::UnknownEdition,
            Error::InvalidCount,
            Error::InvalidLength,
            Error::ExtraData,
            Error::UnknownWay,
            Error::InvalidSignature,
        ];
        let codes: Vec<i32> = errors.iter().map(|error| error.code()).collect();
        assert_eq!(codes, [1, 2, 4, 5, 6, 7, 8, 9, 10]);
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
        assert!(rows >= 30, "{rows} rows");
    }
}
