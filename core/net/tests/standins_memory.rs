//! Experiment 11 (a) of option B's prototype (ADR 0058, point 9; lab/android10-dns/b-run.sh): the memory the
//! stand-in map takes per name, at 1,024, 2,048, 4,096 and 16,384 names (the cap of the chain's) of realistic lengths, as
//! the process's own private dirty memory grows (`/proc/self/smaps_rollup`). Each count runs in a process of its own,
//! this test's binary started again, so that memory a count before freed is not reused by the next. The crate forbids
//! unsafe code, so no counting allocator: the measure has a page's grain, 4 KB, under 4 bytes a name at 1,024 names.
//! Ignored by default:
//!
//! `cargo test -p datapavan-net --features standins-b --test standins_memory -- --ignored --nocapture`
//!
//! It prints one line per count, `standins-memory names N bytes-per-name B total-kb K mean-name-length L`; b-run.sh 11
//! reads them.

use datapavan_net::standins::StandIns;
use std::process::Command;

type Outcome = Result<(), Box<dyn std::error::Error>>;

/// The environment variable that makes a started copy fill a map of that many names and print its growth.
const CHILD: &str = "DATAPAVAN_STANDINS_MEMORY_NAMES";
const COUNTS: [usize; 4] = [1_024, 2_048, 4_096, datapavan_net::standins::CAPACITY];

/// The process's private dirty memory now, in KB.
fn private_dirty_kb() -> Result<u64, Box<dyn std::error::Error>> {
    let rollup = std::fs::read_to_string("/proc/self/smaps_rollup")?;
    let line = rollup
        .lines()
        .find(|line| line.starts_with("Private_Dirty:"))
        .ok_or("no Private_Dirty in smaps_rollup")?;
    Ok(line.split_whitespace().nth(1).ok_or("no value")?.parse()?)
}

/// The `i`th of a set of names shaped like those phones look up: a host label of 1 to 20 characters with a number, a
/// site of 4 to 14, and a suffix of one or two labels (about 27 characters on average).
fn name(i: usize) -> String {
    const SUFFIXES: [&str; 8] = [
        "com",
        "net",
        "org",
        "io",
        "co.uk",
        "cloudfront.net",
        "akamaiedge.net",
        "googlevideo.com",
    ];
    // A linear congruential sequence: the same names on every run.
    let mut x = (i as u64)
        .wrapping_mul(6_364_136_223_846_793_005)
        .wrapping_add(1_442_695_040_888_963_407);
    let mut next = |n: u64| {
        x = x
            .wrapping_mul(6_364_136_223_846_793_005)
            .wrapping_add(1_442_695_040_888_963_407);
        (x >> 33) % n
    };
    let label: String = (0..=next(20))
        .map(|k| char::from(b'a' + u8::try_from((k * 7 + i as u64) % 26).unwrap_or(0)))
        .collect();
    let site: String = (0..next(11) + 4)
        .map(|k| char::from(b'a' + u8::try_from((k * 3 + i as u64 / 7) % 26).unwrap_or(0)))
        .collect();
    let suffix = SUFFIXES[usize::try_from(next(8)).unwrap_or(0)];
    format!("{label}-{i}.{site}.{suffix}")
}

/// In a started copy: fills a map with `count` names and prints how much the process grew.
fn measure(count: usize) -> Outcome {
    let names: Vec<String> = (0..count).map(name).collect();
    let length: usize = names.iter().map(String::len).sum();
    let mut map = StandIns::default();
    let before = private_dirty_kb()?;
    for name in &names {
        map.address(name);
    }
    let after = private_dirty_kb()?;
    assert_eq!(map.len(), count);
    let grown = after.saturating_sub(before);
    let count = u64::try_from(count)?;
    println!(
        "standins-memory names {count} bytes-per-name {} total-kb {grown} mean-name-length {}",
        grown * 1024 / count,
        u64::try_from(length)? / count
    );
    drop(map);
    Ok(())
}

#[test]
#[ignore = "experiment 11 (a) of option B's prototype: run by lab/android10-dns/b-run.sh 11"]
fn the_maps_memory_per_name() -> Outcome {
    if let Ok(count) = std::env::var(CHILD) {
        return measure(count.parse()?);
    }
    let me = std::env::current_exe()?;
    for count in COUNTS {
        let out = Command::new(&me)
            .args([
                "--exact",
                "the_maps_memory_per_name",
                "--ignored",
                "--nocapture",
                "--test-threads",
                "1",
            ])
            .env(CHILD, count.to_string())
            .output()?;
        let said = String::from_utf8(out.stdout)?;
        // The test harness prints its "test ... " before the line, on the same line.
        let line = said
            .lines()
            .find_map(|line| line.find("standins-memory ").map(|at| &line[at..]))
            .ok_or_else(|| format!("the count of {count} names printed nothing: {said}"))?;
        assert!(
            out.status.success(),
            "the count of {count} names failed: {said}"
        );
        println!("{line}");
    }
    Ok(())
}
