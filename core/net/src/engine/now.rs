//! The live counters behind "Now" (ADR 0046, decision 2 (d)): each placed second's bytes, as the app sent
//! and received them, go to its app's counts by state, in whole minutes over the last hour and since
//! the screen last came on, and to the destination its flow reached, named as W3 names it. A chained
//! app's flow whose destination stays out of the log adds to its app's counts only, with the mark that it
//! went through the user's tool ("Log where these apps connect" off). Lookups to the network part's own DNS address
//! are the log's only.
//!
//! All of it is memory only, written to no file, kept with retention "none" too, handed to the next
//! engine when the tunnel is set up again, and gone when the network part stops. It is bounded: at most [`APPS`]
//! apps, each with at most 61 minutes of counts, and [`PLACES`] destinations for all apps together and
//! [`PLACES_PER_APP`] for one, each with at most 61 minutes of counts and names of at most 253 bytes;
//! past a bound, the app or destination with bytes the longest ago gives way (ADR 0046's "How it is
//! built" gives the bytes).
//!
//! Of what was sent to a destination it is also held how much went while the app was in the background, and how much
//! while its notification could show (ADR 0061, decision 1), so that "Now" can say to which kinds of destination an app
//! sent while it was not used: the kinds are matched there, since the engine knows neither the app's company nor a kind.
//! What was sent while it was used, or in no state, is in the destination's bytes alone.
//!
//! And for each app what the rule of apps that keep sending knows of it ([`super::sending`]), fed with the same placed seconds,
//! whatever the destination or the way. The view adds the seconds not placed yet, so that a statement waits for no reading.
//!
//! The seconds not placed yet count in the snapshot in a column of their own, "not told yet", from the
//! flows' and the held segments' marks, so that the view needs no reading to show them.
//!
//! Bytes in no state are also counted by why (no usage access, no events, told too late, no app, not
//! told), in the minutes that hold some only, so that "Now" can say why an app's bytes have no state (W5's
//! third part). And a window of its own, "while the screen was off", holds each app's bytes by state from
//! the moment the screen went off to the moment it came on again, kept from then until the screen next
//! goes off, for the summary's "While the screen was off (2 h 10 min), N apps you were not using sent X"
//! (ADR 0046, decision 2 (a)). [`Counts::clear`] forgets all of it at once, for ADR 0047's profile.

use super::activity::{Mark, Of};
use super::logbook::{FlowBytes, without_destination};
use super::proxied::{
    Keeps, app_of, holds_destination, own_first_hop, own_proxy, strips, tool_own, windowed,
};
use super::sending::Upload;
use super::standing::{self, Happened, Side, Standing};
use super::{Flow, NamedBy, Network, Shared, TCP, Via, lock};
use crate::snapshot::{
    AppNow, Away, COLUMNS, Kept, KeptOff, OFF, PlaceNow, Sending, Snapshot,
    WINDOWS as VIEW_WINDOWS, Ways,
};
use crate::states::{Placed, State, Unknown};
use std::collections::{BTreeMap, HashMap, VecDeque};
use std::time::Duration;

/// At most this many apps have counts kept; one more takes the place of the one with bytes the
/// longest ago.
pub(super) const APPS: usize = 512;

/// At most this many destinations are kept for all apps together.
pub(super) const PLACES: usize = 2_048;

/// At most this many destinations are kept for one app.
pub(super) const PLACES_PER_APP: usize = 128;

/// At most this many addresses' organisations are kept for the view; past it they are looked up anew.
const ORGANISATIONS: usize = 4_096;

/// At most this many addresses' organisations are looked up for one snapshot, out of every lock, so that
/// the first snapshot after a busy hour neither holds the engine nor waits long (review b1 of W5's
/// second part, engine, finding 7); the others come in the next.
const LOOKUPS_PER_VIEW: usize = 64;

/// The windows of the live view in whole minutes: the current one and the 9, or the 59, before it.
pub(super) const WINDOWS: [u64; 2] = [10, 60];

/// How long after an app's own proxy's connection ends "Now" still shows its first hop in full, while its app's
/// first hops are not kept (ADR 0052, R2): in time since the phone started, sleep included, so that ten minutes
/// asleep are ten minutes and a wall clock set back or forward changes nothing in it. Equal to
/// `proxied::SUBSTITUTION`, and apart from it: that one is how long a messenger's direct connection keeps a
/// connection elsewhere from being named its proxy.
pub(super) const SHOWN: Duration = Duration::from_mins(10);

/// An app's own proxy's connection that ended, for its first hop's window in "Now": its app, its first hop as a
/// place keys it, when it ended, in time since the phone started, and whether it was the chained tool's flow tied to
/// what the chain asked the tool for, whose end gives way first (R10, review-D-engine major 2).
struct End {
    uid: Option<u32>,
    flow: Flow,
    at: Duration,
    tied: bool,
}

/// Whether an end of the app `uid` whose window still runs at `boot` is the place `flow`'s, or the app is a tool
/// known late within its window from then (`joined`, audit-D m7). Saturating: an end near the clock's largest value
/// must not overflow, which aborts a release build.
fn shown_after(
    (ended, joined): (&[End], &[(u32, Duration)]),
    uid: Option<u32>,
    flow: &Flow,
    boot: Duration,
) -> bool {
    let running = |at: Duration| at.saturating_add(SHOWN) > boot;
    ended
        .iter()
        .any(|end| end.uid == uid && running(end.at) && same_place(&end.flow, flow))
        || joined
            .iter()
            .any(|&(tool, at)| Some(tool) == uid && running(at))
}

/// Bytes up and down by column: no state, in use, with its notification, in the background.
type ByState = [Ways; 4];

/// Bytes up and down in no state, by why ([`Placed::reason`]): no usage access, no events, told too
/// late, no app, not told.
type ByReason = [Ways; 5];

/// Counts in whole minutes: the minute (of the wall clock, since 1970), and its counts.
type Minutes<T> = VecDeque<(u64, T)>;

/// What went to a destination and came from it, and of what was sent, how much while its app was not used.
#[derive(Clone, Copy, Default, PartialEq, Eq)]
struct Reach {
    ways: Ways,
    away: Away,
}

/// The same for one minute, what was sent while its app was not used in 32 bits, held at their end (4 GB a minute), so that an
/// hour of every destination takes a megabyte more and not two.
#[derive(Clone, Copy, Default)]
struct Minute {
    ways: Ways,
    away: [u32; 2],
}

impl Reach {
    fn add(&mut self, more: &Self) {
        add(&mut self.ways, more.ways);
        add(&mut self.away, more.away);
    }

    fn add_minute(&mut self, minute: &Minute) {
        self.add(&Self {
            ways: minute.ways,
            away: minute.away.map(u64::from),
        });
    }
}

impl Minute {
    fn add(&mut self, more: &Reach) {
        add(&mut self.ways, more.ways);
        for (held, more) in self.away.iter_mut().zip(more.away) {
            *held = held.saturating_add(u32::try_from(more).unwrap_or(u32::MAX));
        }
    }
}

/// Of `up` bytes sent in a second placed so, those sent while the app was not used.
fn away(placed: Placed, up: u64) -> Away {
    match placed {
        Placed::Known(State::Background) => [up, 0],
        Placed::Known(State::Notification) => [0, up],
        Placed::Known(State::InUse) | Placed::Unknown(_) => [0, 0],
    }
}

/// Adds to the count of `minute`, kept in order, and forgets the minutes no window reaches from the
/// newest.
fn add_minute<T: Default>(minutes: &mut Minutes<T>, minute: u64, add: impl FnOnce(&mut T)) {
    let at = minutes.iter().rposition(|(m, _)| *m <= minute);
    match at {
        Some(i) if minutes[i].0 == minute => add(&mut minutes[i].1),
        _ => {
            let mut counts = T::default();
            add(&mut counts);
            minutes.insert(at.map_or(0, |i| i + 1), (minute, counts));
        }
    }
    let newest = minutes.back().map_or(minute, |(m, _)| *m);
    while minutes
        .front()
        .is_some_and(|(m, _)| m + WINDOWS[1] <= newest)
    {
        minutes.pop_front();
    }
}

/// How a placed second's bytes were seen: on a flow to a destination, directly or through the user's
/// tool; on a chained flow whose destination stays out of the log; on a flow that went directly and
/// whose destination a chain set after it opened leaves out; or as lookups, which the live view does
/// not count.
#[derive(Clone, Copy)]
pub(super) enum Seen<'a> {
    Flow(&'a Flow),
    /// A flow of the chained tool tied to what the chain asked the tool for (R10): shown as the tool's own, its place
    /// not guarded, as it is a chained app's destination (review-D-engine major 2).
    Tied(&'a Flow),
    Routed(&'a Flow),
    /// The flow is told for its number and protocol alone, here and below: where it goes is kept nowhere.
    Hidden(&'a Flow),
    /// A flow not through the tool whose destination stays out: through a `WireGuard` tunnel (W7) with
    /// "Log where these apps connect" off, with its number, or one that went directly before a chain left
    /// its destination out, or a circumvention tool's own segment held past its window (R10).
    HiddenDirect(Option<u32>, &'a Flow),
    Lookups,
}

impl<'a> Seen<'a> {
    /// The flow it was on, where its destination is kept.
    fn flow(self) -> Option<&'a Flow> {
        match self {
            Self::Flow(flow) | Self::Tied(flow) | Self::Routed(flow) => Some(flow),
            Self::Hidden(_) | Self::HiddenDirect(..) | Self::Lookups => None,
        }
    }

    /// The flow it was on, and the way of one whose destination stays out: `None` for the tool's, or the tunnel's number.
    fn alone(self) -> Option<(&'a Flow, Option<u32>)> {
        match self {
            Self::Hidden(flow) => Some((flow, None)),
            Self::HiddenDirect(Some(t), flow) => Some((flow, Some(t))),
            _ => None,
        }
    }

    pub(super) fn of(of: &'a Of) -> Self {
        match of {
            Of::Flow {
                flow,
                hidden,
                direct,
                tied,
            } => Self::live(flow, *hidden, *direct, *tied),
            Of::Lookups => Self::Lookups,
        }
    }

    /// A live flow, by whether its destination stays out of the log, whether it went directly, and whether it is the
    /// chained tool's, tied: only a flow that went through the tool marks its app so (review b2 of W5's second part,
    /// N3).
    pub(super) fn live(flow: &'a Flow, hidden: bool, direct: bool, tied: bool) -> Self {
        match (hidden, direct) {
            (false, true) if tied => Self::Tied(flow),
            // An app's own proxy with its destination left out keeps a place of its own: its kind, with no
            // address or name (ADR 0052).
            (true, true) if flow.proxy.is_some() => Self::Flow(flow),
            (true, false) => Self::Hidden(flow),
            (true, true) => Self::HiddenDirect(
                match flow.via {
                    Via::Tunnel(t) => Some(t),
                    Via::Direct | Via::Tool | Via::NetworkProxy => None,
                },
                flow,
            ),
            (false, true) => Self::Flow(flow),
            (false, false) => Self::Routed(flow),
        }
    }
}

/// A destination an app reached: the latest flow to it, as it was named, and its bytes.
struct Place {
    flow: Flow,
    minutes: Minutes<Minute>,
    session: Reach,
    /// The last second with bytes to it.
    last: u64,
    /// The last second a flow to it that went through the user's tool counted, if one did.
    routed: Option<u64>,
    /// Whether it was made as a circumvention tool's own first hop (R10, `proxied::tool_own`), from the tools read at
    /// the top of the count: guarded against floods as an own proxy's first hop is (audit-D m3).
    tool: bool,
    /// What the rule of connections kept open knows of its TCP connections, and what it was not told yet
    /// ([`super::standing`]).
    kept: standing::Place,
}

impl Place {
    /// The latest flow's address, ECH, resolver and network, for a destination named alike.
    fn latest(&mut self, flow: &Flow) {
        self.flow.destination = flow.destination;
        self.flow.protocol = flow.protocol;
        self.flow.ech = flow.ech;
        self.flow.came_in = flow.came_in;
        self.flow.network = flow.network;
        if self.flow.resolver != flow.resolver {
            self.flow.resolver.clone_from(&flow.resolver);
        }
    }

    /// Whether a flood of other places must not push it out (R8): an own proxy's first hop, or a tool's own while it
    /// has no own proxy of its own and its address.
    fn guarded(&self) -> bool {
        own_first_hop(&self.flow)
            || (self.tool && !own_proxy(&self.flow) && !self.flow.destination.ip().is_unspecified())
    }
}

/// Whether two flows reach one destination as the live view shows it: by name, where the name came
/// from, the DNS name beside it and the app's own DNS; and by address where neither has a name; and
/// through the same proxy, if any (ADR 0052).
pub(super) fn same_place(a: &Flow, b: &Flow) -> bool {
    a.proxy == b.proxy
        && a.name == b.name
        && a.named_by == b.named_by
        && a.dns_name == b.dns_name
        && a.dns == b.dns
        && (a.name.is_some() || a.destination.ip() == b.destination.ip())
}

/// One app's counts.
#[derive(Default)]
struct App {
    /// Each minute's bytes by state, and in no state by why where it holds some: one entry, so that a minute
    /// leaves with both (review c1 of W5's third part, engine, finding 3: kept apart, the whys outlived their
    /// minute, and after a clock set back exceeded the column of no state, which the reader refuses).
    minutes: Minutes<Columns>,
    session: ByState,
    session_reasons: ByReason,
    /// The last second a flow of it went through the user's tool with its destination left out.
    through_tool: Option<u64>,
    /// The last second a flow of it went through a `WireGuard` tunnel with its destination left out, and
    /// that tunnel's number (W7).
    through_tunnel: Option<(u64, u32)>,
    /// The last second it sent or received.
    last: u64,
    places: Vec<Place>,
    /// For a circumvention tool (R10): the last second of its bytes with no place, as a place of its own dropped
    /// after its window, or a flow of its hidden, so that "Now" says some of its connections are not shown.
    left_out: Option<u64>,
    /// Its connections whose destination stays out, each with a list of its own, since nothing may say that two went to one
    /// place: at most [`ALONE`].
    alone: Vec<Alone>,
    /// How much was noted for its lists since they were told last: past [`NOTED`] they go ([`App::noting`]).
    noted: usize,
    /// What the rule of apps that keep sending knows of it, once it sent something.
    sending: Option<Box<Upload>>,
}

/// A connection through the user's tool, or through the `WireGuard` tunnel `tunnel`, whose destination stays out.
struct Alone {
    line: u32,
    tunnel: Option<u32>,
    /// The last second with bytes on it.
    last: u64,
    kept: standing::Place,
}

/// The most such connections kept of one app: those whose lists hold the least give way first, then the one longest silent.
const ALONE: usize = 32;

/// The most that waits to be told to one app's lists, some 400 kB. A reading tells them, but an app that opens and closes
/// connections as fast as it can brings thousands of ends a second between two, of no bound but its own speed; no app that keeps
/// one open comes near it.
pub(super) const NOTED: usize = 16_384;

/// The most places kept with the window while the screen was off ([`Off::kept`]): the ones with the longest times.
const KEPT_OFF: usize = 64;

/// One minute of an app: its bytes by state, and those in no state by why, only where it holds some.
#[derive(Default)]
struct Columns {
    states: ByState,
    reasons: Option<Box<ByReason>>,
}

/// One app's bytes in the window "while the screen was off".
#[derive(Default)]
struct OffApp {
    bytes: ByState,
    reasons: ByReason,
    /// The last second it sent or received.
    last: u64,
}

/// The window "while the screen was off": from the moment the screen went off to the moment it came on
/// again, in milliseconds since 1970, and each app's bytes by state in it, at most [`APPS`] apps. A second
/// counts in it when it began in that span. Kept from the screen-on that closed it until the screen next
/// goes off; while the screen is off, the window runs.
pub(super) struct Off {
    pub(super) from: u64,
    pub(super) until: Option<u64>,
    apps: HashMap<Option<u32>, OffApp>,
    /// What apps kept open in it, to places that no other window reaches any more: at most [`KEPT_OFF`].
    kept: Vec<KeptOff>,
}

impl Off {
    /// Whether the second `second` falls in the window.
    fn holds(&self, second: u64) -> bool {
        let at = second.saturating_mul(1000);
        at >= self.from && self.until.is_none_or(|until| at < until)
    }

    /// Keeps what an app kept open to a place that goes, if it ended in this window: one for a place, the longer.
    fn keep(&mut self, one: KeptOff) {
        if !self.holds(one.kept.until / 1000) {
            return;
        }
        let same = |k: &KeptOff| k.uid == one.uid && k.via == one.via && k.to == one.to;
        match self.kept.iter_mut().find(|k| same(k)) {
            Some(before) if before.kept.seconds >= one.kept.seconds => return,
            Some(before) => *before = one,
            None => self.kept.push(one),
        }
        if self.kept.len() > KEPT_OFF
            && let Some(shortest) = (0..self.kept.len()).min_by_key(|&i| self.kept[i].kept.seconds)
        {
            self.kept.swap_remove(shortest);
        }
    }

    fn count(&mut self, uid: Option<u32>, second: u64, placed: Placed, ways: Ways) {
        if !self.apps.contains_key(&uid) && self.apps.len() >= APPS {
            let oldest = self
                .apps
                .iter()
                .min_by_key(|(_, app)| app.last)
                .map(|(uid, _)| *uid);
            if let Some(oldest) = oldest {
                self.apps.remove(&oldest);
            }
        }
        let app = self.apps.entry(uid).or_default();
        add(&mut app.bytes[placed.column()], ways);
        if let Some(why) = placed.reason() {
            add(&mut app.reasons[why], ways);
        }
        app.last = app.last.max(second);
    }
}

impl App {
    /// The screen came on: its window begins anew.
    fn screen_on(&mut self) {
        self.session = ByState::default();
        self.session_reasons = ByReason::default();
        for place in &mut self.places {
            place.session = Reach::default();
        }
        if let Some(sending) = &mut self.sending {
            sending.screen_on();
        }
    }

    /// Tells the rule of apps that keep sending what one of its connections sent in the second `mark` begins, `up` bytes. Of an SDK
    /// Runtime, whose app can be on the screen while Android records no use under its number, without a state.
    fn sends(&mut self, uid: Option<u32>, (mark, up): (&Mark, u64), placed: Placed) {
        let packets = mark.packets();
        let Some(uid) = uid.filter(|_| packets.0 > 0 || up > 0) else {
            return;
        };
        let placed = if app_of(uid) == uid {
            placed
        } else {
            Placed::Unknown(Unknown::NotTold)
        };
        let sending = self.sending.get_or_insert_default();
        sending.note(mark.second(), packets, up, placed);
    }

    /// Adds a placed second's bytes, in `minute`, to its column, and to its why where it has no state.
    fn add(&mut self, minute: u64, placed: Placed, ways: Ways, in_session: bool) {
        let column = placed.column();
        add_minute(&mut self.minutes, minute, |counts: &mut Columns| {
            add(&mut counts.states[column], ways);
            if let Some(why) = placed.reason() {
                add(
                    &mut counts.reasons.get_or_insert_with(Box::default)[why],
                    ways,
                );
            }
        });
        if in_session {
            add(&mut self.session[column], ways);
            if let Some(why) = placed.reason() {
                add(&mut self.session_reasons[why], ways);
            }
        }
    }
}

/// Each app's counts by state, and the window since the screen came on.
pub(super) struct Counts {
    apps: HashMap<Option<u32>, App>,
    /// How many destinations all apps keep together.
    places: usize,
    /// The organisation behind each address the view looked up, at most [`ORGANISATIONS`] of them.
    organisations: HashMap<std::net::IpAddr, Option<(Network, String)>>,
    /// When the screen last came on, in milliseconds since 1970: the window "since the screen came on".
    session: Option<u64>,
    /// The window "while the screen was off", once the screen went off.
    off: Option<Off>,
    /// The first second counted since the live memory was last cleared ([`Counts::clear`]), 0 for never:
    /// seconds before it, placed later, are not counted again.
    cleared: u64,
    /// A moment at or before which no screen-off opens a window: that of a window the last clear forgot, or
    /// the new clock's now when a clock set back forgot one, so that a reading that tells it again, as the network
    /// part's Kotlin side does with its moments moved back, does not open it anew, empty (review c1 of W5's third
    /// part, engine, finding 2).
    off_floor: u64,
    /// When the engine began counting, in milliseconds since 1970 (0 before it is told): the window while the
    /// screen was off begins no earlier, so that it never claims hours the network part did not see (finding 6).
    began: u64,
    /// The ends of apps' own proxies' connections, and of circumvention tools' own (R10), for their first hops'
    /// window ([`SHOWN`]): one for each place, the latest, at most [`PLACES_PER_APP`] of one app's and [`PLACES`] in
    /// all. Cleared with the rest, and handed to the next engine with the rest.
    ended: Vec<End>,
    /// The circumvention tools the set named late (R10's late tools), each with when, in time since the phone started:
    /// within [`SHOWN`] from then, each of their places and segments held is within its window, as if it had ended
    /// then (audit-D m7). One for each tool, at most the tools handed; gone past the window.
    joined: Vec<(u32, Duration)>,
    /// Who is a tool and whose first hops are kept, as read at the top of each settling and view (`Shared::settle`,
    /// `Shared::hold`, `Shared::now_view`): a new place is marked a tool's by it (audit-D m3). None by default.
    pub(super) keeps: Keeps,
    /// What the rule of connections kept open follows of every app ([`super::standing`]).
    pub(super) standing: Standing,
}

impl Default for Counts {
    fn default() -> Self {
        Self {
            apps: crate::map(),
            places: 0,
            organisations: crate::map(),
            session: None,
            off: None,
            cleared: 0,
            off_floor: 0,
            began: 0,
            ended: Vec::new(),
            joined: Vec::new(),
            keeps: Keeps::default(),
            standing: Standing::default(),
        }
    }
}

impl Counts {
    /// The screen came on at `since`: the window since it did begins anew, and the window "while the screen
    /// was off", if it runs and began before, ends there.
    pub(super) fn screen_on(&mut self, since: u64) {
        if let Some(off) = self
            .off
            .as_mut()
            .filter(|off| off.until.is_none() && off.from <= since)
        {
            off.until = Some(since);
        }
        if self.session == Some(since) {
            return;
        }
        self.session = Some(since);
        for app in self.apps.values_mut() {
            app.screen_on();
        }
    }

    /// The screen went off at `at`: the window "while the screen was off" begins there, or where the engine
    /// began counting if that is later, in place of the one before, unless it is that one, or one before it,
    /// or one the last clear or a clock set back forgot.
    pub(super) fn screen_off(&mut self, at: u64) {
        let from = at.max(self.began);
        if at <= self.off_floor || self.off.as_ref().is_some_and(|off| off.from >= from) {
            return;
        }
        self.off = Some(Off {
            from,
            until: None,
            apps: crate::map(),
            kept: Vec::new(),
        });
        // What was kept of the window before went with it; what no window reaches goes too, though nobody opens the view.
        self.forget_old(from);
    }

    /// The engine began counting at `now`, in milliseconds since 1970: kept from the first engine of the run,
    /// as the counts are handed over.
    pub(super) fn begin(&mut self, now: u64) {
        if self.began == 0 {
            self.began = now;
        }
    }

    /// Forgets everything the live view holds, at the wall clock's `now`: every app's counts in every
    /// window, its destinations, the window "while the screen was off" and the organisations looked up, for
    /// ADR 0047's profile, which clears them at each screen-off. Seconds before `now` that are placed later
    /// are not counted, so nothing from before shows again; the moment the screen came on is kept, as it
    /// names no app. What this cannot clear is not the live view's: the flows still open, which the engine
    /// needs to carry them, and the seconds and segments waiting for their states, which are the log's.
    pub(super) fn clear(&mut self, now: u64) {
        let off_floor = self.off.as_ref().map_or(self.off_floor, |off| off.from);
        *self = Self {
            session: self.session,
            cleared: now.div_ceil(1000),
            off_floor: off_floor.max(self.off_floor),
            began: now,
            keeps: std::mem::take(&mut self.keeps),
            standing: std::mem::take(&mut self.standing).cleared(now),
            ..Self::default()
        };
    }

    /// Whether the live view counts the second `second`: one before the last clear is not.
    pub(super) fn counted(&self, second: u64) -> bool {
        second >= self.cleared
    }

    /// The wall clock was set back to `now`: the minutes later than its own are of the old clock, and so
    /// is the moment the screen came on if it is later too; both are forgotten, so that the windows hold
    /// the new clock's bytes (review b1 of W5's second part, engine, finding 5). The moments of a clear, and
    /// when counting began, come down to the new clock's now, so that what is counted after shows (review c1
    /// of W5's third part, engine, finding 1: a clear before a set back blanked the view for the set back's
    /// length).
    pub(super) fn set_back(&mut self, now: u64) {
        self.cleared = self.cleared.min(now.div_ceil(1000));
        self.off_floor = self.off_floor.min(now);
        self.began = self.began.min(now);
        let minute = now / 60_000;
        let session = self.session_second();
        let mut gone = 0;
        for app in self.apps.values_mut() {
            if let Some(sending) = &mut app.sending {
                sending.set_back(now / 1000, session);
            }
            app.minutes.retain(|(m, _)| *m <= minute);
            for place in &mut app.places {
                place.minutes.retain(|(m, _)| *m <= minute);
            }
            app.places.retain(|place| {
                let keep = !place.minutes.is_empty() || place.session != Reach::default();
                gone += usize::from(!keep);
                keep
            });
            // A later one would outlive its hour.
            for alone in &mut app.alone {
                alone.last = alone.last.min(now / 1000);
            }
        }
        self.places -= gone;
        // The window "while the screen was off" of the old clock, if it reaches past the new clock's now.
        if self
            .off
            .as_ref()
            .is_some_and(|off| off.until.unwrap_or(off.from) > now)
        {
            self.off = None;
            // The network part's Kotlin side moves the window's moments back with the clock and tells them again: the
            // window, forgotten with its bytes, is not opened anew from them, empty.
            self.off_floor = now;
        }
        if self.session.is_some_and(|since| since > now) {
            self.session = None;
            for app in self.apps.values_mut() {
                app.screen_on();
            }
        }
    }

    /// Counts the place a flow was counted under, `from`, as the place `to` from now on: as a proxy its bytes
    /// declared, or a messenger's inferred, names it (ADR 0052), or a messenger's proxy taken back makes it what
    /// it would have been (the fix round's S-M2). Its bytes stay, merged into a place that already is `to`, and
    /// what was said of it goes.
    pub(super) fn rename_place(&mut self, uid: Option<u32>, from: &Flow, to: &Flow) {
        if let Some(off) = self.off.as_mut() {
            let named = Some(name_of(from));
            off.kept.retain(|k| Some(k.uid) != uid || k.to != named);
        }
        let Some(app) = self.apps.get_mut(&uid) else {
            return;
        };
        let mut at = 0;
        while at < app.places.len() {
            let flow = &app.places[at].flow;
            if same_place(flow, from) && !same_place(flow, to) && rename(&mut app.places, at, to) {
                // Merged: the place now at `at` is another, read next.
                self.places -= 1;
            } else {
                at += 1;
            }
        }
    }

    /// An app's own proxy's connection ended at `at`, in time since the phone started, its first hop `flow`: its
    /// place stays in full for [`SHOWN`] more. A later end of the same place takes the earlier's place. Past an app's
    /// bound its own oldest end goes, and past the bound of all the oldest of the app that holds the most. An end
    /// read as `Duration::MAX`, the clock's failure, is not kept: its place is stripped once its flow is gone.
    pub(super) fn end(&mut self, uid: Option<u32>, flow: Flow, at: Duration, tied: bool) {
        if at == Duration::MAX {
            return;
        }
        if let Some(end) = self
            .ended
            .iter_mut()
            .find(|end| end.uid == uid && same_place(&end.flow, &flow))
        {
            end.at = end.at.max(at);
            end.tied &= tied;
            return;
        }
        self.ended.push(End {
            uid,
            flow,
            at,
            tied,
        });
        let over = if self.ended.iter().filter(|end| end.uid == uid).count() > PLACES_PER_APP {
            Some(uid)
        } else if self.ended.len() > PLACES {
            let mut by_app: HashMap<Option<u32>, usize> = crate::map();
            for end in &self.ended {
                *by_app.entry(end.uid).or_default() += 1;
            }
            by_app
                .into_iter()
                .max_by_key(|(_, n)| *n)
                .map(|(uid, _)| uid)
        } else {
            None
        };
        // A tied end, a chained app's destination's, gives way before the tool's own (review-D-engine major 2).
        if let Some(over) = over
            && let Some(oldest) = (0..self.ended.len())
                .filter(|&i| self.ended[i].uid == over)
                .min_by_key(|&i| (!self.ended[i].tied, self.ended[i].at))
        {
            self.ended.swap_remove(oldest);
        }
    }

    /// The flows of the app `uid`'s places, read with no view, which sweeps.
    #[cfg(test)]
    pub(super) fn places_of(&self, uid: Option<u32>) -> Vec<Flow> {
        self.apps
            .get(&uid)
            .map(|app| app.places.iter().map(|p| p.flow.clone()).collect())
            .unwrap_or_default()
    }

    /// Whether an end of the app `uid` whose window still runs at `boot` is the place `flow`'s.
    pub(super) fn shown_after_end(&self, uid: Option<u32>, flow: &Flow, boot: Duration) -> bool {
        shown_after((&self.ended, &self.joined), uid, flow, boot)
    }

    /// Strips the first hops whose window ended at `boot`, in time since the phone started (R2): every place that
    /// shows a first hop `keeps` does not keep ([`strips`]), that no end whose window still runs matches, and that
    /// `open` says no live flow of its app matches. An own proxy's is left out as the log leaves it, merged into the
    /// app's place of the same kind and facts, if it has one; a circumvention tool's own is dropped, its bytes kept in
    /// its app's totals and marked as left out (R10, D5). Either way its address's organisation leaves the view's memory
    /// (as `hide` does for chained apps), and a place stripped or dropped is never full again. Then the ends past their
    /// window go. The ends are read first, as they are fewer than the live flows, and the tracker rule last.
    pub(super) fn expire_first_hops(
        &mut self,
        boot: Duration,
        keeps: &Keeps,
        open: &dyn Fn(Option<u32>, &Flow) -> bool,
    ) {
        let Self {
            apps,
            places,
            organisations,
            ended,
            joined,
            ..
        } = self;
        for (&uid, app) in apps.iter_mut() {
            let mut at = 0;
            while at < app.places.len() {
                // A UID that is a tool no longer is guarded no longer.
                app.places[at].tool &= keeps.tool(uid);
                let flow = &app.places[at].flow;
                if !windowed(flow, keeps)
                    || shown_after((ended, joined), uid, flow, boot)
                    || open(uid, flow)
                    || !strips(flow, keeps)
                {
                    at += 1;
                    continue;
                }
                organisations.remove(&flow.destination.ip());
                if !own_proxy(flow) {
                    let gone = app.places.swap_remove(at);
                    *places -= 1;
                    app.left_out = app.left_out.max(Some(gone.last));
                    continue;
                }
                let stripped = without_destination(flow);
                if rename(&mut app.places, at, &stripped) {
                    *places -= 1;
                } else {
                    at += 1;
                }
            }
        }
        ended.retain(|end| end.at.saturating_add(SHOWN) > boot);
        joined.retain(|(_, at)| at.saturating_add(SHOWN) > boot);
    }

    /// The UIDs `joined` became circumvention tools at `boot` (`Shared::tools_joined`, audit-D m7): their places, and
    /// their segments held, stay in full for [`SHOWN`] from then, as if each had ended then; and their places are marked
    /// a tool's, for the guard, as `keeps` reads them.
    pub(super) fn tools_joined(&mut self, joined: &[u32], boot: Duration, keeps: &Keeps) {
        for &uid in joined {
            match self.joined.iter_mut().find(|(u, _)| *u == uid) {
                Some(at) => at.1 = boot,
                None => self.joined.push((uid, boot)),
            }
            if let Some(app) = self.apps.get_mut(&Some(uid)) {
                for place in &mut app.places {
                    place.tool |= tool_own(&place.flow, keeps);
                    place.kept = standing::Place::default();
                }
                app.alone.clear();
            }
            if let Some(off) = self.off.as_mut() {
                off.kept.retain(|k| k.uid != uid);
            }
        }
    }

    /// Sets every place of the apps `of` names that holds where an app asked its proxy to go back to its first hop,
    /// `to_first_hop` (`Shared::first_hop`), as "Log where these apps connect" turned off asks (R6): a place that
    /// comes to be one already there is merged into it, and a plain request's keeps its own address and names. The
    /// first hops then stay for their window.
    pub(super) fn first_hops(
        &mut self,
        keeps: &super::proxied::Keeps,
        to_first_hop: &dyn Fn(&Flow) -> Flow,
    ) {
        for (&uid, app) in &mut self.apps {
            let mut at = 0;
            while at < app.places.len() {
                let flow = &app.places[at].flow;
                if holds_destination(flow) && !keeps.proxy(uid, flow.proxy.as_deref()) {
                    let first_hop = to_first_hop(&app.places[at].flow);
                    if rename(&mut app.places, at, &first_hop) {
                        self.places -= 1;
                        continue;
                    }
                }
                at += 1;
            }
        }
    }

    /// Leaves out the destinations of the apps that `hidden` names, keeping their bytes, marked as through
    /// the tool from the last second with bytes to a destination reached through it; and forgets the
    /// organisations looked up, which name destinations too (review b2 of W5's second part, N8).
    pub(super) fn hide(&mut self, hidden: impl Fn(Option<u32>) -> bool) {
        if let Some(off) = self.off.as_mut() {
            off.kept.retain(|k| k.to.is_none() || !hidden(Some(k.uid)));
        }
        for (uid, app) in &mut self.apps {
            if !app.places.is_empty() && hidden(*uid) {
                let routed = app.places.iter().filter_map(|p| p.routed).max();
                let tunnelled = app
                    .places
                    .iter()
                    .filter_map(|p| match p.flow.via {
                        crate::engine::Via::Tunnel(t) => Some((p.last, t)),
                        _ => None,
                    })
                    .max();
                self.places -= app.places.len();
                app.places.clear();
                if let Some(last) = routed {
                    app.through_tool = Some(app.through_tool.map_or(last, |s| s.max(last)));
                }
                if let Some(seen) = tunnelled {
                    app.through_tunnel = app.through_tunnel.max(Some(seen));
                }
            }
        }
        self.organisations.clear();
    }

    /// Counts one placed second of the app `uid`, `bytes` its counts (as the app sent and received
    /// them, then the tunnel's), for the live view: `mark` its beginning, and `born` the second its flow opened in.
    pub(super) fn count_mark(
        &mut self,
        uid: Option<u32>,
        (mark, born): (Mark, Option<u64>),
        bytes: [u64; 4],
        placed: Placed,
        seen: Seen<'_>,
    ) {
        let second = mark.second();
        let (up, down) = (bytes[0], bytes[1]);
        if matches!(seen, Seen::Lookups) || !self.counted(second) {
            return;
        }
        // Never the user's circumvention tool's, whose connections carry other apps' traffic: they say nothing of the tool. Nor an
        // SDK Runtime's, whose app can be on the screen while Android records no use under its number.
        let happened = born
            .filter(|_| uid.is_some_and(|uid| app_of(uid) == uid) && !self.keeps.tool(uid))
            .map(|born| happened(&mark, born, bytes, placed));
        if up == 0 && down == 0 {
            // A direct TCP connection's packets, whose bytes the relay read a second later.
            if let Some(app) = self.apps.get_mut(&uid) {
                app.sends(uid, (&mark, up), placed);
            }
            // Packets alone may acknowledge what the server sent the second before (`standing`).
            let flow = seen.flow().or(seen.alone().map(|(flow, _)| flow));
            if let (Some(flow), Some(happened)) = (flow, happened) {
                self.follow(uid, flow, second, happened);
            }
            return;
        }
        if let Some(off) = self.off.as_mut().filter(|off| off.holds(second)) {
            off.count(uid, second, placed, [up, down]);
        }
        if !self.apps.contains_key(&uid) && self.apps.len() >= APPS {
            self.forget_oldest_app();
        }
        let in_session = self
            .session
            .is_some_and(|since| second.saturating_mul(1000) >= since);
        let minute = second / 60;
        let app = self.apps.entry(uid).or_default();
        app.add(minute, placed, [up, down], in_session);
        app.sends(uid, (&mark, up), placed);
        app.last = app.last.max(second);
        if let (Some((flow, tunnel)), Some(happened)) = (seen.alone(), happened)
            && flow.protocol == TCP
            && app.noting()
        {
            app.note_alone((line(flow), tunnel), second, happened);
        }
        let (flow, routed, tied) = match seen {
            Seen::Flow(flow) => (flow, false, false),
            Seen::Tied(flow) => (flow, false, true),
            Seen::Routed(flow) => (flow, true, false),
            Seen::Hidden(_) => {
                app.through_tool = Some(app.through_tool.map_or(second, |s| s.max(second)));
                return;
            }
            Seen::HiddenDirect(Some(t), _) => {
                app.through_tunnel = app.through_tunnel.max(Some((second, t)));
                return;
            }
            // Bytes with no place: a tool's that "Now" says are not all shown (R10), read for tools only.
            Seen::HiddenDirect(None, _) => {
                app.left_out = app.left_out.max(Some(second));
                return;
            }
            Seen::Lookups => return,
        };
        let known = app
            .places
            .iter()
            .position(|place| same_place(&place.flow, flow));
        let Some(at) = known.or_else(|| self.new_place(uid, flow, second, tied)) else {
            return;
        };
        let Some(app) = self.apps.get_mut(&uid) else {
            return;
        };
        // A proxy's destination left out stands for more than one place.
        let happened = happened.filter(|_| {
            flow.protocol == TCP && !flow.destination.ip().is_unspecified() && app.noting()
        });
        // One followed alone until now, its destination left out, is followed here from now on.
        app.alone.retain(|alone| alone.line != line(flow));
        let Some(place) = app.places.get_mut(at) else {
            return;
        };
        // Any flow through the tool marks it, not only the first (review b3 of W5's second part, R6).
        if routed {
            place.routed = Some(place.routed.map_or(second, |s| s.max(second)));
        }
        place.latest(flow);
        let reach = Reach {
            ways: [up, down],
            away: away(placed, up),
        };
        add_minute(&mut place.minutes, minute, |held: &mut Minute| {
            held.add(&reach);
        });
        if in_session {
            place.session.add(&reach);
        }
        place.last = place.last.max(second);
        if let Some(happened) = happened {
            place.kept.note(second, line(flow), happened);
        }
    }

    /// Makes a place for the destination of `flow`, of the app `uid`, first seen in the second `second`; another gives way past the
    /// app's bound, or past that of all. Where it is among the app's.
    fn new_place(
        &mut self,
        uid: Option<u32>,
        flow: &Flow,
        second: u64,
        tied: bool,
    ) -> Option<usize> {
        // A tied place is a chained app's destination, no tool's own to guard (review-D-engine major 2).
        let tool = !tied && tool_own(flow, &self.keeps);
        let app = self.apps.get_mut(&uid)?;
        if app.places.len() >= PLACES_PER_APP {
            if let Some(oldest) = oldest_place(&app.places) {
                let gone = app.places.swap_remove(oldest);
                self.places -= 1;
                self.let_go(uid, vec![gone.into()]);
            }
        } else if self.places >= PLACES {
            self.forget_oldest_place();
        }
        let app = self.apps.get_mut(&uid)?;
        app.places.push(Place {
            flow: flow.clone(),
            minutes: VecDeque::new(),
            session: Reach::default(),
            last: second,
            routed: None,
            tool,
            kept: standing::Place::default(),
        });
        self.places += 1;
        Some(app.places.len() - 1)
    }

    /// [`Counts::count_mark`] for a second alone, with nothing for the rule of connections kept open.
    #[cfg(test)]
    pub(super) fn count(
        &mut self,
        uid: Option<u32>,
        second: u64,
        bytes: [u64; 4],
        placed: Placed,
        seen: Seen<'_>,
    ) {
        self.count_mark(uid, (Mark::new(second, bytes), None), bytes, placed, seen);
    }

    /// The first side of the flow `flow` of the app `uid` closed in the second `second` (`standing`).
    pub(super) fn closes(&mut self, uid: Option<u32>, flow: &Flow, second: u64) {
        if self.counted(second) {
            self.follow(uid, flow, second, Happened::Closed);
        }
    }

    /// Notes what happened on a TCP flow to a destination whose connections are followed already (`standing`).
    fn follow(&mut self, uid: Option<u32>, flow: &Flow, second: u64, happened: Happened) {
        if flow.protocol != TCP {
            return;
        }
        let Some(app) = self.apps.get_mut(&uid).filter(|app| app.noted < NOTED) else {
            return;
        };
        // One connection is followed in one place: alone, or with its destination.
        let line = line(flow);
        let alone = app.alone.iter_mut().find(|alone| alone.line == line);
        let kept = alone.map(|alone| &mut alone.kept).or_else(|| {
            let mut places = app.places.iter_mut();
            let place = places.find(|place| same_place(&place.flow, flow));
            place.map(|place| &mut place.kept)
        });
        if let Some(kept) = kept.filter(|kept| kept.follows()) {
            kept.note(second, line, happened);
            app.noting();
        }
    }

    /// How many destinations have a list of signs of life.
    #[cfg(test)]
    pub(super) fn lists(&self) -> usize {
        let places = self.apps.values().flat_map(|app| &app.places);
        places.filter(|place| place.kept.follows()).count()
    }

    /// How much waits to be told to the lists of all apps.
    #[cfg(test)]
    pub(super) fn waits(&mut self) -> usize {
        let kept = self.apps.values_mut().flat_map(App::kept);
        kept.map(|kept| kept.waits()).sum()
    }

    /// The connections of the app `uid` that are followed alone, by their number.
    #[cfg(test)]
    pub(super) fn alone(&self, uid: u32) -> Vec<u32> {
        let app = self.apps.get(&Some(uid));
        app.map_or_else(Vec::new, |app| app.alone.iter().map(|a| a.line).collect())
    }

    /// The bytes that the lists of each app take.
    #[cfg(test)]
    pub(super) fn weights(&self) -> HashMap<Option<u32>, usize> {
        let of = |(&uid, app): (&Option<u32>, &App)| (uid, app.weight());
        self.apps.iter().map(of).collect()
    }

    /// The signs of life that the lists of the app `uid` hold.
    #[cfg(test)]
    pub(super) fn signs(&self, uid: u32) -> usize {
        let app = self.apps.get(&Some(uid)).into_iter();
        app.flat_map(|app| &app.places)
            .map(|p| p.kept.signs())
            .sum()
    }

    /// The first destination that has a list.
    #[cfg(test)]
    pub(super) fn first_kept(&self) -> Option<&standing::Place> {
        let mut places = self.apps.values().flat_map(|app| &app.places);
        places
            .find(|place| place.kept.follows())
            .map(|place| &place.kept)
    }

    /// What the rule states of every app now: the app, its destination, and the statement (`standing`).
    #[cfg(any(test, feature = "lab-trace"))]
    pub(super) fn kept_open(&mut self) -> Vec<(u32, Flow, standing::Said)> {
        let mut found = Vec::new();
        for (uid, app) in &mut self.apps {
            for place in &mut app.places {
                if let (Some(uid), Some(said)) = (uid, self.standing.read(&mut place.kept)) {
                    found.push((*uid, place.flow.clone(), said));
                }
            }
        }
        self.bound_lists();
        found
    }

    /// The same for the lab, at most every five minutes: `kept-read BOOT WALL`, the moment in seconds since the phone started
    /// and by the wall clock, then for each destination `kept BOOT UID PORT NAME` and the statement, its times as `BOOT`'s, as
    /// lab/own-connection/cases.py writes one.
    #[cfg(feature = "lab-trace")]
    pub(super) fn lab_kept(&mut self) -> Option<String> {
        use std::fmt::Write;
        let (boot, wall) = self.standing.lab()?;
        let mut lines = format!("kept-read {boot} {wall}\n");
        for (uid, flow, said) in self.kept_open() {
            let to = flow.destination;
            let name = flow.name.unwrap_or_else(|| to.ip().to_string());
            let _ = writeln!(lines, "kept {boot} {uid} {} {name} {said}", to.port());
        }
        Some(lines)
    }

    /// For the lab, beside the lines of `lab-kept`: `sends UID LAST` and the [`crate::snapshot::Sending`]'s numbers, LAST its last second by
    /// the wall clock, of each app whose latest time of sending came, went on for a minute more, or ended since its last line.
    #[cfg(feature = "lab-trace")]
    pub(super) fn lab_sends(&mut self) -> String {
        use std::fmt::Write;
        let mut lines = String::new();
        for (uid, app) in &mut self.apps {
            let said = app.sending.as_mut().and_then(|sending| sending.lab());
            if let (Some(uid), Some((last, said))) = (uid, said) {
                let _ = writeln!(
                    lines,
                    "sends {uid} {last} {} {} {} {} {} {}",
                    said.seconds,
                    said.packets,
                    said.bytes,
                    said.background,
                    said.notification,
                    said.times
                );
            }
        }
        lines
    }

    /// Tells every destination's list what was counted since the last time, and when its app was in use (`standing`).
    pub(super) fn stand(&mut self, now: Option<(u64, Duration)>) {
        let places = self
            .apps
            .iter_mut()
            .filter_map(|(uid, app)| uid.map(|uid| (uid, app)));
        self.standing.stand(
            now,
            places.flat_map(|(uid, app)| app.kept().map(move |kept| (uid, kept))),
        );
        for app in self.apps.values_mut() {
            app.noted = 0;
            app.alone.retain(|alone| !alone.kept.spent());
        }
        self.bound_lists();
    }

    /// Every second of an app before what `until` says of it was counted: the rule of apps that keep sending looks at them
    /// ([`super::sending`]).
    pub(super) fn sent_until(&mut self, until: impl Fn(u32) -> u64) {
        let session = self.session_second();
        for (uid, app) in &mut self.apps {
            if let (Some(uid), Some(sending)) = (uid, &mut app.sending) {
                sending.stand(until(*uid), session);
            }
        }
    }

    /// The first second of the window since the screen came on.
    fn session_second(&self) -> Option<u32> {
        let since = self.session?.div_ceil(1000);
        Some(u32::try_from(since).unwrap_or(u32::MAX))
    }

    /// The bytes that all lists take stay under [`standing::MOST_BYTES`], after each telling and each reading: the app whose lists take the most gives way, its longest
    /// first, never another app.
    fn bound_lists(&mut self) {
        loop {
            let (mut all, mut most) = (0, None);
            for (uid, app) in &self.apps {
                let weight = app.weight();
                all += weight;
                if weight > 0 {
                    most = most.max(Some((weight, *uid)));
                }
            }
            if all <= standing::MOST_BYTES {
                return;
            }
            let Some(app) = most.and_then(|(_, uid)| self.apps.get_mut(&uid)) else {
                return;
            };
            // One with nothing to give would be asked for ever, under the lock.
            let Some(kept) = app
                .kept()
                .max_by_key(|kept| kept.weight())
                .filter(|kept| kept.weight() > 0)
            else {
                return;
            };
            kept.lighten();
            app.alone.retain(|alone| alone.kept.follows());
            app.alone.shrink_to_fit();
        }
    }

    /// What is said of the connections that apps kept open, for "Now" at `now`, in milliseconds since 1970: of each place, by
    /// its app and its number, and of each app's connections with no place, the longest of each route, where the last exchange
    /// is in a window that shows places; and of those that ended before, while the screen was off, with what [`Off::kept`]
    /// has. Nothing of a tool's.
    fn say_kept(&mut self, now: u64) -> SaidKept {
        let first = (now / 60_000).saturating_sub(WINDOWS[1] - 1) * 60_000;
        let first = self.session.map_or(first, |since| since.min(first));
        let mut said = SaidKept::default();
        let mut ended = Vec::new();
        for (&uid, app) in &mut self.apps {
            let Some(of) = uid.filter(|_| !self.keeps.tool(uid)) else {
                continue;
            };
            for (at, place) in app.places.iter_mut().enumerate() {
                match self.standing.tells(of, &mut place.kept) {
                    Some(kept) if kept.until >= first => said.places.push(((uid, at), kept)),
                    Some(kept) => ended.extend(place.ended(of, kept)),
                    None => {}
                }
            }
            let mut longest: Vec<(Option<u32>, Kept)> = Vec::new();
            for alone in &mut app.alone {
                match self.standing.tells(of, &mut alone.kept) {
                    Some(kept) if kept.until >= first => {
                        match longest.iter_mut().find(|(t, _)| *t == alone.tunnel) {
                            Some((_, most))
                                if (kept.seconds, kept.until) > (most.seconds, most.until) =>
                            {
                                *most = kept;
                            }
                            Some(_) => {}
                            None => longest.push((alone.tunnel, kept)),
                        }
                    }
                    Some(kept) => ended.push(alone.ended(of, kept)),
                    None => {}
                }
            }
            // The tool's first, then the tunnels by their numbers.
            crate::sort_by(&mut longest, |a, b| a.0.cmp(&b.0));
            let by_route = longest.into_iter().map(|(t, kept)| (uid, route(t), kept));
            said.alone.extend(by_route);
        }
        crate::sort_by(&mut said.places, |a, b| a.0.cmp(&b.0));
        if let Some(off) = &self.off {
            let mut all = Off {
                from: off.from,
                until: off.until,
                apps: crate::map(),
                kept: off.kept.clone(),
            };
            for one in ended {
                all.keep(one);
            }
            said.off = all.kept;
        }
        // A list that is read takes the exchanges that are over by then.
        self.bound_lists();
        said
    }

    /// Places and connections of the app `uid` leave the view's memory: what is said of them stays with the window while the
    /// screen was off, if it ended in it.
    fn let_go(&mut self, uid: Option<u32>, gone: Vec<Gone>) {
        let Some(of) = uid.filter(|_| !self.keeps.tool(uid)) else {
            return;
        };
        let Some(off) = self.off.as_mut() else {
            return;
        };
        for one in gone {
            let ended = match one {
                Gone::Place(mut place) => {
                    let kept = self.standing.tells(of, &mut place.kept);
                    kept.and_then(|kept| place.ended(of, kept))
                }
                Gone::Alone(mut alone) => {
                    let kept = self.standing.tells(of, &mut alone.kept);
                    kept.map(|kept| alone.ended(of, kept))
                }
            };
            if let Some(one) = ended {
                off.keep(one);
            }
        }
    }

    /// Forgets the app whose last byte is the oldest, with its destinations.
    fn forget_oldest_app(&mut self) {
        let oldest = self
            .apps
            .iter()
            .min_by_key(|(_, app)| app.last)
            .map(|(uid, _)| *uid);
        if let Some(uid) = oldest
            && let Some(gone) = self.apps.remove(&uid)
        {
            self.places -= gone.places.len();
            self.let_go(uid, gone.gone());
        }
    }

    /// Forgets the destination, of any app, that gives way first ([`oldest_place`]).
    fn forget_oldest_place(&mut self) {
        let oldest = self
            .apps
            .iter()
            .filter_map(|(uid, app)| {
                oldest_place(&app.places).map(|at| {
                    let place = &app.places[at];
                    ((place.guarded(), place.last), *uid, at)
                })
            })
            .min();
        if let Some((_, uid, at)) = oldest
            && let Some(app) = self.apps.get_mut(&uid)
        {
            let gone = app.places.swap_remove(at);
            self.places -= 1;
            self.let_go(uid, vec![gone.into()]);
        }
    }

    /// Forgets what no window reaches any more at `now`, in milliseconds since 1970: minutes past the
    /// longest window, and apps and destinations with no bytes left in it nor since the screen came on.
    fn forget_old(&mut self, now: u64) {
        let first = (now / 60_000).saturating_sub(WINDOWS[1] - 1);
        let session = self.session.map(|since| since.div_ceil(1000));
        let session_second = self.session_second();
        let mut gone: Vec<(Option<u32>, Vec<Gone>)> = Vec::new();
        for (&uid, app) in &mut self.apps {
            app.minutes.retain(|(minute, _)| *minute >= first);
            let first_minute = u32::try_from(first).unwrap_or(u32::MAX);
            let says = |sending: &mut Box<Upload>| sending.forget(first_minute, session_second);
            if !app.sending.as_mut().is_some_and(says) {
                app.sending = None;
            }
            let mut left = Vec::new();
            let goes = |place: &mut Place| {
                place.minutes.retain(|(minute, _)| *minute >= first);
                place.minutes.is_empty() && place.session == Reach::default()
            };
            left.extend(app.places.extract_if(.., goes).map(Gone::from));
            self.places -= left.len();
            let goes = |alone: &mut Alone| {
                alone.last / 60 < first && session.is_none_or(|since| alone.last < since)
            };
            left.extend(app.alone.extract_if(.., goes).map(Gone::Alone));
            if app.minutes.is_empty() && app.session == ByState::default() {
                let all = std::mem::take(app);
                self.places -= all.places.len();
                left.extend(all.gone());
                app.last = NO_BYTES;
            }
            if !left.is_empty() {
                gone.push((uid, left));
            }
        }
        for (uid, left) in gone {
            self.let_go(uid, left);
        }
        self.apps.retain(|_, app| app.last != NO_BYTES);
    }
}

/// An app's last second once nothing of it is left ([`Counts::forget_old`]): no second has it.
const NO_BYTES: u64 = u64::MAX;

/// What is said of the connections that apps kept open ([`Counts::say_kept`]).
#[derive(Default)]
struct SaidKept {
    /// By app and the place's number in it, in that order.
    places: Vec<((Option<u32>, usize), Kept)>,
    /// By app, each app's by route.
    alone: Vec<(Option<u32>, Via, Kept)>,
    off: Vec<KeptOff>,
}

impl SaidKept {
    /// What is said of the place numbered `at` of the app `uid`.
    fn place(&self, uid: Option<u32>, at: usize) -> Option<Kept> {
        let found = self
            .places
            .binary_search_by(|(place, _)| place.cmp(&(uid, at)));
        found.ok().map(|i| self.places[i].1)
    }

    /// What is said of the connections of the app `uid` whose destinations are left out.
    fn alone(&self, uid: Option<u32>) -> Vec<(Via, Kept)> {
        let of = self.alone.iter().filter(|(app, ..)| *app == uid);
        of.map(|&(_, via, kept)| (via, kept)).collect()
    }
}

/// What leaves the view's memory ([`Counts::let_go`]).
enum Gone {
    Place(Box<Place>),
    Alone(Alone),
}

impl From<Place> for Gone {
    fn from(place: Place) -> Self {
        Self::Place(Box::new(place))
    }
}

/// The route of a connection whose destination stays out.
fn route(tunnel: Option<u32>) -> Via {
    tunnel.map_or(Via::Tool, Via::Tunnel)
}

/// What a destination is called once its place is gone: its name, or its address.
fn name_of(flow: &Flow) -> String {
    let address = || flow.destination.ip().to_string();
    flow.name.clone().unwrap_or_else(address)
}

impl Place {
    /// What is kept of it once it is gone. Nothing of a place through an app's own proxy, whose first hop and destination
    /// have windows and choices of their own (ADR 0052).
    fn ended(&self, uid: u32, kept: Kept) -> Option<KeptOff> {
        self.flow.proxy.is_none().then(|| KeptOff {
            uid,
            via: self.flow.via,
            to: Some(name_of(&self.flow)),
            kept,
        })
    }
}

impl Alone {
    fn ended(&self, uid: u32, kept: Kept) -> KeptOff {
        KeptOff {
            uid,
            via: route(self.tunnel),
            to: None,
            kept,
        }
    }
}

impl App {
    /// What the rule of connections kept open knows of each of its places and connections.
    fn kept(&mut self) -> impl Iterator<Item = &mut standing::Place> {
        let places = self.places.iter_mut().map(|place| &mut place.kept);
        places.chain(self.alone.iter_mut().map(|alone| &mut alone.kept))
    }

    /// How many bytes its lists take.
    fn weight(&self) -> usize {
        let places: usize = self.places.iter().map(|place| place.kept.weight()).sum();
        let alone = self.alone.iter().map(|alone| alone.kept.weight());
        places + alone.sum::<usize>() + self.alone.capacity() * size_of::<Alone>()
    }

    /// Everything of it that leaves with it.
    fn gone(self) -> Vec<Gone> {
        let alone = self.alone.into_iter().map(Gone::Alone);
        self.places
            .into_iter()
            .map(Gone::from)
            .chain(alone)
            .collect()
    }

    /// Notes what happened on the connection `line`, whose destination stays out ([`Alone`]).
    fn note_alone(&mut self, (line, tunnel): (u32, Option<u32>), second: u64, happened: Happened) {
        let known = |alone: &Alone| (alone.line, alone.tunnel) == (line, tunnel);
        let at = self.alone.iter().position(known).unwrap_or_else(|| {
            if self.alone.len() >= ALONE
                && let Some(least) = (0..self.alone.len())
                    .min_by_key(|&i| (self.alone[i].kept.signs(), self.alone[i].last))
            {
                self.alone.swap_remove(least);
            }
            self.alone.push(Alone {
                line,
                tunnel,
                last: second,
                kept: standing::Place::default(),
            });
            self.alone.len() - 1
        });
        let alone = &mut self.alone[at];
        alone.last = alone.last.max(second);
        alone.kept.note(second, line, happened);
    }

    /// Whether one more thing may be noted for its lists before they are told. Past the bound all of its lists go, so that what
    /// follows counts from after, and nothing more is noted until then; no other app's is touched.
    fn noting(&mut self) -> bool {
        self.noted = self.noted.saturating_add(1);
        if self.noted == NOTED {
            self.kept()
                .for_each(|kept| *kept = standing::Place::default());
            self.alone = Vec::new();
        }
        self.noted < NOTED
    }
}

/// Where the destination that gives way first is in `places`: of those that show no own proxy's first hop, nor a
/// circumvention tool's own ([`Place::guarded`]), the one with bytes the longest ago, and a first hop only when every
/// place is one (R8). So no flood of other destinations pushes an app's own proxy, or a tool's server, out of "Now"
/// before its window ends.
fn oldest_place(places: &[Place]) -> Option<usize> {
    places
        .iter()
        .enumerate()
        .min_by_key(|(_, place)| (place.guarded(), place.last))
        .map(|(at, _)| at)
}

/// Gives the place at `at` the identity of `to`, merged into the place that already has it, if one does: whether
/// it was merged, and so is gone.
fn rename(places: &mut Vec<Place>, at: usize, to: &Flow) -> bool {
    let Some(into) = (0..places.len()).find(|&i| i != at && same_place(&places[i].flow, to)) else {
        places[at].flow = to.clone();
        return false;
    };
    let from = places.swap_remove(at);
    // The last place moved into `at`.
    let into = if into == places.len() { at } else { into };
    merge(&mut places[into], from);
    true
}

/// Adds `from`'s bytes to `into`'s, in every window, and its latest seconds.
fn merge(into: &mut Place, from: Place) {
    for (minute, counts) in from.minutes {
        let mut reach = Reach::default();
        reach.add_minute(&counts);
        add_minute(&mut into.minutes, minute, |held: &mut Minute| {
            held.add(&reach);
        });
    }
    into.session.add(&from.session);
    into.last = into.last.max(from.last);
    into.routed = into.routed.max(from.routed);
    into.tool |= from.tool;
    into.kept.merge(from.kept);
}

/// A flow's number as the lists hold it: two of one destination's that are 2^32 flows apart never meet.
fn line(flow: &Flow) -> u32 {
    #[allow(clippy::cast_possible_truncation)]
    let number = flow.id as u32;
    number
}

/// A second placed, as the lists take it (`standing`): `mark` its beginning, `born` the second its flow opened in.
fn happened(mark: &Mark, born: u64, bytes: [u64; 4], placed: Placed) -> Happened {
    let Placed::Known(state) = placed else {
        return Happened::Unknown;
    };
    let side = |server| if server { Side::Server } else { Side::App };
    let (first, last) = FlowBytes::who(mark.spoke).unwrap_or((false, false));
    Happened::Second {
        born,
        second: standing::Second {
            at: 0,
            up: bytes[0],
            down: bytes[1],
            first: side(first),
            last: side(last),
            acked: bytes[2].saturating_sub(bytes[0]) >= ACKNOWLEDGES,
            noted: state == State::Notification,
        },
    }
}

/// The least a packet of the app's takes in the tunnel beyond the app's bytes: 20 of IP and 20 of TCP.
const ACKNOWLEDGES: u64 = 40;

impl Shared {
    /// What the live view "Now" draws at the wall clock's `now`: each app's bytes by state in each
    /// window, the seconds not placed yet in a column apart, and its destinations with theirs.
    pub(super) fn now_view(&self, now: u64) -> Snapshot {
        let boot = self.clock.since_boot();
        let tool = self.chain().map(|chain| chain.tool);
        let (mut view, head, mut found, keeps) = {
            let mut live = lock(&self.live);
            let mut activity = lock(&self.activity);
            activity.counts.forget_old(now);
            // A first hop whose window ended is not drawn (R2). The switch is read under `live`, as naming reads it,
            // and with it who is a tool (R10).
            let keeps = self.keeps_first_hops();
            self.sweep(&mut live, &mut activity, boot, &keeps);
            // The apps that are tools now, before any is told of.
            activity.counts.keeps = keeps.clone();
            let kept = activity.counts.say_kept(now);
            let counts = &activity.counts;
            let off = counts.off.as_ref().map(|off| (off.from, off.until));
            let mut view = View::new(now, counts.session, off, counts.cleared);
            for (&uid, app) in &counts.apps {
                view.settled(uid, app, &kept);
            }
            view.kept_off = kept.off;
            if let Some(off) = &counts.off {
                for (&uid, app) in &off.apps {
                    view.settled_off(uid, app);
                }
            }
            // The seconds not placed yet: in the live flows and the segments held.
            for live in live.values() {
                let mut marks = lock(&live.bytes.marks);
                live.bytes.spoken(&mut marks);
                let seen = Seen::live(&live.flow, live.hidden, live.direct, live.tied);
                view.waiting(live.flow.uid, &marks, (live.bytes.now(), seen), &keeps);
            }
            for piece in &activity.held {
                let seen = Seen::of(&piece.of);
                view.waiting(piece.uid, &piece.marks, (piece.last, seen), &keeps);
            }
            let head = (
                activity.known(),
                activity.told_until(),
                activity.screen(),
                activity.counts.session,
                {
                    let mut now: HashMap<_, _> = crate::map();
                    now.extend(view.apps.keys().map(|&uid| (uid, activity.now(uid))));
                    now
                },
            );
            // The organisations already known; the others to look up, out of the locks.
            let found = view.known(&activity.counts.organisations);
            (view, head, found, keeps)
        };
        self.prune_inferred(boot);
        self.look_up(&view, &mut found);
        view.tell_sending(now / 1000);
        let (known, told_until, screen, session, states) = head;
        let (off, kept_off) = (view.off, view.kept_off);
        let apps = view
            .apps
            .into_iter()
            .map(|(uid, app)| {
                let places = app
                    .places
                    .into_iter()
                    .map(|(flow, reach, kept)| {
                        let organisation = if flow.named_by == NamedBy::Organisation {
                            self.organisation_of(&flow)
                        } else {
                            found.get(&flow.destination.ip()).cloned().flatten()
                        };
                        PlaceNow {
                            // The engine alone decides it, with the switch it swept by, so that no screen
                            // repeats the rule (ADR 0052, decision 9).
                            shown_only: super::proxied::strips(&flow, &keeps),
                            flow,
                            organisation,
                            bytes: reach.map(|reach| reach.ways),
                            away: reach.map(|reach| reach.away),
                            kept,
                        }
                    })
                    .collect();
                AppNow {
                    uid,
                    now: states.get(&uid).copied().flatten(),
                    tool: uid.is_some() && uid == tool,
                    through_tool: app.through_tool,
                    through_tunnel: app.through_tunnel,
                    // A tool with bytes in a window that no place shows (R10, the proxy record's unit D).
                    servers_hidden: app.servers_hidden && keeps.tool(uid),
                    bytes: app.bytes,
                    places,
                    alone: app.alone,
                    sending: app.told,
                }
            })
            .collect();
        Snapshot {
            taken: now,
            known,
            told_until,
            screen,
            session,
            off,
            apps,
            kept_off,
        }
    }

    /// Looks up, with no lock held, the organisations of at most [`LOOKUPS_PER_VIEW`] of the view's
    /// destinations not `found` yet, keeps them for the next snapshots and adds them to `found`.
    fn look_up(
        &self,
        view: &View,
        found: &mut HashMap<std::net::IpAddr, Option<(Network, String)>>,
    ) {
        let wanted = wanted(view, found);
        if wanted.is_empty() {
            return;
        }
        let looked: Vec<_> = wanted
            .into_iter()
            .map(|address| (address, self.organisation(address)))
            .collect();
        {
            let mut activity = lock(&self.activity);
            let kept = &mut activity.counts.organisations;
            if kept.len() + looked.len() > ORGANISATIONS {
                kept.clear();
            }
            kept.extend(looked.iter().cloned());
        }
        found.extend(looked);
    }

    /// The network and organisation behind a destination: the flow's own where the organisation table
    /// named it, else the table's for its address, if the network part has the table.
    fn organisation_of(&self, flow: &Flow) -> Option<(Network, String)> {
        if flow.named_by == NamedBy::Organisation
            && let (Some(network), Some(name)) = (flow.network, &flow.name)
        {
            return Some((network, name.clone()));
        }
        self.organisation(flow.destination.ip())
    }
}

/// The view's destinations not `found` yet that a snapshot looks up: the smallest first, each once, at most
/// [`LOOKUPS_PER_VIEW`].
fn wanted(
    view: &View,
    found: &HashMap<std::net::IpAddr, Option<(Network, String)>>,
) -> Vec<std::net::IpAddr> {
    let mut wanted: Vec<_> = view
        .apps
        .values()
        .flat_map(|app| app.places.iter())
        .filter(|(flow, ..)| flow.named_by != NamedBy::Organisation)
        .map(|(flow, ..)| flow.destination.ip())
        .filter(|address| !found.contains_key(address))
        .collect();
    crate::sort(&mut wanted);
    wanted.dedup();
    wanted.truncate(LOOKUPS_PER_VIEW);
    wanted
}

/// The live view as it is built: each app's bytes by window and column, and its destinations'.
struct View {
    /// The first minute of each window of whole minutes.
    firsts: [u64; 2],
    session: Option<u64>,
    /// The window "while the screen was off": when the screen went off, and came on again if it did.
    off: Option<(u64, Option<u64>)>,
    /// The first second counted since the live memory was last cleared.
    cleared: u64,
    apps: BTreeMap<Option<u32>, AppView>,
    kept_off: Vec<KeptOff>,
}

/// The column of the seconds not told yet.
const NOT_YET: usize = 4;

/// The first column of the bytes in no state by why.
const REASONS: usize = 5;

#[derive(Default)]
struct AppView {
    /// By window (10 minutes, an hour, since the screen came on, while the screen was off), then by column
    /// ([`crate::snapshot`]: no state, in use, with its notification, in the background, not told yet,
    /// then the no state's bytes by why).
    bytes: [[Ways; COLUMNS]; VIEW_WINDOWS],
    through_tool: bool,
    /// The tunnel it went through with its destinations left out, in a window (W7).
    through_tunnel: Option<u32>,
    /// Whether some of its bytes in a window have no place, as a circumvention tool's left out (R10).
    servers_hidden: bool,
    places: Vec<(Flow, [Reach; 3], Option<Kept>)>,
    /// What it kept open with the destination left out.
    alone: Vec<(Via, Kept)>,
    /// What the rule of apps that keep sending knows of it, and then of its seconds not placed yet; and what it tells.
    sending: Option<Box<Upload>>,
    told: [[Option<Sending>; 2]; 3],
    /// How many of them show an own proxy's first hop, or a tool's own: they have a cap of their own (audit-A 9).
    first_hops: usize,
}

impl View {
    fn new(now: u64, session: Option<u64>, off: Option<(u64, Option<u64>)>, cleared: u64) -> Self {
        let minute = now / 60_000;
        Self {
            firsts: WINDOWS.map(|w| minute.saturating_sub(w - 1)),
            session,
            off,
            cleared,
            apps: BTreeMap::new(),
            kept_off: Vec::new(),
        }
    }

    /// Of the organisations looked up before, `kept`, those behind its destinations.
    fn known(
        &self,
        kept: &HashMap<std::net::IpAddr, Option<(Network, String)>>,
    ) -> HashMap<std::net::IpAddr, Option<(Network, String)>> {
        let mut found = crate::map();
        for (flow, ..) in self.apps.values().flat_map(|app| &app.places) {
            let address = flow.destination.ip();
            if flow.named_by != NamedBy::Organisation
                && let Some(known) = kept.get(&address)
            {
                found.insert(address, known.clone());
            }
        }
        found
    }

    /// The windows a second falls in: the 10 minutes, the hour, since the screen came on, while the screen
    /// was off.
    fn windows(&self, second: u64) -> [bool; VIEW_WINDOWS] {
        let minute = second / 60;
        let at = second.saturating_mul(1000);
        [
            minute >= self.firsts[0],
            minute >= self.firsts[1],
            self.session.is_some_and(|since| at >= since),
            self.off
                .is_some_and(|(from, until)| at >= from && until.is_none_or(|until| at < until)),
        ]
    }

    /// An app's counts placed, with what is said of the connections it kept open.
    fn settled(&mut self, uid: Option<u32>, app: &App, kept: &SaidKept) {
        let mut view = AppView {
            alone: kept.alone(uid),
            sending: app.sending.clone(),
            through_tool: app
                .through_tool
                .is_some_and(|second| self.windows(second).iter().any(|&w| w)),
            through_tunnel: app
                .through_tunnel
                .filter(|(second, _)| self.windows(*second).iter().any(|&w| w))
                .map(|(_, t)| t),
            servers_hidden: app
                .left_out
                .is_some_and(|second| self.windows(second).iter().any(|&w| w)),
            ..AppView::default()
        };
        for (minute, counts) in &app.minutes {
            let windows = self.windows(minute * 60);
            for (w, inside) in windows.into_iter().take(2).enumerate() {
                if inside {
                    add_columns(&mut view.bytes[w], &counts.states);
                    if let Some(reasons) = &counts.reasons {
                        add_reasons(&mut view.bytes[w], reasons);
                    }
                }
            }
        }
        add_columns(&mut view.bytes[2], &app.session);
        add_reasons(&mut view.bytes[2], &app.session_reasons);
        for (at, place) in app.places.iter().enumerate() {
            let mut reach = [Reach::default(); 3];
            for (minute, counts) in &place.minutes {
                let windows = self.windows(minute * 60);
                for (w, inside) in windows.into_iter().take(2).enumerate() {
                    if inside {
                        reach[w].add_minute(counts);
                    }
                }
            }
            reach[2].add(&place.session);
            if reach != [Reach::default(); 3] {
                view.first_hops += usize::from(place.guarded());
                view.places
                    .push((place.flow.clone(), reach, kept.place(uid, at)));
            }
        }
        if view.bytes != [[Ways::default(); COLUMNS]; VIEW_WINDOWS]
            || view.through_tool
            || view.through_tunnel.is_some()
            || view.servers_hidden
        {
            self.apps.insert(uid, view);
        }
    }

    /// Once every second not placed yet is in: what the rule of apps that keep sending tells of each app at the second `now`, whose
    /// own seconds and the one before may still be counted in.
    fn tell_sending(&mut self, now: u64) {
        let second = |at: u64| u32::try_from(at).unwrap_or(u32::MAX);
        let firsts = self.firsts.map(second);
        let session = self.session.map(|since| second(since.div_ceil(1000)));
        for app in self.apps.values_mut() {
            if let Some(mut sending) = app.sending.take() {
                sending.stand(now.saturating_sub(1), session);
                app.told = sending.tells(firsts, session);
            }
        }
    }

    /// An app's bytes in the window "while the screen was off".
    fn settled_off(&mut self, uid: Option<u32>, app: &OffApp) {
        let view = self.apps.entry(uid).or_default();
        add_columns(&mut view.bytes[OFF], &app.bytes);
        add_reasons(&mut view.bytes[OFF], &app.reasons);
    }

    /// The seconds not placed yet of one flow or segment, in its marks, `now` its counts after the
    /// last, `keeps` saying who is a tool, whose own places count with the first hops (R10).
    fn waiting(
        &mut self,
        uid: Option<u32>,
        marks: &VecDeque<Mark>,
        (now, seen): ([u64; 4], Seen<'_>),
        keeps: &Keeps,
    ) {
        if matches!(seen, Seen::Lookups) {
            return;
        }
        let mut place: Option<Option<usize>> = None;
        for (i, mark) in marks.iter().enumerate() {
            let next = marks.get(i + 1).map_or(now, |m| m.counts);
            let ways = [
                next[0].saturating_sub(mark.counts[0]),
                next[1].saturating_sub(mark.counts[1]),
            ];
            // A second before the last clear stays out of the view, though the log may still get it.
            if mark.second() < self.cleared {
                continue;
            }
            // Packets with no byte counted beside them make no row of an app that has none.
            let packets = mark.packets();
            let sent = uid.is_some() && (packets.0 > 0 || ways[0] > 0);
            if ways == Ways::default() && !(sent && self.apps.contains_key(&uid)) {
                continue;
            }
            let windows = self.windows(mark.second());
            let app = self.apps.entry(uid).or_default();
            if sent {
                let sending = app.sending.get_or_insert_default();
                let placed = Placed::Unknown(Unknown::NotTold);
                sending.note(mark.second(), packets, ways[0], placed);
            }
            if ways == Ways::default() {
                continue;
            }
            for (w, inside) in windows.into_iter().enumerate() {
                if inside {
                    add(&mut app.bytes[w][NOT_YET], ways);
                }
            }
            let flow = match seen {
                Seen::Hidden(_) => {
                    app.through_tool = true;
                    continue;
                }
                Seen::Flow(flow) | Seen::Tied(flow) | Seen::Routed(flow) => flow,
                Seen::HiddenDirect(Some(t), _) => {
                    app.through_tunnel = Some(t);
                    continue;
                }
                Seen::HiddenDirect(None, _) => {
                    app.servers_hidden = true;
                    continue;
                }
                Seen::Lookups => continue,
            };
            // The flow's destination, found once for all its marks (review b1, engine, nit 3). Own proxies' first
            // hops and tools' own, and other places, each have [`PLACES_PER_APP`]: a flood of either never pushes out
            // the other.
            let at = *place.get_or_insert_with(|| {
                app.places
                    .iter()
                    .position(|(f, ..)| same_place(f, flow))
                    .or_else(|| {
                        let first_hop = own_first_hop(flow)
                            || (!matches!(seen, Seen::Tied(_)) && tool_own(flow, keeps));
                        let held = if first_hop {
                            app.first_hops
                        } else {
                            app.places.len() - app.first_hops
                        };
                        (held < PLACES_PER_APP).then(|| {
                            app.first_hops += usize::from(first_hop);
                            app.places.push((flow.clone(), [Reach::default(); 3], None));
                            app.places.len() - 1
                        })
                    })
            });
            let Some(at) = at else {
                continue;
            };
            for (w, inside) in windows.into_iter().take(3).enumerate() {
                if inside {
                    add(&mut app.places[at].1[w].ways, ways);
                }
            }
        }
    }
}

fn add(to: &mut Ways, more: Ways) {
    to[0] += more[0];
    to[1] += more[1];
}

fn add_columns(to: &mut [Ways; COLUMNS], more: &ByState) {
    for (column, ways) in more.iter().enumerate() {
        add(&mut to[column], *ways);
    }
}

fn add_reasons(to: &mut [Ways; COLUMNS], more: &ByReason) {
    for (why, ways) in more.iter().enumerate() {
        add(&mut to[REASONS + why], *ways);
    }
}

#[cfg(test)]
mod tests {
    use super::super::activity::tests::{
        BACKGROUND, IN_USE, NOT_TOLD, NOTIFICATION, T, Telling, UID, flow, open, taken, telling_at,
        told, up_at,
    };
    use super::super::clock::Clock;
    use super::super::tests::shared_with;
    use super::*;
    use crate::states::{Interval, Known, State, Told};
    use std::net::SocketAddr;
    use std::sync::Arc;

    const MINUTE: u64 = 60_000;

    /// The bytes of `uid` in `snapshot`, by window and column.
    fn bytes_of(snapshot: &Snapshot, uid: Option<u32>) -> [[Ways; COLUMNS]; VIEW_WINDOWS] {
        snapshot
            .apps
            .iter()
            .find(|app| app.uid == uid)
            .map_or([[[0; 2]; COLUMNS]; VIEW_WINDOWS], |app| app.bytes)
    }

    fn app_of(snapshot: &Snapshot, uid: Option<u32>) -> Option<&AppNow> {
        snapshot.apps.iter().find(|app| app.uid == uid)
    }

    /// An app's bytes, placed by state, count in each window that reaches the minute they were counted
    /// in: the 10 minutes reach back at least 9 and at most 10 whole minutes, the hour 59 and 60; the
    /// seconds not told yet count apart; and "since the screen came on" from the second it came on.
    #[test]
    fn an_apps_bytes_count_by_state_in_each_window() {
        // T is 22:10; the screen came on at 22:12:30.
        let (shared, clock, _) = telling_at(T);
        let bytes = open(&shared, 1);
        up_at(&shared, &clock, &bytes, 0, 100);
        up_at(&shared, &clock, &bytes, 2 * MINUTE + 29_000, 20);
        up_at(&shared, &clock, &bytes, 2 * MINUTE + 31_000, 30);
        up_at(&shared, &clock, &bytes, 4 * MINUTE, 7);
        let mut reading = told(
            T,
            T + 3 * MINUTE,
            &[(T + 2 * MINUTE + 30_000, T + 3 * MINUTE, State::InUse)],
        );
        reading.screen = crate::states::Screen::On(Some(T + 2 * MINUTE + 30_000));
        shared.tell(&reading);
        bytes.down(&shared, 0, 0);
        // A later reading with the same moment the screen came on keeps the window as it is.
        let mut same = told(T + 3 * MINUTE, T + 3 * MINUTE + 1_000, &[]);
        same.screen = crate::states::Screen::On(Some(T + 2 * MINUTE + 30_000));
        shared.tell(&same);
        // At 22:14: every second in both windows; the one not told yet apart.
        let snapshot = shared.now_view(T + 4 * MINUTE + 1);
        let all = bytes_of(&snapshot, Some(UID));
        for window in [0, 1] {
            assert_eq!(all[window][3], [120, 0], "background, window {window}");
            assert_eq!(all[window][1], [30, 0], "in use, window {window}");
            assert_eq!(all[window][4], [7, 0], "not told yet, window {window}");
        }
        assert_eq!(all[2][1], [30, 0], "since the screen came on: in use");
        assert_eq!(
            all[2][3],
            [0, 0],
            "since the screen came on: the background was before"
        );
        assert_eq!(all[2][4], [7, 0]);
        // At 22:19:59, the minute of 22:10 is still in the 10 minutes; at 22:20, it is not.
        let at = |now| bytes_of(&shared.now_view(now), Some(UID));
        assert_eq!(at(T + 9 * MINUTE + 59_999)[0][3], [120, 0]);
        assert_eq!(at(T + 10 * MINUTE)[0][3], [20, 0]);
        assert_eq!(at(T + 10 * MINUTE)[1][3], [120, 0]);
        // At 23:10 the minute of 22:10 has left the hour too; the screen's window keeps what it had.
        let late = at(T + 60 * MINUTE);
        assert_eq!(
            (late[1][3], late[1][1], late[2][1]),
            ([20, 0], [30, 0], [30, 0])
        );
        // The screen comes on again: its window begins anew.
        let mut again = told(T + 3 * MINUTE, T + 61 * MINUTE, &[]);
        again.screen = crate::states::Screen::On(Some(T + 61 * MINUTE));
        shared.tell(&again);
        let snapshot = shared.now_view(T + 61 * MINUTE);
        assert_eq!(bytes_of(&snapshot, Some(UID))[2], [[0; 2]; COLUMNS]);
        assert_eq!(
            bytes_of(&snapshot, Some(UID))[1][3],
            [27, 0],
            "the 7 told since"
        );
        assert_eq!(snapshot.session, Some(T + 61 * MINUTE));
    }

    /// Once no window reaches what an app kept sending, nothing of the rule's is held of it, though the app is still in "Now".
    #[test]
    fn what_is_known_of_an_apps_sending_leaves_with_its_hour() {
        let (shared, clock, _) = telling_at(T);
        let bytes = open(&shared, 1);
        let holds = || {
            let activity = lock(&shared.activity);
            let app = activity.counts.apps.get(&Some(UID));
            app.map(|app| app.sending.is_some())
        };
        up_at(&shared, &clock, &bytes, 0, 100);
        clock.set(T + 10_000);
        shared.tell(&told(T, T + 10_000, &[]));
        assert_eq!(holds(), Some(true), "its seconds may still make a window");
        up_at(&shared, &clock, &bytes, 30 * MINUTE, 100);
        clock.set(T + 32 * MINUTE);
        shared.tell(&told(T + 10_000, T + 32 * MINUTE, &[]));
        let view = shared.now_view(T + 32 * MINUTE);
        assert_eq!(
            app_of(&view, Some(UID)).map(|app| app.sending[1]),
            Some([None; 2])
        );
        assert_eq!(holds(), Some(false));
    }

    /// A flow of [`UID`] to `name`.
    fn to(id: u64, name: &str) -> Flow {
        Flow {
            name: Some(name.into()),
            ..flow(id, Some(UID))
        }
    }

    /// Of [`UID`]'s destination `name` in `snapshot`, by window: its bytes, and those sent while the app was not used.
    fn reached(snapshot: &Snapshot, name: &str) -> Option<([Ways; 3], [Away; 3])> {
        let mut places = app_of(snapshot, Some(UID))?.places.iter();
        let place = places.find(|p| p.flow.name.as_deref() == Some(name))?;
        Some((place.bytes, place.away))
    }

    /// What was sent to each destination in the background, and while the app's notification could show, stands beside its
    /// bytes in each window (ADR 0061, decision 1); what was sent in use, in no state or not told yet is in its bytes alone;
    /// and the destinations' add up to the app's own columns.
    #[test]
    fn a_destination_tells_what_was_sent_to_it_while_the_app_was_not_used() {
        let (shared, clock, _) = telling_at(T);
        let a = recorded(&shared, to(1, "a.example"));
        let b = recorded(&shared, to(2, "b.example"));
        up_at(&shared, &clock, &a, 0, 100);
        up_at(&shared, &clock, &b, 100, 7);
        up_at(&shared, &clock, &a, 10_000, 20);
        up_at(&shared, &clock, &a, 20_000, 3);
        up_at(&shared, &clock, &a, 3 * MINUTE, 1_000);
        a.down(&shared, 50, 90);
        up_at(&shared, &clock, &b, 3 * MINUTE + 5_000, 60);
        up_at(&shared, &clock, &a, 4 * MINUTE, 4);
        let mut reading = told(
            T,
            T + 4 * MINUTE,
            &[
                (T + 10_000, T + 11_000, State::Notification),
                (T + 20_000, T + 21_000, State::InUse),
                (T + 3 * MINUTE + 5_000, T + 4 * MINUTE, State::Notification),
            ],
        );
        reading.screen = crate::states::Screen::On(Some(T + 2 * MINUTE));
        shared.tell(&reading);
        let snapshot = shared.now_view(T + 4 * MINUTE + 1);
        let both = ([1_127, 50], [1_100, 20]);
        assert_eq!(
            reached(&snapshot, "a.example"),
            Some(([both.0, both.0, [1_004, 50]], [both.1, both.1, [1_000, 0]]))
        );
        assert_eq!(
            reached(&snapshot, "b.example"),
            Some(([[67, 0], [67, 0], [60, 0]], [[7, 60], [7, 60], [0, 60]]))
        );
        let app = bytes_of(&snapshot, Some(UID));
        for window in [0, 1, 2] {
            let away = ["a.example", "b.example"]
                .map(|name| reached(&snapshot, name).map_or([0, 0], |(_, away)| away[window]));
            let sum = [away[0][0] + away[1][0], away[0][1] + away[1][1]];
            assert_eq!(sum, [app[window][3][0], app[window][2][0]], "{window}");
        }
        // The four of the last second, read with no usage access, are in no state: in the bytes alone.
        shared.tell(&Told {
            known: Known::NoAccess,
            screen: crate::states::Screen::On(Some(T + 2 * MINUTE)),
            ..told(T + 4 * MINUTE, T + 5 * MINUTE, &[])
        });
        let at = |now| reached(&shared.now_view(now), "a.example").map(|(_, away)| away);
        assert_eq!(
            at(T + 9 * MINUTE + 59_999),
            Some([both.1, both.1, [1_000, 0]]),
            "22:10 is in the ten minutes still"
        );
        assert_eq!(
            at(T + 10 * MINUTE),
            Some([[1_000, 0], both.1, [1_000, 0]]),
            "and has left them"
        );
        assert_eq!(
            at(T + 60 * MINUTE),
            Some([[0, 0], [1_000, 0], [1_000, 0]]),
            "and the hour; the screen's window keeps what it had"
        );
        // The screen comes on anew, and what came before is not in its window.
        let mut again = told(T + 5 * MINUTE, T + 61 * MINUTE, &[]);
        again.screen = crate::states::Screen::On(Some(T + 61 * MINUTE));
        shared.tell(&again);
        assert_eq!(
            at(T + 61 * MINUTE),
            Some([[0, 0], [1_000, 0], [0, 0]]),
            "since the screen came on"
        );
    }

    /// A clear, and a clock set back, forget what was sent while the app was not used with the bytes it is of.
    #[test]
    fn what_was_sent_away_leaves_with_its_bytes() {
        let mut counts = Counts::default();
        counts.screen_on(T);
        let a = to(1, "a.example");
        counts.count(
            Some(UID),
            T / 1000,
            [10, 0, 0, 0],
            BACKGROUND,
            Seen::Flow(&a),
        );
        let later = T / 1000 + 120;
        counts.count(Some(UID), later, [5, 0, 0, 0], NOTIFICATION, Seen::Flow(&a));
        let held = |counts: &Counts| {
            let place = counts.apps.get(&Some(UID)).map(|app| &app.places[0]);
            place.map(|p| {
                let minutes: Vec<_> = p.minutes.iter().map(|(_, m)| (m.ways, m.away)).collect();
                (minutes, p.session.ways, p.session.away)
            })
        };
        assert_eq!(
            held(&counts),
            Some((vec![([10, 0], [10, 0]), ([5, 0], [0, 5])], [15, 0], [10, 5]))
        );
        // Set back into the minute after the first: the second's leaves, and the window of a screen that came on earlier stays.
        counts.set_back(T + MINUTE);
        assert_eq!(
            held(&counts),
            Some((vec![([10, 0], [10, 0])], [15, 0], [10, 5]))
        );
        // To before the screen came on: the window since then goes too, all of it.
        counts.set_back(T - 1);
        assert_eq!(held(&counts), Some((Vec::new(), [0, 0], [0, 0])));
        counts.count(
            Some(UID),
            T / 1000 - 30,
            [1, 0, 0, 0],
            IN_USE,
            Seen::Flow(&a),
        );
        assert_eq!(
            held(&counts),
            Some((vec![([1, 0], [0, 0])], [0, 0], [0, 0]))
        );
        counts.clear(T);
        assert_eq!(held(&counts), None);
    }

    /// What a minute holds of the bytes sent while the app was not used stays at its end, 32 bits, and never comes round to a small
    /// number; the window since the screen came on holds the whole. So too where two destinations are made one.
    #[test]
    fn what_was_sent_away_in_a_minute_is_held_at_its_end() {
        const MOST: u64 = 0xffff_ffff;
        let mut counts = Counts::default();
        counts.screen_on(T);
        let (a, b) = (to(1, "a.example"), to(2, "b.example"));
        let second = T / 1000;
        let mut count = |flow: &Flow, second, up, placed| {
            counts.count(Some(UID), second, [up, 0, 0, 0], placed, Seen::Flow(flow));
        };
        count(&a, second, MOST - 1, BACKGROUND);
        count(&a, second + 1, 1, BACKGROUND);
        count(&a, second + 2, 9, NOTIFICATION);
        count(&a, second + 60, MOST + 8, NOTIFICATION);
        count(&b, second, 3, BACKGROUND);
        count(&b, second + 3, MOST, NOTIFICATION);
        count(&b, second + 60, 5, BACKGROUND);
        let held = |counts: &Counts, at: usize| {
            let place = &counts.apps[&Some(UID)].places[at];
            let minutes: Vec<_> = place.minutes.iter().map(|(_, m)| m.away).collect();
            (minutes, place.session.away)
        };
        let end = u32::MAX;
        assert_eq!(
            held(&counts, 0),
            (vec![[end, 9], [0, end]], [MOST, MOST + 17]),
            "at the end exactly, and past it"
        );
        counts.rename_place(Some(UID), &b, &a);
        assert_eq!(counts.apps[&Some(UID)].places.len(), 1);
        let (minutes, session) = held(&counts, 0);
        assert_eq!(minutes, [[end, end], [5, end]], "made one");
        assert_eq!(session, [MOST + 8, 2 * MOST + 17]);
        let place = &counts.apps[&Some(UID)].places[0];
        assert_eq!(
            place.session.ways,
            [3 * MOST + 25, 0],
            "the bytes themselves are never cut"
        );
        for (_, minute) in &place.minutes {
            let away: u64 = minute.away.iter().map(|&n| u64::from(n)).sum();
            assert!(away <= minute.ways[0], "never more than were sent");
        }
    }

    /// What was sent while apps were not used takes 1.1 MB at the most for every destination together (ADR 0061, decision 1):
    /// eight bytes more a minute, in lists with room for 64, and sixteen in the window since the screen came on.
    #[test]
    fn what_was_sent_away_takes_a_megabyte_at_the_most() {
        let mut counts = Counts::default();
        for minute in 0..200u64 {
            for i in 0..PLACES_PER_APP as u64 {
                let flow = to(i, &format!("{i}.example"));
                let second = minute * 60 + i % 60;
                counts.count(
                    Some(UID),
                    second,
                    [1, 0, 0, 0],
                    BACKGROUND,
                    Seen::Flow(&flow),
                );
            }
        }
        let places = &counts.apps[&Some(UID)].places;
        assert_eq!(places.len(), PLACES_PER_APP);
        let room = places.iter().map(|p| p.minutes.capacity()).max();
        assert_eq!(room, Some(64), "an hour, in a list that doubles");
        assert!(places.iter().all(|p| p.minutes.len() == 60));
        let minute = size_of::<(u64, Minute)>() - size_of::<(u64, Ways)>();
        let session = size_of::<Reach>() - size_of::<Ways>();
        assert_eq!((minute, session), (8, 16));
        assert_eq!(PLACES * (64 * minute + session), 1_081_344);
    }

    /// An app with no bytes left in any window is forgotten; its state now is read from the last second
    /// told.
    #[test]
    fn an_app_with_no_bytes_left_in_any_window_is_forgotten() {
        let (shared, clock, _) = telling_at(T);
        let bytes = open(&shared, 1);
        up_at(&shared, &clock, &bytes, 0, 10);
        let mut reading = told(T, T + 2_000, &[(T + 1_000, T + 2_000, State::Notification)]);
        reading.screen = crate::states::Screen::Off;
        shared.tell(&reading);
        let snapshot = shared.now_view(T + 2_000);
        let app = app_of(&snapshot, Some(UID));
        assert_eq!(app.map(|a| a.now), Some(Some(NOTIFICATION)));
        assert_eq!(snapshot.known, Some(Known::States));
        assert_eq!(snapshot.told_until, T + 2_000);
        assert!(app_of(&shared.now_view(T + 59 * MINUTE), Some(UID)).is_some());
        assert!(app_of(&shared.now_view(T + 60 * MINUTE), Some(UID)).is_none());
        assert!(lock(&shared.activity).counts.apps.is_empty());
        // With the screen on since before, its window keeps the app.
        let (shared, clock, _) = telling_at(T);
        let bytes = open(&shared, 1);
        up_at(&shared, &clock, &bytes, 0, 10);
        shared.tell(&told(T, T + 2_000, &[]));
        assert!(app_of(&shared.now_view(T + 600 * MINUTE), Some(UID)).is_some());
    }

    /// Each destination an app reached, as W3 named it, with its bytes in each window; flows to one name
    /// at several addresses are one destination, unnamed flows one per address; a chained app's flow
    /// whose destination stays out of the log adds to its app's bytes only, marked as through the tool.
    #[test]
    fn destinations_are_named_as_w3_names_them_and_a_chained_apps_are_not_kept() {
        let (shared, clock, _) = telling_at(T);
        let second = |id, destination: [u8; 4], name: Option<&str>| {
            let Some(bytes) = shared.record(Flow {
                destination: SocketAddr::from((destination, 443)),
                name: name.map(str::to_owned),
                named_by: if name.is_some() {
                    NamedBy::Dns
                } else {
                    NamedBy::Unknown
                },
                ..flow(id, Some(UID))
            }) else {
                unreachable!("an open flow is live")
            };
            bytes
        };
        let a = second(1, [198, 51, 100, 9], Some("www.example.com"));
        let b = second(2, [198, 51, 100, 10], Some("www.example.com"));
        let c = second(3, [192, 0, 2, 1], None);
        let d = second(4, [192, 0, 2, 2], None);
        for (bytes, n) in [(&a, 10), (&b, 20), (&c, 30), (&d, 40)] {
            up_at(&shared, &clock, bytes, 500, n);
        }
        clock.set(T + 1_000);
        a.down(&shared, 5, 0);
        // A chained app, its destinations left out of the log ("Log where these apps connect" off).
        let chained = 10_300;
        *lock(&shared.chain) = Some(Arc::new(crate::engine::Chain {
            proxy: SocketAddr::from(([127, 0, 0, 1], 10_808)),
            credentials: None,
            tool: 10_200,
            apps: Some(std::collections::HashSet::from([chained])),
            udp: true,
            log_destinations: false,
        }));
        let Some(hidden) = shared.record(flow(5, Some(chained))) else {
            unreachable!("an open flow is live")
        };
        up_at(&shared, &clock, &hidden, 1_200, 50);
        let Some(tool) = shared.record(flow(6, Some(10_200))) else {
            unreachable!("an open flow is live")
        };
        up_at(&shared, &clock, &tool, 1_300, 60);
        // Before any reading, the destinations show with their bytes not told yet.
        let early = shared.now_view(T + 1_500);
        let mine = app_of(&early, Some(UID)).map(|a| a.places.len());
        assert_eq!(mine, Some(3));
        let mut reading = told(T, T + 3_000, &[]);
        reading.intervals.push(Interval {
            uid: chained,
            from: T,
            until: T + 3_000,
            state: State::InUse,
        });
        shared.tell(&reading);
        let snapshot = shared.now_view(T + 3_000);
        let Some(app) = app_of(&snapshot, Some(UID)) else {
            unreachable!("the app is in the view")
        };
        // One name at two addresses is one destination, at the address of the flow placed last.
        let mut places: Vec<_> = app
            .places
            .iter()
            .map(|p| {
                let unnamed = p.flow.name.is_none();
                let address = unnamed.then(|| p.flow.destination.ip().to_string());
                (p.flow.name.clone(), address, p.bytes[0])
            })
            .collect();
        places.sort();
        assert_eq!(
            places,
            vec![
                (None, Some("192.0.2.1".into()), [30, 0]),
                (None, Some("192.0.2.2".into()), [40, 0]),
                (Some("www.example.com".into()), None, [30, 5]),
            ]
        );
        assert!(!app.tool && !app.through_tool);
        let Some(chained) = app_of(&snapshot, Some(chained)) else {
            unreachable!("the chained app is in the view")
        };
        assert!(chained.through_tool && chained.places.is_empty());
        assert_eq!(chained.bytes[0][1], [50, 0]);
        // The tool's own server is shown, in full, as the tool's (R10, the proxy record's unit D); its bytes are the
        // tool's, not through it.
        let tool = app_of(&snapshot, Some(TOOL)).map(|a| {
            let sent: u64 = a.bytes[0][..5].iter().map(|w| w[0]).sum();
            let shown: Vec<_> = a
                .places
                .iter()
                .map(|p| (p.flow.destination, p.shown_only))
                .collect();
            (a.tool, a.through_tool, shown, sent)
        });
        assert_eq!(
            tool,
            Some((
                true,
                false,
                vec![(SocketAddr::from(([198, 51, 100, 9], 443)), true)],
                60
            ))
        );
        assert_eq!(lock(&shared.activity).counts.places, 4);
    }

    /// The chained tool's UID, as [`chain_of`] names it.
    const TOOL: u32 = 10_200;

    /// A server of a tool's own: 192.0.2.44:443, named `server.tool.example` by DNS.
    const SERVER: SocketAddr = SocketAddr::new(
        std::net::IpAddr::V4(std::net::Ipv4Addr::new(192, 0, 2, 44)),
        443,
    );

    /// The flow `id` of `uid` to [`SERVER`].
    fn to_server(id: u64, uid: u32) -> Flow {
        Flow {
            destination: SERVER,
            name: Some("server.tool.example".into()),
            ..flow(id, Some(uid))
        }
    }

    /// Hands the engine `tools` as the circumvention tools, the rest of the setting as it is (R10).
    fn tools_of(shared: &Shared, tools: &[u32]) {
        let mut setting = lock(&shared.proxies).setting().clone();
        setting.tools = tools.to_vec();
        shared.apply_proxies(setting);
    }

    /// "Log where apps connect through your tool, `WireGuard` or a proxy", as the tunnels' table holds it.
    fn switch(shared: &Shared, on: bool) {
        shared.tunnels.set(&crate::engine::TunnelSetting {
            log_destinations: on,
            ..crate::engine::TunnelSetting::default()
        });
        shared.hide_chained();
    }

    /// The app `uid` in the view at `now`, which sweeps first.
    fn app_now(shared: &Shared, uid: u32, now: u64) -> Option<AppNow> {
        shared
            .now_view(now)
            .apps
            .into_iter()
            .find(|app| app.uid == Some(uid))
    }

    /// The records of the flow `id` gathered for the next batch, taken.
    fn records_of(shared: &Shared, id: u64) -> Vec<Flow> {
        taken(shared)
            .into_iter()
            .filter_map(|record| match record {
                crate::log::Record::Segment { flow, .. } if flow.id == id => Some(flow),
                _ => None,
            })
            .collect()
    }

    /// Whether `flow` keeps no address, port or name, as `logbook::without_destination` leaves it.
    fn no_destination(flow: &Flow) -> bool {
        flow.destination.ip().is_unspecified()
            && flow.destination.port() == 0
            && flow.name.is_none()
            && flow.dns_name.is_none()
    }

    /// R10's rule for a tool's own flow, `tool` a tool as the engine knows it (tests 1 and 2 of D-PLAN, section 4).
    /// With the switch off: "Now" shows the flow's place in full, marked shown here only, while it is open and for ten
    /// minutes after it ends, on the boot clock; then the place goes, the tool's row says some of its connections are
    /// not shown, and its bytes stay in its totals; the log gets no address or name of it. With the switch on: the
    /// place stays with no window, unmarked, and the records keep the address and name.
    fn a_tools_own_flow_follows_the_rule(
        shared: &Shared,
        clock: &super::super::clock::ManualClock,
        tool: u32,
    ) {
        let bytes = recorded(shared, to_server(1, tool));
        up_at(shared, clock, &bytes, 500, 10);
        clock.set(T + 1_500);
        shared.tell(&on_since(T, T + 1_000, T));
        let shown = |shared: &Shared, now| {
            app_now(shared, tool, now).map(|a| {
                let places: Vec<_> = a
                    .places
                    .iter()
                    .map(|p| (p.flow.destination, p.flow.name.clone(), p.shown_only))
                    .collect();
                let sent: u64 = a.bytes[1].iter().map(|w| w[0]).sum();
                (places, a.servers_hidden, sent)
            })
        };
        let full = vec![(SERVER, Some("server.tool.example".to_owned()), true)];
        assert_eq!(
            shown(shared, T + 1_500),
            Some((full.clone(), false, 10)),
            "open"
        );
        // Its open segment, cut now, within its window: stripped as it enters the log, not by the sweep.
        shared.flush();
        let entered = records_of(shared, 1);
        assert!(
            !entered.is_empty() && entered.iter().all(no_destination),
            "{entered:?}"
        );
        assert_eq!(shown(shared, T + 1_500), Some((full.clone(), false, 10)));
        shared.finish(1);
        let window = u64::try_from(SHOWN.as_millis()).unwrap_or(u64::MAX);
        clock.pass(window - 1_000);
        assert_eq!(
            shown(shared, clock.wall_ms()),
            Some((full, false, 10)),
            "9 min 59 s after its end"
        );
        clock.pass(1_000);
        assert_eq!(
            shown(shared, clock.wall_ms()),
            Some((Vec::new(), true, 10)),
            "its window ended: dropped, its bytes kept, and said"
        );
        assert!(counted_places(shared, tool).is_empty(), "not renamed");
        shared.flush();
        let records = records_of(shared, 1);
        assert!(
            !records.is_empty() && records.iter().all(no_destination),
            "{records:?}"
        );
        assert!(records.iter().all(|f| f.uid == Some(tool)), "its app stays");
        // The switch on: no window, and the records keep the address.
        switch(shared, true);
        let bytes = recorded(shared, to_server(2, tool));
        let now = clock.wall_ms() - T;
        up_at(shared, clock, &bytes, now + 500, 10);
        clock.set(T + now + 1_500);
        shared.tell(&on_since(T + now, T + now + 1_000, T));
        shared.finish(2);
        clock.pass(2 * window);
        let places = app_now(shared, tool, clock.wall_ms()).map(|a| a.places);
        assert!(
            places.as_ref().is_some_and(|p| p.len() == 1
                && p[0].flow.destination == SERVER
                && !p[0].shown_only),
            "{places:?}"
        );
        shared.flush();
        let records = records_of(shared, 2);
        assert!(
            !records.is_empty() && records.iter().all(|f| f.destination == SERVER),
            "{records:?}"
        );
    }

    /// D-PLAN test 1: the chained tool's own servers are shown in "Now" for their window and not logged while the
    /// switch is off (R10, the proxy record's unit D, replacing the rule of 2026-11-19 that hid them).
    #[test]
    fn a_chained_tools_own_servers_are_shown_for_their_window_and_not_logged() {
        let (shared, clock, _) = telling_at(T);
        *lock(&shared.chain) = Some(chain_of(UID, false));
        a_tools_own_flow_follows_the_rule(&shared, &clock, TOOL);
        let snapshot = shared.now_view(clock.wall_ms());
        assert!(
            app_of(&snapshot, Some(TOOL)).is_some_and(|a| a.tool),
            "the chain's tool"
        );
    }

    /// D-PLAN test 2: a tool that is not chained, known by the set the network part hands, follows the same rule.
    #[test]
    fn an_unchained_tools_own_servers_follow_the_same_rule() {
        let (shared, clock, _) = telling_at(T);
        tools_of(&shared, &[TOOL]);
        a_tools_own_flow_follows_the_rule(&shared, &clock, TOOL);
        let snapshot = shared.now_view(clock.wall_ms());
        assert!(
            app_of(&snapshot, Some(TOOL)).is_some_and(|a| !a.tool),
            "not the chain's tool"
        );
    }

    /// D-PLAN test 3, and the audit's M3 narrowing: an app the set does not name, such as a tool of a VPN mode only
    /// that the network part leaves out, is an ordinary app: its place has no window and no mark, and its records keep
    /// the address.
    #[test]
    fn an_app_that_is_no_tool_is_logged_in_full() {
        let (shared, clock, _) = telling_at(T);
        tools_of(&shared, &[TOOL]);
        let bytes = recorded(&shared, to_server(1, UID));
        up_at(&shared, &clock, &bytes, 500, 10);
        clock.set(T + 1_500);
        shared.tell(&on_since(T, T + 1_000, T));
        shared.finish(1);
        clock.pass(20 * MINUTE);
        let app = app_now(&shared, UID, clock.wall_ms());
        assert!(
            app.as_ref().is_some_and(|a| a.places.len() == 1
                && a.places[0].flow.destination == SERVER
                && !a.places[0].shown_only
                && !a.servers_hidden),
            "{app:?}"
        );
        shared.flush();
        let records = records_of(&shared, 1);
        assert!(
            !records.is_empty() && records.iter().all(|f| f.destination == SERVER),
            "{records:?}"
        );
    }

    /// D-PLAN test 4: a tool's flow open for an hour with no bytes keeps its place in full all that time, and for ten
    /// minutes after it ends.
    #[test]
    fn a_quiet_open_tool_flow_stays_full_past_ten_minutes() {
        let (shared, clock, _) = telling_at(T);
        tools_of(&shared, &[TOOL]);
        let bytes = recorded(&shared, to_server(1, TOOL));
        up_at(&shared, &clock, &bytes, 500, 10);
        clock.set(T + 1_500);
        shared.tell(&on_since(T, T + 1_000, T));
        let full = |shared: &Shared| {
            shown_places(shared, TOOL, clock.wall_ms())
                .first()
                .is_some_and(|p| p.flow.destination == SERVER)
        };
        clock.pass(60 * MINUTE);
        assert!(full(&shared), "open and quiet an hour");
        shared.finish(1);
        clock.pass(10 * MINUTE - 1_000);
        assert!(full(&shared), "9 min 59 s after its end");
        clock.pass(1_000);
        assert_eq!(shown_places(&shared, TOOL, clock.wall_ms()), Vec::new());
    }

    /// D-PLAN test 5: the window counts the time the phone slept, as the boot clock does: with the wall clock where it
    /// was, eleven minutes on the boot clock alone end it.
    #[test]
    fn the_window_counts_a_sleep() {
        let (shared, clock, _) = telling_at(T);
        tools_of(&shared, &[TOOL]);
        let bytes = recorded(&shared, to_server(1, TOOL));
        up_at(&shared, &clock, &bytes, 500, 10);
        clock.set(T + 1_500);
        shared.tell(&on_since(T, T + 1_000, T));
        shared.finish(1);
        assert_eq!(shown_places(&shared, TOOL, T + 1_500).len(), 1);
        clock.pass(11 * MINUTE);
        clock.set(T + 1_500);
        assert!(
            shown_places(&shared, TOOL, T + 1_500).is_empty(),
            "slept past its window"
        );
        assert!(app_now(&shared, TOOL, T + 1_500).is_some_and(|a| a.servers_hidden));
    }

    /// The audit's m18: a tool's segment held for its states past its window is left out, hidden, so that its bytes
    /// count as not shown rather than in a place of no address under the tool's row.
    #[test]
    fn a_tools_held_segment_past_its_window_is_no_empty_place() {
        let (shared, clock, _) = telling_at(T);
        tools_of(&shared, &[TOOL]);
        let bytes = recorded(&shared, to_server(1, TOOL));
        up_at(&shared, &clock, &bytes, 500, 10);
        shared.finish(1);
        assert!(
            shown_places(&shared, TOOL, T + 1_000)
                .first()
                .is_some_and(|p| p.flow.destination == SERVER && p.shown_only),
            "not told yet, in full"
        );
        clock.pass(11 * MINUTE);
        let app = app_now(&shared, TOOL, clock.wall_ms());
        assert!(
            app.as_ref()
                .is_some_and(|a| a.places.is_empty() && a.servers_hidden),
            "{app:?}"
        );
        shared.tell(&on_since(T, clock.wall_ms(), T));
        let app = app_now(&shared, TOOL, clock.wall_ms());
        assert!(
            app.as_ref()
                .is_some_and(|a| a.places.is_empty() && a.servers_hidden),
            "placed: {app:?}"
        );
        shared.flush();
        let records = records_of(&shared, 1);
        assert!(
            !records.is_empty() && records.iter().all(no_destination),
            "{records:?}"
        );
    }

    /// D-PLAN test 13: a UID that leaves the set is an ordinary app again: its next records keep their address, and
    /// its places have no window.
    #[test]
    fn a_tool_that_leaves_the_set_is_an_ordinary_app_again() {
        let (shared, clock, _) = telling_at(T);
        tools_of(&shared, &[TOOL]);
        let bytes = recorded(&shared, to_server(1, TOOL));
        up_at(&shared, &clock, &bytes, 500, 10);
        shared.finish(1);
        clock.set(T + 1_500);
        shared.flush();
        assert!(records_of(&shared, 1).iter().all(no_destination));
        tools_of(&shared, &[]);
        let bytes = recorded(&shared, to_server(2, TOOL));
        up_at(&shared, &clock, &bytes, 2_000, 10);
        clock.set(T + 2_500);
        shared.tell(&on_since(T, T + 2_200, T));
        shared.finish(2);
        clock.pass(20 * MINUTE);
        let places = shown_places(&shared, TOOL, clock.wall_ms());
        assert!(
            places.len() == 1 && places[0].flow.destination == SERVER && !places[0].shown_only,
            "{places:?}"
        );
        shared.flush();
        let records = records_of(&shared, 2);
        assert!(
            !records.is_empty() && records.iter().all(|f| f.destination == SERVER),
            "{records:?}"
        );
    }

    /// D-PLAN test 14 (D6): clearing the live view, as the profile does at each screen-off, forgets a tool's places
    /// shown in full, its ends and its mark of bytes not shown; an open flow's next bytes show its server again, as
    /// this screen-on session's.
    #[test]
    fn clear_activity_forgets_the_tools_places_ends_and_marks() {
        let (shared, clock, _) = telling_at(T);
        tools_of(&shared, &[TOOL]);
        let gone = recorded(&shared, to_server(1, TOOL));
        let ended = recorded(
            &shared,
            Flow {
                destination: SocketAddr::from(([192, 0, 2, 45], 443)),
                name: Some("ended.tool.example".into()),
                ..flow(2, Some(TOOL))
            },
        );
        let open = recorded(
            &shared,
            Flow {
                destination: SocketAddr::from(([192, 0, 2, 46], 443)),
                name: Some("open.tool.example".into()),
                ..flow(3, Some(TOOL))
            },
        );
        for bytes in [&gone, &ended, &open] {
            up_at(&shared, &clock, bytes, 500, 10);
        }
        clock.set(T + 1_500);
        shared.tell(&on_since(T, T + 1_000, T));
        shared.finish(1);
        clock.pass(11 * MINUTE);
        shared.finish(2);
        let app = app_now(&shared, TOOL, clock.wall_ms());
        assert!(
            app.as_ref()
                .is_some_and(|a| a.places.len() == 2 && a.servers_hidden),
            "{app:?}"
        );
        assert!(!lock(&shared.activity).counts.ended.is_empty());
        lock(&shared.activity).counts.clear(clock.wall_ms());
        {
            let activity = lock(&shared.activity);
            assert!(activity.counts.ended.is_empty(), "no end");
            assert!(activity.counts.places_of(Some(TOOL)).is_empty(), "no place");
            assert!(!activity.counts.apps.contains_key(&Some(TOOL)), "no mark");
        }
        assert!(app_now(&shared, TOOL, clock.wall_ms()).is_none());
        let now = clock.wall_ms() - T;
        up_at(&shared, &clock, &open, now + 1_000, 20);
        let places = shown_places(&shared, TOOL, T + now + 1_500);
        assert!(
            places.len() == 1
                && places[0].flow.name.as_deref() == Some("open.tool.example")
                && places[0].shown_only,
            "{places:?}"
        );
        assert!(app_now(&shared, TOOL, T + now + 1_500).is_some_and(|a| !a.servers_hidden));
    }

    /// D-PLAN test 16: a chained app's rows are as they were, around every change R10 brings: its flows hidden, marked
    /// through the tool with no place, switch off; shown with the switch on; whatever the tools.
    #[test]
    fn chained_apps_rows_are_unchanged() {
        let (shared, clock, _) = telling_at(T);
        *lock(&shared.chain) = Some(chain_of(UID, false));
        tools_of(&shared, &[TOOL, UID + 1]);
        let bytes = open(&shared, 1);
        up_at(&shared, &clock, &bytes, 500, 10);
        clock.set(T + 1_500);
        shared.tell(&told(T, T + 1_000, &[]));
        let view = |shared: &Shared, now| {
            app_now(shared, UID, now).map(|a| (a.places.len(), a.through_tool, a.servers_hidden))
        };
        assert_eq!(view(&shared, T + 1_500), Some((0, true, false)));
        tools_of(&shared, &[TOOL]);
        assert_eq!(
            view(&shared, T + 1_500),
            Some((0, true, false)),
            "a tool left"
        );
        shared.flush();
        assert!(records_of(&shared, 1).iter().all(no_destination));
        *lock(&shared.chain) = Some(chain_of(UID, true));
        switch(&shared, true);
        let bytes = open(&shared, 2);
        up_at(&shared, &clock, &bytes, 2_000, 10);
        clock.set(T + 2_500);
        shared.tell(&told(T + 1_000, T + 2_200, &[]));
        let app = app_now(&shared, UID, T + 2_500);
        assert!(
            app.as_ref()
                .is_some_and(|a| a.places.len() == 1 && !a.places[0].shown_only),
            "{app:?}"
        );
        *lock(&shared.chain) = Some(chain_of(UID, false));
        switch(&shared, false);
        assert_eq!(
            view(&shared, T + 2_500).map(|v| (v.0, v.1)),
            Some((0, true)),
            "off again"
        );
    }

    /// D-PLAN test 17: a tool sent through a `WireGuard` tunnel is a tunnelled app first: with the switch off its flows
    /// are hidden, marked through that tunnel, and nothing of their destination is shown or logged.
    #[test]
    fn a_tool_through_a_wireguard_tunnel_is_a_tunnelled_app() {
        use super::super::{Configured, TunnelSetting};
        let (shared, clock, _) = telling_at(T);
        let text = "[Interface]\nPrivateKey = yAnz5TF+lXXJte14tji3zlMNq+hd2rYUIgJBgB3fBmk=\nAddress = 10.77.0.2/32\n\
                    DNS = 10.77.0.1\n[Peer]\nPublicKey = xTIBA5rboUvnH4htodjb6e697QjLERt1NAB4mZqp8Dg=\n\
                    AllowedIPs = 0.0.0.0/0\nEndpoint = 192.0.2.1:51820\n";
        let Ok(config) = crate::wireguard::Config::parse(text.as_bytes()) else {
            unreachable!("refused")
        };
        shared.tunnels.set(&TunnelSetting {
            tunnels: vec![Configured {
                id: 3,
                config: Arc::new(config),
                local_network: false,
            }],
            routes: std::collections::HashMap::from([(TOOL, 3)]),
            log_destinations: false,
            default: None,
            known: None,
            held: false,
        });
        tools_of(&shared, &[TOOL]);
        let Some(bytes) = shared.record_tunnelled(to_server(1, TOOL), 3) else {
            unreachable!("not live")
        };
        up_at(&shared, &clock, &bytes, 500, 10);
        clock.set(T + 1_500);
        shared.tell(&told(T, T + 1_000, &[]));
        let app = app_now(&shared, TOOL, T + 1_500);
        assert!(
            app.as_ref()
                .is_some_and(|a| a.places.is_empty() && a.through_tunnel == Some(3)),
            "{app:?}"
        );
        shared.finish(1);
        shared.flush();
        let records = records_of(&shared, 1);
        assert!(
            !records.is_empty() && records.iter().all(no_destination),
            "{records:?}"
        );
    }

    /// D-PLAN test 18: a tool's flow that blocking refused keeps its SDK in the record, whatever the switch, and loses
    /// its host while the switch is off (ADR 0053 decision 8 (b)); a host the trackers' signatures name is the audit's
    /// M3, below.
    #[test]
    fn a_tools_blocked_flow_keeps_its_sdk_and_loses_its_host() {
        let (shared, clock, _) = telling_at(T);
        tools_of(&shared, &[TOOL]);
        let blocked = Flow {
            outcome: crate::engine::Outcome::Blocked,
            blocked: Some(Box::new(crate::engine::BlockedBy {
                sdk: "com.example:ads".into(),
            })),
            ..to_server(1, TOOL)
        };
        assert!(shared.record(blocked).is_none(), "not live");
        clock.set(T + 1_000);
        shared.flush();
        let records = records_of(&shared, 1);
        assert!(
            !records.is_empty()
                && records.iter().all(|f| no_destination(f)
                    && f.blocked
                        .as_ref()
                        .is_some_and(|b| b.sdk == "com.example:ads")),
            "{records:?}"
        );
    }

    /// D-PLAN test 19: the snapshot marks a tool's place shown here only (bit 1 of the destination's flags), and, once
    /// its window ended, the tool's row as having bytes no place shows (bit 2 of the app's).
    #[test]
    fn the_snapshots_bit_2_marks_a_tool_with_bytes_not_placed() {
        let (shared, clock, _) = telling_at(T);
        tools_of(&shared, &[TOOL]);
        let bytes = recorded(&shared, to_server(1, TOOL));
        up_at(&shared, &clock, &bytes, 500, 10);
        clock.set(T + 1_500);
        shared.tell(&on_since(T, T + 1_000, T));
        let snapshot = shared.now_view(T + 1_500);
        let app = app_of(&snapshot, Some(TOOL));
        assert!(
            app.is_some_and(|a| !a.tool && !a.servers_hidden && a.places[0].shown_only),
            "{app:?}"
        );
        let encoded = crate::snapshot::encode(&snapshot);
        let flags = 1 + 8 + 1 + 8 + 1 + 3 * 8 + 4 + 4 + 1;
        assert_eq!(&encoded[flags - 5..flags - 1], &TOOL.to_le_bytes());
        assert_eq!(encoded[flags], 0, "the app's flags");
        let place = flags + 1 + 80 * 8 + 2 + 4;
        assert_eq!(encoded[place], 0b10, "the place's flags: shown here only");
        shared.finish(1);
        clock.pass(11 * MINUTE);
        let snapshot = shared.now_view(clock.wall_ms());
        assert!(
            app_of(&snapshot, Some(TOOL)).is_some_and(|a| a.servers_hidden && a.places.is_empty())
        );
        assert_eq!(crate::snapshot::encode(&snapshot)[flags], 0b100);
    }

    /// D-PLAN test 20 (R8): a flood of all apps' 2,048 other places does not push a tool's own place out of "Now"
    /// before its window ends: an ordinary place gives way instead. A tool's own 129th place pushes out its oldest, as an
    /// app's 129th own proxy does (A's stated limit, the audit's m17).
    #[test]
    fn a_flood_does_not_push_a_tools_shown_place_out() {
        let (shared, _, _) = telling_at(T);
        tools_of(&shared, &[TOOL]);
        let server = to_server(0, TOOL);
        let kept = |counts: &Counts| {
            counts.apps[&Some(TOOL)]
                .places
                .iter()
                .any(|p| p.flow.destination == SERVER)
        };
        // The tool's own other places: every one is guarded, so the oldest goes (m17).
        let mut counts = Counts {
            keeps: shared.keeps_first_hops(),
            ..Counts::default()
        };
        counts.count(
            Some(TOOL),
            1_000,
            [1, 0, 0, 0],
            BACKGROUND,
            Seen::Flow(&server),
        );
        for i in 1..PLACES_PER_APP as u64 {
            let own = Flow {
                name: Some(format!("{i}.example")),
                ..flow(i, Some(TOOL))
            };
            counts.count(
                Some(TOOL),
                1_000 + i,
                [1, 0, 0, 0],
                BACKGROUND,
                Seen::Flow(&own),
            );
        }
        assert!(kept(&counts), "128 places, its server among them");
        let own = Flow {
            name: Some("129.example".into()),
            ..flow(129, Some(TOOL))
        };
        counts.count(
            Some(TOOL),
            2_000,
            [1, 0, 0, 0],
            BACKGROUND,
            Seen::Flow(&own),
        );
        assert!(!kept(&counts), "the 129th: m17's stated limit");
        // All apps' flood: 17 apps of 128 places each.
        let mut counts = Counts {
            keeps: shared.keeps_first_hops(),
            ..Counts::default()
        };
        counts.count(
            Some(TOOL),
            1_000,
            [1, 0, 0, 0],
            BACKGROUND,
            Seen::Flow(&server),
        );
        let mut second = 2_000;
        for uid in 0..17u32 {
            for i in 0..PLACES_PER_APP as u64 {
                let place = Flow {
                    name: Some(format!("{i}.app{uid}.example")),
                    ..flow(i, Some(uid))
                };
                counts.count(
                    Some(uid),
                    second,
                    [1, 0, 0, 0],
                    BACKGROUND,
                    Seen::Flow(&place),
                );
                second += 1;
            }
        }
        assert_eq!(counts.places, PLACES);
        assert!(kept(&counts), "all apps' flood");
        // Without the tools read, as old tests count, the place gives way as any.
        let mut counts = Counts::default();
        counts.count(
            Some(TOOL),
            1_000,
            [1, 0, 0, 0],
            BACKGROUND,
            Seen::Flow(&server),
        );
        for i in 1..=PLACES_PER_APP as u64 {
            let own = Flow {
                name: Some(format!("{i}.example")),
                ..flow(i, Some(TOOL))
            };
            counts.count(
                Some(TOOL),
                1_000 + i,
                [1, 0, 0, 0],
                BACKGROUND,
                Seen::Flow(&own),
            );
        }
        assert!(!kept(&counts));
    }

    /// D-PLAN test 12, with the audit's m15: a tool known late, as the set comes a second or two after a start, has its
    /// waiting records stripped: those gathered for the next batch, by the pass the set runs (`Engine::proxies`), and a
    /// segment held for its states then, as it reaches the log.
    #[test]
    fn a_tool_known_late_has_its_waiting_records_stripped() {
        let (shared, clock, _) = telling_at(T);
        let pending = recorded(&shared, to_server(1, TOOL));
        up_at(&shared, &clock, &pending, 500, 10);
        clock.set(T + 1_000);
        shared.flush();
        let gathered = |shared: &Shared| -> Vec<Flow> {
            lock(&shared.pending_log)
                .iter()
                .filter_map(|record| match record {
                    crate::log::Record::Segment { flow, .. } if flow.id == 1 => Some(flow.clone()),
                    _ => None,
                })
                .collect()
        };
        assert!(
            gathered(&shared).iter().any(|f| f.destination == SERVER),
            "gathered with its address, an ordinary app's"
        );
        let held = recorded(
            &shared,
            Flow {
                destination: SocketAddr::from(([192, 0, 2, 45], 443)),
                name: Some("held.tool.example".into()),
                ..flow(2, Some(TOOL))
            },
        );
        up_at(&shared, &clock, &held, 1_500, 10);
        shared.finish(2);
        assert!(
            lock(&shared.activity).held.iter().any(|piece| matches!(
                &piece.of,
                super::super::activity::Of::Flow { flow, .. } if flow.id == 2
            )),
            "a segment waits for its states"
        );
        tools_of(&shared, &[TOOL]);
        let stripped = gathered(&shared);
        assert!(
            !stripped.is_empty() && stripped.iter().all(no_destination),
            "{stripped:?}"
        );
        clock.set(T + 3_000);
        shared.tell(&on_since(T, T + 3_000, T));
        let records = records_of(&shared, 2);
        assert!(
            !records.is_empty() && records.iter().all(no_destination),
            "{records:?}"
        );
    }

    /// The audit's M3: a tool's flow whose names match a tracker's signature is kept whole, its place with no window and
    /// its records with its name, so that its mark is not lost; a tool's other flow, at the same time, follows R10.
    #[test]
    fn a_tools_flow_to_a_tracker_is_kept_in_full() {
        let (shared, clock, _) = telling_at(T);
        let mut setting = lock(&shared.proxies).setting().clone();
        setting.trackers = crate::trackers::NetworkSignatures::parse(
            "49\tTracker Co\t\thttps://tracker.example/\t\ttracker\\.example\n",
        )
        .ok()
        .map(Arc::new);
        setting.tools = vec![TOOL];
        shared.apply_proxies(setting);
        let ads = Flow {
            destination: SocketAddr::from(([192, 0, 2, 47], 443)),
            name: Some("ads.tracker.example".into()),
            ..flow(1, Some(TOOL))
        };
        let tracker = recorded(&shared, ads.clone());
        let server = recorded(&shared, to_server(2, TOOL));
        up_at(&shared, &clock, &tracker, 500, 10);
        up_at(&shared, &clock, &server, 600, 10);
        clock.set(T + 1_500);
        shared.tell(&on_since(T, T + 1_000, T));
        let places = |now| {
            let mut places: Vec<_> = shown_places(&shared, TOOL, now)
                .into_iter()
                .map(|p| (p.flow.destination, p.shown_only))
                .collect();
            places.sort();
            places
        };
        assert_eq!(
            places(T + 1_500),
            vec![(SERVER, true), (ads.destination, false)]
        );
        shared.finish(1);
        shared.finish(2);
        clock.pass(11 * MINUTE);
        assert_eq!(
            places(clock.wall_ms()),
            vec![(ads.destination, false)],
            "no window"
        );
        shared.flush();
        let records = taken(&shared);
        let of = |id: u64| -> Vec<&Flow> {
            records
                .iter()
                .filter_map(|record| match record {
                    crate::log::Record::Segment { flow, .. } if flow.id == id => Some(flow),
                    _ => None,
                })
                .collect()
        };
        assert!(
            !of(1).is_empty()
                && of(1)
                    .iter()
                    .all(|f| f.name.as_deref() == Some("ads.tracker.example")),
            "{records:?}"
        );
        assert!(!of(2).is_empty() && of(2).iter().all(|f| no_destination(f)));
    }

    /// Review-D-engine major 2: the chained apps' destinations the chained tool opens directly, tied at their birth,
    /// give way before the tool's own server in "Now". With the chain's tool's server flow quiet and open, 130 tied
    /// places push out tied places, never the server's; and once the server's flow ends before all of theirs, its end
    /// outlives theirs in the table, so that its place stays for its window.
    #[test]
    fn chained_destinations_never_push_the_tools_own_server_out() {
        let (shared, clock, _) = telling_at(T);
        *lock(&shared.chain) = Some(chain_of(UID, false));
        let server = recorded(&shared, to_server(1, TOOL));
        up_at(&shared, &clock, &server, 100, 10);
        let tied = PLACES_PER_APP as u64 + 2;
        for i in 0..tied {
            let site = SocketAddr::from(([203, 0, 113, u8::try_from(i).unwrap_or(0)], 443));
            assert!(shared.tool_target(Some(UID), site).is_some());
            let bytes = recorded(
                &shared,
                Flow {
                    destination: site,
                    name: None,
                    named_by: NamedBy::Unknown,
                    ..flow(100 + i, Some(TOOL))
                },
            );
            assert!(lock(&shared.live).get(&(100 + i)).is_some_and(|l| l.tied));
            up_at(&shared, &clock, &bytes, 1_000 + i, 5);
        }
        clock.set(T + 3_000);
        shared.tell(&on_since(T, T + 2_500, T));
        let has_server = |now| {
            shown_places(&shared, TOOL, now)
                .iter()
                .any(|p| p.flow.destination == SERVER)
        };
        assert!(has_server(T + 3_000), "the quiet open server stays");
        assert_eq!(counted_places(&shared, TOOL).len(), PLACES_PER_APP);
        // The ends: the server's first, then every tied flow's.
        shared.finish(1);
        clock.pass(1_000);
        for i in 0..tied {
            shared.finish(100 + i);
        }
        {
            let activity = lock(&shared.activity);
            let ends: Vec<_> = activity
                .counts
                .ended
                .iter()
                .filter(|end| end.uid == Some(TOOL))
                .collect();
            assert!(ends.len() <= PLACES_PER_APP);
            assert!(
                ends.iter()
                    .any(|end| end.flow.destination == SERVER && !end.tied),
                "the server's end stays"
            );
        }
        clock.pass(5 * MINUTE);
        assert!(has_server(clock.wall_ms()), "within its window");
    }

    /// Review-D-engine minor 4: a tool chained anew that the network part had not handed as one is a tool known late
    /// (`Engine::chain`): its place of a flow that ended before keeps its window from the chain, not dropped at once.
    #[test]
    fn a_tool_chained_late_keeps_its_ended_places_for_their_window() {
        let (shared, clock, _) = telling_at(T);
        let bytes = recorded(&shared, to_server(1, TOOL));
        up_at(&shared, &clock, &bytes, 500, 10);
        clock.set(T + 1_500);
        shared.tell(&on_since(T, T + 1_000, T));
        shared.finish(1);
        clock.pass(MINUTE);
        let engine = crate::engine::Engine {
            shared: Arc::new(shared),
            stop: tokio::sync::watch::channel(false).0,
            network: tokio::sync::watch::channel(0).0,
            setups: tokio::sync::mpsc::unbounded_channel().0,
            thread: None,
        };
        engine.chain(Some((*chain_of(UID, false)).clone()));
        let full = |now| {
            shown_places(&engine.shared, TOOL, now)
                .first()
                .is_some_and(|p| p.flow.destination == SERVER && p.shown_only)
        };
        assert!(full(clock.wall_ms()), "kept by the join at the chain");
        clock.pass(10 * MINUTE - 1_000);
        assert!(full(clock.wall_ms()));
        clock.pass(1_000);
        assert_eq!(
            shown_places(&engine.shared, TOOL, clock.wall_ms()),
            Vec::new()
        );
    }

    /// The audit's m7, R10's late tools: a tool's flow that ended before the set named its UID a tool, its place in
    /// "Now", keeps the place in full for ten minutes from the pass that the set runs, not dropped at once.
    #[test]
    fn a_tool_known_late_keeps_its_ended_places_for_their_window() {
        let (shared, clock, _) = telling_at(T);
        let bytes = recorded(&shared, to_server(1, TOOL));
        up_at(&shared, &clock, &bytes, 500, 10);
        clock.set(T + 1_500);
        shared.tell(&on_since(T, T + 1_000, T));
        shared.finish(1);
        clock.pass(MINUTE);
        tools_of(&shared, &[TOOL]);
        let full = |now| {
            shown_places(&shared, TOOL, now)
                .first()
                .is_some_and(|p| p.flow.destination == SERVER && p.shown_only)
        };
        assert!(full(clock.wall_ms()), "kept by an end noted at the pass");
        clock.pass(10 * MINUTE - 1_000);
        assert!(full(clock.wall_ms()));
        clock.pass(1_000);
        assert_eq!(shown_places(&shared, TOOL, clock.wall_ms()), Vec::new());
    }

    /// A chain that sends `uid` through the tool, its destinations logged or not.
    fn chain_of(uid: u32, log_destinations: bool) -> Arc<crate::engine::Chain> {
        Arc::new(crate::engine::Chain {
            proxy: SocketAddr::from(([127, 0, 0, 1], 10_808)),
            credentials: None,
            tool: 10_200,
            apps: Some(std::collections::HashSet::from([uid])),
            udp: true,
            log_destinations,
        })
    }

    /// A chain set on the engine that leaves an app's destinations out of the log drops them from "Now" at
    /// once (ADR 0046, decision 6, item 5; review b1 of W5's second part, engine, finding 1).
    #[test]
    fn a_chain_set_on_the_engine_drops_its_apps_destinations_at_once() {
        let (shared, clock, _) = telling_at(T);
        *lock(&shared.chain) = Some(chain_of(UID, true));
        let bytes = open(&shared, 1);
        up_at(&shared, &clock, &bytes, 500, 50);
        shared.tell(&told(T, T + 1_000, &[]));
        let engine = crate::engine::Engine {
            shared: Arc::new(shared),
            stop: tokio::sync::watch::channel(false).0,
            network: tokio::sync::watch::channel(0).0,
            setups: tokio::sync::mpsc::unbounded_channel().0,
            thread: None,
        };
        let places = |engine: &crate::engine::Engine| {
            let snapshot = engine.shared.now_view(T + 1_000);
            app_of(&snapshot, Some(UID)).map(|a| (a.places.len(), a.through_tool))
        };
        assert_eq!(places(&engine), Some((1, false)));
        engine.chain(Some((*chain_of(UID, false)).clone()));
        assert_eq!(places(&engine), Some((0, true)));
    }

    /// A connection that went directly, opened before its app was chained with its destinations left
    /// out, loses its destination in "Now" but is not marked as through the tool, which it never went
    /// through; the flows opened after the chain are (review b2 of W5's second part, N3). And the
    /// organisations looked up for the view are forgotten with the destinations (N8).
    #[test]
    fn a_direct_connection_from_before_the_chain_is_not_through_the_tool() {
        let (mut shared, clock, _) = telling_at(T);
        shared.organisations = Some(
            crate::organisations::Organisations::open(Box::new(
                crate::organisations::tests::sample(),
            ))
            .unwrap_or_else(|e| unreachable!("{e}")),
        );
        let direct = shared.record(Flow {
            destination: SocketAddr::from(([93, 184, 216, 34], 443)),
            ..flow(1, Some(UID))
        });
        let Some(direct) = direct else {
            unreachable!("an open flow is live")
        };
        up_at(&shared, &clock, &direct, 500, 50);
        shared.tell(&told(T, T + 1_000, &[]));
        let view = |shared: &Shared, at| {
            let snapshot = shared.now_view(at);
            app_of(&snapshot, Some(UID)).map(|a| (a.places.len(), a.through_tool, a.bytes[1][3]))
        };
        assert_eq!(view(&shared, T + 1_000), Some((1, false, [50, 0])));
        assert!(!lock(&shared.activity).counts.organisations.is_empty());
        *lock(&shared.chain) = Some(chain_of(UID, false));
        shared.hide_chained();
        assert!(
            lock(&shared.activity).counts.organisations.is_empty(),
            "forgotten"
        );
        up_at(&shared, &clock, &direct, 1_500, 20);
        shared.tell(&told(T + 1_000, T + 2_000, &[]));
        assert_eq!(
            view(&shared, T + 2_000),
            Some((0, false, [70, 0])),
            "direct, not through the tool"
        );
        // Its bytes have no place, but it is no circumvention tool: nothing says its own are not shown (R10).
        assert!(app_now(&shared, UID, T + 2_000).is_some_and(|a| !a.servers_hidden));
        // A flow opened now goes through the tool.
        let routed = open(&shared, 2);
        up_at(&shared, &clock, &routed, 2_500, 5);
        shared.tell(&told(T + 2_000, T + 3_000, &[]));
        assert_eq!(view(&shared, T + 3_000), Some((0, true, [75, 0])));
    }

    /// A destination reached first directly and then through the tool, under one name, marks its app
    /// through the tool when the switch hides it, from the last second through the tool (review b3 of W5's
    /// second part, R6: only the first flow's way was kept).
    #[test]
    fn a_destination_reached_later_through_the_tool_marks_it_so() {
        let (shared, clock, _) = telling_at(T);
        let direct = open(&shared, 1);
        up_at(&shared, &clock, &direct, 500, 10);
        *lock(&shared.chain) = Some(chain_of(UID, true));
        let routed = open(&shared, 2);
        up_at(&shared, &clock, &routed, 1_500, 30);
        shared.tell(&told(T, T + 2_000, &[]));
        let view = |shared: &Shared| {
            let snapshot = shared.now_view(T + 2_000);
            app_of(&snapshot, Some(UID)).map(|a| (a.places.len(), a.through_tool))
        };
        assert_eq!(view(&shared), Some((1, false)), "one destination, logged");
        *lock(&shared.chain) = Some(chain_of(UID, false));
        shared.hide_chained();
        assert_eq!(view(&shared), Some((0, true)));
    }

    /// A flow through a `WireGuard` tunnel (W7) is shown with its route: its destination with the tunnel's
    /// number while "Log where these apps connect" is on; with it off, no destination, and the app marked as
    /// through that tunnel. Never as through the tool.
    #[test]
    fn a_tunnelled_flow_is_shown_through_its_tunnel() {
        use super::super::{Configured, TunnelSetting};
        let (shared, clock, _) = telling_at(T);
        let text = "[Interface]\nPrivateKey = yAnz5TF+lXXJte14tji3zlMNq+hd2rYUIgJBgB3fBmk=\nAddress = 10.77.0.2/32\n\
                    DNS = 10.77.0.1\n[Peer]\nPublicKey = xTIBA5rboUvnH4htodjb6e697QjLERt1NAB4mZqp8Dg=\n\
                    AllowedIPs = 0.0.0.0/0\nEndpoint = 192.0.2.1:51820\n";
        let Ok(config) = crate::wireguard::Config::parse(text.as_bytes()) else {
            unreachable!("refused")
        };
        let set = |log| TunnelSetting {
            tunnels: vec![Configured {
                id: 3,
                config: Arc::new(config.clone()),
                local_network: false,
            }],
            routes: std::collections::HashMap::from([(UID, 3), (UID + 1, 3)]),
            log_destinations: log,
            default: None,
            known: None,
            held: false,
        };
        shared.tunnels.set(&set(true));
        let Some(kept) = shared.record_tunnelled(flow(1, Some(UID)), 3) else {
            unreachable!("not live")
        };
        up_at(&shared, &clock, &kept, 500, 10);
        shared.tell(&told(T, T + 1_000, &[]));
        let snapshot = shared.now_view(T + 1_000);
        let app = app_of(&snapshot, Some(UID)).map(|a| {
            (
                a.places.iter().map(|p| p.flow.via).collect::<Vec<_>>(),
                a.through_tool,
                a.through_tunnel,
            )
        });
        assert_eq!(
            app,
            Some((vec![crate::engine::Via::Tunnel(3)], false, None))
        );
        shared.tunnels.set(&set(false));
        shared.hide_chained();
        let snapshot = shared.now_view(T + 1_000);
        let app = app_of(&snapshot, Some(UID)).map(|a| (a.places.len(), a.through_tunnel));
        assert_eq!(
            app,
            Some((0, Some(3))),
            "its destination left out when the switch goes off"
        );
        // Another app through the tunnel with the switch off from its first byte: its placed seconds mark it.
        let Some(hidden) = shared.record_tunnelled(flow(2, Some(UID + 1)), 3) else {
            unreachable!("not live")
        };
        up_at(&shared, &clock, &hidden, 1_500, 10);
        shared.tell(&told(T + 1_000, T + 2_000, &[]));
        let snapshot = shared.now_view(T + 2_000);
        let app = app_of(&snapshot, Some(UID + 1))
            .map(|a| (a.places.len(), a.through_tool, a.through_tunnel));
        assert_eq!(app, Some((0, false, Some(3))));
    }

    /// A connection is shown the way it was routed, not by the chain when it is recorded: one routed directly
    /// and recorded after a chain was set for its app, with its destinations left out, has no destination and
    /// is not through the tool; one routed through the tool and recorded after the chain was turned off is
    /// through it, and its records keep no destination (review b3 of W5's second part, R2).
    #[test]
    fn a_flow_is_shown_the_way_it_was_routed() {
        let (shared, clock, _) = telling_at(T);
        let view = |shared: &Shared, at| {
            let snapshot = shared.now_view(at);
            app_of(&snapshot, Some(UID)).map(|a| (a.places.len(), a.through_tool))
        };
        *lock(&shared.chain) = Some(chain_of(UID, false));
        let Some(direct) = shared.record_via(flow(1, Some(UID)), None) else {
            unreachable!("an open flow is live")
        };
        up_at(&shared, &clock, &direct, 500, 10);
        shared.tell(&told(T, T + 1_000, &[]));
        assert_eq!(
            view(&shared, T + 1_000),
            Some((0, false)),
            "direct, not through the tool"
        );
        *lock(&shared.chain) = None;
        let chain = chain_of(UID, false);
        let Some(routed) = shared.record_via(flow(2, Some(UID)), Some(&chain)) else {
            unreachable!("an open flow is live")
        };
        up_at(&shared, &clock, &routed, 1_500, 5);
        shared.tell(&told(T + 1_000, T + 2_000, &[]));
        assert_eq!(
            view(&shared, T + 2_000),
            Some((0, true)),
            "through the tool"
        );
        clock.set(T + 3_000);
        shared.flush();
        for record in std::mem::take(&mut *lock(&shared.pending_log)) {
            if let crate::log::Record::Segment { flow, .. } = record {
                assert!(flow.destination.ip().is_unspecified(), "{flow:?}");
            }
        }
    }

    /// Two flows to one name whose DNS answers named their addresses otherwise are two destinations (review
    /// b3 of W5's second part, fresh, n7: no test held the DNS name's part).
    #[test]
    fn one_name_with_two_dns_names_is_two_destinations() {
        let mut counts = Counts::default();
        for (id, dns_name) in [(1, "a.example"), (2, "b.example"), (3, "a.example")] {
            let to = Flow {
                named_by: NamedBy::Tls,
                dns_name: Some(dns_name.into()),
                ..flow(id, Some(UID))
            };
            counts.count(
                Some(UID),
                T / 1000,
                [1, 0, 0, 0],
                BACKGROUND,
                Seen::Flow(&to),
            );
        }
        assert_eq!(counts.apps[&Some(UID)].places.len(), 2);
    }

    /// "Through the tool" leaves with the windows: an app chained more than an hour ago, with no flow
    /// through the tool since, is no longer marked (review b2 of W5's second part, fresh, m7).
    #[test]
    fn through_the_tool_leaves_with_the_windows() {
        let (shared, clock, _) = telling_at(T);
        *lock(&shared.chain) = Some(chain_of(UID, false));
        let bytes = open(&shared, 1);
        up_at(&shared, &clock, &bytes, 500, 5);
        shared.tell(&told(T, T + 1_000, &[]));
        // The screen came on again just after: the window since then holds no second through the tool.
        let mut later = told(T + 1_000, T + 2_000, &[]);
        later.screen = crate::states::Screen::On(Some(T + 2_000));
        shared.tell(&later);
        let marked = |at| app_of(&shared.now_view(at), Some(UID)).map(|a| a.through_tool);
        assert_eq!(marked(T + 1_000), Some(true));
        assert_eq!(marked(T + 9 * MINUTE), Some(true), "within the 10 minutes");
        assert_eq!(marked(T + 59 * MINUTE), Some(true), "within the hour");
        // Unchained, it sends directly at 59 minutes: past the hour it is in "Now" for those bytes alone.
        *lock(&shared.chain) = None;
        let direct = open(&shared, 2);
        up_at(&shared, &clock, &direct, 59 * MINUTE, 7);
        shared.tell(&told(T + 59 * MINUTE - 1_000, T + 59 * MINUTE + 1_000, &[]));
        assert_eq!(marked(T + 61 * MINUTE), Some(false), "past the hour");
    }

    /// The seconds not told yet of a chained app whose destinations are not logged count its bytes as
    /// through the tool, with no destination (review b1 of W5's second part, engine, finding 8).
    #[test]
    fn a_chained_apps_seconds_not_told_yet_show_no_destination() {
        let (shared, clock, _) = telling_at(T);
        *lock(&shared.chain) = Some(chain_of(UID, false));
        let bytes = open(&shared, 1);
        up_at(&shared, &clock, &bytes, 500, 50);
        let snapshot = shared.now_view(T + 1_000);
        let app = app_of(&snapshot, Some(UID));
        assert_eq!(
            app.map(|a| (a.places.len(), a.through_tool, a.bytes[0][4])),
            Some((0, true, [50, 0]))
        );
    }

    /// Turning "Log where these apps connect" off drops a chained app's destinations from "Now" at once,
    /// keeping its bytes, marked as through the tool; a flow opened while it was on, still open or
    /// waiting for its state, adds no destination after, and its records after carry none (ADR 0046,
    /// decision 6, item 5; review b1 of W5's second part, engine, finding 1).
    #[test]
    fn turning_the_switch_off_drops_a_chained_apps_destinations_at_once() {
        let (shared, clock, _) = telling_at(T);
        *lock(&shared.chain) = Some(chain_of(UID, true));
        let open_flow = open(&shared, 1);
        let ended = open(&shared, 2);
        up_at(&shared, &clock, &open_flow, 500, 50);
        up_at(&shared, &clock, &ended, 600, 5);
        shared.finish(2);
        shared.tell(&told(T, T + 1_000, &[]));
        let places = |shared: &Shared, at| {
            let snapshot = shared.now_view(at);
            app_of(&snapshot, Some(UID)).map(|a| (a.places.len(), a.through_tool))
        };
        assert_eq!(
            places(&shared, T + 1_000),
            Some((1, false)),
            "logged while on"
        );
        // The second flow's segment waits for a second not told yet; the switch goes off.
        up_at(&shared, &clock, &open_flow, 1_500, 0);
        let other = open(&shared, 3);
        up_at(&shared, &clock, &other, 1_600, 7);
        shared.finish(3);
        *lock(&shared.chain) = Some(chain_of(UID, false));
        shared.hide_chained();
        assert_eq!(
            places(&shared, T + 2_000),
            Some((0, true)),
            "a destination left after the switch went off"
        );
        up_at(&shared, &clock, &open_flow, 2_500, 70);
        shared.tell(&told(T + 1_000, T + 3_000, &[]));
        assert_eq!(places(&shared, T + 3_000), Some((0, true)));
        let snapshot = shared.now_view(T + 3_000);
        let bytes = app_of(&snapshot, Some(UID)).map(|a| a.bytes[1][3]);
        assert_eq!(bytes, Some([50 + 5 + 7 + 70, 0]), "the bytes stay");
        clock.set(T + 4_000);
        shared.flush();
        for record in std::mem::take(&mut *lock(&shared.pending_log)) {
            if let crate::log::Record::Segment { flow, start, .. } = record
                && start >= T + 1_000
            {
                assert!(
                    flow.name.is_none() && flow.destination.ip().is_unspecified(),
                    "{flow:?}"
                );
            }
        }
    }

    /// A flow of no app, placed with no reading, keeps every byte counted in a second after a placing in
    /// that second (review b1 of W5's second part, engine, finding 3).
    #[test]
    fn a_flow_of_no_app_keeps_the_bytes_counted_after_a_placing_in_its_second() {
        let (shared, clock, _) = telling_at(T);
        let Some(bytes) = shared.record(flow(1, None)) else {
            unreachable!("an open flow is live")
        };
        up_at(&shared, &clock, &bytes, 100, 10);
        clock.set(T + 200);
        shared.tell(&told(T - 10_000, T - 2_000, &[]));
        up_at(&shared, &clock, &bytes, 300, 20);
        up_at(&shared, &clock, &bytes, 1_500, 30);
        clock.set(T + 4_000);
        shared.tell(&told(T - 2_000, T + 2_000, &[]));
        clock.set(T + 5_000);
        shared.flush();
        let snapshot = shared.now_view(T + 5_000);
        assert_eq!(bytes_of(&snapshot, None)[0][0], [60, 0]);
    }

    /// A clock set back into the second of a flow's latest mark: the bytes counted after reach "Now" too
    /// (finding 4); and set back by more than the windows, the windows hold the new clock's bytes, not the
    /// old clock's (finding 5).
    #[test]
    fn a_clock_set_back_keeps_the_new_bytes_in_the_windows() {
        let (shared, clock, _) = telling_at(T);
        let a = open(&shared, 1);
        let b = open(&shared, 2);
        up_at(&shared, &clock, &a, 100, 5);
        up_at(&shared, &clock, &b, 1_500, 7);
        up_at(&shared, &clock, &a, 400, 20);
        clock.set(T + 3_000);
        shared.flush();
        let snapshot = shared.now_view(T + 3_000);
        assert_eq!(
            bytes_of(&snapshot, Some(UID))[0][0],
            [32, 0],
            "a byte lost from the second set back into"
        );
        // Two hours back: the old clock's minute leaves the windows.
        let (shared, clock, _) = telling_at(T);
        let a = open(&shared, 1);
        up_at(&shared, &clock, &a, 100, 10);
        clock.set(T + 3_000);
        shared.tell(&told(T, T + 1_000, &[]));
        let back = T - 2 * 3_600_000;
        clock.set(back);
        a.up(&shared, 50, 0);
        clock.set(back + 3_000);
        let mut reading = told(back, back + 1_000, &[]);
        reading.screen = crate::states::Screen::On(Some(back));
        shared.tell(&reading);
        let snapshot = shared.now_view(back + 3_000);
        let all = bytes_of(&snapshot, Some(UID));
        assert_eq!((all[0][3], all[1][3]), ([50, 0], [50, 0]));
        assert_eq!(
            all[2][3],
            [50, 0],
            "since the screen came on, by the new clock"
        );
        // With no new moment the screen came on, the window since it came on, on the old clock, is forgotten
        // with what it held (review b3 of W5's second part, fresh, n7).
        let (shared, clock, _) = telling_at(T);
        let a = open(&shared, 1);
        up_at(&shared, &clock, &a, 100, 10);
        clock.set(T + 3_000);
        shared.tell(&told(T, T + 1_000, &[]));
        assert_eq!(
            bytes_of(&shared.now_view(T + 3_000), Some(UID))[2][3],
            [10, 0]
        );
        clock.set(back);
        a.up(&shared, 50, 0);
        clock.set(back + 3_000);
        let mut reading = told(back, back + 1_000, &[]);
        reading.screen = crate::states::Screen::On(None);
        shared.tell(&reading);
        let all = bytes_of(&shared.now_view(back + 3_000), Some(UID));
        assert_eq!((all[1][3], all[2][3]), ([50, 0], [0, 0]));
    }

    /// Bounded: one app more than [`APPS`] takes the place of the one with bytes the longest ago; one
    /// destination more than an app keeps, or all apps keep, takes the place of the one with bytes the
    /// longest ago.
    #[test]
    fn the_counts_stay_within_their_bounds() {
        let mut counts = Counts::default();
        let named = |id: u64, name: String| Flow {
            name: Some(name),
            ..flow(id, Some(UID))
        };
        for uid in 0..=u32::try_from(APPS).unwrap_or(u32::MAX) {
            let place = named(1, format!("app{uid}.example"));
            counts.count(
                Some(uid),
                1_000 + u64::from(uid),
                [1, 0, 0, 0],
                BACKGROUND,
                Seen::Flow(&place),
            );
        }
        assert_eq!(counts.apps.len(), APPS);
        assert!(!counts.apps.contains_key(&Some(0)), "the oldest gave way");
        assert_eq!(counts.places, APPS);
        let mut counts = Counts::default();
        for i in 0..=PLACES_PER_APP as u64 {
            let place = named(i, format!("{i}.example"));
            counts.count(
                Some(UID),
                1_000 + i,
                [1, 0, 0, 0],
                BACKGROUND,
                Seen::Flow(&place),
            );
        }
        let app = &counts.apps[&Some(UID)];
        assert_eq!(
            (app.places.len(), counts.places),
            (PLACES_PER_APP, PLACES_PER_APP)
        );
        assert!(
            !app.places
                .iter()
                .any(|p| p.flow.name.as_deref() == Some("0.example"))
        );
        let mut counts = Counts::default();
        for i in 0..=PLACES as u64 {
            let uid = u32::try_from(i / 100).unwrap_or(0);
            let place = named(i, format!("{i}.example"));
            counts.count(
                Some(uid),
                1_000 + i,
                [1, 0, 0, 0],
                BACKGROUND,
                Seen::Flow(&place),
            );
        }
        assert_eq!(counts.places, PLACES);
        let total: usize = counts.apps.values().map(|a| a.places.len()).sum();
        assert_eq!(total, PLACES);
        // An app's minutes reach back an hour at most.
        let mut counts = Counts::default();
        let hidden = named(1, "hidden.example".into());
        for minute in 0..200u64 {
            counts.count(Some(UID), minute * 60, [1, 0, 0, 0], IN_USE, Seen::Lookups);
            counts.count(
                Some(UID),
                minute * 60,
                [1, 0, 0, 0],
                IN_USE,
                Seen::Hidden(&hidden),
            );
        }
        assert_eq!(counts.apps[&Some(UID)].minutes.len(), 60);
    }

    /// What the live view costs to build and encode, with 100 apps of 20 destinations each over the
    /// hour and seconds not told yet in 200 open flows: printed, for ADR 0046's "How it is built". Run it
    /// in a release build: `cargo test -p datapavan-net --release --lib -- --ignored --nocapture
    /// what_the_live_view_costs`.
    #[test]
    #[ignore = "a measurement, not a check: run it in a release build"]
    fn what_the_live_view_costs() {
        use std::time::Instant;
        let (shared, clock, _) = telling_at(T);
        {
            let mut activity = lock(&shared.activity);
            for uid in 0..100u32 {
                for place in 0..20u64 {
                    let flow = Flow {
                        name: Some(format!("host{place}.example{uid}.com")),
                        ..flow(place, Some(10_000 + uid))
                    };
                    for minute in 0..60 {
                        let second = T / 1000 + minute * 60 + place;
                        activity.counts.count(
                            Some(10_000 + uid),
                            second,
                            [100, 1_000, 0, 0],
                            BACKGROUND,
                            Seen::Flow(&flow),
                        );
                    }
                }
            }
        }
        let flows: Vec<_> = (1..=200).map(|id| open(&shared, id)).collect();
        for second in 0..5u64 {
            clock.set(T + 3_600_000 + second * 1_000);
            for bytes in &flows {
                bytes.up(&shared, 100, 140);
            }
        }
        let started = Instant::now();
        let mut size = 0;
        for _ in 0..100 {
            size = crate::snapshot::encode(&shared.now_view(T + 3_605_000)).len();
        }
        let each = started.elapsed().as_secs_f64() * 1e3 / 100.0;
        println!("the live view: {each:.2} ms to build and encode, {size} bytes");
    }

    /// Seconds not told yet that hold only the tunnel's bytes, no byte of the app's own, show no app.
    #[test]
    fn seconds_of_the_tunnels_bytes_alone_show_no_app() {
        let (shared, clock, _) = telling_at(T);
        let bytes = open(&shared, 1);
        up_at(&shared, &clock, &bytes, 1_000, 0);
        bytes.down(&shared, 0, 52);
        assert_eq!(lock(&bytes.marks).len(), 1);
        assert!(app_of(&shared.now_view(T + 2_000), Some(UID)).is_none());
    }

    /// A destination's network that changes, as a later flow to the same organisation's name in another
    /// network, has its organisation read again.
    #[test]
    fn a_destination_whose_network_changes_is_named_again() {
        use crate::owners::NetworkKind;
        let mut counts = Counts::default();
        let organisation = |asn| Flow {
            name: Some("Example Org".into()),
            named_by: NamedBy::Organisation,
            network: Some(Network {
                asn,
                kind: NetworkKind::Unlisted,
            }),
            ..flow(1, Some(UID))
        };
        let (shared, _, _) = telling_at(T);
        counts.count(
            Some(UID),
            T / 1000,
            [1, 0, 0, 0],
            BACKGROUND,
            Seen::Flow(&organisation(64_500)),
        );
        *lock(&shared.activity) = {
            let mut activity = super::super::activity::Activity::new(true);
            activity.counts = counts;
            activity
        };
        let asn = |snapshot: &Snapshot| {
            app_of(snapshot, Some(UID))
                .and_then(|a| a.places[0].organisation.as_ref().map(|o| o.0.asn))
        };
        assert_eq!(asn(&shared.now_view(T + 1_000)), Some(64_500));
        lock(&shared.activity).counts.count(
            Some(UID),
            T / 1000 + 1,
            [1, 0, 0, 0],
            BACKGROUND,
            Seen::Flow(&organisation(64_501)),
        );
        assert_eq!(asn(&shared.now_view(T + 2_000)), Some(64_501));
    }

    /// The organisation table read by a snapshot: how often, and how often while the engine's flows or
    /// counts were held.
    struct Probe {
        table: Vec<u8>,
        shared: std::sync::OnceLock<std::sync::Weak<Shared>>,
        reads: std::sync::atomic::AtomicUsize,
        held: std::sync::atomic::AtomicUsize,
    }

    impl crate::organisations::Source for Arc<Probe> {
        fn read_exact_at(&self, buffer: &mut [u8], offset: u64) -> std::io::Result<()> {
            use std::sync::atomic::Ordering::Relaxed;
            if let Some(shared) = self.shared.get().and_then(std::sync::Weak::upgrade) {
                self.reads.fetch_add(1, Relaxed);
                if shared.activity.try_lock().is_err() || shared.live.try_lock().is_err() {
                    self.held.fetch_add(1, Relaxed);
                }
            }
            self.table.read_exact_at(buffer, offset)
        }

        fn size(&self) -> std::io::Result<u64> {
            self.table.size()
        }
    }

    /// A snapshot looks organisations up with no lock of the engine held, at most
    /// [`LOOKUPS_PER_VIEW`] addresses at a time, and never again an address it looked up already (review
    /// b1 of W5's second part, engine, finding 7).
    #[test]
    fn a_snapshot_looks_organisations_up_outside_the_locks_a_few_at_a_time() {
        use std::sync::atomic::Ordering::Relaxed;
        let probe = Arc::new(Probe {
            table: crate::organisations::tests::sample(),
            shared: std::sync::OnceLock::new(),
            reads: std::sync::atomic::AtomicUsize::new(0),
            held: std::sync::atomic::AtomicUsize::new(0),
        });
        let (mut shared, _, _) = telling_at(T);
        shared.organisations = Some(
            crate::organisations::Organisations::open(Box::new(probe.clone()))
                .unwrap_or_else(|e| unreachable!("{e}")),
        );
        // 100 destinations of one app in the sample's network of Example Net.
        {
            let mut activity = lock(&shared.activity);
            for i in 0..100u8 {
                let to = Flow {
                    destination: SocketAddr::from(([93, 184, 216, i], 443)),
                    name: None,
                    named_by: NamedBy::Unknown,
                    ..flow(u64::from(i), Some(UID))
                };
                activity.counts.count(
                    Some(UID),
                    T / 1000,
                    [1, 0, 0, 0],
                    BACKGROUND,
                    Seen::Flow(&to),
                );
            }
        }
        let shared = Arc::new(shared);
        assert!(probe.shared.set(Arc::downgrade(&shared)).is_ok());
        let named = |snapshot: &Snapshot| {
            app_of(snapshot, Some(UID)).map_or(0, |app| {
                app.places
                    .iter()
                    .filter(|place| {
                        place.organisation.as_ref().map(|o| o.1.as_str())
                            == Some("Example Net, Inc.")
                    })
                    .count()
            })
        };
        assert_eq!(named(&shared.now_view(T + 1_000)), LOOKUPS_PER_VIEW);
        assert!(probe.reads.load(Relaxed) > 0);
        assert_eq!(named(&shared.now_view(T + 2_000)), 100);
        let reads = probe.reads.load(Relaxed);
        assert_eq!(named(&shared.now_view(T + 3_000)), 100);
        assert_eq!(probe.reads.load(Relaxed), reads, "looked up once");
        assert_eq!(probe.held.load(Relaxed), 0, "no read under a lock");
    }

    /// A snapshot looks up the smallest of the addresses not known yet first, [`LOOKUPS_PER_VIEW`] of them, each
    /// once though two apps went to it, IPv4's before IPv6's (`IpAddr`'s order); the next snapshot the rest (the cold
    /// paths' third pass, its audit M1).
    #[test]
    fn a_snapshot_looks_up_the_smallest_addresses_first_each_once() {
        use std::net::IpAddr;
        let (shared, _, _) = telling_at(T);
        let v4 = |i: u8| IpAddr::from([93, 184, 216, i]);
        let v6 = |i: u16| IpAddr::from([0x2001, 0xdb8, 0, 0, 0, 0, 0, i]);
        // Two apps, each in an order of its own: 40 IPv4 and 60 IPv6 addresses in all, 20 of each in both.
        let apps: [(u32, Vec<IpAddr>); 2] = [
            (UID, (0..30).rev().map(v4).chain((0..40).map(v6)).collect()),
            (
                UID + 1,
                (10..40).map(v4).chain((20..60).rev().map(v6)).collect(),
            ),
        ];
        {
            let mut activity = lock(&shared.activity);
            let mut id = 0;
            for (uid, addresses) in &apps {
                for &address in addresses {
                    id += 1;
                    let to = Flow {
                        destination: SocketAddr::new(address, 443),
                        name: None,
                        named_by: NamedBy::Unknown,
                        ..flow(id, Some(*uid))
                    };
                    activity.counts.count(
                        Some(*uid),
                        T / 1000,
                        [1, 0, 0, 0],
                        BACKGROUND,
                        Seen::Flow(&to),
                    );
                }
            }
        }
        let looked = || {
            let mut looked: Vec<IpAddr> = lock(&shared.activity)
                .counts
                .organisations
                .keys()
                .copied()
                .collect();
            looked.sort_unstable();
            looked
        };
        let _ = shared.now_view(T + 1_000);
        let first: Vec<IpAddr> = (0..40).map(v4).chain((0..24).map(v6)).collect();
        assert_eq!(looked(), first);
        let _ = shared.now_view(T + 2_000);
        let every: Vec<IpAddr> = (0..40).map(v4).chain((0..60).map(v6)).collect();
        assert_eq!(looked(), every);
    }

    /// What building the list of addresses a snapshot looks up costs ([`wanted`]), alone, at 2,048 and 4,096
    /// distinct addresses not known yet, IPv4 and IPv6 in turn, in apps of [`PLACES_PER_APP`] places: the median of
    /// 400 builds, printed, for the cold paths' third pass (ADR 0053). Run it in a release build: `cargo test -p
    /// datapavan-net --release --lib -- --ignored --nocapture what_the_list_to_look_up_costs`.
    #[test]
    #[ignore = "a measurement, not a check: run it in a release build"]
    fn what_the_list_to_look_up_costs() {
        use std::net::IpAddr;
        use std::time::Instant;
        let per_app = u32::try_from(PLACES_PER_APP).unwrap_or(u32::MAX);
        for addresses in [2_048u32, 4_096] {
            let mut view = View::new(T, None, None, 0);
            for i in 0..addresses {
                // A bijection of u32: every address its own.
                let mixed = i.wrapping_mul(0x9E37_79B1);
                let address = if i % 2 == 0 {
                    IpAddr::from(mixed.to_be_bytes())
                } else {
                    IpAddr::from(std::net::Ipv6Addr::from_bits(
                        (0x2001_0db8_u128 << 96) | u128::from(mixed),
                    ))
                };
                let uid = 10_000 + i / per_app;
                let place = Flow {
                    destination: SocketAddr::new(address, 443),
                    name: None,
                    named_by: NamedBy::Unknown,
                    ..flow(u64::from(i), Some(uid))
                };
                view.apps.entry(Some(uid)).or_default().places.push((
                    place,
                    [Reach::default(); 3],
                    None,
                ));
            }
            let found = crate::map();
            let mut each: Vec<std::time::Duration> = (0..400)
                .map(|_| {
                    let started = Instant::now();
                    std::hint::black_box(wanted(std::hint::black_box(&view), &found));
                    started.elapsed()
                })
                .collect();
            each.sort_unstable();
            println!(
                "the list to look up among {addresses} addresses: {:.2} us",
                each[each.len() / 2].as_secs_f64() * 1e6
            );
        }
    }

    /// Minutes counted out of order are kept in order.
    #[test]
    fn minutes_added_out_of_order_stay_in_order() {
        let mut minutes: Minutes<u64> = VecDeque::new();
        for minute in [5, 3, 7, 3, 6, 1] {
            add_minute(&mut minutes, minute, |n| *n += 1);
        }
        assert_eq!(
            minutes,
            VecDeque::from([(1, 1), (3, 2), (5, 1), (6, 1), (7, 1)])
        );
        add_minute(&mut minutes, 61, |n| *n += 1);
        assert_eq!(
            minutes,
            VecDeque::from([(3, 2), (5, 1), (6, 1), (7, 1), (61, 1)])
        );
    }

    /// A packet of the app's with none of its bytes acknowledges what the server sent: 40 bytes at the least, IPv4's and TCP's own.
    #[test]
    fn a_bare_acknowledgement_is_told_by_its_size() {
        for (app, wire, acked) in [
            (0, 40, true),
            (0, 39, false),
            (28, 68, true),
            (28, 67, false),
        ] {
            let mark = Mark::new(5, [0; 4]);
            let told = happened(&mark, 1, [app, 0, wire, 0], BACKGROUND);
            let Happened::Second { second, .. } = told else {
                unreachable!("its state is known")
            };
            assert_eq!(second.acked, acked, "{app} of {wire}");
        }
    }

    /// What is kept with the window while the screen was off: one of each app, route and place, the longer, of what ended in the
    /// window; and at most so many, the shortest giving way.
    #[test]
    fn what_ended_in_the_night_is_kept_once_and_bounded() {
        let mut off = Off {
            from: T,
            until: Some(T + 60 * MINUTE),
            apps: crate::map(),
            kept: Vec::new(),
        };
        let one = |uid, via, to: &str, until: u64, seconds| KeptOff {
            uid,
            via,
            to: (!to.is_empty()).then(|| to.into()),
            kept: Kept {
                begun: 0,
                until,
                seconds,
                lines: 1,
                rhythm: None,
                sent: 0,
                received: 0,
                noted: false,
                answered: true,
                served: false,
            },
        };
        off.keep(one(1, Via::Direct, "a", T - 1_000, 900));
        off.keep(one(1, Via::Direct, "a", T + 60 * MINUTE, 900));
        assert!(off.kept.is_empty(), "before the window, and after it");
        off.keep(one(1, Via::Direct, "a", T, 900));
        off.keep(one(1, Via::Direct, "a", T + 5_000, 800));
        off.keep(one(1, Via::Direct, "a", T + 6_000, 900));
        let kept = |off: &Off| -> Vec<_> {
            let of = |k: &KeptOff| (k.uid, k.kept.until - T, k.kept.seconds);
            off.kept.iter().map(of).collect()
        };
        assert_eq!(kept(&off), [(1, 0, 900)]);
        off.keep(one(1, Via::Direct, "a", T + 7_000, 1_000));
        assert_eq!(kept(&off), [(1, 7_000, 1_000)]);
        off.keep(one(2, Via::Direct, "a", T, 700));
        off.keep(one(1, Via::Tool, "a", T, 700));
        off.keep(one(1, Via::Direct, "b", T, 700));
        off.keep(one(1, Via::Direct, "", T, 700));
        assert_eq!(off.kept.len(), 5);
        for uid in 10..100 {
            off.keep(one(uid, Via::Direct, "a", T, 2_000 + uid));
        }
        assert_eq!(off.kept.len(), KEPT_OFF);
        let shortest = off.kept.iter().map(|k| k.kept.seconds).min();
        assert_eq!(shortest, Some(2_000 + 100 - 64));
        off.keep(one(9, Via::Direct, "a", T, 600));
        assert!(off.kept.iter().all(|k| k.uid != 9), "the shortest itself");

        // What turns out to be an app's own proxy, or anything else by another name, is not told by the name of before; nor is
        // anything of an app that turns out to be a circumvention tool.
        let mut counts = Counts {
            off: Some(off),
            ..Counts::default()
        };
        let named = |name: &str| Flow {
            name: Some(name.into()),
            ..flow(1, Some(99))
        };
        counts.rename_place(Some(99), &named("b"), &named("c"));
        counts.rename_place(Some(98), &named("a"), &named("c"));
        counts.tools_joined(&[97], Duration::ZERO, &Keeps::default());
        let left = counts.off.map(|off| off.kept).unwrap_or_default();
        let of: Vec<_> = left.iter().map(|k| k.uid).filter(|&u| u > 95).collect();
        assert_eq!((left.len(), of), (KEPT_OFF - 2, vec![96, 99]));
    }

    /// A reading of the states over `from` to `until`, every app in the background, with the screen as
    /// given and when it went off.
    fn screen_told(from: u64, until: u64, screen: crate::states::Screen, off: Option<u64>) -> Told {
        Told {
            screen,
            screen_off: off,
            ..told(from, until, &[])
        }
    }

    /// The window "while the screen was off" holds each app's bytes by state from the moment the screen
    /// went off to the moment it came on, a second counting where it began, and seconds placed after the
    /// screen came on included; it is kept until the screen next goes off, which begins a new one, and a
    /// reading that tells an older moment it went off changes nothing (W5's third part, the open list's
    /// fourth item).
    #[test]
    fn the_window_while_the_screen_was_off_holds_each_apps_bytes_by_state() {
        use crate::states::Screen;
        let (shared, clock, _) = telling_at(T);
        let bytes = open(&shared, 1);
        let mut reading = told(T, T + 1_000, &[(T, T + 1_000, State::InUse)]);
        reading.screen = Screen::On(Some(T - 10_000));
        up_at(&shared, &clock, &bytes, 0, 10);
        up_at(&shared, &clock, &bytes, 1_500, 20);
        shared.tell(&reading);
        assert_eq!(shared.now_view(T + 1_500).off, None, "not off yet");
        // Off at 1.2 s: the second it went off in began before, so it is not the window's.
        up_at(&shared, &clock, &bytes, 2_500, 30);
        up_at(&shared, &clock, &bytes, 5_000, 40);
        shared.tell(&screen_told(
            T + 1_000,
            T + 3_000,
            Screen::Off,
            Some(T + 1_200),
        ));
        let snapshot = shared.now_view(T + 3_000);
        assert_eq!(snapshot.off, Some((T + 1_200, None)));
        assert_eq!(bytes_of(&snapshot, Some(UID))[OFF][3], [30, 0]);
        // On again at 8 s: the second 5 is placed after, and still counts in the window; the second 8 began
        // as the screen came on, so it is since the screen came on, not while it was off.
        up_at(&shared, &clock, &bytes, 8_000, 50);
        let mut on = screen_told(
            T + 3_000,
            T + 9_000,
            Screen::On(Some(T + 8_000)),
            Some(T + 1_200),
        );
        on.intervals.push(Interval {
            uid: UID,
            from: T + 8_000,
            until: T + 9_000,
            state: State::InUse,
        });
        shared.tell(&on);
        let snapshot = shared.now_view(T + 9_000);
        assert_eq!(snapshot.off, Some((T + 1_200, Some(T + 8_000))));
        let all = bytes_of(&snapshot, Some(UID));
        assert_eq!((all[OFF][3], all[OFF][1]), ([70, 0], [0, 0]));
        assert_eq!((all[2][1], all[2][3]), ([50, 0], [0, 0]));
        assert_eq!(
            (all[0][1], all[0][3]),
            ([60, 0], [90, 0]),
            "the 10 minutes hold every second, the one the screen went off in included"
        );
        // Told again, the same or an older moment it went off changes nothing.
        for off in [T + 1_200, T + 500] {
            shared.tell(&screen_told(
                T + 9_000,
                T + 9_500,
                Screen::On(Some(T + 8_000)),
                Some(off),
            ));
            assert_eq!(
                shared.now_view(T + 9_500).off,
                Some((T + 1_200, Some(T + 8_000)))
            );
        }
        // Off again: a new window, empty, in place of the last.
        shared.tell(&screen_told(
            T + 9_500,
            T + 12_000,
            Screen::Off,
            Some(T + 11_000),
        ));
        let snapshot = shared.now_view(T + 12_000);
        assert_eq!(snapshot.off, Some((T + 11_000, None)));
        assert_eq!(bytes_of(&snapshot, Some(UID))[OFF], [[0; 2]; COLUMNS]);
    }

    /// The screen went off and came on again within one reading: its window opens and closes with it.
    #[test]
    fn a_screen_off_and_on_within_one_reading_has_its_window() {
        let (shared, clock, _) = telling_at(T);
        let bytes = open(&shared, 1);
        up_at(&shared, &clock, &bytes, 2_500, 30);
        shared.tell(&screen_told(
            T,
            T + 4_000,
            crate::states::Screen::On(Some(T + 3_000)),
            Some(T + 2_000),
        ));
        let snapshot = shared.now_view(T + 4_000);
        assert_eq!(snapshot.off, Some((T + 2_000, Some(T + 3_000))));
        assert_eq!(bytes_of(&snapshot, Some(UID))[OFF][3], [30, 0]);
    }

    /// The window while the screen was off is bounded as the others: one app more than [`APPS`] takes
    /// the place of the one with bytes the longest ago; and a clock set back past its end forgets it, while
    /// one that still runs and began before the new clock's now is kept.
    #[test]
    fn the_window_while_the_screen_was_off_is_bounded_and_follows_the_clock() {
        let mut counts = Counts::default();
        counts.screen_off(T);
        for uid in 0..=u32::try_from(APPS).unwrap_or(u32::MAX) {
            let to = flow(1, Some(uid));
            counts.count(
                Some(uid),
                T / 1000 + 1 + u64::from(uid),
                [1, 0, 0, 0],
                BACKGROUND,
                Seen::Flow(&to),
            );
        }
        let off = counts.off.as_ref().map(|off| off.apps.len());
        assert_eq!(off, Some(APPS));
        assert!(
            counts
                .off
                .as_ref()
                .is_some_and(|off| !off.apps.contains_key(&Some(0)))
        );
        counts.set_back(T + 30_000);
        assert!(counts.off.is_some(), "still off, from before the new clock");
        counts.screen_on(T + 60_000);
        counts.set_back(T + 59_999);
        assert!(counts.off.is_none(), "its end is past the new clock");
        // Exactly at the new clock's now, it stays.
        let mut counts = Counts::default();
        counts.screen_off(T);
        counts.screen_on(T + 60_000);
        counts.set_back(T + 60_000);
        assert!(counts.off.is_some());
    }

    /// The edges of the window while the screen was off: it ends where the screen came on, once, even when
    /// it went off and came on in one millisecond, and a screen-on told again later does not move its end;
    /// a second not told yet that begins as the screen goes off is in it, and one that begins as it comes
    /// on is not.
    #[test]
    fn the_window_while_the_screen_was_off_has_sharp_edges() {
        let mut counts = Counts::default();
        counts.screen_off(T);
        counts.screen_on(T);
        assert_eq!(counts.off.as_ref().map(|off| off.until), Some(Some(T)));
        let mut counts = Counts::default();
        counts.screen_off(T);
        counts.screen_on(T + 5_000);
        counts.screen_on(T + 9_000);
        assert_eq!(
            counts.off.as_ref().map(|off| off.until),
            Some(Some(T + 5_000)),
            "a later screen-on with no screen-off between does not move its end"
        );
        // Seconds not told yet at the edges.
        let (shared, clock, _) = telling_at(T);
        let bytes = open(&shared, 1);
        up_at(&shared, &clock, &bytes, 0, 1);
        shared.tell(&screen_told(
            T - 1_000,
            T,
            crate::states::Screen::Off,
            Some(T),
        ));
        up_at(&shared, &clock, &bytes, 2_000, 2);
        let off = bytes_of(&shared.now_view(T + 2_500), Some(UID))[OFF][NOT_YET];
        assert_eq!(off, [3, 0], "both seconds begin while it is off");
        lock(&shared.activity).counts.screen_on(T + 2_000);
        let all = bytes_of(&shared.now_view(T + 2_500), Some(UID));
        assert_eq!((all[OFF][NOT_YET], all[2][NOT_YET]), ([1, 0], [2, 0]));
    }

    /// Bytes in no state count by why, in each window: no usage access, no events, told too late, no app,
    /// not told, each apart, and together they are the column of no state (W5's third part, the open list's
    /// fifth item).
    #[test]
    fn bytes_in_no_state_count_by_why_in_each_window() {
        use crate::states::Unknown;
        let (shared, _, _) = telling_at(T);
        let mut counts = Counts::default();
        counts.screen_on(T - 20 * MINUTE);
        counts.screen_off(T - 30 * MINUTE);
        let to = flow(1, Some(UID));
        let reasons = [
            Unknown::NoAccess,
            Unknown::Locked,
            Unknown::Late,
            Unknown::NoApp,
            Unknown::NotTold,
        ];
        for (n, why) in (1..).zip(reasons) {
            // Now, and 15 minutes ago: in the hour, not in the 10 minutes; and before the screen came on.
            for (second, more) in [
                (T / 1000, 0),
                (T / 1000 - 15 * 60, 100),
                (T / 1000 - 25 * 60, 1_000),
            ] {
                counts.count(
                    Some(UID),
                    second,
                    [n + more, n, 0, 0],
                    Placed::Unknown(why),
                    Seen::Flow(&to),
                );
            }
        }
        counts.count(
            Some(UID),
            T / 1000,
            [7, 0, 0, 0],
            BACKGROUND,
            Seen::Flow(&to),
        );
        lock(&shared.activity).counts = counts;
        let all = bytes_of(&shared.now_view(T + 1_000), Some(UID));
        for (r, n) in (0..5).zip(1..) {
            assert_eq!(all[0][5 + r], [n, n], "10 minutes, why {r}");
            assert_eq!(all[1][5 + r], [3 * n + 1_100, 3 * n], "the hour, why {r}");
            assert_eq!(
                all[2][5 + r],
                [2 * n + 100, 2 * n],
                "since the screen came on, why {r}"
            );
            assert_eq!(
                all[OFF][5 + r],
                [3 * n + 1_100, 3 * n],
                "while the screen was off, why {r}"
            );
        }
        assert_eq!(all[0][0], [15, 15], "no state is the sum of its whys");
        assert_eq!(all[0][3], [7, 0]);
        assert_eq!(all[1][0], [3 * 15 + 5 * 1_100, 3 * 15]);
        // The screen comes on again: its window's whys begin anew too.
        lock(&shared.activity).counts.screen_on(T + 500);
        let all = bytes_of(&shared.now_view(T + 1_000), Some(UID));
        assert_eq!(all[2], [[0; 2]; COLUMNS]);
        // A clock set back forgets the whys of the minutes later than its own, and of the window since
        // the screen came on if that came on later.
        let (shared, _, _) = telling_at(T);
        let mut counts = Counts::default();
        counts.screen_on(T - 20 * MINUTE);
        counts.count(
            Some(UID),
            T / 1000 - 25 * 60,
            [1, 1, 0, 0],
            NOT_TOLD,
            Seen::Flow(&to),
        );
        counts.count(
            Some(UID),
            T / 1000 - 60,
            [2, 2, 0, 0],
            NOT_TOLD,
            Seen::Flow(&to),
        );
        counts.set_back(T - 30 * MINUTE);
        counts.count(
            Some(UID),
            T / 1000 - 31 * 60,
            [9, 0, 0, 0],
            BACKGROUND,
            Seen::Flow(&to),
        );
        lock(&shared.activity).counts = counts;
        let all = bytes_of(&shared.now_view(T - 30 * MINUTE), Some(UID));
        assert_eq!(all[1][9], [0, 0], "the minutes later than the new clock's");
        assert_eq!(
            all[2][9],
            [0, 0],
            "the window since the screen came on was of the old clock"
        );
        assert_eq!(all[1][3], [9, 0]);
    }

    /// Clearing the live memory forgets every app's bytes in every window, its destinations, the window
    /// while the screen was off and the organisations looked up, and keeps the moment the screen came on;
    /// seconds before it, told later, stay out, while an open flow's seconds after it count again; the
    /// window it forgot is not opened anew by a reading that tells it again (ADR 0047, decision 3; the open
    /// list's first two items).
    #[test]
    fn clearing_the_live_memory_forgets_every_window_and_keeps_out_what_came_before() {
        use crate::states::Screen;
        let (mut shared, clock, _) = telling_at(T);
        shared.organisations = Some(
            crate::organisations::Organisations::open(Box::new(
                crate::organisations::tests::sample(),
            ))
            .unwrap_or_else(|e| unreachable!("{e}")),
        );
        let bytes = shared.record(Flow {
            destination: SocketAddr::from(([93, 184, 216, 34], 443)),
            ..flow(1, Some(UID))
        });
        let Some(bytes) = bytes else {
            unreachable!("an open flow is live")
        };
        up_at(&shared, &clock, &bytes, 500, 10);
        up_at(&shared, &clock, &bytes, 1_500, 20);
        shared.tell(&screen_told(
            T,
            T + 2_000,
            Screen::On(Some(T + 1_500)),
            Some(T + 500),
        ));
        // The second 2 is counted, not told yet, when the memory is cleared at 2.5 s.
        up_at(&shared, &clock, &bytes, 2_200, 30);
        let before = shared.now_view(T + 2_400);
        assert!(app_of(&before, Some(UID)).is_some() && before.off.is_some());
        assert!(!lock(&shared.activity).counts.organisations.is_empty());
        lock(&shared.activity).counts.clear(T + 2_500);
        let cleared = shared.now_view(T + 2_500);
        assert!(cleared.apps.is_empty(), "{:?}", cleared.apps);
        assert_eq!(cleared.off, None);
        assert_eq!(
            cleared.session,
            Some(T + 1_500),
            "the moment the screen came on is kept"
        );
        // The second 2, told now, stays out; the second 3, counted after, is in, with its destination.
        up_at(&shared, &clock, &bytes, 3_200, 40);
        assert_eq!(
            app_of(&shared.now_view(T + 3_300), Some(UID)).map(|a| a.bytes[0][4]),
            Some([40, 0]),
            "not told yet: only what came after"
        );
        shared.tell(&screen_told(
            T + 2_000,
            T + 4_000,
            Screen::On(Some(T + 1_500)),
            Some(T + 500),
        ));
        let snapshot = shared.now_view(T + 4_000);
        let app = app_of(&snapshot, Some(UID));
        assert_eq!(
            app.map(|a| (a.bytes[0][3], a.places.len())),
            Some(([40, 0], 1))
        );
        assert_eq!(
            snapshot.off, None,
            "the window it forgot is not opened anew"
        );
        // The flow stays open: its next seconds count too, and the log still gets every one.
        assert!(lock(&shared.live).contains_key(&1));
        clock.set(T + 5_000);
        shared.flush();
        let logged: u64 = taken(&shared)
            .iter()
            .filter_map(|record| match record {
                crate::log::Record::Segment { bytes, .. } => Some(bytes[0]),
                crate::log::Record::Lookups { .. } => None,
            })
            .sum();
        assert_eq!(logged, 100, "what is held for the log is the log's");
        // A screen that goes off after the clear opens a window of its own.
        shared.tell(&screen_told(
            T + 4_000,
            T + 6_000,
            Screen::Off,
            Some(T + 5_500),
        ));
        assert_eq!(shared.now_view(T + 6_000).off, Some((T + 5_500, None)));
    }

    /// The whys never exceed the column of no state, in any window: after a clock set back to before the
    /// app's newest minute, a minute in no state that left the app's minutes left its whys with it (review c1
    /// of W5's third part, engine, finding 3: the hour's whys held 3 bytes, its column of no state 0).
    #[test]
    fn the_whys_leave_with_their_minute() {
        let to = flow(1, Some(UID));
        let (shared, _, _) = telling_at(T);
        let mut counts = Counts::default();
        let s = T / 1000;
        counts.count(
            Some(UID),
            s - 3_600,
            [3, 0, 0, 0],
            NOT_TOLD,
            Seen::Flow(&to),
        );
        counts.count(
            Some(UID),
            s - 1_800,
            [4, 0, 0, 0],
            BACKGROUND,
            Seen::Flow(&to),
        );
        counts.count(Some(UID), s, [7, 0, 0, 0], BACKGROUND, Seen::Flow(&to));
        counts.set_back(T - MINUTE);
        lock(&shared.activity).counts = counts;
        let all = bytes_of(&shared.now_view(T - MINUTE), Some(UID));
        for (window, columns) in all.iter().enumerate() {
            let whys: u64 = columns[REASONS..].iter().map(|ways| ways[0]).sum();
            assert_eq!(whys, columns[0][0], "window {window}");
        }
    }

    /// A clear, then a clock set back: what is counted after shows at once, and a screen-off after opens its
    /// window (review c1 of W5's third part, engine, finding 1: both waited for the new clock to pass the
    /// clear's moment, as long as the set back).
    #[test]
    fn a_clock_set_back_after_a_clear_keeps_counting() {
        let to = flow(1, Some(UID));
        let mut counts = Counts::default();
        counts.screen_off(T + 50 * MINUTE);
        counts.clear(T + 60 * MINUTE);
        counts.set_back(T);
        counts.count(
            Some(UID),
            T / 1000 + 10,
            [5, 0, 0, 0],
            BACKGROUND,
            Seen::Flow(&to),
        );
        assert!(
            counts.apps.contains_key(&Some(UID)),
            "the bytes after the set back count"
        );
        counts.screen_off(T + 5 * MINUTE);
        assert_eq!(
            counts.off.as_ref().map(|off| off.from),
            Some(T + 5 * MINUTE)
        );
    }

    /// A window a clock set back forgot is not opened anew, empty, when the readings tell its moments again,
    /// moved back with the clock; a later screen-off opens one (finding 2).
    #[test]
    fn a_window_a_clock_set_back_forgot_stays_forgotten() {
        let to = flow(1, Some(UID));
        let mut counts = Counts::default();
        counts.screen_off(T);
        counts.count(
            Some(UID),
            T / 1000 + 5,
            [30, 0, 0, 0],
            BACKGROUND,
            Seen::Flow(&to),
        );
        counts.screen_on(T + 10 * MINUTE);
        counts.set_back(T + 5 * MINUTE);
        assert!(counts.off.is_none());
        // The network part's Kotlin side moves both moments back by the set back, 15 minutes, and tells them again.
        counts.screen_off(T - 15 * MINUTE);
        counts.screen_on(T - 5 * MINUTE);
        assert!(
            counts.off.is_none(),
            "an empty window, saying no app sent anything"
        );
        counts.screen_off(T + 6 * MINUTE);
        assert_eq!(
            counts.off.as_ref().map(|off| off.from),
            Some(T + 6 * MINUTE)
        );
    }

    /// The window while the screen was off begins no earlier than the engine began counting: the network part started
    /// with the screen off, its first reading telling a screen-off long before (finding 6); and a screen-on
    /// told before a running window's start does not end it (nit 1).
    #[test]
    fn the_window_begins_no_earlier_than_counting() {
        let mut counts = Counts::default();
        counts.begin(T + 4 * 60 * MINUTE);
        counts.begin(T + 5 * 60 * MINUTE);
        counts.screen_off(T);
        assert_eq!(
            counts.off.as_ref().map(|off| off.from),
            Some(T + 4 * 60 * MINUTE),
            "kept from the first engine"
        );
        counts.screen_off(T);
        counts.screen_on(T + 60 * MINUTE);
        assert_eq!(
            counts.off.as_ref().map(|off| off.until),
            Some(None),
            "a screen-on before it began"
        );
        counts.screen_on(T + 8 * 60 * MINUTE);
        assert_eq!(
            counts.off.as_ref().map(|off| off.until),
            Some(Some(T + 8 * 60 * MINUTE))
        );
        // A clear begins counting anew; a set back brings the moment down to the new clock.
        counts.clear(T + 9 * 60 * MINUTE);
        counts.screen_off(T + 9 * 60 * MINUTE + 1);
        assert_eq!(
            counts.off.as_ref().map(|off| off.from),
            Some(T + 9 * 60 * MINUTE + 1)
        );
        counts.set_back(T);
        counts.screen_off(T + 1);
        assert_eq!(counts.off.as_ref().map(|off| off.from), Some(T + 1));
    }

    /// The first second counted after a clear is the first that begins at or after it: a second the clear
    /// falls within began before, and stays out.
    #[test]
    fn a_clear_within_a_second_keeps_that_second_out() {
        let mut counts = Counts::default();
        counts.clear(T + 1);
        assert!(!counts.counted(T / 1000));
        assert!(counts.counted(T / 1000 + 1));
        counts.clear(T + 1_000);
        assert!(counts.counted(T / 1000 + 1));
        assert!(!counts.counted(T / 1000));
        assert!(Counts::default().counted(0), "never cleared");
    }

    /// Where the fixture the network part's Kotlin side reads is kept (`SnapshotTest`).
    const FIXTURE: &str = concat!(
        env!("CARGO_MANIFEST_DIR"),
        "/../../android/network/src/test/resources/org/visadahyu/datapavan/network/activity/snapshot.hex"
    );

    /// The fixture the network part's Kotlin side reads is what the engine writes, byte for byte, as for the log
    /// (`logbook`): from an engine's own counts, of an app placed in each state, a chained app, the tool
    /// and flows of no app, read with no usage access at the end.
    #[test]
    #[allow(clippy::too_many_lines)]
    fn the_kotlin_sides_snapshot_fixture_is_what_the_engine_writes() -> std::io::Result<()> {
        let platform = Arc::new(Telling::default());
        let clock = super::super::clock::ManualClock::at(T);
        let mut shared = shared_with(platform);
        shared.clock = clock.clone();
        let bytes = open(&shared, 1);
        // A second app's flow through a SOCKS5 proxy its bytes declared (version 4, ADR 0052), as "Now" shows it
        // with "Log where these apps connect" off: its first hop, named by the proxy's DNS name, nothing asked,
        // shown there only (version 5).
        let Some(proxied) = shared.record(Flow {
            destination: SocketAddr::from(([203, 0, 113, 5], 1080)),
            name: Some("proxy.example.net".into()),
            named_by: NamedBy::Dns,
            proxy: Some(Box::new(crate::engine::Proxied {
                kind: crate::proxies::Kind::Socks5,
                setting: false,
                password: true,
                outside_maker: false,
                asked: None,
                proxy_name: Some("proxy.example.net".into()),
                organisation: Some("Hetzner Online GmbH".into()),
                cover: None,
                left_out: false,
                trackers: vec![49, super::super::proxied::sure(312)],
                local: false,
                unsure: false,
            })),
            ..flow(3, Some(UID + 1))
        }) else {
            unreachable!("an open flow is live")
        };
        proxied.up(&shared, 60, 100);
        for (at, n) in [(0, 100), (1_000, 200), (2_000, 300), (3_000, 400)] {
            up_at(&shared, &clock, &bytes, at, n);
        }
        clock.set(T + 3_500);
        bytes.down(&shared, 1_000, 0);
        let Some(none) = shared.record(Flow {
            destination: SocketAddr::from(([192, 0, 2, 7], 853)),
            name: Some("dns.example".into()),
            named_by: NamedBy::Tls,
            dns_name: Some("other.example".into()),
            ech: crate::engine::Ech::Offered,
            dns: crate::engine::DnsUse::Encrypted,
            resolver: Some("sample".into()),
            protocol: crate::packet::UDP,
            came_in: true,
            ..flow(2, None)
        }) else {
            unreachable!("an open flow is live")
        };
        none.up(&shared, 50, 0);
        // The readings come once those seconds are over.
        clock.set(T + 6_000);
        shared.tell(&Told {
            from: T,
            until: T + 3_000,
            known: Known::States,
            screen: crate::states::Screen::On(Some(T + 1_000)),
            // The screen was off for a minute before it came on: the first second falls in that window.
            screen_off: Some(T - 59_000),
            intervals: vec![
                Interval {
                    uid: UID,
                    from: T,
                    until: T + 1_000,
                    state: State::InUse,
                },
                Interval {
                    uid: UID,
                    from: T + 1_000,
                    until: T + 2_000,
                    state: State::Notification,
                },
            ],
            services: Vec::new(),
        });
        shared.tell(&Told {
            from: T + 3_000,
            until: T + 3_000,
            known: Known::NoAccess,
            screen: crate::states::Screen::Off,
            screen_off: None,
            intervals: Vec::new(),
            services: Vec::new(),
        });
        let snapshot = shared.now_view(T + 4_000);
        let all = bytes_of(&snapshot, Some(UID));
        assert_eq!(
            (all[0][1], all[0][2], all[0][3], all[0][4]),
            ([100, 0], [200, 0], [300, 0], [400, 1_000])
        );
        assert_eq!(all[2][1], [0, 0], "before the screen came on");
        assert_eq!(all[3][1], [100, 0], "while the screen was off");
        assert_eq!(snapshot.off, Some((T - 59_000, Some(T + 1_000))));
        assert_eq!(bytes_of(&snapshot, None)[0][0], [50, 0]);
        assert_eq!(bytes_of(&snapshot, None)[0][8], [50, 0], "no app");
        let mut text = String::from(
            "# The network part's live view: one snapshot as the engine writes it (core/net/src/snapshot.rs,\n\
             # version 11), in hex. Written by the engine's test the_kotlin_sides_snapshot_fixture_is_what_the_engine_writes\n\
             # (core/net/src/engine/now.rs), which fails when the engine writes otherwise; run it with\n\
             # DATAPAVAN_WRITE_FIXTURE=1 to write it anew. Read by SnapshotTest. Not edited by hand.\n",
        );
        for line in crate::snapshot::encode(&snapshot).chunks(48) {
            text.extend(line.iter().map(|b| format!("{b:02x}")));
            text.push('\n');
        }
        if std::env::var_os("DATAPAVAN_WRITE_FIXTURE").is_some() {
            if let Some(folder) = std::path::Path::new(FIXTURE).parent() {
                std::fs::create_dir_all(folder)?;
            }
            std::fs::write(FIXTURE, &text)?;
        }
        let kept = std::fs::read_to_string(FIXTURE)?;
        assert!(
            kept == text,
            "{FIXTURE} is not what the engine writes: run this test with DATAPAVAN_WRITE_FIXTURE=1, then \
             the Kotlin side's SnapshotTest"
        );
        Ok(())
    }

    /// A flow of the app `uid` through a SOCKS5 proxy at `203.0.113.n:1080`, named `proxy-n.example.net` by DNS: an
    /// app's own proxy's first hop in full, as "Now" shows it while the switch is off, with no destination.
    fn through_proxy(id: u64, uid: u32, n: u8) -> Flow {
        let name = format!("proxy-{n}.example.net");
        Flow {
            destination: SocketAddr::from(([203, 0, 113, n], 1080)),
            name: Some(name.clone()),
            named_by: NamedBy::Dns,
            proxy: Some(Box::new(crate::engine::Proxied {
                kind: crate::proxies::Kind::Socks5,
                setting: false,
                password: true,
                outside_maker: false,
                asked: None,
                proxy_name: Some(name),
                organisation: None,
                cover: None,
                left_out: false,
                trackers: Vec::new(),
                local: false,
                unsure: false,
            })),
            ..flow(id, Some(uid))
        }
    }

    fn recorded(shared: &Shared, flow: Flow) -> Arc<super::super::logbook::FlowBytes> {
        let Some(bytes) = shared.record(flow) else {
            unreachable!("an open flow is live")
        };
        bytes
    }

    /// Whether a place's flow has the log's left-out shape: an own proxy's kind, and no address or name.
    fn stripped(flow: &Flow) -> bool {
        flow.destination.ip().is_unspecified()
            && flow.name.is_none()
            && flow
                .proxy
                .as_ref()
                .is_some_and(|p| p.left_out && p.proxy_name.is_none())
    }

    /// The places of the app `uid` as the counts hold them, read with no view, which sweeps.
    fn counted_places(shared: &Shared, uid: u32) -> Vec<Flow> {
        lock(&shared.activity)
            .counts
            .apps
            .get(&Some(uid))
            .map(|app| app.places.iter().map(|p| p.flow.clone()).collect())
            .unwrap_or_default()
    }

    /// The places of the app `uid` in the view at `now`, which sweeps first.
    fn shown_places(shared: &Shared, uid: u32, now: u64) -> Vec<PlaceNow> {
        shared
            .now_view(now)
            .apps
            .into_iter()
            .find(|app| app.uid == Some(uid))
            .map(|app| app.places)
            .unwrap_or_default()
    }

    /// A reading from `from` to `until` with the screen on since `since`: `UID` in use throughout.
    fn on_since(from: u64, until: u64, since: u64) -> Told {
        let mut reading = told(from, until, &[(from, until, State::InUse)]);
        reading.screen = crate::states::Screen::On(Some(since));
        reading
    }

    /// One first hop placed in "Now" with the screen on since `screen_on`, and its flow ended: the shared state
    /// and its clock.
    fn ended_first_hop(screen_on: u64) -> (Shared, Arc<super::super::clock::ManualClock>) {
        let (shared, clock, _) = telling_at(T);
        let bytes = recorded(&shared, through_proxy(1, UID, 5));
        up_at(&shared, &clock, &bytes, 500, 10);
        clock.set(T + 1_500);
        shared.tell(&on_since(T, T + 1_000, screen_on));
        assert!(own_first_hop(
            &shown_places(&shared, UID, T + 1_500)[0].flow
        ));
        shared.finish(1);
        (shared, clock)
    }

    /// Test 11 (W1, W4, W5): a first hop stays in full until ten minutes after its connection ends, by the time
    /// since the phone started; then it is stripped, merged into the app's stripped place of the same kind and
    /// facts with the bytes of both in every window, and its address's organisation leaves the view's memory.
    #[test]
    fn a_first_hop_is_shown_in_full_for_ten_minutes_after_its_connection_ends() {
        let (shared, clock, _) = telling_at(T);
        let one = recorded(&shared, through_proxy(1, UID, 5));
        let two = recorded(&shared, through_proxy(2, UID, 6));
        up_at(&shared, &clock, &one, 500, 10);
        up_at(&shared, &clock, &two, 600, 20);
        clock.set(T + 1_500);
        shared.tell(&on_since(T, T + 1_000, T));
        assert_eq!(shown_places(&shared, UID, T + 1_500).len(), 2);
        let first: std::net::IpAddr = [203, 0, 113, 5].into();
        assert!(
            lock(&shared.activity)
                .counts
                .organisations
                .contains_key(&first)
        );
        shared.finish(1);
        shared.finish(2);
        let shown = u64::try_from(SHOWN.as_millis()).unwrap_or(u64::MAX);
        clock.pass(shown - 1_000);
        let places = shown_places(&shared, UID, clock.wall_ms());
        assert!(
            places.len() == 2 && places.iter().all(|p| own_first_hop(&p.flow)),
            "9 min 59 s after: {places:?}"
        );
        clock.pass(1_000);
        let places = shown_places(&shared, UID, clock.wall_ms());
        assert_eq!(places.len(), 1, "merged: {places:?}");
        assert!(stripped(&places[0].flow), "{places:?}");
        assert_eq!(
            (places[0].bytes[1], places[0].bytes[2]),
            ([30, 0], [30, 0]),
            "the hour's and the screen-on's bytes of both"
        );
        let counted = counted_places(&shared, UID);
        assert!(counted.len() == 1 && stripped(&counted[0]));
        let organisations = &lock(&shared.activity).counts.organisations;
        assert!(
            !organisations.contains_key(&first)
                && !organisations.contains_key(&std::net::IpAddr::from([203, 0, 113, 6]))
        );
    }

    /// Test 12 (W3): a quiet flow keeps its first hop in full while it is open, however long, and for ten minutes
    /// after it ends.
    #[test]
    fn a_quiet_open_flow_keeps_its_first_hop_in_full() {
        let (shared, clock, _) = telling_at(T);
        let bytes = recorded(&shared, through_proxy(1, UID, 5));
        up_at(&shared, &clock, &bytes, 500, 10);
        clock.set(T + 1_500);
        shared.tell(&on_since(T, T + 1_000, T));
        clock.pass(30 * MINUTE);
        assert!(
            own_first_hop(&shown_places(&shared, UID, clock.wall_ms())[0].flow),
            "open and quiet"
        );
        shared.finish(1);
        clock.pass(10 * MINUTE - 1_000);
        assert!(own_first_hop(
            &shown_places(&shared, UID, clock.wall_ms())[0].flow
        ));
        clock.pass(1_000);
        assert!(stripped(
            &shown_places(&shared, UID, clock.wall_ms())[0].flow
        ));
    }

    /// The proxy record's unit B, R7 (audit-B 2): a plain request to Android's setting is an own proxy's first hop
    /// too, so the sweep keeps it in full while its connection is open, however long, and for ten minutes after.
    #[test]
    fn a_quiet_open_plain_request_to_the_setting_keeps_its_first_hop_in_full() {
        let (shared, clock, _) = telling_at(T);
        let mut flow = through_proxy(1, UID, 5);
        if let Some(proxy) = flow.proxy.as_deref_mut() {
            proxy.kind = crate::proxies::Kind::Forward;
            proxy.setting = true;
        }
        let bytes = recorded(&shared, flow);
        up_at(&shared, &clock, &bytes, 500, 10);
        clock.set(T + 1_500);
        shared.tell(&on_since(T, T + 1_000, T));
        clock.pass(30 * MINUTE);
        assert!(
            own_first_hop(&shown_places(&shared, UID, clock.wall_ms())[0].flow),
            "open and quiet"
        );
        shared.finish(1);
        clock.pass(10 * MINUTE - 1_000);
        assert!(own_first_hop(
            &shown_places(&shared, UID, clock.wall_ms())[0].flow
        ));
        clock.pass(1_000);
        assert!(stripped(
            &shown_places(&shared, UID, clock.wall_ms())[0].flow
        ));
    }

    /// Test 13 (W9): with no view across a sleep, the next reading of the states strips what is due, in memory.
    #[test]
    fn a_reading_strips_a_first_hop_past_its_window_with_no_view() {
        let (shared, clock) = ended_first_hop(T);
        clock.pass(11 * MINUTE);
        shared.tell(&on_since(T + 1_000, clock.wall_ms(), T));
        let counted = counted_places(&shared, UID);
        assert!(counted.len() == 1 && stripped(&counted[0]), "{counted:?}");
        assert!(stripped(
            &shown_places(&shared, UID, clock.wall_ms())[0].flow
        ));
    }

    /// Test 14 (W2): the window runs on the time since the phone started, not on the wall clock: set forward a day,
    /// the place stays in full until ten minutes after the end; set back an hour, it is stripped ten minutes after.
    /// The screen came on before the flow, so that its window keeps the place through either.
    #[test]
    fn the_window_runs_on_the_boot_clock() {
        let (shared, clock) = ended_first_hop(T - 2 * 60 * MINUTE);
        clock.set(T + 24 * 60 * MINUTE);
        assert!(
            own_first_hop(&shown_places(&shared, UID, clock.wall_ms())[0].flow),
            "a day ahead"
        );
        clock.pass(10 * MINUTE - 2_000);
        assert!(own_first_hop(
            &shown_places(&shared, UID, clock.wall_ms())[0].flow
        ));
        clock.pass(2_000);
        assert!(stripped(
            &shown_places(&shared, UID, clock.wall_ms())[0].flow
        ));
        let (shared, clock) = ended_first_hop(T - 2 * 60 * MINUTE);
        clock.set(T - 60 * MINUTE);
        assert!(own_first_hop(&counted_places(&shared, UID)[0]));
        assert!(
            own_first_hop(&shown_places(&shared, UID, clock.wall_ms())[0].flow),
            "an hour back"
        );
        clock.pass(11 * MINUTE);
        assert!(stripped(
            &shown_places(&shared, UID, clock.wall_ms())[0].flow
        ));
    }

    /// Test 15 (W6): a segment held for its states, of a flow that ended, is stripped once its window ends: the
    /// view's place of its seconds not told yet, and the record the log gets.
    #[test]
    fn a_held_segment_past_its_window_is_stripped() {
        let (shared, clock, _) = telling_at(T);
        let bytes = recorded(&shared, through_proxy(1, UID, 5));
        up_at(&shared, &clock, &bytes, 500, 10);
        shared.finish(1);
        assert!(
            own_first_hop(&shown_places(&shared, UID, T + 1_000)[0].flow),
            "not told yet, in full"
        );
        clock.pass(11 * MINUTE);
        let places = shown_places(&shared, UID, clock.wall_ms());
        assert!(places.len() == 1 && stripped(&places[0].flow), "{places:?}");
        shared.flush();
        let written: Vec<_> = taken(&shared)
            .into_iter()
            .filter_map(|r| match r {
                crate::log::Record::Segment { flow, .. } if flow.id == 1 => Some(flow),
                _ => None,
            })
            .collect();
        assert!(
            !written.is_empty() && written.iter().all(stripped),
            "{written:?}"
        );
    }

    /// Test 16 (W10): a boot clock that cannot be read, at its largest value, overflows nothing: the end is not
    /// noted, and the sweep strips what is due.
    #[test]
    fn a_failed_boot_reading_notes_no_end_and_strips() {
        let (shared, clock, _) = telling_at(T);
        let bytes = recorded(&shared, through_proxy(1, UID, 5));
        up_at(&shared, &clock, &bytes, 500, 10);
        clock.set(T + 1_500);
        shared.tell(&on_since(T, T + 1_000, T));
        clock.fail_boot();
        shared.finish(1);
        assert!(
            lock(&shared.activity).counts.ended.is_empty(),
            "no end noted"
        );
        assert!(stripped(&shown_places(&shared, UID, T + 2_000)[0].flow));
        shared.tell(&on_since(T + 1_000, T + 2_000, T));
    }

    /// Test 17 (W7): with the switch on, nothing expires: twenty minutes after the end, the place is in full.
    #[test]
    fn with_the_switch_on_a_first_hop_never_expires() {
        let (shared, clock, _) = telling_at(T);
        shared.tunnels.set(&crate::engine::TunnelSetting {
            log_destinations: true,
            ..crate::engine::TunnelSetting::default()
        });
        let bytes = recorded(&shared, through_proxy(1, UID, 5));
        up_at(&shared, &clock, &bytes, 500, 10);
        clock.set(T + 1_500);
        shared.tell(&on_since(T, T + 1_000, T));
        shared.finish(1);
        clock.pass(20 * MINUTE);
        let places = shown_places(&shared, UID, clock.wall_ms());
        assert!(
            own_first_hop(&places[0].flow) && !places[0].shown_only,
            "{places:?}"
        );
        assert!(own_first_hop(&counted_places(&shared, UID)[0]));
    }

    /// Test 20 (B1): one app's flood of other destinations does not push its own proxy's first hop out: an
    /// ordinary place gives way instead, its oldest.
    #[test]
    fn one_apps_flood_does_not_push_its_first_hop_out() {
        let mut counts = Counts::default();
        let hop = through_proxy(0, UID, 5);
        counts.count(Some(UID), 1_000, [1, 0, 0, 0], BACKGROUND, Seen::Flow(&hop));
        for i in 1..=PLACES_PER_APP as u64 {
            let place = Flow {
                name: Some(format!("{i}.example")),
                ..flow(i, Some(UID))
            };
            counts.count(
                Some(UID),
                1_000 + i,
                [1, 0, 0, 0],
                BACKGROUND,
                Seen::Flow(&place),
            );
        }
        let app = &counts.apps[&Some(UID)];
        assert_eq!(app.places.len(), PLACES_PER_APP);
        assert!(
            app.places.iter().any(|p| own_first_hop(&p.flow)),
            "the first hop stays"
        );
        assert!(
            !app.places
                .iter()
                .any(|p| p.flow.name.as_deref() == Some("1.example")),
            "the oldest ordinary place went"
        );
    }

    /// Test 21 (B2): all apps' flood, 17 apps of 128 places each, does not push the first app's own proxy's first
    /// hop out past the bound of all places.
    #[test]
    fn all_apps_flood_does_not_push_a_first_hop_out() {
        let mut counts = Counts::default();
        let hop = through_proxy(0, 0, 5);
        counts.count(Some(0), 1_000, [1, 0, 0, 0], BACKGROUND, Seen::Flow(&hop));
        let mut second = 2_000;
        for uid in 0..17u32 {
            for i in u64::from(uid == 0)..PLACES_PER_APP as u64 {
                let place = Flow {
                    name: Some(format!("{i}.app{uid}.example")),
                    ..flow(i, Some(uid))
                };
                counts.count(
                    Some(uid),
                    second,
                    [1, 0, 0, 0],
                    BACKGROUND,
                    Seen::Flow(&place),
                );
                second += 1;
            }
        }
        assert_eq!(counts.places, PLACES);
        assert!(
            counts.apps[&Some(0)]
                .places
                .iter()
                .any(|p| own_first_hop(&p.flow))
        );
    }

    /// Test 22 (B3, B4): the view under construction gives first hops a cap of their own beside the app's other
    /// places: a first hop not placed yet shows beside 128 places, and of 129 first hops 128 show, the 128 others
    /// staying.
    #[test]
    fn first_hops_have_a_cap_of_their_own_in_the_view() {
        let (shared, clock, _) = telling_at(T);
        {
            let mut activity = lock(&shared.activity);
            for i in 0..PLACES_PER_APP as u64 {
                let place = Flow {
                    name: Some(format!("{i}.example")),
                    ..flow(1_000 + i, Some(UID))
                };
                activity.counts.count(
                    Some(UID),
                    T / 1000,
                    [1, 0, 0, 0],
                    BACKGROUND,
                    Seen::Flow(&place),
                );
            }
        }
        let bytes = recorded(&shared, through_proxy(1, UID, 1));
        up_at(&shared, &clock, &bytes, 500, 10);
        let places = shown_places(&shared, UID, T + 1_000);
        assert_eq!(places.len(), PLACES_PER_APP + 1);
        assert!(places.iter().any(|p| own_first_hop(&p.flow)));
        for n in 2..=u8::try_from(PLACES_PER_APP + 1).unwrap_or(u8::MAX) {
            let bytes = recorded(&shared, through_proxy(u64::from(n), UID, n));
            up_at(&shared, &clock, &bytes, 600, 10);
        }
        let places = shown_places(&shared, UID, T + 1_000);
        let hops = places.iter().filter(|p| own_first_hop(&p.flow)).count();
        assert_eq!(
            (hops, places.len() - hops),
            (PLACES_PER_APP, PLACES_PER_APP)
        );
    }

    /// Test 26 (BK): while a first hop is not kept, the next sweep sets back to its first hop whatever still holds
    /// where an app asked its proxy to go: a place made so directly, and a live flow, then `unkept`.
    #[test]
    fn the_sweep_sets_back_what_still_holds_a_destination() {
        let (shared, clock, _) = telling_at(T);
        let hop = through_proxy(1, UID, 5);
        let asked = Flow {
            name: Some("example.org".into()),
            named_by: NamedBy::Proxy,
            proxy: hop.proxy.clone().map(|p| {
                Box::new(crate::engine::Proxied {
                    asked: Some((crate::proxies::Asked::Name("example.org".into()), 443)),
                    ..*p
                })
            }),
            ..hop
        };
        lock(&shared.activity).counts.count(
            Some(UID),
            T / 1000,
            [10, 0, 0, 0],
            IN_USE,
            Seen::Flow(&asked),
        );
        let bytes = recorded(
            &shared,
            Flow {
                id: 2,
                ..asked.clone()
            },
        );
        up_at(&shared, &clock, &bytes, 500, 10);
        let places = shown_places(&shared, UID, T + 1_000);
        assert!(
            places.len() == 1
                && !holds_destination(&places[0].flow)
                && places[0].flow.name.as_deref() == Some("proxy-5.example.net"),
            "{places:?}"
        );
        let live = lock(&shared.live);
        assert!(!holds_destination(&live[&2].flow) && live[&2].unkept);
    }

    /// Test 27 (P1): clearing the live view, as ADR 0047's profile does at each screen-off, forgets every first hop
    /// shown in full, their organisations and the table of ends; a held segment's seconds from before the clear
    /// stay out; an open flow's next bytes show its first hop again, as this screen-on's.
    #[test]
    fn clearing_the_live_view_forgets_every_full_first_hop() {
        let (shared, clock, _) = telling_at(T);
        let ended = recorded(&shared, through_proxy(1, UID, 5));
        let open = recorded(&shared, through_proxy(2, UID, 6));
        let held = recorded(&shared, through_proxy(3, UID, 7));
        up_at(&shared, &clock, &ended, 500, 10);
        up_at(&shared, &clock, &open, 500, 10);
        clock.set(T + 1_500);
        shared.tell(&on_since(T, T + 1_000, T));
        up_at(&shared, &clock, &held, 1_600, 30);
        shared.finish(1);
        shared.finish(3);
        assert_eq!(shown_places(&shared, UID, T + 2_000).len(), 3);
        {
            let activity = lock(&shared.activity);
            assert!(!activity.counts.ended.is_empty() && !activity.counts.organisations.is_empty());
        }
        lock(&shared.activity).counts.clear(T + 2_000);
        {
            let activity = lock(&shared.activity);
            assert!(activity.counts.ended.is_empty(), "no end");
            assert!(activity.counts.organisations.is_empty(), "no organisation");
            assert!(activity.counts.places_of(Some(UID)).is_empty(), "no place");
        }
        let snapshot = shared.now_view(T + 2_000);
        assert!(snapshot.apps.is_empty(), "{:?}", snapshot.apps);
        let encoded = crate::snapshot::encode(&snapshot);
        for n in [5, 6, 7] {
            assert!(!encoded.windows(4).any(|w| w == [203, 0, 113, n]), "{n}");
        }
        up_at(&shared, &clock, &open, 2_500, 40);
        let places = shown_places(&shared, UID, T + 3_000);
        assert!(
            places.len() == 1
                && places[0].flow.destination == SocketAddr::from(([203, 0, 113, 6], 1080))
                && own_first_hop(&places[0].flow),
            "{places:?}"
        );
    }

    /// Review A, engine, finding 5: a first hop's flow ended by `finish_all`, as the engine stops or hands over, has
    /// its end noted as one ended alone does: its place stays in full for ten minutes after, then is stripped.
    #[test]
    fn the_flows_finish_all_ends_keep_their_window() {
        for handing_over in [false, true] {
            let (shared, clock, _) = telling_at(T);
            let bytes = recorded(&shared, through_proxy(1, UID, 5));
            up_at(&shared, &clock, &bytes, 500, 10);
            clock.set(T + 1_500);
            shared.tell(&on_since(T, T + 1_000, T));
            shared
                .handing_over
                .store(handing_over, std::sync::atomic::Ordering::Relaxed);
            shared.finish_all();
            clock.pass(10 * MINUTE - 1_000);
            assert!(
                own_first_hop(&shown_places(&shared, UID, clock.wall_ms())[0].flow),
                "{handing_over}: 9 min 59 s after"
            );
            clock.pass(1_000);
            assert!(stripped(
                &shown_places(&shared, UID, clock.wall_ms())[0].flow
            ));
        }
    }
}
