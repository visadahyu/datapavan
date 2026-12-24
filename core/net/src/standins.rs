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

use std::collections::{BTreeMap, HashMap};
use std::hash::{BuildHasher, RandomState};
use std::net::{IpAddr, Ipv4Addr};
use std::sync::Arc;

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
}

/// What the map holds of a stand-in.
#[derive(Debug)]
struct Held {
    /// The name, the same allocation that its [`Room`] keys it by.
    name: Arc<str>,
    /// The app that looked it up, by UID; none for a lookup of which Android named no app, which may be any app's.
    asker: Option<u32>,
    /// Its last use in the map's own order.
    used: u64,
}

/// The names one app looked up, or those of the lookups of which Android named no app.
#[derive(Debug)]
struct Room {
    by_name: HashMap<Arc<str>, u32>,
    /// Their offsets by last use, oldest first.
    by_use: BTreeMap<u64, u32>,
}

/// Names and their stand-in addresses, each app's its own.
#[derive(Debug)]
pub struct StandIns {
    capacity: usize,
    /// The names by who looked them up; no room is empty.
    rooms: HashMap<Option<u32>, Room>,
    /// Each held offset into the range.
    by_offset: HashMap<u32, Held>,
    clock: u64,
    /// The order of the half whose addresses are taken now, that half's first offset, and the next place of the order.
    order: Order,
    half: u32,
    place: u32,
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
        if self.by_offset.len() >= self.capacity {
            self.let_the_fullest_give_way();
        }
        let offset = self.next_free();
        self.clock += 1;
        let (name, used): (Arc<str>, u64) = (Arc::from(name), self.clock);
        let room = self.rooms.entry(uid).or_insert_with(|| Room {
            by_name: crate::map(),
            by_use: BTreeMap::new(),
        });
        room.by_name.insert(Arc::clone(&name), offset);
        room.by_use.insert(used, offset);
        let asker = uid;
        self.by_offset.insert(offset, Held { name, asker, used });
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
    /// of a lookup of which Android named no app, which may have been that app's. A connection Android names no app for
    /// goes to these last alone: there are such only once Android is asked no more whose flows are (ADR 0066).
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
        let Some(held) = self.by_offset.get_mut(&offset) else {
            return;
        };
        self.clock += 1;
        let before = std::mem::replace(&mut held.used, self.clock);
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

#[cfg(test)]
mod tests {
    use super::*;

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

    /// An address tells neither the next one nor another run's. Two maps give one name different addresses, and neither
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

    #[test]
    fn knows_the_range() {
        assert!(is_stand_in(IpAddr::V4(Ipv4Addr::new(198, 18, 0, 0))));
        assert!(is_stand_in(IpAddr::V4(Ipv4Addr::new(198, 19, 255, 255))));
        assert!(!is_stand_in(IpAddr::V4(Ipv4Addr::new(198, 20, 0, 0))));
        assert!(!is_stand_in(IpAddr::V4(Ipv4Addr::new(198, 17, 255, 255))));
        assert!(!is_stand_in(IpAddr::V6(std::net::Ipv6Addr::LOCALHOST)));
    }
}
