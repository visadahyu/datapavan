//! Reads one Sigsum proof as the app does and prints its verdict, for `scripts/proof-verdicts.py --random`, which holds
//! it to three other readings: `proof PROOF SHA256 KEY POLICY`, the hash of the file and the submit key in hex.

use std::process::ExitCode;

use datapavan_engine::transparency::{Error, Held, Policy, SubmitKey, verify};

fn hex(digits: &str) -> Option<[u8; 32]> {
    let mut bytes = [0; 32];
    if digits.len() != 64 || !digits.is_ascii() {
        return None;
    }
    for (at, byte) in bytes.iter_mut().enumerate() {
        *byte = u8::from_str_radix(digits.get(2 * at..2 * at + 2)?, 16).ok()?;
    }
    Some(bytes)
}

fn main() -> ExitCode {
    let arguments: Vec<String> = std::env::args().skip(1).collect();
    let [proof, file, key, policy] = &arguments[..] else {
        eprintln!("usage: proof PROOF SHA256 KEY POLICY");
        return ExitCode::from(2);
    };
    let key = hex(key).and_then(|key| SubmitKey::new(&key));
    let policy = std::fs::read(policy)
        .ok()
        .and_then(|text| Policy::parse(&text).ok());
    let (Ok(proof), Some(file), Some(key), Some(policy)) =
        (std::fs::read(proof), hex(file), key, policy)
    else {
        eprintln!("proof: a file that cannot be read, or a hash, a key or a policy that is none");
        return ExitCode::from(2);
    };
    match verify(
        &proof,
        &[file],
        &[key],
        &[Held {
            policy,
            until: None,
        }],
    ) {
        Ok(seen) => {
            let time = seen
                .time
                .map_or_else(|| "-".to_owned(), |time| time.to_string());
            println!("OK {} {} {time} {}", seen.file, seen.policy, seen.witnesses);
        }
        Err(error) => println!(
            "{}",
            match error {
                Error::Damaged => "DAMAGED",
                Error::NewerForm => "NEWER_FORM",
                Error::UnknownKey => "UNKNOWN_KEY",
                Error::OtherFile => "OTHER_FILE",
                Error::UnknownLog => "UNKNOWN_RECORD",
                Error::Broken => "BROKEN",
                Error::FewWitnesses => "FEW_WITNESSES",
                Error::EndedPolicy => "ENDED_POLICY",
            }
        ),
    }
    ExitCode::SUCCESS
}
