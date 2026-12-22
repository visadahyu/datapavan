//! Stand-in addresses for the names that chained apps look up (ADR 0038, W6).
//!
//! A chained app asks the network part for a name's address; the network part answers with an address of its own from
//! 198.18.0.0/15 and remembers the name, and when the app connects to that address, the name goes to
//! the tool, which resolves it at its far end. Each name keeps its address for as long as it is used,
//! so that connections in parallel agree. At most [`CAPACITY`] names are held; when they are all in
//! use, the name used least recently gives up its address. New addresses are taken in turn around the
//! whole range, so that an address given up is not handed out again before 131,070 others: an app that
//! still holds it in a cache of its own meets "unknown" rather than another name.
//!
//! The map lives in memory only. It is the list of names the user opened through the tool, so the network part
//! never writes it down (ADR 0038).
//!
//! Option B's prototype (ADR 0058, point 9; the `standins-b` feature, in the lab's debug build alone) gives the same
//! stand-ins to the lookups Android names no app for, and under its `forced-all` to direct apps' own lookups, marked so
//! that any app's connection to one is dialled by name on its own way, each mark saying which lookups were given it
//! ([`Given`]); and keeps each name at least [`FLOOR`] after its last use, read on the boot clock the engine gives the
//! map ([`StandIns::set_clock`]): a full map whose least recently used name is younger takes no new name.

use std::collections::{BTreeMap, HashMap};
use std::net::{IpAddr, Ipv4Addr};
#[cfg(feature = "standins-b")]
use std::num::NonZeroU32;
use std::sync::Arc;
#[cfg(feature = "standins-b")]
use std::time::Duration;

/// The range's first address, 198.18.0.0 (RFC 2544).
const BASE: u32 = u32::from_be_bytes([198, 18, 0, 0]);
/// The number of addresses in 198.18.0.0/15.
const SIZE: u32 = 1 << 17;
/// The most names held at once, within the network part's footprint budget of 36 MB (docs/network-memory.md). Option
/// B's experiment 11 measured 16,384 names at 6.5 MB of native heap on Android 10 (the median of five processes), which
/// took the release build's 33.9 MB past the budget, and 4,096 at 1.45 MB, within it (2026-12-11): the map of the chain
/// (ADR 0038) and B's prototype both hold at most 4,096. Each name is one allocation, shared by both indexes.
pub const CAPACITY: usize = 4_096;

/// Whether `ip` is in the stand-ins' range.
#[must_use]
pub fn is_stand_in(ip: IpAddr) -> bool {
    match ip {
        IpAddr::V4(v4) => u32::from(v4).wrapping_sub(BASE) < SIZE,
        IpAddr::V6(v6) => v6
            .to_ipv4_mapped()
            .is_some_and(|v4| is_stand_in(IpAddr::V4(v4))),
    }
}

/// How long, at least, option B's prototype keeps a name after its last use while the map is full: the caches above
/// Android's resolver hold an answer that long or less (Java's 2 s, Chromium's minute), so that an app that reuses a
/// stand-in from one meets its own name, not another's (the frontier research of 2026-12-10, section 1, point 2).
#[cfg(feature = "standins-b")]
pub const FLOOR: Duration = Duration::from_mins(2);

/// The boot clock the engine gives the map in option B's prototype: the time since the phone started, sleep included.
/// A map with none, as the tests' and main's, keeps no floor.
#[cfg(feature = "standins-b")]
#[derive(Clone, Default)]
pub struct BootClock(Option<Arc<dyn Fn() -> Duration + Send + Sync>>);

#[cfg(feature = "standins-b")]
impl BootClock {
    /// The clock that `read` reads.
    pub fn new(read: impl Fn() -> Duration + Send + Sync + 'static) -> Self {
        Self(Some(Arc::new(read)))
    }

    fn now(&self) -> Option<Duration> {
        self.0.as_ref().map(|read| read())
    }
}

#[cfg(feature = "standins-b")]
impl std::fmt::Debug for BootClock {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str(if self.0.is_some() {
            "BootClock"
        } else {
            "BootClock(none)"
        })
    }
}

/// Which lookups option B's prototype gave a stand-in to, as [`StandIns::given`] reads them: none for a stand-in of
/// the chain alone, or one the map does not hold. Marks once set stay while the name is held.
#[cfg(feature = "standins-b")]
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub struct Given {
    /// A lookup Android names no app for (the lab's `fill` marks so too).
    pub unnamed: bool,
    /// An app's own lookup to the network part's DNS address, under B's `forced-all`.
    pub own: bool,
    /// The circumvention tool, by its UID, whose own lookup was given it last, under `forced-all`: by this alone the
    /// tool's flow to it can teach its name where the phone's resolver names apps (ADR 0058, decision 4).
    pub tool: Option<u32>,
}

/// [`Held::marks`]' bits: [`Given::unnamed`] and [`Given::own`].
#[cfg(feature = "standins-b")]
const UNNAMED: u8 = 1;
#[cfg(feature = "standins-b")]
const OWN: u8 = 2;

/// What the map holds of a name.
#[derive(Debug)]
struct Held {
    /// The name, the same allocation that [`StandIns::by_name`] keys it by.
    name: Arc<str>,
    /// Its last use in the map's own order.
    used: u64,
    /// Its last use on the boot clock, in option B's prototype; zero with no clock.
    #[cfg(feature = "standins-b")]
    at: Duration,
    /// Which of option B's lookups were given it, as bits of [`UNNAMED`] and [`OWN`]: any makes it B's, so that any
    /// app's connection to it is dialled by name, not only a chained app's.
    #[cfg(feature = "standins-b")]
    marks: u8,
    /// [`Given::tool`]. With `marks`, within the padding the entry had before them (a test checks it).
    #[cfg(feature = "standins-b")]
    tool: Option<NonZeroU32>,
}

/// Names and their stand-in addresses.
#[derive(Debug)]
pub struct StandIns {
    capacity: usize,
    by_name: HashMap<Arc<str>, u32>,
    /// Each held offset into the range: its name, and when it was last used.
    by_offset: HashMap<u32, Held>,
    /// The held offsets by last use, oldest first.
    by_use: BTreeMap<u64, u32>,
    clock: u64,
    cursor: u32,
    /// The boot clock, in option B's prototype.
    #[cfg(feature = "standins-b")]
    boot: BootClock,
    /// The one stand-in that no clear and no new name lets go, in option B's prototype ([`StandIns::pin`]).
    #[cfg(feature = "standins-b")]
    pinned: Option<u32>,
}

impl Default for StandIns {
    fn default() -> Self {
        Self::with_capacity(CAPACITY)
    }
}

impl StandIns {
    /// A map holding at most `capacity` names (at least 1; the tests use small ones).
    #[must_use]
    pub fn with_capacity(capacity: usize) -> Self {
        Self {
            capacity: capacity.clamp(1, CAPACITY),
            by_name: crate::map(),
            by_offset: crate::map(),
            by_use: BTreeMap::new(),
            clock: 0,
            cursor: 0,
            #[cfg(feature = "standins-b")]
            boot: BootClock::default(),
            #[cfg(feature = "standins-b")]
            pinned: None,
        }
    }

    /// The stand-in for `name` (lower case, without a final dot), given now if it has none.
    pub fn address(&mut self, name: &str) -> Ipv4Addr {
        if let Some(&offset) = self.by_name.get(name) {
            self.touch(offset);
            return Self::at(offset);
        }
        while self.by_offset.len() >= self.capacity {
            #[cfg(not(feature = "standins-b"))]
            let oldest = self.by_use.pop_first();
            #[cfg(feature = "standins-b")]
            let oldest = self.oldest().inspect(|&(used, offset)| {
                self.by_use.remove(&used);
                self.unpin(offset);
            });
            let Some((_, oldest)) = oldest else {
                break;
            };
            if let Some(old) = self.by_offset.remove(&oldest) {
                self.by_name.remove(&old.name);
            }
        }
        self.insert(name)
    }

    /// Holds the new `name` at the next free offset, as used now.
    fn insert(&mut self, name: &str) -> Ipv4Addr {
        let offset = self.next_free();
        self.clock += 1;
        let name: Arc<str> = Arc::from(name);
        self.by_name.insert(Arc::clone(&name), offset);
        self.by_offset.insert(
            offset,
            Held {
                name,
                used: self.clock,
                #[cfg(feature = "standins-b")]
                at: self.boot.now().unwrap_or_default(),
                #[cfg(feature = "standins-b")]
                marks: 0,
                #[cfg(feature = "standins-b")]
                tool: None,
            },
        );
        self.by_use.insert(self.clock, offset);
        Self::at(offset)
    }

    /// The name `ip` stands in for, if the map holds it.
    pub fn name(&mut self, ip: IpAddr) -> Option<String> {
        let IpAddr::V4(v4) = ip else {
            return ip
                .to_canonical()
                .is_ipv4()
                .then(|| self.name(ip.to_canonical()))
                .flatten();
        };
        let offset = u32::from(v4).wrapping_sub(BASE);
        let name = String::from(&*self.by_offset.get(&offset)?.name);
        self.touch(offset);
        Some(name)
    }

    /// Drops every name but those whose stand-in [`keep`] holds (the flows still open), under ADR 0047's profile at each
    /// clear of the live view, at each screen-off and screen-on (W9, the threat model's fixes, M5; K J-1): the map is the
    /// list of names the user opened through the tool, and none used in the session just ended stays without an open
    /// flow. A chained app that kept a dropped stand-in in a cache of its own meets a refusal for it, and looks the name
    /// up again; the range is taken in turn, so the address is not given to another name before 131,070 others.
    pub fn forget_all_but(&mut self, keep: impl Fn(Ipv4Addr) -> bool) {
        // Option B's prototype keeps the pinned one too (`StandIns::pin`).
        #[cfg(feature = "standins-b")]
        let pinned = self.pinned;
        #[cfg(feature = "standins-b")]
        let keep = |ip: Ipv4Addr| pinned.is_some_and(|offset| Self::at(offset) == ip) || keep(ip);
        let dropped: Vec<(u64, u32)> = self
            .by_use
            .iter()
            .map(|(&used, &offset)| (used, offset))
            .filter(|&(_, offset)| !keep(Self::at(offset)))
            .collect();
        for (used, offset) in dropped {
            self.by_use.remove(&used);
            if let Some(held) = self.by_offset.remove(&offset) {
                self.by_name.remove(&held.name);
            }
        }
    }

    /// How many names are held.
    #[must_use]
    pub fn len(&self) -> usize {
        self.by_offset.len()
    }

    /// Whether no name is held.
    #[must_use]
    pub fn is_empty(&self) -> bool {
        self.by_offset.is_empty()
    }

    fn touch(&mut self, offset: u32) {
        #[cfg(feature = "standins-b")]
        let now = self.boot.now();
        if let Some(held) = self.by_offset.get_mut(&offset) {
            self.by_use.remove(&held.used);
            self.clock += 1;
            held.used = self.clock;
            #[cfg(feature = "standins-b")]
            if let Some(now) = now {
                held.at = now;
            }
            self.by_use.insert(self.clock, offset);
        }
    }

    /// Gives the map the boot clock it keeps the floor by (option B's prototype).
    #[cfg(feature = "standins-b")]
    pub fn set_clock(&mut self, boot: BootClock) {
        self.boot = boot;
    }

    /// The stand-in for `name` (lower case, without a final dot), given now if it has none, marked `b` when a lookup
    /// Android names no app for asks for it (option B's prototype; a mark once set stays): `None` when the map is full
    /// and its least recently used name was used within [`FLOOR`], so that no name an app may still hold is given away.
    /// With no clock, as [`StandIns::address`].
    #[cfg(feature = "standins-b")]
    pub fn address_b(&mut self, name: &str, b: bool) -> Option<Ipv4Addr> {
        self.address_marked(name, if b { UNNAMED } else { 0 }, None)
    }

    /// As [`StandIns::address_b`], for an app's own lookup under B's `forced-all`: marked [`Given::own`], and with
    /// `tool`, the UID of the circumvention tool whose lookup it is, [`Given::tool`].
    #[cfg(feature = "standins-b")]
    pub fn address_own(&mut self, name: &str, tool: Option<u32>) -> Option<Ipv4Addr> {
        self.address_marked(name, OWN, tool.and_then(NonZeroU32::new))
    }

    /// [`StandIns::address_b`] with the marks `marks` added, and the tool `tool` noted where it is one.
    #[cfg(feature = "standins-b")]
    fn address_marked(
        &mut self,
        name: &str,
        marks: u8,
        tool: Option<NonZeroU32>,
    ) -> Option<Ipv4Addr> {
        let mark = |held: &mut Held| {
            held.marks |= marks;
            if tool.is_some() {
                held.tool = tool;
            }
        };
        if let Some(&offset) = self.by_name.get(name) {
            self.touch(offset);
            if let Some(held) = self.by_offset.get_mut(&offset) {
                mark(held);
            }
            return Some(Self::at(offset));
        }
        let now = self.boot.now();
        while self.by_offset.len() >= self.capacity {
            let Some((used, oldest)) = self.oldest() else {
                break;
            };
            let young = now.is_some_and(|now| {
                self.by_offset
                    .get(&oldest)
                    .is_some_and(|held| now.saturating_sub(held.at) < FLOOR)
            });
            if young {
                return None;
            }
            self.by_use.remove(&used);
            self.unpin(oldest);
            if let Some(old) = self.by_offset.remove(&oldest) {
                self.by_name.remove(&old.name);
            }
        }
        let address = self.insert(name);
        if let Some(held) = self.by_offset.get_mut(&(u32::from(address) - BASE)) {
            mark(held);
        }
        Some(address)
    }

    /// Keeps the stand-in `ip` through every clear ([`StandIns::forget_all_but`]) and past every new name, in place of
    /// the one kept so before: the provider of Android's Private DNS in strict mode, whose name Android looks up once and
    /// whose address it then holds for as long as the network lasts (`engine/standins_b.rs`). Under ADR 0047's profile it
    /// is a name Android's own settings show. Nothing where the map does not hold `ip`.
    #[cfg(feature = "standins-b")]
    pub fn pin(&mut self, ip: IpAddr) {
        if self.held(ip).is_some()
            && let IpAddr::V4(v4) = ip.to_canonical()
        {
            self.pinned = Some(u32::from(v4).wrapping_sub(BASE));
        }
    }

    /// The held offset used least recently, with that use, the pinned one passed over while any other is held.
    #[cfg(feature = "standins-b")]
    fn oldest(&self) -> Option<(u64, u32)> {
        let mut by_use = self.by_use.iter().map(|(&used, &offset)| (used, offset));
        let first = by_use.next()?;
        if self.pinned == Some(first.1) {
            return by_use.next().or(Some(first));
        }
        Some(first)
    }

    /// The offset let go is pinned no more.
    #[cfg(feature = "standins-b")]
    fn unpin(&mut self, offset: u32) {
        if self.pinned == Some(offset) {
            self.pinned = None;
        }
    }

    /// What the map holds of `ip`, if it is a stand-in, its use left as it was.
    #[cfg(feature = "standins-b")]
    fn held(&self, ip: IpAddr) -> Option<&Held> {
        let IpAddr::V4(v4) = ip.to_canonical() else {
            return None;
        };
        self.by_offset.get(&u32::from(v4).wrapping_sub(BASE))
    }

    /// Whether the map holds `ip` with option B's mark, its use left as it was.
    #[cfg(feature = "standins-b")]
    #[must_use]
    pub fn is_b(&self, ip: IpAddr) -> bool {
        self.held(ip).is_some_and(|held| held.marks != 0)
    }

    /// Which of option B's lookups were given `ip`, its use left as it was: none where the map does not hold it.
    #[cfg(feature = "standins-b")]
    #[must_use]
    pub fn given(&self, ip: IpAddr) -> Given {
        self.held(ip).map_or_else(Given::default, |held| Given {
            unnamed: held.marks & UNNAMED != 0,
            own: held.marks & OWN != 0,
            tool: held.tool.map(NonZeroU32::get),
        })
    }

    /// [`StandIns::given`] for `name`'s stand-in, its use left as it was. For the fuzz target and the tests.
    #[cfg(feature = "standins-b")]
    #[doc(hidden)]
    #[must_use]
    pub fn given_name(&self, name: &str) -> Given {
        self.by_name
            .get(name)
            .map_or_else(Given::default, |&offset| {
                self.given(IpAddr::V4(Self::at(offset)))
            })
    }

    /// When `name` was last used on the boot clock, if the map holds it, its use left as it was.
    #[cfg(feature = "standins-b")]
    #[must_use]
    pub fn last_use(&self, name: &str) -> Option<Duration> {
        let offset = self.by_name.get(name)?;
        self.by_offset.get(offset).map(|held| held.at)
    }

    /// How many names held carry option B's mark.
    #[cfg(feature = "standins-b")]
    #[must_use]
    pub fn b_len(&self) -> usize {
        self.by_offset
            .values()
            .filter(|held| held.marks != 0)
            .count()
    }

    /// Whether the map's three indexes agree: every name's offset holds that name, every use names a held offset of
    /// that use, and none holds more. For the fuzz target and the tests.
    #[cfg(feature = "standins-b")]
    #[doc(hidden)]
    #[must_use]
    pub fn consistent(&self) -> bool {
        self.by_name.len() == self.by_offset.len()
            && self.by_use.len() == self.by_offset.len()
            && self.by_offset.len() <= self.capacity
            && self.by_name.iter().all(|(name, offset)| {
                self.by_offset
                    .get(offset)
                    .is_some_and(|held| Arc::ptr_eq(&held.name, name))
            })
            && self.by_use.iter().all(|(used, offset)| {
                self.by_offset
                    .get(offset)
                    .is_some_and(|held| held.used == *used)
            })
    }

    /// The next offset in turn that holds no name, skipping the range's first and last addresses.
    /// Fewer names are held than the range has addresses, so one is always found.
    fn next_free(&mut self) -> u32 {
        loop {
            self.cursor = (self.cursor + 1) % SIZE;
            if self.cursor != 0
                && self.cursor != SIZE - 1
                && !self.by_offset.contains_key(&self.cursor)
            {
                return self.cursor;
            }
        }
    }

    fn at(offset: u32) -> Ipv4Addr {
        Ipv4Addr::from(BASE + offset)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Option B's prototype: the pinned stand-in stays through every clear and past every new name of either path, is
    /// passed over where it is the least recently used, gives way to the next one pinned, and is let go only where it is
    /// all the map holds.
    #[cfg(feature = "standins-b")]
    #[test]
    fn the_pinned_stand_in_stays() {
        let mut map = StandIns::with_capacity(2);
        let provider = map.address("dns.example");
        map.pin(IpAddr::V4(provider));
        for i in 0..3 {
            let _ = map.address(&format!("chained{i}.example"));
            assert!(
                map.address_b(&format!("unnamed{i}.example"), true)
                    .is_some()
            );
            assert!(map.consistent());
        }
        // Read by the name's own index, which leaves its use as it was.
        assert_eq!(map.last_use("dns.example"), Some(Duration::ZERO));
        assert_eq!(map.last_use("unnamed2.example"), Some(Duration::ZERO));
        assert_eq!(map.len(), 2);
        map.forget_all_but(|_| false);
        assert_eq!(map.len(), 1);
        assert_eq!(
            map.name(IpAddr::V4(provider)).as_deref(),
            Some("dns.example")
        );
        // One the map does not hold pins nothing, and leaves the one pinned.
        map.pin(IpAddr::V4(Ipv4Addr::new(198, 19, 0, 1)));
        let next = map.address("next.example");
        map.pin(IpAddr::V4(next));
        map.forget_all_but(|_| false);
        assert_eq!(map.name(IpAddr::V4(provider)), None);
        assert_eq!(map.name(IpAddr::V4(next)).as_deref(), Some("next.example"));
        let mut one = StandIns::with_capacity(1);
        let only = one.address("dns.example");
        one.pin(IpAddr::V4(only));
        let new = one.address("new.example");
        one.forget_all_but(|_| false);
        assert!(one.is_empty(), "{new}: let go, and pinned no more");
        // The same by option B's path, whose floor no clock keeps here; and what is let go pins nothing after.
        for by_b in [false, true] {
            let old = one.address("dns.example");
            one.pin(IpAddr::V4(old));
            let new = if by_b {
                one.address_b("new.example", true)
            } else {
                Some(one.address("new.example"))
            };
            assert!(new.is_some());
            assert_eq!(one.pinned, None, "by option B's path: {by_b}");
            one.pin(IpAddr::V4(old));
            assert_eq!(one.pinned, None, "a stand-in the map let go");
        }
        assert!(one.consistent());
    }

    /// W9, the threat model's fixes (M5; K J-1): a clear drops every name but those of the flows still open, one just used
    /// too, and the next new name takes another address.
    #[test]
    fn a_clear_drops_every_name_but_the_open_ones() {
        let mut map = StandIns::default();
        let (old, open, used) = (
            map.address("old.example"),
            map.address("open.example"),
            map.address("used.example"),
        );
        assert!(map.name(IpAddr::V4(used)).is_some());
        map.forget_all_but(|address| address == open);
        assert_eq!(map.name(IpAddr::V4(old)), None);
        assert_eq!(map.name(IpAddr::V4(used)), None, "one just used goes too");
        assert_eq!(
            map.name(IpAddr::V4(open)).as_deref(),
            Some("open.example"),
            "an open flow's stays"
        );
        assert_eq!(map.len(), 1);
        assert_ne!(
            map.address("old.example"),
            old,
            "a dropped name is given another address"
        );
        map.forget_all_but(|_| false);
        assert!(map.is_empty());
    }

    #[test]
    fn gives_each_name_one_address_and_names_it_back() {
        let mut map = StandIns::default();
        let a = map.address("example.com");
        let b = map.address("example.org");
        assert_eq!(a, Ipv4Addr::new(198, 18, 0, 1));
        assert_eq!(b, Ipv4Addr::new(198, 18, 0, 2));
        assert_eq!(map.address("example.com"), a);
        assert_eq!(map.name(IpAddr::V4(b)), Some("example.org".into()));
        let mapped = IpAddr::V6(a.to_ipv6_mapped());
        assert_eq!(map.name(mapped), Some("example.com".into()));
        assert_eq!(map.name(IpAddr::V4(Ipv4Addr::new(198, 18, 0, 9))), None);
        assert_eq!(map.len(), 2);
    }

    #[test]
    fn the_name_used_least_recently_gives_up_its_address() {
        let mut map = StandIns::with_capacity(2);
        let a = map.address("a.example");
        let b = map.address("b.example");
        // Using a makes b the oldest.
        assert_eq!(map.name(IpAddr::V4(a)), Some("a.example".into()));
        let c = map.address("c.example");
        assert_eq!(map.name(IpAddr::V4(b)), None);
        assert_eq!(map.name(IpAddr::V4(a)), Some("a.example".into()));
        assert_eq!(map.name(IpAddr::V4(c)), Some("c.example".into()));
        // b's address is not handed out again at once.
        assert_ne!(map.address("b.example"), b);
        assert_eq!(map.len(), 2);
    }

    #[test]
    fn hands_out_the_whole_range_in_turn_and_skips_its_ends() {
        let mut map = StandIns::with_capacity(1);
        let mut last = Ipv4Addr::UNSPECIFIED;
        for i in 0..SIZE + 2 {
            last = map.address(&format!("n{i}.example"));
            assert!(is_stand_in(IpAddr::V4(last)));
            assert_ne!(last, Ipv4Addr::new(198, 18, 0, 0));
            assert_ne!(last, Ipv4Addr::new(198, 19, 255, 255));
        }
        // Around once (two ends skipped), and on to the fourth address.
        assert_eq!(last, Ipv4Addr::new(198, 18, 0, 4));
    }

    /// Option B's prototype: a map on a clock the test moves, in seconds.
    #[cfg(feature = "standins-b")]
    fn on_a_clock(capacity: usize) -> (StandIns, Arc<std::sync::atomic::AtomicU64>) {
        use std::sync::atomic::{AtomicU64, Ordering};
        let seconds = Arc::new(AtomicU64::new(0));
        let mut map = StandIns::with_capacity(capacity);
        let read = Arc::clone(&seconds);
        map.set_clock(BootClock::new(move || {
            Duration::from_secs(read.load(Ordering::Relaxed))
        }));
        (map, seconds)
    }

    /// Option B's prototype: a full map gives no name away that was used within the floor, a lookup or a connection
    /// alike, and lets the oldest go once it is older; B's mark, once set, stays.
    #[cfg(feature = "standins-b")]
    #[test]
    fn the_floor_keeps_a_young_name_and_the_mark_stays() {
        use std::sync::atomic::Ordering;
        let (mut map, seconds) = on_a_clock(2);
        let at = |s: u64| seconds.store(s, Ordering::Relaxed);
        let a = map.address_b("a.example", true);
        at(10);
        let b = map.address_b("b.example", false);
        assert!(a.is_some() && b.is_some());
        assert!(map.is_b(IpAddr::V4(a.unwrap_or(Ipv4Addr::UNSPECIFIED))));
        assert!(!map.is_b(IpAddr::V4(b.unwrap_or(Ipv4Addr::UNSPECIFIED))));
        at(60);
        assert_eq!(
            map.address_b("c.example", true),
            None,
            "a, used at 0, is younger than 2 min"
        );
        // A connection's use counts too: b used now is no longer the oldest, and a, at 121 s, gives way.
        assert!(
            map.name(IpAddr::V4(b.unwrap_or(Ipv4Addr::UNSPECIFIED)))
                .is_some()
        );
        assert_eq!(map.last_use("b.example"), Some(Duration::from_secs(60)));
        at(121);
        let c = map.address_b("c.example", true);
        assert!(c.is_some());
        assert_eq!(map.last_use("a.example"), None, "the oldest went");
        assert!(map.last_use("b.example").is_some());
        assert!(map.address_b("b.example", true).is_some());
        assert!(map.address_b("b.example", false).is_some());
        assert!(
            map.is_b(IpAddr::V4(b.unwrap_or(Ipv4Addr::UNSPECIFIED))),
            "a mark once set stays"
        );
        assert_eq!(map.b_len(), 2);
        assert!(map.consistent());
        // ADR 0038's own path lets the oldest go whatever its age.
        at(122);
        let _ = map.address("d.example");
        assert_eq!(map.len(), 2);
        assert!(map.consistent());
    }

    /// Option B's prototype: with no clock, as the tests' maps and main's, there is no floor; and ADR 0047's clear
    /// drops B's names as it drops the chain's, but for the open flows'.
    #[cfg(feature = "standins-b")]
    #[test]
    fn without_a_clock_there_is_no_floor_and_a_clear_drops_bs_names() {
        let mut map = StandIns::with_capacity(1);
        let first = map.address_b("a.example", true);
        assert!(first.is_some());
        let second = map.address_b("b.example", true);
        assert!(second.is_some());
        assert_eq!(map.last_use("a.example"), None);
        let (mut map, _seconds) = on_a_clock(4);
        let open = map
            .address_b("open.example", true)
            .unwrap_or(Ipv4Addr::UNSPECIFIED);
        let _ = map.address_b("gone.example", true);
        map.forget_all_but(|address| address == open);
        assert_eq!(map.len(), 1);
        assert!(map.is_b(IpAddr::V4(open)));
        assert!(!map.is_b(IpAddr::V6(std::net::Ipv6Addr::LOCALHOST)));
        assert!(map.consistent());
    }

    /// Option B's prototype, step 8: each stand-in says which lookups were given it, a lookup Android names no app for,
    /// an app's own (`forced-all`), and the tool whose own lookup was given it last; the marks add up and stay, a chained
    /// app's lookup adds none, and an entry is no larger than before them.
    #[cfg(feature = "standins-b")]
    #[test]
    fn each_stand_in_says_which_lookups_were_given_it() {
        let mut map = StandIns::default();
        let at = |address: Option<Ipv4Addr>| IpAddr::V4(address.unwrap_or(Ipv4Addr::UNSPECIFIED));
        let unnamed = at(map.address_b("unnamed.example", true));
        let own = at(map.address_own("own.example", None));
        let tool = at(map.address_own("tool.example", Some(10_200)));
        let chained = at(map.address_b("chained.example", false));
        let given = |unnamed, own, tool| Given { unnamed, own, tool };
        assert_eq!(map.given(unnamed), given(true, false, None));
        assert_eq!(map.given(own), given(false, true, None));
        assert_eq!(map.given(tool), given(false, true, Some(10_200)));
        assert_eq!(map.given(chained), Given::default());
        assert!(map.is_b(own) && map.is_b(tool) && !map.is_b(chained));
        // Another app's own lookup leaves the tool's mark; another tool's replaces it; the chain's path adds nothing.
        let _ = map.address_own("tool.example", None);
        assert_eq!(map.given(tool).tool, Some(10_200));
        let _ = map.address_own("tool.example", Some(10_201));
        let _ = map.address_b("tool.example", false);
        assert_eq!(map.given(tool), given(false, true, Some(10_201)));
        let _ = map.address_b("own.example", true);
        assert_eq!(map.given(own), given(true, true, None), "the marks add up");
        let _ = map.address_own("chained.example", None);
        assert_eq!(map.given(chained), given(false, true, None));
        assert_eq!(map.b_len(), 4);
        assert_eq!(
            map.given(at(Some(Ipv4Addr::new(198, 18, 9, 9)))),
            Given::default()
        );
        assert_eq!(map.given(IpAddr::V6(own_v6(own))), given(true, true, None));
        assert!(map.consistent());
        // On 64-bit phones and emulators, the lab's; on 32-bit ARM both are 40 bytes too (Rust 1.99.1, armv7).
        if cfg!(target_pointer_width = "64") {
            assert_eq!(
                std::mem::size_of::<Held>(),
                std::mem::size_of::<(Arc<str>, u64, Duration, bool)>(),
                "the marks fit in the entry's padding"
            );
        }
    }

    /// `ip` as an IPv4-mapped IPv6 address, as a dual-stack socket shows it.
    #[cfg(feature = "standins-b")]
    fn own_v6(ip: IpAddr) -> std::net::Ipv6Addr {
        match ip {
            IpAddr::V4(v4) => v4.to_ipv6_mapped(),
            IpAddr::V6(v6) => v6,
        }
    }

    #[test]
    fn knows_the_range() {
        assert!(is_stand_in(IpAddr::V4(Ipv4Addr::new(198, 18, 0, 0))));
        assert!(is_stand_in(IpAddr::V4(Ipv4Addr::new(198, 19, 255, 255))));
        assert!(!is_stand_in(IpAddr::V4(Ipv4Addr::new(198, 20, 0, 0))));
        assert!(!is_stand_in(IpAddr::V4(Ipv4Addr::new(198, 17, 255, 255))));
        assert!(!is_stand_in(IpAddr::V6(std::net::Ipv6Addr::LOCALHOST)));
    }
}
