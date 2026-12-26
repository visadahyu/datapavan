//! A Sigsum proof, version 2: reading its text (`doc/sigsum-proof.md`) and checking it with no network.

use core::fmt::{self, Write as _};

use super::lines::{Lines, fields, hex, number, to_base64, to_hex};
use super::{Hash, Policy, merkle, sha256, signed, usable_key};

/// The longest proof that is read. A real one is about 4.4 KB with a dozen witnesses.
pub const MAX_PROOF_BYTES: usize = 16 << 10;
/// The most cosignatures: a log keeps some of witnesses that no policy here names.
const MAX_COSIGNATURES: usize = 64;
/// The longest way up a tree of at most 2^63-1 entries.
const MAX_PATH: usize = 63;
/// The seconds a proof's time may name, 2026-01-01 to 2099-12-31. Any other counts for the quorum, but is no date.
const FIRST_TIME: u64 = 1_767_225_600;
const LAST_TIME: u64 = 4_102_444_799;
/// How the other form starts that Sigsum is to use (C2SP's `tlog-proof`).
const OTHER_FORM: &[u8] = b"c2sp.org/tlog-proof@v1";

/// Why a proof shows nothing.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Error {
    /// The text is not a proof, or is longer than this reader takes.
    Damaged,
    /// The proof is in a form made after this reader.
    NewerForm,
    /// The entry is by a key that is not one of the submit keys asked about.
    UnknownKey,
    /// The entry is for none of the files asked about, or its signature was changed: the proof cannot tell which, since
    /// the checksum is not in it.
    OtherFile,
    /// No policy asked about names the log.
    UnknownLog,
    /// The parts do not belong together: the log did not sign this tree, or the entry is not in it.
    Broken,
    /// Too few of the policy's witnesses have a valid cosignature on it.
    FewWitnesses,
    /// Enough witnesses saw it, but only after the policy's last day.
    EndedPolicy,
}

impl Error {
    /// A stable number for the error, which the JNI bridge passes to the app.
    #[must_use]
    pub const fn code(self) -> i32 {
        match self {
            Self::Damaged => 1,
            Self::NewerForm => 2,
            Self::UnknownKey => 3,
            Self::OtherFile => 4,
            Self::UnknownLog => 5,
            Self::Broken => 6,
            Self::FewWitnesses => 7,
            Self::EndedPolicy => 8,
        }
    }
}

impl fmt::Display for Error {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(match self {
            Self::Damaged => "not a proof, or a damaged one",
            Self::NewerForm => "a proof in a newer form",
            Self::UnknownKey => "a proof signed with an unknown key",
            Self::OtherFile => "a proof for another file",
            Self::UnknownLog => "a proof from an unknown log",
            Self::Broken => "a proof whose parts do not fit together",
            Self::FewWitnesses => "a proof that too few witnesses saw",
            Self::EndedPolicy => "a proof made after its policy's end",
        })
    }
}

impl std::error::Error for Error {}

/// A key that enters files in the log for the project.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct SubmitKey {
    hash: Hash,
    key: ed25519_compact::PublicKey,
}

impl SubmitKey {
    /// The key from its 32 bytes, unless it is no usable Ed25519 key.
    #[must_use]
    pub fn new(raw: &[u8; 32]) -> Option<Self> {
        usable_key(raw).map(|key| Self {
            hash: sha256(&[raw]),
            key,
        })
    }
}

/// A policy as it is held: with the last second in which a witness's time is still accepted, if it was ended.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Held {
    /// The policy.
    pub policy: Policy,
    /// Its last second, in seconds since 1970, or `None` while it is in use.
    pub until: Option<u64>,
}

/// What a proof shows.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Seen {
    /// The file it is for, by its place among those asked about.
    pub file: usize,
    /// The submit key that signed the entry, by its place.
    pub key: usize,
    /// The policy it passes, by its place.
    pub policy: usize,
    /// When enough witnesses had seen it, in seconds since 1970. `None` where the time they gave is no day in 2026 to
    /// 2099.
    pub time: Option<u64>,
    /// How many of the policy's witnesses had seen it by then.
    pub witnesses: usize,
}

/// A witness's signature on a tree.
#[derive(Clone, Debug, PartialEq, Eq)]
struct Cosignature {
    witness: Hash,
    time: u64,
    signature: [u8; 64],
}

/// The text of a proof, read and not checked.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Proof {
    log: Hash,
    submitter: Hash,
    leaf_signature: [u8; 64],
    size: u64,
    root: Hash,
    signature: [u8; 64],
    cosignatures: Vec<Cosignature>,
    index: u64,
    path: Vec<Hash>,
}

impl Proof {
    /// Reads the text of a proof.
    ///
    /// # Errors
    ///
    /// [`Error::Damaged`] and [`Error::NewerForm`].
    pub fn parse(text: &[u8]) -> Result<Self, Error> {
        if text.len() > MAX_PROOF_BYTES {
            return Err(Error::Damaged);
        }
        let mut lines = Lines::new(text);
        let first = lines.next().ok_or(Error::Damaged)?;
        let version = first.strip_prefix(b"version=").and_then(number);
        if first == OTHER_FORM || version.is_some_and(|version| version > 2) {
            return Err(Error::NewerForm);
        }
        if version != Some(2) {
            return Err(Error::Damaged);
        }
        Self::read(lines).ok_or(Error::Damaged)
    }

    /// Reads everything after the first line, to the last byte.
    fn read(mut lines: Lines<'_>) -> Option<Self> {
        let log = hex(lines.value(b"log=")?)?;
        let [submitter, leaf_signature] = fields(lines.value(b"leaf=")?)?;
        let (submitter, leaf_signature) = (hex(submitter)?, hex(leaf_signature)?);
        if !lines.next()?.is_empty() {
            return None;
        }
        let size = number(lines.value(b"size=")?)?;
        let root = hex(lines.value(b"root_hash=")?)?;
        let signature = hex(lines.value(b"signature=")?)?;
        let mut cosignatures: Vec<Cosignature> = Vec::new();
        while let Some(line) = lines.value(b"cosignature=") {
            let [witness, time, signature] = fields(line)?;
            let cosignature = Cosignature {
                witness: hex(witness)?,
                time: number(time)?,
                signature: hex(signature)?,
            };
            let known = |other: &Cosignature| other.witness == cosignature.witness;
            if cosignatures.len() == MAX_COSIGNATURES || cosignatures.iter().any(known) {
                return None;
            }
            cosignatures.push(cosignature);
        }
        let (mut index, mut path) = (0, Vec::new());
        // The entry of a tree of one is its root: no path, and no empty line before it.
        if size > 1 {
            if !lines.next()?.is_empty() {
                return None;
            }
            index = number(lines.value(b"leaf_index=")?)?;
            while let Some(line) = lines.value(b"node_hash=") {
                if path.len() == MAX_PATH {
                    return None;
                }
                path.push(hex(line)?);
            }
            if path.is_empty() {
                return None;
            }
        }
        (size > 0 && lines.is_done()).then_some(Self {
            log,
            submitter,
            leaf_signature,
            size,
            root,
            signature,
            cosignatures,
            index,
            path,
        })
    }

    /// The proof as text again: what [`Proof::parse`] read, with its hex digits in lowercase.
    #[must_use]
    pub fn to_text(&self) -> String {
        let mut text = format!(
            "version=2\nlog={}\nleaf={} {}\n\nsize={}\nroot_hash={}\nsignature={}\n",
            to_hex(&self.log),
            to_hex(&self.submitter),
            to_hex(&self.leaf_signature),
            self.size,
            to_hex(&self.root),
            to_hex(&self.signature),
        );
        // Writing to a string cannot fail.
        for one in &self.cosignatures {
            let (witness, signature) = (to_hex(&one.witness), to_hex(&one.signature));
            let _ = writeln!(text, "cosignature={witness} {} {signature}", one.time);
        }
        if self.size > 1 {
            let _ = writeln!(text, "\nleaf_index={}", self.index);
            for node in &self.path {
                let _ = writeln!(text, "node_hash={}", to_hex(node));
            }
        }
        text
    }

    /// Whether `key` signed the entry for the file whose SHA-256 is `file`.
    fn is_for(&self, file: &Hash, key: &SubmitKey) -> bool {
        let message = [b"sigsum.org/v1/tree-leaf\0".as_slice(), &sha256(&[file])].concat();
        signed(&key.key, &message, &self.leaf_signature)
    }

    /// The tree as the log signs it.
    fn tree_head(&self) -> String {
        format!(
            "sigsum.org/v1/tree/{}\n{}\n{}\n",
            to_hex(&self.log),
            self.size,
            to_base64(&self.root)
        )
    }

    /// When `policy`'s quorum was first complete, of the witnesses whose cosignature on `head` is valid, and how many of
    /// them had seen it by then. Witnesses that the policy does not name, or whose signature does not match, count for
    /// nothing, and do no harm.
    fn quorum(&self, policy: &Policy, head: &str) -> Option<(u64, usize)> {
        let mut valid: Vec<(u64, &Hash, usize)> = self
            .cosignatures
            .iter()
            .filter_map(|one| {
                let (place, key) = policy.witness(&one.witness)?;
                let message = format!("cosignature/v1\ntime {}\n{head}", one.time);
                signed(key, message.as_bytes(), &one.signature).then_some((
                    one.time,
                    &one.witness,
                    place,
                ))
            })
            .collect();
        valid.sort_unstable();
        let mut seen = Vec::with_capacity(valid.len());
        for (time, _, place) in valid {
            seen.push(place);
            if policy.is_met(&seen) {
                return Some((time, seen.len()));
            }
        }
        None
    }
}

/// Checks the proof `text`: that one of `keys` entered one of `files`, by their SHA-256, in a log that one of `policies`
/// names, and that enough of that policy's witnesses had seen the log with the entry in it. The policies are tried in
/// their order, and the first that passes is the one told.
///
/// # Errors
///
/// The first of [`Error`]'s reasons that applies, in their order; a proof that no policy passes gives the reason of the
/// one that came furthest.
pub fn verify(
    text: &[u8],
    files: &[Hash],
    keys: &[SubmitKey],
    policies: &[Held],
) -> Result<Seen, Error> {
    let keys: Vec<&SubmitKey> = keys.iter().collect();
    let policies: Vec<&Held> = policies.iter().collect();
    parse_and_verify(text, files, &keys, &policies)
}

/// [`verify`], for keys and policies picked out of more.
pub(super) fn parse_and_verify(
    text: &[u8],
    files: &[Hash],
    keys: &[&SubmitKey],
    policies: &[&Held],
) -> Result<Seen, Error> {
    let proof = Proof::parse(text)?;
    let key = keys
        .iter()
        .position(|key| key.hash == proof.submitter)
        .ok_or(Error::UnknownKey)?;
    let (file, file_hash) = files
        .iter()
        .enumerate()
        .find(|(_, file)| keys.get(key).is_some_and(|key| proof.is_for(file, key)))
        .ok_or(Error::OtherFile)?;
    // Every policy that names the log names the same key: the log's hash is its key's.
    let log = policies
        .iter()
        .find_map(|held| held.policy.log(&proof.log))
        .ok_or(Error::UnknownLog)?;
    let head = proof.tree_head();
    if !signed(log, head.as_bytes(), &proof.signature) {
        return Err(Error::Broken);
    }
    let mut furthest = Error::FewWitnesses;
    for (policy, held) in policies.iter().enumerate() {
        if held.policy.log(&proof.log).is_none() {
            continue;
        }
        let Some((time, witnesses)) = proof.quorum(&held.policy, &head) else {
            continue;
        };
        let time = (FIRST_TIME..=LAST_TIME).contains(&time).then_some(time);
        let in_use = held
            .until
            .is_none_or(|until| time.is_some_and(|time| time <= until));
        if !in_use {
            furthest = Error::EndedPolicy;
            continue;
        }
        let leaf = merkle::leaf(
            &sha256(&[file_hash]),
            &proof.leaf_signature,
            &proof.submitter,
        );
        if merkle::root(leaf, proof.index, proof.size, &proof.path) != Some(proof.root) {
            return Err(Error::Broken);
        }
        return Ok(Seen {
            file,
            key,
            policy,
            time,
            witnesses,
        });
    }
    Err(furthest)
}
