//! Which apps kept sending, mostly in small packets, and for how long (ADR 0061, decision 3): by the number and the sizes of what
//! they sent, never by what it may carry.
//!
//! One [`Upload`] is one app. It is fed each second in which one of the app's connections sent something, from the marks the
//! activity settles ([`super::activity::Mark`]): the packets with a payload, how many of them were small, and their bytes; not
//! what was received, bare acknowledgements, lookups to the tunnel's own DNS address, or traffic Android named no app for. It
//! looks at every [`WINDOW`] whole seconds, one second after the other: a window **holds** where all of [`holds`] is so. Windows
//! that hold and touch are one **statement**, told from the first second in it with a packet to the last, so that it is never
//! longer than the app sent; and how long of it the app was in the background, or its notification could show.
//!
//! **The numbers are open** until real calls are measured ([`WINDOW`] to [`MOST_BITS`], ADR 0061's names), and stand here alone.
//!
//! `lab/shapes/kept.py` has the same rule written apart from this one. Both answer `testdata/sending-cases.txt` alike, so that a
//! change of one alone fails.
//!
//! **Kept, in memory alone:** of an app that sent in the last half minute, its seconds since; and of its statements the longest
//! that a window of "Now" reaches, and how many ended in each minute of the last hour. Under 1 KB an app. No destination and no
//! time of day is told: only for how long, how many and how much.
//!
//! **Nothing here may panic,** as in [`super::standing`]: every sum saturates, and no index is taken unchecked.

#![deny(
    clippy::arithmetic_side_effects,
    clippy::indexing_slicing,
    clippy::string_slice,
    clippy::unreachable
)]

use crate::snapshot::Sending;
use crate::states::{Placed, State};

/// `WINDOW`: seconds of a window.
pub(super) const WINDOW: u32 = 30;
/// `RATE`: packets a second at least, on average. [measured, the Galaxy A56, one real call: 6.6 at the least]
const RATE: u64 = 5;
/// `FILLED_PACKETS`: packets that a second has at least to be a filled one.
const FILLED_PACKETS: u16 = 2;
/// `FILLED_SHARE`: filled seconds at least, of every ten.
const FILLED_SHARE: u64 = 8;
/// `SMALL`: bytes of payload that a small packet has at most. [the same call: 99 % at most 400]
pub(super) const SMALL: usize = 700;
/// Small packets at least, of every four.
const MOSTLY: u64 = 3;
/// `MEAN`: bytes of payload a packet at least, on average: half way between a game's (52.6 to 52.9) and the quietest half minute of
/// the one real call counted (62).
const MEAN: u64 = 57;
/// `MOST_BITS`: bits of payload a second at most, on average.
const MOST_BITS: u64 = 128_000;
/// The most packets that a mark counts of one connection's second. A second of an app's that has as many is of no window that holds,
/// since its real number is not known.
pub(super) const FULL: u16 = 0xfff;

/// The seconds not looked at yet that are kept of an app at the most: a mark is kept for two minutes where no reading comes, and
/// connections that send by turns have seconds of their own. Past it the oldest go.
const WAITING: usize = 512;

/// The statements kept of an app at the most, in each of its two lists ([`Longest`]).
const TOLD: usize = 4;

/// The state an app was in, as a statement tells it.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum Stood {
    Background,
    Notification,
    /// In use, or not known.
    Else,
}

/// A second in which an app sent something.
#[derive(Clone, Copy, Debug)]
struct Second {
    /// By the wall clock, in 32 bits as a mark has it.
    at: u32,
    bytes: u32,
    packets: u16,
    small: u16,
    stood: Stood,
}

/// What is told of a statement: its last second, how many seconds it has, the packets and bytes sent in it, and how many of its
/// seconds the app was in the background, and its notification could show.
#[derive(Clone, Copy, Debug)]
struct Said {
    last: u32,
    seconds: u32,
    packets: u32,
    bytes: u32,
    away: [u32; 2],
}

/// The statement that the latest windows make.
#[derive(Clone, Copy, Debug)]
struct Run {
    /// The second after the last window that held.
    end: u32,
    /// The state in its last second with a packet, and the bytes counted since, which join it if another packet does: a direct TCP
    /// connection's are counted as the relay reads them, which can be a second later.
    stood: Stood,
    after: u32,
    /// None until its first second with a packet.
    said: Option<Said>,
}

/// Whether the rule holds over these seconds of a window, those with nothing sent left out.
fn holds<'a>(window: impl Iterator<Item = &'a Second>) -> bool {
    let (mut packets, mut small, mut bytes, mut filled) = (0u64, 0u64, 0u64, 0u64);
    for second in window {
        if second.packets >= FULL {
            return false;
        }
        packets = packets.saturating_add(second.packets.into());
        small = small.saturating_add(second.small.into());
        bytes = bytes.saturating_add(second.bytes.into());
        filled = filled.saturating_add((second.packets >= FILLED_PACKETS).into());
    }
    let seconds = u64::from(WINDOW);
    let of = |number: u64, each: u64| number.saturating_mul(each);
    packets >= of(seconds, RATE)
        && of(filled, 10) >= of(seconds, FILLED_SHARE)
        && of(small, 4) >= of(packets, MOSTLY)
        && bytes >= of(packets, MEAN)
        && of(bytes, 8) <= of(seconds, MOST_BITS)
}

impl Run {
    fn new(end: u32) -> Self {
        Self {
            end,
            stood: Stood::Else,
            after: 0,
            said: None,
        }
    }

    /// Takes the next second of its windows. The quiet seconds before it are of the state on both sides of them, or of none.
    fn take(&mut self, second: &Second) {
        if second.packets == 0 {
            self.after = self.after.saturating_add(second.bytes);
            return;
        }
        let said = self.said.get_or_insert(Said {
            last: second.at.saturating_sub(1),
            seconds: 0,
            packets: 0,
            bytes: 0,
            away: [0; 2],
        });
        if said.seconds == 0 {
            // What came before its first packet is not of it.
            self.after = 0;
        }
        let since = second.at.saturating_sub(said.last);
        let stood = if self.stood == second.stood { since } else { 1 };
        let [background, notification] = &mut said.away;
        match second.stood {
            Stood::Background => *background = background.saturating_add(stood),
            Stood::Notification => *notification = notification.saturating_add(stood),
            Stood::Else => {}
        }
        said.last = second.at;
        said.seconds = said.seconds.saturating_add(since);
        said.packets = said.packets.saturating_add(second.packets.into());
        said.bytes = said
            .bytes
            .saturating_add(self.after)
            .saturating_add(second.bytes);
        self.after = 0;
        self.stood = second.stood;
    }
}

/// How many statements ended in each of the last 64 minutes, in two bits each, the newest minute's the lowest: two ends lie 25 s
/// apart at the least, so a minute holds three at the most.
#[derive(Clone, Copy, Debug, Default)]
struct Ends {
    newest: u32,
    minutes: u128,
}

impl Ends {
    /// The bits of the minutes from `minute` on.
    fn mask(&self, minute: u32) -> u128 {
        let after = self.newest.saturating_add(1).saturating_sub(minute);
        let bits = 1u128.checked_shl(after.saturating_mul(2)).unwrap_or(0);
        bits.wrapping_sub(1)
    }

    fn add(&mut self, minute: u32) {
        let later = minute.saturating_sub(self.newest).saturating_mul(2);
        self.minutes = self.minutes.checked_shl(later).unwrap_or(0);
        self.newest = self.newest.max(minute);
        let at = self.newest.saturating_sub(minute).saturating_mul(2);
        let one = 1u128.checked_shl(at).unwrap_or(0);
        let full = one.saturating_mul(3);
        if self.minutes & full != full {
            self.minutes = self.minutes.saturating_add(one);
        }
    }

    /// How many ended from `minute` on.
    fn since(&self, minute: u32) -> u32 {
        const LOW: u128 = u128::MAX / 3;
        let minutes = self.minutes & self.mask(minute);
        let twos = ((minutes >> 1) & LOW).count_ones();
        (minutes & LOW)
            .count_ones()
            .saturating_add(twos.saturating_mul(2))
    }

    /// Forgets the minutes after `minute`, by a clock that was set back to it.
    fn set_back(&mut self, minute: u32) {
        let later = self.newest.saturating_sub(minute).saturating_mul(2);
        self.minutes = self.minutes.checked_shr(later).unwrap_or(0);
        self.newest = self.newest.min(minute);
    }
}

/// The statements that ended, for the windows of "Now", each of which reaches back from now: at most [`TOLD`], in the order of time,
/// each longer than all after it, since one that is not is the longest in no window. And how many ended.
#[derive(Clone, Debug, Default)]
struct Longest {
    said: Vec<Said>,
    ends: Ends,
    /// How many ended since the screen came on.
    session: u32,
}

impl Longest {
    /// One more ended, the latest, `session` being the second in which the screen came on.
    fn ended(&mut self, said: Said, session: Option<u32>) {
        self.said.retain(|before| before.seconds > said.seconds);
        // At the bound the one goes whose place the next takes with the least that is left untold; never the latest.
        if self.said.len() >= TOLD {
            let next = self.said.iter().skip(1).chain([&said]);
            let lost = self.said.iter().zip(next).enumerate();
            let least = lost.min_by_key(|(_, (one, next))| one.seconds.abs_diff(next.seconds));
            if let Some((at, _)) = least {
                self.said.remove(at);
            }
        }
        self.said.push(said);
        self.ends.add(said.last / 60);
        if session.is_some_and(|since| said.last >= since) {
            self.session = self.session.saturating_add(1);
        }
    }

    /// The longest that reaches the second `first` or a later one, `now` among them, where `ended` have ended since.
    fn since(&self, first: u32, ended: u32, now: Option<&Said>) -> Option<Sending> {
        let now = now.filter(|said| said.last >= first);
        let before = self.said.iter().find(|said| said.last >= first);
        let longest = match (before, now) {
            (Some(before), Some(now)) if before.seconds > now.seconds => before,
            (before, now) => now.or(before)?,
        };
        let [background, notification] = longest.away;
        Some(Sending {
            seconds: longest.seconds,
            packets: longest.packets,
            bytes: longest.bytes,
            background,
            notification,
            // This one at the least.
            times: ended.saturating_add(now.is_some().into()).max(1),
        })
    }

    /// A clock was set back to the second `now`: what began later goes, and what goes over it ends there.
    fn set_back(&mut self, now: u32) {
        let (minute, before) = (now / 60, self.ends.since(0));
        let mut over = false;
        self.said.retain_mut(|said| {
            let later = said.last > now;
            let kept = !later || said.last.saturating_sub(said.seconds) < now;
            over |= later && kept && said.last / 60 > minute;
            said.last = said.last.min(now);
            kept
        });
        self.ends.set_back(minute);
        if over {
            self.ends.add(minute);
        }
        let gone = before.saturating_sub(self.ends.since(0));
        self.session = self.session.saturating_sub(gone);
    }
}

/// What the rule knows of one app.
#[derive(Clone, Debug, Default)]
pub(super) struct Upload {
    /// The seconds in which it sent something, in the order of time: those that a window to come can hold.
    seconds: Vec<Second>,
    /// The second after the last window looked at.
    end: u32,
    run: Option<Run>,
    /// Its statements, and those of them with a time in which the app was in the background or its notification could show, for the
    /// view that shows only such: one of an hour in use must not hide one of a minute behind the user's back.
    all: Longest,
    away: Longest,
    /// The last second of what the lab was told last.
    #[cfg(feature = "lab-trace")]
    lab: u32,
}

impl Upload {
    /// One of the app's connections sent `packets` packets with a payload in the second `at` of the wall clock, `small` of them
    /// small, and `bytes` bytes. A reading's come connection by connection, so in no order.
    pub(super) fn note(
        &mut self,
        at: u64,
        (packets, small): (u16, u16),
        bytes: u64,
        placed: Placed,
    ) {
        let at = u32::try_from(at).unwrap_or(u32::MAX);
        // No window to come holds it.
        if at.saturating_add(WINDOW) <= self.end {
            return;
        }
        let bytes = u32::try_from(bytes).unwrap_or(u32::MAX);
        let stood = match placed {
            Placed::Known(State::Background) => Stood::Background,
            Placed::Known(State::Notification) => Stood::Notification,
            Placed::Known(State::InUse) | Placed::Unknown(_) => Stood::Else,
        };
        let found = self.seconds.binary_search_by_key(&at, |held| held.at);
        let (at_held, held) = match found {
            Ok(i) => (i, self.seconds.get_mut(i)),
            Err(i) => (i, None),
        };
        if let Some(held) = held {
            held.packets = held.packets.saturating_add(packets);
            held.small = held.small.saturating_add(small);
            held.bytes = held.bytes.saturating_add(bytes);
            // One connection's second may be told too late, and the other's not.
            if held.stood == Stood::Else {
                held.stood = stood;
            }
            return;
        }
        let second = Second {
            at,
            bytes,
            packets,
            small,
            stood,
        };
        self.seconds.insert(at_held, second);
        if self.seconds.len() > WAITING {
            self.seconds.remove(0);
        }
    }

    /// Every second before `until` was noted: looks at each window that ends by then. `session` is the second in which the screen
    /// came on.
    pub(super) fn stand(&mut self, until: u64, session: Option<u32>) {
        let until = u32::try_from(until).unwrap_or(u32::MAX);
        while let Some(oldest) = self.seconds.first() {
            // Windows with nothing in them are passed over.
            let end = self.end.max(oldest.at).saturating_add(1);
            if end > until || end <= self.end {
                break;
            }
            self.window(end, session);
            self.end = end;
            while let Some(oldest) = self.seconds.first()
                && oldest.at.saturating_add(WINDOW) <= end
            {
                self.seconds.remove(0);
            }
        }
        // No window to come touches it.
        if let Some(run) = self.run
            && run.end.saturating_add(WINDOW) <= until
        {
            self.finish(session);
        }
        if self.seconds.capacity() > WINDOW as usize {
            self.seconds.shrink_to(WINDOW as usize);
        }
    }

    /// Looks at the window that ends with the second before `end`.
    fn window(&mut self, end: u32, session: Option<u32>) {
        // Those before it are gone already.
        let within = || self.seconds.iter().take_while(|held| held.at < end);
        if !holds(within()) {
            return;
        }
        let first = end.saturating_sub(WINDOW);
        if self.run.is_some_and(|run| run.end < first) {
            self.finish(session);
        }
        let from = self.run.map_or(first, |run| run.end);
        let run = self.run.get_or_insert_with(|| Run::new(end));
        let held = self.seconds.iter().take_while(|held| held.at < end);
        for second in held.filter(|held| held.at >= from) {
            run.take(second);
        }
        run.end = end;
    }

    /// The statement being made ended.
    fn finish(&mut self, session: Option<u32>) {
        if let Some(said) = self.run.take().and_then(|run| run.said) {
            self.all.ended(said, session);
            if said.away != [0; 2] {
                self.away.ended(said, session);
            }
        }
    }

    /// The longest statement that reaches each window of "Now", and the longest of those with a time in which the app was in the
    /// background or its notification could show: `minutes` are the first minutes of the last ten and of the hour, `session` the
    /// second in which the screen came on.
    pub(super) fn tells(
        &self,
        minutes: [u32; 2],
        session: Option<u32>,
    ) -> [[Option<Sending>; 2]; 3] {
        let now = self.run.as_ref().and_then(|run| run.said.as_ref());
        let away = now.filter(|said| said.away != [0; 2]);
        let [ten, hour] = minutes.map(Some);
        let mut told = [[None; 2]; 3];
        for (minute, window) in [ten, hour, None].into_iter().zip(&mut told) {
            let first = minute.map_or(session, |minute| Some(minute.saturating_mul(60)));
            let lists = [(&self.all, now), (&self.away, away)];
            for ((list, now), told) in lists.into_iter().zip(window) {
                let ended = minute.map_or(list.session, |minute| list.ends.since(minute));
                *told = first.and_then(|first| list.since(first, ended, now));
            }
        }
        told
    }

    /// The latest statement, with its last second, where the lab is to be told of it: it came since the last time, went on for a minute
    /// more, or ended.
    #[cfg(feature = "lab-trace")]
    pub(super) fn lab(&mut self) -> Option<(u32, Sending)> {
        let run = self.run.as_ref().and_then(|run| run.said.as_ref());
        let said = *run.or(self.all.said.last())?;
        let more = said.last.saturating_sub(self.lab);
        if more == 0 || (run.is_some() && more < said.seconds.min(60)) {
            return None;
        }
        self.lab = said.last;
        let list = Longest {
            said: vec![said],
            ..Longest::default()
        };
        Some((said.last, list.since(0, 0, None)?))
    }

    /// The screen came on: its window begins anew.
    pub(super) fn screen_on(&mut self) {
        self.all.session = 0;
        self.away.session = 0;
    }

    /// The wall clock was set back to the second `now`: what is made ends, and what comes begins anew, since no window goes over the
    /// two clocks.
    pub(super) fn set_back(&mut self, now: u64, session: Option<u32>) {
        // Leaves no second waiting.
        self.stand(u64::MAX, session);
        self.end = 0;
        let now = u32::try_from(now).unwrap_or(u32::MAX);
        self.all.set_back(now);
        self.away.set_back(now);
    }

    /// Forgets the statements that no window reaches: neither the hour, whose first minute is `minute`, nor the one since the screen
    /// came on. Whether anything is left.
    pub(super) fn forget(&mut self, minute: u32, session: Option<u32>) -> bool {
        let first = minute.saturating_mul(60);
        let first = session.map_or(first, |since| since.min(first));
        for list in [&mut self.all, &mut self.away] {
            list.said.retain(|said| said.last >= first);
        }
        !self.seconds.is_empty() || self.run.is_some() || !self.all.said.is_empty()
    }
}

#[cfg(test)]
#[allow(
    clippy::arithmetic_side_effects,
    clippy::indexing_slicing,
    clippy::unreachable
)]
mod tests {
    use super::*;
    use crate::states::Unknown;

    const BACKGROUND: Placed = Placed::Known(State::Background);
    const NOTIFICATION: Placed = Placed::Known(State::Notification);
    const IN_USE: Placed = Placed::Known(State::InUse);
    const NOT_TOLD: Placed = Placed::Unknown(Unknown::NotTold);

    /// The beginning of a minute.
    const T: u64 = 1_800_000_000;

    /// A second of a voice's packets, fifty of 60 bytes.
    fn voice(upload: &mut Upload, at: u64, placed: Placed) {
        upload.note(T + at, (50, 50), 3_000, placed);
    }

    /// What it tells at `until`, with the screen on since `session`.
    fn tells(upload: &Upload, until: u64, session: Option<u64>) -> [[Option<Sending>; 2]; 3] {
        let second = |at: u64| u32::try_from(T + at).unwrap_or(0);
        let minute = second(until) / 60;
        upload.tells([minute - 9, minute - 59], session.map(second))
    }

    /// Of the hour's longest: how long, how many there are, in the background, with its notification.
    fn hour(upload: &Upload, until: u64) -> Option<[u32; 4]> {
        let said = tells(upload, until, None)[1][0]?;
        Some([said.seconds, said.times, said.background, said.notification])
    }

    fn words(told: [[Option<Sending>; 2]; 3]) -> String {
        let said = |said: Option<Sending>| {
            said.map_or("-".to_owned(), |s| {
                let numbers = [
                    s.seconds,
                    s.packets,
                    s.bytes,
                    s.background,
                    s.notification,
                    s.times,
                ];
                numbers.map(|n| n.to_string()).join(" ")
            })
        };
        let of = |i: usize| told.map(|window| said(window[i])).join(", ");
        format!("{} / {}", of(0), of(1))
    }

    /// The seconds of one `s` line: when each is, its packets, the small ones, its bytes and its state.
    type Stretch = (u64, u64, (u16, u16), u64, Placed);

    /// The answers of the file's cases, by `replay`, which is given the seconds before each reading, the reading's moment, and
    /// when the screen came on.
    fn cases(mut replay: impl FnMut(&mut Upload, &[Stretch], u64, Option<u32>)) -> usize {
        let mut upload = Upload::default();
        let (mut name, mut held, mut session, mut answers) = ("", Vec::new(), None, 0);
        for line in include_str!("../../testdata/sending-cases.txt").lines() {
            let words_of: Vec<&str> = line.split(' ').collect();
            let number = |i: usize| words_of[i].parse::<u64>().unwrap_or_default();
            let short = |i: usize| u16::try_from(number(i)).unwrap_or(u16::MAX);
            match words_of[0] {
                "constants" => assert_eq!(
                    (1..=9).map(number).collect::<Vec<_>>(),
                    [
                        WINDOW.into(),
                        RATE,
                        FILLED_PACKETS.into(),
                        FILLED_SHARE,
                        SMALL as u64,
                        MOSTLY * 250,
                        MEAN,
                        MOST_BITS / 1_000,
                        FULL.into()
                    ],
                    "the lab's numbers"
                ),
                "case" => {
                    upload = Upload::default();
                    held.clear();
                    session = None;
                    name = line;
                }
                "o" => {
                    session = u32::try_from(number(1)).ok();
                    upload.screen_on();
                }
                "s" => held.push((
                    number(1),
                    number(2),
                    (short(3), short(4)),
                    number(5),
                    match words_of[6] {
                        "b" => BACKGROUND,
                        "n" => NOTIFICATION,
                        _ => IN_USE,
                    },
                )),
                "r" => {
                    let until = number(1);
                    replay(&mut upload, &held, until, session);
                    held.clear();
                    let minute = u32::try_from(until / 60).unwrap_or(0);
                    let told = upload.tells([minute - 9, minute - 59], session);
                    assert_eq!(words(told), words_of[3..].join(" "), "{name}, at {until}");
                    answers += 1;
                }
                _ => assert!(line.starts_with('#'), "{line}"),
            }
        }
        answers
    }

    fn each_second(held: &[Stretch]) -> Vec<(u64, (u16, u16), u64, Placed)> {
        held.iter()
            .flat_map(|&(at, count, packets, bytes, placed)| {
                (at..at + count).map(move |at| (at, packets, bytes, placed))
            })
            .collect()
    }

    /// The rule answers every case as lab/shapes/kept.py does, which wrote them (`sending_cases.py`): the named ones, whose answers
    /// were set down by hand first, and made-up ones; whether a reading comes every second, every 5 s or a minute, or once; and
    /// however the connections of an app share what it sent, and in whatever order their seconds come.
    #[test]
    fn the_rule_answers_as_the_labs() {
        for every in [1, 5, 60] {
            let answers = cases(|upload, held, until, session| {
                let mut seconds = each_second(held).into_iter().peekable();
                while let Some(&(at, ..)) = seconds.peek() {
                    // The first reading after it; what comes after the last one waits.
                    let told = at / every * every + every;
                    while let Some((at, packets, bytes, placed)) =
                        seconds.next_if(|&(at, ..)| at < told)
                    {
                        upload.note(at, packets, bytes, placed);
                    }
                    upload.stand(told.min(until), session);
                }
                upload.stand(until, session);
            });
            assert!(answers > 700, "{answers} answers");
        }
        // Two connections, the second's seconds after all of the first's, newest first, and its state told too late.
        cases(|upload, held, until, session| {
            for part in each_second(held).chunks(WAITING - 60) {
                for &(at, (packets, small), bytes, _) in part {
                    let first = (packets / 3, small / 3);
                    upload.note(at, first, bytes / 2, NOT_TOLD);
                }
                for &(at, (packets, small), bytes, placed) in part.iter().rev() {
                    let rest = (packets - packets / 3, small - small / 3);
                    upload.note(at, rest, bytes - bytes / 2, placed);
                }
                let last = part.last().map_or(until, |&(at, ..)| at + 1);
                upload.stand(last.min(until), session);
            }
            upload.stand(until, session);
        });
    }

    /// What it takes stays under 1 KB an app, however long the app sends and whatever it sent (ADR 0061, decision 1); after a
    /// reading that comes ten minutes late too.
    #[test]
    fn it_takes_under_a_kilobyte_of_an_app() {
        let mut upload = Upload::default();
        let bytes = |upload: &Upload| {
            size_of::<Upload>()
                + upload.seconds.capacity() * size_of::<Second>()
                + (upload.all.said.capacity() + upload.away.said.capacity()) * size_of::<Said>()
        };
        assert_eq!((size_of::<Second>(), size_of::<Said>()), (16, 24));
        let mut most = 0;
        let mut until = 0;
        // Ever shorter times of sending, so that every one is kept as long as there is room, with readings each 5 s.
        for length in (60..120).rev() {
            for at in until..until + length {
                voice(&mut upload, at, BACKGROUND);
                if at % 5 == 0 {
                    upload.stand(T + at, None);
                    most = most.max(bytes(&upload));
                }
            }
            until += length + 40;
        }
        assert_eq!(upload.all.said.len(), TOLD);
        assert!((800..1_024).contains(&most), "{most} bytes");
        for at in until..until + 600 {
            voice(&mut upload, at, NOT_TOLD);
        }
        assert_eq!(upload.seconds.len(), WAITING, "never more than that");
        upload.stand(T + until + 600, None);
        assert!(bytes(&upload) < 1_024);
        let told = tells(&upload, until + 600, None)[0][0];
        assert_eq!(
            told.map(|said| said.seconds),
            Some(u32::try_from(WAITING).unwrap_or(0)),
            "the oldest went"
        );
    }

    /// Of statements each shorter than the one before, the four are kept that leave the least untold, the latest always; how many there
    /// were is told whole.
    #[test]
    fn past_four_statements_the_one_that_is_missed_the_least_goes() {
        let mut upload = Upload::default();
        let mut at = 0;
        for length in [400, 300, 290, 100, 40] {
            for second in at..at + length {
                voice(&mut upload, second, BACKGROUND);
            }
            at += length;
            upload.stand(T + at, None);
            at += 60;
        }
        upload.stand(T + at, None);
        let kept = |list: &Longest| list.said.iter().map(|s| s.seconds).collect::<Vec<_>>();
        assert_eq!(kept(&upload.all), [400, 290, 100, 40]);
        assert_eq!(kept(&upload.away), [400, 290, 100, 40]);
        assert_eq!(hour(&upload, at), Some([400, 5, 400, 0]));
        // One as long as the latest takes its place, one longer than all takes every place.
        for (length, left) in [(40, vec![400, 290, 100, 40]), (401, vec![401])] {
            for second in at..at + length {
                voice(&mut upload, second, BACKGROUND);
            }
            at += length + 60;
            upload.stand(T + at, None);
            assert_eq!(kept(&upload.all), left);
        }
        assert_eq!(hour(&upload, at), Some([401, 7, 401, 0]));
    }

    /// How many ended is known for each of the last 64 minutes: three in one, none lost at its edges, none left past them.
    #[test]
    fn the_ends_of_an_hour_are_counted_by_the_minute() {
        let mut ends = Ends::default();
        assert_eq!(ends.since(0), 0);
        for minute in [100, 100, 100, 101, 140, 163] {
            ends.add(minute);
        }
        let since = [0, 100, 101, 102, 140, 141, 163, 164, 9_999].map(|minute| ends.since(minute));
        assert_eq!(since, [6, 6, 3, 2, 2, 1, 1, 0, 0]);
        ends.add(163);
        ends.add(163);
        ends.add(163);
        assert_eq!(ends.since(163), 3, "held at its end");
        assert_eq!(ends.since(140), 4, "and nothing of it reaches the next");
        ends.add(164);
        assert_eq!(ends.since(0), 6, "the hundredth minute left");
        ends.set_back(140);
        assert_eq!((ends.since(0), ends.since(140)), (2, 1));
        ends.add(9_999);
        assert_eq!((ends.since(0), ends.since(9_999)), (1, 1));
    }

    /// A clock set back ends what is made, within its own minute or by a day; what the new clock counts is judged by itself, and no
    /// window goes over the two; a statement of a time that is still to come goes, with its count.
    #[test]
    fn a_clock_set_back_parts_what_it_was_and_what_comes() {
        let begun = || {
            let mut upload = Upload::default();
            for at in (0..60).chain(120..179) {
                voice(&mut upload, at, BACKGROUND);
            }
            upload.stand(T + 170, Some(1));
            upload
        };
        // By three seconds: the second statement ends where the clock stands now, as long as it was.
        let mut upload = begun();
        upload.set_back(T + 177, Some(1));
        assert_eq!(hour(&upload, 178), Some([60, 2, 60, 0]));
        let last = upload.all.said.last().map(|said| (said.last, said.seconds));
        assert_eq!(last, u32::try_from(T + 177).ok().map(|at| (at, 59)));
        assert!(upload.seconds.is_empty() && upload.run.is_none());
        for at in 178..201 {
            voice(&mut upload, at, BACKGROUND);
        }
        upload.stand(T + 201, Some(1));
        assert_eq!(hour(&upload, 201), Some([60, 2, 60, 0]), "23 s, no window");
        voice(&mut upload, 201, BACKGROUND);
        upload.stand(T + 202, Some(1));
        assert_eq!(hour(&upload, 202), Some([60, 3, 60, 0]));
        // To before the second began: it goes. The first ended before, and stays.
        let mut upload = begun();
        upload.set_back(T + 100, Some(1));
        let told = tells(&upload, 100, Some(0));
        assert_eq!(told[1][0].map(|said| said.times), Some(1));
        assert_eq!(
            told[2][0].map(|said| (said.seconds, said.times)),
            Some((60, 1))
        );
        // Into the minute before the second's end: it ends there, and is counted there. What was sent while the app was not used is
        // told alike, there and by the second case.
        for (now, times) in [(115, 2), (100, 1)] {
            let mut upload = Upload::default();
            for at in (0..80).chain(110..170) {
                voice(&mut upload, at, BACKGROUND);
            }
            upload.set_back(T + now, Some(1));
            let told = tells(&upload, now, Some(0));
            assert_eq!(told[1][0].map(|said| said.times), Some(times), "{now}");
            assert!(told.iter().all(|[all, away]| all == away), "{told:?}");
            assert_eq!(upload.away.said.len(), upload.all.said.len());
        }
        // By a day: none is left.
        let mut upload = begun();
        upload.set_back(T - 86_400, None);
        assert!(!upload.forget(u32::try_from(T / 60).unwrap_or(0) - 1_500, None));
    }

    /// The window since the screen came on counts what ended or goes on since.
    #[test]
    fn the_screens_window_begins_anew() {
        let mut upload = Upload::default();
        for at in (0..40).chain(100..150) {
            voice(&mut upload, at, IN_USE);
        }
        upload.stand(T + 149, u32::try_from(T).ok());
        let of = |upload: &Upload, on: u64| {
            tells(upload, 149, Some(on))[2].map(|said| said.map(|said| (said.seconds, said.times)))
        };
        assert_eq!(of(&upload, 0), [Some((49, 2)), None], "in use throughout");
        upload.screen_on();
        assert_eq!(of(&upload, 60), [Some((49, 1)), None]);
        assert_eq!(of(&upload, 148), [Some((49, 1)), None], "its last second");
        assert_eq!(of(&upload, 149), [None, None]);
        assert_eq!(tells(&upload, 149, None)[2], [None, None], "no such window");
    }

    /// What no window reaches is forgotten, and an app of which nothing is left with it.
    #[test]
    fn a_statement_leaves_with_its_hour() {
        let minute = |at: u64| u32::try_from((T + at) / 60).unwrap_or(0);
        let second = |at: u64| u32::try_from(T + at).ok();
        let mut upload = Upload::default();
        for at in 0..40 {
            voice(&mut upload, at, NOTIFICATION);
        }
        upload.stand(T + 40, None);
        assert!(upload.forget(minute(7_200), None), "it may go on");
        upload.stand(T + 72, None);
        assert!(upload.seconds.is_empty() && upload.all.said.is_empty());
        assert!(
            upload.forget(minute(72), None),
            "its last window ended later"
        );
        upload.stand(T + 200, None);
        assert!(upload.run.is_none() && upload.seconds.is_empty());
        assert!(upload.forget(minute(39), None), "its last minute");
        assert!(
            upload.forget(minute(7_200), second(39)),
            "the screen's window"
        );
        assert_eq!(upload.away.said.len(), 1);
        assert!(!upload.forget(minute(7_200), second(40)));
        assert!(upload.away.said.is_empty());
    }

    /// A second that comes after every window that held it is taken into none; one that comes within them is, for the windows to come.
    #[test]
    fn a_second_that_comes_late_changes_nothing_told() {
        let mut upload = Upload::default();
        for at in 0..100 {
            voice(&mut upload, at, BACKGROUND);
        }
        upload.stand(T + 100, None);
        upload.note(T + 70, (9, 9), 900, IN_USE);
        assert_eq!(upload.seconds.len(), 29, "no window to come holds it");
        upload.note(T + 71, (FULL, 0), 900, IN_USE);
        assert_eq!(upload.seconds.len(), 29);
        assert_eq!(hour(&upload, 100), Some([100, 1, 100, 0]));
        voice(&mut upload, 100, BACKGROUND);
        upload.stand(T + 101, None);
        assert_eq!(
            hour(&upload, 101),
            Some([100, 1, 100, 0]),
            "a window with too many packets does not hold"
        );
    }

    /// No numbers and no moments make it panic: a release build would end the network part for it.
    #[test]
    fn no_numbers_make_it_panic() {
        let ends = [
            0,
            1,
            29,
            30,
            60,
            T,
            u64::from(u32::MAX) - 1,
            u64::from(u32::MAX),
            u64::MAX,
        ];
        for at in ends {
            for until in ends {
                let mut upload = Upload::default();
                for second in 0..70u64 {
                    let at = at.saturating_add(second);
                    upload.note(at, (50, 50), 3_000, BACKGROUND);
                    upload.note(at, (u16::MAX, u16::MAX), u64::MAX, NOTIFICATION);
                    upload.note(at.wrapping_mul(second), (50, 50), 3_000, IN_USE);
                }
                let session = u32::try_from(until).ok();
                upload.stand(until, session);
                upload.stand(u64::MAX, session);
                for minute in [0, 1, u32::MAX] {
                    let _ = upload.tells([minute, minute], Some(minute));
                }
                upload.set_back(until, session);
                upload.forget(0, session);
                upload.forget(u32::MAX, None);
            }
        }
        // Sums past their type stay at its end.
        let mut run = Run::new(0);
        for at in 0..4u32 {
            run.take(&Second {
                at: at * (u32::MAX / 3),
                bytes: u32::MAX,
                packets: u16::MAX,
                small: 0,
                stood: Stood::Background,
            });
        }
        let said = run.said.map(|said| (said.bytes, said.seconds, said.away));
        assert_eq!(said, Some((u32::MAX, u32::MAX, [u32::MAX, 0])));
    }
}

/// The rule as the engine feeds it, from its own marks and readings.
#[cfg(test)]
#[allow(
    clippy::arithmetic_side_effects,
    clippy::indexing_slicing,
    clippy::unreachable
)]
mod through_the_engine {
    use super::super::activity::tests::{T, UID, flow, telling_at, told};
    use super::super::clock::ManualClock;
    use super::super::logbook::{FlowBytes, Segments};
    use super::super::{Chain, Flow, Shared, Via, lock};
    use super::WINDOW;
    use crate::packet::UDP;
    use crate::snapshot::{AppNow, Sending};
    use crate::states::{Interval, State};
    use std::net::SocketAddr;
    use std::sync::Arc;

    struct Phone {
        shared: Shared,
        clock: Arc<ManualClock>,
    }

    impl Phone {
        fn new() -> Self {
            let (shared, clock, _) = telling_at(T);
            Self { shared, clock }
        }

        fn opened(&self, flow: Flow) -> Arc<FlowBytes> {
            let Some(bytes) = self.shared.record(flow) else {
                unreachable!("an open flow is live")
            };
            bytes
        }

        /// A connection of datagrams of the app `uid`.
        fn datagrams(&self, id: u64, uid: u32) -> Arc<FlowBytes> {
            self.opened(Flow {
                protocol: UDP,
                ..flow(id, Some(uid))
            })
        }

        /// `count` datagrams of 60 bytes on each of `flows`, in each of the seconds.
        fn send(&self, flows: &[&FlowBytes], seconds: std::ops::Range<u64>, count: u32) {
            for second in seconds {
                for packet in 0..count {
                    self.clock
                        .set(T + second * 1_000 + u64::from(packet * 900 / count));
                    for flow in flows {
                        flow.up(&self.shared, 60, 88);
                    }
                }
            }
        }

        /// A reading of the seconds of one span, `apps` in use or with their notification for the whole of it.
        fn read(&self, seconds: std::ops::Range<u64>, apps: &[(u32, State)]) {
            let (from, until) = (T + seconds.start * 1_000, T + seconds.end * 1_000);
            let mut reading = told(from, until, &[]);
            reading.screen = crate::states::Screen::On(Some(T));
            reading.intervals = apps
                .iter()
                .map(|&(uid, state)| Interval {
                    uid,
                    from,
                    until,
                    state,
                })
                .collect();
            self.shared.tell(&reading);
        }

        fn app(&self, uid: u32, at: u64) -> Option<AppNow> {
            let view = self.shared.now_view(T + at);
            view.apps.into_iter().find(|app| app.uid == Some(uid))
        }

        /// The hour's longest of the app `uid` at `at` milliseconds: of all, or of those with some of it unused.
        fn said(&self, uid: u32, at: u64, away: bool) -> Option<Sending> {
            self.app(uid, at)?.sending[1][usize::from(away)]
        }

        fn seconds(&self, uid: u32, at: u64) -> Option<u32> {
            self.said(uid, at, false).map(|said| said.seconds)
        }
    }

    /// "Now" states it from the seconds that no reading placed yet: 25 s after the first packet, once 24 whole ones are over, where
    /// the bar is a window and five seconds more. How long the app was in the background is known from the readings alone, and
    /// drawing it changes nothing that is held.
    #[test]
    fn it_is_stated_before_any_reading() {
        let phone = Phone::new();
        let voice = phone.datagrams(1, UID);
        let mut first = None;
        for second in 0..40 {
            phone.send(&[&voice], second..second + 1, 50);
            let said = phone.said(UID, second * 1_000 + 999, false);
            if said.is_some() && first.is_none() {
                first = Some(second);
            }
            assert_eq!(said, phone.said(UID, second * 1_000 + 999, false));
        }
        assert_eq!(first, Some(25));
        assert!(first < Some(u64::from(WINDOW) + 5));
        let whole = Sending {
            seconds: 40,
            packets: 2_000,
            bytes: 120_000,
            background: 0,
            notification: 0,
            times: 1,
        };
        assert_eq!(phone.said(UID, 41_000, false), Some(whole));
        assert_eq!(phone.said(UID, 41_000, true), None, "no state is told yet");
        phone.clock.set(T + 41_000);
        phone.read(0..20, &[]);
        let known = Sending {
            background: 20,
            ..whole
        };
        assert_eq!(phone.said(UID, 41_000, false), Some(known));
        assert_eq!(phone.said(UID, 41_000, true), Some(known));
        phone.read(20..41, &[(UID, State::Notification)]);
        let known = Sending {
            notification: 20,
            ..known
        };
        assert_eq!(phone.said(UID, 42_000, true), Some(known));
        let app = phone.app(UID, 42_000);
        let windows = app.map(|app| app.sending.map(|window| window[0].is_some()));
        assert_eq!(windows, Some([true; 3]));
        assert_eq!(
            phone.said(UID, 61 * 60_000, false),
            None,
            "the hour is over"
        );
    }

    /// With the screen off a reading may be ten minutes late, while a mark waits for two. The time of sending is told whole all the
    /// same; only the two minutes before the reading have a state.
    #[test]
    fn a_reading_ten_minutes_late_parts_nothing() {
        let phone = Phone::new();
        let (one, two) = (phone.datagrams(1, UID), phone.datagrams(2, UID));
        phone.send(&[&one, &two], 0..600, 8);
        phone.clock.set(T + 602_000);
        let whole = Sending {
            seconds: 600,
            packets: 9_600,
            bytes: 576_000,
            background: 0,
            notification: 0,
            times: 1,
        };
        assert_eq!(phone.said(UID, 602_000, false), Some(whole));
        phone.read(0..600, &[]);
        let known = Sending {
            background: 120,
            ..whole
        };
        assert_eq!(phone.said(UID, 602_000, true), Some(known));
        assert_eq!(phone.seconds(UID, 602_000), Some(600));
    }

    /// Two connections of one app are taken together, and those of two apps are not; a quarter hour's cut, a connection's end and the
    /// next one's beginning part nothing.
    #[test]
    fn an_apps_connections_are_taken_together() {
        let phone = Phone::new();
        let (one, two) = (phone.datagrams(1, UID), phone.datagrams(2, UID));
        let another = phone.datagrams(3, UID + 1);
        // 22:15 is 300 s in.
        phone.send(&[&one, &two, &another], 270..310, 3);
        phone.shared.finish(1);
        phone.read(0..290, &[]);
        let next = phone.datagrams(4, UID);
        phone.send(&[&next, &two, &another], 310..330, 3);
        phone.clock.set(T + 333_000);
        let told = |uid| {
            phone
                .said(uid, 333_000, false)
                .map(|s| (s.seconds, s.packets, s.times))
        };
        assert_eq!(told(UID), Some((60, 360, 1)));
        assert_eq!(told(UID + 1), None, "three packets a second");
        phone.read(290..331, &[]);
        assert_eq!(told(UID), Some((60, 360, 1)));
        assert_eq!(
            phone.said(UID, 333_000, true).map(|s| s.background),
            Some(60)
        );
    }

    /// Over TCP a packet counts as it crosses the tunnel, by its own payload, and its bytes as the relay reads them; a bare
    /// acknowledgement counts for nothing, nor what the app receives, nor a lookup, nor traffic of no app. A second of packets alone
    /// makes no row in "Now".
    #[test]
    fn only_packets_with_a_payload_that_an_app_sent_count() {
        let phone = Phone::new();
        let shared = &phone.shared;
        let direct = |id, uid| {
            let bytes = phone.opened(flow(id, uid));
            let segments = Segments::new(shared, (uid, false), Some(Arc::clone(&bytes)));
            (bytes, segments)
        };
        let (sent, sender) = direct(1, Some(UID));
        let (incoming, acks) = direct(2, Some(UID + 1));
        let (nobodys, nobody) = direct(3, None);
        let (_unread, unread) = direct(4, Some(UID + 2));
        let large = phone.datagrams(5, UID + 3);
        let largest = phone.datagrams(6, UID + 5);
        for second in 0..40 {
            for packet in 0..10 {
                phone.clock.set(T + second * 1_000 + packet * 50);
                sender.up(shared, 60, 112);
                nobody.up(shared, 60, 112);
                nobodys.up(shared, 60, 0);
                acks.up(shared, 0, 52);
                incoming.down(shared, 1_448, 0);
                acks.down(shared, 1_448, 1_500);
                unread.up(shared, 60, 112);
                shared.lookup(Some(UID + 4), 70);
                large.up(shared, 701, 729);
                largest.up(shared, 700, 728);
            }
            // The relay reads what came in two seconds in the first of them: packets alone are counted too.
            if second % 2 == 0 {
                sent.up(shared, 1_200, 0);
            }
        }
        let told = phone.said(UID, 41_000, false);
        assert_eq!(
            told.map(|s| (s.seconds, s.packets, s.bytes)),
            Some((40, 400, 24_000))
        );
        assert_eq!(
            phone.seconds(UID + 5, 41_000),
            Some(40),
            "the largest that is small"
        );
        for uid in [UID + 1, UID + 3] {
            let app = phone.app(uid, 41_000);
            assert_eq!(app.map(|app| app.sending), Some([[None; 2]; 3]), "{uid}");
        }
        assert!(phone.app(UID + 2, 41_000).is_none() && phone.app(UID + 4, 41_000).is_none());
        let view = shared.now_view(T + 41_000);
        let nobody = view.apps.iter().find(|app| app.uid.is_none());
        assert_eq!(nobody.map(|app| app.sending), Some([[None; 2]; 3]));
        // Placed, they are told alike.
        phone.read(0..41, &[]);
        assert_eq!(
            phone
                .said(UID, 43_000, true)
                .map(|s| (s.packets, s.background)),
            Some((400, 40))
        );
        assert!(phone.app(UID + 2, 43_000).is_none());
        let view = shared.now_view(T + 43_000);
        let nobody = view.apps.iter().find(|app| app.uid.is_none());
        assert_eq!(nobody.map(|app| app.sending), Some([[None; 2]; 3]));
    }

    /// The window since the screen came on begins anew each time it does: a statement that ended before is not of its number.
    #[test]
    fn the_screen_coming_on_begins_the_count_anew() {
        let phone = Phone::new();
        let voice = phone.datagrams(1, UID);
        phone.send(&[&voice], 0..40, 50);
        phone.read(0..80, &[]);
        let times = |at| {
            let app = phone.app(UID, at)?;
            Some(app.sending.map(|[all, _]| all.map(|said| said.times)))
        };
        assert_eq!(times(81_000), Some([Some(1); 3]));
        let mut reading = told(T + 80_000, T + 95_000, &[]);
        reading.screen = crate::states::Screen::On(Some(T + 90_000));
        phone.clock.set(T + 95_000);
        phone.shared.tell(&reading);
        phone.send(&[&voice], 100..140, 50);
        assert_eq!(times(141_000), Some([Some(2), Some(2), Some(1)]));
    }

    /// It needs no destination: an app through the user's tool with its destinations left out is told, and so is the tool. Of an SDK
    /// Runtime, whose app can be on the screen while Android records no use under its number, no state is told.
    #[test]
    fn an_app_is_told_whatever_the_way() {
        const TOOL: u32 = 10_200;
        const RUNTIME: u32 = UID + 10_000;
        let phone = Phone::new();
        *lock(&phone.shared.chain) = Some(Arc::new(Chain {
            proxy: SocketAddr::from(([127, 0, 0, 1], 10_808)),
            credentials: None,
            tool: TOOL,
            apps: Some(std::collections::HashSet::from([UID])),
            udp: true,
            log_destinations: false,
        }));
        let hidden = phone.opened(Flow {
            via: Via::Tool,
            ..flow(1, Some(UID))
        });
        let (tools, runtimes) = (phone.datagrams(2, TOOL), phone.datagrams(3, RUNTIME));
        phone.send(&[&hidden, &tools, &runtimes], 0..40, 8);
        phone.clock.set(T + 43_000);
        phone.read(0..41, &[]);
        let app = phone.app(UID, 43_000);
        assert_eq!(
            app.map(|app| (app.places.len(), app.through_tool)),
            Some((0, true))
        );
        for uid in [UID, TOOL] {
            let told = phone
                .said(uid, 43_000, true)
                .map(|s| (s.seconds, s.background));
            assert_eq!(told, Some((40, 40)), "{uid}");
        }
        let told = phone
            .said(RUNTIME, 43_000, false)
            .map(|s| (s.seconds, s.background));
        assert_eq!(told, Some((40, 0)));
        assert_eq!(phone.said(RUNTIME, 43_000, true), None);
    }

    /// A clear leaves nothing of before, also of the seconds that wait; what comes after is judged by itself.
    #[test]
    fn a_clear_leaves_nothing_of_it() {
        let phone = Phone::new();
        let voice = phone.datagrams(1, UID);
        phone.send(&[&voice], 0..60, 50);
        phone.read(0..40, &[]);
        assert_eq!(phone.seconds(UID, 61_000), Some(60));
        phone.clock.set(T + 60_000);
        lock(&phone.shared.activity).counts.clear(T + 60_000);
        assert_eq!(phone.seconds(UID, 60_000), None);
        phone.send(&[&voice], 60..80, 50);
        phone.read(40..70, &[]);
        assert_eq!(phone.seconds(UID, 82_000), None, "twenty seconds");
        phone.send(&[&voice], 80..90, 50);
        assert_eq!(phone.seconds(UID, 92_000), Some(30));
        phone.clock.set(T + 92_000);
        phone.read(70..90, &[]);
        assert_eq!(
            phone
                .said(UID, 92_000, true)
                .map(|s| (s.seconds, s.background)),
            Some((30, 30))
        );
    }

    /// A clock set back into the time of sending ends it there, and the new clock's seconds are judged by themselves.
    #[test]
    fn a_clock_set_back_makes_no_time() {
        let phone = Phone::new();
        let voice = phone.datagrams(1, UID);
        phone.send(&[&voice], 0..100, 50);
        phone.read(0..98, &[]);
        phone.send(&[&voice], 90..110, 50);
        let told = |at| {
            phone
                .said(UID, at, false)
                .map(|s| (s.seconds, s.packets, s.times))
        };
        assert_eq!(told(112_000), Some((100, 5_000, 1)));
        phone.send(&[&voice], 110..120, 50);
        assert_eq!(told(122_000), Some((100, 5_000, 2)));
    }

    /// More packets in a second than a mark counts are of no window, though the rest would hold.
    #[test]
    fn a_flood_is_not_told() {
        for (packets, told) in [(4_094, Some(30)), (4_095, None), (9_000, None)] {
            let phone = Phone::new();
            let voice = phone.datagrams(1, UID);
            phone.send(&[&voice], 0..10, 10);
            phone.clock.set(T + 10_000);
            for _ in 0..packets {
                voice.up(&phone.shared, 60, 88);
            }
            phone.send(&[&voice], 11..30, 10);
            // Whether its seconds wait or were placed.
            assert_eq!(phone.seconds(UID, 32_000), told, "{packets}");
            phone.clock.set(T + 32_000);
            phone.read(0..30, &[]);
            assert_eq!(phone.seconds(UID, 32_000), told, "{packets}");
        }
    }
}
