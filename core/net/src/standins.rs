//! Stand-in addresses for the names that chained apps look up (ADR 0038, W6).
//!
//! A chained app asks the network part for a name's address; the network part answers with an address of its own from
//! 198.18.0.0/15 and remembers the name, and when the app connects to that address, the name goes to
//! the tool, which resolves it at its far end. Each app's name keeps its address for as long as it is used,
//! so that its connections in parallel agree. At most [`CAPACITY`] names are held, and a quarter of them of one
//! app's; when they are all in use, the app that holds the most gives up the address of its name used least recently. New
//! addresses are taken from the range's two halves in turn, each in an order drawn at random ([`Order`]), so that an
//! address given up is not handed out again before some 49,000 others: an app that still holds it in a cache of its own meets "unknown" rather than
//! another name, and so, nearly always, does one that kept it from the run before.
//!
//! **An app is told nothing of the names that others looked up.** The map is one for all the apps sent through the tool,
//! and each gets a stand-in of its own for each name. A reverse lookup of one is answered to that app alone
//! ([`StandIns::reverse`]), and a connection to one goes to its name for that app alone ([`StandIns::name_for`]), since the
//! server's certificate would say the name as well; to any other app it is one that the map does not hold. Nor can an app
//! test a name of its choosing. Were a name's stand-in the same for all, its place among those the app was given, or what
//! went from a full map, or what outlived a clear, would say whether another app had looked it up; a stand-in of the app's
//! own says only that it asked itself. What is left is how many names the others look up; and, once Android is asked no more
//! whose flows are (ADR 0066), the names looked up since, which are no app's own.
//!
//! The map lives in memory only. It is the list of names the user opened through the tool, so the network part
//! never writes it down (ADR 0038).
//!
//! Option B's prototype (ADR 0058, point 9; the `standins-b` feature, in the lab's debug build alone) gives stand-ins of
//! the same range to the lookups Android names no app for, and under its `forced-all` to direct apps' own lookups, marked
//! so that any app's connection to one is dialled by name on its own way, each mark saying which lookups were given it
//! ([`Given`]). They are no app's own: any app's connection passes ([`StandIns::name_for`]), and a reverse lookup of one is
//! answered to nobody. They have a room of their own, [`CAPACITY_B`], beside those above, so that no app's lookups there
//! take a chained app's name away, and one zone at most [`SHARE`] of it. There each name stays at least [`FLOOR`] after its
//! last use, read on the boot clock the engine gives the map ([`StandIns::set_clock`]): a full room, or a zone at its
//! share, whose least recently used name is younger takes no new name.

use std::collections::{BTreeMap, HashMap};
use std::hash::{BuildHasher, RandomState};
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
/// The most names held at once. A full map takes 3.3 MB on a computer with names of 24 bytes and 7.0 with the longest there
/// are, of the network part's budget of 36 (docs/network-memory.md); one app can take 1.8 of it ([`PARTS`]).
pub const CAPACITY: usize = 16_384;
/// One app holds at most one in so many of them: at its share its own oldest name gives way, so that an app that looks up
/// made-up names takes no other's, nor learns from what it loses that another looked one up.
const PARTS: usize = 4;

/// The most names option B's prototype holds at once beside those: a name need stay there only for as long as the caches
/// above it ([`FLOOR`]).
#[cfg(feature = "standins-b")]
pub const CAPACITY_B: usize = 2_048;

/// The most names of one zone in option B's room: the asker is not known there, so that a zone's names are what a flood
/// of lookups can be told by. A zone is a name's last two labels, whatever a registry sells under them: names under
/// `co.uk` or `github.io` share one share, which no phone's two minutes fill, and an app that looks up made-up names
/// under a wildcard needs sixteen such zones to fill the room.
#[cfg(feature = "standins-b")]
pub const SHARE: usize = 128;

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

/// How long, at least, option B's prototype keeps a name after its last use while its room is full: the caches above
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

/// The zone `name` counts to in option B's room ([`SHARE`]).
#[cfg(feature = "standins-b")]
fn zone(name: &str) -> &str {
    name.rmatch_indices('.')
        .nth(1)
        .map_or(name, |(at, _)| &name[at + 1..])
}

/// The addresses of one half of the range.
const HALF: u32 = SIZE / 2;

/// The order the addresses of one half of the range are taken in: its offsets shuffled by a key drawn at random for each
/// time that the half is taken, so that not even an app that is given all of them learns which came before which. A
/// Feistel network of [`ROUNDS`] rounds over 16 bits whose round function is the standard library's keyed hash: a
/// permutation, so that every offset comes once, with nothing kept but the key.
#[derive(Debug)]
struct Order(RandomState);

/// The network's rounds: ten, as NIST's FF1 has.
const ROUNDS: u32 = 10;

impl Order {
    fn new() -> Self {
        Self(crate::keys())
    }

    fn round(&self, round: u32, half: u32) -> u32 {
        // The hash's low bits, all that half a place holds.
        #[allow(clippy::cast_possible_truncation)]
        let hash = self.0.hash_one((round, half)) as u32;
        hash & 0xff
    }

    /// The offset into the half at `place` of the order, both under [`HALF`].
    fn offset(&self, place: u32) -> u32 {
        let (mut left, mut right) = (place >> 8, place & 0xff);
        for round in 0..ROUNDS {
            (left, right) = (right, left ^ self.round(round, right));
        }
        left << 8 | right
    }

    /// The place `offset` has in the order: [`Order::offset`] backwards.
    #[cfg(feature = "standins-b")]
    fn place(&self, offset: u32) -> u32 {
        let (mut left, mut right) = (offset >> 8, offset & 0xff);
        for round in (0..ROUNDS).rev() {
            (left, right) = (right ^ self.round(round, left), left);
        }
        left << 8 | right
    }
}

/// Which lookups option B's prototype gave a stand-in to, as [`StandIns::given`] reads them: none for a stand-in of
/// the chain's, or one the map does not hold. Marks once set stay while the name is held.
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

/// What the map holds of a stand-in.
#[derive(Debug)]
struct Held {
    /// The name, the same allocation that its [`Room`] keys it by.
    name: Arc<str>,
    /// The app that looked it up, by UID; none for a lookup of which Android named no app, which may be any app's.
    asker: Option<u32>,
    /// Its last use in the map's own order.
    used: u64,
    /// Its last use on the boot clock, in option B's prototype; zero with no clock.
    #[cfg(feature = "standins-b")]
    at: Duration,
    /// Which of option B's lookups were given it, as bits of [`UNNAMED`] and [`OWN`]: any makes it B's, in B's room and
    /// no app's own, so that any app's connection to it is dialled by name. None for a stand-in of the chain's.
    #[cfg(feature = "standins-b")]
    marks: u8,
    /// [`Given::tool`]. With `marks`, within the padding the entry had before them (a test checks it).
    #[cfg(feature = "standins-b")]
    tool: Option<NonZeroU32>,
}

/// The names one app looked up, or those of the lookups of which Android named no app; or option B's.
#[derive(Debug)]
struct Room {
    by_name: HashMap<Arc<str>, u32>,
    /// Their offsets by last use, oldest first.
    by_use: BTreeMap<u64, u32>,
}

impl Room {
    fn new() -> Self {
        Self {
            by_name: crate::map(),
            by_use: BTreeMap::new(),
        }
    }
}

/// Names and their stand-in addresses, each app's its own.
#[derive(Debug)]
pub struct StandIns {
    capacity: usize,
    /// The names by who looked them up; no room is empty. Option B's are in none of them.
    rooms: HashMap<Option<u32>, Room>,
    /// Each held offset into the range.
    by_offset: HashMap<u32, Held>,
    clock: u64,
    /// The order of the half whose addresses are taken now, that half's first offset, and the next place of the order.
    order: Order,
    half: u32,
    place: u32,
    /// Option B's prototype: its room and that room's size.
    #[cfg(feature = "standins-b")]
    room_b: Room,
    #[cfg(feature = "standins-b")]
    capacity_b: usize,
    /// How many halves of the range were taken whole, up to two, when every address has been given
    /// ([`StandIns::once_given`]).
    #[cfg(feature = "standins-b")]
    halves: u8,
    /// The boot clock, in option B's prototype, and when it was first given: when this map began.
    #[cfg(feature = "standins-b")]
    boot: BootClock,
    #[cfg(feature = "standins-b")]
    began: Option<Duration>,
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
    /// A map holding at most `capacity` names (at least 1; the tests use small ones), and in option B's prototype as many
    /// of its own beside them, up to [`CAPACITY_B`].
    #[must_use]
    pub fn with_capacity(capacity: usize) -> Self {
        let order = Order::new();
        Self {
            capacity: capacity.clamp(1, CAPACITY),
            rooms: crate::map(),
            by_offset: crate::map(),
            clock: 0,
            // Either half first, by the key: an address kept from the run before is as likely to be in the other.
            half: order.round(ROUNDS, 0) % 2 * HALF,
            order,
            place: 0,
            #[cfg(feature = "standins-b")]
            room_b: Room::new(),
            #[cfg(feature = "standins-b")]
            capacity_b: capacity.clamp(1, CAPACITY_B),
            #[cfg(feature = "standins-b")]
            halves: 0,
            #[cfg(feature = "standins-b")]
            boot: BootClock::default(),
            #[cfg(feature = "standins-b")]
            began: None,
            #[cfg(feature = "standins-b")]
            pinned: None,
        }
    }

    /// [`StandIns::address_for`] for a lookup of which Android named no app.
    pub fn address(&mut self, name: &str) -> Ipv4Addr {
        self.address_for(name, None)
    }

    /// The stand-in of the app `uid` that looks it up, if Android named it, for `name` (lower case, without a final dot),
    /// given now if it has none.
    pub fn address_for(&mut self, name: &str, uid: Option<u32>) -> Ipv4Addr {
        let held = self.rooms.get(&uid).and_then(|room| room.by_name.get(name));
        if let Some(&offset) = held {
            self.touch(offset);
            return Self::at(offset);
        }
        // Those Android named no app for may be all the apps', and have the whole map.
        let share = uid.map_or(self.capacity, |_| (self.capacity / PARTS).max(1));
        if self.held_by(uid) >= share {
            self.let_oldest_go(uid);
        }
        #[cfg(not(feature = "standins-b"))]
        let all = self.by_offset.len();
        #[cfg(feature = "standins-b")]
        let all = self.by_offset.len() - self.b_len();
        if all >= self.capacity {
            self.let_the_fullest_give_way();
        }
        let offset = self.next_free();
        self.clock += 1;
        let (name, used): (Arc<str>, u64) = (Arc::from(name), self.clock);
        let room = self.rooms.entry(uid).or_insert_with(Room::new);
        room.by_name.insert(Arc::clone(&name), offset);
        room.by_use.insert(used, offset);
        let held = Held {
            name,
            asker: uid,
            used,
            #[cfg(feature = "standins-b")]
            at: self.boot.now().unwrap_or_default(),
            #[cfg(feature = "standins-b")]
            marks: 0,
            #[cfg(feature = "standins-b")]
            tool: None,
        };
        self.by_offset.insert(offset, held);
        Self::at(offset)
    }

    fn held_by(&self, uid: Option<u32>) -> usize {
        self.rooms.get(&uid).map_or(0, |room| room.by_use.len())
    }

    /// The oldest name of those that hold the most gives way, so that a full map costs the ones that filled it.
    fn let_the_fullest_give_way(&mut self) {
        let rooms = self.rooms.iter();
        let fullest = rooms
            .max_by_key(|(_, room)| room.by_use.len())
            .map(|(&uid, _)| uid);
        if let Some(uid) = fullest {
            self.let_oldest_go(uid);
        }
    }

    /// The name used least recently of those `uid` looked up gives up its address.
    fn let_oldest_go(&mut self, uid: Option<u32>) {
        let room = self.rooms.get(&uid);
        if let Some(&oldest) = room.and_then(|room| room.by_use.values().next()) {
            self.let_go(oldest);
        }
    }

    fn let_go(&mut self, offset: u32) {
        let Some(held) = self.by_offset.remove(&offset) else {
            return;
        };
        #[cfg(feature = "standins-b")]
        if held.marks != 0 {
            self.room_b.by_name.remove(&held.name);
            self.room_b.by_use.remove(&held.used);
            if self.pinned == Some(offset) {
                self.pinned = None;
            }
            return;
        }
        if let Some(room) = self.rooms.get_mut(&held.asker) {
            room.by_name.remove(&held.name);
            room.by_use.remove(&held.used);
            if room.by_use.is_empty() {
                self.rooms.remove(&held.asker);
            }
        }
    }

    fn held(&self, ip: IpAddr) -> Option<&Held> {
        let IpAddr::V4(v4) = ip.to_canonical() else {
            return None;
        };
        self.by_offset.get(&u32::from(v4).wrapping_sub(BASE))
    }

    /// The name `ip` stands in for, for a connection of the app `uid` there: only where it is that app's stand-in, or that
    /// of a lookup of which Android named no app, which may have been that app's, as option B's are. A connection Android
    /// names no app for goes to these last alone: there are such only once Android is asked no more whose flows are (ADR
    /// 0066).
    pub fn name_for(&mut self, ip: IpAddr, uid: Option<u32>) -> Option<String> {
        let asker = self.held(ip)?.asker;
        (asker.is_none() || asker == uid)
            .then(|| self.name(ip))
            .flatten()
    }

    /// Whether the map holds `ip`, whoever it was given to: for a count of what [`StandIns::name_for`] refused, never for
    /// an app.
    #[must_use]
    pub fn holds(&self, ip: IpAddr) -> bool {
        self.held(ip).is_some()
    }

    /// The name `ip` stands in for, for the app `uid`'s reverse lookup of it: only where Android named the app and it is
    /// that app's stand-in. No use of the name: an app that asks again and again keeps no name held.
    #[must_use]
    pub fn reverse(&self, ip: Ipv4Addr, uid: Option<u32>) -> Option<String> {
        self.held(IpAddr::V4(ip))
            .filter(|held| held.asker.is_some() && held.asker == uid)
            .map(|held| String::from(&*held.name))
    }

    /// The name `ip` stands in for, if the map holds it, whoever asked for it: never what an app is told or reaches, which
    /// [`StandIns::name_for`] and [`StandIns::reverse`] say.
    pub fn name(&mut self, ip: IpAddr) -> Option<String> {
        let IpAddr::V4(v4) = ip.to_canonical() else {
            return None;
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
    /// up again; the address is not given to another name before some 49,000 others. Another app that looked the same name up
    /// loses its own stand-in all the same, and so learns nothing of the flow.
    pub fn forget_all_but(&mut self, keep: impl Fn(Ipv4Addr) -> bool) {
        // Option B's prototype keeps the pinned one too (`StandIns::pin`).
        #[cfg(feature = "standins-b")]
        let pinned = self.pinned;
        #[cfg(feature = "standins-b")]
        let keep = |ip: Ipv4Addr| pinned.is_some_and(|offset| Self::at(offset) == ip) || keep(ip);
        let dropped: Vec<u32> = self
            .by_offset
            .keys()
            .copied()
            .filter(|&offset| !keep(Self::at(offset)))
            .collect();
        for offset in dropped {
            self.let_go(offset);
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
        let Some(held) = self.by_offset.get_mut(&offset) else {
            return;
        };
        self.clock += 1;
        let before = std::mem::replace(&mut held.used, self.clock);
        #[cfg(feature = "standins-b")]
        {
            held.at = now.unwrap_or(held.at);
            if held.marks != 0 {
                self.room_b.by_use.remove(&before);
                self.room_b.by_use.insert(self.clock, offset);
                return;
            }
        }
        if let Some(room) = self.rooms.get_mut(&held.asker) {
            room.by_use.remove(&before);
            room.by_use.insert(self.clock, offset);
        }
    }

    /// The next offset of the order that holds no name, skipping the range's first and last addresses; once a half was
    /// taken whole, the other, in a new order. Fewer names are held than a half has addresses, so one is always found.
    fn next_free(&mut self) -> u32 {
        loop {
            if self.place == HALF {
                self.order = Order::new();
                self.half = HALF - self.half;
                self.place = 0;
                #[cfg(feature = "standins-b")]
                {
                    self.halves = (self.halves + 1).min(2);
                }
            }
            let offset = self.half + self.order.offset(self.place);
            self.place += 1;
            if offset != 0 && offset != SIZE - 1 && !self.by_offset.contains_key(&offset) {
                return offset;
            }
        }
    }

    fn at(offset: u32) -> Ipv4Addr {
        Ipv4Addr::from(BASE + offset)
    }
}

/// Option B's prototype: its room beside the chain's.
#[cfg(feature = "standins-b")]
impl StandIns {
    /// Gives the map the boot clock it keeps the floor by.
    pub fn set_clock(&mut self, boot: BootClock) {
        self.began = self.began.or_else(|| boot.now());
        self.boot = boot;
    }

    /// When the map was first given a clock, so when it began: a handover carries the map to the next engine.
    #[must_use]
    pub fn began(&self) -> Duration {
        self.began.unwrap_or_default()
    }

    /// Whether `ip` is a stand-in this map has given to some name, held or let go since; one of no other run.
    #[must_use]
    pub fn once_given(&self, ip: IpAddr) -> bool {
        let IpAddr::V4(v4) = ip.to_canonical() else {
            return false;
        };
        let offset = u32::from(v4).wrapping_sub(BASE);
        // The range's two ends are given to no name.
        if offset == 0 || offset >= SIZE - 1 {
            return false;
        }
        if offset / HALF == self.half / HALF {
            self.halves == 2 || self.order.place(offset % HALF) < self.place
        } else {
            self.halves != 0
        }
    }

    /// The stand-in for `name` (lower case, without a final dot), given now if it has none, marked as given to a lookup
    /// Android names no app for (a mark once set stays): `None` when the room is full, or the name's zone at its share, and
    /// the least recently used name there was used within [`FLOOR`], so that no name an app may still hold is given away.
    /// With no clock the oldest always gives way.
    pub fn address_b(&mut self, name: &str) -> Option<Ipv4Addr> {
        self.address_marked(name, UNNAMED, None)
    }

    /// As [`StandIns::address_b`], for an app's own lookup under B's `forced-all`: marked [`Given::own`], and with
    /// `tool`, the UID of the circumvention tool whose lookup it is, [`Given::tool`].
    pub fn address_own(&mut self, name: &str, tool: Option<u32>) -> Option<Ipv4Addr> {
        self.address_marked(name, OWN, tool.and_then(NonZeroU32::new))
    }

    /// [`StandIns::address_b`] with the marks `marks` added, and the tool `tool` noted where it is one.
    fn address_marked(
        &mut self,
        name: &str,
        marks: u8,
        tool: Option<NonZeroU32>,
    ) -> Option<Ipv4Addr> {
        let offset = if let Some(&offset) = self.room_b.by_name.get(name) {
            offset
        } else {
            if !self.make_room(name) {
                return None;
            }
            self.insert_b(name, marks)
        };
        if let Some(held) = self.by_offset.get_mut(&offset) {
            held.marks |= marks;
            if tool.is_some() {
                held.tool = tool;
            }
        }
        self.touch(offset);
        Some(Self::at(offset))
    }

    /// Holds the new `name` in the room at the next free offset, with the marks `marks`, which are not none.
    fn insert_b(&mut self, name: &str, marks: u8) -> u32 {
        let offset = self.next_free();
        self.clock += 1;
        let (name, used): (Arc<str>, u64) = (Arc::from(name), self.clock);
        self.room_b.by_name.insert(Arc::clone(&name), offset);
        self.room_b.by_use.insert(used, offset);
        let held = Held {
            name,
            asker: None,
            used,
            at: self.boot.now().unwrap_or_default(),
            marks,
            tool: None,
        };
        self.by_offset.insert(offset, held);
        offset
    }

    /// Makes a place for `name` in the room, whose names keep [`FLOOR`]: its zone's least recently used name gives way
    /// where the zone holds its share, else the room's where that is full. Whether there is one.
    fn make_room(&mut self, name: &str) -> bool {
        if self.b_len() >= SHARE {
            let of = zone(name);
            let mut of_zone = self.room_b.by_use.values().filter(|offset| {
                self.by_offset
                    .get(offset)
                    .is_some_and(|held| zone(&held.name) == of)
            });
            let oldest = of_zone
                .find(|&&offset| self.pinned != Some(offset))
                .copied();
            if of_zone.count() + 1 >= SHARE && !oldest.is_some_and(|oldest| self.gives_way(oldest))
            {
                return false;
            }
        }
        while self.b_len() >= self.capacity_b {
            if !self.oldest().is_some_and(|oldest| self.gives_way(oldest)) {
                return false;
            }
        }
        true
    }

    /// Lets the name at `offset` of the room go, unless it was used within [`FLOOR`]. Whether it went.
    fn gives_way(&mut self, offset: u32) -> bool {
        let now = self.boot.now();
        let young = self
            .by_offset
            .get(&offset)
            .is_some_and(|held| now.is_some_and(|now| now.saturating_sub(held.at) < FLOOR));
        if !young {
            self.let_go(offset);
        }
        !young
    }

    /// Keeps the stand-in `ip` through every clear ([`StandIns::forget_all_but`]) and past every new name, in place of
    /// the one kept so before: the provider of Android's Private DNS in strict mode, whose name Android looks up once and
    /// whose address it then holds for as long as the network lasts (`engine/standins_b.rs`). Under ADR 0047's profile it
    /// is a name Android's own settings show. Nothing where the map does not hold `ip` with option B's mark.
    pub fn pin(&mut self, ip: IpAddr) {
        if self.is_b(ip)
            && let IpAddr::V4(v4) = ip.to_canonical()
        {
            self.pinned = Some(u32::from(v4).wrapping_sub(BASE));
        }
    }

    /// The offset used least recently in the room, the pinned one passed over while the room holds any other.
    fn oldest(&self) -> Option<u32> {
        let mut by_use = self.room_b.by_use.values().copied();
        let first = by_use.next()?;
        if self.pinned == Some(first) {
            return by_use.next().or(Some(first));
        }
        Some(first)
    }

    /// Whether the map holds `ip` with option B's mark, its use left as it was.
    #[must_use]
    pub fn is_b(&self, ip: IpAddr) -> bool {
        self.held(ip).is_some_and(|held| held.marks != 0)
    }

    /// Which of option B's lookups were given `ip`, its use left as it was: none where the map does not hold it.
    #[must_use]
    pub fn given(&self, ip: IpAddr) -> Given {
        self.held(ip).map_or_else(Given::default, |held| Given {
            unnamed: held.marks & UNNAMED != 0,
            own: held.marks & OWN != 0,
            tool: held.tool.map(NonZeroU32::get),
        })
    }

    /// [`StandIns::given`] for `name`'s stand-in in the room, its use left as it was. For the fuzz target and the tests.
    #[doc(hidden)]
    #[must_use]
    pub fn given_name(&self, name: &str) -> Given {
        self.room_b
            .by_name
            .get(name)
            .map_or_else(Given::default, |&offset| {
                self.given(IpAddr::V4(Self::at(offset)))
            })
    }

    /// When `name` was last used on the boot clock, if the room holds it, its use left as it was. For the fuzz target and
    /// the tests.
    #[doc(hidden)]
    #[must_use]
    pub fn last_use(&self, name: &str) -> Option<Duration> {
        let offset = self.room_b.by_name.get(name)?;
        self.by_offset.get(offset).map(|held| held.at)
    }

    /// How many names held carry option B's mark.
    #[must_use]
    pub fn b_len(&self) -> usize {
        self.room_b.by_use.len()
    }

    /// Whether the map's indexes agree: every name's offset holds that name, every use names a held offset of that use, in
    /// the room of its asker or its marks, none of the askers' is empty or over an app's share, and neither they together
    /// nor option B's hold more than they may. For the fuzz target and the tests.
    #[doc(hidden)]
    #[must_use]
    pub fn consistent(&self) -> bool {
        let agrees = |room: &Room, asker: Option<u32>, marked: bool| {
            room.by_name.len() == room.by_use.len()
                && room.by_use.iter().all(|(used, offset)| {
                    self.by_offset.get(offset).is_some_and(|held| {
                        held.used == *used && held.asker == asker && (held.marks != 0) == marked
                    })
                })
                && room.by_name.iter().all(|(name, offset)| {
                    self.by_offset
                        .get(offset)
                        .is_some_and(|held| Arc::ptr_eq(&held.name, name))
                })
        };
        let share = (self.capacity / PARTS).max(1);
        let chains: usize = self.rooms.values().map(|room| room.by_use.len()).sum();
        chains <= self.capacity
            && self.b_len() <= self.capacity_b
            && chains + self.b_len() == self.by_offset.len()
            && agrees(&self.room_b, None, true)
            && self.rooms.iter().all(|(&asker, room)| {
                !room.by_use.is_empty()
                    && (asker.is_none() || room.by_use.len() <= share)
                    && agrees(room, asker, false)
            })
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
        let b =
            |map: &mut StandIns, name: &str| map.address_b(name).unwrap_or(Ipv4Addr::UNSPECIFIED);
        // A stand-in of the chain's alone is no provider's: nothing is pinned.
        let chained = map.address("dns.example");
        map.pin(IpAddr::V4(chained));
        assert_eq!(map.pinned, None);
        let provider = b(&mut map, "dns.example");
        assert_ne!(provider, chained, "B's is not the chain's");
        map.pin(IpAddr::V4(provider));
        for i in 0..3 {
            let _ = map.address(&format!("chained{i}.example"));
            assert!(map.address_b(&format!("unnamed{i}.example")).is_some());
            assert!(map.consistent());
        }
        // Read by the name's own index, which leaves its use as it was.
        assert_eq!(map.last_use("dns.example"), Some(Duration::ZERO));
        assert_eq!(map.last_use("unnamed2.example"), Some(Duration::ZERO));
        assert_eq!((map.len(), map.b_len()), (4, 2));
        map.forget_all_but(|_| false);
        assert_eq!(map.len(), 1);
        assert_eq!(
            map.name(IpAddr::V4(provider)).as_deref(),
            Some("dns.example")
        );
        // One the map does not hold pins nothing, and leaves the one pinned.
        map.pin(IpAddr::V4(Ipv4Addr::new(192, 0, 2, 1)));
        let next = b(&mut map, "next.example");
        map.pin(IpAddr::V4(next));
        map.forget_all_but(|_| false);
        assert_eq!(map.name(IpAddr::V4(provider)), None);
        assert_eq!(map.name(IpAddr::V4(next)).as_deref(), Some("next.example"));
        // Let go only where it is all the room holds; what is let go pins nothing after.
        let mut one = StandIns::with_capacity(1);
        let old = b(&mut one, "dns.example");
        one.pin(IpAddr::V4(old));
        let _ = one.address("chained.example");
        assert!(
            one.pinned.is_some(),
            "the chain's names never take its place"
        );
        let _ = b(&mut one, "new.example");
        assert_eq!(one.pinned, None);
        one.pin(IpAddr::V4(old));
        assert_eq!(one.pinned, None, "a stand-in the map let go");
        one.forget_all_but(|_| false);
        assert!(one.is_empty());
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
        assert_ne!(a, b);
        assert!(is_stand_in(IpAddr::V4(a)) && is_stand_in(IpAddr::V4(b)));
        assert_eq!(map.address("example.com"), a);
        assert_eq!(map.name(IpAddr::V4(b)), Some("example.org".into()));
        let mapped = IpAddr::V6(a.to_ipv6_mapped());
        assert_eq!(map.name(mapped), Some("example.com".into()));
        // The range's first address is given to no name.
        assert_eq!(map.name(IpAddr::V4(Ipv4Addr::new(198, 18, 0, 0))), None);
        assert_eq!(map.len(), 2);
    }

    const ONE: Option<u32> = Some(10_300);
    const OTHER: Option<u32> = Some(10_301);

    /// Each app has a stand-in of its own for a name, which is told to it alone: by a reverse lookup, and by a connection.
    /// One of a lookup that Android named no app for is told to nobody, and any app's connection goes to its name.
    #[test]
    fn a_name_is_told_only_to_an_app_that_looked_it_up() {
        let mut map = StandIns::default();
        let clinic = map.address_for("clinic.example", ONE);
        let others = map.address_for("clinic.example", OTHER);
        let nobodys = map.address("clinic.example");
        assert!(clinic != others && clinic != nobodys && others != nobodys);
        assert_eq!(map.address_for("clinic.example", ONE), clinic);
        assert_eq!(map.len(), 3);
        let told = |map: &mut StandIns, address: Ipv4Addr, uid| {
            let mapped = IpAddr::V6(address.to_ipv6_mapped());
            let by_connection = map.name_for(IpAddr::V4(address), uid).is_some();
            assert_eq!(map.name_for(mapped, uid).is_some(), by_connection);
            (map.reverse(address, uid).is_some(), by_connection)
        };
        for (address, uid, wanted) in [
            (clinic, ONE, (true, true)),
            (clinic, OTHER, (false, false)),
            (clinic, None, (false, false)),
            (others, ONE, (false, false)),
            (others, OTHER, (true, true)),
            (nobodys, ONE, (false, true)),
            (nobodys, None, (false, true)),
        ] {
            assert!(map.holds(IpAddr::V4(address)));
            assert_eq!(told(&mut map, address, uid), wanted, "{address} {uid:?}");
        }
        assert_eq!(map.reverse(clinic, ONE).as_deref(), Some("clinic.example"));
        // One no name has, and one outside the range, are told to nobody.
        for address in [Ipv4Addr::new(198, 18, 0, 0), Ipv4Addr::new(192, 0, 2, 1)] {
            assert!(!map.holds(IpAddr::V4(address)));
            assert_eq!(told(&mut map, address, ONE), (false, false));
            assert_eq!(told(&mut map, address, None), (false, false));
        }
    }

    /// An app that fills the map with names of its own takes no other's, and what it loses does not say whether another
    /// app had looked up a name it then asks for, nor when another looks one up.
    #[test]
    fn a_flood_takes_and_tells_nothing_of_the_others_names() {
        for looked_up in [false, true] {
            let mut map = StandIns::with_capacity(64);
            let others: Vec<Ipv4Addr> = (0..16)
                .map(|i| map.address_for(&format!("n{i}.example"), OTHER))
                .collect();
            if looked_up {
                let _ = map.address_for("clinic.example", OTHER);
            }
            let own: Vec<Ipv4Addr> = (0..100)
                .map(|i| map.address_for(&format!("made-up{i}.example"), ONE))
                .collect();
            let left = |map: &StandIns| {
                own.iter()
                    .filter(|a| map.reverse(**a, ONE).is_some())
                    .count()
            };
            assert_eq!(left(&map), 16, "its share, a quarter");
            let _ = map.address_for("clinic.example", ONE);
            assert_eq!(
                left(&map),
                15,
                "one gives way, looked up before: {looked_up}"
            );
            let _ = map.address_for("new.example", OTHER);
            assert_eq!(left(&map), 15, "none for another app's new name");
            let kept = others.iter().filter(|a| map.reverse(**a, OTHER).is_some());
            // Of the other's, its own share alone took any.
            assert_eq!(kept.count(), if looked_up { 14 } else { 15 });
        }
    }

    /// A full map costs those that hold the most of it, the oldest name of theirs first.
    #[test]
    fn a_full_map_costs_the_app_that_holds_the_most() {
        let mut map = StandIns::with_capacity(8);
        let one = map.address_for("one.example", ONE);
        let nobodys: Vec<Ipv4Addr> = (0..7)
            .map(|i| map.address(&format!("n{i}.example")))
            .collect();
        let two = map.address_for("two.example", OTHER);
        assert_eq!(map.len(), 8);
        for (address, held) in [
            (one, true),
            (two, true),
            (nobodys[0], false),
            (nobodys[1], true),
        ] {
            assert_eq!(map.holds(IpAddr::V4(address)), held, "{address}");
        }
    }

    /// An app that takes the whole range, one name after another, does not learn from the order of the addresses when another
    /// app looked up a name of its choosing: the name's stand-in is one of its own, given when it asked, and the addresses
    /// it was given between come again in another order.
    #[test]
    fn a_walk_of_the_range_tells_no_name_and_no_time() {
        let mut map = StandIns::default();
        let mut markers = Vec::new();
        let mut others = None;
        // More than can come again in the same order by chance.
        for i in 0..16 {
            markers.push(map.address_for(&format!("marker{i}.example"), ONE));
            if i == 7 {
                others = Some(map.address_for("clinic.example", OTHER));
            }
        }
        let clinic = map.address_for("clinic.example", ONE);
        assert_ne!(Some(clinic), others);
        let walk: HashMap<Ipv4Addr, u32> = (0..SIZE + HALF)
            .map(|i| (map.address_for(&format!("made-up{i}.example"), ONE), i))
            .collect();
        let seen: Vec<u32> = markers
            .iter()
            .filter_map(|a| walk.get(a))
            .copied()
            .collect();
        assert_eq!(seen.len(), markers.len(), "each came again");
        assert!(!seen.is_sorted(), "in the order they were given in");
        assert_eq!(
            map.reverse(others.unwrap_or(clinic), OTHER).as_deref(),
            Some("clinic.example")
        );
    }

    /// What outlives a clear says nothing of another app's open flow: only the stand-in the flow is open to stays.
    #[test]
    fn a_clear_tells_an_app_nothing_of_anothers_open_flow() {
        let mut map = StandIns::default();
        let open = map.address_for("clinic.example", OTHER);
        let asked = map.address_for("clinic.example", ONE);
        map.forget_all_but(|address| address == open);
        assert_eq!(map.reverse(asked, ONE), None);
        assert_eq!(map.reverse(open, OTHER).as_deref(), Some("clinic.example"));
        assert_eq!(map.len(), 1);
        map.forget_all_but(|_| false);
        assert!(map.is_empty() && map.rooms.is_empty());
    }

    /// Neither a reverse lookup of a stand-in nor another app's connection to it is a use of its name, so that repeating
    /// one keeps no name held; the app's own connection is.
    #[test]
    fn a_name_is_not_used_by_asking_for_it_back() {
        // Two names to an app.
        let mut map = StandIns::with_capacity(8);
        let a = map.address_for("a.example", ONE);
        let b = map.address_for("b.example", ONE);
        assert_eq!(map.reverse(a, ONE).as_deref(), Some("a.example"));
        assert_eq!(map.name_for(IpAddr::V4(a), OTHER), None);
        let _ = map.address_for("c.example", ONE);
        assert!(!map.holds(IpAddr::V4(a)), "a, looked up first, went");
        assert_eq!(
            map.name_for(IpAddr::V4(b), ONE).as_deref(),
            Some("b.example")
        );
        let _ = map.address_for("d.example", ONE);
        assert!(map.holds(IpAddr::V4(b)), "b, connected to since c came");
    }

    /// BH8's review, M5: a reverse lookup names a stand-in and is no use of it, so that repeating it keeps no name held.
    #[test]
    fn a_reverse_lookup_is_no_use_of_a_name() {
        // Two names to an app.
        let mut map = StandIns::with_capacity(8);
        let a = map.address_for("a.example", ONE);
        let _ = map.address_for("b.example", ONE);
        assert_eq!(map.reverse(a, ONE).as_deref(), Some("a.example"));
        let _ = map.address_for("c.example", ONE);
        assert_eq!(map.reverse(a, ONE), None, "a, looked up first, gave way");
        assert_eq!(map.reverse(Ipv4Addr::new(192, 0, 2, 1), ONE), None);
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

    /// Each half of the range is given whole, but for the range's end in it, before the other, and in another order each
    /// time: an address does not come again before a half's others, and one app that takes them all learns no order.
    #[test]
    fn hands_out_the_halves_in_turn_each_time_in_another_order() {
        let mut map = StandIns::with_capacity(1);
        let mut half = || -> Vec<u32> {
            (0..HALF - 1)
                .map(|i| u32::from(map.address(&format!("n{i}.example"))) - BASE)
                .collect()
        };
        let halves = [half(), half(), half()];
        let of = |given: &[u32]| given[0] / HALF;
        for given in &halves {
            let once: std::collections::HashSet<_> = given.iter().collect();
            assert_eq!(once.len(), given.len(), "one came twice");
            assert!(given.iter().all(|offset| offset / HALF == of(given)));
            assert!(!once.contains(&0) && !once.contains(&(SIZE - 1)));
        }
        assert_ne!(of(&halves[0]), of(&halves[1]));
        assert_eq!(of(&halves[0]), of(&halves[2]));
        assert_ne!(halves[0], halves[2], "the same order again");
    }

    /// The whole range is given once, but for its two ends, before any address comes again.
    #[test]
    fn hands_out_the_whole_range_once_and_skips_its_ends() {
        let mut map = StandIns::with_capacity(1);
        let mut given = std::collections::HashSet::new();
        for i in 0..SIZE - 2 {
            let address = map.address(&format!("n{i}.example"));
            assert!(is_stand_in(IpAddr::V4(address)));
            assert!(given.insert(address), "{address} came again after {i}");
        }
        for end in [
            Ipv4Addr::new(198, 18, 0, 0),
            Ipv4Addr::new(198, 19, 255, 255),
        ] {
            assert!(!given.contains(&end), "{end}");
        }
        // Then each comes again.
        assert!(given.contains(&map.address("again.example")));
    }

    /// BH8's review, C1 and m2: an address tells neither the next one nor another run's. Two maps give one name different addresses, and neither
    /// gives its addresses in a row or by one step. Each could happen by chance once in 131,070 tries or less often, and
    /// here must happen for eight names at once.
    #[test]
    fn addresses_come_in_an_order_of_each_run() {
        let names: Vec<String> = (0..8).map(|i| format!("n{i}.example")).collect();
        let run = || {
            let mut map = StandIns::default();
            let given: Vec<u32> = names.iter().map(|n| u32::from(map.address(n))).collect();
            given
        };
        let (one, other) = (run(), run());
        assert_ne!(one, other, "two runs give the same addresses");
        for given in [&one, &other] {
            let steps: Vec<u32> = given.windows(2).map(|w| w[1].wrapping_sub(w[0])).collect();
            assert!(
                steps.iter().any(|step| *step != steps[0]),
                "one step leads from each address to the next: {given:?}"
            );
            assert_ne!(given[0], BASE + 1, "from the range's start: {given:?}");
        }
    }

    /// The order's places and offsets go both ways, over a whole half of the range.
    #[cfg(feature = "standins-b")]
    #[test]
    fn the_orders_places_go_both_ways() {
        let order = Order::new();
        for at in 0..HALF {
            let offset = order.offset(at);
            assert!(offset < HALF);
            assert_eq!(order.place(offset), at);
        }
    }

    /// Option B's prototype: the map knows a stand-in it gave once, held or let go, from one it never gave.
    #[cfg(feature = "standins-b")]
    #[test]
    fn knows_the_stand_ins_it_gave() {
        let mut map = StandIns::with_capacity(1);
        let gone = map.address("gone.example");
        let held = map.address("held.example");
        for (address, holds) in [(gone, false), (held, true)] {
            assert_eq!(map.holds(IpAddr::V4(address)), holds);
            assert!(map.once_given(IpAddr::V4(address)));
        }
        let given = (0..SIZE)
            .filter(|&offset| map.once_given(IpAddr::V4(StandIns::at(offset))))
            .count();
        assert_eq!(given, 2, "of the whole range");
        assert!(!map.once_given(IpAddr::V4(Ipv4Addr::new(192, 0, 2, 1))));
    }

    /// Option B's prototype: the map still knows them once a half of the range was taken whole, and the other, each time in
    /// another order.
    #[cfg(feature = "standins-b")]
    #[test]
    fn knows_the_stand_ins_it_gave_half_after_half() {
        let mut map = StandIns::with_capacity(1);
        let mut given = std::collections::HashSet::new();
        let known = |map: &StandIns| {
            (0..SIZE)
                .map(|offset| IpAddr::V4(StandIns::at(offset)))
                .filter(|&ip| map.once_given(ip))
                .collect::<std::collections::HashSet<_>>()
        };
        // Into the second half, and into the third, which gives the first's addresses again.
        for (names, all) in [(HALF + 5, false), (HALF, true)] {
            for i in 0..names {
                given.insert(IpAddr::V4(map.address(&format!("n{i}-{all}.example"))));
            }
            assert_eq!(known(&map), given);
            assert_eq!(given.len() == SIZE as usize - 2, all);
        }
    }

    /// Option B's stand-ins are no app's own (the review of `names-reverse`, M3): any app's connection to one goes to its
    /// name, whichever lookup was given it, a chained app's too, while a reverse lookup of one names it to nobody (BH8's
    /// review, C1); and an app's own stand-in for the same name stays its own.
    #[cfg(feature = "standins-b")]
    #[test]
    fn bs_stand_ins_are_reached_by_any_app_and_told_to_none() {
        let mut map = StandIns::default();
        let of_one = map.address_for("clinic.example", ONE);
        for given in [
            map.address_b("clinic.example"),
            map.address_own("own.example", None),
            map.address_own("tool.example", ONE),
        ] {
            let given = given.unwrap_or(Ipv4Addr::UNSPECIFIED);
            assert!(map.is_b(IpAddr::V4(given)) && given != of_one);
            for uid in [ONE, OTHER, None] {
                assert!(map.name_for(IpAddr::V4(given), uid).is_some(), "{uid:?}");
                assert_eq!(map.reverse(given, uid), None, "{uid:?}");
            }
        }
        assert_eq!(map.name_for(IpAddr::V4(of_one), OTHER), None);
        assert_eq!(map.address_for("clinic.example", ONE), of_one);
        assert_eq!((map.len(), map.b_len()), (4, 3));
        assert!(map.consistent());
    }

    /// BH8's review, M5: option B's names and the chain's have a room each. A flood of either takes nothing of the other's:
    /// the chain's oldest gives way to a new name at once, whatever B's room holds, and B's names stay.
    #[cfg(feature = "standins-b")]
    #[test]
    fn neither_room_takes_from_the_other() {
        let (mut map, _seconds) = on_a_clock(2);
        let mut chained = Vec::new();
        for i in 0..2 {
            chained.push(IpAddr::V4(map.address(&format!("chained{i}.example"))));
            assert!(map.address_b(&format!("unnamed{i}.example")).is_some());
        }
        assert_eq!((map.len(), map.b_len()), (4, 2));
        assert_eq!(map.address_b("more.example"), None, "B's names are young");
        chained.push(IpAddr::V4(map.address("chained2.example")));
        assert!(!map.holds(chained[0]), "the chain's oldest");
        assert!(map.holds(chained[1]));
        assert!(map.last_use("unnamed0.example").is_some());
        // A name of the chain's looked up by B's way needs a place in B's room, and keeps its own meanwhile.
        assert_eq!(map.address_b("chained2.example"), None);
        assert!(map.holds(chained[2]));
        assert_eq!((map.len(), map.b_len()), (4, 2));
        // A name of B's that a chained app asks for has a stand-in of the app's own, in its room.
        let own = IpAddr::V4(map.address_for("unnamed1.example", ONE));
        assert!(!map.is_b(own) && !map.holds(chained[1]));
        assert!(map.last_use("unnamed1.example").is_some());
        assert_eq!((map.len(), map.b_len()), (4, 2));
        assert!(map.consistent());
    }

    /// BH8's review, M5: one zone's young names fill its share of option B's room and no more, so that another zone's are
    /// still taken; once its oldest is past the floor, that one gives way, and no other zone's.
    #[cfg(feature = "standins-b")]
    #[test]
    fn a_zone_fills_its_share_and_no_more() {
        use std::sync::atomic::Ordering;
        let (mut map, seconds) = on_a_clock(CAPACITY);
        assert!(map.address_b("first.example.org").is_some());
        for i in 0..SHARE {
            assert!(
                map.address_b(&format!("n{i}.of.wild.example")).is_some(),
                "{i}"
            );
        }
        assert_eq!(map.address_b("more.wild.example"), None, "at its share");
        assert!(map.address_b("n0.of.wild.example").is_some(), "one held");
        assert!(map.address_b("www.example.org").is_some(), "another zone's");
        seconds.store(FLOOR.as_secs(), Ordering::Relaxed);
        assert!(map.address_b("more.wild.example").is_some());
        assert_eq!(map.last_use("n1.of.wild.example"), None, "its oldest went");
        assert!(map.last_use("first.example.org").is_some());
        assert_eq!(map.b_len(), SHARE + 2);
        assert!(map.consistent());
        assert_eq!(zone("a.b.example"), "b.example");
        assert_eq!(zone("b.example"), "b.example");
        assert_eq!(zone("example"), "example");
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
        let a = map.address_b("a.example");
        at(10);
        let chained = map.address("b.example");
        assert!(!map.is_b(IpAddr::V4(chained)));
        let b = map.address_b("b.example");
        assert!(a.is_some() && b.is_some());
        assert!(map.is_b(IpAddr::V4(a.unwrap_or(Ipv4Addr::UNSPECIFIED))));
        assert!(map.is_b(IpAddr::V4(b.unwrap_or(Ipv4Addr::UNSPECIFIED))));
        assert!(!map.is_b(IpAddr::V4(chained)), "the chain's own stays");
        at(60);
        assert_eq!(
            map.address_b("c.example"),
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
        assert!(map.address_b("c.example").is_some());
        assert_eq!(map.last_use("a.example"), None, "the oldest went");
        assert!(map.last_use("b.example").is_some());
        let _ = map.address("b.example");
        assert!(
            map.is_b(IpAddr::V4(b.unwrap_or(Ipv4Addr::UNSPECIFIED))),
            "a mark once set stays"
        );
        assert_eq!(map.b_len(), 2);
        assert!(map.consistent());
        // ADR 0038's own path lets the oldest of its own go whatever its age.
        at(122);
        let three = ["d.example", "e.example", "f.example"].map(|name| map.address(name));
        assert_eq!((map.len(), map.b_len()), (4, 2));
        assert_eq!(
            three.map(|address| map.holds(IpAddr::V4(address))),
            [false, true, true]
        );
        assert!(map.consistent());
    }

    /// Option B's prototype: with no clock, as the tests' maps and main's, there is no floor; and ADR 0047's clear
    /// drops B's names as it drops the chain's, but for the open flows'.
    #[cfg(feature = "standins-b")]
    #[test]
    fn without_a_clock_there_is_no_floor_and_a_clear_drops_bs_names() {
        let mut map = StandIns::with_capacity(1);
        assert!(map.address_b("a.example").is_some());
        assert!(map.address_b("b.example").is_some());
        assert_eq!(map.last_use("a.example"), None);
        let (mut map, _seconds) = on_a_clock(4);
        let open = map
            .address_b("open.example")
            .unwrap_or(Ipv4Addr::UNSPECIFIED);
        let _ = map.address_b("gone.example");
        let _ = map.address("chained.example");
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
        let unnamed = at(map.address_b("unnamed.example"));
        let own = at(map.address_own("own.example", None));
        let tool = at(map.address_own("tool.example", Some(10_200)));
        let chained = IpAddr::V4(map.address("chained.example"));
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
        let _ = map.address("tool.example");
        assert_eq!(map.given(tool), given(false, true, Some(10_201)));
        let _ = map.address_b("own.example");
        assert_eq!(map.given(own), given(true, true, None), "the marks add up");
        let beside = at(map.address_own("chained.example", None));
        assert_eq!(map.given(beside), given(false, true, None));
        assert_eq!(
            map.given(chained),
            Given::default(),
            "the chain's own stays"
        );
        assert_eq!(map.b_len(), 4);
        assert_eq!(
            map.given(at(Some(Ipv4Addr::new(198, 18, 0, 0)))),
            Given::default()
        );
        assert_eq!(map.given(IpAddr::V6(own_v6(own))), given(true, true, None));
        assert!(map.consistent());
        // On 64-bit phones and emulators, the lab's.
        if cfg!(target_pointer_width = "64") {
            assert_eq!(
                std::mem::size_of::<Held>(),
                std::mem::size_of::<(Arc<str>, Option<u32>, u64, Duration, bool)>(),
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
