//! TCP through the tunnel (ADR 0012): the app's SYN held until its owner and the server are known, the
//! rewriting to the engine's listener, Android's own stack ending the connection, and the relay.

use super::beneath::{self, Tried};
use super::blocks::{Gate, Step};
use super::budget::Place;
use super::chain::{Route, connect_through};
use super::logbook::{FlowBytes, Segments};
use super::naming::Begun;
use super::proxied::{Handshake, Sniff};
use super::resolver::{TcpLookups, connect_lookups};
use super::tunnels::tcp_payload;
use super::unnamed::LookupRoute;
use super::upstream::{connect_tcp, local_refused, owner};
use super::{Counters, Ech, Flow, Loop, NamedBy, Opened, Outcome, Shared, is_unreachable, lock};
use crate::nat::{Judged, Listener, Lookup, Nat, Owned, Ticket, Way};
use crate::packet;
use crate::packet::{ACK, FIN, Packet, RST, SYN, TCP, Unreachable};
use crate::standins::is_stand_in;
use crate::tun::Tun;
use nix::poll::{PollFd, PollFlags, PollTimeout, poll};
use nix::sys::socket::{getsockopt, sockopt};
use std::collections::HashMap;
use std::io;
use std::net::{IpAddr, SocketAddr};
use std::os::fd::AsFd;
use std::pin::Pin;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::{Duration, Instant};
use tokio::io::{AsyncReadExt, AsyncWriteExt, Interest};
use tokio::net::tcp::ReadHalf;
use tokio::net::{TcpListener, TcpSocket, TcpStream};
use tokio::sync::Notify;
use zeroize::Zeroizing;

/// An upstream connection waiting for Android's TCP stack to hand over the app's end.
pub(super) struct Upstream {
    pub(super) stream: TcpStream,
    /// The flow, as it opened.
    pub(super) opened: Opened,
    /// Its bytes, for the log.
    pub(super) bytes: Option<Arc<FlowBytes>>,
}

pub(super) type Pending = Arc<Mutex<HashMap<u16, Upstream>>>;

/// Binds the listener that terminates rewritten connections of one IP version on the tunnel's
/// address, and accepts them in a task of its own; its port goes to `Shared::listener`. A first bind
/// that fails, as on a tunnel with no address of that version, leaves the task binding one again, as
/// after a listener stopped listening, and the port at 0 meanwhile.
pub(super) fn listen(
    address: IpAddr,
    fake: IpAddr,
    pending: &Pending,
    shared: &Arc<Shared>,
    nat: &Arc<Mutex<Nat>>,
) {
    let first = bind(SocketAddr::new(address, 0))
        .ok()
        .map(|(listener, port)| {
            shared.listener(address.is_ipv4()).bound(port);
            listener
        });
    super::spawn_task(accept(
        first,
        (address, fake),
        Arc::clone(pending),
        Arc::clone(shared),
        Arc::clone(nat),
    ));
}

/// The engine's listener of one IP version, as the rewriting reads it (ADR 0044, unit 12b): its port,
/// 0 while none listens, and its generation, which grows each time a listener stops listening. The two
/// are one atomic value, so that they are read together: the port in the low 16 bits, the generation
/// above.
///
/// A connection not yet relayed is the engine's only while the listener its SYN was rewritten to is the
/// one now. Once a listener stops listening, any app may bind its port with `SO_REUSEADDR`, which Linux
/// allows whatever the app's UID, and listen there: what the engine rewrote to that port, and has not
/// had its own listener accept, may reach that app's listener instead, and what comes from that port
/// may be that app's. A connection the relay holds is the engine's on its port for good, since the
/// engine's own socket holds its four ends there.
pub(super) struct Listening {
    now: AtomicU64,
    /// Woken when an app's SYN finds no listener, so that one is bound again at once rather than at
    /// the end of a pause that may have grown long.
    pub(super) wanted: Notify,
}

impl Listening {
    pub(super) fn new() -> Self {
        Self {
            now: AtomicU64::new(0),
            wanted: Notify::new(),
        }
    }

    /// The listener now.
    pub(super) fn now(&self) -> Listener {
        let now = self.now.load(Ordering::Acquire);
        Listener {
            port: u16::try_from(now & 0xffff).unwrap_or(0),
            generation: u32::try_from(now >> 16).unwrap_or(u32::MAX),
        }
    }

    /// A listener of this generation was bound on `port`.
    pub(super) fn bound(&self, port: u16) {
        self.now.update(Ordering::AcqRel, Ordering::Acquire, |now| {
            (now & !0xffff) | u64::from(port)
        });
    }

    /// The listener stopped listening: none listens until one is bound again, and that one is of a new
    /// generation, so that every connection not yet relayed that was rewritten to the old one is the
    /// engine's no more.
    pub(super) fn lost(&self) {
        self.now.update(Ordering::AcqRel, Ordering::Acquire, |now| {
            ((now >> 16) + 1) << 16
        });
    }

    /// An app's SYN found no listener.
    fn want(&self) {
        self.wanted.notify_one();
    }
}

/// A listener on `at`, and its port. `SO_REUSEADDR` is set, as tokio's own `bind` sets it.
fn bind(at: SocketAddr) -> io::Result<(TcpListener, u16)> {
    let socket = if at.is_ipv4() {
        TcpSocket::new_v4()?
    } else {
        TcpSocket::new_v6()?
    };
    socket.set_reuseaddr(true)?;
    socket.bind(at)?;
    let listener = socket.listen(BACKLOG)?;
    let port = listener.local_addr()?.port();
    Ok((listener, port))
}

/// The listener's queue of connections Android's stack completed and the engine has not accepted
/// yet: tokio's own for `TcpListener::bind`.
const BACKLOG: u32 = 1_024;

impl Loop {
    /// Forgets connections that fell silent, and the upstream connections still waiting for them.
    pub(super) fn sweep(&self) {
        let forgotten = lock(&self.nat).sweep(Instant::now());
        let mut pending = lock(&self.pending);
        for port in forgotten {
            lock(&self.shared.wire).remove(&port);
            // A connection Android's stack never handed over still ends in the log.
            if let Some(upstream) = pending.remove(&port) {
                self.shared.finish(upstream.opened.id);
            }
        }
    }

    pub(super) async fn tcp(&self, packet: &mut [u8], parsed: &Packet) {
        let v4 = parsed.source.is_ipv4();
        let (tun, fake) = self.ends(v4);
        let listening = self.shared.listener(v4);
        let listener = listening.now();
        let flags = packet::tcp_flags(packet, parsed);
        let now = Instant::now();
        if parsed.source.ip() == tun
            && parsed.destination.ip() == fake
            && self
                .androids_answer(packet, parsed, (flags, listener), now)
                .await
        {
            return;
        }
        // Opened past the tunnel, in a moment in which the app was out of it: Android keeps such a connection on the address it began
        // with and sends the rest of it in here, where nothing knows its beginning. A reset, as below for one that the engine does
        // not know, so that the app opens a new one as soon as it sends again: without an answer it hung until the app gave it up,
        // as until 2026-12-23 (ADR 0034).
        if parsed.source.ip() != tun {
            Counters::add(&self.shared.counters.skipped, 1);
            self.reset(packet, parsed, flags).await;
            return;
        }
        let syn = flags & SYN != 0 && flags & ACK == 0;
        let first = syn.then(|| packet::tcp_sequence(packet, parsed));
        let lookup = {
            let mut nat = lock(&self.nat);
            let lookup = nat.lookup(parsed.source, parsed.destination, first, now);
            if let Lookup::Open { port, .. } = lookup {
                spoke(&mut nat, port, packet, parsed);
            }
            lookup
        };
        match lookup {
            Lookup::Open { port, to, relayed } if relayed || to == listener => {
                let segments = lock(&self.shared.wire).get(&port).cloned();
                if let Some(segments) = segments {
                    #[cfg(feature = "lab-trace")]
                    let _segment = super::packettrace::Segment::of(packet, parsed);
                    let payload = tcp_payload(packet, parsed);
                    segments.up(&self.shared, payload, packet.len());
                }
                // The kernel's own answer to the listener's SYN-ACK: the app closed its socket before its server
                // answered, and no packet said so then. Read before the rewriting, and passed on, so that the
                // listener forgets the connection too.
                let left = flags & (RST | ACK) == RST
                    && lock(&self.nat).left_unopened(port, packet::tcp_sequence(packet, parsed));
                // To the listener the connection was rewritten to: a relayed one stays on its port
                // when a listener is bound anew.
                if packet::set_ends(
                    packet,
                    parsed,
                    SocketAddr::new(fake, port),
                    SocketAddr::new(tun, to.port),
                )
                .is_some()
                {
                    self.send(packet).await;
                }
                if left {
                    self.tcp_parts().reset_before_the_relay(port, now, None);
                } else if flags & RST != 0 {
                    lock(&self.nat).reset_by_app(port);
                }
            }
            // Rewritten to a listener that is gone, and never handed to the relay: never rewritten to
            // its port again, which another app may hold now (`Listening`), a SYN sent again among
            // them. The app is reset, as a stack that lost the connection resets it, and the upstream
            // connection with it.
            Lookup::Open { port, .. } => {
                // The log has it as the app saw it end: refused, for a SYN sent again, else reset.
                let saw = if syn {
                    Outcome::Refused
                } else {
                    Outcome::Failed
                };
                self.tcp_parts()
                    .reset_before_the_relay(port, now, Some(saw));
                self.reset(packet, parsed, flags).await;
            }
            // No listener now: refused at once, as Android's stack refuses a SYN no listener takes,
            // and a listener bound again at once rather than at the end of its pause. While any app goes
            // through a WireGuard tunnel, whose connections need no listener, the route decides first
            // (`open` refuses a direct one there the same way).
            Lookup::New(ticket) if listener.port == 0 && !self.shared.tunnels.any() => {
                lock(&self.nat).release(ticket);
                listening.want();
                self.reset(packet, parsed, flags).await;
            }
            Lookup::New(ticket) => begin(self.tcp_parts(), (packet.to_vec(), *parsed), ticket),
            // Another socket's SYN on the ends of an open connection: Android is asked whose they are now.
            // With as many questions and connections waiting as allowed, the SYN is dropped, and its app sends it again.
            Lookup::Another(ticket) => {
                let Some(waiting) = Waiting::take(&self.shared) else {
                    lock(&self.nat).unasked(ticket);
                    Counters::add(&self.shared.counters.tcp_refused, 1);
                    return;
                };
                super::spawn_task(judge(
                    Held::new((packet.to_vec(), *parsed), ticket),
                    waiting,
                    self.tcp_parts(),
                ));
            }
            // A SYN sent again while the server has not answered: the held one goes on.
            Lookup::Waiting => {}
            // A segment of a connection the engine does not know, as after it restarted: a reset,
            // as a real stack sends (RFC 9293 3.10.7.1), so that the app opens a new one at once.
            Lookup::Unknown => {
                if !syn {
                    self.reset(packet, parsed, flags).await;
                }
            }
            Lookup::Full => {
                if syn {
                    self.reset(packet, parsed, flags).await;
                }
            }
        }
    }

    /// A segment from the tunnel's address to the fake peer, which Android's stack sends from the
    /// engine's listener: rewritten back to the app as if from the real destination when it may be
    /// Android's answer to a connection, else dropped. Whether it was taken here: one that is not, from
    /// another port than a listener's, is an app's own, to the fake peer, and goes the apps' way.
    async fn androids_answer(
        &self,
        packet: &mut [u8],
        parsed: &Packet,
        (flags, listener): (u8, Listener),
        now: Instant,
    ) -> bool {
        // A SYN without ACK: no listener sends one, only a socket of an app's on the tunnel's address
        // connecting to the fake peer, perhaps from a port bound beside a listener's, which could pass
        // for Android's answer to a connection not yet relayed in the moment before the kernel makes
        // the listener's own request socket for it (third round, nit 1). Dropped.
        if flags & SYN != 0 && flags & ACK == 0 {
            Counters::add(&self.shared.counters.skipped, 1);
            return true;
        }
        // From the port of the listener the connection was rewritten to (`Nat::answered`).
        let (port, from) = (parsed.destination.port(), parsed.source.port());
        let answered = lock(&self.nat).answered(port, from);
        let Some(entry) = answered else {
            // From the listener now, for a connection the engine forgot: dropped, as before.
            return listener.port != 0 && from == listener.port;
        };
        let reset = flags & RST != 0;
        // Rewritten to a listener that is gone, and never handed to the relay: whoever holds its port
        // now may be another app (`Listening`), and only a reset passes, which ends the connection at
        // worst, as Android's stack resets those the old listener held when it stops listening. The
        // app's next segment ends it otherwise.
        if !entry.relayed && entry.listener != listener && !reset {
            return true;
        }
        // Back to the app as if from the real destination. Only a segment that passes keeps the
        // connection from the sweep: one dropped above leaves it to be forgotten.
        let length = u32::try_from(tcp_payload(packet, parsed)).unwrap_or(0)
            + u32::from(flags & (SYN | FIN) != 0);
        let ends = packet::tcp_sequence(packet, parsed).wrapping_add(length);
        if packet::set_ends(packet, parsed, entry.destination, entry.app).is_some() {
            {
                let mut nat = lock(&self.nat);
                nat.seen(port, now);
                nat.sent(port, ends, reset);
            }
            let segments = lock(&self.shared.wire).get(&port).cloned();
            if let Some(segments) = segments {
                #[cfg(feature = "lab-trace")]
                let _segment = super::packettrace::Segment::of(packet, parsed);
                let payload = tcp_payload(packet, parsed);
                segments.down(&self.shared, payload, packet.len());
            }
            if reset && !entry.relayed {
                self.tcp_parts().reset_before_the_relay(port, now, None);
            }
            self.send(packet).await;
        }
        true
    }

    /// Resets the app's end of a connection the engine cannot carry, as a real stack answers a
    /// segment of a connection it does not have (RFC 9293 3.10.7.1): a reset with nothing, whatever
    /// else it carries; a SYN with a reset that acknowledges it, so that the app reads "refused"; and
    /// any other segment with one whose sequence number is the segment's acknowledgement, which the
    /// app takes.
    async fn reset(&self, packet: &[u8], parsed: &Packet, flags: u8) {
        let reset = if flags & RST != 0 {
            None
        } else if flags & SYN != 0 && flags & ACK == 0 {
            let sequence = packet::tcp_sequence(packet, parsed);
            packet::tcp_reset(
                parsed.destination,
                parsed.source,
                0,
                Some(sequence.wrapping_add(1)),
            )
        } else if flags & ACK != 0 {
            let ack = packet::tcp_acknowledgement(packet, parsed);
            packet::tcp_reset(parsed.destination, parsed.source, ack, None)
        } else {
            None
        };
        if let Some(reset) = reset {
            // For no flow of the app's, though Android counts it for the app.
            self.shared.counted.answered_nobody(reset.len());
            self.send(&reset).await;
        }
    }

    /// What the tasks of its connections work with.
    pub(super) fn tcp_parts(&self) -> Parts {
        Parts {
            tun: Arc::clone(&self.tun),
            shared: Arc::clone(&self.shared),
            nat: Arc::clone(&self.nat),
            pending: Arc::clone(&self.pending),
        }
    }
}

/// What a task of an app's connection works with: the tunnel, the engine's state, the table of connections, and those
/// whose server has accepted.
pub(super) struct Parts {
    pub(super) tun: Arc<Tun>,
    pub(super) shared: Arc<Shared>,
    nat: Arc<Mutex<Nat>>,
    pending: Pending,
}

impl Parts {
    /// A connection its listener never handed to the relay ended: Android's stack reset it, as when
    /// the listener it waited in stopped listening, as Android's netd makes it when it destroys the
    /// sockets on the tunnel's address (ADR 0044, unit 12b), or when no listener took its SYN; or the
    /// listener it was rewritten to is gone, and the engine resets the app. The upstream connection
    /// waiting for the handover would otherwise stay open, the server's end with it, until the sweep
    /// forgets the port, ten minutes on. So it is reset now, as the app's end was, the rewriting
    /// forgotten, and the flow ended in the log: as opened when Android's stack reset it, as a relayed
    /// connection a peer resets is, and with `saw`, what the app saw, when the engine reset it itself
    /// (third round, nit 2). One the accept loop has taken already is the relay's to end, as any
    /// connection that fails. Also a connection whose app closed its socket before its server answered, and one that
    /// gives way to another socket's on its ends (ADR 0044, "A port an app lets go"): until the sweep it would else take
    /// the next app's SYN on those ends.
    fn reset_before_the_relay(&self, port: u16, now: Instant, saw: Option<Outcome>) {
        let Some(upstream) = lock(&self.pending).remove(&port) else {
            return;
        };
        lock(&self.nat).remove(port, now);
        lock(&self.shared.wire).remove(&port);
        let _ = upstream.stream.set_zero_linger();
        match saw {
            Some(outcome) => self.shared.finish_as(upstream.opened.id, outcome),
            None => self.shared.finish_closed(upstream.opened.id),
        }
    }
}

/// A connection's first SYN, held until Android has named the app and the server has accepted.
struct Held {
    packet: Vec<u8>,
    parsed: Packet,
    /// Its entry in the table, which another socket's SYN on the same ends takes the place of.
    ticket: Ticket,
    /// Its flow's number in the log, for what is begun for it before it has one.
    flow: FlowNumber,
    /// Whose it is, once it was let go: from then on its way ends as soon as that app's internet is cut
    /// ([`Shared::until_cut`]).
    let_go: OnceLock<Option<u32>>,
}

/// A flow's number in the log once it has one, 0 until then: shared with what is begun for the flow before, as the
/// forwarder's stage, which must never find the flow by its ends alone: another may hold them by then.
pub(super) type FlowNumber = Arc<AtomicU64>;

impl Held {
    fn new((packet, parsed): (Vec<u8>, Packet), ticket: Ticket) -> Self {
        Self {
            packet,
            parsed,
            ticket,
            flow: FlowNumber::default(),
            let_go: OnceLock::new(),
        }
    }
}

/// Opens the connection of a SYN the table did not know, in a task of its own. With as many connections as allowed
/// waiting for their servers, the SYN is dropped, as by a full queue, and its port freed at once, since it never reached
/// Android's stack. The app's stack sends it again, by then perhaps with room (ADR 0044, decision 3).
fn begin(parts: Parts, syn: (Vec<u8>, Packet), ticket: Ticket) {
    let Some(waiting) = Waiting::take(&parts.shared) else {
        lock(&parts.nat).release(ticket);
        Counters::add(&parts.shared.counters.tcp_refused, 1);
        return;
    };
    super::spawn_task(open(Held::new(syn, ticket), waiting, parts));
}

/// The way a connection of the app `uid` to `destination` goes now, as [`upstream`] sends it.
pub(super) fn way_now(shared: &Shared, uid: Option<u32>, destination: SocketAddr) -> Way {
    let route = match shared.lookup_route(uid, TCP, destination) {
        // The engine's own answers to lookups go out as a direct connection does.
        Some(LookupRoute::Encrypted(_) | LookupRoute::Tunnel(_)) => return Way::Direct,
        // As `upstream` has it: a lookup of no app is refused where its way would be the tool.
        Some(LookupRoute::Route(Route::Tool(_))) => return Way::Nowhere,
        Some(LookupRoute::Route(route)) => route,
        None => shared.tcp_route(uid, destination),
    };
    match route {
        Route::Direct => Way::Direct,
        Route::Tool(_) => Way::Tool,
        Route::Tunnel(t) => Way::Tunnel(t),
        Route::Refused | Route::Cut => Way::Nowhere,
    }
}

/// Another socket's SYN, `held`, on the ends of a connection whose server has accepted, or whose relay is over: Android
/// is asked whose the ends are now, off the event loop, while that connection goes on. Where they are its app's still, by
/// the same way, the SYN goes on in it, as it always did: that app may be alive, and the SYN another socket's. Else its app
/// is gone: it ends, and the SYN begins a connection of its own, by its own app's way.
///
/// `waiting` is its place among the connections that wait, held for the question alone: the connection it may begin takes
/// one of its own ([`begin`]).
async fn judge(mut held: Held, waiting: Waiting, parts: Parts) {
    let (app, destination) = (held.parsed.source, held.parsed.destination);
    let uid = owner(&parts.shared, TCP, app, destination).await;
    drop(waiting);
    let way = way_now(&parts.shared, uid, destination);
    let port = held.ticket.port;
    let now = Instant::now();
    let judged = lock(&parts.nat).judged(held.ticket, Owned { uid, way });
    let listener = parts.shared.listener(app.is_ipv4()).now();
    let relayed = match judged {
        Judged::Same { to, .. } if to == listener => {
            let segments = lock(&parts.shared.wire).get(&port).cloned();
            if let Some(segments) = segments {
                #[cfg(feature = "lab-trace")]
                let _segment = super::packettrace::Segment::of(&held.packet, &held.parsed);
                let payload = tcp_payload(&held.packet, &held.parsed);
                segments.up(&parts.shared, payload, held.packet.len());
            }
            let (tun, fake) = parts.shared.ends(app.is_ipv4());
            if packet::set_ends(
                &mut held.packet,
                &held.parsed,
                SocketAddr::new(fake, port),
                SocketAddr::new(tun, to.port),
            )
            .is_some()
                && parts.tun.send(&held.packet).await.is_ok()
            {
                Counters::add(&parts.shared.counters.packets_out, 1);
            }
            return;
        }
        // Its app's still, but rewritten to a listener that is gone, whose port another app may hold (`Listening`): the SYN
        // never goes there, and begins a connection of its own.
        Judged::Same { relayed, .. } | Judged::Another { relayed } => Some(relayed),
        Judged::Gone => None,
    };
    match relayed {
        Some(false) => parts.reset_before_the_relay(port, now, None),
        // Its flow ends in the log once its linger is over, as any relayed one's.
        Some(true) => {
            lock(&parts.nat).remove(port, now);
            lock(&parts.shared.wire).remove(&port);
        }
        None => {}
    }
    anew(parts, (held.packet, held.parsed));
}

/// Another socket's SYN whose ends are free now begins its connection. Where the table gives it none, it is dropped, and its
/// app sends it again. So it is where a third socket's connection began on the ends while Android was asked: this SYN is
/// older than that one, and most likely its socket is gone.
pub(super) fn anew(parts: Parts, (packet, parsed): (Vec<u8>, Packet)) {
    let (app, destination) = (parsed.source, parsed.destination);
    if lock(&parts.nat).taken(app, destination) || parts.shared.tunnels.carries(app, destination) {
        return;
    }
    let first = packet::tcp_sequence(&packet, &parsed);
    let lookup = lock(&parts.nat).lookup(app, destination, Some(first), Instant::now());
    if let Lookup::New(ticket) = lookup {
        begin(parts, (packet, parsed), ticket);
    }
}

/// One of the places for a connection waiting for its server, or for a question about another socket's SYN, given back when
/// it is dropped.
pub(super) struct Waiting(Arc<Shared>);

impl Waiting {
    /// A place, if fewer than `Limits::tcp_waiting` wait now.
    pub(super) fn take(shared: &Arc<Shared>) -> Option<Self> {
        let cap = shared.limits.tcp_waiting;
        shared
            .tcp_waiting
            .try_update(Ordering::AcqRel, Ordering::Acquire, |n| {
                (n < cap).then_some(n + 1)
            })
            .ok()
            .map(|_| Self(Arc::clone(shared)))
    }
}

impl Drop for Waiting {
    fn drop(&mut self) {
        self.0.tcp_waiting.fetch_sub(1, Ordering::AcqRel);
    }
}

#[allow(clippy::too_many_lines)]
/// Opens the upstream connection for a held SYN; `_waiting` holds its place until the server has
/// answered or failed, and so does its place in its app's share.
///
/// Another socket's SYN on the same ends may take its place meanwhile (ADR 0044, "A port an app lets go"): its app had
/// closed its socket. Then it is an orphan. What left the phone for it is recorded under its own app, its server's
/// connection is reset, and it does nothing else: no answer to ends that are another socket's now, no flow in a tunnel
/// there, and no port freed that is another connection's. It keeps its places until its server answered or failed, so
/// that an app that opens and closes in a loop fills its own share alone.
async fn open(mut held: Held, _waiting: Waiting, parts: Parts) {
    let Parts {
        tun,
        shared,
        nat,
        pending,
    } = parts;
    let (app, destination) = (held.parsed.source, held.parsed.destination);
    // Its app is cut while its server is asked (ADR 0067, decision 2 (d)): nothing more is sent for it, no SYN again either.
    // Boxed, so that the wait beside it moves a pointer and not all that the way holds.
    let asked: Pin<Box<dyn Future<Output = Result<Upstreamed, Unopened>> + Send + '_>> =
        Box::pin(upstream(&shared, &held, &nat));
    let upstreamed = tokio::select! {
        biased;
        () = shared.until_cut(&held.let_go) => {
            let uid = held.let_go.get().copied().flatten();
            shared.cut_tried(uid, false);
            Ok(refusal_of(uid, None))
        }
        upstreamed = asked => upstreamed,
    };
    let (uid, upstream, _share, via, tunnel, proxied) = match upstreamed {
        Ok(upstreamed) => upstreamed,
        Err(Unopened::Share) => return refused(&held, &shared, &nat),
        Err(Unopened::Replaced) => return,
    };
    // Option B's prototype: a tunnelled app's connection to a stand-in, its name resolved in its tunnel while the port
    // is still held, so that a repeated SYN is absorbed (engine/standins_b.rs).
    #[cfg(feature = "standins-b")]
    let (upstream, tunnel, proxied, real) = super::standins_b::through_tunnel(
        &shared,
        uid,
        (&held.flow, destination),
        (upstream, tunnel, proxied),
    )
    .await;
    // Through a WireGuard tunnel (W7): no upstream connection, and the SYN never reaches Android's stack.
    // Its packets go into the tunnel, its own TCP end to end with the server.
    if let Some(t) = tunnel {
        // Another socket's SYN took the connection's place, while a stand-in's name was asked too: nothing enters the tunnel.
        if !lock(&nat).release(held.ticket) {
            return;
        }
        let syn = (held.packet, held.parsed);
        #[cfg(feature = "standins-b")]
        let answer = super::tunnels::open_tcp(&shared, (uid, t), syn, &real);
        #[cfg(not(feature = "standins-b"))]
        let answer = super::tunnels::open_tcp(&shared, (uid, t), syn);
        if let Some(answer) = answer
            && tun.send(&answer).await.is_ok()
        {
            Counters::add(&shared.counters.packets_out, 1);
        }
        return;
    }
    // The listener now: one bound anew while the server was asked may be on another port, and none
    // may be bound, which the app then sees as a refusal, and the log records so (third round, nit 2).
    let listening = shared.listener(app.is_ipv4());
    let listener = listening.now();
    let blocked = upstream.as_ref().err().and_then(Blocked::of);
    let outcome = match &upstream {
        Ok(_) if listener.port == 0 => Outcome::Refused,
        Ok(_) => Outcome::Opened,
        Err(_) if blocked.is_some() => Outcome::Blocked,
        Err(_) if shared.cut(uid) => Outcome::Cut,
        Err(error) if error.kind() == io::ErrorKind::ConnectionRefused => Outcome::Refused,
        Err(error) if is_unreachable(error) => Outcome::Unreachable,
        Err(_) => Outcome::Failed,
    };
    let Begun {
        id,
        name,
        named_by,
        network,
        held_until,
    } = shared.begin(destination, uid);
    let by_dns = (named_by == NamedBy::Dns)
        .then_some(name.as_deref())
        .flatten();
    let (dns, resolver) = shared.dns_use(destination, by_dns);
    let dns_name = by_dns.map(str::to_owned);
    // Its first bytes are read for a proxy only where it went directly and is not the user's tool's own: a
    // chained app's flows, and the tool's, carry what the tool carries (ADR 0046, decision 3).
    let sniffs =
        via.is_none() && uid.is_none_or(|uid| shared.chain().is_none_or(|chain| chain.tool != uid));
    let opened = Opened {
        id,
        port: destination.port(),
        destination,
        sniffs,
        dns,
        uid,
        dns_held_until: held_until,
    };
    held.flow.store(id, Ordering::Release);
    // Recorded the way it was routed, not by the chain as it is now (review b3 of W5's second part, R2).
    let bytes = shared.record_via(
        Flow {
            id,
            protocol: TCP,
            app,
            destination,
            uid,
            outcome,
            name,
            named_by,
            dns_name: None,
            came_in: false,
            ech: Ech::Absent,
            dns,
            resolver,
            network,
            via: if proxied {
                crate::engine::Via::NetworkProxy
            } else {
                crate::engine::Via::Direct
            },
            proxy: None,
            blocked: blocked
                .and_then(|entry| shared.row_sdk(entry))
                .map(|sdk| Box::new(super::BlockedBy { sdk })),
        },
        via.as_deref(),
    );
    if let Some(entry) = blocked {
        shared.count_block(uid, entry, false);
    }
    // A messenger's attempt to reach its maker directly counts for substitution, whether or not it got through.
    if sniffs {
        shared.proxies_opened(&opened, dns_name.as_deref());
    }
    // Its SYN was read from the tunnel whatever comes of it, and Android's kernel counted it for the app. The log has none of an
    // orphan's packets, whose ends are another socket's now.
    let orphan = !lock(&nat).holds(held.ticket);
    let segments = Segments::new(&shared, (uid, app.is_ipv6()), bytes.filter(|_| !orphan));
    {
        #[cfg(feature = "lab-trace")]
        let _segment = super::packettrace::Segment::of(&held.packet, &held.parsed);
        let payload = tcp_payload(&held.packet, &held.parsed);
        segments.up(&shared, payload, held.packet.len());
    }
    if orphan {
        if let Ok(stream) = upstream {
            let _ = stream.set_zero_linger();
            drop(stream);
            shared.finish_closed(id);
        }
        return;
    }
    let refusal = |held: &Held| {
        let sequence = packet::tcp_sequence(&held.packet, &held.parsed);
        let reset = packet::tcp_reset(destination, app, 0, Some(sequence.wrapping_add(1)))?;
        segments.answered(reset.len());
        Some(reset)
    };
    let owned = Owned {
        uid,
        way: if via.is_some() {
            Way::Tool
        } else {
            Way::Direct
        },
    };
    let answer = match upstream {
        Ok(stream) if listener.port == 0 => {
            // No listener now, as when its port was taken and none can be bound: the app is refused,
            // and the server's connection reset, rather than the SYN rewritten to a port another app
            // may hold (`Listening`). A listener is bound again at once.
            let _ = stream.set_zero_linger();
            drop(stream);
            lock(&nat).release(held.ticket);
            listening.want();
            refusal(&held)
        }
        Ok(stream) => rewritten(
            &mut held,
            stream,
            (opened, segments.clone()),
            (listener, owned),
            (&shared, &nat, &pending),
        ),
        Err(_) => {
            // The SYN never reached Android's stack, so no old connection can linger on the port.
            lock(&nat).release(held.ticket);
            if matches!(outcome, Outcome::Refused | Outcome::Blocked | Outcome::Cut) {
                refusal(&held)
            } else {
                packet::unreachable(&held.packet, &held.parsed, Unreachable::Host)
            }
        }
    };
    if let Some(answer) = answer
        && tun.send(&answer).await.is_ok()
    {
        Counters::add(&shared.counters.packets_out, 1);
    }
}

/// The held SYN rewritten to `listener`, the engine's now, its upstream connection waiting for the
/// listener to hand the app's end over.
fn rewritten(
    held: &mut Held,
    stream: TcpStream,
    (opened, segments): (Opened, Segments),
    (listener, owned): (Listener, Owned),
    (shared, nat, pending): (&Shared, &Mutex<Nat>, &Pending),
) -> Option<Vec<u8>> {
    let port = held.ticket.port;
    let bytes = segments.bytes.clone();
    lock(&shared.wire).insert(port, segments);
    lock(pending).insert(
        port,
        Upstream {
            stream,
            opened,
            bytes,
        },
    );
    lock(nat).open(held.ticket, listener, owned);
    let (tun_ip, fake) = shared.ends(held.parsed.source.is_ipv4());
    let parsed = held.parsed;
    packet::set_ends(
        &mut held.packet,
        &parsed,
        SocketAddr::new(fake, port),
        SocketAddr::new(tun_ip, listener.port),
    )
    .map(|()| std::mem::take(&mut held.packet))
}

/// The app of a held SYN, as Android names it, and the connection to its server, with the place it
/// took in its app's share of the waiting connections (ADR 0044, decision 3): a connection still
/// waiting for its server once Android has named its app takes one, held until the server answered or
/// failed. [`Unopened`] when the app holds its whole share, or another socket took the connection's place before Android
/// answered: then nothing of it has left the phone.
///
/// Android says who holds the ends when it is *asked*. Once another socket's SYN took the connection's place, that answer
/// is the other's app: a connection of which something left the phone is then recorded under no app, never under that one.
///
/// Android is asked first, and the place taken before anything leaves, wherever the app could hold its
/// whole share: through the chain, to a stand-in, and once more than a share's worth of connections
/// wait for their servers in all, this one counted. Below that no app can hold its whole share yet, so
/// the server is asked at once beside Android, as before the shares, which spares each connection the
/// time of a question asked first, about 3 ms; its place is taken when Android answers, beyond the share
/// if others of the app took places meanwhile, since what has left the phone is never dropped unlogged
/// (independent review of unit 10, major). Only such connections lift an app above its share, never
/// past twice it: they began while at most a share's worth waited in all.
///
/// While the network beneath names a proxy of its own (the proxy record's unit S2, [`beneath`]), a direct flow it may
/// carry tries directly first as before, beside Android, and Android's answer is awaited only before the proxy's
/// steps, which need the app (audit m6): a direct way that answers costs nothing more than one load of the setting.
/// The last value says whether the flow went through that proxy.
#[allow(clippy::too_many_lines)]
async fn upstream(
    shared: &Arc<Shared>,
    held: &Held,
    nat: &Mutex<Nat>,
) -> Result<Upstreamed, Unopened> {
    let (app, destination) = (held.parsed.source, held.parsed.destination);
    let replaced = || !lock(nat).holds(held.ticket);
    // DNS over TCP to the network part's address goes the way the app's lookups go, once the network part's encrypted
    // resolver is set: at port 53 to the engine's own listener of it, at any other port (853, Android's opportunistic
    // DNS over TLS, among them) refused, so that Android asks on port 53 (W8, part 1, point 9).
    let lookups = shared.resolver.on() && shared.is_tunnel_dns(destination.ip());
    let direct = |uid: Option<u32>| async move {
        if lookups {
            return Tried::Done(if destination.port() == 53 {
                connect_lookups(shared, TcpLookups::Encrypted(uid)).await
            } else {
                Err(io::ErrorKind::ConnectionRefused.into())
            });
        }
        match shared.target(destination) {
            Some(target) => match shared.beneath_for(destination) {
                None => Tried::Done(connect_tcp(shared, uid, target).await),
                Some(held) => beneath::first(shared, uid, held, target).await,
            },
            None => Tried::Done(Err(io::ErrorKind::NetworkUnreachable.into())),
        }
    };
    let crowded = shared.tcp_waiting.load(Ordering::Acquire) > shared.limits.tcp_share;
    // Tracker blocking needs the app first where it may refuse by the address alone, or where a lookup over TCP is
    // decided for its app (W8, part 3a; ADR 0053, decision 4): nothing leaves before Android named the app.
    let blocking =
        shared.blocking_on() && (lookups || shared.address_tie(destination.ip()).is_some());
    // Android 17's local network (W9, the threat model's fixes, M1): nothing leaves before Android named the app and the
    // app's own grant was read.
    let local = shared.to_local_network(destination);
    if shared.chain().is_some()
        || shared.tunnels.any()
        || shared.tunnels.asks()
        || is_stand_in(destination.ip())
        || crowded
        || blocking
        || local
        || shared.asks_first()
    {
        // The route waits for the app's name: a chained or tunnelled app's connection must not start
        // directly, nor one its app's share may refuse, nor one of an app the network part did not name, which may be
        // a routed app installed again, nor one tracker blocking may refuse, nor one of an app whose internet is cut.
        let uid = owner(shared, TCP, app, destination).await;
        if replaced() {
            return Err(Unopened::Replaced);
        }
        let share = shared.tcp_shares.take(uid).map_err(|_| Unopened::Share)?;
        // An app that its time in use alone lets through is asked about here, before its way is chosen (ADR 0067, decision 3), and
        // within its share: its connections that wait for the phone's answer take no place of another app's.
        shared.passes(uid).await;
        if replaced() {
            return Err(Unopened::Replaced);
        }
        // Before every other rule (ADR 0067, decision 2 (a)): a cut app's lookups over TCP are answered empty by the engine
        // itself, each decided again as it comes, and anything else is reset.
        if shared.cut(uid) {
            if shared.is_tunnel_dns(destination.ip()) && destination.port() == 53 {
                shared.lookup_asked(uid);
                let lookups = TcpLookups::Unnamed(destination, uid);
                let answered = connect_lookups(shared, lookups).await;
                return Ok((uid, answered, Some(share), None, None, false));
            }
            if shared.cut_refuses(uid).await {
                return Ok(refusal_of(uid, Some(share)));
            }
            if replaced() {
                return Err(Unopened::Replaced);
            }
        }
        let _ = held.let_go.set(uid);
        // Option B's prototype counts a stand-in the map does not hold, and refuses every one for a while to an app that
        // tries the range for them (engine/standins_b.rs), before blocking could tell a name held from one that is not.
        #[cfg(feature = "standins-b")]
        if shared.stand_in_refused(uid, destination) {
            return Ok((
                uid,
                Err(io::ErrorKind::ConnectionRefused.into()),
                Some(share),
                None,
                None,
                false,
            ));
        }
        if let Some(entry) = blocked_before(shared, uid, destination) {
            return Ok((
                uid,
                Err(Blocked::error(entry)),
                Some(share),
                None,
                None,
                false,
            ));
        }
        // A lookup Android names no app for, and its DNS over TLS, are decided before the rule for apps the network
        // part did not name, and never refused for having no package (ADR 0058, decision 1): nor by Android 17's
        // local-network rule, which asks for an app's own grant that Android's own resolver, of no package, cannot hold.
        if let Some(unnamed) = shared.lookup_route(uid, TCP, destination) {
            let lookup = shared.is_tunnel_dns(destination.ip());
            if lookup {
                shared.lookup_asked(uid);
            }
            let (upstream, tunnel, proxied) = match unnamed {
                LookupRoute::Route(Route::Tunnel(t)) => {
                    (Err(io::ErrorKind::Other.into()), Some(t), false)
                }
                LookupRoute::Route(Route::Refused | Route::Cut | Route::Tool(_)) => {
                    (Err(io::ErrorKind::ConnectionRefused.into()), None, false)
                }
                // The engine answers them, through the default tunnel or by the encrypted way, local names by the
                // network's resolver (decisions 3, 4 and 6); each query on the connection is decided again by the rule as
                // it stands then (`TcpLookups::Unnamed`): a connection may stay open for ten seconds between queries.
                LookupRoute::Encrypted(_) | LookupRoute::Tunnel(_) => (
                    connect_lookups(shared, TcpLookups::Unnamed(destination, uid)).await,
                    None,
                    false,
                ),
                LookupRoute::Route(Route::Direct) if lookup && shared.resolver.on() => (
                    connect_lookups(shared, TcpLookups::Unnamed(destination, uid)).await,
                    None,
                    false,
                ),
                // Android's DNS over TLS to the provider the user chose, directly (decision 2), or a lookup as before
                // the encrypted resolver (decision 5).
                LookupRoute::Route(Route::Direct) => {
                    let (upstream, proxied) =
                        beneath::finish(shared, direct(uid).await, uid, (&held.flow, destination))
                            .await;
                    (upstream, None, proxied)
                }
            };
            return Ok((uid, upstream, Some(share), None, tunnel, proxied));
        }
        if shared.is_tunnel_dns(destination.ip()) && destination.port() == 53 {
            shared.lookup_asked(uid);
        }
        // Option B's prototype dials a direct app's connection to its stand-in by name, and Android's encrypted DNS to
        // its provider's (engine/standins_b.rs).
        #[cfg(feature = "standins-b")]
        if let Some((upstream, proxied)) =
            super::standins_b::dial_direct(shared, uid, (&held.flow, destination)).await
        {
            return Ok((uid, upstream, Some(share), None, None, proxied));
        }
        // And sends a tunnelled app's into its tunnel, the name resolved there before the SYN leaves (`open`).
        #[cfg(feature = "standins-b")]
        if let Some(t) = super::standins_b::tunnel_of(shared, uid, destination) {
            return Ok((
                uid,
                Err(io::ErrorKind::Other.into()),
                Some(share),
                None,
                Some(t),
                false,
            ));
        }
        let (upstream, via, proxied) = match shared.tcp_route(uid, destination) {
            // Android 17's local network (M1), directly or through the tool, which would reach it under its own grant
            // (E7): an app without its own grant is refused before anything leaves.
            route @ (Route::Direct | Route::Tool(_))
                if local && local_refused(shared, uid, destination).await =>
            {
                let via = if let Route::Tool(chain) = route {
                    Some(chain)
                } else {
                    None
                };
                (Err(io::ErrorKind::ConnectionRefused.into()), via, false)
            }
            Route::Direct => {
                let (upstream, proxied) =
                    beneath::finish(shared, direct(uid).await, uid, (&held.flow, destination))
                        .await;
                (upstream, None, proxied)
            }
            Route::Tool(chain) if lookups => {
                let stream = if destination.port() == 53 {
                    connect_lookups(shared, TcpLookups::Tool(Arc::clone(&chain), uid)).await
                } else {
                    Err(io::ErrorKind::ConnectionRefused.into())
                };
                (stream, Some(chain), false)
            }
            Route::Tool(chain) => (
                connect_through(shared, &chain, uid, destination).await,
                Some(chain),
                false,
            ),
            Route::Tunnel(t) => {
                return Ok((
                    uid,
                    Err(io::ErrorKind::Other.into()),
                    Some(share),
                    None,
                    Some(t),
                    false,
                ));
            }
            Route::Refused | Route::Cut => {
                (Err(io::ErrorKind::ConnectionRefused.into()), None, false)
            }
        };
        return Ok((uid, upstream, Some(share), via, None, proxied));
    }
    // The server is asked at once, beside Android. One that answered first leaves nothing waiting.
    let mut direct = std::pin::pin!(direct(None));
    let mut asked = std::pin::pin!(async {
        let uid = owner(shared, TCP, app, destination).await;
        uid.filter(|_| !replaced())
    });
    let first = tokio::select! {
        biased;
        upstream = &mut direct => Ok(upstream),
        uid = &mut asked => Err(uid),
    };
    // Its app was cut since the server was asked beside Android, by the first cut there is: the try is given up, and counted.
    let given_up = |uid| {
        let _ = held.let_go.set(uid);
        let cut = shared.cut(uid);
        if cut {
            shared.cut_tried(uid, false);
        }
        cut
    };
    let (uid, tried, share) = match first {
        // A flow the network's proxy is still to carry waits for its server on: it takes its app's place too.
        Ok(tried @ Tried::Onward(_)) => {
            let uid = asked.await;
            if replaced() {
                // Nobody waits for the proxy's steps: the direct try is what left the phone.
                let gone = Err(io::ErrorKind::ConnectionAborted.into());
                return Ok((uid, gone, None, None, None, false));
            }
            (uid, tried, Some(shared.tcp_shares.force(uid)))
        }
        Ok(tried) => (asked.await, tried, None),
        Err(uid) => {
            let share = shared.tcp_shares.force(uid);
            if given_up(uid) {
                return Ok(refusal_of(uid, Some(share)));
            }
            (uid, direct.await, Some(share))
        }
    };
    if given_up(uid) {
        return Ok(refusal_of(uid, share));
    }
    let (upstream, proxied) = beneath::finish(shared, tried, uid, (&held.flow, destination)).await;
    Ok((uid, upstream, share, None, None, proxied))
}

/// What a held SYN of the app `uid`, which holds `share`, gets where it is refused: a reset.
fn refusal_of(uid: Option<u32>, share: Option<Place>) -> Upstreamed {
    let refused = io::ErrorKind::ConnectionRefused;
    (uid, Err(refused.into()), share, None, None, false)
}

/// Why [`upstream`] opened nothing, and nothing left the phone.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum Unopened {
    /// The app holds its whole share of the connections that wait for their servers.
    Share,
    /// Another socket's SYN took the connection's place before Android had named its app.
    Replaced,
}

/// What [`upstream`] gives a held SYN: the app, the connection or its error, the place in its app's share, the chain
/// it went through, the tunnel it goes into, and whether it went through the network's own proxy.
type Upstreamed = (
    Option<u32>,
    io::Result<TcpStream>,
    Option<Place>,
    Option<Arc<super::Chain>>,
    Option<u32>,
    bool,
);

/// The row that refuses a connection of `uid` to `destination` before anything leaves (ADR 0053, decision 4): a
/// stand-in's name, which a chained app's SOCKS request to the tool would carry (none for another app's stand-in, a
/// connection to which is refused as one to a stand-in the map does not hold), or an address an answer the network
/// part passed tied to blocked names alone.
pub(super) fn blocked_before(
    shared: &Shared,
    uid: Option<u32>,
    destination: SocketAddr,
) -> Option<usize> {
    if is_stand_in(destination.ip()) {
        let name = lock(&shared.stand_ins).name_for(destination.ip(), uid)?;
        return shared.verdict(uid, &name, super::blocks::Path::Connection);
    }
    let entry = shared.address_verdict(uid, destination.ip())?;
    Counters::add(&shared.counters.blocked_addresses, 1);
    Some(entry)
}

/// The error a connection tracker blocking refused carries, with its row, so that it is told from a server's
/// refusal.
#[derive(Debug)]
pub(super) struct Blocked(pub(super) usize);

impl Blocked {
    pub(super) fn error(entry: usize) -> io::Error {
        io::Error::other(Self(entry))
    }

    /// The row of a connection refused by blocking, if `error` is one's.
    pub(super) fn of(error: &io::Error) -> Option<usize> {
        error
            .get_ref()
            .and_then(|e| e.downcast_ref::<Self>())
            .map(|b| b.0)
    }
}

impl std::fmt::Display for Blocked {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "refused by tracker blocking")
    }
}

impl std::error::Error for Blocked {}

/// A held SYN whose app holds its whole share of the connections waiting for their servers: dropped,
/// as by a full queue, and counted, and its port freed at once, since it never reached Android's
/// stack. The app's stack sends it again, by then perhaps with room. A connection to the server, if one
/// was being made, is given up with it.
fn refused(held: &Held, shared: &Shared, nat: &Mutex<Nat>) {
    lock(nat).release(held.ticket);
    Counters::add(&shared.counters.tcp_refused, 1);
}

/// Accepts the rewritten connections and relays each over the upstream connection opened for it.
///
/// `address` is the listener's, the tunnel's own. Only a connection from `fake`, the address the
/// engine rewrites the apps' connections to come from, is one of them. The listener is on the tunnel's
/// own address, which any app can reach directly, from a source port it picks: matched by port alone,
/// such a connection could take the upstream connection waiting for another app's, and be counted in
/// the log under that app. Anything else is closed at once and counted.
///
/// The loop never ends while the engine runs (ADR 0044, unit 12b). Before, the first error ended it
/// and dropped the listener, and every connection the engine rewrote after was refused for the rest of
/// the run: on the Android 15 emulator, Android's netd destroyed the sockets on the tunnel's address
/// when the tunnel was set up again with the same addresses, the listener among them. A listener that
/// no longer listens is closed and another bound (`bind_anew`), and so is one when `first` is `None`,
/// the first bind having failed. One that still listens accepts again: at once after an error of one
/// connection, and after a pause when descriptors or memory lacked for a moment, the connections in its
/// queue waiting there meanwhile.
pub(super) async fn accept(
    first: Option<TcpListener>,
    (address, fake): (IpAddr, IpAddr),
    pending: Pending,
    shared: Arc<Shared>,
    nat: Arc<Mutex<Nat>>,
) {
    let listening = shared.listener(address.is_ipv4());
    let mut listener = first;
    let mut pause = Pause::new(Pause::LONGEST);
    // Whether a listener stopped listening and none has been bound since, and whether the one now was
    // bound after one stopped and has accepted nothing since.
    let (mut lost, mut rebound) = (false, false);
    loop {
        let Some(current) = listener.as_ref() else {
            // A listener bound anew that stops listening before it accepted anything is bound anew again
            // only after a pause, so that nothing turns in a tight loop.
            if rebound {
                pause.wait().await;
            }
            listener = Some(bind_anew(address, listening).await);
            if lost {
                Counters::add(&shared.counters.listener_recoveries, 1);
                (lost, rebound) = (false, true);
            }
            continue;
        };
        let (app, peer) = match current.accept().await {
            Ok(accepted) => accepted,
            Err(error) if listens(current, &error) => {
                Counters::add(&shared.counters.listener_recoveries, 1);
                if lacks(&error) {
                    pause.wait().await;
                }
                continue;
            }
            Err(_) => {
                // Closed before another is bound: a socket bound to a port by its number holds it
                // until it is closed. None listens meanwhile (`Listening::lost`).
                listening.lost();
                listener = None;
                lost = true;
                continue;
            }
        };
        pause.reset();
        rebound = false;
        if peer.ip() != fake {
            Counters::add(&shared.counters.strangers, 1);
            drop(app);
            continue;
        }
        let port = peer.port();
        let Some(upstream) = lock(&pending).remove(&port) else {
            continue;
        };
        let Some(entry) = lock(&nat).by_fake(port, Instant::now()) else {
            // The rewriting was forgotten meanwhile: the flow ends here, and in the log too.
            shared.finish(upstream.opened.id);
            continue;
        };
        // From now on the relay alone ends the connection, and its rewriting with it.
        lock(&nat).relayed(port);
        let ticket = Ticket {
            port,
            serial: entry.serial,
        };
        let (shared, nat) = (Arc::clone(&shared), Arc::clone(&nat));
        let id = upstream.opened.id;
        tokio::spawn(async move {
            let mut broken = false;
            let over = |broke| {
                lock(&nat).ended(ticket);
                broken = broke;
            };
            if let Some(entry) = relay(app, upstream, &shared, over).await {
                shared.blocked_flow(id, entry);
            }
            let mut linger = shared.limits.close_linger;
            let mut wait = SETTLES;
            while broken && !linger.is_zero() {
                let now = wait.min(linger);
                linger -= now;
                wait *= 2;
                tokio::time::sleep(now).await;
                broken = tell(&shared, &nat, ticket).await;
            }
            // What Android's stack still holds for the app, then its last FIN and ACK, still pass the
            // tunnel and need rewriting for a while; then the port is free. Only then is the flow's last
            // segment written: earlier, the packets of that while were counted after it, and missing
            // from the log (up to a socket's send buffer on each download).
            tokio::time::sleep(linger).await;
            lock(&nat).remove_if(ticket, Instant::now());
            shared.finish_closed(id);
        });
    }
}

/// Notes what a segment of the app's says of its end of the connection behind the fake port `port`, for [`tell`]: what it has, or
/// that the app reset it.
fn spoke(nat: &mut Nat, port: u16, packet: &[u8], parsed: &Packet) {
    let flags = packet::tcp_flags(packet, parsed);
    if flags & RST != 0 {
        nat.app_reset(port);
    } else if flags & ACK != 0 {
        nat.acknowledged(port, packet::tcp_acknowledgement(packet, parsed));
    }
}

/// How long after a connection broke off its app is first asked ([`tell`]): by then what was on its way has passed. Then after
/// twice as long each time, while no answer came.
const SETTLES: Duration = Duration::from_secs(1);

/// Has the app's end of a connection that broke off reset, where it is not yet. The engine's own socket resets it as it ends,
/// but once, in a segment that nothing sends again; and one that was reset itself says nothing. An app that only reads sends
/// nothing that would be answered, and would wait for as long as its patience lasts. What number it expects is its kernel's
/// alone to say, since its last segments may be lost too: so it is asked as a keepalive asks, by a segment from before its
/// window, which every stack answers with an acknowledgement (RFC 9293 3.10.7.4). The engine answers that one with a reset, as
/// any segment of a connection it does not know. An app whose end is closed already answers with a reset, and nothing more
/// follows. Whether it was asked: not once it has answered.
async fn tell(shared: &Shared, nat: &Mutex<Nat>, ticket: Ticket) -> bool {
    let broken = lock(nat).broken(ticket);
    let (Some(tun), Some((app, server, before))) = (shared.tunnels.engines(), broken) else {
        return false;
    };
    let Some(probe) = packet::tcp_probe(server, app, before) else {
        return false;
    };
    if let Some(segments) = lock(&shared.wire).get(&ticket.port) {
        segments.answered(probe.len());
    }
    super::send_to_app(&tun, shared, &probe).await;
    true
}

/// Whether `listener` still listens after `error`: `EINVAL` says it does not, as `accept` answers on a
/// socket that no longer listens, and so does `SO_ACCEPTCONN` at 0, as after `SOCK_DESTROY`. One whose
/// state cannot be read is taken as not listening: a new one takes its place.
fn listens(listener: &TcpListener, error: &io::Error) -> bool {
    error.raw_os_error() != Some(nix::libc::EINVAL)
        && getsockopt(listener, sockopt::AcceptConn).unwrap_or(false)
}

/// Whether an error of a listener that still listens is a lack of descriptors or memory, which lasts a
/// while: then the listener pauses before it accepts again. Any other, as `accept(2)`'s errors of one
/// connection (`ECONNABORTED`, `EPROTO`, `ENETDOWN`, `EHOSTUNREACH` and the like), took that connection
/// off the queue, and the next is accepted at once.
fn lacks(error: &io::Error) -> bool {
    use nix::libc::{EMFILE, ENFILE, ENOBUFS, ENOMEM};
    matches!(
        error.raw_os_error(),
        Some(EMFILE | ENFILE | ENOBUFS | ENOMEM)
    )
}

/// A listener on the tunnel's address `address`, in the place of one that stopped listening or was
/// never bound (ADR 0044, unit 12b), on a port the kernel picks, of a new generation (`Listening`), so
/// that nothing rewritten to the last one before it stopped is the engine's again unless the relay
/// holds it. Until one is bound the port the engine rewrites to is 0: a new connection is refused, never
/// rewritten to a port another app may hold. Never on the old port: with generations it would keep
/// nothing valid, and another app that bound it with `SO_REUSEADDR` in the moment no listener held it
/// keeps it bound beside the new listener, and can connect from it (third round, nit 1).
///
/// An attempt that fails, as when the process is out of descriptors, or the address is gone, is made
/// again after a pause, from 10 ms doubling up to a minute, or at once, after 10 ms, when an app's SYN
/// finds no listener: an address that stays gone, as on a tunnel with none of this version, costs a
/// wake-up a minute, and a listener lacking when an app needs one is bound as soon as it can be.
async fn bind_anew(address: IpAddr, listening: &Listening) -> TcpListener {
    let mut pause = Pause::new(Pause::LONGEST_BIND);
    loop {
        if let Ok((listener, port)) = bind(SocketAddr::new(address, 0)) {
            listening.bound(port);
            return listener;
        }
        tokio::select! {
            () = pause.wait() => {}
            () = listening.wanted.notified() => tokio::time::sleep(Pause::FIRST).await,
        }
    }
}

/// The pause before the accept loop tries again: 10 ms at first, doubling up to `longest`, and 10 ms
/// again once a connection is accepted. Bounded, so that a listener that lacks descriptors for a while
/// tries about once a second, and a lack that ends is noticed within a second.
struct Pause {
    next: Duration,
    longest: Duration,
}

impl Pause {
    const FIRST: Duration = Duration::from_millis(10);
    /// The longest pause before a listener that still listens accepts again.
    const LONGEST: Duration = Duration::from_secs(1);
    /// The longest pause before a listener is bound again, which an app's SYN cuts short.
    const LONGEST_BIND: Duration = Duration::from_secs(64);

    fn new(longest: Duration) -> Self {
        Self {
            next: Self::FIRST,
            longest,
        }
    }

    async fn wait(&mut self) {
        tokio::time::sleep(self.next).await;
        self.next = (self.next * 2).min(self.longest);
    }

    fn reset(&mut self) {
        self.next = Self::FIRST;
    }
}

/// How one direction of a relayed connection ended.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum End {
    /// Its sender closed it cleanly: the other side gets a FIN.
    Clean,
    /// Reading or writing failed, as when either side reset the connection.
    Failed,
    /// Tracker blocking refused it, by the row given (ADR 0053): both sides get a reset.
    Blocked(usize),
    /// Its app's internet is cut (ADR 0067): the same.
    Cut,
}

/// Relays one connection both ways, counting the bytes as they pass, until both directions end; the
/// caller writes the flow's last segment once the tunnel is done with it. The app's first bytes are
/// read for a TLS hello (at most [`crate::tls::MAX_HELLO`]), even when DNS named the flow, since only the
/// hello tells whether ECH hid the name; nothing is held back for that, so a protocol in which the
/// server speaks first is not delayed.
///
/// A direction that ends cleanly closes the other side's writing with a FIN, and the other direction
/// goes on. One that fails, as when the server or the app resets the connection, ends both sides with
/// a reset (no linger), so that the app can tell a cut-off answer from a finished one (review finding
/// 21).
/// What the engine's listener still held for the app is discarded then, as a reset discards it.
///
/// Tracker blocking (W8, part 3a; ADR 0053, decision 4) holds the app's first bytes while they read as an
/// unfinished TLS hello or plain HTTP request head, at most [`super::blocks::HOLD`], and writes nothing of them
/// upstream, or to the user's tool, until their name is decided ([`Gate`]); a flow it refuses, then or at a later
/// byte either way, ends with a reset on both sides, and its row is returned. The user's tool's own flows are never held,
/// nor are those of no named app that are not covered or may be a tool's ([`Shared::gate`]).
///
/// Once the app has closed its side, nothing reads its socket any more, and its kernel lets the socket go after
/// `tcp_fin_timeout` (60 s) without a word, while the server may keep its own side open. The next app given the port then
/// has its SYN answered by the engine's socket, whose kernel its own resets: the relay watches for that reset, and ends,
/// so that the app's next SYN begins a connection of its own.
///
/// A connection whose app's internet is cut ends with a reset on both sides, as a blocked one: at once where the user cut the
/// app or the network changed to one it is cut on, idle or not, and at its next byte either way where the app's time ran
/// out (ADR 0067, decision 2 (d)). The wake-up costs each relay one waiter of one `Notify` they all share, 64 bytes
/// beside its two buffers of 16 KiB, and nothing allocated. A connection to the engine's own listener of lookups lives on: each
/// query on it is decided there.
///
/// `over` is told as soon as no byte is relayed any more, before a reset waits for what a side was already given, and whether
/// the connection broke off rather than ended.
#[allow(clippy::too_many_lines)]
async fn relay(
    mut app: TcpStream,
    mut upstream: Upstream,
    shared: &Arc<Shared>,
    over: impl FnOnce(bool),
) -> Option<usize> {
    let _ = app.set_nodelay(true);
    let _ = upstream.stream.set_nodelay(true);
    // The row that names the flow, once its first bytes named it: the server's side is decided by it again too.
    let named = std::sync::atomic::AtomicUsize::new(usize::MAX);
    let opened = upstream.opened;
    let served =
        shared.is_tunnel_dns(opened.destination.ip()) && shared.resolver.serves(&upstream.stream);
    let cut = async || !served && !shared.passes(opened.uid).await;
    let ended = {
        let (app_read, app_write) = app.split();
        let (mut up_read, mut up_write) = upstream.stream.split();
        let bytes = upstream.bytes.as_ref();
        // A declared proxy's request waits here for the server's reply, which confirms it or not (ADR 0052).
        let handshake = std::sync::Mutex::new(Handshake::default());
        let up = async {
            let mut app_read = app_read;
            let end = async {
                // Zeroed when dropped: a proxy's credentials may have passed through it (ADR 0052).
                let mut buffer = Zeroizing::new(vec![0u8; 16 * 1024]);
                let messenger = opened.sniffs.then(|| shared.family(opened.uid)).flatten();
                let mut sniff = Some(Sniff::new(opened.sniffs, messenger));
                let mut gate = shared.gate(opened.uid, opened.destination.ip());
                loop {
                    let read = match gate.as_ref().and_then(Gate::until) {
                        Some(until) => {
                            tokio::time::timeout_at(until, app_read.read(&mut buffer)).await
                        }
                        None => Ok(app_read.read(&mut buffer).await),
                    };
                    if cut().await {
                        return End::Cut;
                    }
                    let n = match read {
                        // The hold ran out: what it held goes on unread (`blocks::HOLD`).
                        Err(_) => {
                            let held = gate.as_mut().map(Gate::ran_out).unwrap_or_default();
                            if up_write.write_all(&held).await.is_err() {
                                return End::Failed;
                            }
                            #[cfg(feature = "lab-trace")]
                            let _held = super::labtrace::Held::now();
                            counted_up(shared, bytes, held.len());
                            continue;
                        }
                        Ok(Ok(0)) => break,
                        Ok(Ok(n)) => n,
                        Ok(Err(_)) => return End::Failed,
                    };
                    if let Some(reading) = sniff.as_mut() {
                        for found in reading.feed(&buffer[..n]) {
                            shared.found(opened, found, &handshake);
                        }
                        if reading.done() {
                            sniff = None;
                        }
                    }
                    let step = gate.as_mut().map(|g| {
                        let step = g.feed(shared, &buffer[..n]);
                        if let Some(entry) = g.entry() {
                            named.store(entry, Ordering::Relaxed);
                        }
                        step
                    });
                    #[cfg(feature = "lab-trace")]
                    let release = matches!(step, Some(Step::Release(_)));
                    let released;
                    let out: &[u8] = match step {
                        None | Some(Step::Through) => &buffer[..n],
                        Some(Step::Hold) => {
                            Counters::add(&shared.counters.blocking_holds, 1);
                            continue;
                        }
                        Some(Step::Release(held)) => {
                            released = held;
                            &released
                        }
                        Some(Step::Block(entry)) => return End::Blocked(entry),
                    };
                    if up_write.write_all(out).await.is_err() {
                        return End::Failed;
                    }
                    #[cfg(feature = "lab-trace")]
                    let _held = super::labtrace::Held::when(release);
                    counted_up(shared, bytes, out.len());
                }
                // The app closed its side while its start was held: what it sent goes on, then its FIN.
                let held = gate.as_mut().map(Gate::ran_out).unwrap_or_default();
                if !held.is_empty() {
                    if up_write.write_all(&held).await.is_err() {
                        return End::Failed;
                    }
                    #[cfg(feature = "lab-trace")]
                    let _held = super::labtrace::Held::now();
                    counted_up(shared, bytes, held.len());
                }
                let _ = up_write.shutdown().await;
                End::Clean
            }
            .await;
            // Given back once the app closed its side: its socket is watched from then on.
            (end, app_read)
        };
        let down = async {
            let mut buffer = vec![0u8; 16 * 1024];
            // The server's first bytes, for a declared proxy's handshake.
            let mut replying = opened.sniffs;
            loop {
                let n = match up_read.read(&mut buffer).await {
                    Ok(0) => break,
                    Ok(n) => n,
                    Err(_) => return End::Failed,
                };
                if cut().await {
                    return End::Cut;
                }
                #[cfg(feature = "lab-trace")]
                let read = super::labtrace::stamp(&*shared.clock);
                if replying {
                    replying = shared.replied(opened, &buffer[..n], &handshake);
                }
                // A flow whose row blocks it again, as after the user blocked its app again, ends at its next
                // byte either way (ADR 0053, decision 4: an HTTP/2 connection pools many requests); one of no named app
                // too, as after a pause.
                let entry = named.load(Ordering::Relaxed);
                if entry != usize::MAX
                    && let Some(uid) = shared.blocked_as(opened.uid)
                    && shared.still_blocks(uid, entry)
                {
                    return End::Blocked(entry);
                }
                if give(app_write.as_ref(), &buffer[..n], shared)
                    .await
                    .is_err()
                {
                    return End::Failed;
                }
                Counters::add(&shared.counters.bytes_down, n as u64);
                if let Some(bytes) = bytes {
                    #[cfg(feature = "lab-trace")]
                    let _read = super::labtrace::At::set(read);
                    bytes.down(shared, n, 0);
                }
            }
            shared.hold.passed().await;
            let _ = socket2::SockRef::from(app_write.as_ref()).shutdown(std::net::Shutdown::Write);
            End::Clean
        };
        tokio::pin!(up, down);
        let (mut up_end, mut down_end) = (None, None);
        let mut closed: Option<ReadHalf<'_>> = None;
        let mut news = std::pin::pin!(shared.cut_news());
        'ends: loop {
            // At its start too: it was cut since its server accepted. The next news are waited for before it is asked.
            if !served && shared.cut_off(opened.uid) {
                break End::Cut;
            }
            tokio::select! {
                (end, half) = &mut up, if up_end.is_none() => {
                    up_end = Some(end);
                    closed = Some(half);
                }
                end = &mut down, if down_end.is_none() => down_end = Some(end),
                () = gone(closed.as_ref()), if closed.is_some() => up_end = Some(End::Failed),
                () = &mut news => {
                    news.set(shared.cut_news());
                    continue;
                }
            }
            // Whichever side closes first, what it sent just before is the connection's end, no sign that it is kept.
            if let Some(bytes) = bytes {
                bytes.closes(shared);
            }
            for end in [up_end, down_end] {
                if let Some(refused @ (End::Blocked(_) | End::Cut)) = end {
                    break 'ends refused;
                }
            }
            if up_end == Some(End::Failed) || down_end == Some(End::Failed) {
                break End::Failed;
            }
            if up_end.is_some() && down_end.is_some() {
                break End::Clean;
            }
        }
    };
    over(ended != End::Clean);
    if let End::Blocked(_) | End::Cut = ended {
        // Nothing to drain: what the app sent of a blocked flow never went upstream, and nothing more of a cut one leaves.
        let _ = app.set_zero_linger();
        let _ = upstream.stream.set_zero_linger();
        return if let End::Blocked(entry) = ended {
            Some(entry)
        } else {
            None
        };
    }
    if ended == End::Failed {
        Counters::add(&shared.counters.resets, 1);
        // On a real network the bytes a side was already given reach it before the reset that follows
        // them; here they may still wait in the socket toward it, which a reset would discard (CI,
        // 2026-11-12: a download lost its last 8 %). So the reset waits for them first.
        drain(&app).await;
        drain(&upstream.stream).await;
        let _ = app.set_zero_linger();
        let _ = upstream.stream.set_zero_linger();
    }
    None
}

/// Writes `bytes` to the app, and nothing while what the apps download is held ([`super::hold`]).
async fn give(app: &TcpStream, mut bytes: &[u8], shared: &Shared) -> io::Result<()> {
    while !bytes.is_empty() {
        shared.hold.passed().await;
        match app.try_write(bytes) {
            Ok(0) => return Err(io::ErrorKind::WriteZero.into()),
            Ok(n) => bytes = &bytes[n..],
            Err(error) if error.kind() == io::ErrorKind::WouldBlock => app.writable().await?,
            Err(error) => return Err(error),
        }
    }
    Ok(())
}

/// Returns once the socket of an app that has closed its side, `closed`, is reset: its kernel holds it no more.
async fn gone(closed: Option<&ReadHalf<'_>>) {
    match closed {
        // An error the descriptor reports, or one of asking it: the socket is of no more use either way.
        Some(half) => drop(half.ready(Interest::ERROR).await),
        None => std::future::pending().await,
    }
}

/// Counts `n` of the app's bytes written upstream.
fn counted_up(shared: &Shared, bytes: Option<&Arc<FlowBytes>>, n: usize) {
    Counters::add(&shared.counters.bytes_up, n as u64);
    if let Some(bytes) = bytes {
        bytes.up(shared, n, 0);
    }
}

/// How long a reset waits for the bytes already given to a side to leave its socket.
const DRAIN: Duration = Duration::from_secs(2);

/// Waits until `stream` holds no unsent bytes, or its peer is gone, or [`DRAIN`] passes. With
/// `TCP_NOTSENT_LOWAT` at 1, the kernel reports the socket writable only once nothing waits to be sent.
pub(super) async fn drain(stream: &TcpStream) {
    if socket2::SockRef::from(stream)
        .set_tcp_notsent_lowat(1)
        .is_err()
    {
        return;
    }
    let until = tokio::time::Instant::now() + DRAIN;
    while tokio::time::Instant::now() < until {
        let mut fds = [PollFd::new(stream.as_fd(), PollFlags::POLLOUT)];
        if poll(&mut fds, PollTimeout::ZERO).is_ok_and(|n| n > 0)
            && fds[0].revents().is_some_and(|events| {
                events.intersects(PollFlags::POLLOUT | PollFlags::POLLERR | PollFlags::POLLHUP)
            })
        {
            return;
        }
        tokio::time::sleep(Duration::from_millis(10)).await;
    }
}

/// The relay of the app's end `app` and `upstream`, spawned as `accept` spawns it: for the lab trace's tests of its
/// hooks in [`relay`] (`labtrace::tests`).
#[cfg(all(test, feature = "lab-trace"))]
pub(super) fn spawn_relay(
    app: TcpStream,
    upstream: Upstream,
    shared: &Arc<Shared>,
) -> tokio::task::JoinHandle<Option<usize>> {
    let shared = Arc::clone(shared);
    tokio::spawn(async move { relay(app, upstream, &shared, |_| {}).await })
}

#[cfg(test)]
mod tests {
    use super::super::clock::ManualClock;
    use super::super::tests::shared;
    use super::super::{DnsUse, logbook::SEGMENT_MS};
    use super::*;
    use crate::log::Record;

    /// 2026-11-17, 22:10 UTC.
    const EVENING: u64 = 1_794_873_600_000 + (22 * 60 + 10) * 60_000;
    /// 06:16 the next morning, after a night's sleep.
    const MORNING: u64 = EVENING + (8 * 60 + 6) * 60_000;

    /// A relayed connection between two pairs of loopback sockets: the app's end, the server's, and
    /// the flow's bytes, with the log's clock at 22:10.
    async fn relayed(shared: &Arc<Shared>) -> io::Result<(TcpStream, TcpStream, Arc<FlowBytes>)> {
        let pair = || async {
            let listener = TcpListener::bind((std::net::Ipv4Addr::LOCALHOST, 0)).await?;
            let near = TcpStream::connect(listener.local_addr()?).await?;
            let (far, _) = listener.accept().await?;
            io::Result::Ok((near, far))
        };
        let (app, app_end) = pair().await?;
        let (upstream, server) = pair().await?;
        let (upstream, bytes) =
            recorded(shared, (app.local_addr()?, server.local_addr()?), upstream);
        let shared = Arc::clone(shared);
        tokio::spawn(async move { relay(app_end, upstream, &shared, |_| {}).await });
        Ok((app, server, bytes))
    }

    /// The upstream connection `stream` of a flow between two ends, recorded as the engine records one, with its bytes.
    fn recorded(
        shared: &Shared,
        (app, destination): (SocketAddr, SocketAddr),
        stream: TcpStream,
    ) -> (Upstream, Arc<FlowBytes>) {
        let Some(bytes) = shared.record(Flow {
            id: 1,
            protocol: TCP,
            app,
            destination,
            uid: Some(10_123),
            outcome: Outcome::Opened,
            name: None,
            named_by: NamedBy::Unknown,
            dns_name: None,
            came_in: false,
            ech: Ech::Absent,
            dns: DnsUse::None,
            resolver: None,
            network: None,
            via: crate::engine::Via::Direct,
            proxy: None,
            blocked: None,
        }) else {
            unreachable!("an open flow is live")
        };
        let opened = Opened {
            id: 1,
            port: destination.port(),
            destination,
            sniffs: true,
            dns: DnsUse::None,
            uid: Some(10_123),
            dns_held_until: Duration::ZERO,
        };
        let upstream = Upstream {
            stream,
            opened,
            bytes: Some(Arc::clone(&bytes)),
        };
        (upstream, bytes)
    }

    /// An app closed its side and the server keeps its own open: once the app's kernel resets the app's socket, as it does
    /// where it has none left on those ends, the relay is over, and says so at once, though the server sends nothing. Until
    /// then the server may still answer an app that only closed its side.
    #[tokio::test(flavor = "current_thread")]
    async fn a_relay_whose_app_is_gone_ends_though_its_server_keeps_its_side() -> io::Result<()> {
        let pair = || async {
            let listener = TcpListener::bind((std::net::Ipv4Addr::LOCALHOST, 0)).await?;
            let near = TcpStream::connect(listener.local_addr()?).await?;
            let (far, _) = listener.accept().await?;
            io::Result::Ok((near, far))
        };
        let shared = Arc::new(shared());
        let (mut app, app_end) = pair().await?;
        let (upstream, mut server) = pair().await?;
        let (upstream, _) = recorded(&shared, (app.local_addr()?, server.local_addr()?), upstream);
        let over = Arc::new(std::sync::atomic::AtomicBool::new(false));
        let task = {
            let (shared, over) = (Arc::clone(&shared), Arc::clone(&over));
            tokio::spawn(async move {
                relay(app_end, upstream, &shared, |_| {
                    over.store(true, Ordering::Release);
                })
                .await
            })
        };
        app.write_all(b"asks").await?;
        app.shutdown().await?;
        let mut got = [0u8; 4];
        server.read_exact(&mut got).await?;
        assert_eq!(server.read(&mut got).await?, 0, "the app's close passed on");
        tokio::time::sleep(Duration::from_millis(200)).await;
        assert!(
            !over.load(Ordering::Acquire),
            "over while the server may answer"
        );
        server.write_all(b"said").await?;
        app.read_exact(&mut got).await?;
        assert_eq!(&got, b"said");
        app.set_zero_linger()?;
        drop(app);
        let ended = tokio::time::timeout(Duration::from_secs(2), task).await;
        assert!(ended.is_ok(), "the relay stayed with an app that is gone");
        assert!(over.load(Ordering::Acquire));
        drop(server);
        Ok(())
    }

    /// A relay an app reset says that it is over before it waits for the server to take what it was given: the next app
    /// on those ends need not wait for that.
    #[tokio::test(flavor = "current_thread")]
    async fn a_relay_is_over_before_its_reset_waits_for_what_a_side_was_given() -> io::Result<()> {
        let shared = Arc::new(shared());
        let listener = TcpListener::bind((std::net::Ipv4Addr::LOCALHOST, 0)).await?;
        let mut app = TcpStream::connect(listener.local_addr()?).await?;
        let (app_end, _) = listener.accept().await?;
        // A server that reads nothing, with little room, and an engine's socket with much.
        let small = TcpSocket::new_v4()?;
        small.set_recv_buffer_size(4_096)?;
        small.bind(SocketAddr::from(([127, 0, 0, 1], 0)))?;
        let slow = small.listen(1)?;
        let near = TcpSocket::new_v4()?;
        near.set_send_buffer_size(1 << 20)?;
        let upstream = near.connect(slow.local_addr()?).await?;
        let (_server, _) = slow.accept().await?;
        let ends = (app.local_addr()?, slow.local_addr()?);
        let (upstream, _) = recorded(&shared, ends, upstream);
        let (told, over) = tokio::sync::oneshot::channel();
        let relaying = Arc::clone(&shared);
        let task = tokio::spawn(async move {
            relay(app_end, upstream, &relaying, |_| {
                let _ = told.send(());
            })
            .await
        });
        app.write_all(&vec![0x5a; 100_000]).await?;
        tokio::time::sleep(Duration::from_millis(300)).await;
        app.set_zero_linger()?;
        drop(app);
        let over = tokio::time::timeout(Duration::from_secs(1), over).await;
        assert!(matches!(over, Ok(Ok(()))), "not over: {over:?}");
        assert!(!task.is_finished(), "nothing was left to wait for");
        let _ = task.await;
        Ok(())
    }

    /// The first side of a relayed connection that closes, whichever it is, is noted with its second for the rule of connections
    /// kept open (`standing`), while the other side goes on; and nothing is while both are open.
    #[tokio::test(flavor = "current_thread")]
    async fn a_relay_notes_when_its_first_side_closes() -> io::Result<()> {
        for the_app in [true, false] {
            let clock = ManualClock::at(EVENING);
            let mut shared = shared();
            shared.clock = clock.clone();
            let shared = Arc::new(shared);
            let (mut app, mut server, bytes) = relayed(&shared).await?;
            let mut got = [0u8; 8];
            server.write_all(b"hello").await?;
            app.read_exact(&mut got[..5]).await?;
            assert_eq!(bytes.closed(), None);
            clock.set(EVENING + 7_000);
            let (closing, open) = if the_app {
                (&mut app, &mut server)
            } else {
                (&mut server, &mut app)
            };
            closing.shutdown().await?;
            assert_eq!(open.read(&mut got).await?, 0, "its FIN");
            for _ in 0..100 {
                if bytes.closed().is_some() {
                    break;
                }
                tokio::time::sleep(Duration::from_millis(5)).await;
            }
            assert_eq!(bytes.closed(), Some(EVENING / 1_000 + 7), "{the_app}");
            // The other side ends later: the first stays.
            clock.set(EVENING + 60_000);
            open.shutdown().await?;
            assert_eq!(closing.read(&mut got).await?, 0);
            tokio::time::sleep(Duration::from_millis(20)).await;
            assert_eq!(bytes.closed(), Some(EVENING / 1_000 + 7));
        }
        Ok(())
    }

    /// The log's segments written so far, as (start, end, bytes), and where the open one starts.
    fn cut_so_far(shared: &Shared) -> (Vec<(u64, u64, [u64; 4])>, u64) {
        let written = lock(&shared.pending_log)
            .iter()
            .filter_map(|r| match r {
                Record::Segment {
                    start, end, bytes, ..
                } => Some((*start, *end, *bytes)),
                Record::Lookups { .. } => None,
            })
            .collect();
        (written, lock(&shared.live)[&1].start)
    }

    /// A night's sleep ended by the server's bytes on a relayed connection, as by a push message: the
    /// relay cuts the flow's segment at 22:15 before it counts them, and they go in the segment of 06:15.
    #[tokio::test(flavor = "current_thread")]
    async fn a_sleep_ended_by_the_servers_bytes_is_cut_by_the_relay_before_it_counts()
    -> io::Result<()> {
        let clock = ManualClock::at(EVENING);
        let mut shared = shared();
        shared.clock = clock.clone();
        let shared = Arc::new(shared);
        let (mut app, mut server, bytes) = relayed(&shared).await?;
        let mut got = [0u8; 64];
        server.write_all(b"evening").await?;
        app.read_exact(&mut got[..7]).await?;
        clock.set(MORNING);
        server.write_all(b"push message").await?;
        app.read_exact(&mut got[..12]).await?;
        for _ in 0..100 {
            if bytes.now()[1] == 19 {
                break;
            }
            tokio::task::yield_now().await;
        }
        let quarter = |t: u64| t / SEGMENT_MS * SEGMENT_MS;
        assert_eq!(
            cut_so_far(&shared),
            (
                vec![(EVENING, quarter(EVENING) + SEGMENT_MS, [0, 7, 0, 0])],
                quarter(MORNING)
            )
        );
        assert_eq!(bytes.now(), [0, 19, 0, 0]);
        Ok(())
    }

    /// The same, ended by the app's bytes.
    #[tokio::test(flavor = "current_thread")]
    async fn a_sleep_ended_by_the_apps_bytes_is_cut_by_the_relay_before_it_counts() -> io::Result<()>
    {
        let clock = ManualClock::at(EVENING);
        let mut shared = shared();
        shared.clock = clock.clone();
        let shared = Arc::new(shared);
        let (mut app, mut server, bytes) = relayed(&shared).await?;
        let mut got = [0u8; 64];
        app.write_all(b"evening").await?;
        server.read_exact(&mut got[..7]).await?;
        clock.set(MORNING);
        app.write_all(b"good morning").await?;
        server.read_exact(&mut got[..12]).await?;
        // The relay counts after its write, which the server's read can come before: it is counted by
        // the time the relay waits for the app again.
        for _ in 0..100 {
            if bytes.now()[0] == 19 {
                break;
            }
            tokio::task::yield_now().await;
        }
        let quarter = |t: u64| t / SEGMENT_MS * SEGMENT_MS;
        assert_eq!(
            cut_so_far(&shared),
            (
                vec![(EVENING, quarter(EVENING) + SEGMENT_MS, [7, 0, 0, 0])],
                quarter(MORNING)
            )
        );
        assert_eq!(bytes.now(), [19, 0, 0, 0]);
        Ok(())
    }

    /// Tracker blocking on for the row `tracker.example`, covering the app 10123 and the flows of no named app, and paused
    /// until `paused_until`.
    fn tracker_blocked(paused_until: Duration) -> super::super::BlockSetting {
        super::super::BlockSetting {
            on: true,
            table: Some(Arc::new(crate::blocking::tests::table(&[(
                "tracker.example",
                "block",
            )]))),
            covered: vec![10_123, super::super::blocks::UNNAMED],
            paused_until,
            ..super::super::BlockSetting::default()
        }
    }

    /// A relayed connection of `uid` as [`relayed`] makes one, with tracker blocking as `shared` has it: the app's end, the
    /// server's, and the relay's task, which says the row that refused the flow, if one did.
    async fn relayed_of(
        shared: &Arc<Shared>,
        uid: Option<u32>,
    ) -> io::Result<(TcpStream, TcpStream, tokio::task::JoinHandle<Option<usize>>)> {
        let pair = || async {
            let listener = TcpListener::bind((std::net::Ipv4Addr::LOCALHOST, 0)).await?;
            let near = TcpStream::connect(listener.local_addr()?).await?;
            let (far, _) = listener.accept().await?;
            io::Result::Ok((near, far))
        };
        let (app, app_end) = pair().await?;
        let (upstream, server) = pair().await?;
        let destination = server.local_addr()?;
        let upstream = Upstream {
            stream: upstream,
            opened: Opened {
                id: 1,
                port: destination.port(),
                destination,
                sniffs: true,
                dns: DnsUse::None,
                uid,
                dns_held_until: Duration::ZERO,
            },
            bytes: None,
        };
        let shared = Arc::clone(shared);
        let task = tokio::spawn(async move { relay(app_end, upstream, &shared, |_| {}).await });
        Ok((app, server, task))
    }

    /// [`relayed_of`] with tracker blocking on and not paused.
    async fn relayed_blocking(
        uid: u32,
    ) -> io::Result<(TcpStream, TcpStream, tokio::task::JoinHandle<Option<usize>>)> {
        let shared = Arc::new(shared());
        shared.set_blocking(tracker_blocked(Duration::ZERO));
        relayed_of(&shared, Some(uid)).await
    }

    /// A flow named while blocking was paused goes on, and once the pause ended it stops at its next byte from either side:
    /// one of no named app (ADR 0053, 5 (b), as amended on 2026-12-23) as an app's.
    #[tokio::test(flavor = "current_thread")]
    async fn a_flow_named_in_the_pause_ends_at_its_next_byte_from_either_side() -> io::Result<()> {
        for uid in [Some(10_123), None] {
            for from_the_server in [true, false] {
                let shared = Arc::new(shared());
                shared.set_blocking(tracker_blocked(Duration::MAX));
                let (mut app, mut server, task) = relayed_of(&shared, uid).await?;
                let hello = crate::tls::tests::hello("tracker.example", 16 * 1024);
                app.write_all(&hello).await?;
                assert_eq!(read_all(&mut server).await, hello, "in the pause: {uid:?}");
                server.write_all(b"an answer").await?;
                assert_eq!(read_all(&mut app).await, b"an answer", "{uid:?}");
                shared.set_blocking(tracker_blocked(Duration::ZERO));
                let (one, other) = if from_the_server {
                    (&mut server, &mut app)
                } else {
                    (&mut app, &mut server)
                };
                one.write_all(b"after it").await?;
                let which = format!("{uid:?}, from the server: {from_the_server}");
                assert_eq!(read_all(other).await, Vec::<u8>::new(), "{which}");
                let ended = tokio::time::timeout(Duration::from_secs(5), task).await?;
                assert!(
                    ended.ok().flatten().is_some(),
                    "refused by its row: {which}"
                );
            }
        }
        Ok(())
    }

    /// What the server read of the connection within a while: its bytes, until the relay closed or reset it.
    async fn read_all(server: &mut TcpStream) -> Vec<u8> {
        let mut got = Vec::new();
        let mut buffer = [0u8; 4096];
        while let Ok(Ok(n)) =
            tokio::time::timeout(Duration::from_millis(300), server.read(&mut buffer)).await
        {
            if n == 0 {
                break;
            }
            got.extend_from_slice(&buffer[..n]);
        }
        got
    }

    /// No byte of a blocked flow's payload goes upstream (ADR 0053, decision 4): a hello in two segments, the second
    /// sent after a pause, is held whole and refused, the server reads nothing and the app gets a reset; in an app
    /// blocking does not cover, the same hello reaches the server whole.
    #[tokio::test(flavor = "current_thread")]
    async fn a_blocked_hello_in_two_segments_never_reaches_the_server() -> io::Result<()> {
        let hello = crate::tls::tests::hello("Tracker.Example", 16 * 1024);
        let (first, second) = hello.split_at(hello.len() / 2);
        let (mut app, mut server, task) = relayed_blocking(10_123).await?;
        app.write_all(first).await?;
        tokio::time::sleep(Duration::from_millis(50)).await;
        app.write_all(second).await?;
        assert_eq!(
            read_all(&mut server).await,
            Vec::<u8>::new(),
            "no byte reached the server"
        );
        assert!(task.await.ok().flatten().is_some(), "refused by its row");
        let mut buffer = [0u8; 16];
        assert!(
            !matches!(app.read(&mut buffer).await, Ok(n) if n > 0),
            "the app read nothing"
        );
        let (mut app, mut server, task) = relayed_blocking(10_124).await?;
        app.write_all(first).await?;
        tokio::time::sleep(Duration::from_millis(50)).await;
        app.write_all(second).await?;
        app.shutdown().await?;
        assert_eq!(read_all(&mut server).await, hello);
        drop(server);
        assert_eq!(task.await.ok().flatten(), None);
        Ok(())
    }

    /// A plain request's host is read the same way, and a protocol in which the server speaks first is never held:
    /// its bytes reach the app at once.
    #[tokio::test(flavor = "current_thread")]
    async fn a_plain_requests_host_is_blocked_and_a_server_first_protocol_never_waits()
    -> io::Result<()> {
        let (mut app, mut server, task) = relayed_blocking(10_123).await?;
        app.write_all(b"GET /collect HTTP/1.1\r\nHo").await?;
        app.write_all(b"st: tracker.example\r\n\r\n").await?;
        assert_eq!(read_all(&mut server).await, Vec::<u8>::new());
        assert!(task.await.ok().flatten().is_some());
        let (mut app, mut server, task) = relayed_blocking(10_123).await?;
        server.write_all(b"220 mail.example ESMTP\r\n").await?;
        let mut greeting = [0u8; 24];
        tokio::time::timeout(Duration::from_millis(300), app.read_exact(&mut greeting)).await??;
        app.write_all(b"EHLO a\r\n").await?;
        let mut got = [0u8; 8];
        tokio::time::timeout(Duration::from_millis(300), server.read_exact(&mut got)).await??;
        assert_eq!(&got, b"EHLO a\r\n");
        drop((app, server));
        assert_eq!(task.await.ok().flatten(), None);
        Ok(())
    }

    /// A SYN between `ends`, numbered `first`, that the table does not know, as `Loop::tcp` holds it.
    fn held_syn(
        nat: &Mutex<Nat>,
        (app, destination): (SocketAddr, SocketAddr),
        first: u32,
    ) -> io::Result<Held> {
        let Some(mut syn) = packet::tcp_reset(app, destination, first, None) else {
            unreachable!("a segment")
        };
        let at = if app.is_ipv4() { 20 } else { 40 };
        syn[at + 13] = SYN;
        let parsed =
            packet::parse(&syn).map_err(|_| io::Error::from(io::ErrorKind::InvalidData))?;
        let lookup = lock(nat).lookup(app, destination, Some(first), Instant::now());
        let Lookup::New(ticket) = lookup else {
            unreachable!("a new connection")
        };
        Ok(Held::new((syn, parsed), ticket))
    }

    /// A held SYN of the app 10.1.10.1:40001 to `destination`, opened as `Loop::tcp` opens it, with a listener said
    /// to be bound at 40000: the flow kept, and the packet the app was sent back.
    async fn opened_through(
        shared: &Arc<Shared>,
        destination: SocketAddr,
    ) -> io::Result<(Flow, Vec<u8>)> {
        let nat = Arc::new(Mutex::new(Nat::with_limits(&shared.limits)));
        let app = SocketAddr::from(([10, 1, 10, 1], 40_001));
        let held = held_syn(&nat, (app, destination), 7_000)?;
        shared.listener4.bound(40_000);
        let (engine_end, app_end) = std::os::unix::net::UnixDatagram::pair()?;
        engine_end.set_nonblocking(true)?;
        app_end.set_nonblocking(true)?;
        let tun = Arc::new(Tun::new(std::os::fd::OwnedFd::from(engine_end))?);
        let tunnel = tokio::net::UnixDatagram::from_std(app_end)?;
        let Some(waiting) = Waiting::take(shared) else {
            unreachable!("room to wait")
        };
        let pending: Pending = Arc::new(Mutex::new(crate::map()));
        // Kept, as the listener's accept keeps it, so that the upstream lives on while the flow is read: a rescued
        // flow's stage records a flow whose app went before its head as no way carried it (the review's m5).
        let parts = Parts {
            tun,
            shared: Arc::clone(shared),
            nat,
            pending: Arc::clone(&pending),
        };
        open(held, waiting, parts).await;
        let mut answer = vec![0u8; 2_048];
        let n = tokio::time::timeout(Duration::from_secs(2), tunnel.recv(&mut answer)).await??;
        answer.truncate(n);
        let flow = lock(&shared.flows)
            .back()
            .cloned()
            .unwrap_or_else(|| unreachable!("a flow kept"));
        drop(pending);
        Ok((flow, answer))
    }

    /// The proxy record's unit S2: a flow the network's own proxy carried is recorded as gone through it, and its SYN
    /// rewritten to the listener; where the proxy opened nothing, the app sees what the way gave: a reset for the
    /// proxy's refusal and an ICMP error for its `502` when it is the only way (the user's choice), and otherwise the
    /// direct way's own outcome.
    #[tokio::test(flavor = "current_thread")]
    async fn a_flow_through_the_networks_proxy_is_recorded_so_and_answered_by_its_outcome()
    -> io::Result<()> {
        use super::super::Via;
        use super::super::beneath::tests::{Lab, OPENED, Proxy, Reply, engine, set_with};
        let destination = SocketAddr::from(([198, 51, 100, 7], 443));
        let refused: &[u8] = b"HTTP/1.1 403 Forbidden\r\n\r\n";
        let cannot: &[u8] = b"HTTP/1.1 502 Bad Gateway\r\n\r\n";
        for (reply, always, outcome, via, protocol) in [
            (OPENED, false, Outcome::Opened, Via::NetworkProxy, TCP),
            // Refused: the forwarder rescues the flow, its SYN answered (the maintainer's decision of 2026-11-27).
            (refused, true, Outcome::Opened, Via::NetworkProxy, TCP),
            (
                cannot,
                true,
                Outcome::Unreachable,
                Via::Direct,
                packet::ICMP,
            ),
            (refused, false, Outcome::Opened, Via::NetworkProxy, TCP),
        ] {
            let proxy = Proxy::new(Reply::Bytes(reply)).await?;
            let (shared, _) = engine(
                Lab {
                    refuses: true,
                    ..Lab::default()
                },
                proxy.at,
            );
            set_with(&shared, proxy.at, "", always);
            let (flow, answer) = opened_through(&shared, destination).await?;
            assert_eq!((flow.outcome, flow.via), (outcome, via), "{reply:?}");
            // The IPv4 header's protocol: an ICMP error is not a packet the engine parses as a flow's.
            assert_eq!(answer.get(9).copied(), Some(protocol));
            if protocol == TCP {
                let parsed = packet::parse(&answer)
                    .map_err(|_| io::Error::from(io::ErrorKind::InvalidData))?;
                if outcome == Outcome::Opened {
                    assert_eq!(
                        parsed.destination,
                        SocketAddr::from(([10, 1, 10, 1], 40_000))
                    );
                    assert_eq!(packet::tcp_flags(&answer, &parsed), SYN);
                } else {
                    assert_eq!(parsed.source, destination);
                    assert_ne!(packet::tcp_flags(&answer, &parsed) & RST, 0);
                }
            }
            assert_eq!(proxy.heads().len(), 1);
        }
        Ok(())
    }

    /// No byte of a blocked flow's payload reaches the network's proxy either (ADR 0053, decision 4; S2-PLAN, section
    /// 5): through it, a hello naming a blocked row is held whole and refused, and the proxy read the `CONNECT` and
    /// nothing after.
    #[tokio::test(flavor = "current_thread")]
    async fn a_blocked_hello_through_the_networks_proxy_reaches_it_not() -> io::Result<()> {
        use super::super::beneath::tests::{Lab, OPENED, Proxy, Reply, UID, engine, held};
        let proxy = Proxy::new(Reply::Bytes(OPENED)).await?;
        let (shared, _) = engine(
            Lab {
                refuses: true,
                ..Lab::default()
            },
            proxy.at,
        );
        shared.set_blocking(super::super::BlockSetting {
            on: true,
            table: Some(Arc::new(crate::blocking::tests::table(&[(
                "tracker.example",
                "block",
            )]))),
            covered: vec![UID],
            ..super::super::BlockSetting::default()
        });
        let destination = SocketAddr::from(([198, 51, 100, 7], 443));
        let tried = beneath::first(&shared, None, held(&shared), destination).await;
        let (stream, through) = beneath::finish(
            &shared,
            tried,
            Some(UID),
            (&FlowNumber::default(), destination),
        )
        .await;
        assert!(through);
        let upstream = Upstream {
            stream: stream?,
            opened: Opened {
                id: 1,
                port: destination.port(),
                destination,
                sniffs: true,
                dns: DnsUse::None,
                uid: Some(UID),
                dns_held_until: Duration::ZERO,
            },
            bytes: None,
        };
        let listener = TcpListener::bind((std::net::Ipv4Addr::LOCALHOST, 0)).await?;
        let mut app = TcpStream::connect(listener.local_addr()?).await?;
        let (app_end, _) = listener.accept().await?;
        let relaying = Arc::clone(&shared);
        let task = tokio::spawn(async move { relay(app_end, upstream, &relaying, |_| {}).await });
        app.write_all(&crate::tls::tests::hello("tracker.example", 16 * 1024))
            .await?;
        assert!(task.await.ok().flatten().is_some(), "refused");
        tokio::time::sleep(Duration::from_millis(50)).await;
        assert_eq!(proxy.heads().len(), 1);
        assert_eq!(proxy.after(), Vec::<u8>::new());
        Ok(())
    }

    /// A lack of descriptors or memory pauses the accept loop; an error of one connection, which took
    /// that connection off the queue, does not (second round, nit 1).
    #[test]
    fn only_a_lack_of_descriptors_or_memory_pauses_the_accept_loop() {
        use nix::libc::{
            ECONNABORTED, EHOSTUNREACH, EMFILE, ENETDOWN, ENFILE, ENOBUFS, ENOMEM, EPROTO,
        };
        for errno in [EMFILE, ENFILE, ENOBUFS, ENOMEM] {
            assert!(lacks(&io::Error::from_raw_os_error(errno)), "{errno}");
        }
        for errno in [ECONNABORTED, EPROTO, ENETDOWN, EHOSTUNREACH] {
            assert!(!lacks(&io::Error::from_raw_os_error(errno)), "{errno}");
        }
    }

    /// Android as ADR 0058's tests play it: every connection owned by `uid`, each protection and each question to the
    /// network part counted.
    struct Owned {
        uid: u32,
        protected: std::sync::atomic::AtomicUsize,
        asked: std::sync::atomic::AtomicUsize,
    }

    impl super::super::Platform for Owned {
        fn owner(&self, _: u8, _: SocketAddr, _: SocketAddr) -> Option<u32> {
            Some(self.uid)
        }
        fn protect(&self, _: std::os::fd::RawFd) -> bool {
            self.protected.fetch_add(1, Ordering::SeqCst);
            true
        }
        fn log(&self, _: &[u8]) {}
        fn route_of_app(&self, _: u32) -> Option<super::super::tunnels::AppRoute> {
            self.asked.fetch_add(1, Ordering::SeqCst);
            None
        }
    }

    /// The engine with Android naming `uid` as every connection's owner, the network part's known apps set and the chain
    /// carrying an app, as the network part hands them while it routes one.
    fn owned(uid: u32) -> (Arc<Shared>, Arc<Owned>) {
        let platform = Arc::new(Owned {
            uid,
            protected: std::sync::atomic::AtomicUsize::new(0),
            asked: std::sync::atomic::AtomicUsize::new(0),
        });
        let shared = Arc::new(super::super::tests::shared_with(
            Arc::clone(&platform) as Arc<dyn super::super::Platform>
        ));
        shared.tunnels.set(&super::super::TunnelSetting {
            known: Some(Arc::new([10_077, 10_200].into_iter().collect())),
            ..super::super::TunnelSetting::default()
        });
        *lock(&shared.chain) = Some(Arc::new(super::super::Chain {
            proxy: SocketAddr::from(([127, 0, 0, 1], 9)),
            credentials: None,
            tool: 10_200,
            apps: Some([10_077].into_iter().collect()),
            udp: true,
            log_destinations: false,
        }));
        #[cfg(feature = "standins-b")]
        super::super::standins_b::tests::reach_loopback(&shared);
        (shared, platform)
    }

    /// Option B's prototype end to end on TCP (its plan's point 5): a held SYN to a B stand-in, of an app whose route is
    /// direct (here the chained tool's own), leaves for the address option A's way gave the stand-in's name, from a
    /// protected socket, directly and through no tool.
    #[cfg(feature = "standins-b")]
    #[tokio::test(flavor = "current_thread")]
    async fn a_syn_to_a_b_stand_in_leaves_for_its_names_address() -> io::Result<()> {
        let listener = TcpListener::bind((std::net::Ipv4Addr::LOCALHOST, 0)).await?;
        let port = listener.local_addr()?.port();
        let (shared, platform) = owned(10_200);
        let mut query = vec![0x77, 1, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0];
        query.extend_from_slice(b"\x04site\x07example\x00\x00\x01\x00\x01");
        let mut answer = query.clone();
        answer[2] = 0x81;
        answer[3] = 0x80;
        answer[7] = 1;
        answer.extend_from_slice(&[0xc0, 12, 0, 1, 0, 1, 0, 0, 0, 60, 0, 4, 127, 0, 0, 1]);
        shared
            .resolver
            .keep_for_tests(&answer, shared.clock.since_boot());
        let stand_in = lock(&shared.stand_ins)
            .address_b("site.example")
            .unwrap_or(std::net::Ipv4Addr::UNSPECIFIED);
        let app = SocketAddr::from(([10, 1, 10, 1], 40_000));
        let nat = Mutex::new(Nat::default());
        let to = SocketAddr::new(IpAddr::V4(stand_in), port);
        let held = held_syn(&nat, (app, to), 7_000)?;
        let Ok((named, stream, _, via, tunnel, false)) = upstream(&shared, &held, &nat).await
        else {
            unreachable!("decided")
        };
        assert_eq!(named, Some(10_200));
        assert!(via.is_none() && tunnel.is_none(), "directly");
        assert_eq!(
            stream?.peer_addr()?,
            SocketAddr::from(([127, 0, 0, 1], port))
        );
        assert!(platform.protected.load(Ordering::SeqCst) >= 1);
        let (_accepted, _) = listener.accept().await?;
        Ok(())
    }

    /// Android's Private DNS in strict mode under option B's prototype (BH8's unit 1): the provider's name was looked up at
    /// the network part's DNS address and given a stand-in, so Android's DNS over TLS goes there, of its resolver's UID or
    /// root's, and its DNS over HTTPS of the resolver's. While an app is routed, each is dialled at the address option A's
    /// way gave the name, as decision 1 (b) sends it there under A: refused, the phone would resolve no name at all. Any
    /// other flow of those UIDs to a stand-in, an app the network part did not name, a stand-in of the chain alone, and
    /// every flow while every app is held, are refused with nothing dialled.
    #[cfg(feature = "standins-b")]
    #[tokio::test(flavor = "current_thread")]
    async fn androids_encrypted_dns_to_a_b_stand_in_is_dialled_by_name() {
        use super::super::unnamed::{AID_DNS, ROOT};
        let mut answer = vec![0x77, 1, 0x81, 0x80, 0, 1, 0, 1, 0, 0, 0, 0];
        answer.extend_from_slice(b"\x03dns\x07example\x00\x00\x01\x00\x01");
        answer.extend_from_slice(&[0xc0, 12, 0, 1, 0, 1, 0, 0, 0, 60, 0, 4, 127, 0, 0, 1]);
        // The sockets protected for a flow of `uid` to `port` of the provider's stand-in: one for each address dialled.
        // Nothing listens on the loopback's ports, so a dialled flow fails as a refused one does.
        let dialled = |uid: u32, port: u16, b: bool, held: bool| {
            let answer = answer.clone();
            async move {
                let (shared, platform) = owned(uid);
                shared
                    .resolver
                    .keep_for_tests(&answer, shared.clock.since_boot());
                let stand_in = {
                    let mut map = lock(&shared.stand_ins);
                    let chains = map.address("dns.example");
                    b.then(|| map.address_b("dns.example"))
                        .flatten()
                        .unwrap_or(chains)
                };
                if held {
                    shared.tunnels.set(&super::super::TunnelSetting {
                        held: true,
                        ..super::super::TunnelSetting::default()
                    });
                }
                let app = SocketAddr::from(([10, 1, 10, 1], 40_000));
                let to = SocketAddr::new(IpAddr::V4(stand_in), port);
                let nat = Mutex::new(Nat::default());
                let Ok(held) = held_syn(&nat, (app, to), 7_000) else {
                    unreachable!("a SYN")
                };
                let settled = upstream(&shared, &held, &nat).await;
                assert!(
                    matches!(settled, Ok((_, Err(_), _, None, None, false))),
                    "{uid} to {port}: no connection, no tool, no tunnel"
                );
                platform.protected.load(Ordering::SeqCst)
            }
        };
        assert_eq!(dialled(ROOT, 853, true, false).await, 1);
        assert_eq!(dialled(AID_DNS, 853, true, false).await, 1);
        assert_eq!(dialled(AID_DNS, 443, true, false).await, 1);
        for (uid, port, b, held) in [
            (ROOT, 443, true, false),
            (AID_DNS, 80, true, false),
            (10_999, 853, true, false),
            (ROOT, 853, false, false),
            (AID_DNS, 853, true, true),
        ] {
            assert_eq!(
                dialled(uid, port, b, held).await,
                0,
                "{uid} to {port}, b {b}, held {held}"
            );
        }
    }

    /// BH8's review, C1 and M3, end to end on TCP: a SYN to a stand-in the map lost is refused and counted; and an app that
    /// tries the range, whichever way its flows go, is then refused a stand-in the map holds as well, nothing dialled.
    #[cfg(feature = "standins-b")]
    #[tokio::test(flavor = "current_thread")]
    async fn a_syn_to_a_lost_stand_in_counts_and_a_tried_range_ends_it() -> io::Result<()> {
        for uid in [10_200, 10_077] {
            let (shared, platform) = owned(uid);
            let app = SocketAddr::from(([10, 1, 10, 1], 40_000));
            let give = |name: &str| {
                lock(&shared.stand_ins)
                    .address_b(name)
                    .map_or(IpAddr::from([0, 0, 0, 0]), IpAddr::V4)
            };
            let lost = give("lost.example");
            lock(&shared.stand_ins).forget_all_but(|_| false);
            let held = give("held.example");
            let refused = |to: IpAddr| {
                let shared = Arc::clone(&shared);
                async move {
                    let nat = Mutex::new(Nat::default());
                    let Ok(held) = held_syn(&nat, (app, SocketAddr::new(to, 9)), 7_000) else {
                        return false;
                    };
                    let settled = upstream(&shared, &held, &nat).await;
                    matches!(settled, Ok((_, Err(e), ..)) if e.kind() == io::ErrorKind::ConnectionRefused)
                }
            };
            assert!(refused(lost).await, "{uid}");
            let status = shared.standins_b_status();
            assert!(status.contains(" unknown 1 "), "{uid}: {status}");
            for i in 1..=40 {
                assert!(refused(IpAddr::from([198, 19, 200, i])).await, "{uid}");
            }
            let status = shared.standins_b_status();
            assert!(status.contains(" unknown 41 "), "{uid}: {status}");
            assert!(refused(held).await, "{uid}: held");
            let status = shared.standins_b_status();
            assert!(status.ends_with("refused-stranger 1\n"), "{uid}: {status}");
            assert!(status.contains(" failed 0 "), "{uid}: {status}");
            assert_eq!(platform.protected.load(Ordering::SeqCst), 0, "{uid}");
        }
        Ok(())
    }

    /// Option B's prototype, step 7, end to end on TCP (ADR 0058, decision 4's third rung): the chained tool's own SYN to
    /// a B stand-in, dialled to the address option A's way gave its name, teaches the tool's name, as its connection to
    /// that address would under A; a name another app's flow was named by is never the tool's, though the tool's own
    /// connection reaches it too.
    #[cfg(feature = "standins-b")]
    #[tokio::test(flavor = "current_thread")]
    async fn the_tools_syn_to_a_b_stand_in_teaches_its_name() -> io::Result<()> {
        let listener = TcpListener::bind((std::net::Ipv4Addr::LOCALHOST, 0)).await?;
        let port = listener.local_addr()?.port();
        let (shared, _) = owned(10_200);
        shared.lookup_asked(Some(super::super::unnamed::AID_DNS));
        let stand_in = |name: &str| {
            let mut answer = vec![0x77, 1, 0x81, 0x80, 0, 1, 0, 1, 0, 0, 0, 0];
            for label in name.split('.') {
                answer.push(u8::try_from(label.len()).unwrap_or(0));
                answer.extend_from_slice(label.as_bytes());
            }
            answer.extend_from_slice(&[0, 0, 1, 0, 1, 0xc0, 12, 0, 1, 0, 1, 0, 0, 0, 60, 0, 4]);
            answer.extend_from_slice(&[127, 0, 0, 1]);
            shared
                .resolver
                .keep_for_tests(&answer, shared.clock.since_boot());
            let address = lock(&shared.stand_ins)
                .address_b(name)
                .unwrap_or(std::net::Ipv4Addr::UNSPECIFIED);
            SocketAddr::new(IpAddr::V4(address), port)
        };
        let (flow, _) = opened_through(&shared, stand_in("vpn.tool.example")).await?;
        assert_eq!(flow.outcome, Outcome::Opened);
        let (_accepted, _) = listener.accept().await?;
        assert!(shared.tool_connected_to("vpn.tool.example"));
        let site = stand_in("site.example");
        let _ = shared.begin(site, Some(10_077));
        let (flow, _) = opened_through(&shared, site).await?;
        assert_eq!(flow.outcome, Outcome::Opened);
        let (_accepted, _) = listener.accept().await?;
        assert!(!shared.tool_connected_to("site.example"));
        Ok(())
    }

    /// Option B's prototype end to end through a tunnel (its plan's point 5; its audit's m3): a held SYN to a B stand-in
    /// of an app sent through a tunnel is given that tunnel by `upstream`; its name is asked in the tunnel while its port
    /// is still held, so that the SYN the app sends again meanwhile is absorbed; once the tunnel's server answers, the SYN
    /// enters the tunnel for the name's address, and the port is let go. Where another socket's SYN took the connection's
    /// place while the name was asked (ADR 0044, "A port an app lets go"), nothing of the first enters the tunnel, and the
    /// place stays the other's.
    #[cfg(feature = "standins-b")]
    #[tokio::test(flavor = "current_thread")]
    async fn a_syn_to_a_b_stand_in_enters_its_apps_tunnel_for_its_names_address() -> io::Result<()>
    {
        use super::super::tunnels::tests::kept_tunnel;
        for replaced in [false, true] {
            let (shared, _) = owned(10_300);
            let sent = kept_tunnel(&shared, "0.0.0.0/0", false);
            let address = lock(&shared.stand_ins)
                .address_b("site.example")
                .unwrap_or(std::net::Ipv4Addr::UNSPECIFIED);
            let destination = SocketAddr::new(IpAddr::V4(address), 443);
            let app = SocketAddr::from(([10, 1, 10, 1], 40_001));
            let alone = Mutex::new(Nat::default());
            let held = held_syn(&alone, (app, destination), 7_000)?;
            let Ok((named, _, _, via, tunnel, false)) = upstream(&shared, &held, &alone).await
            else {
                unreachable!("decided")
            };
            assert_eq!((named, tunnel), (Some(10_300), Some(1)));
            assert!(via.is_none());
            let nat = Arc::new(Mutex::new(Nat::with_limits(&shared.limits)));
            let held = held_syn(&nat, (app, destination), 7_000)?;
            let (engine_end, _app_end) = std::os::unix::net::UnixDatagram::pair()?;
            engine_end.set_nonblocking(true)?;
            let tun = Arc::new(Tun::new(std::os::fd::OwnedFd::from(engine_end))?);
            let Some(waiting) = Waiting::take(&shared) else {
                unreachable!("room to wait")
            };
            let parts = Parts {
                tun,
                shared: Arc::clone(&shared),
                nat: Arc::clone(&nat),
                pending: Arc::new(Mutex::new(crate::map())),
            };
            let task = tokio::spawn(open(held, waiting, parts));
            // The owner is asked on a thread of its own (`owner`), so the wait is for time, not turns of this one: a
            // hundred turns alone passed before that thread had run in 4 of 12 runs beside other builds (2026-12-22).
            for _ in 0..2_000 {
                if !lock(&sent).is_empty() {
                    break;
                }
                tokio::time::sleep(Duration::from_millis(1)).await;
            }
            assert_eq!(lock(&sent).len(), 1, "the name asked in the tunnel");
            let again = |first| lock(&nat).lookup(app, destination, Some(first), Instant::now());
            assert!(
                matches!(again(7_000), Lookup::Waiting),
                "the port held: the SYN sent again is absorbed"
            );
            if replaced {
                assert!(matches!(again(8_000), Lookup::New(_)), "another socket's");
            }
            let mut answer = vec![0, 0, 0x81, 0x80, 0, 1, 0, 1, 0, 0, 0, 0];
            answer.extend_from_slice(b"\x04site\x07example\x00\x00\x01\x00\x01");
            answer.extend_from_slice(&[0xc0, 12, 0, 1, 0, 1, 0, 0, 0, 60, 0, 4, 93, 184, 216, 34]);
            assert!(shared.tunnels.answer_ask_for_tests(&shared, 1, &answer));
            task.await?;
            if replaced {
                assert_eq!(lock(&sent).len(), 1, "nothing of the first entered");
                assert!(matches!(again(8_000), Lookup::Waiting), "the other's place");
                continue;
            }
            let packets = lock(&sent).clone();
            assert_eq!(packets.len(), 2);
            let parsed = packet::parse(&packets[1])
                .map_err(|_| io::Error::from(io::ErrorKind::InvalidData))?;
            assert_eq!(
                (parsed.source, parsed.destination),
                (
                    SocketAddr::from(([10, 77, 0, 2], 40_001)),
                    SocketAddr::from(([93, 184, 216, 34], 443))
                )
            );
            assert_ne!(packet::tcp_flags(&packets[1], &parsed) & SYN, 0);
            assert!(matches!(again(7_000), Lookup::New(_)), "the port let go");
        }
        Ok(())
    }

    /// Option B's prototype through a tunnel (its plan's point 5, as corrected at step 5): the tunnel's swap keeps a
    /// packet's IP version, so a SYN to the B stand-in of a name with IPv6 addresses alone gets the app a reset, counted,
    /// and nothing enters the tunnel.
    #[cfg(feature = "standins-b")]
    #[tokio::test(flavor = "current_thread")]
    async fn a_syn_to_a_b_stand_in_of_an_ipv6_only_name_gets_a_reset() -> io::Result<()> {
        use super::super::tunnels::tests::{keep_in_tunnel, kept_tunnel};
        let (shared, _) = owned(10_300);
        let sent = kept_tunnel(&shared, "0.0.0.0/0", false);
        let stand_in = |name: &str| {
            let address = lock(&shared.stand_ins)
                .address_b(name)
                .unwrap_or(std::net::Ipv4Addr::UNSPECIFIED);
            SocketAddr::new(IpAddr::V4(address), 443)
        };
        let mut six = vec![0, 0, 0x81, 0x80, 0, 1, 0, 0, 0, 1, 0, 0];
        six.extend_from_slice(b"\x03six\x07example\x00\x00\x01\x00\x01");
        six.extend_from_slice(&[0xc0, 12, 0, 6, 0, 1, 0, 0, 0, 60, 0, 22, 0, 0]);
        for field in [1u32, 60, 60, 60, 60] {
            six.extend_from_slice(&field.to_be_bytes());
        }
        keep_in_tunnel(&shared, 1, &six);
        let mut six = vec![0, 0, 0x81, 0x80, 0, 1, 0, 1, 0, 0, 0, 0];
        six.extend_from_slice(b"\x03six\x07example\x00\x00\x1c\x00\x01");
        six.extend_from_slice(&[0xc0, 12, 0, 28, 0, 1, 0, 0, 0, 60, 0, 16]);
        six.extend_from_slice(&[
            0x20, 1, 0x48, 0x60, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0x88, 0x88,
        ]);
        keep_in_tunnel(&shared, 1, &six);
        let (flow, answer) = opened_through(&shared, stand_in("six.example")).await?;
        let reset =
            packet::parse(&answer).map_err(|_| io::Error::from(io::ErrorKind::InvalidData))?;
        assert_ne!(packet::tcp_flags(&answer, &reset) & RST, 0, "a reset");
        assert_eq!(flow.outcome, Outcome::Refused);
        assert!(lock(&sent).is_empty(), "nothing entered the tunnel");
        assert!(shared.standins_b_status().contains("v6only 1"));
        Ok(())
    }

    /// A chained app's SYN to a stand-in asks the tool for its name only where it is that app's own: the tool's port hears of
    /// no other app's, which is refused as one to a stand-in the map does not hold is, and its flow names nothing.
    #[tokio::test(flavor = "current_thread")]
    async fn a_syn_to_another_apps_stand_in_asks_the_tool_nothing() -> io::Result<()> {
        const APP: u32 = 10_077;
        let port = TcpListener::bind((std::net::Ipv4Addr::LOCALHOST, 0)).await?;
        let app = SocketAddr::from(([10, 1, 10, 1], 40_000));
        for (asker, reaches) in [(Some(APP), true), (None, true), (Some(APP + 1), false)] {
            let (shared, _) = owned(APP);
            let chain = super::super::Chain {
                proxy: port.local_addr()?,
                credentials: None,
                apps: Some([APP].into_iter().collect()),
                ..*shared.chain().ok_or(io::ErrorKind::NotFound)?
            };
            *lock(&shared.chain) = Some(Arc::new(chain));
            let stand_in = lock(&shared.stand_ins).address_for("clinic.example", asker);
            let to = SocketAddr::new(IpAddr::V4(stand_in), 443);
            let nat = Mutex::new(Nat::default());
            let held = held_syn(&nat, (app, to), 7_000)?;
            let settled = upstream(&shared, &held, &nat).await;
            let Ok((Some(APP), Err(error), _, Some(_), None, false)) = settled else {
                unreachable!("{asker:?}: by the tool's way, whose port is no tool's here")
            };
            // The engine's try is over: a connection it made is there already.
            let wait = Duration::from_millis(if reaches { 5_000 } else { 100 });
            let heard = tokio::time::timeout(wait, port.accept()).await;
            assert_eq!(heard.is_ok(), reaches, "{asker:?}");
            assert!(reaches || error.kind() == io::ErrorKind::ConnectionRefused);
            let begun = shared.begin(to, Some(APP));
            assert_eq!(begun.name.is_some(), reaches, "{asker:?}");
        }
        Ok(())
    }

    /// ADR 0058 end to end on TCP, with the network part's known apps set: Android's resolver's DNS over TLS (UID 1051 or
    /// root) and its DNS over HTTPS (UID 1051) go out directly, the network part never asked; its DNS over TCP to the
    /// network part's address is answered by the engine's own listener; root's 443 goes by the rule for apps the network
    /// part was not told of, which asks the network part and refuses it.
    #[tokio::test(flavor = "current_thread")]
    async fn androids_own_tcp_flows_are_decided_before_the_rule_for_apps_not_told_of()
    -> io::Result<()> {
        use super::super::unnamed::AID_DNS;
        use tokio::io::{AsyncReadExt, AsyncWriteExt};
        let app = SocketAddr::from(([10, 1, 10, 1], 40_000));
        for (uid, port) in [(AID_DNS, 853), (0, 853), (AID_DNS, 443)] {
            let (shared, platform) = owned(uid);
            let provider = SocketAddr::from(([127, 0, 0, 1], port));
            let nat = Mutex::new(Nat::default());
            let held = held_syn(&nat, (app, provider), 7_000)?;
            let Ok((named, _, _, via, tunnel, _)) = upstream(&shared, &held, &nat).await else {
                unreachable!("decided")
            };
            assert_eq!(named, Some(uid));
            assert!(
                via.is_none() && tunnel.is_none(),
                "{uid} to {port}: directly"
            );
            assert!(
                platform.protected.load(Ordering::SeqCst) >= 1,
                "{uid} to {port}: a protected socket was opened"
            );
            assert_eq!(
                platform.asked.load(Ordering::SeqCst),
                0,
                "{uid} to {port}: the network part not asked"
            );
        }
        let (shared, platform) = owned(0);
        let nat = Mutex::new(Nat::default());
        let to = SocketAddr::from(([127, 0, 0, 1], 443));
        let held = held_syn(&nat, (app, to), 7_000)?;
        let Ok((_, refused, ..)) = upstream(&shared, &held, &nat).await else {
            unreachable!("decided")
        };
        assert_eq!(
            refused.err().map(|e| e.kind()),
            Some(io::ErrorKind::ConnectionRefused)
        );
        assert_eq!(
            platform.protected.load(Ordering::SeqCst),
            0,
            "root's 443: nothing left"
        );
        assert_eq!(
            platform.asked.load(Ordering::SeqCst),
            1,
            "root's 443: the network part asked"
        );
        // DNS over TCP to the network part's address: the engine's own listener answers, by the encrypted way.
        let (shared, platform) = owned(AID_DNS);
        let dns = SocketAddr::new(IpAddr::V4(shared.addresses.dns4), 53);
        let held = held_syn(&nat, (app, dns), 7_000)?;
        let Ok((_, stream, ..)) = upstream(&shared, &held, &nat).await else {
            unreachable!("decided")
        };
        let mut stream = stream?;
        assert!(
            stream.peer_addr()?.ip().is_loopback(),
            "the engine's own listener"
        );
        let query = [
            0x12, 0x34, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 3, b'o', b'n', b'e', 0, 0, 1, 0, 1,
        ];
        let mut framed = u16::try_from(query.len())
            .unwrap_or(0)
            .to_be_bytes()
            .to_vec();
        framed.extend_from_slice(&query);
        stream.write_all(&framed).await?;
        let mut length = [0u8; 2];
        tokio::time::timeout(Duration::from_secs(6), stream.read_exact(&mut length))
            .await
            .map_err(|_| io::Error::from(io::ErrorKind::TimedOut))??;
        let mut answer = vec![0u8; usize::from(u16::from_be_bytes(length))];
        stream.read_exact(&mut answer).await?;
        assert_eq!(answer[..2], [0x12, 0x34], "the query's own answer");
        assert_eq!(platform.asked.load(Ordering::SeqCst), 0);
        Ok(())
    }

    /// The listener's port and generation are read together: a listener lost leaves port 0 and a new
    /// generation, and the one bound after keeps that generation.
    #[test]
    fn a_lost_listener_leaves_no_port_and_a_new_generation() {
        let listening = Listening::new();
        assert_eq!(listening.now(), Listener::default());
        listening.bound(4_000);
        assert_eq!(
            listening.now(),
            Listener {
                port: 4_000,
                generation: 0
            }
        );
        listening.lost();
        assert_eq!(
            listening.now(),
            Listener {
                port: 0,
                generation: 1
            }
        );
        listening.bound(4_000);
        listening.lost();
        listening.bound(65_535);
        assert_eq!(
            listening.now(),
            Listener {
                port: 65_535,
                generation: 2
            }
        );
    }

    /// A platform that names the tool's port as the tool's and every other end as the chained app's, and answers the
    /// app's own local-network grant.
    struct LocalChain {
        tool_port: u16,
        allowed: Option<bool>,
    }

    const CHAINED: u32 = 10_300;
    const TOOL: u32 = 10_200;

    impl super::super::Platform for LocalChain {
        fn owner(&self, _: u8, local: SocketAddr, _: SocketAddr) -> Option<u32> {
            Some(
                if local.ip().is_loopback() && local.port() == self.tool_port {
                    TOOL
                } else {
                    CHAINED
                },
            )
        }

        fn protect(&self, _: std::os::fd::RawFd) -> bool {
            true
        }

        fn log(&self, _: &[u8]) {}

        fn local_allowed(&self, _: u32) -> Option<bool> {
            self.allowed
        }
    }

    /// E7 (W9, the threat model's fixes; ADR 0034, point 5): on Android 17, a chained app's flow to the local network is
    /// refused for an app without its own grant before the tool is asked, as Android refuses it directly: the tool would
    /// reach the local network under its own grant. Counted with the local network's refusals.
    #[tokio::test]
    async fn a_chained_apps_local_flow_needs_its_own_grant() -> io::Result<()> {
        let tool = TcpListener::bind((std::net::Ipv4Addr::LOCALHOST, 0)).await?;
        let platform = LocalChain {
            tool_port: tool.local_addr()?.port(),
            allowed: Some(false),
        };
        let shared = Arc::new(super::super::tests::shared_with(Arc::new(platform)));
        shared.apply_proxies(super::super::ProxySetting {
            on_link: crate::local::OnLink::new(
                [(IpAddr::from([10, 0, 2, 0]), 24)],
                crate::local::Transport::Wifi,
            ),
            local_rule: true,
            local_dns: vec![IpAddr::from([10, 0, 2, 3])],
            ..super::super::ProxySetting::default()
        });
        *lock(&shared.chain) = Some(Arc::new(super::super::Chain {
            proxy: tool.local_addr()?,
            credentials: None,
            tool: TOOL,
            apps: Some([CHAINED].into_iter().collect()),
            udp: true,
            log_destinations: false,
        }));
        let app = SocketAddr::from(([10, 1, 10, 1], 40_000));
        let printer = SocketAddr::from(([10, 0, 2, 2], 631));
        let nat = Mutex::new(Nat::default());
        let held = held_syn(&nat, (app, printer), 7_000)?;
        let (went, asked) = tokio::join!(
            tokio::time::timeout(Duration::from_secs(2), upstream(&shared, &held, &nat)),
            tokio::time::timeout(Duration::from_millis(500), tool.accept()),
        );
        assert!(
            asked.is_err(),
            "the tool was asked for the app's local flow"
        );
        assert!(
            matches!(went, Ok(Ok((Some(CHAINED), Err(ref e), ..))) if e.kind() == io::ErrorKind::ConnectionRefused),
            "the chained app's local flow was not refused"
        );
        assert_eq!(
            shared.counters.snapshot()[super::super::TOOL_PORT_STRANGER + 2],
            1
        );
        Ok(())
    }

    /// A TCP connection Android names no app for goes into the default tunnel to the local network too, its "Local network
    /// directly" on ([`Shared::tcp_route`]): nothing is asked of the printer.
    #[tokio::test]
    async fn an_unnamed_connection_to_the_local_network_goes_into_the_tunnel() -> io::Result<()> {
        let shared = Arc::new(shared());
        shared.tunnels.set(&super::super::TunnelSetting {
            tunnels: vec![super::super::tunnels::tests::configured(
                1,
                "0.0.0.0/0, ::/0",
                true,
            )],
            routes: std::iter::once((CHAINED, 1)).collect(),
            ..Default::default()
        });
        let app = SocketAddr::from(([10, 1, 10, 1], 40_000));
        let printer = SocketAddr::from(([192, 168, 77, 2], 631));
        let nat = Mutex::new(Nat::default());
        let held = held_syn(&nat, (app, printer), 7_000)?;
        let went =
            tokio::time::timeout(Duration::from_secs(2), upstream(&shared, &held, &nat)).await;
        assert!(
            matches!(went, Ok(Ok((None, Err(_), _, None, Some(1), false)))),
            "not into the tunnel"
        );
        // Another socket's SYN on its ends finds it going the way it was opened by ([`way_now`]), and leaves it as it is.
        assert_eq!(way_now(&shared, None, printer), Way::Tunnel(1));
        assert_eq!(way_now(&shared, Some(CHAINED), printer), Way::Direct);
        let server = SocketAddr::from(([93, 184, 216, 34], 443));
        for uid in [None, Some(CHAINED)] {
            assert_eq!(way_now(&shared, uid, server), Way::Tunnel(1), "{uid:?}");
        }
        Ok(())
    }
}
