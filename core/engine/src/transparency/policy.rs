//! A trust policy: which logs and witnesses count, and how many witnesses must have seen a log (sigsum-go's
//! `doc/policy.md`, v1.0.0), and the project's own rule that no policy may be met by fewer than two witnesses.

use core::fmt;

use super::lines::{Lines, hex, number};
use super::{Hash, sha256, usable_key};

/// The longest policy file that is read.
pub const MAX_POLICY_BYTES: usize = 16 << 10;
/// The most logs, witnesses and groups each: the number the text asks every reader to take at least.
const MAX_OF_EACH: usize = 32;
/// The name that stands for no witness at all.
const NONE: &[u8] = b"none";
/// The fewest witnesses that may be enough.
const FEWEST_WITNESSES: usize = 2;

/// A policy file that is not one, or that would trust fewer than two witnesses.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct PolicyError;

impl fmt::Display for PolicyError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str("not a trust policy that can be used")
    }
}

impl std::error::Error for PolicyError {}

/// A log or a witness: its key, and the key's hash, by which proofs name it.
#[derive(Clone, Debug, PartialEq, Eq)]
struct Entity {
    hash: Hash,
    key: ed25519_compact::PublicKey,
}

/// What a name in the file stands for.
#[derive(Clone, Debug, PartialEq, Eq)]
enum Named {
    /// The witness at this place in the file's list of witnesses.
    Witness(usize),
    /// At least `least` of the names at these places in the file's list of names, each above this one.
    Group { least: usize, members: Vec<usize> },
}

/// A policy file as read.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Policy {
    logs: Vec<Entity>,
    witnesses: Vec<Entity>,
    /// Every witness and group in the order of the file: a group names only what stands above it, so one pass from the
    /// first to the last decides them all.
    named: Vec<Named>,
    quorum: usize,
}

impl Policy {
    /// Reads a policy file.
    ///
    /// # Errors
    ///
    /// [`PolicyError`] where the text is not a policy by sigsum-go's `doc/policy.md`, or is too large, or fewer than two
    /// witnesses could meet it.
    pub fn parse(text: &[u8]) -> Result<Self, PolicyError> {
        Self::read(text).ok_or(PolicyError)
    }

    fn read(text: &[u8]) -> Option<Self> {
        // The allowed octets are tab, newline and everything from 0x20 up but 0x7F.
        let allowed = |&byte: &u8| matches!(byte, b'\t' | b'\n' | 0x20..=0x7E | 0x80..);
        if text.len() > MAX_POLICY_BYTES || !text.iter().all(allowed) {
            return None;
        }
        let (mut logs, mut witnesses) = (Vec::new(), Vec::new());
        // Each witness and group: its name, whether a group has it already, and what it stands for.
        let mut names: Vec<(&[u8], bool, Named)> = Vec::new();
        let (mut quorum, mut groups) = (None, 0);
        let mut lines = Lines::new(text);
        while !lines.is_done() {
            let words: Vec<&[u8]> = lines
                .next()?
                .split(|byte| matches!(byte, b' ' | b'\t'))
                .filter(|word| !word.is_empty())
                .collect();
            let place = |names: &[(&[u8], bool, Named)], name: &[u8]| {
                names.iter().position(|(known, _, _)| *known == name)
            };
            let is_new = |names: &[(&[u8], bool, Named)], name: &[u8]| {
                name != NONE && place(names, name).is_none()
            };
            match words[..] {
                [] => {}
                [first, ..] if first.starts_with(b"#") => {}
                [b"log", key] | [b"log", key, _] => add(&mut logs, key)?,
                [b"witness", name, key] | [b"witness", name, key, _] if is_new(&names, name) => {
                    add(&mut witnesses, key)?;
                    names.push((name, false, Named::Witness(witnesses.len() - 1)));
                }
                [b"group", name, least, ref members @ ..]
                    if !members.is_empty() && groups < MAX_OF_EACH && is_new(&names, name) =>
                {
                    let least = match least {
                        b"any" => 1,
                        b"all" => members.len(),
                        digits => usize::try_from(number(digits)?).ok()?,
                    };
                    if least == 0 || least > members.len() {
                        return None;
                    }
                    let mut places = Vec::with_capacity(members.len());
                    for member in members {
                        let place = place(&names, member)?;
                        let (_, taken, _) = names.get_mut(place)?;
                        if core::mem::replace(taken, true) {
                            return None;
                        }
                        places.push(place);
                    }
                    let members = places;
                    names.push((name, false, Named::Group { least, members }));
                    groups += 1;
                }
                [b"quorum", name] if quorum.is_none() => quorum = Some(place(&names, name)?),
                _ => return None,
            }
        }
        let policy = Self {
            logs,
            witnesses,
            named: names.into_iter().map(|(_, _, named)| named).collect(),
            quorum: quorum?,
        };
        (policy.fewest_witnesses()? >= FEWEST_WITNESSES).then_some(policy)
    }

    /// The key of the log with this key hash.
    pub(super) fn log(&self, hash: &Hash) -> Option<&ed25519_compact::PublicKey> {
        find(&self.logs, hash).map(|(_, key)| key)
    }

    /// The witness with this key hash: its place, and its key.
    pub(super) fn witness(&self, hash: &Hash) -> Option<(usize, &ed25519_compact::PublicKey)> {
        find(&self.witnesses, hash)
    }

    /// Whether the witnesses at the places in `seen` are enough.
    pub(super) fn is_met(&self, seen: &[usize]) -> bool {
        let mut met: Vec<bool> = Vec::with_capacity(self.named.len());
        for named in &self.named {
            met.push(match named {
                Named::Witness(place) => seen.contains(place),
                Named::Group { least, members } => {
                    let met = |member: &&usize| met.get(**member) == Some(&true);
                    members.iter().filter(met).count() >= *least
                }
            });
        }
        met.get(self.quorum) == Some(&true)
    }

    /// The fewest witnesses that can meet the quorum: a group needs its cheapest members.
    fn fewest_witnesses(&self) -> Option<usize> {
        let mut fewest: Vec<usize> = Vec::with_capacity(self.named.len());
        for named in &self.named {
            fewest.push(match named {
                Named::Witness(_) => 1,
                Named::Group { least, members } => {
                    let mut needs: Vec<usize> = members
                        .iter()
                        .filter_map(|&member| fewest.get(member).copied())
                        .collect();
                    needs.sort_unstable();
                    needs.iter().take(*least).sum()
                }
            });
        }
        fewest.get(self.quorum).copied()
    }
}

fn find<'a>(
    entities: &'a [Entity],
    hash: &Hash,
) -> Option<(usize, &'a ed25519_compact::PublicKey)> {
    let place = entities.iter().position(|entity| entity.hash == *hash)?;
    entities.get(place).map(|entity| (place, &entity.key))
}

/// Adds a log or a witness by its key in hex. `None` for a key that is none, that is there already, or too many.
fn add(entities: &mut Vec<Entity>, digits: &[u8]) -> Option<()> {
    let raw = hex::<32>(digits)?;
    let (hash, key) = (sha256(&[&raw]), usable_key(&raw)?);
    if entities.len() == MAX_OF_EACH || find(entities, &hash).is_some() {
        return None;
    }
    entities.push(Entity { hash, key });
    Some(())
}
