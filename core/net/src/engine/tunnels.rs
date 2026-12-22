//! `WireGuard` upstreams in the engine (W7, ADR 0035): a table of tunnels, one for each configuration the network part
//! sets, each with its protocol core, its protected UDP socket, its timers and its state; and the flows
//! of the apps sent through them, forwarded by address swap (option 3).
//!
//! **Routes.** Each app has one route: directly, through the user's tool (W6), or through one tunnel.
//! The route is decided where W6 decides it, once Android has named the app: at the held SYN
//! (`tcp::upstream`) and the first datagram (`udp::open_mapped`, `udp::open_lookups`). Flows Android names
//! no app for, and ICMP echo, which Android cannot name, go through the default tunnel, the one the user
//! chose, while any app goes through any tunnel; never directly, and while the default's configuration is
//! not set, nowhere: they are refused rather than sent through another configuration's provider.
//!
//! **Forwarding.** A chosen app's packet takes the configuration's address as its source, its checksums
//! updated incrementally, and goes to the core; its port stays, since every app socket on the tunnel's
//! address has its own. Back from the tunnel, a packet passes only from inside the peer's `AllowedIPs`, to
//! the configuration's address, on a flow a local app started; it is swapped back and written to the
//! tunnel; anything else is dropped and counted (VPN.md, "No inbound path"). An ICMP error has its quote
//! swapped too (RFC 5508). A destination outside `AllowedIPs`, or of IPv6 where the configuration has no
//! IPv6 address, is refused with "administratively prohibited", which the app's kernel reads at once as a
//! failure, so that it falls back to IPv4 or gives up; nothing of it leaves directly.
//!
//! **DNS.** A chosen app's lookups to the network part's own DNS address go to its configuration's DNS server through
//! its tunnel, UDP rebuilt datagram by datagram, TCP by a second swap of the destination; the answers are
//! read for naming (W3) on the way back, kept in the tunnel's own cache, and reach the app with a time to
//! live of 0 (ADR 0035, question 4), so that Android's shared cache hands them to no other app.
//!
//! **MTU.** The tunnel keeps the TUN's MTU, which direct apps keep using whole: a tunnelled SYN's MSS, and
//! the server's SYN-ACK's, are clamped to the configuration's MTU, and a larger packet that may not be
//! fragmented is answered with "fragmentation needed" or "packet too big", as a router answers (ADR 0035,
//! "MTU", its second way; why in "How it is built").
//!
//! **Timers.** Each tunnel's task calls the core's timers once a second only while a session or a
//! handshake lives, or the configuration asks for keepalives, and before any packet that comes after a
//! pause of a second or more, since the core stamps every event with the time of the last call (the
//! spike). An idle tunnel costs no timer.
//!
//! **A tunnel that does not answer** holds its apps: packets wait in the core's bounded queue or are lost,
//! and the tunnel's state says it does not answer. No code path here leads to a direct socket.

use super::logbook::FlowBytes;
use super::upstream::protect;
use super::{Counters, Flow, Outcome, Shared, Via, lock, send_to_app};
use crate::dnscache::DnsCache;
use crate::packet::{self, ACK, Echo, FIN, Packet, RST, SYN, Skip, TCP, UDP, Unreachable};
use crate::tun::Tun;
use crate::wireguard::config::{Config, Endpoint};
use crate::wireguard::core::{Core, GotaTun, Received, Sent, Timers};
use crate::wireguard::swap::{self, Back};
use std::collections::{HashMap, HashSet};
use std::io;
use std::net::{IpAddr, SocketAddr};
use std::os::fd::AsFd;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};
use tokio::net::UdpSocket;
use tokio::sync::{Notify, oneshot, watch};

/// The timers' tick, and the pause after which they run before a packet (the spike, "Timers and the
/// clock").
pub const TICK: Duration = Duration::from_secs(1);
/// A handshake that did not complete this many times in a row makes the tunnel one that does not answer:
/// about ten seconds of initiations (`REKEY_TIMEOUT` is 5 s).
const UNANSWERED: u32 = 2;
/// After this many unanswered initiations, an endpoint given by name is resolved again, at most once in
/// [`RESOLVE_AGAIN`] (ADR 0035, question 9: "resolved again, bounded, when handshakes fail").
const RESOLVE_AFTER: u32 = 4;
const RESOLVE_AGAIN: Duration = Duration::from_secs(60);
/// A tunnel whose endpoint's name does not resolve, or whose socket cannot be made, tries again after this
/// long, doubling up to [`RESOLVE_AGAIN`]: its task waits meanwhile, so that no packet of its apps starts
/// another, and the network's resolver is not asked the provider's name for every packet (fix round, the
/// engine's review, finding 2).
const FIRST_RETRY: Duration = Duration::from_secs(5);
/// The datagrams that came back from a tunnel as fragments are put together within these bounds, for each
/// tunnel (fix round, finding 4): a reply larger than the far side's MTU, which its kernel fragmented.
const BACK_FRAGMENTS: crate::fragments::Bounds = crate::fragments::Bounds {
    datagrams: 16,
    bytes: 256 * 1024,
    wait: Duration::from_secs(5),
};
/// How long a resolution of the endpoint's name may take, for each resolver address.
const RESOLVE_WAIT: Duration = Duration::from_secs(3);
/// How long Android's own resolver may take with an endpoint's name: its own retries take some seconds.
const PLATFORM_RESOLVE_WAIT: Duration = Duration::from_secs(10);
/// At most this many datagrams wait for a tunnel's socket while it is made: a handshake initiation and a
/// few keepalives. The packets themselves wait in the core's queue.
const PENDING: usize = 8;
/// At most this many tunnelled TCP and UDP flows at once, for every tunnel together, and as many echo
/// identifiers: far above a phone's need, and a bound on what a flood of new flows can hold. A new flow
/// beyond it is dropped, as by a full queue, and counted.
pub const FLOWS: usize = 8_192;
/// A tunnelled TCP connection silent this long both ways is forgotten: RFC 5382's least for an
/// established connection, two hours and four minutes.
const TCP_IDLE: Duration = Duration::from_mins(124);
/// An echo identifier silent this long is forgotten.
const ECHO_IDLE: Duration = Duration::from_secs(30);
/// The largest datagram read from a tunnel's socket.
const LARGEST: usize = 65_535;
/// At most this many configurations at once (W7, part 2): each holds a protocol core with its queue of 256
/// packets, its socket, its buffer for fragments (256 KiB) and its read buffer, about 700 KiB at worst, so eight
/// stay within a tenth of the network part's memory budget of 48 MB (ADR 0045); a phone's user needs a few. The screens
/// hold the import to it, and `Tunnels::set` takes the first this many in order.
pub const MAX_TUNNELS: usize = 8;

/// How many of the engine's own lookups through a tunnel may wait for their answers at once (ADR 0058, decision 3): as
/// many as Android's resolver asks at once, a few dozen.
const ASKS: usize = 64;

/// One configuration the network part sets, under the number the network part gave it.
#[derive(Clone, Debug)]
pub struct Configured {
    /// Its number, not 0, which the routes and the states name.
    pub id: u32,
    /// The configuration itself.
    pub config: Arc<Config>,
    /// "Local network directly": its chosen apps' private, link-local and unique-local destinations go
    /// directly while it is on (ADR 0035, question 8).
    pub local_network: bool,
}

/// What the network part sets on its tunnels: the configurations, in the order they were added, the first the
/// default; each app's tunnel by UID; and whether the destinations of the apps sent through them are
/// kept (W6's switch, "Log where these apps connect", `chain_log_destinations`).
#[derive(Clone, Debug)]
pub struct TunnelSetting {
    /// The configurations, the default first.
    pub tunnels: Vec<Configured>,
    /// The apps sent through a tunnel, each with that tunnel's number.
    pub routes: HashMap<u32, u32>,
    /// Whether their flows' destinations go to the log and the live view.
    pub log_destinations: bool,
    /// The user's default tunnel, as the network part's order names it, set or not: while its configuration is not set
    /// (a wrap that cannot be opened now, or at all), flows of no app and ICMP echo are refused, never sent through
    /// another configuration's provider, which the user did not choose for them (W7, part 2, fix round, security
    /// review m4). None: the first set is the default, as for the debug builds' hook.
    pub default: Option<u32>,
    /// Every installed app's UID when the network part last handed its routes over, while the network part routes any
    /// app (a tunnel, or the tool): a flow of a UID outside it, an app installed since (one installed again has a new
    /// UID), waits for the network part to say where it goes ([`super::Platform::route_of_app`]), and goes nowhere
    /// until then, never on a default way (the maintainer, 2026-11-20). None: the network part routes no app, or names
    /// none, and no flow asks.
    pub known: Option<Arc<HashSet<u32>>>,
    /// Whether the network part holds every app (ADR 0047, decision 7; or the configurations' state that cannot be
    /// opened): the lookups Android names no app for are held too, never sent another way (ADR 0058, decision 1).
    pub held: bool,
}

impl Default for TunnelSetting {
    fn default() -> Self {
        Self {
            tunnels: Vec::new(),
            routes: crate::map(),
            log_destinations: false,
            default: None,
            known: None,
            held: false,
        }
    }
}

/// Where the network part says an app it did not name in its last hand-over goes ([`super::Platform::route_of_app`]).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum AppRoute {
    /// Directly: the store gives it no route.
    Direct,
    /// Through the user's tool.
    Tool,
    /// Through the tunnel of this number.
    Tunnel(u32),
}

/// How long a flow of an app the network part did not name waits for the network part's answer before it is refused,
/// never sent directly: the network part reads the app's packages from Android and the route its store gives them,
/// which opens its state under a Keystore key in well under a second, also on a slow phone; a held SYN is sent again by
/// the app's kernel after a second, and a first datagram waits, so three seconds cost an app installed a moment ago
/// one or two retries at most.
pub const ASK_BOUND: Duration = Duration::from_secs(3);

/// How long a refusal for want of an answer stands before a new flow of the app asks again.
const ASK_AGAIN: Duration = Duration::from_secs(10);

/// An app as the network part's last hand-over knows it ([`Tunnels::newcomer`]).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(super) enum Newcomer {
    /// Named, or the network part names none: its route is the setting's.
    Named,
    /// Not named, and the network part has not answered, or not in time: it goes nowhere.
    Unanswered,
    /// Not named, and the network part answered.
    Answered(AppRoute),
}

/// What the network part answered of an app it did not name, kept by UID until its next hand-over names it.
#[derive(Clone, Copy, Debug)]
enum Answer {
    Route(AppRoute),
    /// No answer within [`ASK_BOUND`], or none the network part could give: refused since.
    Refused(Instant),
}

/// A tunnel's state, for the screens and the dump: no key, no address, no endpoint.
#[allow(clippy::struct_excessive_bools)]
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct TunnelState {
    /// Its number.
    pub id: u32,
    /// How long ago its session's handshake completed, if it has a session.
    pub handshake: Option<Duration>,
    /// How long ago the last datagram from its server passed the core, if one did.
    pub received: Option<Duration>,
    /// The last error, as a short word: of the socket (`network`, `refused`), of the endpoint's name
    /// (`resolve`), or of the core (`mac`, `aead`, `counter` and the like).
    pub error: Option<&'static str>,
    /// Whether its server does not answer: handshakes went out and none came back.
    pub not_answering: bool,
    /// Whether its endpoint's name could only be resolved over plain DNS, which the network beneath
    /// reads: it then learns which provider the user chose.
    pub plain_dns: bool,
    /// Whether it has a socket, its endpoint resolved.
    pub connected: bool,
    /// Its flows open now.
    pub flows: usize,
    /// Whether its configuration is set: apps routed to a tunnel whose configuration is not (yet) set wait,
    /// their flows refused, and never go directly (fix round, both reviews' first major finding).
    pub configured: bool,
    /// How many times its endpoint's name was resolved.
    pub resolutions: u64,
}

/// A tunnelled flow's key: protocol, the app's end, and the destination as the app sees it.
type FlowKey = (u8, SocketAddr, SocketAddr);
/// What the way back reads: the tunnel, protocol, where the flow went inside the tunnel, and the app's
/// port, which the configuration's address keeps.
pub(super) type BackKey = (u32, u8, SocketAddr, u16);
/// An echo's key: the app's address, its identifier, and the address it pings.
type EchoKey = (IpAddr, u16, IpAddr);

/// A tunnelled TCP or UDP flow.
#[allow(clippy::struct_excessive_bools)]
struct Tflow {
    tunnel: u32,
    uid: Option<u32>,
    /// Its number in the log, 0 for lookups, which the log counts by app.
    id: u64,
    bytes: Option<Arc<FlowBytes>>,
    /// The configuration's address and the app's port.
    from: SocketAddr,
    /// Where it goes inside the tunnel: the destination, or for lookups the configuration's DNS server.
    to: SocketAddr,
    /// Lookups to the network part's own DNS address.
    lookups: bool,
    last: Instant,
    /// UDP: when the app last sent, after which Android is asked again whose the socket is (the
    /// maintainer's answer 5 of 2026-11-19, as the direct path's `udp_reask`), and the datagrams that wait
    /// for that answer, each with whether the engine put it together from the app's fragments.
    last_up: Instant,
    asking: bool,
    held: Vec<(Vec<u8>, bool)>,
    /// TCP: a FIN each way, or a reset, seen.
    fin_up: bool,
    fin_down: bool,
    reset: bool,
    /// When it closed, for the last segments' linger.
    closed: Option<Instant>,
}

/// An app's echo identifier sent through the default tunnel.
struct Eflow {
    tunnel: u32,
    last: Instant,
}

/// One tunnel.
#[allow(clippy::struct_excessive_bools)]
struct Tunnel {
    config: Arc<Config>,
    local_network: bool,
    core: Box<dyn Core>,
    socket: Option<Arc<UdpSocket>>,
    /// Grows when the tunnel is set anew or its task ends: a task of an older generation stops.
    generation: u64,
    /// Whether a task carries it now.
    carried: bool,
    /// Wakes its task: a handshake began, and the timers must run.
    wake: Arc<Notify>,
    pending: Vec<Vec<u8>>,
    /// When the timers last ran, and the last datagram passed the core, in time since the phone started
    /// (`CLOCK_BOOTTIME`, as the core's own timers): a pause spent asleep counts (fix round, finding 7).
    last_timers: Duration,
    handshaking: bool,
    unanswered: u32,
    received: Option<Duration>,
    error: Option<&'static str>,
    plain_dns: bool,
    endpoint: Option<SocketAddr>,
    resolved_at: Option<Instant>,
    resolutions: u64,
    /// Its own cache of answers (ADR 0035, question 4: "a cache per route").
    answers: DnsCache,
    /// The fragments it decrypted, put together (fix round, finding 4).
    fragments: crate::fragments::Reassembler,
}

impl Tunnel {
    fn new(configured: &Configured, generation: u64) -> Self {
        Self::with_core(
            configured,
            Box::new(GotaTun::new(&configured.config)),
            generation,
        )
    }

    fn with_core(configured: &Configured, core: Box<dyn Core>, generation: u64) -> Self {
        let endpoint = match configured.config.peer.endpoint {
            Endpoint::Address(address) => Some(address),
            Endpoint::Name(..) => None,
        };
        Self {
            config: Arc::clone(&configured.config),
            local_network: configured.local_network,
            core,
            socket: None,
            generation,
            carried: false,
            wake: Arc::new(Notify::new()),
            pending: Vec::new(),
            last_timers: Duration::ZERO,
            handshaking: false,
            unanswered: 0,
            received: None,
            error: None,
            plain_dns: false,
            endpoint,
            resolved_at: None,
            resolutions: 0,
            answers: DnsCache::default(),
            fragments: crate::fragments::Reassembler::new(BACK_FRAGMENTS),
        }
    }

    /// Whether the timers must run each second: a session or a handshake lives, or the configuration
    /// asks for keepalives.
    fn ticks(&self) -> bool {
        self.handshaking || self.core.keeps_alive() || self.core.session_age().is_some()
    }

    /// The timers, at `now` since the phone started: what they ask is sent.
    fn tick(&mut self, counters: &Counters, now: Duration) {
        self.last_timers = now;
        match self.core.timers() {
            Timers::Send(datagram) => self.out(datagram, counters),
            Timers::Expired(lost) => {
                self.handshaking = false;
                Counters::add(&counters.tunnel_lost, lost as u64);
            }
            Timers::Idle => {}
        }
    }

    /// The timers, if they have not run for [`TICK`]: before a packet either way after a pause, since the
    /// core stamps events with the time of their last run, which alone expires a session the server has
    /// dropped (the spike).
    fn catch_up(&mut self, counters: &Counters, now: Duration) {
        if now.saturating_sub(self.last_timers) >= TICK {
            self.tick(counters, now);
        }
    }

    /// After a network change, the server learns the new address at once: a keepalive, or a handshake when
    /// the session is old enough to be renewed (`REKEY_AFTER_TIME`, two minutes).
    fn roam(&mut self, counters: &Counters, now: Duration) {
        self.catch_up(counters, now);
        let datagram = match self.core.session_age() {
            Some(age) if age < Duration::from_secs(120) => self.core.keepalive(),
            Some(_) => self.core.handshake(),
            None => None,
        };
        if let Some(datagram) = datagram {
            self.out(datagram, counters);
        }
    }

    /// Sends a datagram the core made, or keeps it for the socket being made.
    fn out(&mut self, datagram: Vec<u8>, counters: &Counters) {
        // WireGuard's message type 1 is a handshake initiation (the whitepaper, 5.4.2).
        if datagram.first() == Some(&1) {
            if !self.handshaking {
                self.wake.notify_one();
            }
            self.handshaking = true;
            self.unanswered = self.unanswered.saturating_add(1);
            Counters::add(&counters.tunnel_handshakes, 1);
        }
        match &self.socket {
            Some(socket) => {
                if socket.try_send(&datagram).is_err() {
                    Counters::add(&counters.tunnel_lost, 1);
                }
            }
            None if self.pending.len() < PENDING => self.pending.push(datagram),
            None => Counters::add(&counters.tunnel_lost, 1),
        }
    }

    /// An app's packet into the session, at `now` since the phone started.
    fn send(&mut self, packet: &[u8], counters: &Counters, now: Duration) {
        self.catch_up(counters, now);
        Counters::add(&counters.tunnel_up, 1);
        match self.core.send(packet) {
            Sent::Data(datagram) | Sent::Handshake(datagram) => self.out(datagram, counters),
            Sent::Queued => {}
            Sent::Dropped => Counters::add(&counters.tunnel_lost, 1),
        }
    }

    fn state(&self, id: u32, flows: usize, now: Duration) -> TunnelState {
        TunnelState {
            id,
            handshake: self.core.session_age(),
            received: self.received.map(|at| now.saturating_sub(at)),
            error: self.error,
            not_answering: self.unanswered >= UNANSWERED,
            plain_dns: self.plain_dns,
            connected: self.socket.is_some(),
            flows,
            configured: true,
            resolutions: self.resolutions,
        }
    }
}

/// The table of tunnels and their flows.
struct Table {
    /// The tunnels' numbers in the order set: the first is the default, unless [`TunnelSetting::default`] names one.
    order: Vec<u32>,
    /// The user's default tunnel, set or not ([`TunnelSetting::default`]).
    default: Option<u32>,
    /// Every app the network part named at its last hand-over ([`TunnelSetting::known`]), and its answers for the
    /// others.
    known: Option<Arc<HashSet<u32>>>,
    answers: HashMap<u32, Answer>,
    tunnels: HashMap<u32, Tunnel>,
    routes: HashMap<u32, u32>,
    log_destinations: bool,
    flows: HashMap<FlowKey, Tflow>,
    back: HashMap<BackKey, FlowKey>,
    echoes: HashMap<EchoKey, Eflow>,
    echo_back: HashMap<(u32, u16, IpAddr), EchoKey>,
    /// The number of the last generation handed out.
    generations: u64,
    /// The log's numbers of flows the setting ended, for the engine's thread to end in the log: the log's
    /// clock is read there alone (`logbook`), and `Tunnels::set` runs on the network part's.
    ended: Vec<u64>,
    /// The engine's tunnel, for the tasks the table starts, and the network's changes they follow.
    tun: Option<(Arc<Tun>, watch::Receiver<u64>)>,
    /// The engine's own lookups through a tunnel that wait for their answers, by the way back's key (ADR 0058,
    /// decision 3): Android's resolver's, which the engine answers itself.
    asks: HashMap<BackKey, oneshot::Sender<Vec<u8>>>,
}

impl Default for Table {
    fn default() -> Self {
        Self {
            order: Vec::new(),
            default: None,
            known: None,
            answers: crate::map(),
            tunnels: crate::map(),
            routes: crate::map(),
            log_destinations: false,
            flows: crate::map(),
            back: crate::map(),
            echoes: crate::map(),
            echo_back: crate::map(),
            generations: 0,
            ended: Vec::new(),
            tun: None,
            asks: crate::map(),
        }
    }
}

/// The engine's tunnels: the table, and flags read on each packet and each new flow without its lock.
#[derive(Default)]
pub(super) struct Tunnels {
    table: Mutex<Table>,
    /// Whether any app is sent through any tunnel.
    any: AtomicBool,
    /// Whether any tunnelled flow or echo is open.
    carrying: AtomicBool,
    /// Whether the network part named the apps it knows ([`TunnelSetting::known`]): a flow of another must wait for its
    /// app.
    asks: AtomicBool,
    /// Whether the network part holds every app ([`TunnelSetting::held`]).
    held: AtomicBool,
    /// Woken when the setting changed, for the engine's loop to start what must start.
    pub(super) changed: Notify,
}

/// What a tunnelled packet from an app gave.
pub(super) enum Forwarded {
    /// Into the tunnel; with a tunnel whose task must start.
    Sent(Option<u32>),
    /// Answered for the app: an error, or a lookup from the tunnel's cache.
    Answer(Vec<u8>),
    /// Held: its app paused, and Android is asked again whose its socket is (`ask_again`, when `true`).
    Held(bool),
}

/// What the log is told of a packet once the table's lock is let go: the table is a leaf lock, taken after
/// any of the log's and never held while the log is called, whose `live` flows `hide_chained` holds while it
/// asks each flow's route, which takes the table (fix round, the engine's review, finding 3: the two orders
/// deadlocked).
#[derive(Default)]
#[must_use]
struct Later {
    up: Option<(Arc<FlowBytes>, usize, usize)>,
    down: Option<(Arc<FlowBytes>, usize, usize)>,
    lookup: Option<(Option<u32>, usize)>,
    answered: Option<(Option<u32>, usize)>,
    learn: Option<Vec<u8>>,
    /// The log's numbers of flows that ended.
    ended: Vec<u64>,
}

impl Later {
    fn run(self, shared: &Shared) {
        if let Some((bytes, app, wire)) = self.up {
            bytes.up(shared, app, wire);
        }
        if let Some((bytes, app, wire)) = self.down {
            bytes.down(shared, app, wire);
        }
        if let Some((uid, length)) = self.lookup {
            shared.lookup(uid, length);
        }
        if let Some(answer) = self.learn {
            shared.learn(&answer, None);
        }
        if let Some((uid, length)) = self.answered {
            shared.lookup_answered(uid, length);
        }
        for id in self.ended {
            shared.finish(id);
        }
    }
}

/// No room for a new tunnelled flow.
pub(super) struct Full;

/// Where a new tunnelled flow goes, once admitted: the configuration's address with the app's port, and
/// the destination inside the tunnel.
type Admitted = (SocketAddr, SocketAddr);

impl Tunnels {
    /// Sets the tunnels and the routes (`Engine::tunnels`). A tunnel whose configuration is the same as
    /// before keeps its core, its session and its flows; one set anew, or gone, loses them, and its flows
    /// end. An app whose tunnel changed has its UDP flows end, so that its next datagram takes its new
    /// route, as the chain's are (ADR 0044, decision 1); its TCP connections keep their way.
    pub(super) fn set(&self, setting: &TunnelSetting) {
        let ended = {
            let mut table = lock(&self.table);
            let default_before = table.default_route();
            let mut tunnels = std::mem::replace(&mut table.tunnels, crate::map());
            let mut order = Vec::new();
            let mut replaced = Vec::new();
            for configured in &setting.tunnels {
                if configured.id == 0 || order.contains(&configured.id) {
                    continue;
                }
                if order.len() == MAX_TUNNELS {
                    break;
                }
                order.push(configured.id);
                let same = tunnels.get(&configured.id).is_some_and(|t| {
                    Arc::ptr_eq(&t.config, &configured.config) || *t.config == *configured.config
                });
                let kept = if same {
                    tunnels.remove(&configured.id)
                } else {
                    None
                };
                let tunnel = if let Some(mut tunnel) = kept {
                    tunnel.local_network = configured.local_network;
                    tunnel
                } else {
                    if let Some(old) = tunnels.remove(&configured.id) {
                        old.wake.notify_one();
                    }
                    if table.order.contains(&configured.id) {
                        replaced.push(configured.id);
                    }
                    table.generations += 1;
                    Tunnel::new(configured, table.generations)
                };
                table.tunnels.insert(configured.id, tunnel);
            }
            // What is left is gone: its task, woken, stops when it sees that.
            for gone in tunnels.values() {
                gone.wake.notify_one();
            }
            drop(tunnels);
            table.order = order;
            // Every route is kept, also to a tunnel whose configuration is not set: its app waits, its flows
            // refused, until the configuration comes (`admit`); only the network part taking the route away sends the
            // app its other way (fix round, both reviews' first major finding).
            let mut routes: HashMap<u32, u32> = crate::map();
            routes.extend(
                setting
                    .routes
                    .iter()
                    .filter(|(_, t)| **t != 0)
                    .map(|(&uid, &t)| (uid, t)),
            );
            let moved: Vec<Option<u32>> = table
                .routes
                .iter()
                .filter(|(uid, t)| routes.get(uid) != Some(t))
                .map(|(&uid, _)| Some(uid))
                .chain(
                    routes
                        .keys()
                        .filter(|uid| !table.routes.contains_key(uid))
                        .map(|&uid| Some(uid)),
                )
                .collect();
            table.routes = routes;
            table.log_destinations = setting.log_destinations;
            table.default = setting.default.filter(|&id| id != 0);
            table.known.clone_from(&setting.known);
            if let Some(known) = &setting.known {
                // An app now named goes by the setting's routes, no longer by an answer.
                table.answers.retain(|uid, _| !known.contains(uid));
            }
            self.asks.store(setting.known.is_some(), Ordering::Release);
            self.held.store(setting.held, Ordering::Release);
            self.any.store(!table.routes.is_empty(), Ordering::Release);
            // The UDP flows of no app's and of Android's resolver's lookups (ADR 0058, decision 3) went through the
            // default tunnel, and are in no app's routes: they end when the default changes, or no app goes through a
            // tunnel any more, so that their next datagram takes the new way.
            let default_moved = table.default_route() != default_before;
            // Flows of a tunnel gone or set anew end, whose source may no longer be the configuration's.
            table.end_where(|(_, flow, protocol)| {
                replaced.contains(&flow.tunnel)
                    || (protocol == UDP && moved.contains(&flow.uid))
                    || (protocol == UDP
                        && default_moved
                        && flow.uid.is_none_or(|uid| uid == super::unnamed::AID_DNS))
            })
        };
        // Ended in the log by the engine's thread, when it next turns (`Loop::tunnels_changed`): the log's clock is
        // read there alone, and this runs on the network part's.
        lock(&self.table).ended.extend(ended);
        self.update_carrying();
        self.changed.notify_one();
    }

    /// The setting as it stands, for the next engine ([`super::Handover`]).
    pub(super) fn setting(&self) -> TunnelSetting {
        let table = lock(&self.table);
        TunnelSetting {
            tunnels: table
                .order
                .iter()
                .filter_map(|id| {
                    table.tunnels.get(id).map(|t| Configured {
                        id: *id,
                        config: Arc::clone(&t.config),
                        local_network: t.local_network,
                    })
                })
                .collect(),
            routes: table.routes.clone(),
            log_destinations: table.log_destinations,
            default: table.default,
            known: table.known.clone(),
            held: self.held.load(Ordering::Acquire),
        }
    }

    /// Whether a new flow must wait for its app to be named before its route: the network part named the apps it knows,
    /// so that one it did not name is asked of it.
    pub(super) fn asks(&self) -> bool {
        self.asks.load(Ordering::Acquire)
    }

    /// Whether the network part named the app `uid`, and if not, what it answered.
    pub(super) fn newcomer(&self, uid: u32) -> Newcomer {
        let table = lock(&self.table);
        if table
            .known
            .as_ref()
            .is_none_or(|known| known.contains(&uid))
        {
            return Newcomer::Named;
        }
        match table.answers.get(&uid) {
            Some(Answer::Route(route)) => Newcomer::Answered(*route),
            Some(Answer::Refused(_)) | None => Newcomer::Unanswered,
        }
    }

    /// Whether a flow of the app `uid` must ask the network part where it goes: not named, and no answer yet, or a
    /// refusal older than [`ASK_AGAIN`].
    pub(super) fn must_ask(&self, uid: u32, now: Instant) -> bool {
        let table = lock(&self.table);
        if table
            .known
            .as_ref()
            .is_none_or(|known| known.contains(&uid))
        {
            return false;
        }
        match table.answers.get(&uid) {
            Some(Answer::Route(_)) => false,
            Some(Answer::Refused(at)) => now.saturating_duration_since(*at) >= ASK_AGAIN,
            None => true,
        }
    }

    /// Notes the network part's answer for the app `uid`, or that none came: a late answer replaces the refusal, and a
    /// refusal never replaces an answer.
    pub(super) fn answered(&self, uid: u32, answer: Option<AppRoute>, now: Instant) {
        let mut table = lock(&self.table);
        match answer {
            Some(route) => {
                table.answers.insert(uid, Answer::Route(route));
            }
            None => {
                if !matches!(table.answers.get(&uid), Some(Answer::Route(_))) {
                    table.answers.insert(uid, Answer::Refused(now));
                }
            }
        }
    }

    /// The network part's answers kept, by UID, `None` for a refusal: for the debug builds' dump.
    pub(super) fn answers(&self) -> Vec<(u32, Option<AppRoute>)> {
        let table = lock(&self.table);
        let mut answers: Vec<_> = table
            .answers
            .iter()
            .map(|(uid, answer)| {
                (
                    *uid,
                    match answer {
                        Answer::Route(route) => Some(*route),
                        Answer::Refused(_) => None,
                    },
                )
            })
            .collect();
        // Sorted with the table let go, which each new flow takes (`route_of`).
        drop(table);
        crate::sort_by(&mut answers, |a, b| a.0.cmp(&b.0));
        answers
    }

    /// Whether the network part holds every app ([`TunnelSetting::held`]).
    pub(super) fn holds_every_app(&self) -> bool {
        self.held.load(Ordering::Acquire)
    }

    /// Whether the tunnel `t` has its configuration set and its server answers, as its state says (`not_answering`):
    /// the way of Android's resolver's lookups while any app goes through a tunnel (ADR 0058, decision 3).
    pub(super) fn answering(&self, t: u32) -> bool {
        lock(&self.table)
            .tunnels
            .get(&t)
            .is_some_and(|tunnel| tunnel.unanswered < UNANSWERED)
    }

    /// The tests' way to a tunnel whose server answered, or left `n` handshakes unanswered.
    #[cfg(test)]
    pub(super) fn unanswered_for_tests(&self, t: u32, n: u32) {
        if let Some(tunnel) = lock(&self.table).tunnels.get_mut(&t) {
            tunnel.unanswered = n;
        }
    }

    /// Sends `query` through the tunnel `t` to its configuration's DNS server, as a lookup of the engine's own (ADR 0058,
    /// decision 3: Android's resolver's, which the engine answers itself, local names apart): from the configuration's
    /// address, at a port the way back knows no flow by, into the tunnel's session. Gives what waits for the answer, which
    /// the way back hands it ([`back`]), the key to give back with [`Tunnels::forget_ask`], and the tunnel whose task
    /// must start. `None` where the tunnel has no configuration set, no DNS server its `AllowedIPs` let through, or too
    /// many lookups wait.
    pub(super) fn ask_dns(
        &self,
        shared: &Shared,
        t: u32,
        query: &[u8],
    ) -> Option<(oneshot::Receiver<Vec<u8>>, BackKey, Option<u32>)> {
        let mut table = lock(&self.table);
        if table.asks.len() >= ASKS {
            return None;
        }
        let tunnel = table.tunnels.get(&t)?;
        let config = &tunnel.config;
        let dns = config
            .dns
            .iter()
            .copied()
            .filter(|dns| config.peer.allows(*dns) && config.addresses.like(*dns).is_some())
            .min_by_key(IpAddr::is_ipv6)?;
        let from = config.addresses.like(dns)?;
        let to = SocketAddr::new(dns, 53);
        let mut port = [0u8; 2];
        let key = (0..8).find_map(|_| {
            getrandom::fill(&mut port).ok()?;
            let key = (t, UDP, to, u16::from_be_bytes(port).max(1_024));
            (!table.back.contains_key(&key) && !table.asks.contains_key(&key)).then_some(key)
        })?;
        let packet = packet::udp(SocketAddr::new(from, key.3), to, query)?;
        let (sender, answer) = oneshot::channel();
        table.asks.insert(key, sender);
        let tunnel = table.tunnels.get_mut(&t)?;
        tunnel.send(&packet, &shared.counters, shared.clock.since_boot());
        Counters::add(&shared.counters.bytes_up, query.len() as u64);
        let start = restart(tunnel, t);
        Some((answer, key, start))
    }

    /// The engine's own lookup of `key` waits no more ([`Tunnels::ask_dns`]).
    pub(super) fn forget_ask(&self, key: BackKey) {
        lock(&self.table).asks.remove(&key);
    }

    /// The answer the tunnel `t` keeps for `query`'s question, as a tunnelled app's lookup is answered from it.
    pub(super) fn cached_answer(&self, t: u32, query: &[u8], now: Duration) -> Option<Vec<u8>> {
        lock(&self.table)
            .tunnels
            .get_mut(&t)?
            .answers
            .answer(query, now)
    }

    /// Whether any app is sent through any tunnel.
    pub(super) fn any(&self) -> bool {
        self.any.load(Ordering::Acquire)
    }

    /// Whether any tunnelled flow is open: the one check every packet makes.
    fn carrying(&self) -> bool {
        self.carrying.load(Ordering::Acquire)
    }

    fn update_carrying(&self) {
        let table = lock(&self.table);
        let carrying = !table.flows.is_empty() || !table.echoes.is_empty();
        self.carrying.store(carrying, Ordering::Release);
    }

    /// The tunnel the app `uid` is sent through, if one: its own, or for an app Android cannot name the
    /// default while any app is sent through one: the user's default, as the network part named it, whether or not its
    /// configuration is set, else the first set.
    /// With no configuration set at all, a flow of no app gets the number 0, which no tunnel has: it is
    /// refused, never sent directly; and while the user's default is not set, its number, which refuses it
    /// too, never sending it through another configuration (fix round, security review m4).
    pub(super) fn route_of(&self, uid: Option<u32>) -> Option<u32> {
        if !self.any() {
            return None;
        }
        let table = lock(&self.table);
        match uid {
            Some(uid) => table.routes.get(&uid).copied(),
            None => Some(
                table
                    .default
                    .or_else(|| table.order.first().copied())
                    .unwrap_or(0),
            ),
        }
    }

    /// The default tunnel, while any app is sent through one: the way of ICMP echo.
    pub(super) fn default_tunnel(&self) -> Option<u32> {
        self.route_of(None)
    }

    /// Whether `destination` goes directly for an app of the tunnel `t`, by its "local network directly"
    /// (ADR 0035, question 8): a private, link-local, unique-local or multicast address, but not one of the
    /// configuration's own, its DNS servers', or the network part's own addresses, which go through the tunnel.
    /// A destination inside an `AllowedIPs` entry at least as narrow as its local range (a company's
    /// 10.0.0.0/8 behind its server) goes through the tunnel: the more specific wins, as in `WireGuard`'s own
    /// routing (fix round, finding 5).
    pub(super) fn local_directly(&self, t: u32, destination: IpAddr, shared: &Shared) -> bool {
        let table = lock(&self.table);
        let Some(tunnel) = table.tunnels.get(&t) else {
            return false;
        };
        let Some(range) = local_range(destination) else {
            return false;
        };
        let claimed = tunnel
            .config
            .peer
            .allowed_ips
            .iter()
            .any(|n| n.prefix >= range && n.contains(destination));
        tunnel.local_network
            && !claimed
            && !shared.is_tunnel_dns(destination)
            && !tunnel.config.dns.contains(&destination)
            && !tunnel.config.addresses.covers(destination)
            && !own_address(shared, destination)
    }

    /// Whether the destinations of tunnelled flows are kept.
    pub(super) fn logs_destinations(&self) -> bool {
        lock(&self.table).log_destinations
    }

    /// The engine's loop started on `tun`: the tasks the table starts write there, and follow `changes`.
    pub(super) fn attach(&self, tun: &Arc<Tun>, changes: &watch::Receiver<u64>) {
        lock(&self.table).tun = Some((Arc::clone(tun), changes.clone()));
    }

    /// Every tunnel's state, in the order set, then one for each tunnel apps are routed to whose
    /// configuration is not set, by number: its apps wait.
    pub(super) fn states(&self, now: Duration) -> Vec<TunnelState> {
        let table = lock(&self.table);
        let mut states: Vec<TunnelState> = table
            .order
            .iter()
            .filter_map(|id| {
                let flows = table.flows.values().filter(|f| f.tunnel == *id).count();
                table.tunnels.get(id).map(|t| t.state(*id, flows, now))
            })
            .collect();
        let mut missing: Vec<u32> = table
            .routes
            .values()
            .copied()
            .filter(|id| !table.tunnels.contains_key(id))
            .collect();
        // Sorted with the table let go, which each new flow takes (`route_of`).
        drop(table);
        crate::sort(&mut missing);
        missing.dedup();
        states.extend(missing.into_iter().map(|id| TunnelState {
            id,
            handshake: None,
            received: None,
            error: None,
            not_answering: false,
            plain_dns: false,
            connected: false,
            flows: 0,
            configured: false,
            resolutions: 0,
        }));
        states
    }

    /// Where a new flow of the app at `app` to `shown` goes through the tunnel `t`, if it may: inside the
    /// peer's `AllowedIPs`, of a version the configuration has an address of. Lookups to the network part's own DNS
    /// address go to the configuration's DNS server, of the same version where `same_version` asks (TCP
    /// and echo, whose packets keep their version), else of either.
    fn admit(
        &self,
        t: u32,
        app: SocketAddr,
        shown: SocketAddr,
        shared: &Shared,
        same_version: bool,
    ) -> Option<Admitted> {
        let table = lock(&self.table);
        admit(&table, t, app, shown, shared, same_version)
    }

    /// As [`Tunnels::admit`], in the lab's B build (`engine/standins_b.rs`), for the flow `key`: one whose destination
    /// is a B stand-in goes to `real`, its name's address, where the peer's `AllowedIPs` let it through and the
    /// configuration has an address of its version. Where the way back's key, `(t, protocol, to, the source's port)`,
    /// is another flow's, as two stand-ins whose names share an address make it for one app port (the plan's audit,
    /// M2), the flow takes a source port of the engine's choosing, free in the way back and among the engine's own
    /// lookups (as [`Tunnels::ask_dns`] chooses one); `forward` and `back` swap it. A flow of no stand-in takes such a
    /// port only where a B flow holds its key, else it is admitted as before, and [`Tunnels::open`] refuses it as
    /// before. `None` where the tunnel does not carry it, or where no port is free, which B counts.
    #[cfg(feature = "standins-b")]
    pub(super) fn admit_b(
        &self,
        t: u32,
        key: FlowKey,
        real: Option<IpAddr>,
        shared: &Shared,
        same_version: bool,
    ) -> Option<Admitted> {
        let table = lock(&self.table);
        let (protocol, app, shown) = key;
        let (from, to) = match real {
            Some(ip) => {
                let config = &table.tunnels.get(&t)?.config;
                if !config.peer.allows(ip) {
                    return None;
                }
                (
                    SocketAddr::new(config.addresses.like(ip)?, app.port()),
                    SocketAddr::new(ip, shown.port()),
                )
            }
            None => admit(&table, t, app, shown, shared, same_version)?,
        };
        let other = |port: u16| {
            table
                .back
                .get(&(t, protocol, to, port))
                .filter(|other| **other != key)
        };
        let moves = other(from.port())
            .is_some_and(|other| real.is_some() || crate::standins::is_stand_in(other.2.ip()));
        if !moves {
            return Some((from, to));
        }
        let mut bytes = [0u8; 2];
        let port = (0..8).find_map(|_| {
            getrandom::fill(&mut bytes).ok()?;
            let port = u16::from_be_bytes(bytes).max(1_024);
            (other(port).is_none() && !table.asks.contains_key(&(t, protocol, to, port)))
                .then_some(port)
        });
        let Some(port) = port else {
            shared.standins_b.count_collision();
            return None;
        };
        Some((SocketAddr::new(from.ip(), port), to))
    }

    /// Whether the tunnel `t` carries a flow to `address`: inside its peer's `AllowedIPs`, of a version its
    /// configuration has an address of (the lab's B build).
    #[cfg(feature = "standins-b")]
    pub(super) fn allows(&self, t: u32, address: IpAddr) -> bool {
        lock(&self.table).tunnels.get(&t).is_some_and(|tunnel| {
            tunnel.config.peer.allows(address) && tunnel.config.addresses.like(address).is_some()
        })
    }

    /// Notes a new tunnelled flow, admitted, and gives back the tunnel whose task must start, if one.
    /// [`Full`] when as many flows as allowed are open: the caller drops what it carries.
    /// The log's number of a flow it takes the place of on the same ends (a new SYN after a closed
    /// connection) comes back too, for the caller to end in the log (fix round, finding 6).
    fn open(&self, key: FlowKey, flow: Tflow) -> Result<(Option<u32>, Option<u64>), Full> {
        let mut table = lock(&self.table);
        let back = (flow.tunnel, key.0, flow.to, flow.from.port());
        // The same back key for another flow: two app sockets of the same port, IPv4 and IPv6, to the same
        // DNS server through the version they share. The second is refused.
        if table.back.get(&back).is_some_and(|other| *other != key) {
            return Err(Full);
        }
        if !table.flows.contains_key(&key) && table.flows.len() >= FLOWS {
            return Err(Full);
        }
        let replaced = table.flows.remove(&key).map(|old| {
            table
                .back
                .remove(&(old.tunnel, key.0, old.to, old.from.port()));
            old.id
        });
        let tunnel = flow.tunnel;
        table.back.insert(back, key);
        table.flows.insert(key, flow);
        drop(table);
        self.carrying.store(true, Ordering::Release);
        Ok((self.wanted(tunnel), replaced.filter(|&id| id != 0)))
    }

    /// Whether the tunnel `t` needs its task started, which the caller starts: it has none.
    fn wanted(&self, t: u32) -> Option<u32> {
        let mut table = lock(&self.table);
        let tunnel = table.tunnels.get_mut(&t)?;
        (!tunnel.carried).then(|| {
            tunnel.carried = true;
            t
        })
    }
}

impl Table {
    /// The tunnel flows of no app take while any app goes through one, as [`Tunnels::route_of`] gives it, or `None`.
    fn default_route(&self) -> Option<u32> {
        (!self.routes.is_empty()).then(|| {
            self.default
                .or_else(|| self.order.first().copied())
                .unwrap_or(0)
        })
    }

    /// Ends the flows `ended` says, and gives back their numbers in the log.
    fn end_where(&mut self, ended: impl Fn((&FlowKey, &Tflow, u8)) -> bool) -> Vec<u64> {
        let gone: Vec<FlowKey> = self
            .flows
            .iter()
            .filter(|(key, flow)| {
                !self.tunnels.contains_key(&flow.tunnel) || ended((key, flow, key.0))
            })
            .map(|(key, _)| *key)
            .collect();
        let mut ids = Vec::new();
        for key in gone {
            if let Some(flow) = self.flows.remove(&key) {
                self.back
                    .remove(&(flow.tunnel, key.0, flow.to, flow.from.port()));
                if flow.id != 0 {
                    ids.push(flow.id);
                }
            }
        }
        let tunnels = &self.tunnels;
        self.echoes
            .retain(|_, echo| tunnels.contains_key(&echo.tunnel));
        let echoes = &self.echoes;
        self.echo_back.retain(|_, key| echoes.contains_key(key));
        ids
    }

    /// Forgets flows that ended, and those silent past their bound: a closed TCP connection after the
    /// linger of its last segments, a UDP flow silent `udp_idle`, an echo `ECHO_IDLE`.
    fn sweep(&mut self, now: Instant, shared: &Shared) -> Vec<u64> {
        let limits = shared.limits;
        let ids = self.end_where(|(_, flow, protocol)| {
            let silent = now.saturating_duration_since(flow.last);
            match protocol {
                TCP => {
                    flow.closed
                        .is_some_and(|at| now.saturating_duration_since(at) >= limits.close_linger)
                        || silent >= TCP_IDLE
                }
                _ => silent >= limits.udp_idle,
            }
        });
        self.echoes
            .retain(|_, echo| now.saturating_duration_since(echo.last) < ECHO_IDLE);
        let echoes = &self.echoes;
        self.echo_back.retain(|_, key| echoes.contains_key(key));
        ids
    }
}

fn admit(
    table: &Table,
    t: u32,
    app: SocketAddr,
    shown: SocketAddr,
    shared: &Shared,
    same_version: bool,
) -> Option<Admitted> {
    let config = &table.tunnels.get(&t)?.config;
    let to_ip = if shared.is_tunnel_dns(shown.ip()) {
        let dns = config.dns_like(shown.ip())?;
        if same_version && dns.is_ipv4() != shown.is_ipv4() {
            return None;
        }
        dns
    } else {
        shown.ip()
    };
    if !config.peer.allows(to_ip) {
        return None;
    }
    let from = config.addresses.like(to_ip)?;
    Some((
        SocketAddr::new(from, app.port()),
        SocketAddr::new(to_ip, shown.port()),
    ))
}

/// The prefix of the local range `address` is in, as "local network directly" reads them: IPv4's private
/// ranges (RFC 1918), link-local (RFC 3927) and multicast, IPv6's link-local, unique-local (RFC 4193) and
/// multicast; `None` for any other address.
fn local_range(address: IpAddr) -> Option<u8> {
    match address {
        IpAddr::V4(a) => {
            let [first, second, ..] = a.octets();
            match (first, second) {
                (10, _) => Some(8),
                (172, 16..=31) => Some(12),
                (192, 168) | (169, 254) => Some(16),
                (224..=239, _) => Some(4),
                _ => None,
            }
        }
        IpAddr::V6(a) if a.is_unicast_link_local() => Some(10),
        IpAddr::V6(a) if a.is_unique_local() => Some(7),
        IpAddr::V6(a) if a.is_multicast() => Some(8),
        IpAddr::V6(_) => None,
    }
}

#[cfg(test)]
fn is_local(address: IpAddr) -> bool {
    local_range(address).is_some()
}

/// Whether `address` is one of the network part's own in the tunnel: its address, the fake peer, its DNS address.
pub(super) fn own_address(shared: &Shared, address: IpAddr) -> bool {
    let at = shared.addresses;
    [
        IpAddr::V4(at.tun4),
        IpAddr::V4(at.fake4),
        IpAddr::V4(at.dns4),
        IpAddr::V6(at.tun6),
        IpAddr::V6(at.fake6),
        IpAddr::V6(at.dns6),
    ]
    .contains(&address)
}

/// The bytes a TCP segment carries.
pub(super) fn tcp_payload(packet: &[u8], parsed: &Packet) -> usize {
    let offset = packet
        .get(parsed.transport + 12)
        .map_or(20, |b| usize::from(b >> 4) * 4);
    parsed.length.saturating_sub(parsed.transport + offset)
}

/// A packet into the tunnel `t` that is larger than its MTU and may not be fragmented gets the app an
/// error that says what passes, as from its destination, as a router would answer: IPv4's "fragmentation
/// needed", `ICMPv6`'s "packet too big". A datagram the engine put together from the app's own fragments
/// passes as it is, since it came fragmented and an error would only have it fragmented again.
fn too_big(
    packet: &[u8],
    (source, destination): (IpAddr, IpAddr),
    mtu: u16,
    reassembled: bool,
) -> Option<Vec<u8>> {
    if packet.len() <= usize::from(mtu) || reassembled || !swap::dont_fragment(packet) {
        return None;
    }
    packet::too_big(packet, destination, source, u32::from(mtu))
}

impl Shared {
    /// Counts a new tunnelled flow and keeps it for tests; for the log, as a chained one is: its
    /// destination stays out unless "Log where these apps connect" is on.
    pub(super) fn record_tunnelled(&self, mut flow: Flow, t: u32) -> Option<Arc<FlowBytes>> {
        flow.via = Via::Tunnel(t);
        self.record_via(flow, None)
    }
}

/// What the app's packet of an open tunnelled flow becomes: into the tunnel, answered, held, or not one;
/// and what the log is told once the table's lock is let go.
#[allow(clippy::too_many_lines)]
fn forward(
    table: &mut Table,
    shared: &Shared,
    key: FlowKey,
    (packet, parsed): (&mut [u8], &Packet),
    reassembled: bool,
) -> Option<(Forwarded, Later)> {
    let counters = &shared.counters;
    let now = Instant::now();
    let boot = shared.clock.since_boot();
    let mut later = Later::default();
    let flow = table.flows.get_mut(&key)?;
    let t = flow.tunnel;
    if parsed.protocol == TCP {
        let flags = packet::tcp_flags(packet, parsed);
        // A new connection on the ends of one that closed: routed anew.
        if flags & SYN != 0 && flags & ACK == 0 && (flow.reset || (flow.fin_up && flow.fin_down)) {
            return None;
        }
        flow.fin_up |= flags & FIN != 0;
        flow.reset |= flags & RST != 0;
        if flow.closed.is_none() && (flow.reset || (flow.fin_up && flow.fin_down)) {
            flow.closed = Some(now);
        }
    } else {
        // UDP: while Android is asked whose the socket is, what the app sends waits; after a pause, Android
        // is asked again, as the direct path asks (ADR 0044's `udp_reask`; the maintainer's answer 5).
        if flow.asking {
            if flow.held.len() < shared.limits.udp_waiting {
                flow.held
                    .push((packet[..parsed.length].to_vec(), reassembled));
            } else {
                Counters::add(&counters.skipped, 1);
            }
            return Some((Forwarded::Held(false), later));
        }
        if now.saturating_duration_since(flow.last_up) >= shared.limits.udp_reask {
            flow.asking = true;
            flow.held
                .push((packet[..parsed.length].to_vec(), reassembled));
            return Some((Forwarded::Held(true), later));
        }
        flow.last_up = now;
    }
    flow.last = now;
    let (from, to, lookups, uid, bytes) = (
        flow.from,
        flow.to,
        flow.lookups,
        flow.uid,
        flow.bytes.clone(),
    );
    let tunnel = table.tunnels.get_mut(&t)?;
    let mtu = tunnel.config.mtu();
    if lookups && parsed.protocol == UDP {
        // The network part's DNS address answers: from the tunnel's cache, or the query rebuilt toward its server.
        let payload = packet::udp_payload(packet, parsed)?.to_vec();
        later.lookup = Some((uid, packet.len()));
        // Tracker blocking decides before the tunnel's server is asked (W8, part 3a; ADR 0053): the network part has a
        // tunnelled app's names only where it answers them, here, and blocks them by those alone.
        if let Some(answer) = shared.lookup_blocked(uid, &payload) {
            let rebuilt = packet::udp(key.2, key.1, &answer)?;
            later.answered = Some((uid, rebuilt.len()));
            return Some((Forwarded::Answer(rebuilt), later));
        }
        if let Some(mut answer) = tunnel.answers.answer(&payload, shared.clock.since_boot()) {
            crate::dns::uncache(&mut answer);
            shared.answer_blocked(uid, &payload, &mut answer);
            let rebuilt = packet::udp(key.2, key.1, &answer)?;
            later.answered = Some((uid, rebuilt.len()));
            return Some((Forwarded::Answer(rebuilt), later));
        }
        let rebuilt = packet::udp(from, to, &payload)?;
        tunnel.send(&rebuilt, counters, boot);
        Counters::add(&counters.bytes_up, payload.len() as u64);
        return Some((Forwarded::Sent(restart(tunnel, t)), later));
    }
    // Quoted as the app sent it, before the swap, which changes no length.
    if let Some(error) = too_big(
        &packet[..parsed.length],
        (parsed.source.ip(), parsed.destination.ip()),
        mtu,
        reassembled,
    ) {
        Counters::add(&counters.tunnel_too_big, 1);
        return Some((Forwarded::Answer(error), later));
    }
    // In the lab's B build, a flow may leave from a port of the engine's choosing (`Tunnels::admit_b`).
    #[cfg(feature = "standins-b")]
    let swapped = if from.port() == parsed.source.port() {
        swap::swap(packet, parsed, from.ip(), to.ip())
    } else {
        packet::set_ends(
            packet,
            parsed,
            from,
            SocketAddr::new(to.ip(), parsed.destination.port()),
        )
    };
    #[cfg(not(feature = "standins-b"))]
    let swapped = swap::swap(packet, parsed, from.ip(), to.ip());
    swapped?;
    if parsed.protocol == TCP && packet::tcp_flags(packet, parsed) & SYN != 0 {
        swap::clamp_mss(packet, parsed, swap::largest_mss(mtu, to.is_ipv4()));
    }
    let sent = &packet[..parsed.length];
    tunnel.send(sent, counters, boot);
    let start = restart(tunnel, t);
    let app_bytes = if parsed.protocol == TCP {
        tcp_payload(sent, parsed)
    } else {
        parsed.length.saturating_sub(parsed.transport + 8)
    };
    Counters::add(&counters.bytes_up, app_bytes as u64);
    later.up = bytes.map(|bytes| (bytes, app_bytes, sent.len()));
    Some((Forwarded::Sent(start), later))
}

/// The tunnel `t` if its task must start again: marked carried.
fn restart(tunnel: &mut Tunnel, t: u32) -> Option<u32> {
    (!tunnel.carried).then(|| {
        tunnel.carried = true;
        t
    })
}

/// What the way back makes of a packet the tunnel `t` decrypted: the packet for the app, or nothing, the
/// drop counted; and what the log is told once the table's lock is let go.
#[allow(clippy::too_many_lines)]
fn back(
    table: &mut Table,
    shared: &Shared,
    t: u32,
    mut packet: Vec<u8>,
) -> (Option<Vec<u8>>, Later) {
    let counters = &shared.counters;
    let mut later = Later::default();
    let Some(config) = table
        .tunnels
        .get(&t)
        .map(|tunnel| Arc::clone(&tunnel.config))
    else {
        return (None, later);
    };
    let read = swap::read(&packet);
    let (source, destination) = match &read {
        Back::Transport(parsed) => (parsed.source.ip(), parsed.destination.ip()),
        Back::EchoReply(echo) => (echo.source, echo.destination),
        Back::Error(error) => (error.source, error.destination),
        Back::Other => {
            Counters::add(&counters.tunnel_unmatched, 1);
            return (None, later);
        }
    };
    // From inside the peer's AllowedIPs, to this phone's address in the tunnel: nothing else comes in.
    if !config.peer.allows(source) || config.addresses.like(destination) != Some(destination) {
        Counters::add(&counters.tunnel_filtered, 1);
        return (None, later);
    }
    let now = Instant::now();
    // The answer to a lookup of the engine's own (ADR 0058, decision 3): handed to what waits for it, kept in the
    // tunnel's answers as a tunnelled app's, never written to the tun.
    if let Back::Transport(parsed) = &read
        && parsed.protocol == UDP
        && let Some(waiting) =
            table
                .asks
                .remove(&(t, UDP, parsed.source, parsed.destination.port()))
    {
        if let Some(payload) = packet::udp_payload(&packet, parsed) {
            Counters::add(&counters.bytes_down, payload.len() as u64);
            Counters::add(&counters.tunnel_down, 1);
            let answer = payload.to_vec();
            if let Some(tunnel) = table.tunnels.get_mut(&t) {
                tunnel.answers.insert(&answer, shared.clock.since_boot());
            }
            let _ = waiting.send(answer);
        }
        return (None, later);
    }
    let packet = match read {
        Back::Transport(parsed) => {
            let Some(&key) =
                table
                    .back
                    .get(&(t, parsed.protocol, parsed.source, parsed.destination.port()))
            else {
                Counters::add(&counters.tunnel_unmatched, 1);
                return (None, later);
            };
            let Some(flow) = table.flows.get_mut(&key) else {
                return (None, later);
            };
            flow.last = now;
            let (app, shown, lookups, uid, bytes) =
                (key.1, key.2, flow.lookups, flow.uid, flow.bytes.clone());
            if parsed.protocol == UDP && lookups {
                let Some(payload) = packet::udp_payload(&packet, &parsed) else {
                    return (None, later);
                };
                let mut answer = payload.to_vec();
                Counters::add(&counters.bytes_down, answer.len() as u64);
                later.learn = Some(answer.clone());
                if let Some(tunnel) = table.tunnels.get_mut(&t) {
                    tunnel.answers.insert(&answer, shared.clock.since_boot());
                }
                crate::dns::uncache(&mut answer);
                shared.answer_blocked(uid, &[], &mut answer);
                let rebuilt = packet::udp(shown, app, &answer);
                if let Some(rebuilt) = &rebuilt {
                    later.answered = Some((uid, rebuilt.len()));
                    Counters::add(&counters.tunnel_down, 1);
                }
                return (rebuilt, later);
            }
            if parsed.protocol == TCP {
                let flags = packet::tcp_flags(&packet, &parsed);
                flow.fin_down |= flags & FIN != 0;
                flow.reset |= flags & RST != 0;
                if flow.closed.is_none() && (flow.reset || (flow.fin_up && flow.fin_down)) {
                    flow.closed = Some(now);
                }
                if flags & SYN != 0 {
                    swap::clamp_mss(
                        &mut packet,
                        &parsed,
                        swap::largest_mss(config.mtu(), parsed.source.is_ipv4()),
                    );
                }
                if lookups {
                    later.learn = tcp_answer(&packet, &parsed);
                }
            }
            // In the lab's B build, the port of the engine's choosing gives way to the app's (`Tunnels::admit_b`).
            #[cfg(feature = "standins-b")]
            let swapped = if parsed.destination.port() == app.port() {
                swap::swap(&mut packet, &parsed, shown.ip(), app.ip())
            } else {
                packet::set_ends(
                    &mut packet,
                    &parsed,
                    SocketAddr::new(shown.ip(), parsed.source.port()),
                    app,
                )
            };
            #[cfg(not(feature = "standins-b"))]
            let swapped = swap::swap(&mut packet, &parsed, shown.ip(), app.ip());
            if swapped.is_none() {
                return (None, later);
            }
            let app_bytes = if parsed.protocol == TCP {
                tcp_payload(&packet, &parsed)
            } else {
                parsed.length.saturating_sub(parsed.transport + 8)
            };
            Counters::add(&counters.bytes_down, app_bytes as u64);
            later.down = bytes.map(|bytes| (bytes, app_bytes, packet.len()));
            packet
        }
        Back::EchoReply(echo) => {
            let Some(&key) = table.echo_back.get(&(t, echo.id, echo.source)) else {
                Counters::add(&counters.tunnel_unmatched, 1);
                return (None, later);
            };
            if let Some(flow) = table.echoes.get_mut(&key) {
                flow.last = now;
            }
            if swap::swap_echo(&mut packet, &echo, key.2, key.0).is_none() {
                return (None, later);
            }
            Counters::add(&counters.echo_replies, 1);
            packet
        }
        Back::Error(error) => {
            if config.addresses.like(error.from.ip()) != Some(error.from.ip()) {
                Counters::add(&counters.tunnel_filtered, 1);
                return (None, later);
            }
            let (app, shown) = match error.protocol {
                TCP | UDP => {
                    let key = table
                        .back
                        .get(&(t, error.protocol, error.to, error.from.port()));
                    let Some(&(_, app, shown)) = key else {
                        Counters::add(&counters.tunnel_unmatched, 1);
                        return (None, later);
                    };
                    (app.ip(), shown.ip())
                }
                _ => {
                    let key = table.echo_back.get(&(t, error.from.port(), error.to.ip()));
                    let Some(&(app, _, shown)) = key else {
                        Counters::add(&counters.tunnel_unmatched, 1);
                        return (None, later);
                    };
                    (app, shown)
                }
            };
            // In the lab's B build, the quote gets the app's own port back where the flow left from one of the engine's
            // choosing (`Tunnels::admit_b`), so that the app knows its packet.
            #[cfg(feature = "standins-b")]
            if matches!(error.protocol, TCP | UDP)
                && let Some(&(_, own, _)) =
                    table
                        .back
                        .get(&(t, error.protocol, error.to, error.from.port()))
                && own.port() != error.from.port()
                && swap::quoted_source_port(&mut packet, &error, own.port()).is_none()
            {
                return (None, later);
            }
            if swap::swap_error(&mut packet, &error, app, (app, shown)).is_none() {
                return (None, later);
            }
            packet
        }
        Back::Other => return (None, later),
    };
    Counters::add(&counters.tunnel_down, 1);
    (Some(packet), later)
}

/// A DNS answer over TCP when the segment holds one whole, after its two bytes of length, for naming: no
/// stream is put together for it. Android's resolver asks over TCP only for an answer cut short over UDP,
/// which then also named the flow.
fn tcp_answer(packet: &[u8], parsed: &Packet) -> Option<Vec<u8>> {
    let payload = tcp_payload(packet, parsed);
    let start = parsed.length.saturating_sub(payload);
    let segment = packet.get(start..parsed.length)?;
    let length = packet::u16_at(segment, 0)?;
    let message = segment.get(2..)?;
    (usize::from(length) == message.len()).then(|| message.to_vec())
}

impl super::Loop {
    /// A packet of an open tunnelled TCP or UDP flow, which goes into its tunnel: whether it was one.
    pub(super) async fn tunnelled(
        &self,
        packet: &mut [u8],
        parsed: &Packet,
        reassembled: bool,
    ) -> bool {
        let tunnels = &self.shared.tunnels;
        if !tunnels.carrying() {
            return false;
        }
        let key = (parsed.protocol, parsed.source, parsed.destination);
        let forwarded = {
            let mut table = lock(&tunnels.table);
            forward(&mut table, &self.shared, key, (packet, parsed), reassembled)
        };
        let Some((forwarded, later)) = forwarded else {
            return false;
        };
        later.run(&self.shared);
        match forwarded {
            Forwarded::Sent(start) => {
                if let Some(t) = start {
                    start_task(&self.shared, t);
                }
            }
            Forwarded::Answer(answer) => self.send(&answer).await,
            Forwarded::Held(ask) => {
                if ask {
                    super::spawn_task(ask_again(Arc::clone(&self.shared), key));
                }
            }
        }
        true
    }

    /// An app's echo request while any app goes through a tunnel: through the default tunnel, since
    /// Android cannot say whose it is (ADR 0035, question 7 as settled); refused where that tunnel cannot
    /// carry it. No record of it goes to the log, as for every echo. One the engine put together from the
    /// app's fragments passes whole, as TCP's and UDP's do.
    pub(super) async fn tunnel_echo(&self, packet: &mut [u8], request: &Echo, reassembled: bool) {
        let shared = &self.shared;
        let counters = &shared.counters;
        let refuse = || {
            Counters::add(&counters.echo_refused, 1);
            Counters::add(&counters.tunnel_refused, 1);
            packet::echo_refused(packet, request)
        };
        let Some(t) = shared.tunnels.default_tunnel() else {
            if let Some(error) = refuse() {
                self.send(&error).await;
            }
            return;
        };
        let shown = SocketAddr::new(request.destination, 0);
        let admitted = if crate::standins::is_stand_in(request.destination) {
            None
        } else {
            shared.tunnels.admit(
                t,
                SocketAddr::new(request.source, request.id),
                shown,
                shared,
                true,
            )
        };
        let Some((from, to)) = admitted else {
            if let Some(error) = refuse() {
                self.send(&error).await;
            }
            return;
        };
        let boot = shared.clock.since_boot();
        let (start, answer) = {
            let mut table = lock(&shared.tunnels.table);
            let key = (request.source, request.id, request.destination);
            if !table.echoes.contains_key(&key) && table.echoes.len() >= FLOWS {
                Counters::add(&counters.echo_dropped, 1);
                return;
            }
            table.echoes.insert(
                key,
                Eflow {
                    tunnel: t,
                    last: Instant::now(),
                },
            );
            table.echo_back.insert((t, request.id, to.ip()), key);
            let Some(tunnel) = table.tunnels.get_mut(&t) else {
                return;
            };
            let mtu = tunnel.config.mtu();
            if request.length > usize::from(mtu) && !reassembled {
                Counters::add(&counters.tunnel_too_big, 1);
                (
                    None,
                    packet::too_big(
                        &packet[..request.length],
                        request.destination,
                        request.source,
                        u32::from(mtu),
                    ),
                )
            } else {
                let Some(()) = swap::swap_echo(packet, request, from.ip(), to.ip()) else {
                    return;
                };
                tunnel.send(&packet[..request.length], counters, boot);
                Counters::add(&counters.echo_carried, 1);
                Counters::add(&counters.bytes_up, (request.length - request.icmp) as u64);
                (restart(tunnel, t), None)
            }
        };
        shared.tunnels.carrying.store(true, Ordering::Release);
        if let Some(t) = start {
            start_task(shared, t);
        }
        if let Some(answer) = answer {
            self.send(&answer).await;
        }
    }

    /// The setting changed (`Engine::tunnels`): the flows it ended are ended in the log, here on the engine's
    /// thread; and a tunnel whose configuration asks for keepalives starts at once, as `WireGuard`'s own
    /// implementations start such a peer, once an app is sent through it.
    pub(super) fn tunnels_changed(&self) {
        let shared = &self.shared;
        let ended = std::mem::take(&mut lock(&shared.tunnels.table).ended);
        for id in ended {
            shared.finish(id);
        }
        let start: Vec<u32> = {
            let mut table = lock(&shared.tunnels.table);
            let used: Vec<u32> = table.routes.values().copied().collect();
            table
                .tunnels
                .iter_mut()
                .filter(|(id, t)| !t.carried && t.core.keeps_alive() && used.contains(id))
                .map(|(id, t)| {
                    t.carried = true;
                    *id
                })
                .collect()
        };
        for t in start {
            start_task(shared, t);
        }
    }

    /// Forgets tunnelled flows that ended or fell silent; each ends in the log.
    pub(super) fn sweep_tunnels(&self) {
        let ids = lock(&self.shared.tunnels.table).sweep(Instant::now(), &self.shared);
        for id in ids {
            self.shared.finish_closed(id);
        }
        self.shared.tunnels.update_carrying();
    }
}

/// Asks Android again whose the app socket of the tunnelled UDP flow `key` is, off the event loop, after a
/// pause of its app (the maintainer's answer 5, 2026-11-19, as the direct path's `udp_reask`): the same app,
/// and what waited goes into the tunnel; another, or none, and the flow ends, in the log too, what waited is
/// dropped and counted, and the socket's next datagram is routed anew, for its new app. Never directly by
/// this flow.
async fn ask_again(shared: Arc<Shared>, key: FlowKey) {
    let named = super::upstream::owner(&shared, UDP, key.1, key.2).await;
    let (held, later, start) = {
        let mut table = lock(&shared.tunnels.table);
        let Some(flow) = table.flows.get_mut(&key) else {
            return;
        };
        let held = std::mem::take(&mut flow.held);
        flow.asking = false;
        if named != flow.uid {
            let ids = table.end_where(|(k, _, _)| *k == key);
            Counters::add(&shared.counters.udp_late, held.len() as u64);
            drop(table);
            shared.tunnels.update_carrying();
            for id in ids {
                shared.finish(id);
            }
            return;
        }
        flow.last_up = Instant::now();
        let mut later = Vec::new();
        let mut answers = Vec::new();
        let mut start = None;
        for (mut packet, reassembled) in held {
            let Ok(parsed) = packet::parse(&packet) else {
                continue;
            };
            if let Some((forwarded, effects)) = forward(
                &mut table,
                &shared,
                key,
                (&mut packet, &parsed),
                reassembled,
            ) {
                later.push(effects);
                match forwarded {
                    Forwarded::Answer(answer) => answers.push(answer),
                    Forwarded::Sent(Some(t)) => start = Some(t),
                    Forwarded::Sent(None) | Forwarded::Held(_) => {}
                }
            }
        }
        ((answers, table.tun.clone()), later, start)
    };
    for effects in later {
        effects.run(&shared);
    }
    if let Some(t) = start {
        start_task(&shared, t);
    }
    let (answers, tun) = held;
    if let Some((tun, _)) = tun {
        for answer in answers {
            send_to_app(&tun, &shared, &answer).await;
        }
    }
}

/// A held SYN of the app at `app` to `destination` whose app goes through the tunnel `t` (`tcp::open`):
/// the flow is noted and recorded, and its SYN goes into the tunnel, swapped. Gives what the app gets at
/// once, if anything: an error where the tunnel cannot carry it, or has no configuration yet. In the lab's B build,
/// `real` is the address of a B stand-in's name, which the flow goes to in its place (`engine/standins_b.rs`).
pub(super) fn open_tcp(
    shared: &Arc<Shared>,
    (uid, t): (Option<u32>, u32),
    (mut held, parsed): (Vec<u8>, Packet),
    #[cfg(feature = "standins-b")] real: Option<IpAddr>,
) -> Option<Vec<u8>> {
    let (app, destination) = (parsed.source, parsed.destination);
    let counters = &shared.counters;
    let mut flow = new_flow(shared, TCP, (app, destination), uid);
    #[cfg(feature = "standins-b")]
    let admitted = shared
        .tunnels
        .admit_b(t, (TCP, app, destination), real, shared, true);
    #[cfg(not(feature = "standins-b"))]
    let admitted = shared.tunnels.admit(t, app, destination, shared, true);
    let Some((from, to)) = admitted else {
        Counters::add(&counters.tunnel_refused, 1);
        flow.outcome = Outcome::Unreachable;
        shared.record_tunnelled(flow, t);
        return packet::unreachable(&held, &parsed, Unreachable::Prohibited);
    };
    let lookups = shared.is_tunnel_dns(destination.ip());
    // Counted as any flow; the log keeps none of the network part's own DNS address.
    let id = flow.id;
    let bytes = shared.record_tunnelled(flow, t);
    let now = Instant::now();
    let opened = shared.tunnels.open(
        (TCP, app, destination),
        Tflow {
            tunnel: t,
            uid,
            id,
            bytes,
            from,
            to,
            lookups,
            last: now,
            last_up: now,
            asking: false,
            held: Vec::new(),
            fin_up: false,
            fin_down: false,
            reset: false,
            closed: None,
        },
    );
    let Ok((start, replaced)) = opened else {
        Counters::add(&counters.tcp_refused, 1);
        if id != 0 {
            shared.finish(id);
        }
        // In the lab's B build, a B flow whose way back was taken meanwhile gets a reset, never silence (the plan's
        // audit, M2).
        #[cfg(feature = "standins-b")]
        if real.is_some() {
            let sequence = packet::tcp_sequence(&held, &parsed);
            return packet::tcp_reset(destination, app, 0, Some(sequence.wrapping_add(1)));
        }
        return None;
    };
    if let Some(old) = replaced {
        shared.finish_closed(old);
    }
    let forwarded = {
        let mut table = lock(&shared.tunnels.table);
        forward(
            &mut table,
            shared,
            (TCP, app, destination),
            (&mut held, &parsed),
            false,
        )
    };
    let answer = forwarded.and_then(|(forwarded, later)| {
        later.run(shared);
        match forwarded {
            Forwarded::Answer(answer) => Some(answer),
            Forwarded::Sent(_) | Forwarded::Held(_) => None,
        }
    });
    if let Some(t) = start {
        start_task(shared, t);
    }
    answer
}

/// What is known of a new flow once Android named its app, as the direct path begins one.
fn new_flow(
    shared: &Shared,
    protocol: u8,
    (app, destination): (SocketAddr, SocketAddr),
    uid: Option<u32>,
) -> Flow {
    let super::naming::Begun {
        id,
        name,
        named_by,
        network,
        ..
    } = shared.begin(destination, uid);
    let by_dns = (named_by == super::NamedBy::Dns)
        .then_some(name.as_deref())
        .flatten();
    let (dns, resolver) = shared.dns_use(destination, by_dns);
    Flow {
        id,
        protocol,
        app,
        destination,
        uid,
        outcome: Outcome::Opened,
        name,
        named_by,
        dns_name: None,
        came_in: false,
        ech: super::Ech::Absent,
        dns,
        resolver,
        network,
        via: Via::Direct,
        proxy: None,
        blocked: None,
    }
}

/// The datagrams that waited for a new UDP destination whose app goes through the tunnel `t`
/// (`udp::open_mapped`, `udp::open_lookups`): the flow is noted, recorded unless it is lookups, which the
/// log counts by app, and each datagram goes into the tunnel. An error goes back to the app where the
/// tunnel cannot carry it, or has no configuration yet. In the lab's B build, `real` is the address of a B stand-in's
/// name, which the flow goes to in its place (`engine/standins_b.rs`).
pub(super) async fn open_udp(
    shared: &Arc<Shared>,
    tun: &Arc<Tun>,
    (key, uid, t): ((SocketAddr, SocketAddr), Option<u32>, u32),
    waiting: Vec<Vec<u8>>,
    #[cfg(feature = "standins-b")] real: Option<IpAddr>,
) {
    let (app, destination) = key;
    let counters = &shared.counters;
    let lookups = shared.is_tunnel_dns(destination.ip());
    let Some(first) = waiting.first() else {
        return;
    };
    let prohibited = || {
        packet::parse(first)
            .ok()
            .and_then(|parsed| packet::unreachable(first, &parsed, Unreachable::Prohibited))
    };
    #[cfg(feature = "standins-b")]
    let admitted = shared
        .tunnels
        .admit_b(t, (UDP, app, destination), real, shared, false);
    #[cfg(not(feature = "standins-b"))]
    let admitted = shared.tunnels.admit(t, app, destination, shared, false);
    let Some((from, to)) = admitted else {
        Counters::add(&counters.tunnel_refused, 1);
        let mut flow = new_flow(shared, UDP, key, uid);
        flow.outcome = Outcome::Unreachable;
        shared.record_tunnelled(flow, t);
        if let Some(error) = prohibited() {
            send_to_app(tun, shared, &error).await;
        }
        return;
    };
    let flow = new_flow(shared, UDP, key, uid);
    let id = flow.id;
    let bytes = shared.record_tunnelled(flow, t);
    let now = Instant::now();
    let opened = shared.tunnels.open(
        (UDP, app, destination),
        Tflow {
            tunnel: t,
            uid,
            id,
            bytes,
            from,
            to,
            lookups,
            last: now,
            last_up: now,
            asking: false,
            held: Vec::new(),
            fin_up: false,
            fin_down: false,
            reset: false,
            closed: None,
        },
    );
    let Ok((start, replaced)) = opened else {
        Counters::add(&counters.udp_refused, waiting.len() as u64);
        if id != 0 {
            shared.finish(id);
        }
        // In the lab's B build, a B flow whose way back was taken meanwhile is told so, never left in silence (the
        // plan's audit, M2).
        #[cfg(feature = "standins-b")]
        if real.is_some()
            && let Some(error) = prohibited()
        {
            send_to_app(tun, shared, &error).await;
        }
        return;
    };
    if let Some(old) = replaced {
        shared.finish(old);
    }
    let mut answers = Vec::new();
    let mut effects = Vec::new();
    {
        let mut table = lock(&shared.tunnels.table);
        for mut packet in waiting {
            let Ok(parsed) = packet::parse(&packet) else {
                continue;
            };
            if let Some((forwarded, later)) = forward(
                &mut table,
                shared,
                (UDP, app, destination),
                (&mut packet, &parsed),
                false,
            ) {
                effects.push(later);
                if let Forwarded::Answer(answer) = forwarded {
                    answers.push(answer);
                }
            }
        }
    }
    for later in effects {
        later.run(shared);
    }
    if let Some(t) = start {
        start_task(shared, t);
    }
    for answer in answers {
        send_to_app(tun, shared, &answer).await;
    }
}

/// Starts the task of the tunnel `t`, which the caller marked as carried; with no engine's tunnel attached
/// yet, which the loop attaches before any packet, the mark is taken back.
pub(super) fn start_task(shared: &Arc<Shared>, t: u32) {
    let attached = lock(&shared.tunnels.table).tun.clone();
    let Some((tun, changes)) = attached else {
        if let Some(tunnel) = lock(&shared.tunnels.table).tunnels.get_mut(&t) {
            tunnel.carried = false;
        }
        return;
    };
    tokio::spawn(carry(Arc::clone(shared), tun, t, changes));
}

/// What a tunnel's task needs of it, read under the table's lock.
struct Ready {
    generation: u64,
    endpoint: Option<SocketAddr>,
    name: Option<(String, u16)>,
    wake: Arc<Notify>,
}

fn ready(shared: &Shared, t: u32) -> Option<Ready> {
    let table = lock(&shared.tunnels.table);
    let tunnel = table.tunnels.get(&t)?;
    let name = match &tunnel.config.peer.endpoint {
        Endpoint::Name(name, port) => Some((name.clone(), *port)),
        Endpoint::Address(_) => None,
    };
    Some(Ready {
        generation: tunnel.generation,
        endpoint: tunnel.endpoint,
        name,
        wake: Arc::clone(&tunnel.wake),
    })
}

/// The tunnel `t`, while it is still of `generation`.
fn current(table: &mut Table, t: u32, generation: u64) -> Option<&mut Tunnel> {
    table
        .tunnels
        .get_mut(&t)
        .filter(|tunnel| tunnel.generation == generation)
}

/// Whether the tunnel `t` of `generation` is still in the table.
fn still(shared: &Shared, t: u32, generation: u64) -> bool {
    current(&mut lock(&shared.tunnels.table), t, generation).is_some()
}

/// A tunnel's task: resolves its endpoint if it is a name, makes its protected socket, sends what waited
/// for it, then reads its server's datagrams, runs its timers while they must run, and on a network change
/// makes its socket anew and tells the server at once (ADR 0035, "Roaming"). A name that does not resolve,
/// or a socket that cannot be made, is tried again after a pause that doubles from [`FIRST_RETRY`] up to
/// [`RESOLVE_AGAIN`], at once on a network change but never more often than [`FIRST_RETRY`]; the task waits
/// meanwhile, still the tunnel's, so that its apps' packets start no other. It ends when the tunnel is set
/// anew or removed.
async fn carry(shared: Arc<Shared>, tun: Arc<Tun>, t: u32, changes: watch::Receiver<u64>) {
    let Some(mut ready) = ready(&shared, t) else {
        return;
    };
    carry_while(&shared, &tun, t, changes, &mut ready).await;
    if let Some(tunnel) = current(&mut lock(&shared.tunnels.table), t, ready.generation) {
        tunnel.carried = false;
        tunnel.socket = None;
        tunnel.pending.clear();
    }
}

/// Makes the tunnel's socket, waiting between attempts as [`carry`] says; `None` once the tunnel is gone or
/// the engine stops.
async fn connected(
    shared: &Arc<Shared>,
    t: u32,
    changes: &mut watch::Receiver<u64>,
    ready: &mut Ready,
) -> Option<Arc<UdpSocket>> {
    let mut pause = FIRST_RETRY;
    loop {
        let tried = Instant::now();
        if let Some(socket) = connect(shared, t, ready).await {
            return Some(socket);
        }
        let until = tokio::time::Instant::now() + pause;
        pause = (pause * 2).min(RESOLVE_AGAIN);
        loop {
            let wake = Arc::clone(&ready.wake);
            tokio::select! {
                () = tokio::time::sleep_until(until) => break,
                () = wake.notified() => {
                    if !still(shared, t, ready.generation) {
                        return None;
                    }
                }
                moved = changes.changed() => {
                    if moved.is_err() {
                        return None;
                    }
                    // Another network may resolve it, or carry the socket: once the floor has passed.
                    let floor = tokio::time::Instant::from_std(tried + FIRST_RETRY);
                    tokio::time::sleep_until(floor.min(until)).await;
                    break;
                }
            }
        }
        if !still(shared, t, ready.generation) {
            return None;
        }
    }
}

async fn carry_while(
    shared: &Arc<Shared>,
    tun: &Arc<Tun>,
    t: u32,
    mut changes: watch::Receiver<u64>,
    ready: &mut Ready,
) {
    changes.borrow_and_update();
    let Some(mut socket) = connected(shared, t, &mut changes, ready).await else {
        return;
    };
    let mut buffer = vec![0u8; LARGEST];
    loop {
        let (ticks, resolve) = {
            let mut table = lock(&shared.tunnels.table);
            let Some(tunnel) = current(&mut table, t, ready.generation) else {
                return;
            };
            let resolve = ready.name.is_some()
                && tunnel.unanswered >= RESOLVE_AFTER
                && tunnel
                    .resolved_at
                    .is_none_or(|at| at.elapsed() >= RESOLVE_AGAIN);
            (tunnel.ticks(), resolve)
        };
        if resolve {
            // Handshakes fail: the name may point elsewhere now. Kept where it does not resolve.
            let known = ready.endpoint.take();
            match connect(shared, t, ready).await {
                Some(again) => socket = again,
                None => ready.endpoint = known,
            }
        }
        let wake = Arc::clone(&ready.wake);
        tokio::select! {
            moved = changes.changed() => {
                if moved.is_err() {
                    return;
                }
                if let Some(again) = connect(shared, t, ready).await {
                    socket = again;
                    roamed(shared, t, ready.generation);
                }
            }
            () = wake.notified() => {}
            () = tokio::time::sleep(TICK), if ticks => {
                let now = shared.clock.since_boot();
                let mut table = lock(&shared.tunnels.table);
                if let Some(tunnel) = current(&mut table, t, ready.generation) {
                    tunnel.tick(&shared.counters, now);
                }
            }
            readable = socket.readable() => {
                if readable.is_err() {
                    return;
                }
                let packets = receive(shared, t, ready.generation, &socket, &mut buffer);
                for packet in packets {
                    send_to_app(tun, shared, &packet).await;
                }
            }
        }
    }
}

/// Reads what the socket holds, at most a batch: each datagram through the core, the packets it
/// decrypted, put together where they came as fragments, through the way back, for the app. The log is
/// told after each datagram, once the table's lock is let go.
fn receive(
    shared: &Shared,
    t: u32,
    generation: u64,
    socket: &UdpSocket,
    buffer: &mut [u8],
) -> Vec<Vec<u8>> {
    let mut packets = Vec::new();
    for _ in 0..super::BATCH {
        let n = match socket.try_recv(buffer) {
            Ok(n) => n,
            Err(error) if error.kind() == io::ErrorKind::WouldBlock => break,
            Err(error) => {
                if let Some(tunnel) = current(&mut lock(&shared.tunnels.table), t, generation) {
                    tunnel.error = Some(if error.kind() == io::ErrorKind::ConnectionRefused {
                        "refused"
                    } else {
                        "network"
                    });
                }
                break;
            }
        };
        let boot = shared.clock.since_boot();
        let later = {
            let mut table = lock(&shared.tunnels.table);
            let Some(tunnel) = current(&mut table, t, generation) else {
                break;
            };
            tunnel.catch_up(&shared.counters, boot);
            let from = tunnel
                .endpoint
                .unwrap_or_else(|| SocketAddr::from(([0, 0, 0, 0], 0)));
            match tunnel.core.receive(from, &buffer[..n]) {
                Received::Send {
                    datagrams,
                    established,
                } => {
                    if established {
                        tunnel.handshaking = false;
                        tunnel.unanswered = 0;
                        tunnel.received = Some(boot);
                        tunnel.error = None;
                    }
                    for datagram in datagrams {
                        tunnel.out(datagram, &shared.counters);
                    }
                    None
                }
                Received::Keepalive => {
                    tunnel.received = Some(boot);
                    tunnel.unanswered = 0;
                    None
                }
                Received::Packet(packet) => {
                    tunnel.received = Some(boot);
                    tunnel.unanswered = 0;
                    let whole = if matches!(packet::parse(&packet), Err(Skip::Fragment)) {
                        let taken = tunnel.fragments.take(&packet, Instant::now());
                        Counters::add(&shared.counters.fragments, taken.dropped);
                        taken.whole
                    } else {
                        Some(packet)
                    };
                    whole.map(|whole| {
                        let (packet, later) = back(&mut table, shared, t, whole);
                        packets.extend(packet);
                        later
                    })
                }
                Received::Refused(why) => {
                    tunnel.error = Some(why);
                    Counters::add(&shared.counters.tunnel_rejected, 1);
                    None
                }
            }
        };
        if let Some(later) = later {
            later.run(shared);
        }
    }
    packets
}

/// After a network change, the server learns the new address at once ([`Tunnel::roam`]).
fn roamed(shared: &Shared, t: u32, generation: u64) {
    let now = shared.clock.since_boot();
    let mut table = lock(&shared.tunnels.table);
    if let Some(tunnel) = current(&mut table, t, generation) {
        tunnel.roam(&shared.counters, now);
    }
}

/// Makes the tunnel's protected socket, connected to its endpoint, resolving a name first where it has
/// none, and puts it in place, sending what waited for it. `None` where it could not, the error noted. A
/// name that no longer resolves keeps the address it last resolved to, if it had one.
async fn connect(shared: &Arc<Shared>, t: u32, ready: &mut Ready) -> Option<Arc<UdpSocket>> {
    let endpoint = match (ready.endpoint, &ready.name) {
        (Some(endpoint), _) => endpoint,
        (None, Some((name, port))) => {
            let resolved = resolve(shared, name, *port).await;
            let mut table = lock(&shared.tunnels.table);
            let tunnel = current(&mut table, t, ready.generation)?;
            tunnel.resolved_at = Some(Instant::now());
            tunnel.resolutions += 1;
            if let Some((endpoint, encrypted)) = resolved {
                tunnel.plain_dns = !encrypted;
                tunnel.endpoint = Some(endpoint);
                endpoint
            } else {
                tunnel.error = Some("resolve");
                tunnel.endpoint?
            }
        }
        (None, None) => return None,
    };
    ready.endpoint = Some(endpoint);
    let made = async {
        let socket = UdpSocket::bind(packet::unspecified_like(&endpoint)).await?;
        protect(shared, socket.as_fd()).await?;
        socket.connect(endpoint).await?;
        io::Result::Ok(socket)
    };
    let Ok(socket) = made.await.map(Arc::new) else {
        if let Some(tunnel) = current(&mut lock(&shared.tunnels.table), t, ready.generation) {
            tunnel.error = Some("network");
        }
        return None;
    };
    let _ = socket.writable().await;
    let mut table = lock(&shared.tunnels.table);
    let tunnel = current(&mut table, t, ready.generation)?;
    tunnel.socket = Some(Arc::clone(&socket));
    for datagram in std::mem::take(&mut tunnel.pending) {
        if socket.try_send(&datagram).is_err() {
            Counters::add(&shared.counters.tunnel_lost, 1);
        }
    }
    Some(socket)
}

/// The address of `name`, and whether it was asked over encrypted DNS: by the network part's encrypted resolver once it
/// is set (W8 takes this over); before, from Android's own resolver on the network beneath (`Platform::resolve`),
/// which uses the user's Private DNS where it is on (the maintainer's answer 4, 2026-11-19); where the platform
/// has none, from the network's resolver over plain DNS through a protected socket. An IPv4 address first, else an IPv6 one; never a loopback, multicast or unspecified one.
async fn resolve(shared: &Arc<Shared>, name: &str, port: u16) -> Option<(SocketAddr, bool)> {
    // Once the network part's encrypted resolver is set, it resolves the name, not Android's resolver (W8, part 1,
    // point 10).
    if shared.resolver.on() {
        return super::resolver::endpoint(shared, name)
            .await
            .map(|(address, encrypted)| (SocketAddr::new(address, port), encrypted));
    }
    let usable = |address: &IpAddr| packet::unicast(*address) && !address.is_loopback();
    let platform = Arc::clone(&shared.platform);
    let asked = name.to_owned();
    // On a thread of its own, not tokio's blocking pool: the runtime's end waits for that pool, and Android's
    // resolver may take its time; a thread left asking ends when it answers, its answer then unread.
    let (answer, answered) = tokio::sync::oneshot::channel();
    std::thread::Builder::new()
        .name("network-resolve".into())
        .spawn(move || {
            let _ = answer.send(platform.resolve(&asked));
        })
        .ok()?;
    // Where Android's resolver does not answer in time, nothing is asked in plain text in its place: under
    // Private DNS that would send the name the user keeps encrypted; the tunnel asks again after its pause.
    let by_platform = tokio::time::timeout(PLATFORM_RESOLVE_WAIT, answered)
        .await
        .ok()?
        .ok()
        .flatten();
    if let Some(resolution) = by_platform {
        let address = resolution
            .addresses
            .iter()
            .filter(|a| usable(a))
            .find(|a| a.is_ipv4())
            .or_else(|| resolution.addresses.iter().find(|a| usable(a)))?;
        return Some((SocketAddr::new(*address, port), resolution.encrypted));
    }
    let resolver = (*lock(&shared.upstream_dns))?;
    for kind in [crate::answers::A, crate::answers::AAAA] {
        let Some(query) = query(name, kind) else {
            continue;
        };
        let asked = async {
            let socket =
                UdpSocket::bind(packet::unspecified_like(&SocketAddr::new(resolver, 53))).await?;
            protect(shared, socket.as_fd()).await?;
            socket.connect(SocketAddr::new(resolver, 53)).await?;
            socket.send(&query).await?;
            let mut answer = vec![0u8; 4_096];
            let n = socket.recv(&mut answer).await?;
            answer.truncate(n);
            io::Result::Ok(answer)
        };
        let Ok(Ok(answer)) = tokio::time::timeout(RESOLVE_WAIT, asked).await else {
            continue;
        };
        if answer.get(..2) != query.get(..2) {
            continue;
        }
        let Some(response) = crate::dns::response(&answer) else {
            continue;
        };
        let address = response
            .addresses
            .into_iter()
            .map(|(address, _)| address)
            .find(usable);
        if let Some(address) = address {
            return Some((SocketAddr::new(address, port), false));
        }
    }
    None
}

/// A recursive query for `name`'s records of `kind`, under a random ID.
fn query(name: &str, kind: u16) -> Option<Vec<u8>> {
    let mut id = [0u8; 2];
    getrandom_id(&mut id);
    let mut out = id.to_vec();
    out.extend_from_slice(&[0x01, 0x00, 0, 1, 0, 0, 0, 0, 0, 0]);
    for label in name.split('.') {
        out.push(
            u8::try_from(label.len())
                .ok()
                .filter(|&n| (1..=63).contains(&n))?,
        );
        out.extend_from_slice(label.as_bytes());
    }
    out.push(0);
    out.extend_from_slice(&kind.to_be_bytes());
    out.extend_from_slice(&1u16.to_be_bytes());
    Some(out)
}

/// A query ID an attacker on the network would have to guess, beside the socket's random port: from the
/// keys of the standard library's hasher, which it takes from the operating system's randomness.
fn getrandom_id(id: &mut [u8; 2]) {
    use std::hash::{BuildHasher, Hasher};
    let mut hasher = crate::keys().build_hasher();
    hasher.write_u64(0);
    let [a, b, ..] = hasher.finish().to_le_bytes();
    *id = [a, b];
}

#[cfg(test)]
impl Tunnels {
    /// The tests' way to the DNS server of the tunnel `t` answering a lookup of the engine's own that waits through it
    /// with `answer`, as the way back takes it: whether one waited and was handed it, and nothing went to the tun.
    pub(super) fn answer_ask_for_tests(&self, shared: &Shared, t: u32, answer: &[u8]) -> bool {
        let mut table = lock(&self.table);
        let Some(&key) = table.asks.keys().find(|key| key.0 == t) else {
            return false;
        };
        let Some(from) = table
            .tunnels
            .get(&t)
            .and_then(|tunnel| tunnel.config.addresses.like(key.2.ip()))
        else {
            return false;
        };
        let Some(packet) = packet::udp(key.2, SocketAddr::new(from, key.3), answer) else {
            return false;
        };
        let (written, _) = back(&mut table, shared, t, packet);
        written.is_none() && !table.asks.contains_key(&key)
    }
}

#[cfg(test)]
pub(super) mod tests {
    use super::super::tests::shared;
    use super::*;
    use std::sync::atomic::AtomicUsize;

    /// A core that counts what it is asked, and answers as told.
    struct Fake {
        timers: Arc<AtomicUsize>,
        session: bool,
        keepalive: bool,
        /// Whether its queue is full: every packet lost.
        full: bool,
    }

    impl Core for Fake {
        fn send(&mut self, _: &[u8]) -> Sent {
            if self.full {
                Sent::Dropped
            } else {
                Sent::Data(vec![4; 32])
            }
        }
        fn receive(&mut self, _: SocketAddr, _: &[u8]) -> Received {
            Received::Keepalive
        }
        fn timers(&mut self) -> Timers {
            self.timers.fetch_add(1, Ordering::Relaxed);
            Timers::Idle
        }
        fn keepalive(&mut self) -> Option<Vec<u8>> {
            None
        }
        fn handshake(&mut self) -> Option<Vec<u8>> {
            None
        }
        fn session_age(&self) -> Option<Duration> {
            self.session.then_some(Duration::from_secs(1))
        }
        fn keeps_alive(&self) -> bool {
            self.keepalive
        }
    }

    const KEY: &str = "yAnz5TF+lXXJte14tji3zlMNq+hd2rYUIgJBgB3fBmk=";
    const PEER: &str = "xTIBA5rboUvnH4htodjb6e697QjLERt1NAB4mZqp8Dg=";

    pub(in crate::engine) fn configured(id: u32, allowed: &str, local_network: bool) -> Configured {
        let text = format!(
            "[Interface]\nPrivateKey = {KEY}\nAddress = 10.77.0.2/24\nDNS = 10.77.0.1\n[Peer]\nPublicKey = {PEER}\n\
             AllowedIPs = {allowed}\nEndpoint = 192.0.2.1:51820\n"
        );
        let Ok(config) = Config::parse(text.as_bytes()) else {
            unreachable!("refused")
        };
        Configured {
            id,
            config: Arc::new(config),
            local_network,
        }
    }

    fn fake(session: bool, keepalive: bool) -> (Tunnel, Arc<AtomicUsize>) {
        let timers = Arc::new(AtomicUsize::new(0));
        let core = Fake {
            timers: Arc::clone(&timers),
            session,
            keepalive,
            full: false,
        };
        (
            Tunnel::with_core(&configured(1, "0.0.0.0/0", false), Box::new(core), 1),
            timers,
        )
    }

    /// The core stamps every event with the time of its timers' last run: a packet after a pause of a
    /// second or more runs them first, one within the second does not (the spike's rule).
    #[test]
    fn a_packet_after_a_pause_runs_the_timers_first() {
        let shared = shared();
        let (mut tunnel, timers) = fake(true, false);
        let start = Duration::from_secs(3_600);
        tunnel.last_timers = start;
        tunnel.send(
            &[0x45; 20],
            &shared.counters,
            start + Duration::from_millis(400),
        );
        assert_eq!(timers.load(Ordering::Relaxed), 0, "within the second");
        tunnel.send(&[0x45; 20], &shared.counters, start + TICK);
        assert_eq!(timers.load(Ordering::Relaxed), 1, "after the pause");
        tunnel.send(&[0x45; 20], &shared.counters, start + TICK);
        assert_eq!(timers.load(Ordering::Relaxed), 1, "and not again at once");
    }

    /// The pause is measured in time since the phone started, its sleep included, as the core's timers
    /// are: ten minutes of deep sleep with hardly a moment of awake time run the timers before the next
    /// packet, which the monotonic clock, standing still in suspend, would not (fix round, finding 7).
    #[test]
    fn a_pause_spent_asleep_runs_the_timers_first() {
        let shared = shared();
        let (mut tunnel, timers) = fake(true, false);
        let start = Duration::from_secs(3_600);
        tunnel.last_timers = start;
        // Awake for a few milliseconds, asleep for ten minutes: only the boot clock shows the pause.
        tunnel.send(
            &[0x45; 20],
            &shared.counters,
            start + Duration::from_secs(600),
        );
        assert_eq!(timers.load(Ordering::Relaxed), 1);
        assert_eq!(
            tunnel
                .state(1, 0, start + Duration::from_secs(600))
                .received,
            None
        );
        tunnel.received = Some(start);
        assert_eq!(
            tunnel
                .state(1, 0, start + Duration::from_secs(600))
                .received,
            Some(Duration::from_secs(600)),
            "the last packet's age counts the sleep"
        );
    }

    /// After a network change the server hears at once: a keepalive while the session is young, a new
    /// handshake once it is two minutes old.
    #[test]
    fn a_roam_sends_a_keepalive_or_a_handshake_by_the_sessions_age() {
        struct Aged(Duration, Arc<AtomicUsize>, Arc<AtomicUsize>);
        impl Core for Aged {
            fn send(&mut self, _: &[u8]) -> Sent {
                Sent::Queued
            }
            fn receive(&mut self, _: SocketAddr, _: &[u8]) -> Received {
                Received::Keepalive
            }
            fn timers(&mut self) -> Timers {
                Timers::Idle
            }
            fn keepalive(&mut self) -> Option<Vec<u8>> {
                self.1.fetch_add(1, Ordering::Relaxed);
                Some(vec![4; 32])
            }
            fn handshake(&mut self) -> Option<Vec<u8>> {
                self.2.fetch_add(1, Ordering::Relaxed);
                Some(vec![1; 148])
            }
            fn session_age(&self) -> Option<Duration> {
                Some(self.0)
            }
            fn keeps_alive(&self) -> bool {
                false
            }
        }
        let shared = shared();
        for (age, keepalives, handshakes) in [(30, 1, 0), (121, 0, 1)] {
            let (k, h) = (Arc::new(AtomicUsize::new(0)), Arc::new(AtomicUsize::new(0)));
            let core = Aged(Duration::from_secs(age), Arc::clone(&k), Arc::clone(&h));
            let mut tunnel =
                Tunnel::with_core(&configured(1, "0.0.0.0/0", false), Box::new(core), 1);
            tunnel.roam(&shared.counters, Duration::from_secs(3_600));
            assert_eq!(
                (k.load(Ordering::Relaxed), h.load(Ordering::Relaxed)),
                (keepalives, handshakes),
                "a session {age} s old"
            );
            assert_eq!(tunnel.pending.len(), 1, "what it sent waits for the socket");
        }
    }

    /// An idle tunnel, with no session, no handshake and no keepalive asked, costs no timer; each of the
    /// three makes it tick.
    #[test]
    fn only_a_session_a_handshake_or_keepalives_make_the_timers_tick() {
        let shared = shared();
        let (mut idle, _) = fake(false, false);
        assert!(!idle.ticks());
        assert!(fake(true, false).0.ticks());
        assert!(fake(false, true).0.ticks());
        idle.out(vec![1; 148], &shared.counters);
        assert!(idle.ticks(), "a handshake initiation went out");
        assert_eq!(idle.unanswered, 1);
        assert_eq!(shared.counters.snapshot()[59], 1, "counted as a handshake");
        idle.out(vec![1; 148], &shared.counters);
        assert!(
            idle.state(1, 0, Duration::ZERO).not_answering,
            "two unanswered"
        );
        // A data message is no handshake.
        let (mut data, _) = fake(false, false);
        data.out(vec![4; 32], &shared.counters);
        assert!(!data.ticks());
    }

    /// A packet the core's full queue drops is counted as lost, and still as handed to the tunnel.
    #[test]
    fn a_packet_the_cores_queue_drops_is_counted_lost() {
        let shared = shared();
        let core = Fake {
            timers: Arc::new(AtomicUsize::new(0)),
            session: false,
            keepalive: false,
            full: true,
        };
        let mut tunnel = Tunnel::with_core(&configured(1, "0.0.0.0/0", false), Box::new(core), 1);
        tunnel.send(&[0x45; 20], &shared.counters, Duration::ZERO);
        let counters = shared.counters.snapshot();
        assert_eq!((counters[52], counters[58]), (1, 1));
        assert_eq!(tunnel.pending.len(), 0);
    }

    /// Datagrams made before the socket wait for it, a few at most; past that they are lost and counted.
    #[test]
    fn datagrams_before_the_socket_wait_within_a_bound() {
        let shared = shared();
        let (mut tunnel, _) = fake(true, false);
        for _ in 0..PENDING + 2 {
            tunnel.out(vec![4; 32], &shared.counters);
        }
        assert_eq!(tunnel.pending.len(), PENDING);
        assert_eq!(shared.counters.snapshot()[58], 2, "lost");
    }

    fn setting(tunnels: Vec<Configured>, routes: &[(u32, u32)], log: bool) -> TunnelSetting {
        TunnelSetting {
            tunnels,
            routes: routes.iter().copied().collect(),
            log_destinations: log,
            default: None,
            known: None,
            held: false,
        }
    }

    /// Each app's route: its tunnel; an app Android cannot name takes the default, the first set, while
    /// any app goes through one; with none, W6's rule stands.
    #[test]
    fn routes_follow_the_setting_and_no_ones_flows_take_the_default() {
        use super::super::chain::Route;
        let shared = shared();
        let web = SocketAddr::from(([93, 184, 216, 34], 443));
        let is = |route: Route, t: Option<u32>| match (route, t) {
            (Route::Tunnel(a), Some(b)) => a == b,
            (Route::Direct, None) => true,
            _ => false,
        };
        assert!(is(shared.route(None, web), None), "nothing set");
        shared.tunnels.set(&setting(
            vec![
                configured(2, "0.0.0.0/0", false),
                configured(1, "0.0.0.0/0", false),
            ],
            &[],
            false,
        ));
        assert!(!shared.tunnels.any());
        assert!(
            is(shared.route(None, web), None),
            "tunnels, but no app through one"
        );
        shared.tunnels.set(&setting(
            vec![
                configured(2, "0.0.0.0/0", false),
                configured(1, "0.0.0.0/0", false),
            ],
            &[(10_300, 1), (10_301, 9)],
            false,
        ));
        assert!(shared.tunnels.any());
        assert!(is(shared.route(Some(10_300), web), Some(1)));
        assert!(
            is(shared.route(Some(10_301), web), Some(9)),
            "a route to a tunnel not set is kept: its app waits"
        );
        let app = SocketAddr::from((shared.addresses.tun4, 40_000));
        assert_eq!(
            shared.tunnels.admit(9, app, web, &shared, true),
            None,
            "and its flows are refused, never sent directly"
        );
        assert!(is(shared.route(Some(10_400), web), None));
        assert!(
            is(shared.route(None, web), Some(2)),
            "the first set is the default"
        );
        // A stand-in is the tool's alone.
        assert!(matches!(
            shared.route(Some(10_300), SocketAddr::from(([198, 18, 0, 1], 443))),
            Route::Refused
        ));
        // Destinations stay out of the log unless the switch says otherwise.
        assert!(shared.hides(Some(10_300), web));
        assert!(!shared.hides(Some(10_400), web));
        shared.tunnels.set(&setting(
            vec![configured(1, "0.0.0.0/0", false)],
            &[(10_300, 1)],
            true,
        ));
        assert!(!shared.hides(Some(10_300), web));
    }

    /// W7, part 2: at most [`MAX_TUNNELS`] configurations, the first in order; one past them is not set, so its
    /// apps wait as for a configuration not set, never going directly; a new order changes the default and keeps
    /// each tunnel's core.
    #[test]
    fn at_most_max_tunnels_are_set_the_first_in_order() {
        use super::super::chain::Route;
        let shared = shared();
        let web = SocketAddr::from(([93, 184, 216, 34], 443));
        let many: Vec<Configured> = (1..=u32::try_from(MAX_TUNNELS + 1).unwrap_or(9))
            .map(|id| configured(id, "0.0.0.0/0", false))
            .collect();
        let last = u32::try_from(MAX_TUNNELS + 1).unwrap_or(9);
        shared
            .tunnels
            .set(&setting(many.clone(), &[(10_300, last)], false));
        let set = shared.tunnels.setting();
        assert_eq!(set.tunnels.len(), MAX_TUNNELS);
        assert!(
            set.tunnels.iter().all(|t| t.id != last),
            "the one past the bound"
        );
        let app = SocketAddr::from((shared.addresses.tun4, 40_000));
        assert!(matches!(
            shared.route(Some(10_300), web),
            Route::Tunnel(t) if t == last
        ));
        assert_eq!(
            shared.tunnels.admit(last, app, web, &shared, true),
            None,
            "its app waits, never going directly"
        );
        let generation = |id: u32| {
            lock(&shared.tunnels.table)
                .tunnels
                .get(&id)
                .map(|t| t.generation)
        };
        let before = generation(2);
        let mut reordered = many;
        reordered.swap(0, 1);
        shared
            .tunnels
            .set(&setting(reordered, &[(10_300, last)], false));
        assert!(
            matches!(shared.route(None, web), Route::Tunnel(2)),
            "the new default"
        );
        assert_eq!(generation(2), before, "its core kept");
    }

    /// The user's default tunnel whose configuration is not set (its wrap cannot be opened now, or at all) holds
    /// flows of no app and every ping: they are refused, never sent through the next configuration, whose
    /// provider the user did not choose for them (fix round, security review m4). Once it is set, they take it.
    #[test]
    fn a_default_not_set_refuses_flows_of_no_app_and_pings_never_taking_another() {
        use super::super::chain::Route;
        let shared = shared();
        let web = SocketAddr::from(([93, 184, 216, 34], 443));
        let app = SocketAddr::from((shared.addresses.tun4, 40_000));
        let mut user = setting(
            vec![configured(2, "0.0.0.0/0", false)],
            &[(10_300, 2)],
            false,
        );
        user.default = Some(1);
        shared.tunnels.set(&user);
        assert!(
            matches!(shared.route(None, web), Route::Tunnel(1)),
            "flows of no app keep the user's default"
        );
        assert_eq!(shared.tunnels.default_tunnel(), Some(1), "and so does ping");
        assert_eq!(
            shared.tunnels.admit(1, app, web, &shared, true),
            None,
            "which refuses them while it is not set"
        );
        assert_eq!(
            shared.tunnels.setting().default,
            Some(1),
            "handed to the next engine"
        );
        user.tunnels.push(configured(1, "0.0.0.0/0", false));
        shared.tunnels.set(&user);
        assert!(matches!(shared.route(None, web), Route::Tunnel(1)));
        assert!(
            shared.tunnels.admit(1, app, web, &shared, true).is_some(),
            "set, it carries them"
        );
        user.default = None;
        shared.tunnels.set(&user);
        assert!(
            matches!(shared.route(None, web), Route::Tunnel(2)),
            "with no default named, the first set"
        );
    }

    /// An app the network part did not name when it last handed its routes over, one installed again with a new UID,
    /// goes where the network part answers, through a tunnel, the tool or directly, and nowhere before that, never on a
    /// default way; a refusal for want of an answer stands a while, then a new flow asks again; the network part's next
    /// hand-over that names the app ends its answer (the maintainer, 2026-11-20).
    #[test]
    fn an_app_not_yet_named_goes_where_the_kotlin_side_answers_and_nowhere_before() {
        use super::super::chain::Route;
        let shared = shared();
        let web = SocketAddr::from(([93, 184, 216, 34], 443));
        let mut named = setting(
            vec![configured(1, "0.0.0.0/0", false)],
            &[(10_300, 1)],
            false,
        );
        named.known = Some(Arc::new([10_300, 10_500].into_iter().collect()));
        shared.tunnels.set(&named);
        assert!(shared.tunnels.asks());
        assert!(
            matches!(shared.route(Some(10_500), web), Route::Direct),
            "an app named and not routed"
        );
        assert!(
            matches!(shared.route(Some(10_400), web), Route::Refused),
            "not named, not answered: nowhere"
        );
        let now = Instant::now();
        assert!(shared.tunnels.must_ask(10_400, now));
        assert!(
            !shared.tunnels.must_ask(10_300, now),
            "a named app is never asked"
        );
        shared
            .tunnels
            .answered(10_400, Some(AppRoute::Tunnel(1)), now);
        assert!(matches!(shared.route(Some(10_400), web), Route::Tunnel(1)));
        assert!(!shared.tunnels.must_ask(10_400, now), "kept by UID");
        shared.tunnels.answered(10_400, None, now);
        assert!(
            matches!(shared.route(Some(10_400), web), Route::Tunnel(1)),
            "a refusal never replaces an answer"
        );
        shared.tunnels.answered(10_401, Some(AppRoute::Direct), now);
        assert!(matches!(shared.route(Some(10_401), web), Route::Direct));
        shared.tunnels.answered(10_402, Some(AppRoute::Tool), now);
        assert!(
            matches!(shared.route(Some(10_402), web), Route::Refused),
            "the tool, with no chain set"
        );
        *lock(&shared.chain) = Some(Arc::new(super::super::chain::Chain {
            proxy: SocketAddr::from(([127, 0, 0, 1], 10_808)),
            credentials: None,
            tool: 10_900,
            apps: Some(HashSet::new()),
            udp: false,
            log_destinations: false,
        }));
        assert!(
            matches!(shared.route(Some(10_402), web), Route::Tool(_)),
            "the chain covers it once the network part says so"
        );
        shared.tunnels.answered(10_403, None, now);
        assert!(matches!(shared.route(Some(10_403), web), Route::Refused));
        assert!(
            !shared
                .tunnels
                .must_ask(10_403, now + Duration::from_secs(1)),
            "a refusal stands a while"
        );
        assert!(
            shared.tunnels.must_ask(10_403, now + ASK_AGAIN),
            "then a new flow asks again"
        );
        named.known = Some(Arc::new([10_300, 10_400, 10_500].into_iter().collect()));
        named.routes.insert(10_400, 1);
        shared.tunnels.set(&named);
        assert!(
            !shared
                .tunnels
                .answers()
                .iter()
                .any(|(uid, _)| *uid == 10_400),
            "named now: the setting decides"
        );
        assert!(matches!(shared.route(Some(10_400), web), Route::Tunnel(1)));
        named.known = None;
        shared.tunnels.set(&named);
        assert!(!shared.tunnels.asks());
        assert!(
            matches!(shared.route(Some(10_700), web), Route::Direct),
            "the network part names none: no app is asked"
        );
    }

    /// The network part is asked on a thread of its own at the flow's owner lookup; its answer decides the flow's
    /// route, and one that does not come within [`ASK_BOUND`] refuses the flow, never sending it directly; a late
    /// answer serves the next flow.
    #[test]
    fn the_kotlin_side_is_asked_off_the_loop_and_an_answer_too_late_refuses_the_flow() {
        use super::super::chain::Route;
        use std::sync::mpsc;
        struct Asked {
            answer: Mutex<mpsc::Receiver<Option<AppRoute>>>,
        }
        impl super::super::Platform for Asked {
            fn owner(&self, _: u8, _: SocketAddr, _: SocketAddr) -> Option<u32> {
                Some(10_400)
            }
            fn protect(&self, _: std::os::fd::RawFd) -> bool {
                true
            }
            fn log(&self, _: &[u8]) {}
            fn route_of_app(&self, uid: u32) -> Option<AppRoute> {
                assert_eq!(uid, 10_400);
                lock(&self.answer).recv().ok().flatten()
            }
        }
        // The runtime first: a failing assertion drops the sender before the runtime, which ends the blocked
        // question rather than wait for it.
        let runtime = tokio::runtime::Builder::new_current_thread()
            .enable_all()
            .build()
            .unwrap_or_else(|_| unreachable!());
        let (tell, answer) = mpsc::channel();
        let shared = Arc::new(super::super::tests::shared_with(Arc::new(Asked {
            answer: Mutex::new(answer),
        })));
        let mut named = setting(
            vec![configured(1, "0.0.0.0/0", false)],
            &[(10_300, 1)],
            false,
        );
        named.known = Some(Arc::new([10_300].into_iter().collect()));
        shared.tunnels.set(&named);
        let web = SocketAddr::from(([93, 184, 216, 34], 443));
        let app = SocketAddr::from((shared.addresses.tun4, 40_000));
        let started = Instant::now();
        let uid = runtime.block_on(super::super::upstream::owner(&shared, TCP, app, web));
        assert_eq!(uid, Some(10_400));
        assert!(
            started.elapsed() >= ASK_BOUND,
            "it waited for the answer, up to the bound"
        );
        assert!(
            matches!(shared.route(uid, web), Route::Refused),
            "no answer in time: refused, never direct"
        );
        // The answer comes late: the next flow goes by it.
        tell.send(Some(AppRoute::Tunnel(1)))
            .unwrap_or_else(|_| unreachable!());
        // The engine's runtime runs on: the task that waits for the answer notes it.
        runtime.block_on(async {
            let answered = Instant::now();
            while matches!(shared.route(uid, web), Route::Refused)
                && answered.elapsed() < Duration::from_secs(5)
            {
                tokio::time::sleep(Duration::from_millis(10)).await;
            }
        });
        assert!(matches!(shared.route(uid, web), Route::Tunnel(1)));
        drop(runtime);
    }

    /// "Local network directly", per configuration and off by default: a tunnelled app's private,
    /// link-local, unique-local and multicast destinations go directly, but not the configuration's own
    /// network, its DNS server, or the network part's addresses.
    #[test]
    fn local_network_directly_lets_only_the_local_network_go_directly() {
        use super::super::chain::Route;
        let shared = shared();
        let direct = |shared: &Shared, ip: IpAddr| {
            matches!(
                shared.route(Some(10_300), SocketAddr::new(ip, 80)),
                Route::Direct
            )
        };
        shared.tunnels.set(&setting(
            vec![configured(1, "0.0.0.0/0, ::/0", false)],
            &[(10_300, 1)],
            false,
        ));
        assert!(
            !direct(&shared, IpAddr::from([192, 168, 1, 10])),
            "off by default"
        );
        shared.tunnels.set(&setting(
            vec![configured(1, "0.0.0.0/0, ::/0", true)],
            &[(10_300, 1)],
            false,
        ));
        for local in [
            IpAddr::from([192, 168, 1, 10]),
            IpAddr::from([172, 16, 0, 9]),
            IpAddr::from([169, 254, 1, 1]),
            IpAddr::from([224, 0, 0, 251]),
            IpAddr::from([0xfe80, 0, 0, 0, 0, 0, 0, 1]),
            IpAddr::from([0xfd12, 0, 0, 0, 0, 0, 0, 1]),
        ] {
            assert!(direct(&shared, local), "{local}");
        }
        let at = shared.addresses;
        for tunnelled in [
            IpAddr::from([93, 184, 216, 34]),
            IpAddr::from([10, 77, 0, 1]),
            IpAddr::from([10, 77, 0, 200]),
            IpAddr::V4(at.dns4),
            IpAddr::V4(at.tun4),
            IpAddr::V6(at.dns6),
        ] {
            assert!(!direct(&shared, tunnelled), "{tunnelled}");
        }
        // A provider's DNS server at a private address outside the interface's own /32, as Proton's
        // 10.2.0.1 beside 10.2.0.2/32: through the tunnel still.
        let text = format!(
            "[Interface]\nPrivateKey = {KEY}\nAddress = 10.2.0.2/32\nDNS = 10.2.0.1\n[Peer]\nPublicKey = {PEER}\n\
             AllowedIPs = 0.0.0.0/0\nEndpoint = 192.0.2.1:51820\n"
        );
        let Ok(proton) = Config::parse(text.as_bytes()) else {
            unreachable!("refused")
        };
        let proton = Configured {
            id: 1,
            config: Arc::new(proton),
            local_network: true,
        };
        shared
            .tunnels
            .set(&setting(vec![proton], &[(10_300, 1)], false));
        assert!(
            !direct(&shared, IpAddr::from([10, 2, 0, 1])),
            "its DNS server"
        );
        assert!(
            direct(&shared, IpAddr::from([10, 2, 0, 9])),
            "beside it, the local network"
        );
    }

    /// A new flow is admitted inside `AllowedIPs`, of a version the configuration has an address of; a
    /// lookup to the network part's DNS address goes to the configuration's server.
    #[test]
    fn a_flow_is_admitted_only_where_the_tunnel_carries_it() {
        let shared = shared();
        shared.tunnels.set(&setting(
            vec![configured(1, "10.77.0.0/24, 93.184.216.0/24", false)],
            &[(10_300, 1)],
            false,
        ));
        let app = SocketAddr::from((shared.addresses.tun4, 40_000));
        let admitted = shared.tunnels.admit(
            1,
            app,
            SocketAddr::from(([93, 184, 216, 34], 443)),
            &shared,
            true,
        );
        assert_eq!(
            admitted,
            Some((
                SocketAddr::from(([10, 77, 0, 2], 40_000)),
                SocketAddr::from(([93, 184, 216, 34], 443))
            ))
        );
        assert_eq!(
            shared
                .tunnels
                .admit(1, app, SocketAddr::from(([1, 1, 1, 1], 443)), &shared, true),
            None,
            "outside"
        );
        let app6 = SocketAddr::from((shared.addresses.tun6, 40_000));
        let six = SocketAddr::from(([0x2001, 0xdb8, 0, 0, 0, 0, 0, 1], 443));
        assert_eq!(
            shared.tunnels.admit(1, app6, six, &shared, true),
            None,
            "no IPv6 address"
        );
        let dns = SocketAddr::from((shared.addresses.dns4, 53));
        assert_eq!(
            shared
                .tunnels
                .admit(1, app, dns, &shared, true)
                .map(|(_, to)| to),
            Some(SocketAddr::from(([10, 77, 0, 1], 53)))
        );
        // A lookup to the network part's IPv6 DNS address reaches the IPv4 server, rebuilt; a TCP one cannot.
        let dns6 = SocketAddr::from((shared.addresses.dns6, 53));
        assert!(
            shared
                .tunnels
                .admit(1, app6, dns6, &shared, false)
                .is_some()
        );
        assert!(shared.tunnels.admit(1, app6, dns6, &shared, true).is_none());
        assert_eq!(
            shared.tunnels.admit(2, app, dns, &shared, true),
            None,
            "no such tunnel"
        );
    }

    /// A tunnel set again with the same configuration keeps its session; one set anew loses it, and its
    /// flows end.
    #[test]
    fn a_tunnel_set_again_unchanged_keeps_its_core() {
        let shared = shared();
        let first = configured(1, "0.0.0.0/0", false);
        shared
            .tunnels
            .set(&setting(vec![first.clone()], &[(10_300, 1)], false));
        let generation = |shared: &Shared| {
            lock(&shared.tunnels.table)
                .tunnels
                .get(&1)
                .map(|t| t.generation)
        };
        let before = generation(&shared);
        shared
            .tunnels
            .set(&setting(vec![first], &[(10_300, 1)], false));
        assert_eq!(generation(&shared), before, "kept");
        shared.tunnels.set(&setting(
            vec![configured(1, "10.0.0.0/8", false)],
            &[(10_300, 1)],
            false,
        ));
        assert_ne!(generation(&shared), before, "set anew");
        shared.tunnels.set(&setting(vec![], &[(10_300, 1)], false));
        assert!(
            shared.tunnels.any(),
            "a route to a tunnel gone is kept: its app waits"
        );
        assert_eq!(shared.tunnels.route_of(Some(10_300)), Some(1));
        assert_eq!(
            shared.tunnels.route_of(None),
            Some(0),
            "with no configuration, a flow of no app goes to no tunnel, never directly"
        );
        let states = shared.tunnels.states(Duration::ZERO);
        assert_eq!(
            states
                .iter()
                .map(|s| (s.id, s.configured))
                .collect::<Vec<_>>(),
            [(1, false)],
            "the state says its apps wait for a configuration"
        );
    }

    /// The tunnels apps are routed to with no configuration set come after the ones set, each once, by number; and
    /// the network part's answers kept come by UID, whatever order they were given in (the cold paths' third pass:
    /// their sorts shared, ADR 0053).
    #[test]
    fn the_tunnels_waiting_and_the_answers_kept_come_by_number() {
        let shared = shared();
        shared.tunnels.set(&setting(
            vec![configured(4, "10.0.0.0/8", false)],
            &[
                (10_300, 3),
                (10_301, 1),
                (10_302, 4),
                (10_303, 2),
                (10_304, 3),
                (10_305, 1),
            ],
            false,
        ));
        let states: Vec<_> = shared
            .tunnels
            .states(Duration::ZERO)
            .iter()
            .map(|s| (s.id, s.configured))
            .collect();
        assert_eq!(states, [(4, true), (1, false), (2, false), (3, false)]);
        let now = Instant::now();
        for uid in [10_405, 10_401, 10_404, 10_402, 10_403] {
            let route = (uid % 2 == 0).then_some(AppRoute::Direct);
            shared.tunnels.answered(uid, route, now);
        }
        let answers = shared.tunnels.answers();
        assert_eq!(
            answers.iter().map(|(uid, _)| *uid).collect::<Vec<_>>(),
            [10_401, 10_402, 10_403, 10_404, 10_405]
        );
        assert_eq!(answers[1].1, Some(AppRoute::Direct), "each with its answer");
    }

    /// [`open_tcp`] for a flow to no stand-in of option B's, in either build.
    fn opened(
        shared: &Arc<Shared>,
        route: (Option<u32>, u32),
        syn: (Vec<u8>, Packet),
    ) -> Option<Vec<u8>> {
        #[cfg(feature = "standins-b")]
        let answer = open_tcp(shared, route, syn, None);
        #[cfg(not(feature = "standins-b"))]
        let answer = open_tcp(shared, route, syn);
        answer
    }

    /// A SYN of the app at port 40,000 to 93.184.216.34:443, with an MSS of 1,460.
    fn syn_packet(shared: &Shared) -> (Vec<u8>, Packet) {
        let IpAddr::V4(from) = IpAddr::V4(shared.addresses.tun4) else {
            unreachable!("IPv4")
        };
        let mut syn = Vec::new();
        let Ok(built) = etherparse::PacketBuilder::ipv4(from.octets(), [93, 184, 216, 34], 64)
            .tcp(40_000, 443, 1, 64_240)
            .syn()
            .options(&[etherparse::TcpOptionElement::MaximumSegmentSize(1460)])
        else {
            unreachable!("options")
        };
        let _ = built.write(&mut syn, &[]);
        let Ok(parsed) = packet::parse(&syn) else {
            unreachable!("unparsed")
        };
        (syn, parsed)
    }

    /// "Local network directly" does not take what the configuration's own `AllowedIPs` claim at least as
    /// narrowly as the local range: a company's 10.0.0.0/8 behind its server goes through the tunnel; a
    /// split default (0.0.0.0/1) claims nothing that narrow (fix round, finding 5; the engine reviewer's R3).
    #[test]
    fn local_network_directly_leaves_a_private_allowed_ips_to_the_tunnel() {
        use super::super::chain::Route;
        let shared = shared();
        let office = SocketAddr::from(([10, 1, 2, 3], 445));
        for (allowed, tunnelled) in [
            ("10.0.0.0/8", true),
            ("10.1.0.0/16, 10.77.0.0/24", true),
            ("0.0.0.0/1, 128.0.0.0/1", false),
            ("0.0.0.0/0", false),
        ] {
            shared.tunnels.set(&setting(
                vec![configured(1, allowed, true)],
                &[(10_300, 1)],
                false,
            ));
            let route = shared.route(Some(10_300), office);
            assert_eq!(matches!(route, Route::Tunnel(1)), tunnelled, "{allowed}");
            // Either way, the log keeps the office's address out, as it does the app's other places,
            // while "Log where these apps connect" is off.
            assert!(shared.hides(Some(10_300), office), "{allowed}");
        }
        assert!(
            !shared.hides(Some(10_400), office),
            "a direct app's places are kept"
        );
    }

    /// A new SYN on the ends of a closed tunnelled connection takes its place, and the old flow's record
    /// ends in the log rather than staying live for ever (fix round, finding 6; the engine reviewer's R4).
    #[test]
    fn a_flow_replaced_on_its_ends_ends_its_record() {
        let shared = Arc::new(shared());
        shared.tunnels.set(&setting(
            vec![configured(1, "0.0.0.0/0", false)],
            &[(10_300, 1)],
            false,
        ));
        let (syn, parsed) = syn_packet(&shared);
        let key = (TCP, parsed.source, parsed.destination);
        let _ = opened(&shared, (Some(10_300), 1), (syn.clone(), parsed));
        let old = {
            let mut table = lock(&shared.tunnels.table);
            let Some(flow) = table.flows.get_mut(&key) else {
                unreachable!("no flow")
            };
            flow.reset = true;
            flow.closed = Some(Instant::now());
            flow.id
        };
        assert!(lock(&shared.live).contains_key(&old));
        let _ = opened(&shared, (Some(10_300), 1), (syn, parsed));
        let new = lock(&shared.tunnels.table).flows.get(&key).map(|f| f.id);
        assert!(new.is_some_and(|new| new != old));
        assert!(
            !lock(&shared.live).contains_key(&old),
            "the old record still live"
        );
    }

    /// The tunnels' table is a leaf lock: forwarding a packet tells the log nothing while it holds it, so
    /// that the network part's thread, which holds the log's live flows while it asks each flow's route
    /// (`hide_chained`, whose `hides` takes the table), and the engine's thread, counting a tunnelled packet's bytes as
    /// a quarter hour turns (which cuts every live segment), never wait for each other (fix round, finding 3;
    /// the engine reviewer's R6, here on the real `forward`).
    #[test]
    fn forwarding_tells_the_log_nothing_under_the_tables_lock() {
        use std::sync::mpsc;
        let shared = Arc::new(shared());
        shared.tunnels.set(&setting(
            vec![configured(1, "0.0.0.0/0", false)],
            &[(10_300, 1)],
            false,
        ));
        let (syn, parsed) = syn_packet(&shared);
        let _ = opened(&shared, (Some(10_300), 1), (syn.clone(), parsed));
        // The next count crosses a quarter hour.
        shared.quarter.store(0, Ordering::Release);
        let (done, finished) = mpsc::channel();
        let (held, holding) = mpsc::channel();
        let asker = {
            let (shared, done) = (Arc::clone(&shared), done.clone());
            std::thread::spawn(move || {
                // As `hide_chained`: the live flows held, then each flow's route asked.
                let live = lock(&shared.live);
                let _ = held.send(());
                std::thread::sleep(Duration::from_millis(200));
                let _ = shared.route(Some(10_300), SocketAddr::from(([93, 184, 216, 34], 443)));
                drop(live);
                let _ = done.send("asker");
            })
        };
        let engine = {
            let shared = Arc::clone(&shared);
            std::thread::spawn(move || {
                let _ = holding.recv();
                let mut packet = syn;
                let key = (TCP, parsed.source, parsed.destination);
                let forwarded = {
                    let mut table = lock(&shared.tunnels.table);
                    forward(&mut table, &shared, key, (&mut packet, &parsed), false)
                };
                if let Some((_, later)) = forwarded {
                    later.run(&shared);
                }
                let _ = done.send("engine");
            })
        };
        let first = finished.recv_timeout(Duration::from_secs(3));
        let second = finished.recv_timeout(Duration::from_secs(3));
        let _ = (asker, engine);
        assert!(
            first.is_ok() && second.is_ok(),
            "deadlock: {first:?} {second:?}"
        );
    }

    /// Two app sockets of one port, IPv4 and IPv6, whose lookups would go to one DNS server through the
    /// version they share, would share the way back's key: the second flow is refused, so that it never takes
    /// the first's answers.
    #[test]
    fn a_second_flow_on_the_same_way_back_is_refused() {
        let shared = shared();
        shared.tunnels.set(&setting(
            vec![configured(1, "0.0.0.0/0", false)],
            &[(10_300, 1)],
            false,
        ));
        let at = shared.addresses;
        let flow = |app: SocketAddr| Tflow {
            tunnel: 1,
            uid: Some(10_300),
            id: 0,
            bytes: None,
            from: SocketAddr::from(([10, 77, 0, 2], app.port())),
            to: SocketAddr::from(([10, 77, 0, 1], 53)),
            lookups: true,
            last: Instant::now(),
            last_up: Instant::now(),
            asking: false,
            held: Vec::new(),
            fin_up: false,
            fin_down: false,
            reset: false,
            closed: None,
        };
        let (four, six) = (
            SocketAddr::from((at.tun4, 5_000)),
            SocketAddr::from((at.tun6, 5_000)),
        );
        let opened = shared
            .tunnels
            .open((UDP, four, SocketAddr::from((at.dns4, 53))), flow(four));
        assert!(opened.is_ok());
        let second = shared
            .tunnels
            .open((UDP, six, SocketAddr::from((at.dns6, 53))), flow(six));
        assert!(second.is_err());
    }

    /// A core that keeps every packet it is given to send.
    struct Kept(Arc<Mutex<Vec<Vec<u8>>>>);

    impl Core for Kept {
        fn send(&mut self, packet: &[u8]) -> Sent {
            lock(&self.0).push(packet.to_vec());
            Sent::Data(vec![4; 32])
        }
        fn receive(&mut self, _: SocketAddr, _: &[u8]) -> Received {
            Received::Keepalive
        }
        fn timers(&mut self) -> Timers {
            Timers::Idle
        }
        fn keepalive(&mut self) -> Option<Vec<u8>> {
            None
        }
        fn handshake(&mut self) -> Option<Vec<u8>> {
            None
        }
        fn session_age(&self) -> Option<Duration> {
            None
        }
        fn keeps_alive(&self) -> bool {
            false
        }
    }

    /// The lab's packet trace holds each packet of a tunnelled flow once, both ways, with its own payload and IP bytes:
    /// TCP's SYN, data, the same data sent again, a bare acknowledgement, FIN and RST, and UDP's datagrams, some without a
    /// payload among them, one with an IP option too, which its size makes no ICMP error.
    #[cfg(feature = "lab-trace")]
    #[test]
    #[allow(clippy::too_many_lines)]
    fn each_tunnelled_packet_is_one_record_of_the_labs_trace() {
        use super::super::packettrace::{DOWN, tests};
        const OPTION: u8 = 0xff;
        let shared = Arc::new(shared());
        shared.tunnels.set(&setting(
            vec![configured(1, "0.0.0.0/0", false)],
            &[(10_300, 1)],
            false,
        ));
        let sent = Arc::new(Mutex::new(Vec::new()));
        lock(&shared.tunnels.table).tunnels.insert(
            1,
            Tunnel::with_core(
                &configured(1, "0.0.0.0/0", false),
                Box::new(Kept(Arc::clone(&sent))),
                9,
            ),
        );
        tests::begin(&shared, &[10_300]);
        let (syn, parsed) = syn_packet(&shared);
        let (app, server) = (parsed.source, parsed.destination);
        let inside = SocketAddr::from(([10, 77, 0, 2], app.port()));
        let mut expected = vec![(0, TCP, 0, syn.len())];
        let _ = open_tcp(&shared, (Some(10_300), 1), (syn, parsed));
        let flow = new_flow(&shared, UDP, (app, server), Some(10_300));
        let id = flow.id;
        let udp = Tflow {
            tunnel: 1,
            uid: Some(10_300),
            id,
            bytes: shared.record_tunnelled(flow, 1),
            from: inside,
            to: server,
            lookups: false,
            last: Instant::now(),
            last_up: Instant::now(),
            asking: false,
            held: Vec::new(),
            fin_up: false,
            fin_down: false,
            reset: false,
            closed: None,
        };
        assert!(shared.tunnels.open((UDP, app, server), udp).is_ok());

        let segment = |from: SocketAddr, to: SocketAddr, flags: u8, payload: &[u8]| {
            let (SocketAddr::V4(from), SocketAddr::V4(to)) = (from, to) else {
                unreachable!("IPv4")
            };
            let mut built =
                etherparse::PacketBuilder::ipv4(from.ip().octets(), to.ip().octets(), 64)
                    .tcp(from.port(), to.port(), 2, 64_240)
                    .ack(3);
            if flags & SYN != 0 {
                built = built.syn();
            }
            if flags & FIN != 0 {
                built = built.fin();
            }
            if flags & RST != 0 {
                built = built.rst();
            }
            let mut bytes = Vec::new();
            let _ = built.write(&mut bytes, payload);
            bytes
        };
        // An empty datagram whose IP header holds four bytes of options.
        let with_option = |from: SocketAddr, to: SocketAddr| {
            let (SocketAddr::V4(from), SocketAddr::V4(to)) = (from, to) else {
                unreachable!("IPv4")
            };
            let mut header = etherparse::Ipv4Header {
                source: from.ip().octets(),
                destination: to.ip().octets(),
                protocol: etherparse::IpNumber::UDP,
                time_to_live: 64,
                total_len: 32,
                options: [1, 1, 1, 0].into(),
                ..Default::default()
            };
            header.header_checksum = header.calc_header_checksum();
            let mut bytes = Vec::new();
            let _ = header.write(&mut bytes);
            let udp =
                etherparse::UdpHeader::with_ipv4_checksum(from.port(), to.port(), &header, &[]);
            let _ = udp.map(|udp| udp.write(&mut bytes));
            bytes
        };
        let datagram =
            |from, to, payload: &[u8]| packet::udp(from, to, payload).unwrap_or_default();
        for (down, protocol, flags, length) in [
            (true, TCP, SYN, 0),
            (false, TCP, 0, 517),
            (false, TCP, 0, 517),
            (true, TCP, 0, 0),
            (true, TCP, 0, 1_300),
            (false, UDP, 0, 160),
            (true, UDP, 0, 161),
            (false, UDP, 0, 0),
            (true, UDP, 0, 0),
            (true, UDP, OPTION, 0),
            (false, TCP, FIN, 0),
            (true, TCP, RST, 0),
        ] {
            let payload = vec![0x5a; length];
            let (from, to) = if down {
                (server, inside)
            } else {
                (app, server)
            };
            let mut packet = if protocol == TCP {
                segment(from, to, flags, &payload)
            } else if flags == OPTION {
                with_option(from, to)
            } else {
                datagram(from, to, &payload)
            };
            expected.push((if down { DOWN } else { 0 }, protocol, length, packet.len()));
            let later = {
                let mut table = lock(&shared.tunnels.table);
                if down {
                    let (given, later) = back(&mut table, &shared, 1, packet);
                    assert!(given.is_some(), "not the app's");
                    later
                } else {
                    let Ok(parsed) = packet::parse(&packet) else {
                        unreachable!("unparsed")
                    };
                    let key = (protocol, app, server);
                    let packet = (&mut packet[..], &parsed);
                    let Some((Forwarded::Sent(_), later)) =
                        forward(&mut table, &shared, key, packet, false)
                    else {
                        unreachable!("not into the tunnel")
                    };
                    later
                }
            };
            later.run(&shared);
        }
        let rows = tests::end();
        assert_eq!(
            rows.iter()
                .map(|r| {
                    let (bits, protocol, payload, wire) = r.what();
                    (bits, protocol, usize::from(payload), usize::from(wire))
                })
                .collect::<Vec<_>>(),
            expected
        );
        assert!(rows.iter().all(|r| r.uid == 10_300));
        assert!(rows.iter().all(|r| (r.flow == id) == (r.protocol == UDP)));
        assert_eq!(lock(&sent).len(), 6, "what the app sent went in");
    }

    /// ADR 0058, decision 3: a lookup of Android's resolver, which the engine answers itself, enters the default tunnel
    /// rewritten to the configuration's DNS server, from the configuration's address, the question as asked; the
    /// server's answer comes back to the engine alone, kept in the tunnel's answers, and nothing reaches the tun.
    #[test]
    fn the_resolvers_lookup_enters_the_tunnel_to_the_configurations_dns() {
        let shared = shared();
        shared.tunnels.set(&setting(
            vec![configured(1, "0.0.0.0/0", false)],
            &[(10_300, 1)],
            false,
        ));
        let sent = Arc::new(Mutex::new(Vec::new()));
        {
            let mut table = lock(&shared.tunnels.table);
            let core = Box::new(Kept(Arc::clone(&sent)));
            table.tunnels.insert(
                1,
                Tunnel::with_core(&configured(1, "0.0.0.0/0", false), core, 9),
            );
        }
        let Some(question) = query("printer.example", crate::answers::A) else {
            unreachable!("a query")
        };
        let Some((mut answer, key, _)) = shared.tunnels.ask_dns(&shared, 1, &question) else {
            unreachable!("asked")
        };
        let packets = lock(&sent).clone();
        assert_eq!(packets.len(), 1);
        let Ok(parsed) = packet::parse(&packets[0]) else {
            unreachable!("a packet")
        };
        assert_eq!(
            parsed.destination,
            SocketAddr::from(([10, 77, 0, 1], 53)),
            "the configuration's DNS server"
        );
        assert_eq!(
            parsed.source,
            SocketAddr::from(([10, 77, 0, 2], key.3)),
            "the configuration's address"
        );
        assert_eq!(
            packet::udp_payload(&packets[0], &parsed),
            Some(&question[..])
        );
        // The server's answer: the question as asked, one address, a minute to live.
        let end = 12 + question[12..].iter().position(|&b| b == 0).unwrap_or(0) + 5;
        let mut reply = question[..2].to_vec();
        reply.extend_from_slice(&[0x81, 0x80, 0, 1, 0, 1, 0, 0, 0, 0]);
        reply.extend_from_slice(&question[12..end]);
        reply.extend_from_slice(&[0xc0, 12, 0, 1, 0, 1, 0, 0, 0, 60, 0, 4, 10, 77, 0, 9]);
        assert!(shared.tunnels.answer_ask_for_tests(&shared, 1, &reply));
        assert_eq!(
            answer.try_recv().ok(),
            Some(reply.clone()),
            "handed to the engine"
        );
        assert!(
            shared
                .tunnels
                .cached_answer(1, &question, shared.clock.since_boot())
                .is_some(),
            "kept in the tunnel's answers"
        );
        assert!(
            !shared.tunnels.answer_ask_for_tests(&shared, 1, &reply),
            "once"
        );
        // A lookup given up leaves no place behind.
        let Some((_, key, _)) = shared.tunnels.ask_dns(&shared, 1, &question) else {
            unreachable!("asked")
        };
        shared.tunnels.forget_ask(key);
        assert!(lock(&shared.tunnels.table).asks.is_empty());
    }

    /// ADR 0058 and the review of 2026-12-09: the UDP flows of no app's and of Android's resolver's lookups through the
    /// default tunnel end when the default moves or no app goes through a tunnel any more; an app's own flows keep their
    /// way while their app's route stays.
    #[test]
    fn the_default_moving_ends_the_flows_of_no_app_and_of_the_resolver() {
        let shared = shared();
        let two = vec![
            configured(1, "0.0.0.0/0", false),
            configured(2, "0.0.0.0/0", false),
        ];
        shared
            .tunnels
            .set(&setting(two.clone(), &[(10_300, 1)], false));
        let at = shared.addresses;
        let open = |port: u16, uid: Option<u32>| {
            let app = SocketAddr::from((at.tun4, port));
            let flow = Tflow {
                tunnel: 1,
                uid,
                id: 0,
                bytes: None,
                from: SocketAddr::from(([10, 77, 0, 2], port)),
                to: SocketAddr::from(([10, 77, 0, 1], 53)),
                lookups: true,
                last: Instant::now(),
                last_up: Instant::now(),
                asking: false,
                held: Vec::new(),
                fin_up: false,
                fin_down: false,
                reset: false,
                closed: None,
            };
            assert!(
                shared
                    .tunnels
                    .open((UDP, app, SocketAddr::from((at.dns4, 53))), flow)
                    .is_ok()
            );
        };
        let open_now = |shared: &Shared| lock(&shared.tunnels.table).flows.len();
        open(5_001, None);
        open(5_002, Some(super::super::unnamed::AID_DNS));
        open(5_003, Some(10_300));
        assert_eq!(open_now(&shared), 3);
        // The same default set again: nothing ends.
        shared
            .tunnels
            .set(&setting(two.clone(), &[(10_300, 1)], false));
        assert_eq!(open_now(&shared), 3);
        // The user's default moves to the second: the flows of no app and of the resolver end, the app's stays.
        shared.tunnels.set(&TunnelSetting {
            default: Some(2),
            ..setting(two.clone(), &[(10_300, 1)], false)
        });
        assert_eq!(open_now(&shared), 1, "only the app's own");
        open(5_004, Some(super::super::unnamed::AID_DNS));
        // No app goes through a tunnel any more: they end too.
        shared.tunnels.set(&setting(two, &[], false));
        assert!(
            !lock(&shared.tunnels.table).flows.values().any(|flow| flow
                .uid
                .is_none_or(|uid| uid == super::super::unnamed::AID_DNS)),
            "none of no app's or the resolver's left"
        );
    }

    #[test]
    fn the_query_for_an_endpoint_is_a_recursive_one_for_its_name() {
        let Some(asked) = query("nl-free-1.example.net", crate::answers::A) else {
            unreachable!("no query")
        };
        assert_eq!(&asked[2..12], &[0x01, 0x00, 0, 1, 0, 0, 0, 0, 0, 0]);
        let Some(question) = crate::answers::question(&asked) else {
            unreachable!("unread")
        };
        assert_eq!(question.name, "nl-free-1.example.net");
        assert_eq!(question.kind, crate::answers::A);
        assert!(query("bad..name", crate::answers::A).is_none());
    }

    #[test]
    fn the_local_network_is_what_its_ranges_say() {
        assert!(is_local(IpAddr::from([10, 0, 0, 1])));
        assert!(is_local(IpAddr::from([192, 168, 0, 1])));
        assert!(
            !is_local(IpAddr::from([100, 64, 0, 1])),
            "carrier-grade NAT is not the local network"
        );
        assert!(!is_local(IpAddr::from([8, 8, 8, 8])));
        assert!(!is_local(IpAddr::from([0x2001, 0xdb8, 0, 0, 0, 0, 0, 1])));
    }

    /// The lab's B build: the tunnel 1 of `allowed`, "local network directly" as `local`, for the app 10,300, with a core
    /// that keeps every packet it is given to send; what it keeps.
    #[cfg(feature = "standins-b")]
    pub(in crate::engine) fn kept_tunnel(
        shared: &Shared,
        allowed: &str,
        local: bool,
    ) -> Arc<Mutex<Vec<Vec<u8>>>> {
        shared.tunnels.set(&setting(
            vec![configured(1, allowed, local)],
            &[(10_300, 1)],
            false,
        ));
        let sent = Arc::new(Mutex::new(Vec::new()));
        let core = Box::new(Kept(Arc::clone(&sent)));
        lock(&shared.tunnels.table).tunnels.insert(
            1,
            Tunnel::with_core(&configured(1, allowed, local), core, 9),
        );
        sent
    }

    /// The lab's B build: `answer` kept in the tunnel `t`'s answers, as its server's answer to a lookup is kept.
    #[cfg(feature = "standins-b")]
    pub(in crate::engine) fn keep_in_tunnel(shared: &Shared, t: u32, answer: &[u8]) {
        let now = shared.clock.since_boot();
        if let Some(tunnel) = lock(&shared.tunnels.table).tunnels.get_mut(&t) {
            tunnel.answers.insert(answer, now);
        }
    }

    /// The lab's B build: a B stand-in for `name`, at `port`.
    #[cfg(feature = "standins-b")]
    fn stand_in_for(shared: &Shared, name: &str, port: u16) -> SocketAddr {
        let address = lock(&shared.stand_ins)
            .address_b(name, true)
            .unwrap_or(std::net::Ipv4Addr::UNSPECIFIED);
        SocketAddr::new(IpAddr::V4(address), port)
    }

    /// A SYN of the app at `port` to `to`, with an MSS of 1,460.
    #[cfg(feature = "standins-b")]
    fn syn_to(shared: &Shared, port: u16, to: SocketAddr) -> (Vec<u8>, Packet) {
        let IpAddr::V4(to_v4) = to.ip() else {
            unreachable!("IPv4")
        };
        let mut syn = Vec::new();
        let Ok(built) =
            etherparse::PacketBuilder::ipv4(shared.addresses.tun4.octets(), to_v4.octets(), 64)
                .tcp(port, to.port(), 1, 64_240)
                .syn()
                .options(&[etherparse::TcpOptionElement::MaximumSegmentSize(1460)])
        else {
            unreachable!("options")
        };
        let _ = built.write(&mut syn, &[]);
        let Ok(parsed) = packet::parse(&syn) else {
            unreachable!("unparsed")
        };
        (syn, parsed)
    }

    /// A segment or datagram of `protocol` from `from` to `to`, its flags those of a SYN-ACK for TCP.
    #[cfg(feature = "standins-b")]
    fn reply(protocol: u8, from: SocketAddr, to: SocketAddr) -> Vec<u8> {
        let (IpAddr::V4(f), IpAddr::V4(t)) = (from.ip(), to.ip()) else {
            unreachable!("IPv4")
        };
        let step = etherparse::PacketBuilder::ipv4(f.octets(), t.octets(), 64);
        let mut out = Vec::new();
        let _ = if protocol == TCP {
            step.tcp(from.port(), to.port(), 9, 64_240)
                .syn()
                .ack(2)
                .write(&mut out, &[])
        } else {
            step.udp(from.port(), to.port()).write(&mut out, b"answer")
        };
        out
    }

    /// Whether `packet`'s IPv4 header checksum and its TCP or UDP checksum hold, by etherparse's recomputation.
    #[cfg(feature = "standins-b")]
    fn sums_hold(packet: &[u8]) -> bool {
        let Ok(sliced) = etherparse::SlicedPacket::from_ip(packet) else {
            return false;
        };
        let Some(etherparse::NetSlice::Ipv4(v4)) = &sliced.net else {
            return false;
        };
        let header = v4.header().to_header();
        let (s, d) = (header.source, header.destination);
        let transport = match &sliced.transport {
            Some(etherparse::TransportSlice::Tcp(tcp)) => {
                tcp.to_header()
                    .calc_checksum_ipv4_raw(s, d, tcp.payload())
                    .ok()
                    == Some(tcp.checksum())
            }
            Some(etherparse::TransportSlice::Udp(udp)) => {
                udp.to_header()
                    .calc_checksum_ipv4_raw(s, d, udp.payload())
                    .ok()
                    == Some(udp.checksum())
            }
            _ => false,
        };
        header.calc_header_checksum() == header.header_checksum && transport
    }

    /// The MSS a SYN announces, if one.
    #[cfg(feature = "standins-b")]
    fn mss(packet: &[u8]) -> Option<u16> {
        let sliced = etherparse::SlicedPacket::from_ip(packet).ok()?;
        let Some(etherparse::TransportSlice::Tcp(tcp)) = sliced.transport else {
            return None;
        };
        tcp.options_iterator().find_map(|option| match option {
            Ok(etherparse::TcpOptionElement::MaximumSegmentSize(mss)) => Some(mss),
            _ => None,
        })
    }

    /// Option B's prototype, its plan's audit M2: two stand-ins whose names share one real address, reached from one
    /// app port, are both carried into the tunnel to that address, the second from a port of the engine's choosing, MSS
    /// clamped, every checksum holding; what comes back reaches the app from each stand-in, at its own port; and an
    /// error that quotes the second flow's packet quotes the app's own port again.
    #[cfg(feature = "standins-b")]
    #[test]
    fn two_stand_ins_of_one_address_are_both_carried_by_tcp() {
        let shared = Arc::new(shared());
        let sent = kept_tunnel(&shared, "0.0.0.0/0", false);
        let real = IpAddr::from([93, 184, 216, 34]);
        let (a, b) = (
            stand_in_for(&shared, "a.example", 443),
            stand_in_for(&shared, "b.example", 443),
        );
        for to in [a, b] {
            let (syn, parsed) = syn_to(&shared, 40_000, to);
            assert_eq!(
                open_tcp(&shared, (Some(10_300), 1), (syn, parsed), Some(real)),
                None,
                "into the tunnel, nothing back"
            );
        }
        let packets = lock(&sent).clone();
        let mtu = lock(&shared.tunnels.table)
            .tunnels
            .get(&1)
            .map_or(0, |tunnel| tunnel.config.mtu());
        let ends: Vec<(SocketAddr, SocketAddr)> = packets
            .iter()
            .filter_map(|p| packet::parse(p).ok())
            .map(|parsed| (parsed.source, parsed.destination))
            .collect();
        let config = IpAddr::from([10, 77, 0, 2]);
        let theirs = SocketAddr::new(real, 443);
        assert_eq!(ends.len(), 2);
        assert_eq!(ends[0], (SocketAddr::new(config, 40_000), theirs));
        let chosen = ends[1].0.port();
        assert_eq!((ends[1].0.ip(), ends[1].1), (config, theirs));
        assert!(chosen != 40_000 && chosen >= 1_024, "{chosen}");
        for packet in &packets {
            assert!(sums_hold(packet));
            assert_eq!(mss(packet), Some(swap::largest_mss(mtu, true)));
        }
        let app = SocketAddr::from((shared.addresses.tun4, 40_000));
        for (port, shown) in [(40_000, a), (chosen, b)] {
            let (answer, _) = {
                let mut table = lock(&shared.tunnels.table);
                back(
                    &mut table,
                    &shared,
                    1,
                    reply(TCP, theirs, SocketAddr::new(config, port)),
                )
            };
            let Some(answer) = answer else {
                unreachable!("no way back")
            };
            let Ok(parsed) = packet::parse(&answer) else {
                unreachable!("unparsed")
            };
            assert_eq!((parsed.source, parsed.destination), (shown, app));
            assert!(sums_hold(&answer));
        }
        // A router's error about the second flow's SYN quotes the app's own port and the stand-in.
        let Ok(parsed) = packet::parse(&packets[1]) else {
            unreachable!("unparsed")
        };
        let Some(error) = packet::unreachable(&packets[1], &parsed, Unreachable::Host) else {
            unreachable!("an error")
        };
        let (answer, _) = {
            let mut table = lock(&shared.tunnels.table);
            back(&mut table, &shared, 1, error)
        };
        let Some(answer) = answer else {
            unreachable!("no way back")
        };
        let Back::Error(told) = swap::read(&answer) else {
            unreachable!("not an error")
        };
        assert_eq!((told.destination, told.from, told.to), (app.ip(), app, b));
        assert_eq!(
            packet::fold(packet::sum_words(&answer[told.icmp..told.length])),
            0xffff
        );
    }

    /// The same for UDP (the plan's audit, M2): one app socket sending to two stand-ins of one address has both flows
    /// carried, and the answers reach it from each stand-in.
    #[cfg(feature = "standins-b")]
    #[tokio::test(flavor = "current_thread")]
    async fn two_stand_ins_of_one_address_are_both_carried_by_udp() -> io::Result<()> {
        let shared = Arc::new(shared());
        let sent = kept_tunnel(&shared, "0.0.0.0/0", false);
        let (engine_end, _app_end) = std::os::unix::net::UnixDatagram::pair()?;
        engine_end.set_nonblocking(true)?;
        let tun = Arc::new(Tun::new(std::os::fd::OwnedFd::from(engine_end))?);
        let real = IpAddr::from([93, 184, 216, 34]);
        let (a, b) = (
            stand_in_for(&shared, "a.example", 3_478),
            stand_in_for(&shared, "b.example", 3_478),
        );
        let app = SocketAddr::from((shared.addresses.tun4, 5_000));
        for to in [a, b] {
            let datagram = packet::udp(app, to, b"binding").unwrap_or_default();
            open_udp(
                &shared,
                &tun,
                ((app, to), Some(10_300), 1),
                vec![datagram],
                Some(real),
            )
            .await;
        }
        let packets = lock(&sent).clone();
        let ends: Vec<(SocketAddr, SocketAddr)> = packets
            .iter()
            .filter_map(|p| packet::parse(p).ok())
            .map(|parsed| (parsed.source, parsed.destination))
            .collect();
        let config = IpAddr::from([10, 77, 0, 2]);
        let theirs = SocketAddr::new(real, 3_478);
        assert_eq!(ends.len(), 2);
        assert_eq!(ends[0], (SocketAddr::new(config, 5_000), theirs));
        let chosen = ends[1].0.port();
        assert!(chosen != 5_000 && ends[1].1 == theirs);
        assert!(packets.iter().all(|p| sums_hold(p)));
        for (port, shown) in [(5_000, a), (chosen, b)] {
            let (answer, _) = {
                let mut table = lock(&shared.tunnels.table);
                back(
                    &mut table,
                    &shared,
                    1,
                    reply(UDP, theirs, SocketAddr::new(config, port)),
                )
            };
            let parsed = answer.as_deref().map(packet::parse);
            let Some(Ok(parsed)) = parsed else {
                unreachable!("no way back")
            };
            assert_eq!((parsed.source, parsed.destination), (shown, app));
            assert!(answer.as_deref().is_some_and(sums_hold));
        }
        Ok(())
    }

    /// Option B's prototype: a stand-in's name whose address is outside the tunnel's `AllowedIPs` is refused as any such
    /// address is, "prohibited", and nothing enters the tunnel; a flow of no stand-in that meets a B flow's way back is
    /// carried from a port of the engine's choosing, where two such flows of no stand-in stay refused as before.
    #[cfg(feature = "standins-b")]
    #[test]
    fn a_b_flow_is_admitted_as_the_tunnel_admits_any() {
        let shared = Arc::new(shared());
        let sent = kept_tunnel(&shared, "10.0.0.0/8", false);
        let a = stand_in_for(&shared, "a.example", 443);
        let (syn, parsed) = syn_to(&shared, 40_000, a);
        let refused = open_tcp(
            &shared,
            (Some(10_300), 1),
            (syn, parsed),
            Some(IpAddr::from([93, 184, 216, 34])),
        );
        // IPv4's "destination unreachable", "communication administratively prohibited".
        assert_eq!(refused.as_ref().map(|r| (r[20], r[21])), Some((3, 13)));
        assert!(lock(&sent).is_empty());
        let sent = kept_tunnel(&shared, "0.0.0.0/0", false);
        let real = IpAddr::from([93, 184, 216, 34]);
        let (syn, parsed) = syn_to(&shared, 40_000, a);
        let _ = open_tcp(&shared, (Some(10_300), 1), (syn, parsed), Some(real));
        let (syn, parsed) = syn_to(&shared, 40_000, SocketAddr::new(real, 443));
        let _ = open_tcp(&shared, (Some(10_300), 1), (syn, parsed), None);
        let ports: Vec<u16> = lock(&sent)
            .iter()
            .filter_map(|p| packet::parse(p).ok())
            .map(|parsed| parsed.source.port())
            .collect();
        assert_eq!(ports.len(), 2, "both carried");
        assert_eq!(ports[0], 40_000);
        assert_ne!(ports[1], 40_000);
        let key = |port: u16| {
            (
                TCP,
                SocketAddr::from((shared.addresses.tun4, port)),
                SocketAddr::new(real, 443),
            )
        };
        assert!(
            shared
                .tunnels
                .admit_b(1, key(40_001), None, &shared, true)
                .is_some_and(|(from, _)| from.port() == 40_001),
            "a free way back: the app's own port"
        );
    }
}
