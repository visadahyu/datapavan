//! Ties lab/shapes/counters.py to the engine's accounting (F2): the counts of lab/shapes/testdata/engine-seconds.tsv go
//! through `FlowBytes`, the one place every flow's bytes pass, and the seconds the engine's marks hold are the file's.
//! `lab/shapes/test.sh engine` adds this module to a copy of the engine, never to the engine itself.

use super::activity::Mark;
use super::activity::tests::{T, open, telling_at};
use super::logbook::FlowBytes;
use super::{Shared, lock};
use std::collections::BTreeMap;
use std::sync::Arc;

const VECTORS: &str = include_str!(concat!(env!("CARGO_MANIFEST_DIR"), "/testdata/engine-seconds.tsv"));

type Seconds = BTreeMap<u64, [u64; 4]>;

fn add(into: &mut Seconds, marks: &std::collections::VecDeque<Mark>, last: [u64; 4]) {
    for (i, mark) in marks.iter().enumerate() {
        let next = marks.get(i + 1).map_or(last, |m| m.counts);
        let sum = into.entry(mark.second() - T / 1000).or_default();
        for k in 0..4 {
            sum[k] += next[k] - mark.counts[k];
        }
    }
}

/// The seconds held now: those of the segments cut and of the open flows.
fn held(shared: &Shared, flows: &BTreeMap<u64, Arc<FlowBytes>>) -> Seconds {
    let mut out = Seconds::new();
    for piece in &lock(&shared.activity).held {
        add(&mut out, &piece.marks, piece.last);
    }
    for bytes in flows.values() {
        add(&mut out, &lock(&bytes.marks), bytes.now());
    }
    out
}

fn total(seconds: &Seconds) -> u64 {
    seconds.values().flatten().sum()
}

#[test]
fn the_labs_seconds_are_the_engines() {
    let mut cases = 0;
    for case in VECTORS.split("\ncase\t").skip(1) {
        let (name, body) = case.split_once('\n').unwrap_or((case, ""));
        let (shared, clock, _platform) = telling_at(T);
        let mut flows = BTreeMap::new();
        let mut runs: Vec<Seconds> = vec![];
        let mut now = Seconds::new();
        let mut expected: Vec<Seconds> = vec![];
        for line in body.lines().filter(|l| !l.is_empty() && !l.starts_with('#')) {
            let f: Vec<&str> = line.split('\t').collect();
            let n = |i: usize| f[i].parse::<u64>().unwrap_or_else(|_| unreachable!("{line}"));
            let size = |i: usize| usize::try_from(n(i)).unwrap_or(0);
            if f[0] == "second" {
                let run = usize::try_from(n(1)).unwrap_or(0);
                expected.resize_with(expected.len().max(run + 1), Seconds::new);
                expected[run].insert(n(2), [n(3), n(4), n(5), n(6)]);
                continue;
            }
            assert_eq!(f[0], "count", "{line}");
            clock.set(T + n(1));
            let bytes = Arc::clone(flows.entry(n(2)).or_insert_with(|| open(&shared, n(2))));
            if f[3] == "up" {
                bytes.up(&shared, size(4), size(5));
            } else {
                bytes.down(&shared, size(4), size(5));
            }
            // A count only ever adds to what is held, unless the engine placed all it held first: a clock set back.
            let after = held(&shared, &flows);
            if total(&after) != total(&now) + n(4) + n(5) {
                runs.push(std::mem::take(&mut now));
            }
            now = after;
        }
        runs.push(now);
        assert_eq!(runs, expected, "{name}");
        cases += 1;
    }
    assert_eq!(cases, 11);
}
