//! The list of proofs in a data pack (`transparency/proofs.txt`), and the same form beside a release: for each file
//! that the project published, its name, its SHA-256, the policy its proof was collected under, and the proof.
//!
//! ```text
//! datapavan-proofs 1
//! file datapavan-basic-0.3.0.apk <64 hex digits> sigsum-generic-2025-1 2512
//! <the 2512 bytes of its proof>
//! file ...
//! end
//! ```
//!
//! The list only carries proofs: a name and a hash in it are signed by nobody but whoever signed the pack.

use core::fmt;

use super::lines::{Lines, fields, hex, number, to_hex};
use super::{Error, Hash, Held, MAX_PROOF_BYTES, Seen, SubmitKey, verify};

/// The longest list that is read.
pub const MAX_LIST_BYTES: usize = 4 << 20;
/// The most files in one list. Two years of releases are some ninety.
pub const MAX_RECORDS: usize = 1024;
/// The longest name of a file or a policy.
const MAX_NAME_BYTES: usize = 128;
const FORMAT_NAME: &[u8] = b"datapavan-proofs ";
const FORMAT: &[u8] = b"datapavan-proofs 1";

/// Why a list was refused.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum ListError {
    /// The text is not a list of proofs, or is damaged.
    Damaged,
    /// The list is in a newer format than this reader takes.
    NewerForm,
}

impl fmt::Display for ListError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(match self {
            Self::Damaged => "not a list of proofs",
            Self::NewerForm => "a list of proofs in a newer format",
        })
    }
}

impl std::error::Error for ListError {}

/// One file of the list.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Record<'a> {
    /// The file's name, as published.
    pub name: &'a str,
    /// Its SHA-256.
    pub hash: Hash,
    /// The name of the policy its proof was collected under.
    pub policy: &'a str,
    /// The proof's text.
    pub proof: &'a [u8],
}

impl Record<'_> {
    /// Checks the record's proof for the record's own hash, under the policy it names alone. `policies` are held by name.
    ///
    /// # Errors
    ///
    /// As [`verify`]; [`Error::UnknownLog`] where no policy has the record's name for it.
    pub fn verify(&self, keys: &[SubmitKey], policies: &[(&str, Held)]) -> Result<Seen, Error> {
        let place = policies
            .iter()
            .position(|(name, _)| *name == self.policy)
            .ok_or(Error::UnknownLog)?;
        let held = policies.get(place).ok_or(Error::UnknownLog)?.1.clone();
        verify(self.proof, &[self.hash], keys, &[held]).map(|seen| Seen {
            policy: place,
            ..seen
        })
    }
}

/// The version of a release: three numbers, compared as numbers.
#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord)]
pub struct Version(pub [u32; 3]);

impl Version {
    /// Reads `1.20.3`: exactly three numbers with no leading zero, each at most 2^31-1.
    #[must_use]
    pub fn parse(text: &str) -> Option<Self> {
        let mut parts = text.as_bytes().split(|&byte| byte == b'.');
        let mut part = || {
            let number = u32::try_from(number(parts.next()?)?).ok()?;
            i32::try_from(number).is_ok().then_some(number)
        };
        let version = Self([part()?, part()?, part()?]);
        parts.next().is_none().then_some(version)
    }
}

/// A list of proofs.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct List<'a> {
    records: Vec<Record<'a>>,
}

impl<'a> List<'a> {
    /// Reads a list. The proofs in it are not read yet: one that is damaged spoils its own file alone.
    ///
    /// # Errors
    ///
    /// [`ListError::Damaged`] unless the text is a whole list with its names in ascending order and no SHA-256 twice: a
    /// proof does not name its file, so a hash under two names could make a published file look like another.
    pub fn parse(text: &'a [u8]) -> Result<Self, ListError> {
        if text.len() > MAX_LIST_BYTES {
            return Err(ListError::Damaged);
        }
        let mut lines = Lines::new(text);
        let first = lines.next().ok_or(ListError::Damaged)?;
        if first != FORMAT {
            let version = first.strip_prefix(FORMAT_NAME).and_then(number);
            return Err(match version {
                Some(2..) => ListError::NewerForm,
                _ => ListError::Damaged,
            });
        }
        Self::read(lines).ok_or(ListError::Damaged)
    }

    fn read(mut lines: Lines<'a>) -> Option<Self> {
        let mut records: Vec<Record<'a>> = Vec::new();
        while let Some(line) = lines.value(b"file ") {
            let [name, hash, policy, bytes] = fields(line)?;
            let (name, policy) = (is_name(name)?, is_name(policy)?);
            let bytes = usize::try_from(number(bytes)?).ok()?;
            if bytes == 0 || bytes > MAX_PROOF_BYTES || records.len() == MAX_RECORDS {
                return None;
            }
            if records.last().is_some_and(|before| before.name >= name) {
                return None;
            }
            records.push(Record {
                name,
                hash: hex(hash)?,
                policy,
                proof: lines.take(bytes)?,
            });
        }
        let mut hashes: Vec<Hash> = records.iter().map(|record| record.hash).collect();
        hashes.sort_unstable();
        let is_twice = hashes.windows(2).any(|pair| pair[0] == pair[1]);
        (lines.next()? == b"end" && lines.is_done() && !is_twice).then_some(Self { records })
    }

    /// The files, by their names in ascending order.
    #[must_use]
    pub fn records(&self) -> &[Record<'a>] {
        &self.records
    }

    /// The record of the file `name`.
    #[must_use]
    pub fn find(&self, name: &str) -> Option<&Record<'a>> {
        let place = self
            .records
            .binary_search_by(|record| record.name.cmp(name));
        self.records.get(place.ok()?)
    }

    /// The oldest and the newest release among the files named `<before><version>.apk`.
    #[must_use]
    pub fn releases(&self, before: &str) -> Option<(Version, Version)> {
        let versions = self.records.iter().filter_map(|record| {
            Version::parse(record.name.strip_prefix(before)?.strip_suffix(".apk")?)
        });
        versions.fold(None, |range, version| match range {
            None => Some((version, version)),
            Some((old, new)) => Some((version.min(old), version.max(new))),
        })
    }

    /// The list as text again.
    #[must_use]
    pub fn to_text(&self) -> Vec<u8> {
        let mut text = [FORMAT, b"\n"].concat();
        for record in &self.records {
            let (hash, bytes) = (to_hex(&record.hash), record.proof.len());
            let line = format!("file {} {hash} {} {bytes}\n", record.name, record.policy);
            text.extend_from_slice(line.as_bytes());
            text.extend_from_slice(record.proof);
        }
        text.extend_from_slice(b"end\n");
        text
    }
}

/// A name of letters, digits, `.`, `_` and `-` that does not start with `.`, as the paths of a data pack.
fn is_name(name: &[u8]) -> Option<&str> {
    let plain = |&byte: &u8| byte.is_ascii_alphanumeric() || b"._-".contains(&byte);
    if name.len() > MAX_NAME_BYTES || !name.iter().all(plain) || name.starts_with(b".") {
        return None;
    }
    core::str::from_utf8(name)
        .ok()
        .filter(|name| !name.is_empty())
}
