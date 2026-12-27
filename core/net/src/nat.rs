//! The table of rewritten TCP connections (ADR 0012): each connection an app opens through the
//! tunnel gets a fake port, so that Android's own TCP stack can terminate it at the engine's
//! listener as if it came from the fake peer `FAKE:port`, and the answers can be rewritten back.

use std::collections::hash_map::RandomState;
use std::collections::{HashMap, HashSet, VecDeque};
use std::hash::BuildHasher;
use std::net::SocketAddr;
use std::time::{Duration, Instant};

/// The first fake port handed out by default.
pub const FIRST_PORT: u16 = 10_000;
/// The last fake port handed out by default.
pub const LAST_PORT: u16 = 60_000;

/// A connection that Android's stack never handed to the engine's relay, silent this long, is forgotten.
/// One it handed over is the relay's: only the relay forgets it, when the connection ends (an app's push
/// connection can be silent for half an hour, and RFC 5382 asks a NAT to keep an established one for
/// at least two hours and four minutes). The clock is time awake (`Instant`), as for every limit about
/// the network.
pub const TCP_IDLE: Duration = Duration::from_secs(600);

/// A fake port freed is not handed out again for this long: Android's stack may still hold the old
/// connection from it in `TIME_WAIT` (60 s on Linux), which a new SYN from the same port would meet.
pub const PORT_COOLING: Duration = Duration::from_secs(60);

/// Ports drawn at random before the table is searched in order: only a crowded table gets that far.
const DRAWS: usize = 32;

/// The engine's listener a connection's SYN was rewritten to (ADR 0044, unit 12b): its port, and its
/// generation, how many times a listener of that IP version had stopped listening before it was bound.
/// A listener that stopped listening, as after Android's netd destroyed the sockets on the tunnel's
/// address, is bound anew on a new port, and its old port may be another app's then. A connection the
/// relay holds is the engine's on its port for good, since the engine's own socket holds
/// its ends there; one not yet relayed is the engine's only while its listener is the one now.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub struct Listener {
    /// The listener's port; 0 while none listens.
    pub port: u16,
    /// How many listeners of its IP version stopped listening before it was bound.
    pub generation: u32,
}

/// A connection's fake port with the number of its entry: what a task that waits for the connection keeps, so that it
/// never touches the entry of another connection the port was handed to meanwhile.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Ticket {
    /// The fake port.
    pub port: u16,
    /// The entry's number, given once.
    pub serial: u64,
}

/// By which way a connection was sent.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Way {
    /// From the phone itself, the network's own proxy included.
    Direct,
    /// Through the user's tool.
    Tool,
    /// Through the `WireGuard` tunnel of this number.
    Tunnel(u32),
    /// Nowhere: refused.
    Nowhere,
}

/// Whose a connection is, as Android named its app, and by which way it was sent.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Owned {
    /// The app, or none Android could name.
    pub uid: Option<u32>,
    /// Its way.
    pub way: Way,
}

/// One rewritten TCP connection.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
#[allow(clippy::struct_excessive_bools)]
pub struct Entry {
    /// The app's end of the connection.
    pub app: SocketAddr,
    /// Where the app connects to.
    pub destination: SocketAddr,
    /// When a packet of the connection last passed.
    pub seen: Instant,
    /// Whether the real server accepted. Until then the app's SYN is held: the app's socket must
    /// still exist when Android is asked whose it is, and a refused server must look refused.
    pub open: bool,
    /// Whether Android's stack handed the connection to the relay, which then alone forgets it.
    pub relayed: bool,
    /// The engine's listener its SYN was rewritten to, once its server accepted (port 0 until then).
    pub listener: Listener,
    /// The first sequence number of the SYN that began it: a SYN on the same two ends with another one is another
    /// socket's (ADR 0044, "A port an app lets go").
    pub first: u32,
    /// The entry's number, given once ([`Ticket`]).
    pub serial: u64,
    /// Whether its relay is over, or its app's end was reset, and only its last segments still pass: any SYN is another
    /// connection's from then on.
    pub ended: bool,
    /// Whether Android is asked about a new SYN on its ends now.
    pub judging: bool,
    /// Whose it is, once its server accepted.
    pub owned: Option<Owned>,
    /// The next number the app expects of its server's end, by the last segment that said so.
    pub expects: Option<u32>,
    /// The number after the last that its server's end, which is the engine's own socket, was seen to send.
    pub sent: Option<u32>,
    /// Whether a reset passed, either way: nothing is sent again after it.
    pub reset: bool,
    /// Whether it broke off, and its app is yet to be told ([`Nat::broken`]).
    pub broken: bool,
    /// Whether its app reset it: that one knows already, and is not told.
    pub knows: bool,
}

/// How a packet from an app fits the table.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Lookup {
    /// A new connection: its fake port was just handed out, and its SYN must be held.
    New(Ticket),
    /// A known connection whose server has accepted.
    Open {
        /// Its fake port.
        port: u16,
        /// The listener its SYN was rewritten to.
        to: Listener,
        /// Whether Android's stack handed it to the relay.
        relayed: bool,
    },
    /// A known connection still waiting for its server: the app sent its SYN again. Or a new SYN while Android is asked
    /// about one before it on the same ends: its app sends it again.
    Waiting,
    /// Another socket's SYN on the ends of a connection whose server has accepted, or whose relay is over: Android says
    /// whose the ends are now ([`Nat::judged`]), and until then that connection stays as it is.
    Another(Ticket),
    /// Not a SYN, and not a known connection.
    Unknown,
    /// No fake port is free.
    Full,
}

/// What Android's answer about another socket's SYN makes of the connection on its ends ([`Nat::judged`]).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Judged {
    /// The connection ended meanwhile.
    Gone,
    /// The ends are the same app's, by the same way: the connection stays, and the SYN goes on in it.
    Same {
        /// The listener it was rewritten to.
        to: Listener,
        /// Whether the relay had it.
        relayed: bool,
    },
    /// They are another app's, or go another way: the connection is to end, and the SYN begins one of its own.
    Another {
        /// Whether the relay had it.
        relayed: bool,
    },
}

/// The table, by fake port and by the app's side.
///
/// Fake ports are drawn at random, so that the next one cannot be guessed: an app that could guess it
/// might race the real connection to the engine's listener (which now also refuses any connection that
/// does not come from the fake address).
#[derive(Debug)]
pub struct Nat {
    by_fake: HashMap<u16, Entry>,
    by_app: HashMap<(SocketAddr, SocketAddr), u16>,
    /// The ports handed out, `first..=last`.
    first: u16,
    last: u16,
    /// Ports freed lately, oldest first, each with when it may be handed out again.
    cooling: VecDeque<(Instant, u16)>,
    cooling_set: HashSet<u16>,
    /// [`TCP_IDLE`] and [`PORT_COOLING`] unless the engine's limits say otherwise.
    idle: Duration,
    cooling_for: Duration,
    /// A keyed hash with keys drawn from the system, and how many draws it made.
    random: RandomState,
    draws: u64,
    /// The number of the last entry made.
    serials: u64,
}

impl Default for Nat {
    fn default() -> Self {
        Self::with_ports(FIRST_PORT, LAST_PORT)
    }
}

impl Nat {
    /// A table with the engine's limits: its fake ports, how long an unrelayed connection may be
    /// silent, and how long a freed port cools.
    #[must_use]
    pub fn with_limits(limits: &crate::engine::Limits) -> Self {
        Self {
            idle: limits.tcp_idle,
            cooling_for: limits.port_cooling,
            ..Self::with_ports(limits.first_port, limits.last_port)
        }
    }

    /// A table that hands out the fake ports `first..=last`.
    #[must_use]
    pub fn with_ports(first: u16, last: u16) -> Self {
        Self {
            by_fake: crate::map(),
            by_app: crate::map(),
            first,
            last: last.max(first),
            cooling: VecDeque::new(),
            cooling_set: crate::set(),
            idle: TCP_IDLE,
            cooling_for: PORT_COOLING,
            random: crate::keys(),
            draws: 0,
            serials: 0,
        }
    }

    /// Finds the connection of a packet from `app` to `destination`, or makes one for a SYN, whose first sequence
    /// number is `syn`.
    ///
    /// A SYN with the number of the one that began the connection is that one sent again. One with another number is
    /// another socket's: Linux makes the number from a keyed hash of the two ends and a clock of 64 ns, so that two
    /// sockets one after the other on the same ends never have the same but by a chance of one in 2^32. Most often the
    /// socket that began the connection is gone, and its port was handed to another app. Not always: its app may be
    /// alive, and the SYN another socket's on the same ends. So:
    /// - a connection still waiting for its server gives way at once: its app has nothing of it yet;
    /// - one whose server has accepted, or whose relay is over, stays until Android has said whose the ends are;
    /// - one the relay holds is the engine's own socket's to answer: the kernel resets one whose app is gone.
    pub fn lookup(
        &mut self,
        app: SocketAddr,
        destination: SocketAddr,
        syn: Option<u32>,
        now: Instant,
    ) -> Lookup {
        if let Some(&port) = self.by_app.get(&(app, destination)) {
            let Some(entry) = self.by_fake.get_mut(&port) else {
                return Lookup::Unknown;
            };
            if entry.broken && syn.is_none() {
                self.remove(port, now);
                return Lookup::Unknown;
            }
            let relaying = entry.relayed && !entry.ended;
            if relaying || syn.is_none_or(|first| first == entry.first && !entry.ended) {
                entry.seen = now;
                return if entry.open {
                    Lookup::Open {
                        port,
                        to: entry.listener,
                        relayed: entry.relayed,
                    }
                } else {
                    Lookup::Waiting
                };
            }
            if entry.open {
                if std::mem::replace(&mut entry.judging, true) {
                    return Lookup::Waiting;
                }
                let serial = entry.serial;
                return Lookup::Another(Ticket { port, serial });
            }
            // Its port is free at once: its SYN never reached Android's stack.
            self.forget(port);
        }
        let Some(first) = syn else {
            return Lookup::Unknown;
        };
        self.cool(now);
        let span = u32::from(self.last - self.first) + 1;
        // Ports drawn at random; in a crowded table, then every port in order from the last one drawn.
        let mut start = 0;
        for _ in 0..DRAWS {
            start = self.draw() % span;
            if let Some(port) = self.free(start) {
                return self.hand_out(port, (app, destination), first, now);
            }
        }
        for offset in 1..span {
            if let Some(port) = self.free((start + offset) % span) {
                return self.hand_out(port, (app, destination), first, now);
            }
        }
        Lookup::Full
    }

    /// The port at `offset` from the first, if it is neither taken nor cooling.
    fn free(&self, offset: u32) -> Option<u16> {
        let port = self.first.checked_add(u16::try_from(offset).ok()?)?;
        (!self.by_fake.contains_key(&port) && !self.cooling_set.contains(&port)).then_some(port)
    }

    fn hand_out(
        &mut self,
        port: u16,
        (app, destination): (SocketAddr, SocketAddr),
        first: u32,
        now: Instant,
    ) -> Lookup {
        self.serials += 1;
        let serial = self.serials;
        self.by_fake.insert(
            port,
            Entry {
                app,
                destination,
                seen: now,
                open: false,
                relayed: false,
                listener: Listener::default(),
                first,
                serial,
                ended: false,
                judging: false,
                owned: None,
                expects: None,
                sent: None,
                reset: false,
                broken: false,
                knows: false,
            },
        );
        self.by_app.insert((app, destination), port);
        Lookup::New(Ticket { port, serial })
    }

    /// Whether a connection is on these ends now.
    #[must_use]
    pub fn taken(&self, app: SocketAddr, destination: SocketAddr) -> bool {
        self.by_app.contains_key(&(app, destination))
    }

    /// Whether the entry of `ticket` is still that connection's: no other took its port or its ends.
    #[must_use]
    pub fn holds(&self, ticket: Ticket) -> bool {
        self.by_fake
            .get(&ticket.port)
            .is_some_and(|entry| entry.serial == ticket.serial)
    }

    /// The entry of `ticket`, if it is still that connection's.
    fn held(&mut self, ticket: Ticket) -> Option<&mut Entry> {
        self.by_fake
            .get_mut(&ticket.port)
            .filter(|entry| entry.serial == ticket.serial)
    }

    /// What Android's answer about another socket's SYN makes of the connection of `ticket`: `now` says whose its ends
    /// are, and which way that app goes. Where it is the same app's by the same way, the connection stays: its app may
    /// be alive, and the SYN another socket's. Any other answer, no app among them, says that the app it was opened for
    /// holds the ends no more.
    pub fn judged(&mut self, ticket: Ticket, now: Owned) -> Judged {
        let Some(entry) = self.held(ticket) else {
            return Judged::Gone;
        };
        entry.judging = false;
        let relayed = entry.relayed;
        if entry.owned == Some(now) {
            let to = entry.listener;
            Judged::Same { to, relayed }
        } else {
            Judged::Another { relayed }
        }
    }

    /// The question about another socket's SYN on the ends of the connection of `ticket` was not put: the next such SYN may
    /// ask.
    pub fn unasked(&mut self, ticket: Ticket) {
        if let Some(entry) = self.held(ticket) {
            entry.judging = false;
        }
    }

    /// Whether a reset an app sent, with no acknowledgement and the sequence number `sequence`, says that the socket that
    /// began the connection behind the fake port `port` was gone before the relay had it: a kernel with no socket on the
    /// ends answers the listener's SYN-ACK so, numbered by what that acknowledged, one past the SYN. An app's own reset
    /// acknowledges, and comes behind what the app sent, which the relay must still read; a kernel's answer to a later
    /// segment has no acknowledgement either, but another number.
    #[must_use]
    pub fn left_unopened(&self, port: u16, sequence: u32) -> bool {
        self.by_fake.get(&port).is_some_and(|entry| {
            entry.open && !entry.relayed && sequence == entry.first.wrapping_add(1)
        })
    }

    /// A number no one outside the engine can foresee: the keyed hash of a counter.
    fn draw(&mut self) -> u32 {
        self.draws = self.draws.wrapping_add(1);
        u32::try_from(self.random.hash_one(self.draws) >> 32).unwrap_or(0)
    }

    /// Lets the ports whose cooling is over be handed out again.
    fn cool(&mut self, now: Instant) {
        while let Some(&(until, port)) = self.cooling.front() {
            if until > now {
                break;
            }
            self.cooling.pop_front();
            self.cooling_set.remove(&port);
        }
    }

    /// The connection behind a fake port, marking it as just seen.
    pub fn by_fake(&mut self, port: u16, now: Instant) -> Option<Entry> {
        let entry = self.by_fake.get_mut(&port)?;
        entry.seen = now;
        Some(*entry)
    }

    /// The connection behind a fake port, if a packet to it from the tunnel's address and the port
    /// `from` may be Android's answer to it: one from the port of the listener it was rewritten to.
    /// Whether that listener is still the engine's is the caller's to tell, and so is marking it as just
    /// seen (`Nat::seen`), which only a packet that passes does: one the caller drops must not keep the
    /// connection from the sweep.
    #[must_use]
    pub fn answered(&self, port: u16, from: u16) -> Option<Entry> {
        self.by_fake
            .get(&port)
            .filter(|e| e.open && e.listener.port == from)
            .copied()
    }

    /// Marks the connection behind a fake port as just seen.
    pub fn seen(&mut self, port: u16, now: Instant) {
        if let Some(entry) = self.by_fake.get_mut(&port) {
            entry.seen = now;
        }
    }

    /// Marks a connection's server as having accepted, its SYN as rewritten to `listener`, and whose it is: whether it
    /// was still there to mark.
    pub fn open(&mut self, ticket: Ticket, listener: Listener, owned: Owned) -> bool {
        let Some(entry) = self.held(ticket) else {
            return false;
        };
        entry.open = true;
        entry.listener = listener;
        entry.owned = Some(owned);
        true
    }

    /// Marks a connection as the relay's: the sweep leaves it alone from then on.
    pub fn relayed(&mut self, port: u16) {
        if let Some(entry) = self.by_fake.get_mut(&port) {
            entry.relayed = true;
        }
    }

    /// Marks a connection's relay as over: its last segments still pass, and any SYN on its ends is another
    /// connection's.
    pub fn ended(&mut self, ticket: Ticket) {
        if let Some(entry) = self.held(ticket) {
            entry.ended = true;
        }
    }

    /// An app's reset passed on the connection behind the fake port `port`: where the relay has it, it is as good as over.
    /// Said here and not left to the relay, whose task may run only after the next SYN came: a kernel that resets what the
    /// engine's socket answered its SYN with sends that SYN again at once.
    pub fn reset_by_app(&mut self, port: u16) {
        if let Some(entry) = self.by_fake.get_mut(&port) {
            entry.ended |= entry.relayed;
            entry.reset = true;
        }
    }

    /// The app acknowledged its server's end up to `number` on the connection behind the fake port `port`. An earlier number
    /// that comes later, as in a segment that was overtaken, says nothing.
    pub fn acknowledged(&mut self, port: u16, number: u32) {
        if let Some(entry) = self.by_fake.get_mut(&port)
            && entry
                .expects
                .is_none_or(|before| number.wrapping_sub(before) < 1 << 31)
        {
            entry.expects = Some(number);
        }
    }

    /// The app reset the connection behind the fake port `port`: however it ends, there is nothing to tell its app, and nothing on its way.
    pub fn app_reset(&mut self, port: u16) {
        if let Some(entry) = self.by_fake.get_mut(&port) {
            entry.reset = true;
            entry.knows = true;
        }
    }

    /// The engine's end of the connection behind the fake port `port` sent a segment that ends before `number`, or a `reset`.
    pub fn sent(&mut self, port: u16, number: u32, reset: bool) {
        if let Some(entry) = self.by_fake.get_mut(&port) {
            entry.reset |= reset;
            if !reset && entry.sent.is_none_or(|before| ahead(number, before)) {
                entry.sent = Some(number);
            }
        }
    }

    /// Whether something that the engine's sockets sent is on its way to an app: a kernel may send it again until the app
    /// acknowledges it. What an app's window has no room for was not sent, and nothing is after a reset or once the engine's
    /// end is gone.
    #[must_use]
    pub fn on_its_way(&self) -> bool {
        self.by_fake.values().any(|entry| {
            let waits = matches!((entry.sent, entry.expects), (Some(sent), Some(expects)) if ahead(sent, expects));
            waits && !entry.reset && !entry.broken
        })
    }

    /// The connection of `ticket` broke off: the next segment of the app's on it is of a connection the engine does not know.
    /// Gives the app's end, its server's, and the number just before the one the app was last seen to expect; `None` once
    /// that segment came, where the app reset the connection itself, or it never acknowledged anything.
    pub fn broken(&mut self, ticket: Ticket) -> Option<(SocketAddr, SocketAddr, u32)> {
        let entry = self.held(ticket)?;
        if entry.knows {
            return None;
        }
        entry.broken = true;
        Some((entry.app, entry.destination, entry.expects?.wrapping_sub(1)))
    }

    /// Forgets a connection; its port cools ([`PORT_COOLING`] by default) before it is handed out again.
    pub fn remove(&mut self, port: u16, now: Instant) {
        if self.forget(port) {
            self.cooling.push_back((now + self.cooling_for, port));
            self.cooling_set.insert(port);
        }
    }

    /// Forgets the connection behind `port`, and says whether there was one.
    fn forget(&mut self, port: u16) -> bool {
        let Some(entry) = self.by_fake.remove(&port) else {
            return false;
        };
        self.by_app.remove(&(entry.app, entry.destination));
        true
    }

    /// Forgets a connection that never reached Android's stack, whose port can be handed out again at
    /// once: no `TIME_WAIT` can hold it. Whether it was still there: another's entry on its port is left alone.
    pub fn release(&mut self, ticket: Ticket) -> bool {
        self.holds(ticket) && self.forget(ticket.port)
    }

    /// Forgets the connection of `ticket` if it is still there.
    pub fn remove_if(&mut self, ticket: Ticket, now: Instant) {
        if self.holds(ticket) {
            self.remove(ticket.port, now);
        }
    }

    /// Forgets connections not yet relayed and silent for longer than [`TCP_IDLE`] (by default); returns their
    /// fake ports.
    pub fn sweep(&mut self, now: Instant) -> Vec<u16> {
        let stale: Vec<u16> = self
            .by_fake
            .iter()
            .filter(|(_, e)| !e.relayed && now.duration_since(e.seen) > self.idle)
            .map(|(&p, _)| p)
            .collect();
        for &port in &stale {
            self.remove(port, now);
        }
        stale
    }

    /// How many connections the table holds.
    #[must_use]
    pub fn len(&self) -> usize {
        self.by_fake.len()
    }

    /// Whether the table is empty.
    #[must_use]
    pub fn is_empty(&self) -> bool {
        self.by_fake.is_empty()
    }
}

/// Whether the sequence number `number` comes after `before`.
fn ahead(number: u32, before: u32) -> bool {
    number != before && number.wrapping_sub(before) < 1 << 31
}

#[cfg(test)]
mod tests {
    use super::*;

    /// What the engine's end sent is on its way until the app has acknowledged all of it, also across the numbers' wrap; not once
    /// the connection was reset or broke off, nor before the app has acknowledged anything, whose window is not open yet.
    #[test]
    fn what_was_sent_is_on_its_way_until_it_is_acknowledged() {
        let new = || {
            let mut nat = Nat::default();
            let (app, server) = ends(40_000);
            let Lookup::New(ticket) = nat.lookup(app, server, Some(FIRST), Instant::now()) else {
                unreachable!("no port")
            };
            nat.sent(ticket.port, u32::MAX - 9, false);
            assert!(!nat.on_its_way(), "the listener's answer to the SYN");
            nat.acknowledged(ticket.port, u32::MAX - 9);
            assert!(!nat.on_its_way(), "nothing was sent");
            nat.sent(ticket.port, 20, false);
            assert!(nat.on_its_way());
            (nat, ticket)
        };
        let (mut nat, ticket) = new();
        // One sent again, and an acknowledgement of a part.
        nat.sent(ticket.port, u32::MAX, false);
        nat.acknowledged(ticket.port, 10);
        assert!(nat.on_its_way());
        nat.acknowledged(ticket.port, 20);
        assert!(!nat.on_its_way());
        let (mut nat, ticket) = new();
        nat.reset_by_app(ticket.port);
        assert!(!nat.on_its_way(), "the app reset it");
        let (mut nat, ticket) = new();
        nat.app_reset(ticket.port);
        assert!(!nat.on_its_way(), "the app reset it, and is not told");
        let (mut nat, ticket) = new();
        nat.sent(ticket.port, 20, true);
        assert!(!nat.on_its_way(), "the engine's end reset it");
        let (mut nat, ticket) = new();
        assert!(nat.broken(ticket).is_some());
        assert!(!nat.on_its_way(), "the engine's end is gone");
    }

    /// The first sequence number of the tests' SYNs, and another socket's.
    const FIRST: u32 = 1_000;
    const OTHER: u32 = 2_000;
    /// An app's connection that went directly, another app's through the tool.
    const DIRECT: Owned = Owned {
        uid: Some(10_400),
        way: Way::Direct,
    };
    const TOOL: Owned = Owned {
        uid: Some(10_300),
        way: Way::Tool,
    };
    const LISTENER: Listener = Listener {
        port: 4_000,
        generation: 1,
    };

    fn ends(port: u16) -> (SocketAddr, SocketAddr) {
        (
            SocketAddr::from(([10, 215, 173, 1], port)),
            SocketAddr::from(([93, 184, 216, 34], 443)),
        )
    }

    #[test]
    fn hands_out_a_port_per_connection_and_finds_it_again() {
        let mut nat = Nat::default();
        let now = Instant::now();
        let (app, server) = ends(40_000);
        assert_eq!(nat.lookup(app, server, None, now), Lookup::Unknown);
        let Lookup::New(ticket) = nat.lookup(app, server, Some(FIRST), now) else {
            unreachable!("no port")
        };
        let port = ticket.port;
        assert_eq!(nat.lookup(app, server, Some(FIRST), now), Lookup::Waiting);
        assert!(nat.open(ticket, LISTENER, DIRECT));
        assert_eq!(
            nat.lookup(app, server, None, now),
            Lookup::Open {
                port,
                to: LISTENER,
                relayed: false
            }
        );
        assert!(nat.answered(port, 4_000).is_some());
        assert_eq!(nat.answered(port, 4_001), None, "another listener's");
        assert_eq!(
            nat.by_fake(port, now).map(|e| (e.app, e.destination)),
            Some((app, server))
        );
        let (other, _) = ends(40_001);
        assert!(
            matches!(nat.lookup(other, server, Some(FIRST), now), Lookup::New(t) if t.port != port)
        );
        nat.remove(port, now);
        assert_eq!(nat.lookup(app, server, None, now), Lookup::Unknown);
    }

    /// What an app expects next is what its latest segment acknowledged, an overtaken one aside, also across the numbers'
    /// wrap; and once its connection broke off, its next segment is of none, for the connection's own ticket alone.
    #[test]
    fn a_connection_that_broke_off_is_known_until_its_app_speaks() {
        let mut nat = Nat::default();
        let now = Instant::now();
        let (app, server) = ends(40_000);
        let Lookup::New(ticket) = nat.lookup(app, server, Some(FIRST), now) else {
            unreachable!("no port")
        };
        for (number, expected) in [
            (u32::MAX - 10, u32::MAX - 10),
            (u32::MAX - 20, u32::MAX - 10),
            (5, 5),
            (u32::MAX, 5),
            (6, 6),
        ] {
            nat.acknowledged(ticket.port, number);
            assert_eq!(
                nat.held(ticket).and_then(|entry| entry.expects),
                Some(expected)
            );
        }
        let another = Ticket {
            serial: ticket.serial + 1,
            ..ticket
        };
        assert_eq!(nat.broken(another), None);
        assert!(matches!(
            nat.lookup(app, server, None, now),
            Lookup::Waiting
        ));
        // Once it broke off, the app's next segment is of no connection, and its next SYN is another one's as before.
        assert_eq!(nat.broken(ticket), Some((app, server, 5)));
        assert_eq!(nat.broken(ticket), Some((app, server, 5)), "not yet told");
        assert_eq!(nat.lookup(app, server, None, now), Lookup::Unknown);
        assert_eq!(nat.broken(ticket), None, "told");
        // One that its app reset is not asked about, and what comes of it late is of the connection still.
        let (other, server) = ends(40_001);
        let Lookup::New(ticket) = nat.lookup(other, server, Some(FIRST), now) else {
            unreachable!("no port")
        };
        nat.acknowledged(ticket.port, 5);
        nat.app_reset(ticket.port);
        assert_eq!(nat.broken(ticket), None, "its app knows");
        // The engine's end reset one: its app may not have heard of it, and is asked.
        let (third, server) = ends(40_002);
        let Lookup::New(heard) = nat.lookup(third, server, Some(FIRST), now) else {
            unreachable!("no port")
        };
        nat.acknowledged(heard.port, 5);
        nat.sent(heard.port, 9, true);
        assert_eq!(nat.broken(heard), Some((third, server, 4)));
        assert!(!matches!(
            nat.lookup(other, server, None, now),
            Lookup::Unknown
        ));
        assert!(matches!(
            nat.lookup(app, server, Some(OTHER), now),
            Lookup::New(_)
        ));
    }

    /// The next port cannot be told from the last: of 200 ports handed out in a row, far fewer than
    /// half follow the one before (in order, all would).
    #[test]
    fn hands_out_ports_at_random() {
        let mut nat = Nat::default();
        let now = Instant::now();
        let server = ends(0).1;
        let ports: Vec<u16> = (0..200)
            .filter_map(
                |i| match nat.lookup(ends(30_000 + i).0, server, Some(FIRST), now) {
                    Lookup::New(ticket) => Some(ticket.port),
                    _ => None,
                },
            )
            .collect();
        assert_eq!(ports.len(), 200);
        assert!(ports.iter().all(|p| (FIRST_PORT..=LAST_PORT).contains(p)));
        let next = ports
            .windows(2)
            .filter(|w| w[1] == w[0].wrapping_add(1))
            .count();
        assert!(next < 10, "{next} of 199 ports followed the one before");
    }

    /// A freed port is not handed out again until it has cooled, so that a new SYN does not meet the
    /// old connection's `TIME_WAIT` in Android's stack.
    #[test]
    fn a_freed_port_cools_before_it_is_handed_out_again() {
        let mut nat = Nat::with_ports(20_000, 20_001);
        let then = Instant::now();
        let server = ends(0).1;
        let Lookup::New(first) = nat.lookup(ends(40_000).0, server, Some(FIRST), then) else {
            unreachable!("no port")
        };
        let Lookup::New(second) = nat.lookup(ends(40_001).0, server, Some(FIRST), then) else {
            unreachable!("no port")
        };
        assert_ne!(first, second);
        nat.remove(first.port, then);
        let soon = then + Duration::from_secs(1);
        assert_eq!(
            nat.lookup(ends(40_002).0, server, Some(FIRST), soon),
            Lookup::Full
        );
        let later = then + PORT_COOLING;
        assert!(matches!(
            nat.lookup(ends(40_002).0, server, Some(FIRST), later),
            Lookup::New(ticket) if ticket.port == first.port
        ));
    }

    /// A connection the relay holds outlives any silence: a push connection's next message, half an
    /// hour later, must still reach the app. One never relayed is forgotten after [`TCP_IDLE`].
    #[test]
    fn keeps_a_relayed_connection_through_silence() {
        let mut nat = Nat::default();
        let then = Instant::now();
        let server = ends(0).1;
        let Lookup::New(relayed) = nat.lookup(ends(40_000).0, server, Some(FIRST), then) else {
            unreachable!("no port")
        };
        let Lookup::New(waiting) = nat.lookup(ends(40_001).0, server, Some(FIRST), then) else {
            unreachable!("no port")
        };
        nat.open(relayed, LISTENER, DIRECT);
        nat.relayed(relayed.port);
        let hours = then + Duration::from_hours(3);
        assert_eq!(nat.sweep(hours), vec![waiting.port]);
        assert!(nat.by_fake(relayed.port, hours).is_some());
        nat.remove_if(relayed, hours);
        assert!(nat.is_empty());
    }

    #[test]
    fn forgets_silent_connections() {
        let mut nat = Nat::default();
        let then = Instant::now();
        let (app, server) = ends(40_000);
        let Lookup::New(ticket) = nat.lookup(app, server, Some(FIRST), then) else {
            unreachable!("no port")
        };
        assert_eq!(nat.sweep(then + Duration::from_secs(1)), Vec::<u16>::new());
        assert_eq!(
            nat.sweep(then + TCP_IDLE + Duration::from_secs(1)),
            vec![ticket.port]
        );
        assert!(nat.is_empty());
    }

    /// Every port of the range is handed out, the last ones found in order once draws fail, and then
    /// the table says it is full.
    #[test]
    fn says_when_every_port_is_taken() {
        let mut nat = Nat::with_ports(30_000, 30_499);
        let now = Instant::now();
        let server = ends(0).1;
        let mut ports = HashSet::new();
        for i in 0..500 {
            let Lookup::New(ticket) = nat.lookup(ends(40_000 + i).0, server, Some(FIRST), now)
            else {
                unreachable!("connection {i} got no port")
            };
            ports.insert(ticket.port);
        }
        assert_eq!(ports.len(), 500);
        assert_eq!(
            nat.lookup(
                ends(1).0,
                SocketAddr::from(([1, 1, 1, 1], 443)),
                Some(FIRST),
                now
            ),
            Lookup::Full
        );
    }

    /// A table with one connection on the ends of [`ends`], as the first SYN left it, over IPv4 or IPv6.
    fn with_one(v4: bool) -> (Nat, Ticket, (SocketAddr, SocketAddr), Instant) {
        let (app, server) = if v4 {
            ends(40_000)
        } else {
            (
                SocketAddr::from(([0xfd00, 0, 0, 0, 0, 0, 0, 1], 40_000)),
                SocketAddr::from(([0x2001, 0xdb8, 0, 0, 0, 0, 0, 9], 443)),
            )
        };
        let mut nat = Nat::default();
        let now = Instant::now();
        let Lookup::New(ticket) = nat.lookup(app, server, Some(FIRST), now) else {
            unreachable!("no port")
        };
        (nat, ticket, (app, server), now)
    }

    /// A SYN with another first number while the server is awaited is another socket's: it begins a connection of its
    /// own, and the one before it is told so by its ticket, and frees nothing of the new one.
    #[test]
    fn another_sockets_syn_replaces_a_connection_that_waits_for_its_server() {
        for v4 in [true, false] {
            let (mut nat, old, (app, server), now) = with_one(v4);
            let Lookup::New(new) = nat.lookup(app, server, Some(OTHER), now) else {
                unreachable!("not a connection of its own")
            };
            assert_ne!(old.serial, new.serial);
            assert!(nat.holds(new) && !nat.holds(old));
            assert!(!nat.open(old, LISTENER, DIRECT), "the old one opened");
            assert!(!nat.release(old), "the old one freed the new one's port");
            nat.remove_if(old, now);
            assert_eq!(nat.lookup(app, server, Some(OTHER), now), Lookup::Waiting);
            assert!(nat.open(new, LISTENER, TOOL));
        }
    }

    /// A ticket tells two connections of one port apart, one after the other: the port is handed out again at once
    /// where its SYN never reached Android's stack.
    #[test]
    fn a_ticket_never_touches_the_next_connection_on_its_port() {
        let mut nat = Nat::with_ports(20_000, 20_000);
        let now = Instant::now();
        let server = ends(0).1;
        let Lookup::New(old) = nat.lookup(ends(40_000).0, server, Some(FIRST), now) else {
            unreachable!("no port")
        };
        assert!(nat.release(old));
        let Lookup::New(new) = nat.lookup(ends(40_001).0, server, Some(FIRST), now) else {
            unreachable!("no port")
        };
        assert_eq!(old.port, new.port);
        assert!(!nat.release(old));
        assert!(!nat.open(old, LISTENER, DIRECT));
        nat.ended(old);
        nat.remove_if(old, now);
        assert_eq!(nat.judged(old, DIRECT), Judged::Gone);
        assert!(
            nat.by_fake(new.port, now)
                .is_some_and(|e| !e.open && !e.ended)
        );
    }

    /// Once the server has accepted, another socket's SYN waits for Android's answer: the same app by the same way
    /// keeps the connection, another app, another way or no app ends it. One question is out at a time, and the SYN
    /// sent again needs none.
    #[test]
    fn another_sockets_syn_on_an_open_connection_waits_for_androids_answer() {
        let moved = Owned {
            uid: DIRECT.uid,
            way: Way::Tool,
        };
        let nobody = Owned {
            uid: None,
            way: Way::Direct,
        };
        for (answer, stays) in [
            (DIRECT, true),
            (TOOL, false),
            (moved, false),
            (nobody, false),
        ] {
            let (mut nat, ticket, (app, server), now) = with_one(true);
            nat.open(ticket, LISTENER, DIRECT);
            let open = Lookup::Open {
                port: ticket.port,
                to: LISTENER,
                relayed: false,
            };
            assert_eq!(nat.lookup(app, server, Some(FIRST), now), open);
            assert_eq!(
                nat.lookup(app, server, Some(OTHER), now),
                Lookup::Another(ticket)
            );
            assert_eq!(nat.lookup(app, server, Some(OTHER), now), Lookup::Waiting);
            assert_eq!(
                nat.lookup(app, server, None, now),
                open,
                "it goes on meanwhile"
            );
            let judged = nat.judged(ticket, answer);
            if stays {
                let (to, relayed) = (LISTENER, false);
                assert_eq!(judged, Judged::Same { to, relayed });
            } else {
                assert_eq!(judged, Judged::Another { relayed: false });
            }
            assert_eq!(
                nat.lookup(app, server, Some(OTHER), now),
                Lookup::Another(ticket),
                "asked again for the next"
            );
        }
    }

    /// While the relay holds a connection, any SYN goes to the engine's own socket, whose kernel answers it; once the
    /// relay is over, any SYN is another connection's, with whatever number.
    #[test]
    fn any_syn_is_new_once_the_relay_is_over_and_none_before() {
        let (mut nat, ticket, (app, server), now) = with_one(true);
        nat.open(ticket, LISTENER, DIRECT);
        nat.relayed(ticket.port);
        for first in [FIRST, OTHER] {
            assert!(matches!(
                nat.lookup(app, server, Some(first), now),
                Lookup::Open { relayed: true, .. }
            ));
        }
        // Its app's reset says so as the relay's end does.
        nat.reset_by_app(ticket.port);
        assert!(matches!(
            nat.lookup(app, server, None, now),
            Lookup::Open { relayed: true, .. }
        ));
        assert_eq!(
            nat.lookup(app, server, Some(FIRST), now),
            Lookup::Another(ticket)
        );
        assert_eq!(nat.judged(ticket, TOOL), Judged::Another { relayed: true });
    }

    /// Before the relay has a connection, an app's reset ends nothing here: what the app sent is still to be read. The
    /// relay's own end is told by its ticket.
    #[test]
    fn a_reset_ends_only_what_the_relay_has() {
        let (mut nat, ticket, (app, server), now) = with_one(true);
        nat.open(ticket, LISTENER, DIRECT);
        nat.reset_by_app(ticket.port);
        assert!(matches!(
            nat.lookup(app, server, Some(FIRST), now),
            Lookup::Open { relayed: false, .. }
        ));
        nat.relayed(ticket.port);
        nat.ended(ticket);
        assert_eq!(
            nat.lookup(app, server, Some(FIRST), now),
            Lookup::Another(ticket)
        );
    }

    /// Only a kernel's own answer to the listener's SYN-ACK says that nobody was left to open the connection: numbered
    /// one past the SYN, once the SYN went to the listener, and before the relay has it.
    #[test]
    fn only_the_answer_to_the_syn_ack_says_an_app_left_unopened() {
        let (mut nat, ticket, _, _) = with_one(true);
        assert!(
            !nat.left_unopened(ticket.port, FIRST + 1),
            "nothing went to it"
        );
        nat.open(ticket, LISTENER, DIRECT);
        assert!(nat.left_unopened(ticket.port, FIRST + 1));
        for other in [FIRST, FIRST + 2, OTHER] {
            assert!(!nat.left_unopened(ticket.port, other));
        }
        nat.relayed(ticket.port);
        assert!(
            !nat.left_unopened(ticket.port, FIRST + 1),
            "the relay has it"
        );
    }
}
