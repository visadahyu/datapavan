//! What the app asks of a proof or of a list, as it crosses into its isolated process and back: numbers alone, so that a
//! reader that a crafted file subverted can hand the app nothing but wrong numbers, which the app checks.

use super::lines::{fields, number};
use super::list::is_name;
use super::proof::parse_and_verify;
use super::{Error, Hash, Held, List, ListError, Policy, Seen, SubmitKey, Version};

/// How a list starts, whatever its version; any other text is read as a proof.
const LIST: &[u8] = b"datapavan-proofs ";
/// The most of each that is asked about.
const MAX_ASKED: usize = 16;
/// The file is not on the list.
const NOT_LISTED: i64 = 100;
/// The list has a whole proof under the file's name, for other bytes.
const OTHER_BYTES: i64 = 101;

/// What is asked: of which files, under which submit keys and policies.
#[derive(Clone, Copy, Debug)]
pub struct Question<'a> {
    /// The SHA-256 of each file, 32 bytes each.
    pub files: &'a [u8],
    /// The name each file has on a list, separated by `\n`.
    pub names: &'a str,
    /// The submit keys, 32 bytes each.
    pub keys: &'a [u8],
    /// The policies, one after the other.
    pub policies: &'a [u8],
    /// Of each policy, in the same order and separated by `\n`: its name, its length in bytes, and its last second or `-`.
    pub table: &'a str,
}

/// The question as read, with the place each key and policy had in it. One that cannot be used is left out, never the
/// others.
struct Asked<'a> {
    files: Vec<(Hash, &'a str)>,
    keys: Vec<(usize, SubmitKey)>,
    policies: Vec<(usize, &'a str, Held)>,
}

impl<'a> Question<'a> {
    fn read(&self) -> Option<Asked<'a>> {
        let (hashes, rest) = self.files.as_chunks::<32>();
        let (keys, more) = self.keys.as_chunks::<32>();
        let names: Vec<&str> = self.names.lines().collect();
        let too_many = hashes.len().max(keys.len()) > MAX_ASKED;
        if !rest.is_empty() || !more.is_empty() || too_many || names.len() != hashes.len() {
            return None;
        }
        let mut policies = Vec::new();
        let mut texts = self.policies;
        for (place, row) in self.table.lines().enumerate() {
            let [name, bytes, until] = fields(row.as_bytes())?;
            let (text, after) = texts.split_at_checked(usize::try_from(number(bytes)?).ok()?)?;
            texts = after;
            let until = match until {
                b"-" => None,
                second => Some(number(second)?),
            };
            if let (Some(name), Ok(policy)) = (is_name(name), Policy::parse(text)) {
                policies.push((place, name, Held { policy, until }));
            }
        }
        (texts.is_empty() && policies.len() <= MAX_ASKED).then(|| Asked {
            files: hashes.iter().copied().zip(names).collect(),
            keys: keys
                .iter()
                .enumerate()
                .filter_map(|(place, raw)| Some((place, SubmitKey::new(raw)?)))
                .collect(),
            policies,
        })
    }
}

impl Asked<'_> {
    /// Checks `proof` for `files` under the policies whose name `takes` accepts, each place told as the question has it.
    fn verify(
        &self,
        proof: &[u8],
        files: &[Hash],
        takes: impl Fn(&str) -> bool,
    ) -> Result<Seen, Error> {
        let held: Vec<&(usize, &str, Held)> = self
            .policies
            .iter()
            .filter(|(_, name, _)| takes(name))
            .collect();
        let keys: Vec<&SubmitKey> = self.keys.iter().map(|(_, key)| key).collect();
        let policies: Vec<&Held> = held.iter().map(|(_, _, held)| held).collect();
        let seen = parse_and_verify(proof, files, &keys, &policies)?;
        let key = self.keys.get(seen.key).ok_or(Error::UnknownKey)?.0;
        let policy = held.get(seen.policy).ok_or(Error::UnknownLog)?.0;
        Ok(Seen {
            key,
            policy,
            ..seen
        })
    }

    /// One file against a list: `[state, key, policy, time, witnesses]`.
    fn on_list(&self, list: &List<'_>, hash: Hash, name: &str) -> [i64; 5] {
        // A file is found by its bytes, whatever its name there: the proof is of the bytes.
        let same = list.records().iter().find(|record| record.hash == hash);
        let Some(record) = same.or_else(|| list.find(name)) else {
            return none(NOT_LISTED);
        };
        match self.verify(record.proof, &[record.hash], |name| name == record.policy) {
            Err(error) => none(error.code().into()),
            Ok(_) if same.is_none() => none(OTHER_BYTES),
            Ok(seen) => numbers(seen),
        }
    }
}

const fn none(state: i64) -> [i64; 5] {
    [state, -1, -1, -1, -1]
}

fn numbers(seen: Seen) -> [i64; 5] {
    // Places, a time and a count, all far below 2^63.
    let number = |value: usize| i64::try_from(value).unwrap_or(-1);
    let time = seen.time.and_then(|time| i64::try_from(time).ok());
    [
        0,
        number(seen.key),
        number(seen.policy),
        time.unwrap_or(-1),
        number(seen.witnesses),
    ]
}

/// Answers `question` about `text`, a proof or a list of them.
///
/// For a proof: `[0, file, state, key, policy, time, witnesses]`. For a list: `[1, state]`, then for each file asked about
/// `[state, key, policy, time, witnesses]`, then the oldest and the newest release of Basic and of Advanced on it, three
/// numbers each, or -1 for each number where there is none. A state is 0 where the proof holds, an [`Error::code`], 100
/// where the file is not on the list, and 101 where a whole proof under its name there is for other bytes; the list's own
/// is 0, 1 for a damaged list or 2 for a newer one. A time is in seconds since 1970, -1 where it is no date. Empty for a
/// question that is none.
#[must_use]
pub fn answer(text: &[u8], question: &Question<'_>) -> Vec<i64> {
    let Some(asked) = question.read() else {
        return Vec::new();
    };
    if !text.starts_with(LIST) {
        let files: Vec<Hash> = asked.files.iter().map(|(hash, _)| *hash).collect();
        let (file, numbers) = match asked.verify(text, &files, |_| true) {
            Ok(seen) => (i64::try_from(seen.file).unwrap_or(-1), numbers(seen)),
            Err(error) => (-1, none(error.code().into())),
        };
        return [&[0, file], &numbers[..]].concat();
    }
    let list = match List::parse(text) {
        Ok(list) => list,
        Err(ListError::Damaged) => return vec![1, 1],
        Err(ListError::NewerForm) => return vec![1, 2],
    };
    let mut answer = vec![1, 0];
    for (hash, name) in &asked.files {
        answer.extend(asked.on_list(&list, *hash, name));
    }
    for edition in ["datapavan-basic-", "datapavan-advanced-"] {
        match list.releases(edition) {
            Some((Version(old), Version(new))) => {
                answer.extend(old.iter().chain(&new).map(|&part| i64::from(part)));
            }
            None => answer.extend([-1; 6]),
        }
    }
    answer
}
