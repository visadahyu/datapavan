//! Fuzzing of the proofs of the public record (ADR 0062). The input is read as each of the texts: a proof, a policy and
//! a list, none of which may panic, and what is accepted, written again, is the input with its hex in lowercase. Then
//! the input makes a proof of its own, signed with the made-up log's public keys, so that the checks after the
//! signatures are reached too: which entry of which tree, which witnesses at which times, and what is damaged. A pass
//! must be what a plain reading of RFC 9162 and of the policy says.
#![no_main]

use std::sync::LazyLock;

use datapavan_engine::transparency::{Error, Held, List, Policy, Proof, SubmitKey, verify};
use ed25519_compact::{KeyPair, Seed};
use libfuzzer_sys::fuzz_target;
use sha2::{Digest, Sha256};

type Hash = [u8; 32];

const POLICY: &[u8] = include_bytes!("../../../scripts/testdata/policy-datapavan-test.txt");
const KEYS: &str = include_str!("../../../scripts/testdata/public-record-test.tsv");
const BASE64: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
const FILE: Hash = [7; 32];

struct Made {
    policy: Policy,
    submit: KeyPair,
    log: KeyPair,
    witnesses: Vec<KeyPair>,
}

static MADE: LazyLock<Made> = LazyLock::new(|| {
    let key = |name: &str| {
        let row = KEYS
            .lines()
            .find(|line| line.split('\t').next() == Some(name))
            .unwrap();
        let seed = row.split('\t').nth(1).unwrap();
        let seed: Vec<u8> = (0..32)
            .map(|at| u8::from_str_radix(&seed[2 * at..2 * at + 2], 16).unwrap())
            .collect();
        KeyPair::from_seed(Seed::from_slice(&seed).unwrap())
    };
    Made {
        policy: Policy::parse(POLICY).unwrap(),
        submit: key("submit"),
        log: key("log"),
        // The policy's three, of whom two are enough, and one it does not name.
        witnesses: ["w1", "w2", "w3", "stranger1"].map(key).into(),
    }
});

fn sha256(parts: &[&[u8]]) -> Hash {
    Sha256::digest(parts.concat()).into()
}

fn hex(bytes: &[u8]) -> String {
    bytes.iter().map(|byte| format!("{byte:02x}")).collect()
}

fn base64(hash: &Hash) -> String {
    let bits: Vec<u8> = hash
        .iter()
        .flat_map(|byte| (0..8).rev().map(move |at| byte >> at & 1))
        .collect();
    let letter = |bits: &[u8]| {
        let value = (0..6).fold(0, |value, at| {
            value << 1 | usize::from(bits.get(at).copied().unwrap_or(0))
        });
        char::from(BASE64[value])
    };
    bits.chunks(6).map(letter).chain(['=']).collect()
}

/// RFC 9162's definitions of a tree's root and of the path to an entry (2.1.1, 2.1.3.1).
fn root(leaves: &[Hash]) -> Hash {
    if let [leaf] = leaves {
        return *leaf;
    }
    let (left, right) = leaves.split_at(leaves.len().next_power_of_two() / 2);
    sha256(&[&[1], &root(left), &root(right)])
}

fn path(index: usize, leaves: &[Hash]) -> Vec<Hash> {
    if leaves.len() < 2 {
        return Vec::new();
    }
    let (left, right) = leaves.split_at(leaves.len().next_power_of_two() / 2);
    let (mut below, beside) = match index.checked_sub(left.len()) {
        None => (path(index, left), root(right)),
        Some(index) => (path(index, right), root(left)),
    };
    below.push(beside);
    below
}

fn texts(data: &[u8]) {
    if let Ok(proof) = Proof::parse(data) {
        assert_eq!(proof.to_text().as_bytes(), data.to_ascii_lowercase());
    }
    if let Ok(list) = List::parse(data) {
        let again = list.to_text();
        assert_eq!(again.to_ascii_lowercase(), data.to_ascii_lowercase());
        assert_eq!(List::parse(&again), Ok(list));
    }
    let _ = Policy::parse(data);
}

fn made(data: &[u8]) {
    let [size, index, seen, damage, at, times @ ..] = data else {
        return;
    };
    let Some((times, _)) = times.split_first_chunk::<4>() else {
        return;
    };
    let (size, made) = (usize::from(*size) % 40 + 1, &*MADE);
    let index = usize::from(*index) % size;
    let submitter = sha256(&[&*made.submit.pk]);
    let checksum = sha256(&[&FILE]);
    let entry = made.submit.sk.sign(
        [b"sigsum.org/v1/tree-leaf\0".as_slice(), &checksum].concat(),
        None,
    );
    let mut leaves: Vec<Hash> = (0..size)
        .map(|at| sha256(&[&[0, 9], &at.to_be_bytes()]))
        .collect();
    leaves[index] = sha256(&[&[0], &checksum, &*entry, &submitter]);
    let (mut path, top) = (path(index, &leaves), root(&leaves));
    let log = sha256(&[&*made.log.pk]);
    let head = format!(
        "sigsum.org/v1/tree/{}\n{size}\n{}\n",
        hex(&log),
        base64(&top)
    );
    let signature = made.log.sk.sign(&head, None);
    let mut text = format!(
        "version=2\nlog={}\nleaf={} {}\n\nsize={size}\nroot_hash={}\nsignature={}\n",
        hex(&log),
        hex(&submitter),
        hex(&*entry),
        hex(&top),
        hex(&*signature)
    );
    // Bits 0 to 3: who saw it; bits 4 to 7: whose signature is of another time.
    let mut valid = Vec::new();
    for (place, witness) in made.witnesses.iter().enumerate() {
        if seen >> place & 1 == 0 {
            continue;
        }
        let time = 1_798_000_000 + u64::from(times[place]);
        let is_valid = seen >> (4 + place) & 1 == 0;
        let signed = if is_valid { time } else { time + 1 };
        let signature = witness
            .sk
            .sign(format!("cosignature/v1\ntime {signed}\n{head}"), None);
        text += &format!(
            "cosignature={} {time} {}\n",
            hex(&sha256(&[&*witness.pk])),
            hex(&*signature)
        );
        if is_valid && place < 3 {
            valid.push(time);
        }
    }
    valid.sort_unstable();
    // The entry's place and its path, whole or with one thing wrong.
    let (mut told, wrong) = (index, usize::from(*at));
    match damage % 6 {
        1 if !path.is_empty() => drop(path.remove(wrong % path.len())),
        2 => path.push(top),
        3 if path.len() > 1 => {
            let at = wrong % (path.len() - 1);
            path.swap(at, at + 1);
        }
        4 => told = wrong,
        5 if !path.is_empty() => {
            let at = wrong % path.len();
            path[at][0] ^= 1;
        }
        _ => {}
    }
    let whole = told == index && path == self::path(index, &leaves);
    if size > 1 {
        text += &format!("\nleaf_index={told}\n");
        path.iter()
            .for_each(|node| text += &format!("node_hash={}\n", hex(node)));
    }
    let keys = [SubmitKey::new(&made.submit.pk).unwrap()];
    let held = [Held {
        policy: made.policy.clone(),
        until: None,
    }];
    let found = verify(text.as_bytes(), &[FILE], &keys, &held);
    let is_read = size == 1 || !path.is_empty();
    match (is_read, valid.get(1)) {
        (false, _) => assert_eq!(found, Err(Error::Damaged)),
        (true, None) => assert_eq!(found, Err(Error::FewWitnesses)),
        (true, Some(_)) if size > 1 && !whole => assert_eq!(found, Err(Error::Broken)),
        (true, Some(time)) => {
            let seen = found.unwrap();
            assert_eq!((seen.time, seen.witnesses), (Some(*time), 2));
        }
    }
}

fuzz_target!(|data: &[u8]| {
    texts(data);
    made(data);
});
