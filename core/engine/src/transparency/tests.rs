//! The vectors of `testdata/transparency`, whose tables are written by hand, and what they cannot say.

use std::collections::HashMap;
use std::fs;
use std::path::PathBuf;

use super::lines::{hex, to_base64, to_hex};
use super::merkle::tests::{path, tree};
use super::*;

fn vectors() -> PathBuf {
    PathBuf::from(env!("CARGO_MANIFEST_DIR")).join("testdata/transparency")
}

fn read(path: &str) -> Vec<u8> {
    fs::read(vectors().join(path)).unwrap_or_else(|error| panic!("{path}: {error}"))
}

/// The rows of a table: its comments aside, the tab-separated fields of each line.
fn table(path: &str) -> Vec<Vec<String>> {
    String::from_utf8(read(path))
        .unwrap()
        .lines()
        .filter(|line| !line.starts_with('#'))
        .map(|line| line.split('\t').map(String::from).collect())
        .collect()
}

/// The public halves of the made-up log's keys, by name.
fn made_up_keys() -> HashMap<String, [u8; 32]> {
    table("../../../../scripts/testdata/public-record-test.tsv")
        .into_iter()
        .map(|row| (row[0].clone(), hex(row[2].as_bytes()).unwrap()))
        .collect()
}

fn policy(name: &str) -> Policy {
    Policy::parse(&read(&format!("policies/{name}.txt"))).unwrap()
}

fn held(names: &str) -> Vec<Held> {
    names
        .split(',')
        .map(|one| match one.split_once('@') {
            Some((name, until)) => (policy(name), until.parse().ok()),
            None => (policy(one), None),
        })
        .map(|(policy, until)| Held { policy, until })
        .collect()
}

fn file_hash(name: &str) -> Hash {
    hex(name.as_bytes()).unwrap_or_else(|| sha256(&[&read(&format!("files/{name}"))]))
}

fn submit_key(name: &str) -> SubmitKey {
    let raw = hex(name.as_bytes()).unwrap_or_else(|| made_up_keys()[name]);
    SubmitKey::new(&raw).unwrap()
}

fn verdict(result: Result<Seen, Error>) -> [String; 5] {
    let none = || "-".to_owned();
    match result {
        Ok(seen) => [
            "OK".to_owned(),
            seen.file.to_string(),
            seen.policy.to_string(),
            seen.time.map_or_else(none, |time| time.to_string()),
            seen.witnesses.to_string(),
        ],
        Err(error) => {
            let name = match error {
                Error::Damaged => "DAMAGED",
                Error::NewerForm => "NEWER_FORM",
                Error::UnknownKey => "UNKNOWN_KEY",
                Error::OtherFile => "OTHER_FILE",
                Error::UnknownLog => "UNKNOWN_RECORD",
                Error::Broken => "BROKEN",
                Error::FewWitnesses => "FEW_WITNESSES",
                Error::EndedPolicy => "ENDED_POLICY",
            };
            [name.to_owned(), none(), none(), none(), none()]
        }
    }
}

#[test]
fn every_proof_gives_the_verdict_written_for_it() {
    let rows = table("expected.tsv");
    assert!(rows.len() > 130, "only {} rows", rows.len());
    for row in rows {
        let text = read(&format!("proofs/{}.proof", row[0]));
        let keys: Vec<SubmitKey> = row[2].split(',').map(submit_key).collect();
        let files: Vec<Hash> = row[3].split(',').map(file_hash).collect();
        let found = verdict(verify(&text, &files, &keys, &held(&row[1])));
        assert_eq!(
            found[..],
            row[4..9],
            "{} under {}: {}",
            row[0],
            row[1],
            row[10]
        );
    }
}

#[test]
fn every_policy_is_read_or_refused_as_written_for_it() {
    let rows = table("policies.tsv");
    assert!(rows.len() > 40, "only {} rows", rows.len());
    for row in rows {
        let found = match Policy::parse(&read(&format!("policies/{}.txt", row[0]))) {
            Ok(_) => "READ",
            Err(PolicyError) => "REFUSED",
        };
        assert_eq!(found, row[1], "{}: {}", row[0], row[3]);
    }
}

/// What the grammar takes is written again as it was, its hex digits in lowercase.
#[test]
fn a_proof_that_is_read_is_written_again_as_it_was() {
    let mut read_well = 0;
    for file in fs::read_dir(vectors().join("proofs")).unwrap() {
        let text = fs::read(file.unwrap().path()).unwrap();
        if let Ok(proof) = Proof::parse(&text) {
            assert_eq!(proof.to_text().as_bytes(), text.to_ascii_lowercase());
            read_well += 1;
        }
    }
    assert!(read_well > 80, "only {read_well} were read");
}

/// The log's own example of an entry (`log.md`, "add-leaf"): the message is what the checksum is the hash of, as a file's
/// SHA-256 is here.
#[test]
fn the_logs_own_example_of_an_entry_is_signed_as_read_here() {
    let message: Hash =
        hex(b"50d858e0985ecc7f60418aaf0cc5ab587f42c2570a884095a9e8ccacd0f6545c").unwrap();
    let signature: [u8; 64] = hex(b"510567c6349bb92984b480c43dd6e818d46578e9f4d6a69d8bac7b209463cc965129ff4776d1dc882e9963087de0d2bc57568a76b7bfe4569fac80512e70bb09").unwrap();
    let key: [u8; 32] =
        hex(b"a9e92dedad449c12e59ef2a1fb272efd3e8a9d69e8c632d29f50dff603687925").unwrap();
    let entry = [
        b"sigsum.org/v1/tree-leaf\0".as_slice(),
        &sha256(&[&message]),
    ]
    .concat();
    assert_eq!(entry.len(), 56);
    assert!(signed(&usable_key(&key).unwrap(), &entry, &signature));
}

#[test]
fn a_proof_with_no_file_no_key_or_no_policy_to_ask_about_shows_nothing() {
    let text = read("proofs/tree-5-2.proof");
    let (files, keys, policies) = (
        [file_hash("this.bin")],
        [submit_key("submit")],
        held("test"),
    );
    assert!(verify(&text, &files, &keys, &policies).is_ok());
    assert_eq!(verify(&text, &[], &keys, &policies), Err(Error::OtherFile));
    assert_eq!(
        verify(&text, &files, &[], &policies),
        Err(Error::UnknownKey)
    );
    assert_eq!(verify(&text, &files, &keys, &[]), Err(Error::UnknownLog));
}

/// Any one bit of a proof changed: nothing passes but a hex digit's other case.
#[test]
fn no_changed_bit_passes() {
    let text = read("proofs/tree-5-2.proof");
    let (files, keys, policies) = (
        [file_hash("this.bin")],
        [submit_key("submit")],
        held("test"),
    );
    for at in 0..text.len() * 8 {
        let mut changed = text.clone();
        changed[at / 8] ^= 1 << (at % 8);
        let same = changed.to_ascii_lowercase() == text && changed[at / 8].is_ascii_alphabetic();
        let other_case = same && !text[..at / 8].ends_with(b"\n") && is_in_hex(&text, at / 8);
        let passes = verify(&changed, &files, &keys, &policies).is_ok();
        assert_eq!(passes, other_case, "bit {} of byte {}", at % 8, at / 8);
    }
    for end in 0..text.len() {
        // A cut between two hashes of the path leaves a proof that can be read.
        let cut = verify(&text[..end], &files, &keys, &policies);
        let is_read = text[..end].ends_with(b"\n")
            && text[..end].windows(10).any(|part| part == b"node_hash=");
        assert_eq!(
            cut,
            Err(if is_read {
                Error::Broken
            } else {
                Error::Damaged
            })
        );
    }
}

/// Whether the byte at `at` is of a line's value, not of its name.
fn is_in_hex(text: &[u8], at: usize) -> bool {
    let line = text[..at].rsplit(|&byte| byte == b'\n').next().unwrap();
    line.contains(&b'=')
}

#[test]
fn keys_that_anyone_can_sign_for_are_no_submit_keys() {
    let mut small = [0; 32];
    assert_eq!(SubmitKey::new(&small), None);
    small[0] = 1;
    assert_eq!(SubmitKey::new(&small), None);
    assert!(SubmitKey::new(&made_up_keys()["submit"]).is_some());
}

/// The fuzz target asks the same of trees from its input: the path that RFC 9162 defines is the one that is read.
#[test]
fn a_tree_and_its_path_agree() {
    let leaves: Vec<Hash> = (0..9_u8).map(|at| sha256(&[&[at]])).collect();
    assert_eq!(path(8, &leaves), [tree(&leaves[..8])]);
    assert_eq!(path(0, &leaves).len(), 4);
}

#[test]
fn base64_and_hex_are_written_as_the_log_writes_them() {
    assert_eq!(
        to_base64(&[0; 32]),
        "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
    );
    let mut hash = [0xFF; 32];
    hash[31] = 0xFE;
    assert_eq!(
        to_base64(&hash),
        "//////////////////////////////////////////4="
    );
    // The SHA-256 of nothing, as `openssl dgst -sha256 -binary | base64` writes it.
    assert_eq!(
        to_base64(&sha256(&[])),
        "47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU="
    );
    assert_eq!(to_hex(&[0x0A, 0xF5]), "0af5");
}

// The list.

/// A list of the files given, each with its proof.
fn list_of(files: &[(&str, &str, &str)]) -> Vec<u8> {
    let mut text = b"datapavan-proofs 1\n".to_vec();
    for (name, file, proof) in files {
        let proof = read(&format!("proofs/{proof}.proof"));
        let hash = to_hex(&file_hash(file));
        text.extend_from_slice(format!("file {name} {hash} test {}\n", proof.len()).as_bytes());
        text.extend_from_slice(&proof);
    }
    text.extend_from_slice(b"end\n");
    text
}

const FILES: [(&str, &str, &str); 3] = [
    ("datapavan-advanced-0.3.0.apk", "other.bin", "for-other"),
    ("datapavan-basic-0.3.0.apk", "this.bin", "tree-5-2"),
    ("datapavan-data-4.pack", "pack.bin", "for-pack"),
];

#[test]
fn a_list_gives_each_file_its_proof() {
    let text = list_of(&FILES);
    let list = List::parse(&text).unwrap();
    assert_eq!(list.to_text(), text);
    assert_eq!(list.records().len(), 3);
    for (name, file, _) in FILES {
        assert_eq!(list.find(name).unwrap().hash, file_hash(file));
    }
    assert_eq!(list.find("datapavan-basic-0.3.1.apk"), None);
}

/// A question about files by their vectors' names, under the names given, with the policies `table` names.
fn ask(text: &[u8], asked: &[(&str, &str)], table: &[(&str, &str, &str)]) -> Vec<i64> {
    let files: Vec<u8> = asked.iter().flat_map(|(_, file)| file_hash(file)).collect();
    let names: Vec<&str> = asked.iter().map(|(name, _)| *name).collect();
    let texts: Vec<Vec<u8>> = table
        .iter()
        .map(|(_, file, _)| read(&format!("policies/{file}.txt")))
        .collect();
    let row = |((name, _, until), text): (&(&str, &str, &str), &Vec<u8>)| {
        format!("{name} {} {until}", text.len())
    };
    let rows: Vec<String> = table.iter().zip(&texts).map(row).collect();
    let keys = [
        made_up_keys()["other-submit"],
        [0; 32],
        made_up_keys()["submit"],
    ]
    .concat();
    let question = Question {
        files: &files,
        names: &names.join("\n"),
        keys: &keys,
        policies: &texts.concat(),
        table: &rows.join("\n"),
    };
    answer(text, &question)
}

const TEST: [(&str, &str, &str); 1] = [("test", "test", "-")];

#[test]
fn an_answer_about_a_proof_gives_each_place_as_it_was_asked() {
    let text = read("proofs/tree-5-2.proof");
    let asked = [("a", "other.bin"), ("b", "this.bin")];
    let seen = [0, 1, 0, 2, 0, 1_798_000_100, 2];
    // The second key is none, and is left out: the third keeps its place. So does a policy after one that is refused.
    assert_eq!(ask(&text, &asked, &TEST), seen);
    let policies = [("none", "quorum-none", "-"), ("test", "test", "1798000100")];
    assert_eq!(
        ask(&text, &asked, &policies),
        [0, 1, 0, 2, 1, 1_798_000_100, 2]
    );
    assert_eq!(
        ask(&text, &asked, &[("test", "test", "1798000099")]),
        [0, -1, 8, -1, -1, -1, -1]
    );
    assert_eq!(ask(&text, &asked[..1], &TEST), [0, -1, 4, -1, -1, -1, -1]);
    assert_eq!(ask(b"x", &asked, &TEST), [0, -1, 1, -1, -1, -1, -1]);
    assert_eq!(
        ask(&read("proofs/seen-no-date.proof"), &asked, &TEST),
        [0, 1, 0, 2, 0, -1, 2]
    );
}

#[test]
fn an_answer_about_a_list_says_where_each_file_stands() {
    let text = list_of(&FILES);
    let releases = [0, 3, 0, 0, 3, 0, 0, 3, 0, 0, 3, 0];
    let seen = [0, 2, 0, 1_798_000_100, 2];
    let none = |state| [state, -1, -1, -1, -1];
    let whole = |states: &[[i64; 5]]| [&[1, 0], &states.concat()[..], &releases].concat();
    let (basic, pack) = ("datapavan-basic-0.3.0.apk", "datapavan-data-4.pack");
    // The bytes on the list, under their name or another; another file under a name that is on it; neither.
    let asked = [(basic, "this.bin"), ("x", "pack.bin"), (pack, "pack.bin")];
    assert_eq!(ask(&text, &asked, &TEST), whole(&[seen; 3]));
    let unknown = "0000000000000000000000000000000000000000000000000000000000000001";
    let asked = [(basic, unknown), ("datapavan-basic-0.3.1.apk", unknown)];
    assert_eq!(ask(&text, &asked, &TEST), whole(&[none(101), none(100)]));
    // The policy that a record names, and no other, though another would pass.
    assert_eq!(
        ask(&text, &asked[..1], &[("another", "test", "-")]),
        whole(&[none(5)])
    );
    let two = [("another", "nested", "-"), ("test", "test", "-")];
    assert_eq!(
        ask(&text, &[(basic, "this.bin")], &two),
        whole(&[[0, 2, 1, 1_798_000_100, 2]])
    );
    // A record whose proof is for other bytes than its own hash says nothing, of the bytes or of the name.
    let wrong = list_of(&[(basic, "other.bin", "tree-5-2")]);
    let said = ask(&wrong, &[(basic, "other.bin"), (basic, unknown)], &TEST);
    assert_eq!(
        said,
        [&[1, 0], &none(4)[..], &none(4), &releases[..6], &[-1; 6]].concat()
    );
    assert_eq!(ask(b"datapavan-proofs 1\n", &[], &TEST), [1, 1]);
    assert_eq!(ask(b"datapavan-proofs 2\n", &[], &TEST), [1, 2]);
    assert_eq!(
        ask(b"datapavan-proofs 1\nend\n", &[], &TEST),
        [&[1, 0], &[-1; 12][..]].concat()
    );
}

#[test]
fn a_question_that_is_none_gets_no_answer() {
    let text = read("proofs/tree-5-2.proof");
    let policy = read("policies/test.txt");
    let (hash, key) = (file_hash("this.bin"), made_up_keys()["submit"]);
    let table = format!("test {} -", policy.len());
    let whole = Question {
        files: &hash,
        names: "a",
        keys: &key,
        policies: &policy,
        table: &table,
    };
    assert_eq!(answer(&text, &whole).len(), 7);
    let shorter = format!("test {} -", policy.len() - 1);
    let many = "a\n".repeat(17);
    for (what, question) in [
        (
            "half a hash",
            Question {
                files: &hash[..31],
                ..whole
            },
        ),
        ("a name too few", Question { names: "", ..whole }),
        (
            "half a key",
            Question {
                keys: &key[..16],
                ..whole
            },
        ),
        (
            "a policy longer than its row",
            Question {
                table: &shorter,
                ..whole
            },
        ),
        (
            "a policy shorter than its row",
            Question {
                policies: &policy[1..],
                ..whole
            },
        ),
        (
            "a row with no end",
            Question {
                table: "test 5",
                ..whole
            },
        ),
        (
            "an end that is no number",
            Question {
                table: &table.replace('-', "soon"),
                ..whole
            },
        ),
        (
            "too many files",
            Question {
                files: &hash.repeat(17),
                names: &many,
                ..whole
            },
        ),
        (
            "too many keys",
            Question {
                keys: &key.repeat(17),
                ..whole
            },
        ),
    ] {
        assert_eq!(answer(&text, &question), [], "{what}");
    }
}

#[test]
fn a_list_is_read_strictly() {
    let whole = String::from_utf8(list_of(&FILES)).unwrap();
    let is_read = |text: &str| List::parse(text.as_bytes()).is_ok();
    assert!(is_read(&whole));
    assert!(is_read("datapavan-proofs 1\nend\n"));
    let twice = [
        FILES[1],
        ("datapavan-basic-0.3.0.apk", "other.bin", "for-other"),
    ];
    let backwards = [FILES[1], FILES[0]];
    let one_hash = [
        FILES[1],
        ("datapavan-basic-0.3.1.apk", "this.bin", "tree-5-2"),
    ];
    for (what, text) in [
        ("a name twice", list_of(&twice)),
        ("names in another order", list_of(&backwards)),
        ("one hash under two names", list_of(&one_hash)),
        ("no end", whole.replace("\nend\n", "\n").into_bytes()),
        ("an unfinished end", whole.replace("\nend\n", "\nend").into_bytes()),
        ("more after the end", (whole.clone() + "end\n").into_bytes()),
        ("CRLF", whole.replace('\n', "\r\n").into_bytes()),
        ("a short proof", whole.replace("version=2\nlog=", "version=2\nlog").into_bytes()),
        ("a name with a slash", whole.replace("datapavan-data", "datapavan/data").into_bytes()),
        ("a hidden name", whole.replace("datapavan-advanced", ".datapavan-advanced").into_bytes()),
        ("a field more", whole.replace(" test ", " test 1 ").into_bytes()),
        ("no proof", b"datapavan-proofs 1\nfile a 0000000000000000000000000000000000000000000000000000000000000000 test 0\nend\n".to_vec()),
        ("another file", b"datapavan-data-pack 1\nend\n".to_vec()),
        ("a version of zero", b"datapavan-proofs 0\nend\n".to_vec()),
        ("nothing", Vec::new()),
    ] {
        assert_eq!(List::parse(&text), Err(ListError::Damaged), "{what}");
    }
    assert_eq!(
        List::parse(b"datapavan-proofs 2\nend\n"),
        Err(ListError::NewerForm)
    );
}

#[test]
fn a_list_and_its_proofs_have_limits() {
    let record = |at: usize, bytes: usize| {
        let proof = "x".repeat(bytes);
        format!("file f{at:05} {at:064x} test {bytes}\n{proof}")
    };
    let list = |records: String| format!("datapavan-proofs 1\n{records}end\n").into_bytes();
    let many = |count: usize| list((0..count).map(|at| record(at, 1)).collect());
    assert!(List::parse(&many(MAX_RECORDS)).is_ok());
    assert!(List::parse(&many(MAX_RECORDS + 1)).is_err());
    assert!(List::parse(&list(record(1, MAX_PROOF_BYTES))).is_ok());
    assert!(List::parse(&list(record(1, MAX_PROOF_BYTES + 1))).is_err());
    let full = list(
        (0..256)
            .map(|at| record(at, MAX_PROOF_BYTES - 200))
            .collect(),
    );
    assert!(full.len() < MAX_LIST_BYTES && List::parse(&full).is_ok());
    let over = list((0..257).map(|at| record(at, MAX_PROOF_BYTES)).collect());
    assert!(over.len() > MAX_LIST_BYTES && List::parse(&over).is_err());
}

#[test]
fn the_releases_of_an_edition_are_ordered_by_their_numbers() {
    let names = [
        "advanced-0.3.0.apk",
        "basic-0.10.0.apk",
        "basic-0.3.0.apk",
        "basic-0.9.12.apk",
        "basic-next.apk",
        "basic-1.0.apk",
    ];
    let mut names: Vec<String> = names
        .iter()
        .map(|name| format!("datapavan-{name}"))
        .collect();
    names.sort_unstable();
    let record = |(at, name)| format!("file {name} {at:064x} test 1\nx");
    let records: String = names.iter().enumerate().map(record).collect();
    let text = format!("datapavan-proofs 1\n{records}end\n");
    let list = List::parse(text.as_bytes()).unwrap();
    let basic = list.releases("datapavan-basic-");
    assert_eq!(basic, Some((Version([0, 3, 0]), Version([0, 10, 0]))));
    assert_eq!(list.releases("datapavan-play-"), None);
}

#[test]
fn a_version_is_three_numbers() {
    assert_eq!(Version::parse("0.3.0"), Some(Version([0, 3, 0])));
    assert_eq!(
        Version::parse("1.20.2147483647"),
        Some(Version([1, 20, 2_147_483_647]))
    );
    for text in [
        "",
        "1",
        "1.2",
        "1.2.3.4",
        "1.2.",
        "1.02.3",
        "1.2.3-beta",
        "1.2.2147483648",
        "+1.2.3",
        " 1.2.3",
        "1.2.3\n",
    ] {
        assert_eq!(Version::parse(text), None, "{text:?}");
    }
}
