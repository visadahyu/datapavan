//! Datapavan Advanced's packet engine (ADR 0012, docs/VPN.md): it reads every app's IP packets from the
//! tunnel, asks Android which app each flow belongs to, and passes the traffic on to its real
//! destination over sockets that stay outside the tunnel. Android's own TCP stack terminates the
//! apps' connections, reached by rewriting addresses; UDP is relayed in userspace.
//!
//! Like the rest of the engine, it holds no `unsafe` code (ADR 0006). The JNI bridge in
//! `datapavan-network-jni` hands it the tunnel's descriptor and answers its questions to Android.

pub mod answers;
pub mod blocking;
pub mod catalogue;
pub mod connect;
pub mod dns;
pub mod dnscache;
pub mod engine;
pub mod forward;
pub mod fragments;
pub mod hpke;
pub mod hygiene;
pub mod identifiers;
pub mod ladder;
pub mod local;
pub mod log;
pub mod messengers;
pub mod names;
pub mod nat;
pub mod odoh;
pub mod organisations;
pub mod own_filter;
pub mod owners;
pub mod packet;
pub mod proxies;
pub mod quic;
pub mod resolvers;
pub mod snapshot;
pub mod socks5;
pub mod standins;
pub mod states;
pub mod targetkeys;
pub mod tls;
pub mod trackers;
pub mod tun;
pub mod wireguard;

pub use engine::resolver::{Carry, Choice, DnsConfig, Exchange, Exchanges, Pause, Reply, Through};
pub use engine::{
    ASK_BOUND, Addresses, AppRoute, Beneath, BeneathState, BlockSetting, BlockedBy, Chain,
    ChainSetting, Config, CutApp, CutSetting, DnsUse, Ech, Engine, Flow, Handover, Limits, NamedBy,
    Network, Outcome, Platform, Proxied, ProxySetting, Resolution, Tally, TunnelSetting,
    TunnelState, Via,
};
pub use owners::NetworkKind;

mod table_limit;

/// A table compiled into the engine, deflated by `build.rs`: its text, inflated where the engine parses it (the cold
/// paths' fourth pass, ADR 0053). `build.rs` refused any table that is not UTF-8 or not below `TABLE_LIMIT`
/// (`table_limit.rs`), and inflated each blob through this same call, so a blob that does not inflate here is a damaged
/// library, not the one built. Then the engine stops, as ADR 0006 has it for an unknown state (a release build aborts
/// on a panic, `core/Cargo.toml`): an empty table would run on in silence, and wrongly, no owners turning blocking by
/// address off, no Telegram ranges taking Telegram's own servers for a proxy, no resolvers leaving an app's own DNS
/// unnamed.
#[inline(never)]
#[must_use]
pub(crate) fn bundled(deflated: &[u8]) -> String {
    match miniz_oxide::inflate::decompress_to_vec_with_limit(deflated, table_limit::TABLE_LIMIT)
        .map(String::from_utf8)
    {
        Ok(Ok(text)) => text,
        // ADR 0006: a crash, not a run in an unknown state.
        _ => unreachable!("a table compiled into the engine did not inflate"),
    }
}

/// A new map's hasher keys: `std`'s `RandomState::new`, out of line. Inlined, it took about 100 bytes of the native
/// library at each map made, 39 times in the engine's start alone (the cold paths' size pass, ADR 0053). Each map
/// still gets keys of its own, made in the same order as before. A query ID to an endpoint's resolver takes its
/// randomness from such keys too (`engine::tunnels`).
#[inline(never)]
#[must_use]
pub(crate) fn keys() -> std::hash::RandomState {
    std::hash::RandomState::new()
}

/// An empty map with keys of its own: `HashMap::new()`, its keys made out of line (`keys`). Public for the JNI bridge
/// (`network-jni`), whose maps take this maker too, not a second copy of it (the cold paths' second pass, ADR 0053).
#[must_use]
pub fn map<K, V>() -> std::collections::HashMap<K, V> {
    std::collections::HashMap::with_hasher(keys())
}

/// An empty set with keys of its own: `HashSet::new()`, its keys made out of line (`keys`), as [`map`]'s.
#[must_use]
pub fn set<T>() -> std::collections::HashSet<T> {
    std::collections::HashSet::with_hasher(keys())
}

/// Sorts `items` by `cmp`, stably, through the one copy of `std`'s stable sort that every caller shares
/// (`sort_indices`): the indices `0..len` are sorted, comparing the items they name, and the items are then moved into
/// that order, each cycle of the permutation walked once. The result is `items.sort_by(cmp)`'s, and for a type whose
/// equal values cannot be told apart (integers, addresses) `sort_unstable`'s too. Each caller keeps only this small
/// generic part, where `std`'s sort was built again for every element type, 3 to 6 KB each (the cold paths' third
/// pass, ADR 0053). For cold paths only: it allocates `len` words, and each comparison is an indirect call.
pub(crate) fn sort_by<T>(items: &mut [T], mut cmp: impl FnMut(&T, &T) -> std::cmp::Ordering) {
    if items.len() < 2 {
        return;
    }
    let mut order: Vec<usize> = (0..items.len()).collect();
    {
        let items = &*items;
        sort_indices(&mut order, &mut By(items, &mut cmp));
    }
    // The item at `order[i]` goes to `i`: each cycle walked from its first index, each index marked done.
    for start in 0..order.len() {
        let mut at = start;
        loop {
            let from = std::mem::replace(&mut order[at], usize::MAX);
            if from == start || from == usize::MAX {
                break;
            }
            items.swap(at, from);
            at = from;
        }
    }
}

/// [`sort_by`] in the items' own order.
pub(crate) fn sort<T: Ord>(items: &mut [T]) {
    sort_by(items, T::cmp);
}

/// How two items stand to each other, by where they are. A trait of its own: the table of a `dyn FnMut` holds the body of its
/// closure a second time, for a call that would take it by value.
trait Compare {
    fn compare(&mut self, a: usize, b: usize) -> std::cmp::Ordering;
}

/// The items of [`sort_by`] and its `cmp`.
struct By<'a, T, F>(&'a [T], &'a mut F);

impl<T, F: FnMut(&T, &T) -> std::cmp::Ordering> Compare for By<'_, T, F> {
    fn compare(&mut self, a: usize, b: usize) -> std::cmp::Ordering {
        (self.1)(&self.0[a], &self.0[b])
    }
}

/// `std`'s stable sort, built once, for [`sort_by`]'s indices.
#[inline(never)]
fn sort_indices(order: &mut [usize], by: &mut dyn Compare) {
    order.sort_by(|&a, &b| by.compare(a, b));
}

/// The value that stands at `n` once `values` are in order, the largest where there are no more than `n`; `None` of none. As
/// `select_nth_unstable` has it, whose code is 2.7 KB: here the values are counted in 256 steps between the least and the largest,
/// and those of the step that holds the place again, until a step is one value. So values within 256 of each other are read three
/// times and any others at most ten, whatever their order, and nothing is moved.
#[inline(never)]
pub(crate) fn nth(values: &[u64], n: usize) -> Option<u64> {
    let (mut low, mut high) = (*values.iter().min()?, *values.iter().max()?);
    let mut before = n.min(values.len() - 1);
    while low < high {
        let step = (high - low).checked_ilog2().unwrap_or(0).saturating_sub(7);
        let mut held = [0usize; 256];
        for value in values.iter().filter(|value| (low..=high).contains(value)) {
            held[usize::from(((value - low) >> step).to_le_bytes()[0])] += 1;
        }
        for held in held {
            if before < held {
                break;
            }
            before -= held;
            low += 1 << step;
        }
        high = high.min(low.saturating_add((1 << step) - 1));
    }
    Some(low)
}

/// `str::parse` of an unsigned integer, out of line: one copy of the integer parser for each of the four types, called
/// where each place a number is read inlined its own (the cold paths' fourth pass, ADR 0053). For cold paths: a
/// setting, a table's row, a configuration's line, a proxied flow's first request. A place read per packet, per DNS
/// query or per answer keeps `parse` (`engine::resolver`'s `is_local`), but for `answers::reverse_v4`, a chained app's
/// IPv4 reverse question, whose call costs a few nanoseconds (the fourth pass's review, m1). Public for the JNI bridge.
pub trait Number {
    /// `self.parse::<T>()`: the same value or error, called rather than inlined.
    ///
    /// # Errors
    /// `T`'s `FromStr` error, as `parse` gives it.
    fn number<T: Unsigned>(&self) -> Result<T, T::Err>;
}

impl Number for str {
    #[inline(never)]
    fn number<T: Unsigned>(&self) -> Result<T, T::Err> {
        self.parse()
    }
}

/// The types [`Number::number`] reads, `u8`, `u16`, `u32` and `u64`: one copy of the parser each, so another type
/// would add one more (`usize`, which the engine's start reads once from `/proc/self/limits`, keeps `parse`).
pub trait Unsigned: std::str::FromStr {}

impl Unsigned for u8 {}
impl Unsigned for u16 {}
impl Unsigned for u32 {}
impl Unsigned for u64 {}

#[cfg(test)]
mod tests {
    /// The shared sort gives `std`'s answers: `slice::sort_by`'s, ties in their first order, on lists of every
    /// length to 300 with 1 to 4 and 1 to 1,000 distinct keys, and `sort_unstable`'s on the keys alone; and on lists
    /// already in order, in reverse, and of one key.
    #[test]
    fn the_shared_sort_gives_std_s_order() {
        let mut x: u64 = 0x9E37_79B9_7F4A_7C15;
        let mut next = move || {
            x ^= x << 13;
            x ^= x >> 7;
            x ^= x << 17;
            x
        };
        for len in 0..=300usize {
            for round in 0..40 {
                let keys = 1 + next() % if round % 2 == 0 { 4 } else { 1_000 };
                let list: Vec<(u64, usize)> = (0..len).map(|i| (next() % keys, i)).collect();
                let mut want = list.clone();
                want.sort_by_key(|p| p.0);
                let mut got = list.clone();
                super::sort_by(&mut got, |a, b| a.0.cmp(&b.0));
                assert_eq!(got, want, "length {len}, {keys} keys");
                let mut want: Vec<u64> = list.iter().map(|p| p.0).collect();
                let mut got = want.clone();
                want.sort_unstable();
                super::sort(&mut got);
                assert_eq!(got, want, "length {len}, {keys} keys");
            }
        }
        for len in [0, 1, 2, 3, 1_000] {
            let ordered: Vec<usize> = (0..len).collect();
            let mut got = ordered.clone();
            super::sort(&mut got);
            assert_eq!(got, ordered);
            let mut got: Vec<usize> = ordered.iter().rev().copied().collect();
            super::sort(&mut got);
            assert_eq!(got, ordered);
            let one: Vec<(u8, usize)> = (0..len).map(|i| (7, i)).collect();
            let mut got = one.clone();
            super::sort_by(&mut got, |a, b| a.0.cmp(&b.0));
            assert_eq!(got, one, "ties keep their order");
        }
    }

    /// The value at a place of the order is the sorted list's, on lists of every length to 80, of few values and of all there are;
    /// past the last it is the last.
    #[test]
    fn the_nth_value_is_the_sorted_lists() {
        assert_eq!(super::nth(&[], 0), None);
        let mut x: u64 = 0x9E37_79B9_7F4A_7C15;
        for len in 1..=80usize {
            for most in [1, 2, 9, 1_000, u64::from(u32::MAX), u64::MAX] {
                let values: Vec<u64> = (0..len)
                    .map(|_| {
                        x ^= x << 13;
                        x ^= x >> 7;
                        x ^= x << 17;
                        x % most + u64::MAX / most / 3
                    })
                    .collect();
                let mut sorted = values.clone();
                sorted.sort_unstable();
                for (n, value) in sorted.iter().enumerate() {
                    assert_eq!(super::nth(&values, n), Some(*value), "{n} of {len}, {most}");
                }
                assert_eq!(super::nth(&values, len), sorted.last().copied());
            }
        }
        let ends = [u64::MAX, 0, u64::MAX, 0];
        assert_eq!(
            [0, 1, 2, 3].map(|n| super::nth(&ends, n)),
            [0, 0, u64::MAX, u64::MAX].map(Some)
        );
    }

    /// `number` gives `parse`'s value or error, for each of the four types, on the edges of a decimal number: signs,
    /// leading zeros, spaces, other notations and digits, each type's largest value and the next.
    #[test]
    fn a_number_is_what_parse_gives() {
        use super::Number;
        let texts = [
            "",
            "+",
            "-",
            "+0",
            "-0",
            "-1",
            "0",
            "1",
            "007",
            " 1",
            "1 ",
            "0x10",
            "1_000",
            "1.0",
            "\u{661}\u{662}",
            "255",
            "256",
            "65535",
            "65536",
            "4294967295",
            "4294967296",
            "18446744073709551615",
            "18446744073709551616",
            "000000000000000000000000000000255",
            "99999999999999999999999",
        ];
        for text in texts {
            assert_eq!(text.number::<u8>(), text.parse::<u8>(), "{text:?}");
            assert_eq!(text.number::<u16>(), text.parse::<u16>(), "{text:?}");
            assert_eq!(text.number::<u32>(), text.parse::<u32>(), "{text:?}");
            assert_eq!(text.number::<u64>(), text.parse::<u64>(), "{text:?}");
        }
    }

    /// What the tables compiled into the engine cost to read: the engine's start reads three of them
    /// (`Engine::start_with`: the resolvers, the networks' owners, the messengers), and the JNI bridge's
    /// `nativeMessengerClients`, which Kotlin calls at every hand-over of the proxies, on the main thread, reads the
    /// messengers' again for their client packages (here without its JNI string). The median of 400 reads of each,
    /// printed (the cold paths' fourth pass, ADR 0053). Run it with `cargo test --locked -p datapavan-net --release
    /// --lib -- --ignored --nocapture what_the_bundled_tables_cost`.
    #[test]
    #[ignore = "a measurement, not a check: run it in a release build"]
    fn what_the_bundled_tables_cost() {
        use std::time::{Duration, Instant};
        let median = |mut each: Vec<Duration>| {
            each.sort_unstable();
            each[each.len() / 2].as_secs_f64() * 1e6
        };
        let start: Vec<Duration> = (0..400)
            .map(|_| {
                let started = Instant::now();
                std::hint::black_box((
                    crate::resolvers::Resolvers::bundled(),
                    crate::owners::Owners::bundled(),
                    crate::messengers::Messengers::bundled(),
                ));
                started.elapsed()
            })
            .collect();
        let clients: Vec<Duration> = (0..400)
            .map(|_| {
                let started = Instant::now();
                let table = crate::messengers::Messengers::bundled();
                let lines: Vec<String> = table
                    .clients()
                    .map(|(family, package)| format!("{} {package}", family.code()))
                    .collect();
                std::hint::black_box(lines.join("\n"));
                started.elapsed()
            })
            .collect();
        println!("the engine start's three tables: {:.2} us", median(start));
        println!("the messengers' clients: {:.2} us", median(clients));
    }

    /// A table compiled into the engine whose blob ends early stops the engine, never an empty table (the fourth
    /// pass's audit, M1).
    #[test]
    #[should_panic(expected = "did not inflate")]
    fn a_table_that_does_not_inflate_stops_the_engine() {
        let text = (0..200u32)
            .map(|i| format!("row-{i}\t192.0.2.{}\t-\n", i % 250))
            .collect::<Vec<String>>()
            .concat();
        let blob = miniz_oxide::deflate::compress_to_vec(text.as_bytes(), 10);
        let _ = super::bundled(&blob[..blob.len() / 2]);
    }

    /// And so does one that inflates to bytes that are not UTF-8.
    #[test]
    #[should_panic(expected = "did not inflate")]
    fn a_table_that_is_not_utf_8_stops_the_engine() {
        let blob = miniz_oxide::deflate::compress_to_vec(b"row\t\xff\xfe\n", 10);
        let _ = super::bundled(&blob);
    }
}
