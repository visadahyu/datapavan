//! Which apps kept a connection of their own open while they were not on the screen (DESIGN §13.3, BH7): for how long at a
//! stretch, with what rhythm, and how many bytes. The rule and what each of its numbers rests on are in
//! `docs/spikes/2026-12-bh7-own-connection.md` ("The rule as corrected after its audit").
//!
//! One [`List`] is one app and one destination. It is fed in the order of time, every time in whole seconds since the phone
//! started, sleep included: [`List::second`] a second in which one of its connections had bytes or packets, from the marks the
//! activity settles; [`List::closed`] a connection's end; [`List::used`] a time in which the app was in use (ADR 0046, its grace
//! included) or in which its state was not known; [`List::noted`] a time in which its notification could show. [`List::read`]
//! is what it comes to. It holds times, sizes and the numbers of flows, never a name or an address, in memory alone.
//!
//! **The words.** An **exchange** is the bytes of one connection less than [`GAP`] apart; the server **began** it where its bytes
//! came first and the app waited for no answer. A **sign of life** is an exchange out of use in which the app sent something, or
//! its network stack acknowledged what the server sent, [`OPENING`] or more after the opening, and not the one that ended the
//! connection. A **stretch** is what the statement is of: from the newest sign of life backwards, as far as one rhythm goes.
//!
//! `lab/own-connection/rule.py` is the same rule written apart from this one, for the lab's check. Both answer
//! `testdata/standing-cases.txt` alike (the tests below), so that a change of one alone fails.
//!
//! **Nothing here may panic.** The release build ends the process on a panic and on a sum past its type, and with it the user's
//! network part, for a view. So the lints below refuse what can: every sum saturates, and no index is taken unchecked.

#![deny(
    clippy::arithmetic_side_effects,
    clippy::indexing_slicing,
    clippy::string_slice,
    clippy::unreachable
)]

use crate::snapshot::Kept;
use crate::states::{Known, State, Told};
use std::collections::HashMap;
use std::time::Duration;

/// Seconds: bytes of one connection less than this apart are one exchange.
const GAP: u32 = 5;
/// Seconds after a connection's opening in which nothing is a sign of life: its handshake and first request.
const OPENING: u32 = 10;
/// Signs of life a connection needs to count.
const EXCHANGES: u32 = 3;
/// Bytes, both ways together, that more than half of a connection's signs of life have at most.
const SMALL: u32 = 2_048;
/// Percent of a connection's time that its signs of life fill at most.
const BUSY: u64 = 10;
/// Seconds a stretch lasts at least to be stated.
pub(super) const KEPT: u32 = 600;
/// How often a gap must have come to be a rhythm, over a stretch from its beginning.
const TIMES: u64 = 4;
/// How often, over the newest part of a stretch alone, whose beginning is the rule's own choice: chance has more tries there.
/// Fewer must fill more of the time ([`FEW`]).
const CHOSEN: u64 = 8;
/// Percent of the gaps between the beats that the rhythm's is at least.
const MOST: u64 = 50;
/// Percent of the time between the beats that the rhythm's gap fills at least.
const FILLS: u64 = 70;
/// The same while it came fewer than [`CHOSEN`] times: few gaps are alike by chance more often than many.
const FEW: u64 = 90;
/// Percent of the rhythm's gap that another may be from it, and a second at the least.
const SAME: u64 = 10;
/// Percent of the rhythm's gap: a longer silence ends a stretch.
const SILENCE: u64 = 250;
/// Seconds of silence that end a stretch with no rhythm.
const QUIET: u32 = 600;
/// Exchanges the server must have begun in a stretch with no rhythm.
const BEGUN: u32 = 2;
/// Signs of life a list holds: half of them last [`KEPT`] at the fastest beat there is, [`GAP`]. The older half of a full list is
/// folded into its totals.
pub(super) const FULL: usize = 256;
/// The connections a list follows at once. An app that has more to one place at a time has those beyond it followed by none: each
/// second of a connection is looked up among them, under a lock that the user's traffic waits for.
const LINES: usize = 256;

/// One of a connection's two ends.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(super) enum Side {
    App,
    Server,
}

/// Who began an exchange: the app, the server with nothing of the app's waiting for an answer, or the server late with one.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum Began {
    App,
    Server,
    Answer,
}

/// A second in which a connection had bytes or packets.
#[derive(Clone, Copy, Debug)]
pub(super) struct Second {
    pub(super) at: u32,
    /// The app's bytes, sent and received.
    pub(super) up: u64,
    pub(super) down: u64,
    /// Who sent the first and the last of them.
    pub(super) first: Side,
    pub(super) last: Side,
    /// Whether packets of the app's went out in it beyond its bytes: they acknowledge what the server sent.
    pub(super) acked: bool,
    /// Whether the app's notification could show in it.
    pub(super) noted: bool,
}

/// What is stated of one destination.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(super) struct Said {
    /// From when to when, the last sign of life's end.
    pub(super) begun: u32,
    pub(super) until: u32,
    /// The seconds in which a connection was open in it, two at once counted once.
    pub(super) seconds: u32,
    /// How many connections, and how many signs of life.
    pub(super) lines: u32,
    pub(super) signs: u32,
    /// The rhythm's gap in seconds and whose beat it is, if it has one.
    pub(super) rhythm: Option<(u32, Side)>,
    /// How many signs of life the server began and the app answered.
    pub(super) server: u32,
    /// The bytes of all the destination's connections in it, sent and received.
    pub(super) sent: u64,
    pub(super) received: u64,
    /// Whether the app's notification could show at any time of it.
    pub(super) noted: bool,
    /// Whether the app sent anything in a sign of life of it.
    pub(super) answered: bool,
    /// The seconds the rhythm's gaps fill, of those between the beats.
    near: u64,
    total: u64,
}

/// The statement as the lab's files have it (`lab/own-connection/cases.py`).
#[cfg(any(test, feature = "lab-trace"))]
impl std::fmt::Display for Said {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        let (rhythm, by) = match self.rhythm {
            Some((rhythm, Side::App)) => (rhythm.to_string(), 'a'),
            Some((rhythm, Side::Server)) => (rhythm.to_string(), 's'),
            None => ("-".to_owned(), '-'),
        };
        write!(
            f,
            "{} {} {} {} {} {rhythm} {by} {} {} {} {} {}",
            self.begun,
            self.until,
            self.seconds,
            self.lines,
            self.signs,
            self.server,
            self.sent,
            self.received,
            u8::from(self.noted),
            u8::from(self.answered),
        )
    }
}

/// A sign of life.
#[derive(Clone, Copy, Debug)]
struct Sign {
    at: u32,
    end: u32,
    line: u32,
    /// Its own bytes, [`SMALL`] at most.
    up: u16,
    down: u16,
    began: Began,
    /// Up to when the app's notification could show, as it ended.
    shown: u32,
    /// What all the destination's connections had carried out of use when it ended.
    carried: [u64; 2],
}

impl Sign {
    /// What was carried before it.
    fn before(&self) -> [u64; 2] {
        [
            self.carried[0].saturating_sub(self.up.into()),
            self.carried[1].saturating_sub(self.down.into()),
        ]
    }
}

/// The exchange that runs on a connection.
#[derive(Clone, Copy, Debug)]
struct Exchange {
    start: u32,
    up: u32,
    down: u32,
    began: Began,
    acked: bool,
    /// Whether it is no sign of life, or became one already.
    spent: bool,
}

/// One connection.
#[derive(Clone, Copy, Debug)]
struct Line {
    id: u32,
    opened: u32,
    /// Since when it counts, and what the destination had carried then.
    begun: u32,
    base: [u64; 2],
    runs: Option<Exchange>,
    /// The last second with bytes, and what the destination had carried after it.
    last: u32,
    carried: [u64; 2],
    /// Whether the app waits for an answer.
    owed: bool,
    ended: bool,
    /// The end of its last sign of life that a fold took from the list.
    before: Option<u32>,
    /// How many of its signs of life the list holds.
    listed: u32,
    signs: Signs,
}

/// A connection's signs of life since it counts, the large ones among them, which no list holds.
#[derive(Clone, Copy, Debug, Default)]
struct Signs {
    count: u32,
    small: u32,
    /// The seconds they fill, and the first's and the last's time.
    busy: u64,
    since: u32,
    until: u32,
    /// What the destination had carried at the end of the last.
    carried: [u64; 2],
}

impl Signs {
    /// Whether the connection is kept: three or more, small ones, and quiet between them.
    fn kept(&self) -> bool {
        let span = u64::from(self.until.saturating_sub(self.since).max(OPENING));
        self.count >= EXCHANGES
            && times(2, self.small) > self.count.into()
            && times(100, self.busy) <= times(BUSY, span)
    }
}

/// The signs of life of one app and one destination.
#[derive(Debug)]
pub(super) struct List {
    kept: u32,
    full: usize,
    /// By their numbers, at most [`LINES`].
    lines: Vec<Line>,
    signs: Vec<Sign>,
    /// What the signs folded away came to, and the last of them.
    head: Option<(Said, Sign)>,
    /// The last stretch that ended.
    before: Option<Said>,
    carried: [u64; 2],
    /// Nothing before this counts: the app was in use, or its state was not known.
    floor: u32,
    /// Up to when the app's notification could show.
    shown: u32,
    /// The longest silence, in hundredths of a second, that the signs listed go on over, once it was asked: the rule looks at them
    /// once after each, not at every exchange of a silence, which large ones and many connections make without an end.
    over: Option<u64>,
    /// The second by which every exchange that was over was taken last.
    taken: Option<u32>,
    /// How often the rule looked at the signs, for the tests.
    #[cfg(test)]
    looks: std::cell::Cell<usize>,
}

/// A product that stays at the most there is.
fn times(a: u64, b: impl Into<u64>) -> u64 {
    a.saturating_mul(b.into())
}

/// Makes room for one more, `more` at a time: a list that doubles its room holds twice what is counted of it ([`MOST_BYTES`]).
fn room<T>(list: &mut Vec<T>, more: usize) {
    if list.len() == list.capacity() {
        list.reserve_exact(more);
    }
}

/// How many bytes a list has room for.
fn bytes<T>(list: &Vec<T>) -> usize {
    list.capacity().saturating_mul(size_of::<T>())
}

/// How many there are of something listed.
fn many(n: usize) -> u64 {
    u64::try_from(n).unwrap_or(u64::MAX)
}

/// Whether a gap is the rhythm's.
fn near(gap: u32, rhythm: u32) -> bool {
    times(100, gap.abs_diff(rhythm)) <= times(SAME, rhythm).max(100)
}

/// The longest silence, in hundredths of a second, that a stretch goes on over.
fn longest(rhythm: Option<u32>) -> u64 {
    rhythm.map_or(times(100, QUIET), |r| times(SILENCE, r))
}

/// Whether the silence is longer than a stretch goes on over.
fn ends(silence: u32, rhythm: Option<u32>) -> bool {
    times(100, silence) > longest(rhythm)
}

fn median(values: &mut [u64]) -> u32 {
    if values.is_empty() {
        return 0;
    }
    let middle = values.len() / 2;
    let (_, &mut found, _) = values.select_nth_unstable(middle);
    u32::try_from(found).unwrap_or(u32::MAX)
}

/// Whether `part` is at least `percent` of `whole`.
fn share(part: u64, percent: u64, whole: u64) -> bool {
    times(100, part) >= times(percent, whole)
}

/// The silence before each sign of life, from the end of the one listed before it: nought before the first.
fn silences(signs: &[Sign]) -> Vec<u32> {
    let before = std::iter::once(None).chain(signs.iter().map(|sign| Some(sign.end)));
    signs
        .iter()
        .zip(before)
        .map(|(sign, before)| before.map_or(0, |end| sign.at.saturating_sub(end)))
        .collect()
}

/// Which sign of life begins what the one numbered `last` belongs to: the one after the latest silence too long for the rhythm.
fn start(silences: &[u32], last: usize, rhythm: Option<u32>) -> usize {
    silences
        .iter()
        .take(last.saturating_add(1))
        .rposition(|&silence| ends(silence, rhythm))
        .unwrap_or(0)
}

/// A gap between two beats in seconds, the sum of those near it, and how many they are.
#[derive(Clone, Copy)]
struct Gap {
    seconds: u32,
    sum: u64,
    count: u64,
}

/// One more gap: each is counted by those it is near to.
fn add(gaps: &mut Vec<Gap>, seconds: u32) {
    let mut new = Gap {
        seconds,
        sum: seconds.into(),
        count: 1,
    };
    for other in gaps.iter_mut() {
        if near(seconds, other.seconds) {
            other.sum = other.sum.saturating_add(seconds.into());
            other.count = other.count.saturating_add(1);
        }
        if near(other.seconds, seconds) {
            new.sum = new.sum.saturating_add(other.seconds.into());
            new.count = new.count.saturating_add(1);
        }
    }
    gaps.push(new);
}

/// For each beat of the side `by`, the time to the next on its connection.
fn to_next(signs: &[Sign], by: Side) -> Vec<Option<u32>> {
    let beats = |sign: &Sign| (sign.began == Began::Server) == (by == Side::Server);
    signs
        .iter()
        .enumerate()
        .map(|(i, sign)| {
            signs
                .iter()
                .skip(i.saturating_add(1))
                .find(|next| beats(sign) && next.line == sign.line && beats(next))
                .map(|next| next.at.saturating_sub(sign.at))
        })
        .collect()
}

impl List {
    /// An empty list for which nothing before `floor` counts, and whose app's notification could show up to `shown`.
    pub(super) fn new((kept, full): (u32, usize), floor: u32, shown: u32) -> Self {
        Self {
            kept,
            full: full.max(2),
            lines: Vec::new(),
            signs: Vec::new(),
            head: None,
            before: None,
            carried: [0; 2],
            floor,
            shown,
            over: None,
            taken: None,
            #[cfg(test)]
            looks: std::cell::Cell::default(),
        }
    }

    /// Where the connection `id` is among the lines, or where it would be.
    fn at(&self, id: u32) -> Result<usize, usize> {
        self.lines.binary_search_by_key(&id, |line| line.id)
    }

    fn line(&self, id: u32) -> Option<&Line> {
        self.lines.get(self.at(id).ok()?)
    }

    fn line_mut(&mut self, id: u32) -> Option<&mut Line> {
        let at = self.at(id).ok()?;
        self.lines.get_mut(at)
    }

    // --- What happens ---

    /// The connection `id`, opened at `at`.
    pub(super) fn opened(&mut self, id: u32, at: u32) {
        let line = Line {
            id,
            opened: at,
            begun: at.max(self.floor),
            base: self.carried,
            runs: None,
            last: 0,
            carried: self.carried,
            owed: false,
            ended: false,
            before: None,
            listed: 0,
            signs: Signs::default(),
        };
        match self.at(id) {
            Ok(known) => {
                if let Some(known) = self.lines.get_mut(known) {
                    *known = line;
                }
            }
            Err(place) if self.lines.len() < LINES => {
                room(&mut self.lines, 4);
                self.lines.insert(place, line);
            }
            Err(_) => {}
        }
    }

    /// Whether it knows the connection `id`, so that its opening is told once.
    pub(super) fn knows(&self, id: u32) -> bool {
        self.line(id).is_some()
    }

    /// The first side of the connection `id` closed at `at`: the exchange that ends with it is no sign of life.
    pub(super) fn closed(&mut self, id: u32, at: u32) {
        let Some(last) = self
            .line(id)
            .filter(|line| !line.ended)
            .map(|line| line.last)
        else {
            return;
        };
        if at.saturating_sub(last) >= GAP {
            self.over(at);
        }
        if let Ok(at) = self.at(id)
            && let Some(line) = self.lines.get_mut(at)
        {
            line.runs = None;
            line.ended = true;
            if line.listed == 0 {
                self.lines.remove(at);
            }
        }
    }

    /// The app was in use, or its state not known, from `begun` to `until`: each stretch ends.
    pub(super) fn used(&mut self, begun: u32, until: u32) {
        self.finish_all(|_, runs| runs.start < begun);
        self.end(Some(until));
        self.floor = self.floor.max(until);
    }

    /// The app's notification could show from `begun` to `until`.
    pub(super) fn noted(&mut self, begun: u32, until: u32) {
        self.over(begun);
        self.shown = self.shown.max(until);
    }

    /// A second of the connection `id`.
    pub(super) fn second(&mut self, id: u32, second: &Second) {
        let &Second { at, up, down, .. } = second;
        if second.noted && self.shown <= at {
            self.noted(at, at.saturating_add(1));
        }
        let Some(line) = self.line_mut(id).filter(|line| !line.ended) else {
            return;
        };
        let apart = at.saturating_sub(line.last);
        if up == 0 && down == 0 {
            // Packets alone may acknowledge what the server sent just before; they neither lengthen an exchange nor begin one.
            if let Some(runs) = line.runs.as_mut().filter(|_| apart < GAP) {
                runs.acked |= second.acked;
            }
            return;
        }
        if line.runs.is_some() && apart >= GAP {
            self.over(at);
        }
        if at >= self.floor {
            self.carried[0] = self.carried[0].saturating_add(up);
            self.carried[1] = self.carried[1].saturating_add(down);
        }
        let (floor, carried) = (self.floor, self.carried);
        // Found again: a sign of life may have ended a stretch, which forgets the connections that ended.
        let Some(line) = self.line_mut(id) else {
            return;
        };
        let began = match second.first {
            Side::App => Began::App,
            Side::Server if line.owed => Began::Answer,
            Side::Server => Began::Server,
        };
        let fresh = Exchange {
            start: at,
            up: 0,
            down: 0,
            began,
            acked: false,
            spent: at < floor.max(line.opened.saturating_add(OPENING)),
        };
        let runs = line.runs.get_or_insert(fresh);
        if apart >= GAP {
            *runs = fresh;
        }
        runs.up = runs
            .up
            .saturating_add(u32::try_from(up).unwrap_or(u32::MAX));
        runs.down = runs
            .down
            .saturating_add(u32::try_from(down).unwrap_or(u32::MAX));
        runs.acked |= second.acked;
        // What the app sends to a message nobody asked for is its receipt, which waits for nothing.
        line.owed = second.last == Side::App && runs.began != Began::Server;
        line.last = at;
        line.carried = carried;
    }

    /// Every exchange that is over by `now` is taken, before what happens then: one on a connection that is silent since, too, or
    /// the silence before another's would seem longer than it was.
    fn over(&mut self, now: u32) {
        // Once a second: none that begins in it is over in it.
        if self.taken != Some(now) {
            self.finish_all(|line, _| now.saturating_sub(line.last) >= GAP);
            self.taken = Some(now);
        }
    }

    /// The exchanges that run and that `which` names are over, in the order in which they began.
    fn finish_all(&mut self, which: impl Fn(&Line, &Exchange) -> bool) {
        let mut those: Vec<(u32, u32)> = self
            .lines
            .iter()
            .filter_map(|line| {
                let runs = line.runs.filter(|runs| !runs.spent && which(line, runs))?;
                Some((runs.start, line.id))
            })
            .collect();
        crate::sort(&mut those);
        for (_, id) in those {
            self.finish(id);
        }
    }

    // --- The list ---

    /// The exchange that runs on the connection `id` is over: a sign of life, if the app or its network stack had a part in it.
    fn finish(&mut self, id: u32) {
        let Some(line) = self.line_mut(id) else {
            return;
        };
        let Some(runs) = line.runs.as_mut().filter(|runs| !runs.spent) else {
            return;
        };
        runs.spent = true;
        if runs.up == 0 && !runs.acked {
            return;
        }
        let Exchange {
            start: at,
            up,
            down,
            began,
            ..
        } = *runs;
        let (end, carried) = (line.last, line.carried);
        let silence = self
            .signs
            .last()
            .map_or(0, |newest| at.saturating_sub(newest.end));
        if self.may_end(silence) {
            let over = self.over.unwrap_or_else(|| {
                self.look(&self.signs, self.kept)
                    .map_or(u64::MAX, |found| longest(found.rhythm.map(|r| r.0)))
            });
            self.over = Some(over);
            if times(100, silence) > over {
                self.end(None);
            }
        }
        let Some(line) = self.line_mut(id) else {
            return;
        };
        let signs = &mut line.signs;
        if signs.count == 0 {
            signs.since = at;
        }
        signs.count = signs.count.saturating_add(1);
        signs.busy = signs.busy.saturating_add(end.saturating_sub(at).into());
        signs.until = end;
        signs.carried = carried;
        if up.saturating_add(down) > SMALL {
            // Counted alone: a large exchange is no beat, and many would push the beats out of the list.
            return;
        }
        signs.small = signs.small.saturating_add(1);
        line.listed = line.listed.saturating_add(1);
        let small = |bytes: u32| u16::try_from(bytes).unwrap_or(u16::MAX);
        let sign = Sign {
            at,
            end,
            line: id,
            up: small(up),
            down: small(down),
            began,
            shown: self.shown,
            carried,
        };
        let place = self.signs.partition_point(|other| other.at <= at);
        room(&mut self.signs, 16);
        self.signs.insert(place, sign);
        self.over = None;
        if self.signs.len() >= self.full {
            self.fold();
        }
    }

    /// Whether a stretch can have ended in a silence: it is a long one, or the time before it was filled by gaps of a rhythm short
    /// enough. It spares the look at every sign of life.
    fn may_end(&self, silence: u32) -> bool {
        if silence > QUIET {
            return true;
        }
        // Two beats are two exchanges of one connection, so no rhythm is shorter than their gap: signs that come together, as of
        // many connections at once, ask for no look.
        if !ends(silence, Some(GAP)) {
            return false;
        }
        let (mut short, mut count, mut total) = (0u64, 0u64, 0u64);
        let backwards = self.signs.iter().rev();
        backwards
            .clone()
            .zip(backwards.skip(1))
            .any(|(sign, before)| {
                let gap = u64::from(sign.at.saturating_sub(before.at));
                total = total.saturating_add(gap);
                if times(SILENCE, gap.saturating_sub(1)) <= times(SAME.saturating_add(100), silence)
                {
                    short = short.saturating_add(gap);
                    count = count.saturating_add(1);
                }
                count >= TIMES && share(short, FILLS, total)
            })
    }

    /// The list's stretch ended, if it had one: the app was in use `until` then, and what follows counts from there; or there was
    /// a silence, and each connection counts from its last sign of life, as long as the next stretch's rhythm allows.
    fn end(&mut self, until: Option<u32>) {
        self.before = self.look(&self.signs, self.kept).or(self.before);
        for line in &mut self.lines {
            if let Some(until) = until {
                line.begun = line.begun.max(until);
                line.base = self.carried;
            } else if line.signs.count > 0 {
                line.begun = line.signs.until;
                line.base = line.signs.carried;
            }
            line.before = None;
            line.listed = 0;
            line.signs = Signs::default();
        }
        self.signs.clear();
        self.head = None;
        self.over = None;
        self.forget_ended();
    }

    /// The older half of a full list goes, and what it came to is kept.
    fn fold(&mut self) {
        let stays = self.signs.split_off(self.signs.len() / 2);
        let going = std::mem::replace(&mut self.signs, stays);
        self.head = self.look(&going, 0).zip(newest(&going));
        self.over = None;
        for sign in going {
            if let Some(line) = self.line_mut(sign.line) {
                line.before = Some(sign.end);
                line.listed = line.listed.saturating_sub(1);
            }
        }
        self.forget_ended();
    }

    fn forget_ended(&mut self) {
        self.lines.retain(|line| !line.ended || line.listed > 0);
    }

    // --- The rule ---

    /// The statement at `now`: of the stretch that the newest sign of life ends, or else of the last one before it.
    pub(super) fn read(&mut self, now: u32) -> Option<Said> {
        self.over(now);
        self.look(&self.signs, self.kept).or(self.before)
    }

    /// What the signs of life `listed` come to: the app's rhythm, else the server's, else one connection's with none; and whether
    /// the app's notification could show in that time, which every sign up to its end tells, one that it is not of too.
    fn look(&self, listed: &[Sign], least: u32) -> Option<Said> {
        #[cfg(test)]
        self.looks.set(self.looks.get().saturating_add(1));
        if listed.is_empty() {
            return None;
        }
        let answered = self.chosen(listed, false);
        let mut said = self
            .steady(&answered, Side::App, least)
            .or_else(|| self.steady(&self.chosen(listed, true), Side::Server, least))
            .or_else(|| self.uneven(&answered, least))?;
        let mut before = listed.iter().filter(|sign| sign.at <= said.until);
        said.noted = before.any(|sign| sign.shown > said.begun);
        Some(said)
    }

    /// The small signs of life of the connections that are kept. What the server alone said counts only where `alone` asks for it.
    fn chosen(&self, listed: &[Sign], alone: bool) -> Vec<Sign> {
        listed
            .iter()
            .filter(|sign| {
                (alone || sign.up > 0) && self.line(sign.line).is_some_and(|line| line.signs.kept())
            })
            .copied()
            .collect()
    }

    /// For each sign of life, the end of the one before it on its connection, folded ones included; none for its first.
    fn before(&self, signs: &[Sign]) -> Vec<Option<u32>> {
        let mut last: HashMap<u32, u32> = crate::map();
        signs
            .iter()
            .map(|sign| {
                let before = last.insert(sign.line, sign.end);
                before.or_else(|| self.line(sign.line).and_then(|line| line.before))
            })
            .collect()
    }

    /// From when a connection was open to its sign of life `sign`: from the one before on it, which ended at `before`; for its first,
    /// from when the connection counts, unless that is a silence too long. And whether it is such a first.
    fn since(&self, sign: &Sign, before: Option<u32>, rhythm: Option<u32>) -> (u32, bool) {
        if let Some(before) = before {
            return (before, false);
        }
        let begun = self.line(sign.line).map_or(sign.at, |line| line.begun);
        if ends(sign.at.saturating_sub(begun), rhythm) {
            (sign.at, false)
        } else {
            (begun, true)
        }
    }

    /// The stretch with a rhythm, from the newest sign of life backwards: the shortest that has one says which, and it goes back
    /// as far as that rhythm does. The beats of one side alone make the gaps, so that a message of the other's splits none; one
    /// that falls together with a beat hides it, so that where fewer gaps than make a rhythm are left before, the stretch begins
    /// at its beginning.
    fn steady(&self, signs: &[Sign], by: Side, least: u32) -> Option<Said> {
        let to_next = to_next(signs, by);
        let ended = self.before(signs);
        let silences = silences(signs);
        let oldest = to_next.iter().position(Option::is_some)?;
        let mut gaps: Vec<Gap> = Vec::new();
        let (mut total, mut close, mut silence) = (0u64, 0u64, 0u32);
        let mut rhythm: Option<u32> = None;
        let mut best: Option<(usize, u64, u64)> = None;
        // Where the stretch begins, and how many gaps are left between there and the last one of the rhythm.
        let (mut first, mut left) = (0, 0u64);
        // The silence after the sign, which was the one before the last looked at.
        let mut after = 0;
        for (i, (&new, &before)) in to_next.iter().zip(&silences).enumerate().rev() {
            silence = silence.max(std::mem::replace(&mut after, before));
            if rhythm.is_some() && ends(silence, rhythm) {
                first = i.saturating_add(1);
                break;
            }
            let Some(new) = new else {
                continue;
            };
            total = total.saturating_add(new.into());
            if let Some(rhythm) = rhythm {
                // As far back as the same gap fills enough of the time, and begun by one of them.
                left = left.saturating_add(1);
                if near(new, rhythm) {
                    close = close.saturating_add(new.into());
                    if share(close, FILLS, total) {
                        best = Some((i, close, total));
                        left = 0;
                    }
                }
                continue;
            }
            add(&mut gaps, new);
            // The whole of a stretch, or its newest part alone, whose beginning is this rule's own choice.
            let whole = |rhythm: u32| i == oldest || ends(before, Some(rhythm));
            let top = gaps
                .iter()
                .filter(|gap| {
                    let few = gap.count < CHOSEN;
                    (!few || (gap.count >= TIMES && whole(gap.seconds)))
                        && share(gap.count, MOST, many(gaps.len()))
                        && share(gap.sum, if few { FEW } else { FILLS }, total)
                        && !ends(silence, Some(gap.seconds))
                        && (near(new, gap.seconds) || whole(gap.seconds))
                })
                .max_by_key(|gap| (gap.sum, std::cmp::Reverse(gap.seconds)));
            let Some(&Gap { seconds: top, .. }) = top else {
                continue;
            };
            let begins = if whole(top) {
                start(&silences, i, Some(top))
            } else {
                i
            };
            let goes_on = self.head.is_some() && begins == 0;
            let walked = self.walk((signs, &ended), begins, Some(top), None);
            if !goes_on && walked.is_none_or(|(_, seconds)| seconds < least) {
                continue;
            }
            let mut those: Vec<u64> = gaps
                .iter()
                .filter(|gap| near(gap.seconds, top))
                .map(|gap| gap.seconds.into())
                .collect();
            let found = median(&mut those);
            rhythm = Some(found);
            close = gaps
                .iter()
                .map(|gap| gap.seconds)
                .filter(|&g| near(g, found))
                .fold(0, |sum, gap| sum.saturating_add(gap.into()));
            best = Some((i, close, total));
        }
        let mut best = best?;
        if left < TIMES && share(close, FILLS, total) {
            best = (first, close, total);
        }
        let (begins, close, total) = best;
        self.tell(
            signs,
            (begins, begins == 0),
            rhythm.map(|r| (r, by)),
            (close, total),
            least,
        )
    }

    /// The stretch with no rhythm: one connection's alone, on which the server began some of the exchanges.
    fn uneven(&self, signs: &[Sign], least: u32) -> Option<Said> {
        let mut best: Option<Said> = None;
        for (i, sign) in signs.iter().enumerate() {
            if signs.iter().take(i).any(|other| other.line == sign.line) {
                continue;
            }
            let those: Vec<Sign> = signs
                .iter()
                .copied()
                .filter(|s| s.line == sign.line)
                .collect();
            let begins = start(&silences(&those), those.len(), None);
            if let Some(found) = self.tell(&those, (begins, begins == 0), None, (0, 0), least)
                && best.is_none_or(|best| (found.until, found.seconds) > (best.until, best.seconds))
            {
                best = Some(found);
            }
        }
        best
    }

    /// The stretch from the sign `start` on: when it begins, and the seconds in which a connection was open in it, two at once
    /// counted once; with `reached`, those after it alone.
    fn walk(
        &self,
        (signs, ended): (&[Sign], &[Option<u32>]),
        start: usize,
        rhythm: Option<u32>,
        reached: Option<u32>,
    ) -> Option<(u32, u32)> {
        let mut stretch = signs.iter().zip(ended).skip(start).peekable();
        let &(first, &ended) = stretch.peek()?;
        let (since, counts) = self.since(first, ended, rhythm);
        let begun = if counts { since } else { first.at };
        let (mut seconds, mut reached) = (0u32, reached.unwrap_or(begun));
        for (sign, &ended) in stretch {
            let (before, _) = self.since(sign, ended, rhythm);
            seconds = seconds.saturating_add(sign.end.saturating_sub(reached.max(before)));
            reached = reached.max(sign.end);
        }
        Some((begun, seconds))
    }

    /// The statement of the stretch from the sign `start` on, if it lasts and holds what it must; `whole` where the list holds
    /// nothing of it before, so that it may go on from what was folded away.
    fn tell(
        &self,
        signs: &[Sign],
        (start, whole): (usize, bool),
        rhythm: Option<(u32, Side)>,
        (near, total): (u64, u64),
        least: u32,
    ) -> Option<Said> {
        let until = signs.get(..=start)?;
        let head = self
            .head
            .filter(|head| whole && goes_on(head, until, rhythm, (near, total)));
        let start = if head.is_some() { 0 } else { start };
        let reached = head.map(|(head, _)| head.until);
        let ended = self.before(signs);
        let (begun, seconds) = self.walk((signs, &ended), start, rhythm.map(|r| r.0), reached)?;
        let those = signs.get(start..)?;
        let first = those.first()?;
        let latest = newest(those)?;
        let base = if begun < first.at {
            self.line(first.line)
                .map_or(first.before(), |line| line.base)
        } else {
            first.before()
        };
        let count = |n: usize| u32::try_from(n).unwrap_or(u32::MAX);
        let firsts = those
            .iter()
            .enumerate()
            .filter(|&(i, sign)| those.iter().take(i).all(|other| other.line != sign.line))
            .map(|(_, sign)| sign);
        let mut said = Said {
            begun,
            until: latest.end,
            seconds,
            lines: count(firsts.clone().count()),
            signs: count(those.len()),
            rhythm,
            server: count(
                those
                    .iter()
                    .filter(|sign| sign.began == Began::Server && sign.up > 0)
                    .count(),
            ),
            sent: latest.carried[0].saturating_sub(base[0]),
            received: latest.carried[1].saturating_sub(base[1]),
            // Of all the signs listed ([`List::look`]).
            noted: false,
            answered: those.iter().any(|sign| sign.up > 0),
            near,
            total,
        };
        if let Some((head, end)) = head {
            // A connection open across the fold is counted once.
            let across = firsts.filter(|sign| {
                self.line(sign.line)
                    .is_some_and(|line| line.before.is_some())
            });
            said = Said {
                begun: head.begun,
                seconds: head.seconds.saturating_add(seconds),
                lines: head
                    .lines
                    .saturating_add(said.lines)
                    .saturating_sub(count(across.count()))
                    .max(1),
                signs: head.signs.saturating_add(said.signs),
                server: head.server.saturating_add(said.server),
                sent: head
                    .sent
                    .saturating_add(latest.carried[0].saturating_sub(end.carried[0])),
                received: head
                    .received
                    .saturating_add(latest.carried[1].saturating_sub(end.carried[1])),
                answered: head.answered || said.answered,
                near: head.near.saturating_add(near),
                total: head.total.saturating_add(total),
                ..said
            };
        }
        let holds = rhythm.is_some() || (said.server >= BEGUN && said.signs >= EXCHANGES);
        (said.seconds >= least && holds).then_some(said)
    }
}

/// Whether the stretch whose first signs of life are `signs` goes on from what was folded away: the same side's beat with the
/// same rhythm, or the same connection; and no silence too long between.
fn goes_on(
    (head, end): &(Said, Sign),
    signs: &[Sign],
    rhythm: Option<(u32, Side)>,
    (close, total): (u64, u64),
) -> bool {
    let alike = match (rhythm, head.rhythm) {
        (Some((rhythm, by)), Some((before, side))) => {
            by == side
                && near(before, rhythm)
                && share(
                    head.near.saturating_add(close),
                    FILLS,
                    head.total.saturating_add(total),
                )
        }
        (None, None) => signs.first().is_some_and(|first| first.line == end.line),
        _ => false,
    };
    let mut until = head.until;
    alike
        && signs.iter().all(|sign| {
            let silence = sign
                .at
                .saturating_sub(std::mem::replace(&mut until, sign.end));
            !ends(silence, rhythm.map(|r| r.0))
        })
}

/// The sign of life that ends last; of two that end together, on two connections, the one after which more was carried.
fn newest(signs: &[Sign]) -> Option<Sign> {
    signs
        .iter()
        .copied()
        .max_by_key(|sign| (sign.end, sign.carried))
}

// --- Between the live view and the lists ---

/// What happened on a connection of a destination, not told to its list yet.
#[derive(Clone, Copy, Debug)]
pub(super) enum Happened {
    /// A second placed in a state, `at` left for the list's own time, on a connection that opened in the second `born` of the
    /// wall clock.
    Second { born: u64, second: Second },
    /// A second whose state is not known.
    Unknown,
    /// Its first side closed.
    Closed,
}

/// What happened, as it waits: small, since a minute's seconds of all an app's connections can wait at once. A second's bytes stay
/// at the most that 32 bits hold, and the wall clock's seconds do until 2106.
#[derive(Clone, Copy, Debug)]
struct Wait {
    at: u32,
    line: u32,
    /// The second the connection opened in, and its bytes in this one, for [`Happened::Second`].
    born: u32,
    up: u32,
    down: u32,
    what: What,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum What {
    Second {
        first: Side,
        last: Side,
        acked: bool,
        noted: bool,
    },
    Unknown,
    Closed,
}

impl Wait {
    fn new(second: u64, line: u32, happened: Happened) -> Self {
        let least = |n: u64| u32::try_from(n).unwrap_or(u32::MAX);
        let (born, up, down, what) = match happened {
            Happened::Second { born, second: s } => {
                let what = What::Second {
                    first: s.first,
                    last: s.last,
                    acked: s.acked,
                    noted: s.noted,
                };
                (least(born), least(s.up), least(s.down), what)
            }
            Happened::Unknown => (0, 0, 0, What::Unknown),
            Happened::Closed => (0, 0, 0, What::Closed),
        };
        Self {
            at: least(second),
            line,
            born,
            up,
            down,
            what,
        }
    }
}

/// What a destination of the live view keeps for the rule: its list, once it had a TCP connection, and what was counted since
/// the list was told last, each with its second of the wall clock and its connection.
#[derive(Debug, Default)]
pub(super) struct Place {
    list: Option<Box<List>>,
    waits: Vec<Wait>,
    /// The latest time the list was told of: what comes later with an earlier one, as a second placed late or a clock that was
    /// set back leaves it, is told as of then, so that the list's time never goes back.
    told: u32,
}

impl Place {
    pub(super) fn note(&mut self, second: u64, line: u32, what: Happened) {
        self.waits.push(Wait::new(second, line, what));
    }

    /// How many bytes its list takes.
    pub(super) fn weight(&self) -> usize {
        self.list.as_ref().map_or(0, |list| {
            size_of::<List>()
                .saturating_add(bytes(&list.lines))
                .saturating_add(bytes(&list.signs))
        })
    }

    /// How many signs of life its list holds.
    pub(super) fn signs(&self) -> usize {
        self.list.as_ref().map_or(0, |list| list.signs.len())
    }

    /// Gives way, as one of the app whose lists take the most: the older half of its signs is folded away, whose time stays
    /// told where one rhythm goes through it; and a list of few goes whole, so that what follows counts from there.
    pub(super) fn lighten(&mut self) {
        match self.list.as_mut() {
            Some(list) if list.signs.len() >= FOLDED => {
                list.fold();
                list.lines.shrink_to_fit();
            }
            _ => self.list = None,
        }
    }

    /// Whether nothing is known of it any more: its connections ended, and none was kept.
    pub(super) fn spent(&self) -> bool {
        self.waits.is_empty()
            && self.list.as_ref().is_none_or(|list| {
                list.lines.is_empty() && list.signs.is_empty() && list.before.is_none()
            })
    }

    /// How much waits to be told to its list.
    #[cfg(test)]
    pub(super) fn waits(&self) -> usize {
        self.waits.len()
    }

    /// Whether a list or what waits for one is there, so that what happens later is noted too.
    pub(super) fn follows(&self) -> bool {
        self.list.is_some() || !self.waits.is_empty()
    }

    /// Two destinations came to be one: the list that holds more stays, since two cannot be told apart in one.
    pub(super) fn merge(&mut self, from: Self) {
        if from.signs() > self.signs() {
            self.list = from.list;
        }
        self.waits.extend(from.waits);
    }

    /// Tells the list what happened, in the order of time: the app's uses and notifications before what its connections did in
    /// the same second.
    fn stand(&mut self, uid: u32, step: &Step, before: (u32, u32)) {
        enum Event {
            Used(u32),
            Noted(u32),
            On(Wait),
        }
        if !self.follows() {
            return;
        }
        let mut events: Vec<(u32, u8, Event)> = Vec::new();
        for wait in std::mem::take(&mut self.waits) {
            let order = if wait.what == What::Closed { 2 } else { 1 };
            events.push((
                step.clocks.since_boot(wait.at.into()),
                order,
                Event::On(wait),
            ));
        }
        for &(from, until) in &step.blind {
            events.push((from, 0, Event::Used(until)));
        }
        let of = |first: bool| {
            step.apps
                .partition_point(|used| used.uid < uid || (!first && used.uid == uid))
        };
        for used in step.apps.get(of(true)..of(false)).unwrap_or_default() {
            let until = used.until;
            let what = if used.shown {
                Event::Noted(until)
            } else {
                Event::Used(until)
            };
            events.push((used.from, 0, what));
        }
        crate::sort_by(&mut events, |(a, first, _), (b, second, _)| {
            (a, first).cmp(&(b, second))
        });
        // Made before anything is told, so that a use the same reading told of before its first second is not lost.
        let list = self
            .list
            .get_or_insert_with(|| Box::new(List::new(bounds(), before.0, before.1)));
        // The last second whose state was not known: one of many connections at once ends each stretch as well as all do.
        let mut unknown = None;
        for (at, _, event) in events {
            let at = at.max(self.told);
            self.told = at;
            match event {
                Event::Used(until) => list.used(at, until),
                Event::Noted(until) => list.noted(at, until),
                Event::On(wait) => match wait.what {
                    What::Second {
                        first,
                        last,
                        acked,
                        noted,
                    } => {
                        if !list.knows(wait.line) {
                            list.opened(wait.line, step.clocks.opened(wait.born.into()).min(at));
                        }
                        let second = Second {
                            at,
                            up: wait.up.into(),
                            down: wait.down.into(),
                            first,
                            last,
                            acked,
                            noted,
                        };
                        list.second(wait.line, &second);
                    }
                    What::Unknown if unknown == Some(at) => {}
                    What::Unknown => {
                        unknown = Some(at);
                        list.used(at, at.saturating_add(1));
                    }
                    What::Closed => list.closed(wait.line, at),
                },
            }
        }
        if self.spent() {
            self.list = None;
        }
    }

    /// Whether its list was full once and went on.
    #[cfg(test)]
    fn folded(&self) -> bool {
        self.list.as_ref().is_some_and(|list| list.head.is_some())
    }

    /// What is stated of it at the moment `now`, in seconds since the phone started.
    fn read(&mut self, now: u32) -> Option<Said> {
        self.list.as_mut()?.read(now)
    }
}

/// The signs of life a list has at least where its older half is folded to make room for others ([`Place::lighten`]): half of
/// them still make a rhythm.
const FOLDED: usize = 16;

/// The most bytes that all lists take together, as they are left after each telling. At a beat each 30 s a night's list holds
/// 128 to 256 signs, 5 to 10 kB: room for some fifty such places.
pub(super) const MOST_BYTES: usize = 480 * 1024;

/// How long a stretch lasts and how many signs of life a list holds. The lab's build folds its lists after half an hour of its
/// fastest messenger, so that a night of an hour tries what a night of eight does (`lab/own-connection/check.py`).
fn bounds() -> (u32, usize) {
    (
        KEPT,
        if cfg!(all(feature = "lab-trace", not(test))) {
            64
        } else {
            FULL
        },
    )
}

/// The wall clock's seconds less the time since the phone started, as they were and as they are: the lists' times are the
/// second, which a clock that is set does not move.
#[derive(Clone, Copy, Debug)]
struct Clocks {
    now: i64,
    before: i64,
    /// Up to when the lists were told, since the phone started.
    told: u32,
}

impl Clocks {
    /// A second of the wall clock since the phone started, by the clock of now and by the one of before.
    fn both(&self, second: u64) -> (u32, u32) {
        let by = |offset: i64| {
            let second = i64::try_from(second).unwrap_or(i64::MAX);
            u32::try_from(second.saturating_sub(offset).max(0)).unwrap_or(u32::MAX)
        };
        (by(self.now), by(self.before))
    }

    /// A second of the wall clock since the phone started: by the clock of now, but by the one of before where that puts it
    /// before what was told already, as a second counted before the clock was set ahead.
    fn since_boot(&self, second: u64) -> u32 {
        let (now, before) = self.both(second);
        if now < self.told && before >= self.told {
            before
        } else {
            now
        }
    }

    /// The second a connection opened in, since the phone started: the later of the two, since which clock it was read by is not
    /// known, and no connection is told open longer than it was.
    fn opened(&self, second: u64) -> u32 {
        let (now, before) = self.both(second);
        now.max(before)
    }
}

/// A time in which an app was in use, or its notification could show.
#[derive(Clone, Copy, Debug)]
struct Used {
    uid: u32,
    from: u32,
    until: u32,
    shown: bool,
}

/// What the readings told since the lists were told last.
#[derive(Debug)]
struct Step {
    clocks: Clocks,
    /// The times no reading covers, or in which one knew nothing.
    blind: Vec<(u32, u32)>,
    apps: Vec<Used>,
    /// The services that no notification can show: the app, from when, until when.
    services: Vec<(u32, u32, u32)>,
    until: u32,
}

/// What the readings told of an app: up to when it was in use, and up to when its notification could show; and the latest times
/// in which it ran a foreground service that no notification can show.
#[derive(Debug, Default)]
struct Seen {
    used: u32,
    shown: u32,
    served: Vec<(u32, u32)>,
}

/// The most apps [`Standing`] knows of, those told of the latest.
const SEEN: usize = 512;

/// The most services' times it keeps of an app, the latest.
const SERVED: usize = 8;

impl Seen {
    /// The last moment anything was told of it.
    fn last(&self) -> u32 {
        let served = self.served.last().map_or(0, |served| served.1);
        self.used.max(self.shown).max(served)
    }

    /// It ran a service from `from` to `until`: a time that the readings tell in pieces is one.
    fn serves(&mut self, from: u32, until: u32) {
        if let Some(last) = self.served.last_mut()
            && from <= last.1.saturating_add(1)
            && until >= last.0
        {
            *last = (last.0.min(from), last.1.max(until));
            return;
        }
        if self.served.len() >= SERVED {
            self.served.remove(0);
        }
        self.served.push((from, until));
    }
}

/// What the rule follows of every app: when it was last in use, and up to when its notification could show, so that a connection
/// that opens later counts from there. Memory alone, forgotten with the live view.
#[derive(Debug, Default)]
pub(super) struct Standing {
    /// The wall clock less the time since the phone started, in seconds.
    offset: Option<i64>,
    /// The readings not told to the lists yet.
    told: Vec<Told>,
    /// Up to when the readings told, since the phone started.
    until: Option<u32>,
    seen: HashMap<u32, Seen>,
    /// Nothing before this counts, whatever the app: the last clear of the live view.
    floor: u32,
    /// When the lab was told last.
    #[cfg(feature = "lab-trace")]
    lab: u32,
}

/// Seconds between two of the lab's readings of the rule.
#[cfg(feature = "lab-trace")]
const LAB_EVERY: u32 = 300;

impl Standing {
    /// The moment of the lab's next reading, if it has come: since the phone started, and by the wall clock.
    #[cfg(feature = "lab-trace")]
    pub(super) fn lab(&mut self) -> Option<(u32, i64)> {
        let (boot, wall) = self.until()?;
        (boot >= self.lab.saturating_add(LAB_EVERY)).then(|| {
            self.lab = boot;
            (boot, wall)
        })
    }

    pub(super) fn tell(&mut self, told: &Told) {
        self.told.push(told.clone());
    }

    /// The live view was cleared at the wall clock's `now`, in milliseconds: nothing of before stays but the clocks.
    pub(super) fn cleared(self, now: u64) -> Self {
        let offset = self.offset.unwrap_or(0);
        let clocks = Clocks {
            now: offset,
            before: offset,
            told: 0,
        };
        Self {
            floor: self
                .offset
                .map_or(0, |_| clocks.since_boot(now.div_ceil(1000))),
            offset: self.offset,
            until: self.until,
            ..Self::default()
        }
    }

    /// What is to be told now, `now` being the wall clock in milliseconds and the time since the phone started, `None` for the
    /// clock as it was. Nothing before the first reading of the clock.
    fn step(&mut self, now: Option<(u64, Duration)>) -> Option<Step> {
        let before = self.offset;
        if let Some((wall, boot)) = now.filter(|(_, boot)| *boot != Duration::MAX) {
            let boot = i64::try_from(boot.as_millis()).ok()?;
            let apart = i64::try_from(wall).ok()?.saturating_sub(boot);
            // Whole seconds, moved only by a clock that was set, not by one that is kept right.
            let moved = |before: i64| apart.saturating_sub(before.saturating_mul(1_000));
            if before.is_none_or(|before| !(-500..1_500).contains(&moved(before))) {
                self.offset = Some(apart.div_euclid(1_000));
            }
        }
        let clocks = Clocks {
            now: self.offset?,
            before: before.or(self.offset)?,
            told: self.until.unwrap_or(0),
        };
        let mut step = Step {
            clocks,
            blind: Vec::new(),
            apps: Vec::new(),
            services: Vec::new(),
            until: self.until.unwrap_or(0),
        };
        for told in std::mem::take(&mut self.told) {
            let (from, until) = (
                clocks.since_boot(told.from / 1_000),
                clocks.since_boot(told.until / 1_000),
            );
            if told.known != Known::States {
                step.blind.push((from.min(step.until), until));
            } else if from > step.until.saturating_add(1) {
                step.blind.push((step.until, from));
            }
            step.until = step.until.max(until);
            step.apps.extend(
                told.intervals
                    .iter()
                    .filter(|i| i.state != State::Background)
                    .map(|i| Used {
                        uid: i.uid,
                        from: clocks.since_boot(i.from / 1_000),
                        until: clocks.since_boot(i.until.div_ceil(1_000)),
                        shown: i.state == State::Notification,
                    }),
            );
            step.services.extend(told.services.iter().map(|s| {
                let until = clocks.since_boot(s.until.div_ceil(1_000));
                (s.uid, clocks.since_boot(s.from / 1_000), until)
            }));
        }
        // By app, each app's in the order told.
        crate::sort_by(&mut step.apps, |a, b| a.uid.cmp(&b.uid));
        Some(step)
    }

    /// Tells the lists of `places`, each with its app, what was counted and what the readings told since the last time.
    pub(super) fn stand<'a>(
        &mut self,
        now: Option<(u64, Duration)>,
        places: impl Iterator<Item = (u32, &'a mut Place)>,
    ) {
        let Some(step) = self.step(now) else {
            // There is no clock to tell it by: nothing waits for one, or it would wait without an end.
            self.told.clear();
            places.for_each(|(_, place)| place.waits.clear());
            return;
        };
        for (uid, place) in places {
            let (used, shown) = self.seen.get(&uid).map_or((0, 0), |s| (s.used, s.shown));
            place.stand(uid, &step, (used.max(self.floor), shown));
        }
        // What came before a clear is told again by the first reading after it, and is not taken.
        for used in step.apps.iter().filter(|used| used.until > self.floor) {
            let seen = self.seen.entry(used.uid).or_default();
            let of = if used.shown {
                &mut seen.shown
            } else {
                &mut seen.used
            };
            *of = (*of).max(used.until);
        }
        for &(uid, from, until) in step.services.iter().filter(|s| s.2 > self.floor) {
            let seen = self.seen.entry(uid).or_default();
            seen.serves(from.max(self.floor), until);
        }
        self.forget_seen();
        for &(_, until) in &step.blind {
            self.floor = self.floor.max(until);
        }
        self.until = Some(step.until);
    }

    /// Past [`SEEN`] apps, the one of which nothing was told for the longest goes. What it is no longer known to have been used
    /// in counts for no app then, so that nothing is ever stated over a use that was forgotten.
    fn forget_seen(&mut self) {
        while self.seen.len() > SEEN {
            let oldest = self.seen.iter().min_by_key(|(uid, s)| (s.last(), **uid));
            let Some(gone) = oldest.map(|(&uid, _)| uid) else {
                return;
            };
            if let Some(gone) = self.seen.remove(&gone) {
                self.floor = self.floor.max(gone.used);
            }
        }
    }

    /// The statement of `place`, of the app `uid`, as "Now" draws it: its times by the wall clock.
    pub(super) fn tells(&self, uid: u32, place: &mut Place) -> Option<Kept> {
        let said = self.read(place)?;
        let offset = self.offset?;
        let wall = |at: u32| {
            let seconds = i64::from(at).saturating_add(offset);
            u64::try_from(seconds).unwrap_or(0).saturating_mul(1_000)
        };
        // By a clock set to before the phone started, a time can fall before 1970: such a statement has no time to tell, and the
        // view that refuses it would show nothing at all.
        if wall(said.begun) >= wall(said.until) {
            return None;
        }
        let served = self.seen.get(&uid).is_some_and(|seen| {
            let within = |&(from, until): &(u32, u32)| from < said.until && until > said.begun;
            seen.served.iter().any(within)
        });
        Some(Kept {
            begun: wall(said.begun),
            until: wall(said.until),
            seconds: said.seconds,
            lines: said.lines,
            rhythm: said.rhythm.map(|(gap, by)| (gap, by == Side::Server)),
            sent: said.sent,
            received: said.received,
            noted: said.noted,
            answered: said.answered,
            served,
        })
    }

    /// Up to when the lists were told, in seconds since the phone started and by the wall clock.
    #[cfg(feature = "lab-trace")]
    pub(super) fn until(&self) -> Option<(u32, i64)> {
        self.until
            .zip(self.offset)
            .map(|(until, offset)| (until, i64::from(until).saturating_add(offset)))
    }

    /// The statement of `place` now.
    pub(super) fn read(&self, place: &mut Place) -> Option<Said> {
        place.read(self.until?)
    }
}

#[cfg(test)]
#[allow(
    clippy::arithmetic_side_effects,
    clippy::indexing_slicing,
    clippy::unreachable
)]
mod tests {
    use super::super::activity::tests::{BACKGROUND, T, UID, flow, telling_at, told};
    use super::super::clock::{Clock, ManualClock};
    use super::super::logbook::FlowBytes;
    use super::super::{Chain, Via};
    use super::super::{Shared, lock};
    use super::*;
    use crate::packet::{TCP, UDP};
    use crate::snapshot::KeptOff;
    use crate::states::Screen;
    use std::sync::Arc;

    /// The rule answers every case as lab/own-connection/rule.py does, which wrote them (`cases.py`): the named ones, whose
    /// answers were set down by hand first, and made-up ones.
    #[test]
    fn the_rule_answers_as_the_labs() {
        let side = |word: &str| if word == "s" { Side::Server } else { Side::App };
        let mut list = List::new((KEPT, FULL), 0, 0);
        let (mut name, mut answers) = ("", 0);
        for line in include_str!("../../testdata/standing-cases.txt").lines() {
            let words: Vec<&str> = line.split(' ').collect();
            let number = |i: usize| {
                words
                    .get(i)
                    .and_then(|w| w.parse::<u32>().ok())
                    .unwrap_or(0)
            };
            match words[0] {
                "case" => {
                    name = words[1];
                    let bounds = (number(2), usize::try_from(number(3)).unwrap_or(0));
                    // The first case has the lab's own bounds, which are the product's.
                    assert!(name != "steady" || bounds == (KEPT, FULL), "{bounds:?}");
                    list = List::new(bounds, 0, 0);
                }
                "o" => list.opened(number(1), number(2)),
                "c" => list.closed(number(1), number(2)),
                "u" => list.used(number(1), number(2)),
                "n" => list.noted(number(1), number(2)),
                "s" => list.second(
                    number(1),
                    &Second {
                        at: number(2),
                        up: number(3).into(),
                        down: number(4).into(),
                        first: side(words[5]),
                        last: side(words[6]),
                        acked: words[7] == "1",
                        noted: words[8] == "1",
                    },
                ),
                "r" => {
                    let said = list
                        .read(number(1))
                        .map_or("-".to_owned(), |said| said.to_string());
                    assert_eq!(said, words[3..].join(" "), "{name}, at {}", words[1]);
                    answers += 1;
                }
                _ => assert!(line.starts_with('#'), "{line}"),
            }
        }
        assert!(answers > 1_000, "{answers} answers");
    }

    /// A made-up generator (`SplitMix64`), so that each run draws the same.
    struct Draws(u64);

    impl Draws {
        fn unit(&mut self) -> f64 {
            self.0 = self.0.wrapping_add(0x9e37_79b9_7f4a_7c15);
            let mut z = self.0;
            z = (z ^ (z >> 30)).wrapping_mul(0xbf58_476d_1ce4_e5b9);
            z = (z ^ (z >> 27)).wrapping_mul(0x94d0_49bb_1331_11eb);
            f64::from(u32::try_from((z ^ (z >> 31)) >> 32).unwrap_or(0)) / f64::from(u32::MAX)
        }

        #[allow(clippy::cast_possible_truncation, clippy::cast_sign_loss)]
        fn after(&mut self, mean: f64) -> u32 {
            (-mean * (1.0 - self.unit()).max(1e-9).ln())
                .round()
                .max(1.0) as u32
        }
    }

    /// Whether an hour of one connection is stated at a reading, each five minutes from the tenth on: the app asks at random
    /// times, `mean` seconds apart, and the server answers some of it `late`.
    fn asks_at_random(draws: &mut Draws, mean: f64, late: f64) -> bool {
        let mut list = List::new((KEPT, FULL), 0, 0);
        list.opened(1, 1_000);
        let (mut at, mut reading, mut stated) = (1_000, 1_600, false);
        let second = |at, up, down, first, last| Second {
            at,
            up,
            down,
            first,
            last,
            acked: true,
            noted: false,
        };
        while at < 4_600 {
            at += draws.after(mean);
            while reading <= at.min(4_600) {
                stated |= list.read(reading).is_some();
                reading += 300;
            }
            if draws.unit() < late {
                list.second(1, &second(at, 216, 0, Side::App, Side::App));
                // Behind the late answer goes the next request, at every second one.
                let next = draws.unit() < 0.5;
                at += 6 + draws.after(5.0);
                let ends = if next { Side::App } else { Side::Server };
                list.second(
                    1,
                    &second(at, if next { 216 } else { 0 }, 520, Side::Server, ends),
                );
            } else {
                list.second(1, &second(at, 216, 520, Side::App, Side::Server));
            }
        }
        stated
    }

    /// Requests at random times pass for a rhythm by chance alone: at most two hours in a thousand of such a connection have a
    /// reading that states one. Seven thousand of each kind gave 0.7 and 0.5 in a thousand
    /// (docs/spikes/2026-12-bh7-own-connection.md); under the rule of before the audit, 15 to 30 in a hundred.
    #[test]
    fn requests_at_random_are_seldom_stated() {
        for late in [0.0, 0.15] {
            let mut draws = Draws(7);
            let means = [20.0, 45.0, 90.0, 150.0, 240.0, 420.0, 900.0];
            let stated: usize = means
                .iter()
                .map(|&mean| {
                    (0..500)
                        .filter(|_| asks_at_random(&mut draws, mean, late))
                        .count()
                })
                .sum();
            assert!(
                stated <= 7,
                "{stated} of 3,500 stated, with {late} of the answers late"
            );
        }
    }

    /// Whatever is told, in whatever order of time and with whatever sizes, the rule answers and does not panic, which in a
    /// release build would end the network part.
    #[test]
    fn no_history_makes_it_panic() {
        let mut draws = Draws(11);
        #[allow(clippy::cast_possible_truncation, clippy::cast_sign_loss)]
        let mut below = |n: u32| (draws.unit() * f64::from(n)) as u32;
        let (mut stated, mut folded) = (0, 0);
        for history in 0..600 {
            // Of every three, one is all strange events, one has some among a beat, and one is a beat and messages alone.
            let strange = [100, 3, 0][history % 3];
            let full = usize::try_from(below(80)).unwrap_or(0);
            let mut list = List::new((below(700), full), below(100), 0);
            let (mut at, every) = (1_000_u32, 5 + below(60));
            for n in 0..400 {
                let odd = below(100) < strange;
                at = match below(20) {
                    0 if odd => below(5_000),
                    1 if odd => u32::MAX - below(3),
                    _ if odd => at.wrapping_add(below(90)),
                    _ => at.wrapping_add(every),
                };
                let id = if odd { below(4) } else { 0 };
                match below(12) {
                    0 if odd => list.opened(id, at),
                    1 if odd => list.closed(id, at),
                    2 if odd => list.used(at, below(8_000)),
                    3 if odd => list.noted(at, below(8_000)),
                    _ if !list.knows(id) => list.opened(id, at),
                    kind => {
                        let side = |n| if n % 2 == 0 { Side::App } else { Side::Server };
                        let sizes = [0, 28, 3_000, u64::MAX];
                        let up = sizes[usize::try_from(below(4)).unwrap_or(0)];
                        let second = Second {
                            at,
                            up: if odd { up } else { 28 },
                            down: below(60).into(),
                            first: side(if odd { kind } else { 0 }),
                            last: side(below(2)),
                            acked: kind > 8,
                            noted: kind == 5,
                        };
                        list.second(id, &second);
                    }
                }
                if n % 10 == 0 {
                    stated += u32::from(list.read(at).is_some());
                    folded += u32::from(list.head.is_some());
                }
            }
        }
        assert!(stated > 1_000, "{stated} readings with a statement");
        assert!(folded > 1_000, "{folded} readings of a list that was full");
    }

    /// The engine as a phone runs it: seconds pass, connections carry bytes, readings tell the states.
    struct Phone {
        shared: Shared,
        clock: Arc<ManualClock>,
        /// Seconds since [`T`], and up to when the states were told.
        now: u64,
        told: u64,
        /// The times in which the app ran a service that no notification can show, in seconds since [`T`].
        services: Vec<(u64, u64)>,
        /// The screen as the readings tell it: off since that second, or on since then, having gone off before.
        off: Option<(u64, Option<u64>)>,
    }

    impl Phone {
        fn new() -> Self {
            let (shared, clock, _) = telling_at(T);
            Self {
                shared,
                clock,
                now: 0,
                told: 0,
                services: Vec::new(),
                off: None,
            }
        }

        /// What "Now" draws of the app now, and what ended while the screen was off.
        fn view(
            &self,
        ) -> (
            Option<crate::snapshot::AppNow>,
            Vec<crate::snapshot::KeptOff>,
        ) {
            let snapshot = self.shared.now_view(self.clock.wall_ms());
            let app = |app: &crate::snapshot::AppNow| app.uid == Some(UID);
            (snapshot.apps.into_iter().find(app), snapshot.kept_off)
        }

        /// A reading at `second`, the screen off since `off`, or on again since `on`.
        fn screen(&mut self, second: u64, off: u64, on: Option<u64>) {
            self.off = Some((off, on));
            self.read(second, &[]);
        }

        fn until(&mut self, second: u64) {
            self.clock.pass((second - self.now) * 1_000);
            self.now = second;
        }

        /// A connection of [`UID`] to one of two hosts.
        fn open(&self, id: u64, host: Option<&str>) -> Arc<FlowBytes> {
            let mut flow = flow(id, Some(UID));
            if let Some(host) = host {
                flow.name = Some(host.into());
            }
            let Some(bytes) = self.shared.record(flow) else {
                unreachable!("an open flow is live")
            };
            bytes
        }

        /// The app's beat at `second`, answered in the same second.
        fn beat(&mut self, bytes: &FlowBytes, second: u64) {
            self.until(second);
            bytes.up(&self.shared, 28, 80);
            bytes.down(&self.shared, 24, 76);
        }

        /// A reading at `second` of the states up to two seconds before, from ten before the last one's end, with the times in which
        /// the app was in use, in seconds.
        fn read(&mut self, second: u64, used: &[(u64, u64, State)]) {
            self.until(second);
            let (from, until) = (self.told.saturating_sub(10), second - 2);
            let used: Vec<_> = used
                .iter()
                .map(|&(a, b, state)| (T + a.max(from) * 1_000, T + b.min(until) * 1_000, state))
                .filter(|(a, b, _)| a < b)
                .collect();
            let mut told = told(T + from * 1_000, T + until * 1_000, &used);
            let clipped = self
                .services
                .iter()
                .map(|&(a, b)| (a.max(from), b.min(until)));
            told.services = clipped
                .filter(|(a, b)| a < b)
                .map(|(a, b)| crate::states::Service {
                    uid: UID,
                    from: T + a * 1_000,
                    until: T + b * 1_000,
                })
                .collect();
            if let Some((off, on)) = self.off {
                let at = |second: u64| T + second * 1_000;
                told.screen = on.map_or(Screen::Off, |on| Screen::On(Some(at(on))));
                told.screen_off = Some(at(off));
            }
            self.shared.tell(&told);
            self.told = until;
        }

        /// A beat each `every` seconds from `from` until `until`, a reading each minute.
        fn beats(
            &mut self,
            bytes: &FlowBytes,
            (from, until, every): (u64, u64, u64),
            used: &[(u64, u64, State)],
        ) {
            let mut at = from;
            while at < until {
                self.beat(bytes, at);
                if self.now >= self.told + 60 {
                    self.read(at + 5, used);
                }
                at += every;
            }
            self.read(until.max(self.now + 7), used);
        }

        /// What is stated, its times in seconds after [`T`].
        fn said(&self) -> Vec<Said> {
            let mut activity = lock(&self.shared.activity);
            let boot = 3_600;
            let found = activity.counts.kept_open();
            found
                .into_iter()
                .map(|(uid, _, said)| {
                    assert_eq!(uid, UID);
                    Said {
                        begun: said.begun - boot,
                        until: said.until - boot,
                        near: 0,
                        total: 0,
                        ..said
                    }
                })
                .collect()
        }
    }

    const USED: State = State::InUse;

    /// From the marks to the statement: the connection's bytes since the app left use, its beat, whose it is, up to its last.
    #[test]
    fn an_app_that_keeps_a_connection_is_stated_from_the_engines_own_marks() {
        let mut phone = Phone::new();
        let bytes = phone.open(1, None);
        phone.until(1);
        bytes.up(&phone.shared, 1_500, 1_700);
        bytes.down(&phone.shared, 2_500, 2_700);
        let used = [(0, 45, USED)];
        phone.beats(&bytes, (30, 600, 30), &used);
        assert!(phone.said().is_empty(), "for nine minutes");
        phone.beats(&bytes, (630, 1_230, 30), &used);
        let said = Said {
            begun: 45,
            until: 1_200,
            seconds: 1_155,
            lines: 1,
            // The beat of the thirtieth second was still in use, and those from the sixtieth on count.
            signs: 38,
            rhythm: Some((30, Side::App)),
            server: 0,
            sent: 38 * 28,
            received: 38 * 24,
            noted: false,
            answered: true,
            near: 0,
            total: 0,
        };
        assert_eq!(phone.said(), [said]);
        // The connection ends, and an alert with it: no sign of life, and what was stated stands.
        phone.until(1_234);
        bytes.up(&phone.shared, 24, 76);
        bytes.closes(&phone.shared);
        phone.shared.finish(1);
        phone.read(1_300, &used);
        assert_eq!(phone.said(), [said]);
    }

    /// Who spoke first in a second is the mark's: a server whose messages the app answers begins them, and packets without a byte
    /// before them say nothing of it.
    #[test]
    fn who_begins_an_exchange_is_told_by_the_marks() {
        let mut phone = Phone::new();
        let bytes = phone.open(1, None);
        for (n, second) in [35, 160, 208, 518, 540, 635, 895, 965]
            .into_iter()
            .enumerate()
        {
            phone.until(second);
            // The tunnel's packet comes first in each, the app's in every other.
            if n % 2 == 0 {
                bytes.up(&phone.shared, 0, 52);
            } else {
                bytes.down(&phone.shared, 0, 120);
            }
            bytes.down(&phone.shared, 68, 0);
            bytes.up(&phone.shared, 44, 0);
            phone.read(second + 7, &[]);
        }
        let [said] = phone.said()[..] else {
            unreachable!("{:?}", phone.said())
        };
        assert_eq!((said.rhythm, said.server, said.signs), (None, 8, 8));
    }

    /// Who spoke in a second is that second's alone, also of the last one of a flow that ends before any reading of it.
    #[test]
    fn each_second_has_its_own_speakers() {
        let mut phone = Phone::new();
        let bytes = phone.open(1, None);
        phone.until(31);
        bytes.up(&phone.shared, 28, 80);
        phone.until(61);
        bytes.down(&phone.shared, 41, 93);
        phone.until(91);
        bytes.down(&phone.shared, 41, 93);
        bytes.up(&phone.shared, 28, 80);
        phone.until(121);
        bytes.up(&phone.shared, 28, 80);
        bytes.down(&phone.shared, 41, 93);
        phone.until(151);
        bytes.down(&phone.shared, 41, 93);
        phone.shared.finish(1);
        let activity = lock(&phone.shared.activity);
        let marks = activity.held.back().map(|piece| {
            let who = |mark: &super::super::activity::Mark| FlowBytes::who(mark.spoke);
            piece.marks.iter().map(who).collect::<Vec<_>>()
        });
        let (app, server) = (false, true);
        let each = [
            (app, app),
            (server, server),
            (server, app),
            (app, server),
            (server, server),
        ];
        assert_eq!(marks, Some(each.map(Some).to_vec()));
    }

    /// What passes on a connection after its first side closed is no sign that it is kept, though the other side goes on; and of one
    /// that ends before any reading, the last exchange counts unless it came with the close.
    #[test]
    fn nothing_counts_from_the_first_sides_close_on() {
        let kept = || {
            let mut phone = Phone::new();
            let bytes = phone.open(1, None);
            phone.beats(&bytes, (30, 1_230, 30), &[]);
            assert_eq!(phone.said()[0].until, 1_200);
            (phone, bytes)
        };
        let (mut phone, bytes) = kept();
        phone.until(1_237);
        bytes.closes(&phone.shared);
        phone.beats(&bytes, (1_260, 2_400, 30), &[]);
        assert_eq!(phone.said()[0].until, 1_200, "half closed");

        for (closes, until) in [(true, 1_200), (false, 1_240)] {
            let (mut phone, bytes) = kept();
            phone.beat(&bytes, 1_240);
            if closes {
                bytes.closes(&phone.shared);
            }
            phone.until(1_290);
            phone.shared.finish(1);
            phone.read(1_300, &[]);
            assert_eq!(phone.said()[0].until, until, "closes: {closes}");
        }
    }

    /// Seconds that had to be placed before any reading told of them, as at the engine's stop, are of no known state: the stretch
    /// ends there, and another begins after.
    #[test]
    fn a_second_placed_before_its_reading_ends_the_stretch() {
        let mut phone = Phone::new();
        let bytes = phone.open(1, None);
        phone.beats(&bytes, (30, 1_230, 30), &[]);
        phone.beat(&bytes, 1_230);
        phone.shared.flush();
        phone.beats(&bytes, (1_260, 2_400, 30), &[]);
        let said = phone.said()[0];
        assert!((1_231..1_270).contains(&said.begun), "{said:?}");
        assert_eq!(said.until, 2_370);
    }

    /// A time that no reading knows of ends the stretch, though no byte passed in it: one that a reading knew nothing of, and one
    /// that none covers. The app may have been in use.
    #[test]
    fn a_time_not_known_between_two_beats_ends_the_stretch() {
        for known in [Known::NoAccess, Known::States] {
            let mut phone = Phone::new();
            let bytes = phone.open(1, None);
            phone.beats(&bytes, (30, 1_200, 30), &[]);
            phone.until(1_227);
            if known == Known::NoAccess {
                phone.shared.tell(&Told {
                    known,
                    ..told(T + phone.told * 1_000, T + 1_225_000, &[])
                });
            }
            phone.told = 1_225 + 10;
            phone.beats(&bytes, (1_230, 2_400, 30), &[]);
            let said = phone.said()[0];
            assert_eq!((said.begun, said.until), (1_225, 2_370), "{known:?}");
        }
    }

    /// Nor does a connection that opened in such a time count from its opening, though its first bytes came after.
    #[test]
    fn a_connection_counts_from_the_end_of_a_time_not_known() {
        let mut phone = Phone::new();
        phone.read(600, &[]);
        phone.until(640);
        let bytes = phone.open(1, None);
        phone.until(652);
        phone.shared.tell(&Told {
            known: Known::NoAccess,
            ..told(T + phone.told * 1_000, T + 650_000, &[])
        });
        phone.told = 650 + 10;
        phone.beats(&bytes, (660, 1_900, 30), &[]);
        let said = phone.said()[0];
        assert_eq!((said.begun, said.until), (650, 1_890));
    }

    /// Each app's own times count, in whatever order a reading lists the apps.
    #[test]
    fn a_reading_that_lists_many_apps_parts_each_ones_own() {
        let mut phone = Phone::new();
        let bytes = phone.open(1, None);
        phone.beats(&bytes, (30, 900, 30), &[]);
        phone.until(960);
        let from = phone.told - 10;
        let used = |uid, at: u64| crate::states::Interval {
            uid,
            from: T + at * 1_000,
            until: T + (at + 5) * 1_000,
            state: USED,
        };
        let mut all = told(T + from * 1_000, T + 958_000, &[]);
        all.intervals = vec![
            used(UID, 922),
            used(UID + 5, 920),
            used(UID - 5, 921),
            used(UID + 1, 923),
            used(UID - 1, 924),
        ];
        phone.shared.tell(&all);
        phone.told = 958;
        phone.beats(&bytes, (961, 1_900, 30), &[]);
        assert_eq!(phone.said()[0].begun, 927);
        let activity = lock(&phone.shared.activity);
        assert_eq!(activity.counts.standing.seen.len(), 5);
    }

    /// The wall clock kept right by a fraction of a second is not one that was set: the lists' time stays as it is.
    #[test]
    fn a_clock_kept_right_moves_no_time() {
        let mut standing = Standing::default();
        let boot = Duration::from_secs(3_600);
        let mut offset = |wall: u64| {
            standing.step(Some((wall, boot)));
            standing.offset
        };
        let at = i64::try_from(T / 1_000).unwrap_or(0) - 3_600;
        assert_eq!(offset(T + 100), Some(at));
        assert_eq!(offset(T - 300), Some(at));
        assert_eq!(offset(T + 1_400), Some(at));
        assert_eq!(
            offset(T + 1_500),
            Some(at + 1),
            "set by a second and a half"
        );
        assert_eq!(
            offset(T + 400),
            Some(at),
            "set back by more than half of one"
        );
    }

    /// A connection that opens, carries bytes and ends within one second leaves nothing behind.
    #[test]
    fn a_connection_of_one_second_leaves_nothing_behind() {
        let mut phone = Phone::new();
        for id in 1..=20 {
            phone.until(60 * id);
            let bytes = phone.open(id, None);
            bytes.up(&phone.shared, 500, 552);
            bytes.down(&phone.shared, 900, 952);
            phone.shared.finish(id);
            phone.read(60 * id + 7, &[]);
            assert_eq!(lock(&phone.shared.activity).counts.lists(), 0, "{id}");
        }
    }

    /// A place that comes to be another, as a proxy read from its bytes names it, brings what is known of its connections along.
    #[test]
    fn a_place_made_one_with_another_keeps_what_is_said_of_it() {
        let mut phone = Phone::new();
        let (kept, other) = (
            phone.open(1, Some("a.example")),
            phone.open(2, Some("b.example")),
        );
        phone.beat(&other, 20);
        phone.beats(&kept, (30, 1_230, 30), &[]);
        let named = |name: &str| {
            let mut flow = flow(9, Some(UID));
            flow.name = Some(name.into());
            flow
        };
        let (from, to) = (named("a.example"), named("b.example"));
        lock(&phone.shared.activity)
            .counts
            .rename_place(Some(UID), &from, &to);
        assert_eq!(phone.said().len(), 1);
        assert_eq!(phone.said()[0].until, 1_200);
        let places = phone.view().0.map(|app| app.places.len());
        assert_eq!(places, Some(1));
    }

    /// The server alone speaks: stated where the app's stack acknowledged it, in the same second or the next, up to the last
    /// time it did.
    #[test]
    fn a_stream_the_app_only_acknowledges_is_stated_up_to_where_it_did() {
        let mut phone = Phone::new();
        let bytes = phone.open(1, None);
        for n in 1..60 {
            phone.until(45 * n);
            bytes.down(&phone.shared, 41, 0);
            bytes.down(&phone.shared, 0, 93);
            if n < 30 {
                phone.until(45 * n + n % 2);
                bytes.up(&phone.shared, 0, 52);
            }
            phone.read(45 * n + 8, &[]);
        }
        let [said] = phone.said()[..] else {
            unreachable!("{:?}", phone.said())
        };
        assert_eq!(said.rhythm, Some((45, Side::Server)));
        assert_eq!((said.until, said.answered, said.sent), (29 * 45, false, 0));
    }

    /// The app on the screen for a moment between two beats parts them, though no byte passed; its notification between two is
    /// told; and what is not known is not taken for out of use.
    #[test]
    fn the_readings_part_what_the_bytes_do_not() {
        let mut phone = Phone::new();
        let bytes = phone.open(1, None);
        let used = [(1_212, 1_238, USED), (2_003, 2_009, State::Notification)];
        phone.beats(&bytes, (30, 1_800, 30), &used);
        let [said] = phone.said()[..] else {
            unreachable!("{:?}", phone.said())
        };
        assert_eq!(
            (said.begun, said.until),
            (0, 1_200),
            "the stretch of before"
        );
        phone.beats(&bytes, (1_800, 1_990, 30), &used);
        let [said] = phone.said()[..] else {
            unreachable!("{:?}", phone.said())
        };
        assert_eq!((said.begun, said.until, said.noted), (1_238, 1_980, false));
        phone.beats(&bytes, (2_010, 2_100, 30), &used);
        assert!(phone.said()[0].noted, "ten seconds between two beats");
        // Without usage access nothing is known, and what follows counts from when it is again.
        phone.until(2_160);
        let blind = Told {
            known: Known::NoAccess,
            ..told(T + phone.told * 1_000, T + 2_158_000, &[])
        };
        phone.shared.tell(&blind);
        phone.told = 2_158 + 10;
        phone.beats(&bytes, (2_190, 2_900, 30), &[]);
        let [said] = phone.said()[..] else {
            unreachable!("{:?}", phone.said())
        };
        assert!(said.begun >= 2_158 && said.until == 2_880, "{said:?}");
    }

    /// Several connections to one place are one stretch, the time between them left out; one to another place is its own.
    #[test]
    fn connections_to_one_place_are_taken_together() {
        let mut phone = Phone::new();
        for id in 0..6 {
            let bytes = phone.open(id + 1, None);
            let from = phone.now;
            for n in 1..=8 {
                phone.beat(&bytes, from + 30 * n);
                phone.read(from + 30 * n + 7, &[]);
            }
            phone.until(from + 260);
            bytes.closes(&phone.shared);
            phone.shared.finish(id + 1);
            phone.until(from + 262);
        }
        let other = phone.open(9, Some("other.example"));
        let from = phone.now;
        phone.beats(&other, (from + 60, from + 400, 60), &[]);
        let [said] = phone.said()[..] else {
            unreachable!("{:?}", phone.said())
        };
        assert_eq!((said.lines, said.seconds, said.signs), (6, 6 * 240, 48));
    }

    /// A clear forgets every sign of life and every use: what is stated after it began after it, though the connection is older
    /// and the first reading after it tells of before.
    #[test]
    fn a_clear_leaves_nothing_of_before() {
        let mut phone = Phone::new();
        let bytes = phone.open(1, None);
        phone.beats(&bytes, (30, 1_200, 30), &[(100, 130, USED)]);
        assert_eq!(phone.said().len(), 1);
        phone.shared.clear_activity();
        let cleared = phone.now;
        assert_eq!(phone.said(), []);
        // The next reading tells the last seconds before the clear again: when the app was in use in them is not taken.
        phone.read(cleared + 9, &[(cleared - 8, cleared - 3, USED)]);
        let seen = lock(&phone.shared.activity).counts.standing.seen.len();
        assert_eq!(seen, 0, "apps whose last use before the clear is known");
        phone.beats(
            &bytes,
            (cleared + 13, cleared + 550, 30),
            &[(cleared - 8, cleared - 3, USED)],
        );
        assert!(phone.said().is_empty(), "for nine minutes since");
        phone.beats(&bytes, (cleared + 553, cleared + 900, 30), &[]);
        let [said] = phone.said()[..] else {
            unreachable!("{:?}", phone.said())
        };
        assert!(
            u64::from(said.begun) >= cleared,
            "{said:?}, cleared at {cleared}"
        );
        assert_eq!(said.sent, u64::from(said.signs) * 28);
    }

    /// What the readings told of an app before its connection had a byte counts for it: the use it opened in, and that the app's
    /// notification could show since it opened.
    #[test]
    fn what_was_told_before_a_list_began_counts_for_it() {
        for (state, until, begun, noted) in [
            (USED, 60, 60, false),
            (State::Notification, 40, 10, true),
            (State::Notification, 9, 10, false),
        ] {
            let mut phone = Phone::new();
            phone.until(10);
            let bytes = phone.open(1, None);
            let told = [(0, until, state)];
            phone.read(75, &told);
            phone.beats(&bytes, (80, 900, 30), &told);
            let said = phone.said()[0];
            assert_eq!((said.begun, said.noted), (begun, noted), "{state:?}");
        }
    }

    /// The wall clock set ahead or back by an hour makes no stretch longer than it was.
    #[test]
    fn a_clock_that_is_set_makes_no_time() {
        for (ahead, waits) in [(true, false), (false, false), (true, true), (false, true)] {
            let mut phone = Phone::new();
            let bytes = phone.open(1, None);
            phone.beats(&bytes, (30, 900, 30), &[]);
            let before = phone.said()[0];
            assert_eq!(before.seconds, 870);
            if waits {
                // A second of the old clock that no reading told of yet.
                phone.beat(&bytes, phone.now + 2);
            }
            // From here on the phone's clock is an hour off, and so are the readings.
            let off = |second: u64| {
                if ahead {
                    T + (second + 3_600) * 1_000
                } else {
                    T + second * 1_000 - 3_600_000
                }
            };
            phone.clock.set(off(phone.now));
            let mut told_until = phone.now;
            for n in 1..60 {
                phone.beat(&bytes, 900 + 30 * n);
                if n % 2 == 0 {
                    phone.until(900 + 30 * n + 7);
                    let until = phone.now - 2;
                    phone.shared.tell(&told(off(told_until), off(until), &[]));
                    told_until = until;
                    for said in phone.said() {
                        assert!(
                            u64::from(said.seconds) <= phone.now,
                            "{said:?} at {}",
                            phone.now
                        );
                        assert!(
                            u64::from(said.until) <= phone.now,
                            "{said:?} at {}",
                            phone.now
                        );
                    }
                }
            }
            assert!(phone.said()[0].until > 2_500, "{:?}", phone.said());
        }
    }

    /// The clock is set ahead between a connection's opening and its first bytes: by the new clock it would have opened before, and
    /// is told no longer than it was open. Set back, its time begins with its first bytes.
    #[test]
    fn a_clock_set_after_an_opening_makes_no_connection_older() {
        for (ahead, begun) in [(100, 110), (-100, 150)] {
            let mut phone = Phone::new();
            phone.read(100, &[]);
            phone.until(110);
            let bytes = phone.open(1, None);
            let off = |second: u64| (T + second * 1_000).saturating_add_signed(ahead * 1_000);
            phone.clock.set(off(phone.now));
            let mut told_until = 98;
            for n in 0..15 {
                phone.beat(&bytes, 150 + 60 * n);
                phone.until(150 + 60 * n + 7);
                let told = told(off(told_until), off(phone.now - 2), &[]);
                phone.shared.tell(&told);
                told_until = phone.now - 2;
            }
            let said = phone.said()[0];
            assert_eq!((said.begun, said.until), (begun, 990), "{ahead}");
        }
    }

    /// The wall clock is set on and on while the phone's own time stands, as the engine's model does it (`model.rs`, whose three
    /// tests ended here in a sum below nought): seconds counted before a set come after later ones were told. They are told as
    /// of then, so that a list's time never goes back and its stretch goes on.
    #[test]
    fn a_second_told_late_does_not_turn_the_lists_time_back() {
        let second = |at| Second {
            at,
            up: 28,
            down: 24,
            first: Side::App,
            last: Side::Server,
            acked: true,
            noted: false,
        };
        let step = |until| Step {
            clocks: Clocks {
                now: 0,
                before: 0,
                told: 0,
            },
            blind: Vec::new(),
            services: Vec::new(),
            apps: Vec::new(),
            until,
        };
        let mut place = Place::default();
        let beat = |place: &mut Place, at: u32| {
            let happened = Happened::Second {
                born: 100,
                second: second(0),
            };
            place.note(at.into(), 1, happened);
        };
        for n in 1..=30 {
            beat(&mut place, 100 + 30 * n);
        }
        place.stand(UID, &step(1_005), (0, 0));
        let before = place.read(1_005);
        assert_eq!(
            before.map(|said| (said.begun, said.until)),
            Some((100, 1_000))
        );
        // Five minutes back, then on as before.
        beat(&mut place, 700);
        place.stand(UID, &step(1_010), (0, 0));
        assert_eq!(place.told, 1_000);
        for n in 31..=40 {
            beat(&mut place, 100 + 30 * n);
        }
        place.stand(UID, &step(1_305), (0, 0));
        let after = place.read(1_305);
        assert_eq!(
            after.map(|said| (said.begun, said.until, said.seconds, said.signs)),
            Some((100, 1_300, 1_200, 40))
        );

        // By a clock set to before the phone started, the whole time falls before 1970: nothing is told, as the view would refuse
        // it and show nothing at all.
        for (offset, told) in [
            (1_000, true),
            (-500, true),
            (-1_300, false),
            (-9_000, false),
        ] {
            let standing = Standing {
                offset: Some(offset),
                until: Some(1_305),
                ..Standing::default()
            };
            assert_eq!(standing.tells(UID, &mut place).is_some(), told, "{offset}");
        }

        // The same through the engine: the clock is set a second and a half ahead at each step.
        let (shared, clock, _) = telling_at(T);
        let flow = shared.record(flow(1, Some(UID)));
        let mut last = None;
        for n in 1..400 {
            let now = T + n * 1_500;
            clock.set(now);
            if let Some(bytes) = &flow {
                bytes.up(&shared, 28, 80);
            }
            if n % 6 == 0 {
                shared.tell(&told(now - 12_000, now - 2_000, &[]));
                let activity = lock(&shared.activity);
                let place = activity.counts.first_kept();
                assert!(place.map(|place| place.told) >= last, "back at step {n}");
                last = place.map(|place| place.told);
            }
        }
        assert!(last.is_some());
    }

    /// Whatever the engine is told and in whatever order, no panic comes out of the rule, and nothing impossible is said: marks of
    /// any size, the wall clock set back, ahead, to nought and to the end of time, the phone's own time no longer read,
    /// readings of any span and knowledge, connections that end or close at any moment, clears between, and full lists.
    #[test]
    fn no_marks_and_no_clock_make_it_panic() {
        let (mut stated, mut folded) = (0, 0);
        for seed in 0..60 {
            let mut draws = Draws(seed);
            #[allow(clippy::cast_possible_truncation, clippy::cast_sign_loss)]
            let mut below = |n: u32| (draws.unit() * f64::from(n)) as u64;
            // Every other phone is a quiet one, so that lists fill and stretches are stated among the strangest events.
            let strange = [0, 3, 30][usize::try_from(seed % 3).unwrap_or(0)];
            let (shared, clock, _) = telling_at(T);
            let mut open: Vec<(u64, Arc<FlowBytes>)> = Vec::new();
            let (mut next, mut told_until) = (1, T);
            for _ in 0..1_500 {
                clock.pass(5_000 + below(1_500));
                let wall = clock.wall_ms();
                if below(1_000) < strange {
                    match below(8) {
                        0 => clock.set(0),
                        1 => clock.set(u64::MAX - below(3)),
                        2 => clock.set(T + below(4_000_000)),
                        3 => clock.set(wall.saturating_sub(below(4_000_000))),
                        4 => clock.set(wall.saturating_add(below(4_000_000))),
                        5 => shared.clear_activity(),
                        6 => shared.flush(),
                        _ => {
                            let kinds = [USED, State::Notification, State::Background];
                            let state = kinds[usize::try_from(below(3)).unwrap_or(0)];
                            let any = [0, wall, wall / 2, u64::MAX]
                                [usize::try_from(below(4)).unwrap_or(0)];
                            let mut wild = told(
                                any,
                                wall,
                                &[(any, wall.saturating_add(below(90_000)), state)],
                            );
                            wild.known = [Known::States, Known::NoAccess, Known::Locked]
                                [usize::try_from(below(3)).unwrap_or(0)];
                            shared.tell(&wild);
                        }
                    }
                }
                if open.is_empty() || (open.len() < 4 && below(200) == 0) {
                    if let Some(bytes) = shared.record(flow(next, Some(UID))) {
                        open.push((next, bytes));
                    }
                    next += 1;
                }
                let which = usize::try_from(below(4)).unwrap_or(0) % open.len();
                let (id, bytes) = &open[which];
                match below(300) {
                    0 => bytes.closes(&shared),
                    1 => {
                        shared.finish(*id);
                        open.remove(which);
                    }
                    n => {
                        let size = if below(1_000) < strange {
                            usize::MAX / 8
                        } else {
                            28
                        };
                        if n % 7 != 0 {
                            bytes.up(&shared, size, size + 52);
                        }
                        bytes.down(&shared, usize::from(n % 11 != 0) * 24, 76);
                    }
                }
                let wall = clock.wall_ms();
                if below(10) == 0 && wall > 2_000 {
                    let (from, until) = (told_until.saturating_sub(10_000), wall - 2_000);
                    if from < until {
                        shared.tell(&told(from, until, &[]));
                    }
                    told_until = until;
                }
                // Read at one step in four: a read of a full list is what takes this test's time.
                if below(4) > 0 {
                    continue;
                }
                let mut activity = lock(&shared.activity);
                folded += u32::from(activity.counts.first_kept().is_some_and(Place::folded));
                for (_, _, said) in activity.counts.kept_open() {
                    stated += 1;
                    assert!(said.begun < said.until, "{said:?}, seed {seed}");
                    assert!(said.seconds >= KEPT, "{said:?}, seed {seed}");
                    assert!(
                        said.seconds <= said.until - said.begun,
                        "{said:?}, seed {seed}"
                    );
                    assert!(
                        said.lines >= 1 && said.signs >= EXCHANGES,
                        "{said:?}, seed {seed}"
                    );
                }
            }
        }
        assert!(
            stated > 1_000 && folded > 1_000,
            "{stated} stated, {folded} folded"
        );
    }

    /// Where the time since the phone started cannot be read, nothing is stated, and nothing is kept for later either.
    #[test]
    fn without_the_phones_own_time_nothing_waits() {
        let phone = Phone::new();
        phone.clock.fail_boot();
        let bytes = phone.open(1, None);
        for n in 1..60 {
            let now = T + 30_000 * n;
            phone.clock.set(now);
            bytes.up(&phone.shared, 28, 80);
            phone.shared.tell(&told(
                now - 30_000,
                now - 1_000,
                &[(now - 9_000, now - 8_000, USED)],
            ));
        }
        assert_eq!(phone.said(), []);
        let activity = lock(&phone.shared.activity);
        assert_eq!(activity.counts.lists(), 0);
        assert_eq!(activity.counts.standing.told.len(), 0);
    }

    /// Flows that say nothing of a connection kept: UDP's, those of no app, and an SDK Runtime's, of whose app's use Android
    /// records nothing under its number.
    #[test]
    fn only_an_apps_own_tcp_to_a_place_is_followed() {
        let mut phone = Phone::new();
        let mut udp = flow(1, Some(UID));
        udp.protocol = UDP;
        let nobody = flow(2, None);
        let runtime = flow(3, Some(UID + 10_000));
        let flows: Vec<_> = [udp, nobody, runtime]
            .into_iter()
            .filter_map(|flow| phone.shared.record(flow))
            .collect();
        for n in 1..60 {
            for bytes in &flows {
                phone.beat(bytes, 30 * n);
            }
            phone.read(30 * n + 7, &[]);
        }
        assert_eq!(phone.said(), []);
        let activity = lock(&phone.shared.activity);
        assert_eq!(activity.counts.lists(), 0);
    }

    /// An app that opens and closes connections as fast as it can: what waits for its lists between two readings is bounded, and
    /// its own lists go with the bound, no other app's. After it, it is followed as before.
    #[test]
    fn an_app_that_floods_loses_its_own_lists_alone() {
        let mut phone = Phone::new();
        let kept = phone.open(1, None);
        let Some(others) = phone.shared.record(flow(2, Some(UID + 1))) else {
            unreachable!("an open flow is live")
        };
        let beats = |phone: &mut Phone, from: u64, until: u64| {
            for n in from..until {
                phone.beat(&kept, 30 * n);
                others.up(&phone.shared, 28, 80);
                phone.read(30 * n + 7, &[]);
            }
        };
        let told = |phone: &Phone| {
            let found = lock(&phone.shared.activity).counts.kept_open();
            let mut told: Vec<_> = found.iter().map(|f| (f.0, f.2.seconds)).collect();
            told.sort_unstable();
            told
        };
        beats(&mut phone, 1, 40);
        assert_eq!(told(&phone), [(UID, 1_170), (UID + 1, 1_170)]);
        let most = super::super::now::NOTED;
        for id in 0..most {
            let id = 1_000 + u64::try_from(id).unwrap_or(0);
            let short = phone.open(id, None);
            short.up(&phone.shared, 28, 80);
            phone.shared.finish(id);
        }
        let waits = lock(&phone.shared.activity).counts.waits();
        assert!(waits < 100, "its lists went, {waits} wait");
        beats(&mut phone, 40, 41);
        assert_eq!(told(&phone), [(UID + 1, 1_200)]);
        beats(&mut phone, 41, 70);
        assert_eq!(told(&phone), [(UID, 840), (UID + 1, 2_070)]);
    }

    /// The rule looks at a list's signs once after each, however many exchanges a silence has: large ones are no signs of life, so
    /// that a silence beside them has no end. Until 2026-12-25 it looked at each of them, under the lock that the traffic waits
    /// for: a fifth of a millisecond each on a fast computer.
    #[test]
    fn a_silence_is_looked_into_once() {
        let second = |at, bytes| Second {
            at,
            up: bytes,
            down: bytes,
            first: Side::App,
            last: Side::Server,
            acked: true,
            noted: false,
        };
        // With a rhythm, which a silence ends, and at uneven times, which no silence does.
        for uneven in [false, true] {
            let mut list = List::new((KEPT, FULL), 0, 0);
            for id in 1..=150 {
                list.opened(id, 0);
            }
            let mut at = 100;
            for n in 0..200 {
                at += if uneven { 20 + 37 * n % 101 } else { 60 };
                list.second(1, &second(at, 28));
            }
            list.over(at + 5);
            let before = list.looks.get();
            for n in 0..200 {
                for id in 2..=150 {
                    list.second(id, &second(at + 10 + 6 * n, 4_000));
                }
            }
            let looks = list.looks.get() - before;
            // Whether it ends, and what it was where it did.
            assert_eq!(looks, if uneven { 1 } else { 2 }, "uneven: {uneven}");
            assert_eq!(list.signs.is_empty(), !uneven);
            // A list that gives way in the silence is another, to be asked anew.
            if uneven {
                assert!(list.over.is_some());
                list.fold();
                assert_eq!(list.over, None);
            }
        }
    }

    /// Two places that come to be one keep the list that holds more, and what waits for either.
    #[test]
    fn two_places_made_one_keep_the_longer_list() {
        let with = |signs: u32| {
            let mut list = List::new((KEPT, FULL), 0, 0);
            list.opened(1, 100);
            for n in 1..=signs {
                list.second(
                    1,
                    &Second {
                        at: 100 + 30 * n,
                        up: 28,
                        down: 24,
                        first: Side::App,
                        last: Side::Server,
                        acked: true,
                        noted: false,
                    },
                );
            }
            list.read(100 + 30 * signs + 10);
            Place {
                list: Some(Box::new(list)),
                waits: vec![Wait::new(u64::from(signs), 1, Happened::Closed)],
                told: 0,
            }
        };
        for (mine, other) in [(30, 5), (5, 30)] {
            let mut place = with(mine);
            place.merge(with(other));
            assert_eq!(place.read(2_000).map(|said| said.signs), Some(30));
            assert_eq!(place.waits.len(), 2);
        }
    }

    /// The user's tool, through which [`UID`] goes with its destinations left out.
    fn chain() -> Chain {
        Chain {
            proxy: std::net::SocketAddr::from(([127, 0, 0, 1], 9)),
            credentials: None,
            tool: 10_200,
            apps: Some(std::collections::HashSet::from([UID])),
            udp: true,
            log_destinations: false,
        }
    }

    /// "Now" gets the statement beside the destination's bytes, its times by the wall clock.
    #[test]
    fn now_has_the_statement_beside_its_place() {
        let mut phone = Phone::new();
        let bytes = phone.open(1, None);
        phone.beats(&bytes, (30, 1_230, 30), &[(0, 45, USED)]);
        let (app, off) = phone.view();
        let app = app.map(|app| (app.places.iter().map(|p| p.kept).collect(), app.alone));
        let kept = Kept {
            begun: T + 45_000,
            until: T + 1_200_000,
            seconds: 1_155,
            lines: 1,
            rhythm: Some((30, false)),
            // The first beat was still in use.
            sent: 39 * 28,
            received: 39 * 24,
            noted: false,
            answered: true,
            served: false,
        };
        assert_eq!(app, Some((vec![Some(kept)], Vec::new())));
        assert_eq!(off, []);
    }

    /// A foreground service that no notification can show is told where it ran within the stretch, however many readings told of
    /// it, and not where it ran before.
    #[test]
    fn a_service_is_told_where_it_ran_in_the_stretch() {
        for (services, served) in [
            (vec![(200, 500)], true),
            (vec![(3, 40)], false),
            (vec![(3, 40), (1_190, 1_300)], true),
            (vec![], false),
        ] {
            let mut phone = Phone::new();
            phone.services.clone_from(&services);
            let bytes = phone.open(1, None);
            phone.beats(&bytes, (30, 1_230, 30), &[(0, 45, USED)]);
            let kept = phone.view().0.and_then(|app| app.places[0].kept);
            assert_eq!(kept.map(|k| k.served), Some(served), "{services:?}");
            let activity = lock(&phone.shared.activity);
            let seen = activity.counts.standing.seen.get(&UID);
            assert_eq!(seen.map(|s| s.served.len()), Some(services.len()));
        }
    }

    /// Connections whose destination is left out are told alone, the longest of each route; each has a list of its own, though
    /// they would name one place; and none has a place.
    #[test]
    fn a_connection_with_its_destination_left_out_is_told_alone() {
        let mut phone = Phone::new();
        *lock(&phone.shared.chain) = Some(Arc::new(chain()));
        let through = |id| {
            let bytes = phone.shared.record_via(flow(id, Some(UID)), Some(&chain()));
            let Some(bytes) = bytes else {
                unreachable!("an open flow is live")
            };
            bytes
        };
        // The shorter is the first to be followed, and long enough to be told itself.
        let (long, short) = (through(1), through(2));
        for n in 1..60 {
            phone.until(30 * n);
            if n < 25 {
                short.up(&phone.shared, 5, 57);
            }
            if n > 1 {
                phone.beat(&long, 30 * n);
            }
            phone.read(30 * n + 7, &[]);
        }
        let (app, off) = phone.view();
        let Some(app) = app else {
            unreachable!("the app has bytes")
        };
        assert!(app.places.is_empty() && app.through_tool && off.is_empty());
        let [(Via::Tool, kept)] = app.alone[..] else {
            unreachable!("{:?}", app.alone)
        };
        // Open since the start, as the first exchange came within two beats of it.
        assert_eq!((kept.lines, kept.seconds, kept.sent), (1, 59 * 30, 58 * 28));
        assert_eq!(kept.rhythm, Some((30, false)));
        // Ended: it goes with its hour, and nothing of it was where the screen was off.
        phone.shared.finish(1);
        phone.shared.finish(2);
        phone.read(1_900, &[]);
        assert_eq!(phone.view().0.map(|app| app.alone.len()), Some(1));
        phone.read(6_000, &[]);
        assert_eq!(phone.view(), (None, Vec::new()));
        assert_eq!(lock(&phone.shared.activity).counts.alone(UID), []);
    }

    /// Many apps and places at once: each statement stands beside its own place, and those with none by their routes, the tool's
    /// first, then the tunnels by their numbers.
    #[test]
    fn each_statement_stands_beside_its_own_place() {
        let mut phone = Phone::new();
        let mut flows = Vec::new();
        for n in 0..12_u32 {
            let mut to = flow(u64::from(n) + 1, Some(UID + n % 4));
            to.name = Some(format!("{n}.example"));
            flows.push((n, phone.shared.record(to)));
        }
        let mut tunnelled = |id, tunnel| {
            let to = flow(id, Some(UID));
            flows.push((20, phone.shared.record_tunnelled(to, tunnel)));
        };
        tunnelled(21, 9);
        tunnelled(22, 4);
        for live in lock(&phone.shared.live).values_mut() {
            live.hidden |= matches!(live.flow.via, Via::Tunnel(_));
        }
        flows.push((
            20,
            phone.shared.record_via(flow(23, Some(UID)), Some(&chain())),
        ));
        for beat in 1..30 {
            phone.until(30 * beat);
            for (n, bytes) in &flows {
                let Some(bytes) = bytes else {
                    unreachable!("an open flow is live")
                };
                bytes.up(&phone.shared, 28 + usize::try_from(*n).unwrap_or(0), 80);
            }
            phone.read(30 * beat + 7, &[]);
        }
        let snapshot = phone.shared.now_view(phone.clock.wall_ms());
        let mut seen = 0;
        for app in &snapshot.apps {
            for place in &app.places {
                let n: u64 = place
                    .flow
                    .name
                    .as_deref()
                    .and_then(|name| name.strip_suffix(".example"))
                    .and_then(|n| n.parse().ok())
                    .unwrap_or(99);
                let sent = place.kept.map(|kept| kept.sent);
                assert_eq!(sent, Some(29 * (28 + n)), "{n} of {:?}", app.uid);
                assert_eq!(u64::from(app.uid.unwrap_or(0) - UID), n % 4);
                seen += 1;
            }
            let routes: Vec<_> = app.alone.iter().map(|(via, _)| *via).collect();
            if app.uid == Some(UID) {
                assert_eq!(routes, [Via::Tool, Via::Tunnel(4), Via::Tunnel(9)]);
            } else {
                assert_eq!(routes, []);
            }
        }
        assert_eq!(seen, 12);
    }

    /// One that ended leaves with its hour though the wall clock was set back by a day meanwhile, by which its last byte is later
    /// than now.
    #[test]
    fn a_connection_told_alone_leaves_with_its_hour_after_a_clock_set_back() {
        let mut phone = Phone::new();
        let Some(bytes) = phone.shared.record_via(flow(1, Some(UID)), Some(&chain())) else {
            unreachable!("an open flow is live")
        };
        // The app goes on elsewhere, so that it stays in the view itself.
        let on = phone.open(2, None);
        phone.beats(&bytes, (30, 900, 30), &[]);
        phone.shared.finish(1);
        phone.read(920, &[]);
        assert_eq!(lock(&phone.shared.activity).counts.alone(UID), [1]);
        let off = |second: u64| T + second * 1_000 - 86_400_000;
        phone.clock.set(off(920));
        phone.shared.clock_set_back(off(920));
        for (second, left) in [(1_000, 1), (4_000, 1), (4_700, 0)] {
            phone.until(second - 20);
            on.up(&phone.shared, 500, 552);
            phone.until(second);
            phone
                .shared
                .tell(&told(off(second - 60), off(second - 2), &[]));
            phone.view();
            let alone = lock(&phone.shared.activity).counts.alone(UID).len();
            assert_eq!(alone, left, "at {second}");
        }
    }

    /// Connection after connection with nothing kept leaves nothing behind, and pushes out none that is kept.
    #[test]
    fn short_connections_through_the_tool_push_out_none_that_is_kept() {
        let mut phone = Phone::new();
        let through = |phone: &Phone, id| {
            let Some(bytes) = phone.shared.record_via(flow(id, Some(UID)), Some(&chain())) else {
                unreachable!("an open flow is live")
            };
            bytes
        };
        let kept = through(&phone, 1);
        for n in 1..60 {
            phone.beat(&kept, 30 * n);
            // From when the one that is kept has signs of life, which set it apart from the others.
            for id in (0..40).filter(|_| n > 5) {
                let id = 100 * n + id;
                let short = through(&phone, id);
                short.up(&phone.shared, 500, 552);
            }
            phone.read(30 * n + 7, &[]);
        }
        let alone = |phone: &Phone| lock(&phone.shared.activity).counts.alone(UID);
        assert_eq!(alone(&phone).len(), 32);
        assert!(alone(&phone).contains(&1));
        let app = phone.view().0;
        let seconds = app.and_then(|app| app.alone.first().map(|(_, kept)| kept.seconds));
        assert_eq!(seconds, Some(59 * 30));
        for id in 100..6_000 {
            phone.shared.finish(id);
        }
        phone.read(1_800, &[]);
        assert_eq!(alone(&phone), [1], "ended with nothing kept");
    }

    /// What ended while the screen was off is told in the morning, though its place left the view, until the screen next goes
    /// off or the view is cleared; what goes on is told beside its place.
    #[test]
    fn a_night_is_told_until_the_screen_next_goes_off() {
        let night = |until: u64| {
            let mut phone = Phone::new();
            let bytes = phone.open(1, None);
            phone.off = Some((20, None));
            phone.beats(&bytes, (60, until, 60), &[]);
            phone.screen(25_203, 20, Some(25_200));
            phone
        };
        let (cut_off, going_on) = (night(10_801), night(25_200));
        let (app, off) = going_on.view();
        let kept = app.and_then(|app| app.places[0].kept);
        assert_eq!(
            kept.map(|k| (k.until, k.seconds)),
            Some((T + 25_140_000, 25_140))
        );
        assert_eq!(off, []);

        for after in [0, 1, 2] {
            let mut phone = night(10_801);
            let (app, off) = phone.view();
            let places = app.map(|app| (app.places.len(), app.alone.len()));
            assert_eq!(places, Some((0, 0)), "nothing in the last hour");
            let [
                KeptOff {
                    uid: UID,
                    via: Via::Direct,
                    to,
                    kept,
                },
            ] = &off[..]
            else {
                unreachable!("{off:?}")
            };
            assert_eq!(to.as_deref(), Some("www.example.com"));
            assert_eq!((kept.until, kept.seconds), (T + 10_800_000, 10_800));
            assert_eq!(phone.view().1, off, "asked again");
            match after {
                0 => phone.screen(26_000, 25_990, None),
                1 => phone.shared.clear_activity(),
                _ => {
                    // Its destination is left out from now on.
                    *lock(&phone.shared.chain) = Some(Arc::new(chain()));
                    phone.shared.hide_chained();
                }
            }
            assert_eq!(phone.view().1, [], "{after}");
        }
        // Not opened before the screen went off again: nothing of it stays, seen or not.
        let mut phone = cut_off;
        assert_eq!(lock(&phone.shared.activity).counts.lists(), 1);
        phone.screen(26_000, 25_990, None);
        assert_eq!(lock(&phone.shared.activity).counts.lists(), 0);
        phone.screen(26_100, 25_990, Some(26_090));
        assert_eq!(phone.view().1, []);
    }

    /// What ended in the night is told with the night, though the app sent to the same place again in the morning; under the place
    /// itself nothing is said, since no window that shows it reaches back so far.
    #[test]
    fn a_night_is_told_beside_the_mornings_bytes() {
        let mut phone = Phone::new();
        let bytes = phone.open(1, None);
        phone.off = Some((20, None));
        phone.beats(&bytes, (60, 10_801, 60), &[]);
        phone.shared.finish(1);
        phone.read(25_190, &[]);
        phone.screen(25_203, 20, Some(25_200));
        let again = phone.open(2, None);
        phone.beat(&again, 25_230);
        phone.read(25_240, &[]);
        let (app, off) = phone.view();
        let places = app.map(|app| app.places.iter().map(|p| p.kept).collect::<Vec<_>>());
        assert_eq!(places, Some(vec![None]));
        let off: Vec<_> = off
            .iter()
            .map(|k| (k.to.as_deref(), k.kept.until))
            .collect();
        assert_eq!(off, [(Some("www.example.com"), T + 10_800_000)]);
    }

    /// The same where the app goes on elsewhere: the place, or the connection with its destination left out, leaves the view and
    /// its memory an hour after its last byte, and is told with the night. One of the last hour stays, though the screen came on after.
    #[test]
    fn what_no_window_reaches_leaves_though_its_app_goes_on() {
        for (through_tool, until, stays) in [
            (false, 10_801, false),
            (true, 10_801, false),
            (false, 24_001, true),
            (true, 24_001, true),
        ] {
            let mut phone = Phone::new();
            let bytes = if through_tool {
                *lock(&phone.shared.chain) = Some(Arc::new(chain()));
                let via = Some(chain());
                let Some(bytes) = phone.shared.record_via(flow(1, Some(UID)), via.as_ref()) else {
                    unreachable!("an open flow is live")
                };
                *lock(&phone.shared.chain) = None;
                bytes
            } else {
                phone.open(1, None)
            };
            phone.off = Some((20, None));
            phone.beats(&bytes, (60, until, 60), &[]);
            phone.shared.finish(1);
            phone.read(25_190, &[]);
            phone.screen(25_203, 20, Some(25_200));
            let other = phone.open(2, Some("other.example"));
            phone.beat(&other, 25_230);
            phone.read(25_240, &[]);
            let (app, off) = phone.view();
            let Some(app) = app else {
                unreachable!("the app has bytes")
            };
            let here = app.places.len() + app.alone.len();
            assert_eq!((here, off.len()), if stays { (2, 0) } else { (1, 1) });
            let activity = lock(&phone.shared.activity);
            let kept = activity.counts.lists() + activity.counts.alone(UID).len();
            // The other place has a list since its first second.
            assert_eq!(kept, if stays { 2 } else { 1 }, "{through_tool}, {until}");
        }
    }

    /// A place that gives way in the night to others, of its app or of any, is told in the morning all the same.
    #[test]
    fn a_place_pushed_out_in_the_night_is_told_in_the_morning() {
        // Many places of the app itself; of others, more than all keep together; and more apps than are kept.
        for (apps, places) in [(1, 200), (20, 120), (600, 1)] {
            let mut phone = Phone::new();
            let bytes = phone.open(1, None);
            phone.off = Some((20, None));
            phone.beats(&bytes, (60, 7_201, 60), &[]);
            phone.shared.finish(1);
            phone.read(7_300, &[]);
            {
                let mut activity = lock(&phone.shared.activity);
                for n in 0..apps * places {
                    let uid = UID + if apps == 1 { 0 } else { 1 + n % apps };
                    let mut flow = flow(u64::from(n) + 10, Some(uid));
                    flow.name = Some(format!("{n}.example"));
                    let second = T / 1_000 + 8_000 + u64::from(n);
                    let (bytes, seen) = ([1, 0, 0, 0], super::super::now::Seen::Flow(&flow));
                    activity
                        .counts
                        .count(Some(uid), second, bytes, BACKGROUND, seen);
                }
                let left = activity.counts.places_of(Some(UID));
                let named =
                    |flow: &super::super::Flow| flow.name.as_deref() == Some("www.example.com");
                assert!(!left.iter().any(named), "not pushed out: {apps} apps");
            }
            phone.screen(25_203, 20, Some(25_200));
            let (_, off) = phone.view();
            let [KeptOff { uid: UID, kept, .. }] = &off[..] else {
                unreachable!("{apps} apps: {off:?}")
            };
            assert_eq!((kept.until, kept.seconds), (T + 7_200_000, 7_200));
        }
    }

    /// The user's circumvention tool is told nowhere, also one named so later: its connections are other apps'.
    #[test]
    fn a_tools_connections_are_not_told() {
        let tools = |phone: &Phone| {
            let mut setting = lock(&phone.shared.proxies).setting().clone();
            setting.tools = vec![UID];
            phone.shared.apply_proxies(setting);
        };
        let kept = |phone: &Phone| {
            let app = phone.view().0;
            app.map(|app| app.places.iter().filter(|p| p.kept.is_some()).count())
        };
        let mut phone = Phone::new();
        tools(&phone);
        let bytes = phone.open(1, None);
        phone.beats(&bytes, (30, 1_230, 30), &[]);
        assert_eq!(kept(&phone), Some(0));
        assert_eq!(lock(&phone.shared.activity).counts.lists(), 0);

        let mut phone = Phone::new();
        let bytes = phone.open(1, None);
        phone.beats(&bytes, (30, 1_230, 30), &[]);
        assert_eq!(kept(&phone), Some(1));
        tools(&phone);
        assert_eq!(kept(&phone), Some(0));
        phone.beats(&bytes, (1_260, 2_430, 30), &[]);
        assert_eq!(kept(&phone), Some(0));
        assert_eq!(lock(&phone.shared.activity).counts.lists(), 0);
    }

    /// What one drawing of "Now" costs with the lists at their bound, and with none: printed, for the spike's record. Run it in a
    /// release build: `cargo test -p datapavan-net --release --lib -- --ignored --nocapture what_a_view_of_full_lists_costs`.
    #[test]
    #[ignore = "a measurement, not a check: run it in a release build"]
    fn what_a_view_of_full_lists_costs() {
        for follows in [true, false] {
            let phone = Phone::new();
            let flows: Vec<_> = (0..100)
                .map(|host| {
                    let mut flow = flow(host + 1, Some(UID + u32::try_from(host / 5).unwrap_or(0)));
                    flow.name = Some(format!("{host}.example"));
                    // Over UDP nothing is followed.
                    flow.protocol = if follows { TCP } else { UDP };
                    let Some(bytes) = phone.shared.record(flow) else {
                        unreachable!("an open flow is live")
                    };
                    bytes
                })
                .collect();
            for n in 1..=240 {
                phone.clock.pass(30_000);
                for bytes in &flows {
                    bytes.up(&phone.shared, 28, 80);
                }
                let now = T + n * 30_000;
                phone.shared.tell(&told(now - 40_000, now - 2_000, &[]));
            }
            let held: usize = lock(&phone.shared.activity).counts.weights().values().sum();
            let began = std::time::Instant::now();
            for _ in 0..200 {
                std::hint::black_box(phone.shared.now_view(phone.clock.wall_ms()));
            }
            let each = began.elapsed().as_secs_f64() * 1e6 / 200.0;
            println!("a view: {each:.0} us, 100 destinations, {held} bytes of lists");
        }
    }

    /// What a reading costs where one app has a thousand connections to one place, each with bytes in every second of the minute it
    /// tells of, in a known state and in none: printed, as the one above. It is under the lock that the traffic waits for.
    #[test]
    #[ignore = "a measurement, not a check: run it in a release build"]
    fn what_a_reading_of_a_thousand_connections_costs() {
        // A thousand connections, and ten, whose signs of life come as often as a list of them grows the dearest to look at.
        for (known, follows, open) in [
            (true, true, 1_000),
            (false, true, 1_000),
            (true, false, 1_000),
            (true, true, 10),
            (true, false, 10),
        ] {
            let phone = Phone::new();
            let flows: Vec<_> = (1..=open)
                .map(|id| {
                    let mut flow = flow(id, Some(UID));
                    flow.protocol = if follows { TCP } else { UDP };
                    let Some(bytes) = phone.shared.record(flow) else {
                        unreachable!("an open flow is live")
                    };
                    bytes
                })
                .collect();
            let mut spent = Duration::ZERO;
            for minute in 1..=5 {
                for _ in 0..12 {
                    phone.clock.pass(5_000);
                    for bytes in &flows {
                        bytes.up(&phone.shared, 28, 80);
                    }
                }
                let now = T + minute * 60_000;
                let mut told = told(now - 70_000, now - 2_000, &[]);
                if !known {
                    told.known = Known::NoAccess;
                }
                let began = std::time::Instant::now();
                phone.shared.tell(&told);
                spent += began.elapsed();
            }
            let each = spent.as_secs_f64() * 1e3 / 5.0;
            let began = std::time::Instant::now();
            for _ in 0..200 {
                std::hint::black_box(phone.shared.now_view(phone.clock.wall_ms()));
            }
            let view = began.elapsed().as_secs_f64() * 1e3 / 200.0;
            println!(
                "a reading: {each:.2} ms, a view {view:.2} ms, {open} connections, known {known}, followed {follows}"
            );
        }
    }

    /// More connections to one place than a list follows: those beyond are followed by none until one goes, and the first are
    /// told as before.
    #[test]
    fn a_list_follows_so_many_connections_and_no_more() {
        let second = |at| Second {
            at,
            up: 28,
            down: 24,
            first: Side::App,
            last: Side::Server,
            acked: true,
            noted: false,
        };
        let mut list = List::new((KEPT, FULL), 0, 0);
        let most = u32::try_from(LINES).unwrap_or(0);
        for id in (1..=most + 50).rev() {
            list.opened(id, 100);
        }
        assert_eq!(list.lines.len(), LINES);
        assert!(!list.knows(1) && list.knows(51) && list.knows(most + 50));
        assert!(list.lines.is_sorted_by_key(|line| line.id));
        for n in 1..=30 {
            list.second(60, &second(100 + 30 * n));
            list.second(1, &second(100 + 30 * n));
        }
        list.closed(51, 1_010);
        list.opened(1, 1_010);
        assert!(!list.knows(51) && list.knows(1), "one went");
        let said = list
            .read(1_010)
            .map(|said| (said.lines, said.signs, said.seconds));
        assert_eq!(said, Some((1, 30, 900)));
        // An ended one stays as long as a sign of its is listed.
        list.closed(60, 1_011);
        assert!(list.knows(60) && list.line(60).is_some_and(|line| line.listed == 30));
        list.used(1_020, 1_021);
        assert!(!list.knows(60));
        // One opened again under its number is new; and no list has room for many more than it holds.
        list.opened(70, 2_000);
        assert_eq!(list.line(70).map(|line| line.opened), Some(2_000));
        let mut list = List::new((KEPT, FULL), 0, 0);
        for id in 0..130 {
            list.opened(id, 100);
        }
        assert!(list.lines.capacity() < 130 + 4);
    }

    /// A list that gives way gives back the room of the connections that went with its older signs.
    #[test]
    fn a_list_that_gives_way_gives_back_its_connections_room() {
        let mut list = List::new((KEPT, FULL), 0, 0);
        for id in 1..=60 {
            let at = 100 * id;
            list.opened(id, at - 40);
            for n in 0..3 {
                let second = Second {
                    at: at + 20 * n,
                    up: 28,
                    down: 24,
                    first: Side::App,
                    last: Side::Server,
                    acked: true,
                    noted: false,
                };
                list.second(id, &second);
            }
            list.closed(id, at + 50);
        }
        let mut place = Place {
            list: Some(Box::new(list)),
            ..Place::default()
        };
        assert_eq!(place.signs(), 180);
        place.lighten();
        let rooms = place
            .list
            .as_ref()
            .map(|l| (l.lines.len(), l.lines.capacity()));
        assert_eq!((place.signs(), rooms), (90, Some((30, 30))));
    }

    /// The lists of all apps stay under their bound. The app that holds the most gives way, and of its time what one rhythm goes
    /// through stays told; another app's list keeps every sign.
    #[test]
    fn the_app_with_the_most_gives_way_at_the_bound() {
        let phone = Phone::new();
        let mut at = 0;
        let mut open = |uid: u32, host: usize| {
            at += 1;
            let mut flow = flow(at, Some(uid));
            flow.name = Some(format!("{host}.example"));
            let Some(bytes) = phone.shared.record(flow) else {
                unreachable!("an open flow is live")
            };
            bytes
        };
        let mut flows: Vec<_> = (0..100).map(|host| open(UID, host)).collect();
        flows.push(open(UID + 1, 0));
        let weight = |phone: &Phone| lock(&phone.shared.activity).counts.weights();
        let mut most = 0;
        for n in 1..=240 {
            phone.clock.pass(30_000);
            for bytes in &flows {
                bytes.up(&phone.shared, 28, 80);
            }
            if n % 2 == 0 {
                let now = T + n * 30_000;
                phone.shared.tell(&told(now - 70_000, now - 2_000, &[]));
                let all = weight(&phone).values().sum::<usize>();
                assert!(all <= MOST_BYTES, "{all} bytes at {n}");
                if n % 20 == 0 {
                    // The view closes what is over as it reads, which adds a sign to each list.
                    phone.shared.now_view(phone.clock.wall_ms() + 60_000);
                    let all = weight(&phone).values().sum::<usize>();
                    assert!(all <= MOST_BYTES, "{all} bytes read at {n}");
                }
                most = most.max(all);
            }
        }
        assert!(most > MOST_BYTES * 9 / 10, "{most}");
        let snapshot = phone.shared.now_view(phone.clock.wall_ms());
        let seconds = |uid| -> Vec<u32> {
            let app = snapshot.apps.iter().find(|app| app.uid == Some(uid));
            let places = app.into_iter().flat_map(|app| &app.places);
            places.filter_map(|p| p.kept.map(|k| k.seconds)).collect()
        };
        assert_eq!(seconds(UID + 1), [239 * 30]);
        let theirs = seconds(UID);
        let whole = theirs.iter().filter(|&&s| s == 239 * 30).count();
        assert!(theirs.len() == 100 && whole > 90, "{whole} of {theirs:?}");
        let signs = |uid| lock(&phone.shared.activity).counts.signs(uid);
        assert_eq!(signs(UID + 1), 239);
        assert!(signs(UID) < 100 * 200);
    }

    /// A list that gives way keeps its time where it has signs enough, and goes whole where it has not.
    #[test]
    fn a_list_that_gives_way_keeps_its_time_or_goes() {
        let with = |signs: u32| {
            let mut list = List::new((KEPT, FULL), 0, 0);
            list.opened(1, 100);
            for n in 1..=signs {
                let second = Second {
                    at: 100 + 60 * n,
                    up: 28,
                    down: 24,
                    first: Side::App,
                    last: Side::Server,
                    acked: true,
                    noted: false,
                };
                list.second(1, &second);
            }
            list.read(100 + 60 * signs + 10);
            Place {
                list: Some(Box::new(list)),
                ..Place::default()
            }
        };
        for (signs, seconds) in [(16, Some(960)), (40, Some(2_400)), (15, None)] {
            let mut place = with(signs);
            let before = place.weight();
            let held = usize::try_from(signs).unwrap_or(0) * size_of::<Sign>();
            let least = size_of::<List>() + size_of::<Line>() + held;
            assert!(
                (least..least + 4_096).contains(&before),
                "{before}, {least}"
            );
            place.lighten();
            assert!(place.weight() < before);
            assert_eq!(
                place.read(9_000).map(|said| said.seconds),
                seconds,
                "{signs}"
            );
            assert_eq!(place.spent(), seconds.is_none());
        }
    }

    /// The apps the readings told of are kept up to a bound: past it the one of which nothing was told for the longest goes, and
    /// nothing before its last use counts for any app then.
    #[test]
    fn the_apps_known_are_bounded_and_none_is_told_over_a_use_forgotten() {
        let phone = Phone::new();
        let apps = u32::try_from(SEEN).unwrap_or(0) + 3;
        for uid in 0..apps {
            let from = T + u64::from(uid) * 2_000;
            let mut told = told(from, from + 2_000, &[(from, from + 1_000, USED)]);
            told.intervals[0].uid = uid;
            phone.clock.pass(if uid == 0 { 4_000 } else { 2_000 });
            phone.shared.tell(&told);
        }
        let activity = lock(&phone.shared.activity);
        let standing = &activity.counts.standing;
        assert_eq!(standing.seen.len(), SEEN);
        assert!((0..3).all(|uid| !standing.seen.contains_key(&uid)));
        assert_eq!(
            standing.floor,
            3_600 + 2 * 2 + 1,
            "the last use of the third"
        );
    }

    /// Of a service that comes and goes, the latest times stay.
    #[test]
    fn a_services_latest_times_stay() {
        let mut seen = Seen::default();
        for n in 0..20 {
            seen.serves(100 * n, 100 * n + 50);
        }
        assert_eq!(
            (seen.served.len(), seen.served[0]),
            (SERVED, (1_200, 1_250))
        );
        seen.serves(1_940, 1_990);
        seen.serves(1_991, 2_000);
        assert_eq!(seen.served.last(), Some(&(1_900, 2_000)));
        assert_eq!(seen.last(), 2_000);
        seen.serves(2_002, 2_003);
        assert_eq!(seen.served.len(), SERVED);
        // Told of again from before, as readings overlap: one time still.
        seen.serves(1_990, 2_002);
        assert_eq!(seen.served.last(), Some(&(1_990, 2_003)));
        let last = |used, shown| {
            Seen {
                used,
                shown,
                ..Seen::default()
            }
            .last()
        };
        assert_eq!((last(5, 9), last(9, 5)), (9, 9));
    }
}
