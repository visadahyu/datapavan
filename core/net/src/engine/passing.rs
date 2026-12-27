//! What passes through an app (ADR 0061, decision 5): in the last [`WINDOW`] minutes, how many places it had connections to, how
//! much of what arrived on one of them was followed at once by something leaving on another to elsewhere, and how many kinds of
//! first hello its open connections had sent at one time. An app that carries other people's traffic is expected to have much of all
//! three; nobody has measured one here.
//!
//! **Counted, and no more.** Which numbers would make a flag is open until ordinary apps and such apps were both measured, so
//! nothing here calls an app anything, and nothing reads these numbers in a release: they are not shown, logged or handed to the
//! network part's Kotlin side. The lab's build writes them beside the lines of `lab-kept`.
//!
//! **The rule** is the one the lab registered before its first session, in its primary form (`scripts/real-apps/features.py`):
//! - a **burst** is what one connection carries one way with no gap longer than [`GAP`] ms, and counts from [`LEAST`] bytes on;
//! - a burst that arrived was **passed on** where a burst left on another connection of the app, to another place, at most
//!   [`MATCH`] ms after it began or after it ended. Each that arrived, in the order of their beginnings, takes the earliest that
//!   left and that none took;
//! - two **places** are two sites where both connections have a name, else two networks, a /24 or a /48.
//!
//! `scripts/real-apps/passing_cases.py` makes cases of that rule by the lab's own code, which this one must answer alike
//! (`testdata/passing-cases.txt`). It differs in what a phone can hold: its window is of whole minutes; a burst that takes longer
//! than [`DELAY`] ms to reach [`LEAST`] bytes is seen too late for one that began after it; past [`BURSTS`] waiting the oldest is
//! counted as it stands; a site is told without the list of public suffixes ([`site`]); a connection's place is counted at its
//! first answer or its end, when its name is known, and that of one through a proxy of the app's own is the proxy.
//!
//! **What is kept,** in memory alone, 2.2 KB an app at the most: numbers by minute, and of each place three bytes of a hash. Its
//! key is random, of one app alone, and goes when the app has had no connection for [`WINDOW`] minutes. So no name or address can
//! be read here, only one be tried by whoever has the key too, nor can two apps be seen to have had the same. A hello's code
//! ([`crate::tls::code`]) is hashed with that key too, and is kept with its connection alone, while that is open. Of a connection
//! whose destination stays out of the log the place is counted as any other's: a number says of none where it was. Nothing is
//! counted of a connection that the user's own circumvention tool begins once it is known as one, since it passes other apps'
//! traffic on by its nature, nor of traffic Android named no app for.
//!
//! [`super::Engine::clear_activity`] forgets the numbers, the places and the codes, those of open connections too; an app's key
//! stays while it has a connection open, whose place would not be known again without it. The next engine goes on with all of it
//! ([`super::counted::Counted`], which holds it). A clock set back empties it.

#![deny(
    clippy::arithmetic_side_effects,
    clippy::indexing_slicing,
    clippy::string_slice,
    clippy::unreachable
)]

use std::hash::{BuildHasher, RandomState};
use std::net::IpAddr;
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, AtomicU32, AtomicU64, Ordering};

/// The minutes counted: the one that runs and those before it.
pub(super) const WINDOW: u32 = 15;
/// The longest gap in a burst, in milliseconds.
const GAP: u32 = 20;
/// The bytes of the app's that a burst has at least.
const LEAST: u32 = 1_024;
/// How long after a burst's beginning or its end one that left still followed it, in milliseconds.
const MATCH: u32 = 50;
/// How long after its beginning a burst is looked at, in milliseconds: one that began before it is known by then.
const DELAY: u32 = 100;
/// The places kept of an app at the most; past it the one reached the longest ago goes, and the number stays.
const PLACES: usize = 256;
/// The bursts of an app that wait to be looked at, at the most.
const BURSTS: usize = 32;
/// The kinds of hello told apart at one time, at the most.
const HELLOS: usize = 16;

/// Which way bytes went.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(super) enum Way {
    /// The app sent them.
    Left,
    /// The app received them.
    Arrived,
}

/// The latest burst one way: when it began, by the wall clock's milliseconds in 32 bits, how long it has gone on, and its bytes; none
/// where it has none. Held in one number, so that a count reads one and writes one at the most: its latest moment in the high 32 bits,
/// then its length in 20 and its bytes in 12, held at their end. One longer than its 20 bits, 17 minutes, ends there.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
struct Burst {
    start: u32,
    length: u32,
    bytes: u32,
}

const LONGEST: u32 = 0xf_ffff;
const MOST: u32 = 0xfff;

impl Burst {
    fn read(held: u64) -> Self {
        let rest = low(held);
        let length = rest >> 12;
        Self {
            start: low(held >> 32).wrapping_sub(length),
            length,
            bytes: rest & MOST,
        }
    }

    fn held(self) -> u64 {
        u64::from(self.last()) << 32 | u64::from(self.length << 12 | self.bytes)
    }

    /// The burst after `bytes` more at `now`: this one, or a new one after a gap, or after a clock set back.
    fn and(self, now: u32, bytes: usize) -> Self {
        let more = u32::try_from(bytes).unwrap_or(MOST).min(MOST);
        if self.goes_on(now) {
            Self {
                start: self.start,
                length: now.wrapping_sub(self.start),
                bytes: self.bytes.saturating_add(more).min(MOST),
            }
        } else {
            Self {
                start: now,
                length: 0,
                bytes: more,
            }
        }
    }

    fn last(self) -> u32 {
        self.start.wrapping_add(self.length)
    }

    /// Whether what comes at `now` is still of it.
    fn goes_on(self, now: u32) -> bool {
        self.bytes > 0
            && now.wrapping_sub(self.last()) <= GAP
            && now.wrapping_sub(self.start) <= LONGEST
    }

    fn counts(self) -> bool {
        self.bytes >= LEAST
    }
}

/// One connection: its latest burst each way, the hash of its place, and its first hello's code.
#[derive(Debug, Default)]
pub(super) struct Line {
    left: AtomicU64,
    arrived: AtomicU64,
    /// Its name's site in the high 32 bits, its address's network in the low ones ([`Passing::place`]); 0 where there is none.
    place: AtomicU64,
    /// 0 for none.
    hello: AtomicU32,
    /// Whether its place is counted.
    counted: AtomicBool,
}

/// What a count on a connection changed that its app is told: the burst that ended, if it had [`LEAST`] bytes; the one that has
/// them now; and whether it is the first answer.
#[derive(Clone, Copy, Debug)]
pub(super) struct Turn {
    ended: Option<Burst>,
    filled: Option<Burst>,
    first: bool,
}

impl Line {
    fn burst(&self, way: Way) -> &AtomicU64 {
        match way {
            Way::Left => &self.left,
            Way::Arrived => &self.arrived,
        }
    }

    /// Counts `bytes` one way at `now`, in milliseconds by the wall clock. What it changed that its app is told, seldom anything.
    /// Most counts come in the same millisecond as the one before, in a burst that has its [`LEAST`] bytes: they change nothing, and
    /// cost one load and two comparisons.
    #[inline]
    pub(super) fn count(&self, now: u64, bytes: usize, way: Way) -> Option<Turn> {
        let held = self.burst(way).load(Ordering::Relaxed);
        if held >> 32 == now & u64::from(u32::MAX) && held & u64::from(MOST) >= u64::from(LEAST) {
            return None;
        }
        self.changes(low(now), bytes, way)
    }

    /// A count that is not of those: one load and one store, since every count is made on the engine's thread.
    #[inline(never)]
    fn changes(&self, now: u32, bytes: usize, way: Way) -> Option<Turn> {
        let at = self.burst(way);
        let was = Burst::read(at.load(Ordering::Relaxed));
        let is = was.and(now, bytes);
        at.store(is.held(), Ordering::Relaxed);
        if was.goes_on(now) && was.counts() == is.counts() {
            return None;
        }
        let goes_on = was.goes_on(now);
        let turn = Turn {
            ended: Some(was).filter(|was| was.counts() && !goes_on),
            filled: Some(is).filter(|is| is.counts()),
            first: way == Way::Arrived && was.bytes == 0,
        };
        (turn.ended.is_some() || turn.filled.is_some() || turn.first).then_some(turn)
    }

    /// Whether another connection goes elsewhere: to another site, where both have a name, else to another network. Not where
    /// neither can be told.
    fn elsewhere(&self, other: &Self) -> bool {
        let [a, b] = [self, other].map(|line| line.place.load(Ordering::Relaxed));
        if a >> 32 != 0 && b >> 32 != 0 {
            return a >> 32 != b >> 32;
        }
        let [a, b] = [a, b].map(|place| place & u64::from(u32::MAX));
        a != 0 && b != 0 && a != b
    }

    /// Forgets the code of its hello: the counts it stood in are forgotten too.
    pub(super) fn forgets(&self) {
        self.hello.store(0, Ordering::Relaxed);
    }
}

/// The low 32 bits: of the wall clock's milliseconds, since all times here are compared by what lies between them, which wraps;
/// and of a hash.
fn low(of: u64) -> u32 {
    u32::try_from(of & u64::from(u32::MAX)).unwrap_or(0)
}

/// A burst with [`LEAST`] bytes that waits to be looked at.
#[derive(Debug)]
struct Waiting {
    start: u32,
    /// When it ended, once its connection began another.
    end: Option<u32>,
    way: Way,
    line: Arc<Line>,
}

impl Waiting {
    /// When it ended, or up to when it goes on: that is at most [`GAP`] ms ago, so that nothing looked at, [`DELAY`] ms old, began
    /// after it.
    fn ended(&self) -> Option<u32> {
        self.end.or_else(|| {
            let is = Burst::read(self.line.burst(self.way).load(Ordering::Relaxed));
            (is.start == self.start).then(|| is.last())
        })
    }

    /// Whether this one, which left, followed `arrived`, which ended at `end` ([`Waiting::ended`]).
    fn follows(&self, arrived: &Self, end: Option<u32>) -> bool {
        let after = |at: u32| self.start.wrapping_sub(at) <= MATCH;
        (after(arrived.start) || end.is_some_and(after))
            && !Arc::ptr_eq(&self.line, &arrived.line)
            && self.line.elsewhere(&arrived.line)
    }

    /// Whether it began [`DELAY`] ms ago or longer.
    fn ripe(&self, now: u32) -> bool {
        now.wrapping_sub(self.start) >= DELAY
    }
}

/// One minute's numbers: the bursts that arrived, how many of them were passed on, and the most kinds of hello at one time.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
struct Minute {
    arrived: u16,
    passed: u16,
    hellos: u16,
}

/// The numbers of the last [`WINDOW`] minutes.
#[cfg(any(test, feature = "lab-trace"))]
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub(super) struct Through {
    pub(super) places: usize,
    pub(super) arrived: u32,
    pub(super) passed: u32,
    pub(super) hellos: u16,
}

/// One app's.
#[derive(Debug)]
pub(super) struct Passing {
    keys: RandomState,
    /// The minute that runs, since 1970.
    minute: u32,
    /// The minutes counted, each at its number's rest by [`WINDOW`].
    minutes: [Minute; WINDOW as usize],
    /// Each place reached: 24 bits of its hash, and the last 8 of the minute it was reached in last.
    places: Vec<u32>,
    /// The codes of the open connections' hellos, each with how many connections have it.
    hellos: Vec<(u32, u32)>,
    /// In the order of their beginnings.
    bursts: Vec<Waiting>,
    /// The minute of the lab's last line.
    #[cfg(feature = "lab-trace")]
    told: u32,
}

impl Default for Passing {
    fn default() -> Self {
        Self::with(crate::keys())
    }
}

impl Passing {
    fn with(keys: RandomState) -> Self {
        Self {
            keys,
            minute: 0,
            minutes: [Minute::default(); WINDOW as usize],
            places: Vec::new(),
            hellos: Vec::new(),
            bursts: Vec::new(),
            #[cfg(feature = "lab-trace")]
            told: 0,
        }
    }

    /// Forgets everything counted, and goes on with the key, by which the connections still open know their places.
    pub(super) fn clear(&mut self) {
        *self = Self::with(self.keys.clone());
    }

    /// Whether nothing counted is left, of an app with no connection open, and so with no hello's code.
    pub(super) fn is_empty(&self) -> bool {
        self.places.is_empty()
            && self.bursts.is_empty()
            && self.minutes.iter().all(|m| *m == Minute::default())
    }

    /// A hash of `of` with the app's key, never 0.
    fn hash(&self, of: &[u8]) -> u32 {
        low(self.keys.hash_one(of)).max(1)
    }

    /// The place of a connection to `address`, named `name` by a DNS answer or by its hello, as its [`Line`] has it. An address
    /// that the engine made up for a name is of no network.
    fn place(&self, name: Option<&str>, address: IpAddr) -> u64 {
        let network = match address.to_canonical() {
            made_up if crate::standins::is_stand_in(made_up) => 0,
            IpAddr::V4(v4) => self.hash(&(u32::from(v4) >> 8).to_le_bytes()),
            IpAddr::V6(v6) => self.hash(&(u128::from(v6) >> 80).to_le_bytes()),
        };
        let site = name.map_or(0, |name| self.hash(site(name).as_bytes()));
        u64::from(site) << 32 | u64::from(network)
    }

    /// The minute `now`, in milliseconds since 1970, is in runs: what is older than the window goes. After a clock set back
    /// everything does, since its minutes are of another clock.
    pub(super) fn moves_on(&mut self, now: u64) {
        let minute = u32::try_from(now / 60_000).unwrap_or(u32::MAX);
        let Some(passed) = minute.checked_sub(self.minute) else {
            let open = std::mem::take(&mut self.hellos);
            self.clear();
            self.minute = minute;
            self.hellos = open;
            self.greeted();
            return;
        };
        if passed == 0 {
            return;
        }
        let was = self.minute;
        self.places
            .retain(|place| age(*place, was).saturating_add(passed) < WINDOW);
        self.minute = minute;
        for back in 0..passed.min(WINDOW) {
            let anew = Minute::default();
            if let Some(of) = self.minute_of(minute.saturating_sub(back)) {
                *of = anew;
            }
        }
        self.greeted();
    }

    /// The numbers of the minute `minute`, one of the window's.
    fn minute_of(&mut self, minute: u32) -> Option<&mut Minute> {
        let at = usize::try_from(minute.checked_rem(WINDOW)?).ok()?;
        self.minutes.get_mut(at)
    }

    /// Notes how many kinds of hello the open connections have now.
    fn greeted(&mut self) {
        let kinds = u16::try_from(self.hellos.len()).unwrap_or(u16::MAX);
        if let Some(of) = self.minute_of(self.minute) {
            of.hellos = of.hellos.max(kinds);
        }
    }

    /// The app had a connection to the place `place` in the minute that runs.
    fn reaches(&mut self, place: u64) {
        let (site, network) = (place >> 32, place & u64::from(u32::MAX));
        let place = low(if site == 0 { network } else { site });
        if place == 0 {
            return;
        }
        let place = place & !0xff | self.minute & 0xff;
        if let Some(known) = self.places.iter_mut().find(|p| **p >> 8 == place >> 8) {
            *known = place;
            return;
        }
        if self.places.len() >= PLACES {
            let minute = self.minute;
            let ages = self.places.iter().enumerate();
            if let Some((oldest, _)) = ages.max_by_key(|(_, place)| age(**place, minute)) {
                self.places.swap_remove(oldest);
            }
        }
        self.places.push(place);
    }

    /// Its connection `line` changed as `turn` says, at `now`.
    pub(super) fn turned(&mut self, line: &Arc<Line>, way: Way, turn: Turn, now: u64) {
        self.moves_on(now);
        if turn.first && !line.counted.swap(true, Ordering::Relaxed) {
            self.reaches(line.place.load(Ordering::Relaxed));
        }
        if let Some(ended) = turn.ended {
            let of_it = |w: &&mut Waiting| {
                w.way == way && w.start == ended.start && Arc::ptr_eq(&w.line, line)
            };
            if let Some(waiting) = self.bursts.iter_mut().find(of_it) {
                waiting.end = Some(ended.last());
            }
        }
        self.look(now);
        if let Some(filled) = turn.filled {
            if self.bursts.len() >= BURSTS {
                let oldest = self.bursts.remove(0);
                if oldest.way == Way::Arrived {
                    self.arrived(oldest.start, false, now);
                }
            }
            let start = filled.start;
            let clock = low(now);
            let age = |at: u32| clock.wrapping_sub(at);
            let after = |w: &Waiting| age(w.start) >= age(start);
            let at = self.bursts.iter().rposition(after);
            self.bursts.insert(
                at.map_or(0, |at| at.saturating_add(1)),
                Waiting {
                    start,
                    end: None,
                    way,
                    line: Arc::clone(line),
                },
            );
        }
    }

    /// Looks at the bursts that wait, in the order of their beginnings: each that arrived takes the earliest that followed it.
    ///
    /// One that goes on is looked at again: no burst known by now can have followed its end. Of those that left, one that none
    /// of these took is taken by none: what arrives later begins after it.
    pub(super) fn look(&mut self, now: u64) {
        let clock = low(now);
        let mut at = 0;
        while let Some(arrived) = self.bursts.get(at).filter(|w| w.ripe(clock)) {
            if arrived.way == Way::Left {
                at = at.saturating_add(1);
                continue;
            }
            let end = arrived.ended();
            let took = |w: &Waiting| w.way == Way::Left && w.ripe(clock) && w.follows(arrived, end);
            let took = self.bursts.iter().position(took);
            let over = end.is_some_and(|end| clock.wrapping_sub(end) > MATCH.saturating_add(DELAY));
            let start = arrived.start;
            if took.is_none() && !over {
                at = at.saturating_add(1);
                continue;
            }
            self.bursts.remove(at);
            if let Some(took) = took {
                let before = took < at;
                self.bursts
                    .remove(took.saturating_sub(usize::from(!before)));
                at = at.saturating_sub(usize::from(before));
            }
            self.arrived(start, took.is_some(), now);
        }
        self.bursts
            .retain(|w| w.way == Way::Arrived || !w.ripe(clock));
    }

    /// Counts a burst that arrived from `start` on, in the minute it began in.
    fn arrived(&mut self, start: u32, passed: bool, now: u64) {
        let ago = u64::from(low(now).wrapping_sub(start));
        let minute = u32::try_from(now.saturating_sub(ago) / 60_000).unwrap_or(u32::MAX);
        if self.minute.saturating_sub(minute) >= WINDOW {
            return;
        }
        if let Some(of) = self.minute_of(minute) {
            of.arrived = of.arrived.saturating_add(1);
            of.passed = of.passed.saturating_add(passed.into());
        }
    }

    /// Its connection `line` sent a first hello whose code is `code`; what it sends later is none. It needs no time: the next thing told
    /// of the app, that connection's end at the latest, notes the kinds open in its own minute first.
    pub(super) fn greets(&mut self, line: &Line, code: u64) {
        if line.hello.load(Ordering::Relaxed) != 0 {
            return;
        }
        let code = self.hash(&code.to_le_bytes());
        if let Some((_, open)) = self.hellos.iter_mut().find(|(known, _)| *known == code) {
            *open = open.saturating_add(1);
        } else if self.hellos.len() < HELLOS {
            self.hellos.push((code, 1));
        } else {
            return;
        }
        line.hello.store(code, Ordering::Relaxed);
        self.greeted();
    }

    /// Its connection `line` ended: its hello's code goes with it, and its place is counted if no answer came before.
    pub(super) fn ends(&mut self, line: &Line) {
        if !line.counted.swap(true, Ordering::Relaxed) {
            self.reaches(line.place.load(Ordering::Relaxed));
        }
        let code = line.hello.swap(0, Ordering::Relaxed);
        self.hellos.retain_mut(|(known, open)| {
            *open = open.saturating_sub(u32::from(*known == code));
            *open > 0
        });
    }

    /// A connection of the app's to `address` begins, named `name` if by a DNS answer.
    pub(super) fn begins(&self, name: Option<&str>, address: IpAddr) -> Line {
        Line {
            place: AtomicU64::new(self.place(name, address)),
            ..Line::default()
        }
    }

    /// The hello of its connection `line` named it `name`.
    pub(super) fn names(&self, line: &Line, name: &str) {
        let network = line.place.load(Ordering::Relaxed) & u64::from(u32::MAX);
        let site = u64::from(self.hash(site(name).as_bytes()));
        line.place.store(site << 32 | network, Ordering::Relaxed);
    }

    /// A connection to `address`, named `name`, that did not open.
    pub(super) fn tried(&mut self, name: Option<&str>, address: IpAddr) {
        self.reaches(self.place(name, address));
    }

    /// The numbers at `now`.
    #[cfg(any(test, feature = "lab-trace"))]
    pub(super) fn now(&mut self, now: u64) -> Through {
        self.moves_on(now);
        self.look(now);
        let sum = |of: fn(&Minute) -> u16| self.minutes.iter().map(|m| u32::from(of(m))).sum();
        Through {
            places: self.places.len(),
            arrived: sum(|m| m.arrived),
            passed: sum(|m| m.passed),
            hellos: self.minutes.iter().map(|m| m.hellos).max().unwrap_or(0),
        }
    }

    /// How many places, codes and bursts it holds.
    #[cfg(test)]
    pub(super) fn held(&self) -> (usize, usize, usize) {
        (self.places.len(), self.hellos.len(), self.bursts.len())
    }

    /// The numbers for the lab, once every [`WINDOW`] minutes, so that its lines share no minute: none while there is nothing.
    #[cfg(feature = "lab-trace")]
    pub(super) fn lab(&mut self, now: u64) -> Option<Through> {
        let passed = self.now(now);
        if passed == Through::default() || self.minute.saturating_sub(self.told) < WINDOW {
            return None;
        }
        self.told = self.minute;
        Some(passed)
    }
}

/// How many minutes before `minute` the place `place` was reached last.
fn age(place: u32, minute: u32) -> u32 {
    minute.wrapping_sub(place) & 0xff
}

/// The labels under which a country registers names for others, before its own two letters.
const SECOND: &[&str] = &[
    "ac", "co", "com", "edu", "go", "gob", "gov", "mil", "ne", "net", "or", "org",
];

/// The site of a host name: its last two labels, or three where the last is a country's and the one before is one of
/// [`SECOND`]. The engine has no list of public suffixes, so that two sites of `example.github.io`'s kind are one here.
fn site(name: &str) -> String {
    let name = name.trim_end_matches('.').to_ascii_lowercase();
    let mut labels = name.rsplit('.');
    let (last, second) = (labels.next(), labels.next().unwrap_or_default());
    let country = last.is_some_and(|last| last.len() == 2) && SECOND.contains(&second);
    let mut dots = name.rmatch_indices('.').map(|(at, _)| at);
    let dot = dots.nth(if country { 2 } else { 1 });
    let its = dot.and_then(|dot| name.get(dot.saturating_add(1)..));
    its.unwrap_or(&name).to_owned()
}

#[cfg(test)]
#[allow(
    clippy::arithmetic_side_effects,
    clippy::indexing_slicing,
    clippy::unreachable
)]
mod tests {
    use super::super::activity::tests::{T, UID, flow, open, telling_at, told};
    use super::super::counted::{AppCount, Counted};
    use super::super::{Flow, NamedBy, Outcome, Shared, lock};
    use super::*;
    use std::collections::HashMap;

    const NAME: Option<&str> = Some("www.one.example");

    fn at(text: &str) -> IpAddr {
        text.parse()
            .unwrap_or_else(|_| unreachable!("{text} is an address"))
    }

    /// An app with a connection to each of `names`, each in a network of its own.
    fn app_to(names: &[&str]) -> (AppCount, Vec<Arc<Line>>) {
        let app = AppCount::default();
        let to = |(i, name): (usize, &&str)| {
            let network = u8::try_from(i).unwrap_or(0);
            app.begins(Some(name), IpAddr::from([192, 0, network, 1]))
        };
        let lines = names.iter().enumerate().map(to).collect();
        (app, lines)
    }

    fn through(places: usize, arrived: u32, passed: u32, hellos: u16) -> Through {
        Through {
            places,
            arrived,
            passed,
            hellos,
        }
    }

    /// The lab's rule and this one answer the same cases alike (`scripts/real-apps/passing_cases.py`).
    #[test]
    fn answers_the_labs_cases() {
        let (mut app, mut lines, mut name) = (AppCount::default(), HashMap::new(), "");
        let (mut cases, mut reads) = (0, 0);
        for line in include_str!("../../testdata/passing-cases.txt").lines() {
            let words: Vec<&str> = line.split(' ').collect();
            let number = |i: usize| {
                let word = words.get(i).and_then(|word| word.parse::<u64>().ok());
                word.unwrap_or_else(|| unreachable!("{name}: {line}"))
            };
            let bytes = || usize::try_from(number(3)).unwrap_or(0);
            match *words.first().unwrap_or(&"") {
                "constants" => assert_eq!(
                    [1, 2, 3, 4, 5].map(number),
                    [WINDOW, GAP, LEAST, MATCH, DELAY].map(u64::from)
                ),
                "case" => {
                    (app, lines, name) = (AppCount::default(), HashMap::new(), line);
                    cases += 1;
                }
                "f" => {
                    let named = words.get(2).copied().filter(|&name| name != "-");
                    let address = words.get(3).map_or(at("::"), |address| at(address));
                    lines.insert(number(1), app.begins(named, address));
                }
                "u" => app.passes(&lines[&number(2)], (number(1), bytes()), Way::Left),
                "d" => app.passes(&lines[&number(2)], (number(1), bytes()), Way::Arrived),
                "e" => app.ends(&lines[&number(2)], number(1)),
                "look" => drop(app.passed(number(1))),
                "r" => {
                    let said = app.passed(number(1));
                    let wanted = [3, 4, 5].map(number);
                    let got = [said.places as u64, said.arrived.into(), said.passed.into()];
                    assert_eq!(got, wanted, "{name}: {line}");
                    reads += 1;
                }
                _ => assert!(line.starts_with('#'), "{line}"),
            }
        }
        assert!(cases >= 75 && reads >= cases, "{cases} cases, {reads} read");
    }

    /// What is held of an app that has the most of everything: 2.2 KB. What gives way was counted as it stood.
    #[test]
    fn an_apps_numbers_are_bounded() {
        let app = AppCount::default();
        let mut last = Vec::new();
        for i in 0..300u32 {
            let now = T + u64::from(i) * 1_000;
            app.tried(Some(&format!("site{i}.example")), at("192.0.2.1"), now);
            let line = app.begins(Some(&format!("other{i}.example")), at("192.0.2.1"));
            app.greets(&line, u64::from(i));
            last.push(line);
        }
        let now = T + 300_000;
        assert_eq!(app.passed(now), through(PLACES, 0, 0, 16));
        for (i, line) in (0u32..).zip(&last) {
            // All within the delay: none is looked at before the next begins.
            app.passes(line, (now + u64::from(i / 4), 1_500), Way::Arrived);
        }
        let held = app.held();
        assert_eq!(held, (PLACES, HELLOS, BURSTS));
        assert!(
            size_of::<Passing>()
                + held.0 * size_of::<u32>()
                + held.1 * size_of::<(u32, u32)>()
                + held.2 * size_of::<Waiting>()
                <= 2_200
        );
        // Those that gave way were counted as they stood, and the rest once they are over.
        assert_eq!(app.passed(now + 1_000).arrived, 300);
        // What the app sent gives way uncounted: none of it arrived.
        for line in &last {
            app.passes(line, (now + 2_000, 1_500), Way::Left);
        }
        assert_eq!(app.held().2, BURSTS);
        assert_eq!(app.passed(now + 3_000).arrived, 300);
        assert_eq!(
            app.held().2,
            0,
            "and none of it waits for what arrives later"
        );
    }

    /// Past the most places, the one reached the longest ago gives way, and no other.
    #[test]
    fn the_place_reached_the_longest_ago_gives_way() {
        let mut app = Passing::default();
        // Two of so many are alike in 24 bits once in 500 runs: only names that are not.
        let mut hashes = std::collections::HashSet::new();
        let names: Vec<String> = (0..)
            .map(|i| format!("site{i}.example"))
            .filter(|name| hashes.insert(app.place(Some(name), at("192.0.2.1")) >> 40))
            .take(PLACES + 1)
            .collect();
        let name = |i: usize| names[i].as_str();
        let reach = |app: &mut Passing, i: usize, minute: u64| {
            app.moves_on(T + minute * 60_000);
            app.tried(Some(name(i)), at("192.0.2.1"));
        };
        for i in 0..PLACES {
            reach(&mut app, i, u64::from(i >= 2));
        }
        reach(&mut app, 0, 2);
        reach(&mut app, PLACES, 2);
        let knows = |i: usize| {
            let place = low(app.place(Some(name(i)), at("192.0.2.1")) >> 32);
            app.places.iter().any(|known| *known >> 8 == place >> 8)
        };
        assert_eq!((knows(0), knows(1), knows(PLACES)), (true, false, true));
        assert_eq!((2..PLACES).filter(|&i| knows(i)).count(), PLACES - 2);
    }

    /// A place is counted once however often it is reached, and for the window after it was reached last; a silence of any length
    /// brings none back.
    #[test]
    fn a_place_is_counted_for_the_window_after_it_was_reached_last() {
        let app = AppCount::default();
        let minute = |m: u64| T + m * 60_000;
        let places = |m| app.passed(minute(m)).places;
        let reach = |name, m| app.tried(Some(name), at("192.0.2.1"), minute(m));
        reach("www.one.example", 0);
        reach("cdn.one.example", 0);
        reach("www.two.example", 0);
        assert_eq!(places(0), 2);
        reach("www.one.example", 10);
        assert_eq!(
            (places(14), places(15), places(24), places(25)),
            (2, 1, 1, 0)
        );
        reach("www.one.example", 30);
        // The minutes are kept in eight bits: after 256 of them the old ones would look like new.
        assert_eq!(places(30 + 256), 0);
        reach("www.one.example", 300);
        reach("www.two.example", 300 + 257);
        assert_eq!(places(300 + 257), 1);
    }

    /// A connection's place is counted at its first answer, and at its end where none came; once either way.
    #[test]
    fn a_connections_place_is_counted_once() {
        let (app, lines) = app_to(&["www.one.example", "www.two.example"]);
        app.passes(&lines[0], (T, 100), Way::Left);
        assert_eq!(app.passed(T).places, 0);
        app.passes(&lines[0], (T + 40, 100), Way::Arrived);
        assert_eq!(app.passed(T + 40).places, 1);
        app.ends(&lines[1], T + 50);
        assert_eq!(app.passed(T + 50).places, 2);
        // An hour later the first goes on and ends: it began long before the window.
        let later = T + 3_600_000;
        app.passes(&lines[0], (later, 100), Way::Arrived);
        app.ends(&lines[0], later);
        assert_eq!(app.passed(later).places, 0);
    }

    /// The most kinds of hello that connections open at one time had sent, in the window: one more connection with the same code
    /// is no more, one that ended counts no more, and a second hello on a connection is no first one.
    #[test]
    fn the_kinds_of_hello_are_those_open_at_one_time() {
        let (app, lines) = app_to(&[
            "a.example",
            "b.example",
            "c.example",
            "d.example",
            "e.example",
        ]);
        let hellos = |now| app.passed(now).hellos;
        assert_eq!(hellos(T), 0);
        app.greets(&lines[0], 7);
        app.greets(&lines[1], 7);
        app.greets(&lines[0], 8);
        assert_eq!(hellos(T), 1);
        app.ends(&lines[0], T);
        assert_eq!(app.held().1, 1, "the other has it still");
        app.ends(&lines[1], T);
        assert_eq!(app.held().1, 0, "a code goes with its last connection");
        app.greets(&lines[2], 9);
        assert_eq!(hellos(T), 1, "one after another is one at a time");
        app.greets(&lines[3], 7);
        assert_eq!(hellos(T), 2);
        app.ends(&lines[3], T);
        app.greets(&lines[4], 9);
        app.ends(&lines[4], T);
        assert_eq!(hellos(T), 2, "the most of the minute, not its latest");
        let minute = |m: u64| T + m * 60_000;
        assert_eq!(hellos(minute(14)), 2);
        assert_eq!(hellos(minute(15)), 1, "the one still open");
        assert_eq!(hellos(minute(500)), 1, "after any silence");
        app.ends(&lines[2], minute(500));
        assert_eq!((hellos(minute(514)), hellos(minute(515))), (1, 0));
    }

    /// A clear forgets every number and every code; what is open goes on being followed, its place known by the same key.
    #[test]
    fn a_clear_forgets_the_numbers_and_the_codes() {
        let counted = Counted::default();
        let app = counted.of(Some(UID));
        let [one, two, same] = [
            ("www.one.example", 1),
            ("www.two.example", 2),
            ("cdn.one.example", 3),
        ]
        .map(|(name, network)| app.begins(Some(name), IpAddr::from([192, 0, network, 1])));
        app.greets(&one, 7);
        app.passes(&one, (T, 1_500), Way::Arrived);
        app.passes(&two, (T + 5, 1_500), Way::Left);
        app.passes(&one, (T + 500, 1_500), Way::Arrived);
        assert_eq!(app.passed(T + 510), through(1, 1, 1, 1));
        counted.clear();
        one.forgets();
        assert_eq!(app.held(), (0, 0, 0));
        assert_eq!(app.passed(T + 1_000), Through::default());
        assert_eq!(one.hello.load(Ordering::Relaxed), 0);
        app.ends(&one, T + 1_000);
        assert_eq!(app.passed(T + 1_000), Through::default());
        app.passes(&one, (T + 2_000, 1_500), Way::Arrived);
        app.passes(&same, (T + 2_005, 1_500), Way::Left);
        app.passes(&one, (T + 3_000, 1_500), Way::Arrived);
        app.passes(&two, (T + 3_005, 1_500), Way::Left);
        let said = app.passed(T + 5_000);
        assert_eq!((said.arrived, said.passed), (2, 1), "not to its own site");
        // Nor to it on a connection that began since: the key is the one by which the first knows its place.
        let since = app.begins(Some("api.one.example"), at("192.0.9.1"));
        app.passes(&one, (T + 6_000, 1_500), Way::Arrived);
        app.passes(&since, (T + 6_005, 1_500), Way::Left);
        let said = app.passed(T + 7_000);
        assert_eq!((said.arrived, said.passed), (3, 1));
        // With no connection left, the app and its key go.
        drop((app, one, two, same, since));
        counted.clear();
        assert!(!counted.of(Some(UID)).follows());
    }

    /// What no minute of the window has any more goes at the next look; the key only once the app has no connection either.
    #[test]
    fn a_key_goes_with_the_last_connection() {
        let counted = Counted::default();
        let app = counted.of(Some(UID));
        app.tried(NAME, at("192.0.2.1"), T);
        counted.look(T + 14 * 60_000);
        assert_eq!(app.held().0, 1);
        counted.look(T + 15 * 60_000);
        assert_eq!(app.held().0, 0, "with nobody asking for the numbers");
        assert!(app.follows(), "a connection of the app's is open");
        // One that ends is of the minute it ended in, whenever something was told before.
        let line = app.begins(NAME, at("192.0.2.1"));
        app.greets(&line, 7);
        app.ends(&line, T + 25 * 60_000);
        assert_eq!(app.passed(T + 39 * 60_000), through(1, 0, 0, 1));
        assert_eq!(app.passed(T + 40 * 60_000), Through::default());
        drop((app, line));
        counted.look(T + 40 * 60_000);
        assert!(!counted.of(Some(UID)).follows());
        // While a burst waits, or a minute has a number, they stay, though its place was reached long before.
        let app = counted.of(Some(UID));
        let line = app.begins(NAME, at("192.0.2.1"));
        app.passes(&line, (T, 10), Way::Arrived);
        let later = T + 3_600_000;
        app.passes(&line, (later, 1_500), Way::Arrived);
        app.ends(&line, later);
        drop((app, line));
        let held = || {
            counted.look(later + 50);
            counted.of(Some(UID)).held()
        };
        assert_eq!(held(), (0, 0, 1));
        assert_eq!(counted.of(Some(UID)).passed(later + 1_000).arrived, 1);
        assert_eq!(held(), (0, 0, 0));
        assert_eq!(counted.of(Some(UID)).passed(later + 1_000).arrived, 1);
    }

    /// Which burst follows which goes by when they began and ended, not by when they were known to be bursts or by whose end is
    /// told first.
    #[test]
    fn bursts_are_matched_in_the_order_of_their_beginnings() {
        let names = [
            "www.one.example",
            "www.two.example",
            "www.three.example",
            "www.four.example",
        ];
        let count = |bytes: &[(usize, u64, usize, Way)]| {
            let (app, lines) = app_to(&names);
            for &(line, at, bytes, way) in bytes {
                app.passes(&lines[line], (T + at, bytes), way);
            }
            let said = app.passed(T + 1_000);
            (said.arrived, said.passed)
        };
        let (a, l) = (Way::Arrived, Way::Left);
        // The first to begin is a burst 15 ms later than the second, and takes the one that only it and the second can have.
        let late = [
            (0, 0, 1_000, a),
            (1, 10, 1_500, a),
            (0, 15, 100, a),
            (1, 30, 10, a),
            (2, 40, 1_500, l),
            (3, 75, 1_500, l),
        ];
        assert_eq!(count(&late), (2, 2));
        // One that left is taken only once all that began before it are known: here one of 75 ms, begun 15 ms earlier.
        let slow = [
            (0, 0, 1_500, a),
            (1, 40, 1_500, a),
            (2, 30, 300, l),
            (3, 45, 1_500, l),
            (2, 50, 300, l),
            (2, 70, 300, l),
            (2, 90, 100, l),
            (0, 102, 1_500, a),
            (2, 105, 100, l),
        ];
        assert_eq!(count(&slow), (3, 2));
        // The end of a burst is its own: not that of what left on its connection, nor of what arrived on another at its beginning.
        for (line, way) in [(0, l), (1, a)] {
            let mut ends = vec![(0, 0, 1_500, a), (line, 0, 1_500, way)];
            ends.extend((1..=5).map(|i| (0, i * 20, 10, a)));
            ends.extend([(line, 101, 10, way), (2, 140, 1_500, l)]);
            assert_eq!(count(&ends).1, 1, "{way:?}");
        }
    }

    /// A burst is counted in the minute it began in, while the window has that minute, however late it is looked at.
    #[test]
    fn a_burst_of_a_minute_that_is_gone_is_not_counted() {
        for (minutes, arrived) in [(14, 1), (15, 0), (60, 0)] {
            let (app, lines) = app_to(&["www.one.example"]);
            app.passes(&lines[0], (T, 1_500), Way::Arrived);
            assert_eq!(
                app.passed(T + minutes * 60_000).arrived,
                arrived,
                "{minutes} min"
            );
        }
    }

    /// A clock set back empties the numbers, whose minutes are of the old one; the connections open keep their codes.
    #[test]
    fn a_clock_set_back_empties_the_numbers() {
        let (app, lines) = app_to(&["www.one.example", "www.two.example"]);
        app.greets(&lines[0], 7);
        app.greets(&lines[1], 8);
        app.passes(&lines[0], (T, 1_500), Way::Arrived);
        app.passes(&lines[1], (T + 5, 1_500), Way::Left);
        assert_eq!(app.passed(T + 1_000), through(1, 1, 1, 2));
        let before = T - 3_600_000;
        assert_eq!(app.passed(before), through(0, 0, 0, 2));
        app.ends(&lines[1], before);
        app.passes(&lines[0], (before, 1_500), Way::Arrived);
        let said = app.passed(before + 1_000);
        assert_eq!((said.arrived, said.passed), (1, 0));
    }

    /// A burst of a long download ends after 17 minutes, and the next begins; one that fills late is counted for itself.
    #[test]
    fn a_burst_ends_where_its_length_does() {
        let line = Line::default();
        let (mut begun, mut ends) = (0, Vec::new());
        for now in (0..=1_100_000u64).step_by(20) {
            if let Some(turn) = line.count(T + now, 500, Way::Arrived) {
                begun += usize::from(turn.filled.is_some());
                ends.extend(turn.ended.map(Burst::last));
            }
        }
        // Its last moment is the last of these that its 20 bits hold.
        let last = LONGEST - LONGEST % 20;
        assert_eq!((begun, ends), (2, vec![low(T).wrapping_add(last)]));
        // As many bytes at once as its number holds, and more, are a burst; a few after a few tell the app nothing.
        let line = Line::default();
        for (i, bytes) in (0u64..).zip([4_095, 4_096, 8_192, 65_536]) {
            let turn = line.count(T + i * 1_000, bytes, Way::Arrived);
            assert!(turn.is_some_and(|turn| turn.filled.is_some()), "{bytes}");
        }
        let line = Line::default();
        assert!(
            line.count(T, 10, Way::Arrived)
                .is_some_and(|turn| turn.first)
        );
        assert!(line.count(T + 1_000, 10, Way::Arrived).is_none());
        let (app, lines) = app_to(&["www.one.example"]);
        for i in 0..30 {
            app.passes(&lines[0], (T + i * 20, 50), Way::Arrived);
        }
        assert_eq!(app.passed(T + 5_000), through(1, 1, 0, 0));
    }

    /// The numbers can be looked at from another thread between a count's store and what it tells: a burst whose place another
    /// took is not over by the other's end.
    #[test]
    fn a_look_between_a_count_and_its_word_ends_no_burst() {
        let (app, lines) = app_to(&["www.one.example", "www.two.example"]);
        app.passes(&lines[0], (T, 1_500), Way::Arrived);
        let turn = lines[0].count(T + 1_000, 10, Way::Arrived);
        assert_eq!(app.passed(T + 5_000).arrived, 0, "its end is not told yet");
        assert!(turn.is_some_and(|turn| turn.ended.is_some_and(|was| was.last() == low(T))));
    }

    /// Two hashes of one place are alike in one app and not in another; an address that stands in for a name is no network.
    #[test]
    fn a_place_is_a_hash_of_its_apps_own_key() {
        let (one, other) = (Passing::default(), Passing::default());
        let place = one.place(NAME, at("192.0.2.1"));
        assert_eq!(
            place,
            one.place(Some("CDN.One.Example."), at("192.0.2.200"))
        );
        assert_ne!(place, other.place(NAME, at("192.0.2.1")));
        assert_ne!(place, one.place(NAME, at("192.0.3.1")));
        assert_eq!(one.place(None, at("192.0.2.1")) >> 32, 0);
        assert_eq!(
            one.place(None, at("::ffff:192.0.2.1")),
            one.place(None, at("192.0.2.9"))
        );
        let made_up = crate::standins::StandIns::default().address("www.one.example");
        assert_eq!(low(one.place(NAME, made_up.into())), 0);
        // Two that nothing is known of are not elsewhere from each other, nor is one from any.
        let unknown = one.begins(None, made_up.into());
        assert!(!unknown.elsewhere(&one.begins(NAME, at("192.0.2.1"))));
        // Nor is it a place.
        let mut app = Passing::default();
        app.tried(None, made_up.into());
        assert_eq!(app.held().0, 0);
    }

    #[test]
    fn a_site_is_the_name_that_someone_registered() {
        for (name, its) in [
            ("www.one.example", "one.example"),
            ("ONE.example.", "one.example"),
            ("a.b.one.co.uk", "one.co.uk"),
            ("a.one.com.tr", "one.com.tr"),
            ("a.bbc.uk", "bbc.uk"),
            ("a.co.example", "co.example"),
            ("co.uk", "co.uk"),
            ("localhost", "localhost"),
            ("", ""),
        ] {
            assert_eq!(site(name), its, "{name}");
        }
    }

    /// The lab's line comes once in a window, so that no minute is in two, and none while there is nothing to say.
    #[cfg(feature = "lab-trace")]
    #[test]
    fn the_labs_line_comes_once_in_a_window() {
        let counted = Counted::default();
        let minute = |m: u64| T + m * 60_000;
        assert_eq!(counted.lab(T), "");
        let app = counted.of(Some(UID));
        for m in [0, 5, 16] {
            app.tried(NAME, at("192.0.2.1"), minute(m));
        }
        assert_eq!(counted.lab(minute(16)), format!("passes {UID} 1 0 0 0\n"));
        assert_eq!(counted.lab(minute(30)), "");
        assert_eq!(counted.lab(minute(31)), "", "nothing is left");
        app.tried(NAME, at("192.0.2.1"), minute(31));
        assert_eq!(counted.lab(minute(31)), format!("passes {UID} 1 0 0 0\n"));
    }

    fn passed(shared: &Shared, now: u64) -> Through {
        shared.counted.of(Some(UID)).passed(now)
    }

    fn to(id: u64, name: &str, network: u8) -> Flow {
        Flow {
            name: Some(name.into()),
            destination: std::net::SocketAddr::from(([198, 51, network, 9], 443)),
            ..flow(id, Some(UID))
        }
    }

    /// Through the engine: what a flow's bytes are, its app's and the place's, as they are counted; a connection that did not
    /// open is a place too; nothing of the tool's, nor of traffic Android named no app for.
    #[test]
    fn the_engines_flows_are_followed() {
        let (shared, clock, _) = telling_at(T);
        let gate = open(&shared, 1);
        let Some(site) = shared.record(to(2, "www.two.example", 101)) else {
            unreachable!("open")
        };
        for app in [0, 1_500] {
            clock.pass(1_000);
            gate.down(&shared, 1_500, 1_540);
            clock.pass(10);
            // The tunnel's packets alone are no bytes of the app's.
            site.up(&shared, 0, 1_540);
            site.up(&shared, app, 0);
        }
        for (id, outcome) in [(3, Outcome::Refused), (4, Outcome::Blocked)] {
            let shut = Flow {
                outcome,
                ..to(id, &format!("www.shut{id}.example"), 102)
            };
            assert!(shared.record(shut).is_none());
        }
        assert_eq!(passed(&shared, T + 3_000), through(3, 2, 1, 0));
        shared.finish(2);
        assert_eq!(passed(&shared, T + 3_000).places, 4, "it had no answer");
        // Named by its network's organisation alone, a flow has no name.
        let unnamed = |id| Flow {
            named_by: NamedBy::Organisation,
            outcome: Outcome::Refused,
            ..to(id, "Some Host Ltd", 103)
        };
        shared.record(unnamed(5));
        shared.record(Flow {
            name: Some("Another Host Ltd".into()),
            ..unnamed(6)
        });
        assert_eq!(passed(&shared, T + 3_000).places, 5);
        // A reading looks at what waits.
        clock.pass(100);
        gate.down(&shared, 1_500, 1_540);
        assert_eq!(shared.counted.of(Some(UID)).held().2, 1);
        clock.pass(1_000);
        shared.tell(&told(T, T + 500, &[]));
        assert_eq!(shared.counted.of(Some(UID)).held().2, 0);
        // No app, and the tool.
        let nobody = shared.record(flow(7, None));
        if let Some(bytes) = nobody {
            bytes.down(&shared, 1_500, 1_540);
        }
        assert!(!shared.counted.of(None).follows());
        let tool = UID + 1;
        let mut setting = lock(&shared.proxies).setting().clone();
        setting.tools = vec![tool];
        shared.apply_proxies(setting);
        let own = shared.record(flow(8, Some(tool)));
        if let Some(bytes) = own {
            bytes.down(&shared, 1_500, 1_540);
        }
        assert!(!shared.counted.of(Some(tool)).follows());
    }
}
