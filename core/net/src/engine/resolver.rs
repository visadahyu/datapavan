//! The network part's encrypted resolver for the names of apps that go directly (W8, part 1, ADR 0042, "How it is
//! built").
//!
//! A direct app's lookup to the network part's DNS address is answered here, never relayed to the network's resolver as
//! it was: from the network part's cache, else by the ways of the [`Ladder`] in their order of privacy (the user's own
//! resolver or Oblivious DoH through the pairs, then ODoH through the user's tool, the targets' operators' own
//! DoH, the presets that filter nothing), and only then, outside the strict setting, by the network's resolver,
//! which the screen shows while it lasts. In the strict setting a lookup no encrypted way answers gets "server
//! failure" at once. Local names (`home.arpa`, the zones of RFC 6303 and 7793, `ipv4only.arpa`, `resolver.arpa`,
//! single labels) go to the network's resolver in either setting. A name under one of the network's search
//! domains goes the encrypted way first, and to the network's resolver only when that way answers that it does
//! not exist (NXDOMAIN), in either setting too: the network names its own domains, never the internet's (W8's fix
//! round, review S-C1). The network part's Kotlin side hands only search domains that are not public suffixes.
//!
//! The engine holds no TLS: each exchange is handed to the network part's Kotlin side ([`Platform::exchange`]), which
//! carries it over Android's own TLS from a socket it protects and binds to the network beneath, or through the
//! user's tool, and answers later with [`Exchanges::complete`]. The engine's loop never waits for it: each
//! lookup is a task of its own. ODoH's sealing and opening are the engine's ([`crate::odoh`]).
//!
//! What the resolver learns (holds, which pair answers best) lives in memory only, for the network the network part is
//! on, and goes with it; the answers it keeps go too.

use super::chain::{Chain, Route};
use super::clock::Clock;
use super::unnamed::{AID_DNS, LookupRoute};
use super::upstream::protect;
use super::{Shared, lock};
use crate::Number;
use crate::catalogue::{Catalogue, Endpoint, Protocol, Url, dot_url};
use crate::dnscache::DnsCache;
use crate::hygiene::{self, Asked};
use crate::ladder::{Choose, Failure, Ladder, Now, Setup, Step, TRIAL};
use crate::odoh::{self, TargetKey};
use crate::packet;
use crate::socks5::Credentials;
use crate::targetkeys::{Keys, Mark, Need, Want};
use std::fmt::Write as _;
use std::hash::BuildHasher as _;
use std::net::{IpAddr, SocketAddr};
use std::os::fd::AsFd;
use std::sync::atomic::{AtomicU64, AtomicUsize, Ordering};
use std::sync::{Arc, Mutex};
use std::time::Duration;
use tokio::net::UdpSocket;
use tokio::sync::{oneshot, watch};
use tokio::task::JoinSet;

/// How long the engine waits for one exchange: the network part's Kotlin side gives up on its own after 3 s, with the
/// reason.
pub const EXCHANGE_WAIT: Duration = Duration::from_millis(3_500);
/// How long one lookup may try the encrypted ways in all, below the five seconds after which Android's
/// resolver asks again.
pub const LOOKUP_DEADLINE: Duration = Duration::from_millis(4_500);
/// How long the first pair has before the second is asked beside it, each attempt sealed afresh.
pub const HEDGE: Duration = Duration::from_millis(400);
/// The same while the first pair is not asked yet, its target's key still being fetched: a slow network should not have
/// both targets see the phone's address in the second in which the names begin. Past [`TOOL_ALONE`] by what a fetch takes
/// on an ordinary network, so that a tool that says nothing does not have them do so at each start either.
pub const KEY_HEDGE: Duration = Duration::from_millis(1_500);
/// How long the direct pairs of one lookup have together, from when the first is asked, their waits for a key included:
/// then the next step is asked beside those that have not answered. As long as a hedged pair took to fail before any
/// waited for a key: [`HEDGE`], and the 3 s of an exchange. Without it a relay whose packets are dropped, asked only once
/// its target's key is in, took the lookup past [`LOOKUP_DEADLINE`], and outside strict the name went to the network's
/// resolver before the way below was asked.
pub const PAIRS_TIME: Duration = Duration::from_millis(3_400);
/// How long a name has by a way before the engine asks its own question there too ([`ask_own`]), from when the name's
/// exchange was handed over: well past an ODoH exchange's 250 to 300 ms on a cold connection (ADR 0042, point 4).
pub const OWN_AFTER: Duration = Duration::from_secs(1);
/// How long that question has before its silence counts. With [`OWN_AFTER`] it is the 2.5 s after which the Kotlin side gives up a
/// connection that does not open: a way that lets nothing through is held as the name's own exchange ends, as it was by the
/// name alone. The question's exchange runs on to its end, and a late answer frees the way.
pub const OWN_WAIT: Duration = Duration::from_millis(1_500);
/// How long past its time an answer is still served, stale, while a fresh one is asked (RFC 8767, bounded).
pub const STALE_WINDOW: Duration = Duration::from_hours(24);
/// How long the network's resolver has to answer.
pub const NETWORK_WAIT: Duration = Duration::from_secs(3);
/// How long a chained app's question may try the ways through the tool in all.
pub const TOOL_DEADLINE: Duration = Duration::from_secs(8);
/// How long a lookup Android names no app for waits on the encrypted ways before the tool's path is asked beside them
/// (ADR 0058, decision 4): about a second, so that the whole stays under the five seconds after which Android's
/// resolver asks again.
pub const TOOL_AFTER: Duration = Duration::from_secs(1);
/// How long the pairs through the user's tool have together in a lookup Android names no app for, from when the first is
/// asked, and [`TOOL_AFTER`] more from the lookup's start at the most, since by then the tool's own path has asked the tool
/// too: then the ways below are asked beside them. Such a lookup may be the tool's own, of the server it is to connect to,
/// which it cannot carry yet, so it never waits for the tool alone; and a tool that is slow and works should not have the
/// names go to an operator that sees the phone's address as well: a cold exchange through one is several round trips.
pub const TOOL_TIME: Duration = Duration::from_secs(2);
/// How long the first of those pairs has before the second is asked beside it: so that a tool that says nothing has had
/// both asked for more than [`TRIAL`] when their time is over, and both are held then. One after the other they cost the
/// next lookup [`TOOL_TIME`] too, and the tool that much more before it has its server's address.
pub const TOOL_HEDGE: Duration = Duration::from_millis(800);
/// How long it waits with no way answering before the network's resolver is asked, in plain, for a name the tool's own
/// flows connected to (decision 4's third rung), unless every way before it failed sooner: the encrypted ways and the
/// tool have had their chance, and the answer still comes before Android asks again.
pub const PLAIN_AFTER: Duration = Duration::from_secs(3);
/// How long the tool has to bring a target's key before it is fetched directly too: half of what a name waits for it
/// ([`crate::targetkeys::WAIT`]).
pub const TOOL_ALONE: Duration = Duration::from_secs(1);
/// How long the fetch of a target's key waits while another pair carries the names: a random time in this range, so
/// that what the fetch shows of the phone (its address, where the fetch is direct) is not tied in time to a name (W8's
/// fix round, review S-C2).
pub const REFRESH_DELAY: (Duration, Duration) =
    (Duration::from_secs(120), Duration::from_secs(600));

/// How long the user's pause of "Only Oblivious `DoH`" lasts at most (the maintainer, 2026-12-25). On the network that the
/// switch is for, one that blocks the relays, nothing else would end it: neither a pair answers there nor does the network
/// change.
pub const PAUSE: Duration = Duration::from_hours(1);

/// How an exchange travels, as the network part's Kotlin side carries it.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Carry {
    /// A sealed query sent by POST to a relay (`application/oblivious-dns-message`).
    Odoh = 1,
    /// A query sent by POST to a DoH resolver (`application/dns-message`).
    Doh = 2,
    /// A query over a DoT connection.
    Dot = 3,
    /// A query to the network's resolver, by Android's own resolver on the network beneath (`DnsResolver`),
    /// which keeps the phone's Private DNS on "automatic" as it was.
    Network = 4,
    /// A GET of a target's `/.well-known/odohconfigs`.
    Fetch = 5,
}

/// The user's tool, for an exchange that goes through it.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Through {
    /// The tool's SOCKS5 proxy.
    pub proxy: SocketAddr,
    /// The username and password it asks for, if any.
    pub credentials: Option<Credentials>,
    /// The tool's UID: the network part's Kotlin side writes nothing to the proxy's port until Android names it as the
    /// port's owner, as the engine's own sessions do (W9, the threat model's fixes, C1; the audit's K2).
    pub tool: u32,
}

/// One exchange for the network part's Kotlin side to carry.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Exchange {
    /// How.
    pub carry: Carry,
    /// The URL (ODoH: the relay's, with `targethost` and `targetpath`; DoH; the configurations' for a fetch);
    /// for DoT, `host:port`; empty for the network.
    pub url: String,
    /// The name the server's certificate must hold.
    pub host: String,
    /// Where the server is, so that its name is never looked up.
    pub addresses: Vec<IpAddr>,
    /// SPKI pins its certificate chain must match, if any.
    pub pins: Vec<String>,
    /// Through the user's tool, or directly on the network beneath.
    pub through: Option<Through>,
    /// What is sent: the DNS query, or the sealed one.
    pub body: Vec<u8>,
    /// Whether it is the engine's own question whether the way answers ([`ask_own`]), which the Kotlin side has wait for no
    /// turn behind the names.
    pub own: bool,
}

/// What came back of an exchange.
#[derive(Clone, Debug, PartialEq, Eq)]
pub enum Reply {
    /// The answer's bytes (HTTP 200, or a DoT or network answer).
    Answer(Vec<u8>),
    /// Another HTTP status.
    Status(u16),
    /// It failed, and how.
    Failed(Failure),
    /// The platform carries no exchanges (the engine's tests, a host without the network part's Kotlin side).
    Unsupported,
}

/// The exchanges handed to the network part's Kotlin side that wait for their reply.
#[derive(Debug, Default)]
pub struct Exchanges {
    /// By ticket: as many as lookups wait at once, a few dozen, so a list.
    pending: Mutex<Vec<(u64, oneshot::Sender<Reply>)>>,
}

/// Every exchange's number, never the same twice in the process, whichever engine handed it out.
static NEXT_TICKET: AtomicU64 = AtomicU64::new(1);

impl Exchanges {
    /// Hands the reply of exchange `ticket` to the lookup that waits for it. False when none waits: it gave up,
    /// or the engine that asked is gone.
    pub fn complete(&self, ticket: u64, reply: Reply) -> bool {
        let waiting = {
            let mut pending = lock(&self.pending);
            let at = pending.iter().position(|(t, _)| *t == ticket);
            at.map(|at| pending.swap_remove(at).1)
        };
        waiting.is_some_and(|w| w.send(reply).is_ok())
    }

    /// How many wait.
    #[must_use]
    pub fn waiting(&self) -> usize {
        lock(&self.pending).len()
    }
}

/// Forgets a ticket whose lookup stopped waiting, as when the other pair answered first.
struct Ticket<'a>(&'a Exchanges, u64);

impl Drop for Ticket<'_> {
    fn drop(&mut self) {
        lock(&self.0.pending).retain(|(t, _)| *t != self.1);
    }
}

/// The user's pause of "Only Oblivious `DoH`": while it lasts, the ways below the pairs are asked after them, and nothing else
/// changes; strict stays, so the network's resolver is not among them. It ends once a pair answers a name, on another network,
/// by another setting, at the user's word, and [`PAUSE`] after it began at the latest. That end is a moment on the clock that
/// runs on while the phone sleeps, compared as each exchange is handed over ([`Resolver::allows`]): with no timer, none can come
/// late, and one that runs out in a sleep lets nothing through.
///
/// One for the engines of a run, which hand it on, so that it can be ended also in the moment between two of them. In memory
/// alone: a restart of the network part ends it.
#[derive(Debug, Default)]
pub struct Pause(Mutex<Option<Duration>>);

impl Pause {
    /// It begins `now`, or anew.
    fn begin(&self, now: Duration) {
        *lock(&self.0) = Some(now.saturating_add(PAUSE));
    }

    /// Ends it, if it lasts or ran out. Whether there was one.
    pub fn end(&self) -> bool {
        lock(&self.0).take().is_some()
    }

    /// How long it still lasts, if it does. A clock that cannot be read says the longest time there is: none lasts then.
    fn left(&self, now: Duration) -> Option<Duration> {
        let until = (*lock(&self.0))?;
        until.checked_sub(now).filter(|left| !left.is_zero())
    }
}

/// The user's choice of resolver.
#[derive(Clone, Debug, PartialEq, Eq)]
pub enum Choice {
    /// None: Oblivious DoH through the pairs.
    Odoh,
    /// The preset of this index.
    Preset(usize),
    /// A DoH or DoT resolver the user gave.
    Custom(Endpoint),
}

/// What the network part set for the names of direct apps: the ways the pack holds, the user's choice, the pairs,
/// strict.
#[derive(Clone, Debug)]
pub struct DnsConfig {
    /// The datasets.
    pub catalogue: Catalogue,
    /// The user's choice.
    pub choice: Choice,
    /// The pairs in use, the user's or the defaults, each allowed by the rule.
    pub pairs: Vec<(usize, usize)>,
    /// The strict setting; also on with "only this resolver".
    pub strict: bool,
    /// "Only this resolver": the user's resolver alone, nothing else asked, the network's resolver included
    /// (W8's fix round, review R-M1). Off without a choice.
    pub only: bool,
    /// "Only Oblivious `DoH`": a name of the internet goes by the pairs, directly or through the user's tool, or gets no
    /// answer. Strict is a part of it, and a resolver of the user's own is none beside it, whatever else the setting says.
    pub only_odoh: bool,
    /// Debug builds, for the DNS lab's check of a rotated key: how long a key's fetch waits after its 401, at
    /// least and at most, in place of [`REFRESH_DELAY`]. The network part's release builds never write it.
    pub refresh: Option<(Duration, Duration)>,
}

impl DnsConfig {
    /// The setting `setting` (lines `strict 0|1`, `only 0|1`, `only-odoh 0|1`, `choice odoh`, `choice preset ID`, `choice doh URL
    /// ADDRS`, `choice dot HOST[:PORT] ADDRS`, `pairs default` or `pairs R>T,R>T`, addresses by commas) over
    /// `catalogue`. What does not read falls back to the default: ODoH, the default pairs, strict off. A pairs
    /// line that leaves no pair the rule allows keeps the defaults.
    #[must_use]
    pub fn read(catalogue: Catalogue, setting: &str) -> Self {
        let mut config = Self {
            pairs: catalogue.pairs.clone(),
            catalogue,
            choice: Choice::Odoh,
            strict: false,
            only: false,
            only_odoh: false,
            refresh: None,
        };
        for line in setting.lines() {
            let mut words = line.split_whitespace();
            match (words.next(), words.next(), words.next(), words.next()) {
                (Some("strict"), Some(on), None, None) => config.strict = on == "1",
                (Some("only"), Some(on), None, None) => config.only = on == "1",
                (Some("only-odoh"), Some(on), None, None) => config.only_odoh = on == "1",
                (Some("refresh"), Some(low), Some(high), None) => {
                    if let (Ok(low), Ok(high)) = (low.number(), high.number()) {
                        config.refresh =
                            Some((Duration::from_secs(low), Duration::from_secs(high)));
                    }
                }
                (Some("choice"), Some("preset"), Some(id), None) => {
                    if let Some(i) = config.catalogue.presets.iter().position(|p| p.id == id) {
                        config.choice = Choice::Preset(i);
                    }
                }
                (Some("choice"), Some(protocol @ ("doh" | "dot")), Some(at), addresses) => {
                    let (protocol, url) = if protocol == "doh" {
                        (Protocol::Doh, Url::parse(at))
                    } else {
                        (Protocol::Dot, dot_url(at))
                    };
                    if let Some(url) = url {
                        let addresses = addresses
                            .unwrap_or("")
                            .split(',')
                            .filter_map(|a| a.parse().ok())
                            .take(16)
                            .collect();
                        config.choice = Choice::Custom(Endpoint {
                            protocol,
                            url,
                            addresses,
                            pins: Vec::new(),
                        });
                    }
                }
                (Some("pairs"), Some(spec), None, None) if spec != "default" => {
                    let pairs = config.catalogue.pairs_from(spec);
                    if !pairs.is_empty() {
                        config.pairs = pairs;
                    }
                }
                _ => {}
            }
        }
        // Told both, as by a damaged setting: a mistake then costs an answer, never a name.
        if config.only_odoh {
            config.choice = Choice::Odoh;
        }
        config.only &= config.choice != Choice::Odoh;
        config.strict |= config.only | config.only_odoh;
        config
    }

    /// The ways by their ids, in order: the relays, the targets and the presets. Keys and steps name them by
    /// their places, so what was learned of them holds only while these stay.
    fn ways(&self) -> Vec<&str> {
        let c = &self.catalogue;
        let mut ways: Vec<&str> = c.relays.iter().map(|r| r.id.as_str()).collect();
        ways.extend(c.targets.iter().map(|t| t.id.as_str()));
        ways.extend(c.presets.iter().map(|p| p.id.as_str()));
        ways
    }

    /// The ladder's steps, with the tool on or not, and with the ways below the pairs (`below`) or the pairs alone
    /// ([`Resolver::below`]).
    fn setup(&self, tool: bool, below: bool) -> Setup {
        if !below {
            return Setup {
                choice: Choose::No,
                pairs: self.pairs.len(),
                tool,
                target_doh: Vec::new(),
                presets: Vec::new(),
                strict: self.strict,
            };
        }
        let mut target_doh: Vec<usize> = Vec::new();
        for &(_, t) in &self.pairs {
            let url = self.catalogue.targets[t].doh.as_ref().map(|d| &d.url);
            if url.is_some()
                && !target_doh
                    .iter()
                    .any(|&o| self.catalogue.targets[o].doh.as_ref().map(|d| &d.url) == url)
            {
                target_doh.push(t);
            }
        }
        let chosen = match self.choice {
            Choice::Preset(i) => Some(i),
            _ => None,
        };
        let presets = (0..self.catalogue.presets.len())
            .filter(|&i| {
                let preset = &self.catalogue.presets[i];
                Some(i) != chosen
                    && preset.filtering == "none"
                    && !target_doh.iter().any(|&t| {
                        self.catalogue.targets[t].doh.as_ref().map(|d| &d.url.host)
                            == Some(&preset.endpoint.url.host)
                    })
            })
            .collect();
        Setup {
            choice: match (&self.choice, self.only) {
                (Choice::Odoh, _) => Choose::No,
                (_, false) => Choose::First,
                (_, true) => Choose::Only,
            },
            pairs: self.pairs.len(),
            tool,
            target_doh,
            presets,
            strict: self.strict,
        }
    }

    /// The endpoint of an ordinary step: the choice, a target's operator's DoH, a preset.
    fn endpoint(&self, step: Step) -> Option<&Endpoint> {
        match step {
            Step::Choice => match &self.choice {
                Choice::Odoh => None,
                Choice::Preset(i) => self.catalogue.presets.get(*i).map(|p| &p.endpoint),
                Choice::Custom(endpoint) => Some(endpoint),
            },
            Step::TargetDoh(t) => self.catalogue.targets.get(t)?.doh.as_ref(),
            Step::Preset(i) => self.catalogue.presets.get(i).map(|p| &p.endpoint),
            Step::Pair(_) | Step::PairThroughTool(_) => None,
        }
    }

    /// The step's name for the screen: `odoh RELAY TARGET`, `odoh-tool RELAY TARGET`, `choice`,
    /// `doh-target TARGET`, `preset ID`.
    fn name(&self, step: Step) -> String {
        let pair = |i: usize| {
            self.pairs.get(i).map_or_else(String::new, |&(r, t)| {
                format!(
                    "{} {}",
                    self.catalogue.relays[r].id, self.catalogue.targets[t].id
                )
            })
        };
        match step {
            Step::Choice => "choice".to_owned(),
            Step::Pair(i) => format!("odoh {}", pair(i)),
            Step::PairThroughTool(i) => format!("odoh-tool {}", pair(i)),
            Step::TargetDoh(t) => format!(
                "doh-target {}",
                self.catalogue.targets.get(t).map_or("", |x| x.id.as_str())
            ),
            Step::Preset(i) => format!(
                "preset {}",
                self.catalogue.presets.get(i).map_or("", |x| x.id.as_str())
            ),
        }
    }
}

/// How a TCP connection to the network part's DNS address is answered, by its app's route.
#[derive(Clone)]
pub(super) enum TcpLookups {
    /// A direct app's, of this UID if Android named it: by this resolver.
    Encrypted(Option<u32>),
    /// A chained app's: as its UDP lookups are (ADR 0038).
    Tool(Arc<Chain>, Option<u32>),
    /// Android's resolver's own, to this address of the network part's (ADR 0058, decision 1), or with "Only Oblivious `DoH`" one
    /// of no owner, with the UID Android named, if any: each query decided again by the rule as it stands then, since a
    /// connection may stay open between queries. And one of an app whose internet is cut, answered empty while it is (ADR
    /// 0067).
    Unnamed(SocketAddr, Option<u32>),
}

/// The resolver's state in the engine.
pub(super) struct Resolver {
    /// The engine's clock, for the targets' keys, which change while the phone sleeps, and the ladder's holds.
    clock: Arc<dyn Clock>,
    config: Mutex<Option<Arc<DnsConfig>>>,
    ladder: Mutex<Ladder>,
    /// The targets' keys, fetched in this run, and when each is fetched again.
    keys: Mutex<Keys>,
    /// Raised at the end of each fetch of a key, for the lookups that wait for it.
    key_news: watch::Sender<u64>,
    /// How long the fetch of a key waits while another pair carries the names, at least and at most: a random time
    /// between, so that the fetch is not tied to a lookup in time. Debug builds may shorten it for the lab.
    refresh_delay: Mutex<(Duration, Duration)>,
    /// The encrypted ways' answers, kept for their time to live and a stale window.
    cache: Mutex<DnsCache>,
    /// The questions (without ID and flags) whose stale answer is being renewed now: each once at a time.
    renewing: Mutex<Vec<Vec<u8>>>,
    /// The exchanges that wait for the network part's Kotlin side.
    pub(super) exchanges: Arc<Exchanges>,
    /// The network beneath's search domains that the network part accepts: never one label (nor, from the network
    /// part's Kotlin side, a public suffix).
    search: Mutex<Vec<String>>,
    /// The engine's own listener for DNS over TCP to the network part's address, on the loopback, once bound.
    pub(super) tcp: tokio::sync::OnceCell<SocketAddr>,
    /// The route of each connection to that listener, by its source port, until the listener takes it.
    pub(super) tcp_routes: Mutex<Vec<(u16, TcpLookups)>>,
    /// What answered, for the screen and the checks: by way, the network, failures, local names, stale.
    counts: Counts,
    /// How long the last answered exchanges of each carry took, in milliseconds, for the speed budget's check (ADR
    /// 0039): ODoH, DoH, DoT, the network's resolver. Durations only, never what was asked.
    times: Mutex<[Vec<u16>; 4]>,
    /// The engine's own questions, the last one by each way ([`ask_own`]). Taken within the ladder's lock, never around it.
    own: Mutex<Vec<Own>>,
    /// Hashes the domains that the ladder tells apart ([`Resolver::domain`]).
    hasher: std::hash::RandomState,
    /// The user's pause of "Only Oblivious `DoH`".
    pub(super) pause: Arc<Pause>,
    /// The pairs being asked now, by a name or by the engine's own question, one entry for each ([`Asking`]).
    asking: Mutex<Vec<Step>>,
    /// Raised where a pair is to be asked while names are out ([`ask_while_out`]), on the engine's own thread.
    pub(super) ask_wanted: tokio::sync::Notify,
    /// How many were asked so: whose turn is next, and for the checks.
    asked_itself: AtomicUsize,
}

/// A pair is being asked, until this goes.
struct Asking<'a>(&'a Resolver, Step);

impl<'a> Asking<'a> {
    fn begin(resolver: &'a Resolver, step: Step) -> Self {
        lock(&resolver.asking).push(step);
        Self(resolver, step)
    }
}

impl Drop for Asking<'_> {
    fn drop(&mut self) {
        let mut asking = lock(&self.0.asking);
        if let Some(at) = asking.iter().position(|step| *step == self.1) {
            asking.swap_remove(at);
        }
    }
}

/// One of the engine's own questions, and what it and the names beside it came to ([`ask_own`]).
struct Own {
    step: Step,
    /// The ladder's as it was asked.
    epoch: u64,
    /// Its exchange has not ended.
    under_way: bool,
    /// A name asked by the same way had no answer to its own exchange's end.
    silent: bool,
    /// The question had none either, and since when, for a name that ends later.
    failed: Option<(Failure, Duration)>,
}

/// How many durations are kept for each carry.
const TIMES_KEPT: usize = 256;

/// How many lookups each way answered.
#[derive(Default)]
struct Counts {
    odoh: AtomicU64,
    doh: AtomicU64,
    dot: AtomicU64,
    network: AtomicU64,
    failed: AtomicU64,
    local: AtomicU64,
    stale: AtomicU64,
    cached: AtomicU64,
    /// The lookups Android names no app for, by the rung of ADR 0058's decision 4 that answered, or none.
    unnamed_encrypted: AtomicU64,
    unnamed_tool: AtomicU64,
    unnamed_plain: AtomicU64,
    unnamed_failed: AtomicU64,
    /// Those answered through the default tunnel (decision 3).
    unnamed_tunnel: AtomicU64,
}

impl Resolver {
    pub(super) fn new(clock: Arc<dyn Clock>) -> Self {
        Self {
            clock,
            config: Mutex::default(),
            ladder: Mutex::default(),
            keys: Mutex::default(),
            key_news: watch::Sender::new(0),
            refresh_delay: Mutex::new(REFRESH_DELAY),
            cache: Mutex::new(DnsCache::serving_stale(STALE_WINDOW)),
            renewing: Mutex::default(),
            exchanges: Arc::default(),
            search: Mutex::default(),
            tcp: tokio::sync::OnceCell::new(),
            tcp_routes: Mutex::default(),
            counts: Counts::default(),
            times: Mutex::default(),
            own: Mutex::default(),
            hasher: crate::keys(),
            pause: Arc::default(),
            asking: Mutex::default(),
            ask_wanted: tokio::sync::Notify::new(),
            asked_itself: AtomicUsize::new(0),
        }
    }

    /// The domain of `name` as a keyed hash: its last two labels, which every name of one page's own domain shares, whatever
    /// it puts before them. Two domains under one public suffix of two labels count as one: that names have no answer is then
    /// told a name later, never too soon.
    fn domain(&self, name: &str) -> u64 {
        let name = name.trim_end_matches('.');
        let at = name.rmatch_indices('.').nth(1).map_or(0, |(at, _)| at + 1);
        self.hasher.hash_one(name[at..].to_ascii_lowercase())
    }

    /// The time for the targets' keys and the ladder: since the phone started, its sleep included.
    fn now(&self) -> Duration {
        self.clock.since_boot()
    }

    /// How long a key's fetch waits after its 401, at least and at most (debug builds, for the lab's check).
    pub(super) fn set_refresh_delay(&self, low: Duration, high: Duration) {
        *lock(&self.refresh_delay) = (low, high.max(low));
    }

    /// A random time in that range.
    fn delay(&self) -> Duration {
        let (low, high) = *lock(&self.refresh_delay);
        let mut random = [0u8; 4];
        let _ = getrandom::fill(&mut random);
        let span = high.saturating_sub(low).as_millis();
        let extra = u128::from(u32::from_be_bytes(random)) % span.max(1);
        low + Duration::from_millis(u64::try_from(extra).unwrap_or(0))
    }

    /// Something changed that may let a fetch of a key through where one failed ([`Keys::again`]).
    pub(super) fn try_keys_again(&self) {
        let delay = self.delay();
        lock(&self.keys).again(delay, self.now());
    }

    /// The user's tool is another one now, or a search confirmed it: what held the pairs through the one before says nothing
    /// of it, and a key whose fetch failed may come through it. Until a search confirms it, a remembered tool refuses
    /// everything, and the holds of that outlasted it by up to a minute.
    pub(super) fn tool_moved(&self) {
        lock(&self.ladder).forget_tool();
        self.try_keys_again();
    }

    /// Whether the target at the place `t` of `config`'s table is still there in the table of now. A lookup may have begun
    /// with the table before: a key it had fetched would be another target's here. Read under the keys' lock, and
    /// [`Resolver::set`] changes the table before it clears the keys: so a fetch called for after this said yes is of the
    /// table of now, or counts for nothing once they are cleared.
    fn still_at(&self, t: usize, config: &DnsConfig) -> bool {
        let now = self.config();
        let host = |config: &DnsConfig| config.catalogue.targets.get(t).map(|t| t.host.clone());
        now.is_some_and(|now| host(&now).is_some_and(|host_now| Some(host_now) == host(config)))
    }

    /// The targets' keys held, by the target's host, for the engine that takes over.
    pub(super) fn keys_held(&self) -> Vec<(String, TargetKey)> {
        let Some(config) = self.config() else {
            return Vec::new();
        };
        let held = lock(&self.keys).held();
        let targets = &config.catalogue.targets;
        held.into_iter()
            .filter_map(|(t, key)| Some((targets.get(t)?.host.clone(), key)))
            .collect()
    }

    /// The keys the engine before held, each for the target of its host in this engine's table, if it has one.
    pub(super) fn take_over(&self, held: Vec<(String, TargetKey)>) {
        let Some(config) = self.config() else {
            return;
        };
        for (host, key) in held {
            if let Some(t) = config.catalogue.targets.iter().position(|t| t.host == host) {
                lock(&self.keys).take_over(t, key);
            }
        }
    }

    /// Whether the network part set the encrypted resolver: without it (the engine's own tests), direct apps' lookups
    /// go to the network's resolver as before W8.
    pub(super) fn on(&self) -> bool {
        lock(&self.config).is_some()
    }

    fn config(&self) -> Option<Arc<DnsConfig>> {
        lock(&self.config).clone()
    }

    /// Whether the ways below the pairs are asked by `config`: the user's own resolver, the targets' own `DoH` and the presets,
    /// whose operators see the phone's address and the name both. Not with "Only Oblivious `DoH`", but in the user's pause of it
    /// ([`Pause`]).
    fn below(&self, config: &DnsConfig) -> bool {
        !config.only_odoh || self.pause.left(self.now()).is_some()
    }

    /// The user pauses "Only Oblivious `DoH`", where it is on. That names had no answer is of before, as is a way of an earlier
    /// pause: how they go now the next will say. Whether it is paused now.
    pub(super) fn begin_pause(&self) -> bool {
        if !self.only_odoh() {
            return false;
        }
        self.pause.begin(self.now());
        lock(&self.ladder).unsay();
        self.pause.left(self.now()).is_some()
    }

    /// Whether "Only Oblivious `DoH`" is on.
    pub(super) fn only_odoh(&self) -> bool {
        self.config().is_some_and(|now| now.only_odoh)
    }

    /// Whether `step` may be asked by the setting in force: a pair always; a way below while it lets one be ([`Resolver::below`]).
    /// Asked as an exchange is handed over, and not of the setting that its lookup began with, up to [`LOOKUP_DEADLINE`] before:
    /// no name goes by a way below once "Only Oblivious `DoH`" is on, and what one handed over before still answers is not
    /// kept ([`keep`]).
    fn allows(&self, step: Step) -> bool {
        matches!(step, Step::Pair(_) | Step::PairThroughTool(_))
            || self.config().is_some_and(|now| self.below(&now))
    }

    /// The network part set the resolver anew. With the same ways (relays, targets, presets), what the resolver learned
    /// on this network stays (W8's fix round, review R-m1): the targets' keys and the answers always; the holds too
    /// when the pairs are the same, since steps name pairs by their place; a new choice forgets the old choice's
    /// hold and its answers, and which way names went, which would say of a resolver not asked yet that it does not answer. Other ways start everything afresh. "Only Oblivious `DoH`" turned on forgets the holds, what was
    /// learned, the answers and the waits of the keys' fetches: the switch would seem broken for as long as they last,
    /// and answers of a way below would hide for a day that this network has no relay that answers. Turned off, it keeps them
    /// all, so that names go on at once by the next way; only that names had no answer is of before. Whether it was turned, on
    /// or off.
    pub(super) fn set(&self, config: Option<Arc<DnsConfig>>) -> bool {
        if let Some((low, high)) = config.as_ref().and_then(|c| c.refresh) {
            self.set_refresh_delay(low, high);
        }
        let mut kept = lock(&self.config);
        let (ways, pairs, chosen) = match (kept.as_ref(), config.as_ref()) {
            (Some(old), Some(new)) => (
                old.ways() == new.ways(),
                old.pairs == new.pairs,
                old.choice == new.choice,
            ),
            _ => (false, false, false),
        };
        let one = config.as_ref().is_some_and(|c| c.choice != Choice::Odoh);
        let alone = |config: Option<&Arc<DnsConfig>>| config.is_some_and(|c| c.only_odoh);
        let (before, now) = (alone(kept.as_ref()), alone(config.as_ref()));
        // Another setting ends the pause; the same one, handed again at each set-up of the tunnel, or to the engine that takes
        // over, does not.
        let another = kept.is_some() && !(ways && pairs && before == now);
        *kept = config;
        drop(kept);
        if another || !now {
            self.pause.end();
        }
        lock(&self.keys).alone(now);
        lock(&self.ladder).alone(now);
        if !ways {
            lock(&self.keys).clear();
            lock(&self.cache).clear();
        }
        if !ways || !pairs {
            lock(&self.ladder).reset();
        } else if !chosen {
            lock(&self.ladder).chosen_anew(one);
            lock(&self.cache).clear();
        }
        if now && !before {
            lock(&self.ladder).reset();
            lock(&self.cache).clear();
            self.try_keys_again();
        } else if before && !now {
            lock(&self.ladder).unsay();
        }
        now != before
    }

    pub(super) fn get(&self) -> Option<Arc<DnsConfig>> {
        self.config()
    }

    /// The network beneath changed: holds, what was learned, the answers kept, the search domains and a pause of "Only Oblivious
    /// `DoH`" go. The targets'
    /// keys stay, and the fetches under way; those that failed are made again at once.
    pub(super) fn network_moved(&self) {
        self.pause.end();
        lock(&self.ladder).reset();
        lock(&self.cache).clear();
        self.try_keys_again();
        lock(&self.search).clear();
    }

    /// ADR 0047's profile cleared the live view (W9, the threat model's fixes, M5): the answers kept and the questions
    /// being renewed go, which hold names; the ladder and the targets' keys, with when each is fetched again, stay, which
    /// hold none (a key fetched anew at each screen cycle would be a marker of its own on the network, the review's M3 and
    /// E8).
    pub(super) fn forget_answers(&self) {
        lock(&self.cache).clear();
        lock(&self.renewing).clear();
        // Hashes of domains, which hold no name but tell one that is guessed.
        lock(&self.ladder).forget_missed();
    }

    /// The tests' way in: keeps `answer` as an encrypted way's, a question as being renewed, and the first target's key as
    /// one to be fetched later.
    #[cfg(test)]
    pub(super) fn keep_for_tests(&self, answer: &[u8], now: Duration) {
        lock(&self.cache).insert(answer, now);
        lock(&self.renewing).push(answer.to_vec());
        lock(&self.keys).plan(0, REFRESH_DELAY.0, self.now());
    }

    /// Whether the first target's key still waits for its time to be fetched.
    #[cfg(test)]
    pub(super) fn key_waits_for_tests(&self) -> bool {
        lock(&self.keys).want(0, Need::default(), self.now()) == Want::No
    }

    /// How many answers are kept, and how many questions are being renewed.
    #[cfg(test)]
    pub(super) fn kept_for_tests(&self) -> (usize, usize) {
        (lock(&self.cache).len(), lock(&self.renewing).len())
    }

    /// A way through the resolver's proxy opened ([`super::Engine::dns_ways_changed`]): the holds and what was learned
    /// go, as on a change of network; the keys and answers kept stay, and a key whose fetch failed is fetched again.
    pub(super) fn ways_changed(&self) {
        lock(&self.ladder).reset();
        self.try_keys_again();
    }

    /// What Android says of the network beneath: whether it is behind a captive portal, whether it is validated
    /// ([`Ladder::network`]), and its search domains.
    pub(super) fn network(&self, portal: bool, validated: bool, domains: &str) {
        if lock(&self.ladder).network(portal, validated) {
            self.try_keys_again();
        }
        *lock(&self.search) = domains
            .split([' ', ','])
            .map(|d| d.trim().trim_end_matches('.').to_ascii_lowercase())
            .filter(|d| d.contains('.') && !d.starts_with('.'))
            .take(16)
            .collect();
    }

    /// Forgets every carry's kept durations, so that the `latency` lines of [`Resolver::status`] read only the
    /// exchanges answered after it: the speed budget's check times each way over its own lookups (ADR 0039).
    pub(super) fn clear_times(&self) {
        for kept in lock(&self.times).iter_mut() {
            kept.clear();
        }
    }

    /// The state for the network screen and the checks, one `key value` per line.
    pub(super) fn status(&self) -> String {
        let config = self.config();
        let now = self.now();
        let (way, portal, validated, held, holds) = {
            let ladder = lock(&self.ladder);
            let way = match (ladder.now(), &config) {
                (_, None) => "off".to_owned(),
                (Now::Unknown, _) => "none".to_owned(),
                // Of a pause that is over: nothing goes that way now, and the next name says which it takes.
                (Now::Way(step), _) if !self.allows(step) => "none".to_owned(),
                (Now::Way(step), Some(config)) => config.name(step),
                (Now::Fallback(since), _) => {
                    format!("fallback {}", now.saturating_sub(since).as_secs())
                }
                (Now::Failing(since), _) => {
                    format!("failing {}", now.saturating_sub(since).as_secs())
                }
            };
            let held: Vec<(Step, Duration, Duration)> = ladder.holds(now).collect();
            (
                way,
                ladder.portal(),
                ladder.validated(),
                ladder.held(now),
                held,
            )
        };
        // Each step held, what is left of it, 0 for a step on trial, and of how long a hold (CI run 50513032917 could not tell a
        // refusal's that had grown from a reset's), then each pair whose target's key is missing and how
        // long until it may be fetched again: why a lookup went by the way it did, for the checks and their evidence (CI run
        // 51237755030's hold was not the 401 its check took it for).
        let holds = config.as_ref().map_or_else(String::new, |config| {
            let keys = lock(&self.keys);
            let missing = config
                .pairs
                .iter()
                .enumerate()
                .filter_map(|(i, &(_, t))| Some((Step::Pair(i), keys.missing(t, now)?)));
            let up = |time: Duration| time.as_secs() + u64::from(time.subsec_nanos() > 0);
            let mut out = String::new();
            for (step, left, whole) in holds {
                let (left, whole) = (up(left), up(whole));
                let _ = write!(out, "{} failed {left} of {whole};", config.name(step));
            }
            for (step, left) in missing {
                let _ = write!(out, "{} key {};", config.name(step), up(left));
            }
            out
        });
        let only_odoh = match (&config, self.pause.left(now)) {
            (Some(config), Some(left)) if config.only_odoh => {
                format!(
                    "paused {}",
                    left.as_secs() + u64::from(left.subsec_nanos() > 0)
                )
            }
            (Some(config), None) if config.only_odoh => "on".to_owned(),
            _ => "off".to_owned(),
        };
        let c = &self.counts;
        let n = |a: &AtomicU64| a.load(Ordering::Relaxed);
        // The latencies copied under the lock and sorted after it: every encrypted answer takes the ladder and the
        // times (`ask`).
        let times = lock(&self.times).clone();
        let mut latency = String::new();
        for (name, mut sorted) in ["odoh", "doh", "dot", "network"].iter().zip(times) {
            crate::sort(&mut sorted);
            let at = |p: usize| {
                sorted
                    .get((sorted.len() * p / 100).min(sorted.len().saturating_sub(1)))
                    .copied()
                    .unwrap_or(0)
            };
            let _ = writeln!(
                latency,
                "latency {name} {} {} {}",
                sorted.len(),
                at(50),
                at(95)
            );
        }
        format!(
            "way {way}\nstrict {}\nonly-odoh {}\nvalidated {}\nportal {}\nheld {}\nholds {}\nanswers odoh {} doh {} dot {} network {} failed {} \
             local {} stale {} cached {}\nunnamed encrypted {} tool {} plain {} failed {}\nunnamed-tunnel {}\n\
             asked-itself {}\nsearch {}\n{latency}",
            u8::from(config.as_ref().is_some_and(|c| c.strict)),
            only_odoh,
            u8::from(validated),
            u8::from(portal),
            held,
            holds,
            n(&c.odoh),
            n(&c.doh),
            n(&c.dot),
            n(&c.network),
            n(&c.failed),
            n(&c.local),
            n(&c.stale),
            n(&c.cached),
            n(&c.unnamed_encrypted),
            n(&c.unnamed_tool),
            n(&c.unnamed_plain),
            n(&c.unnamed_failed),
            n(&c.unnamed_tunnel),
            self.asked_itself.load(Ordering::Relaxed),
            lock(&self.search).join(" "),
        )
    }

    /// Whether `name` is under one of the network's search domains that the network part accepts.
    pub(super) fn searched(&self, name: &str) -> bool {
        lock(&self.search).iter().any(|domain| under(name, domain))
    }
}

/// The zones that are the network's own: special-use names (RFC 6761, 8375, 8880, 9462) and the reverse zones
/// of private and special addresses (RFC 6303, RFC 7793).
const LOCAL_ZONES: &[&str] = &[
    "home.arpa",
    "ipv4only.arpa",
    "resolver.arpa",
    "localhost",
    "local",
    "10.in-addr.arpa",
    "168.192.in-addr.arpa",
    "0.in-addr.arpa",
    "127.in-addr.arpa",
    "254.169.in-addr.arpa",
    "2.0.192.in-addr.arpa",
    "100.51.198.in-addr.arpa",
    "113.0.203.in-addr.arpa",
    "255.255.255.255.in-addr.arpa",
    "d.f.ip6.arpa",
    "8.e.f.ip6.arpa",
    "9.e.f.ip6.arpa",
    "a.e.f.ip6.arpa",
    "b.e.f.ip6.arpa",
    "8.b.d.0.1.0.0.2.ip6.arpa",
    "0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.ip6.arpa",
    "1.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.ip6.arpa",
];

/// Whether `name` is `zone` or under it.
fn under(name: &str, zone: &str) -> bool {
    name.strip_suffix(zone)
        .is_some_and(|rest| rest.is_empty() || rest.ends_with('.'))
}

/// Whether `name` (lower case, no final dot) is local: a single label, under a local zone, or the second octets
/// 16 to 31 of 172 and 64 to 127 of 100 in reverse. A network's search domains are not: see [`answer`].
#[must_use]
pub fn is_local(name: &str) -> bool {
    if !name.is_empty() && !name.contains('.') {
        return true;
    }
    if LOCAL_ZONES.iter().any(|z| under(name, z)) {
        return true;
    }
    // 172.16.0.0/12 and 100.64.0.0/10: their second octet's zones.
    let octet = |zone: &str, range: std::ops::RangeInclusive<u8>| {
        name.strip_suffix(zone)
            .and_then(|rest| rest.rsplit('.').next())
            .and_then(|o| o.parse::<u8>().ok())
            .is_some_and(|o| range.contains(&o))
    };
    octet(".172.in-addr.arpa", 16..=31) || octet(".100.in-addr.arpa", 64..=127)
}

/// Asks the network part's Kotlin side to carry `request`, and waits for its reply at most [`EXCHANGE_WAIT`].
async fn ask(shared: &Shared, request: &Exchange) -> Reply {
    let exchanges = &shared.resolver.exchanges;
    let ticket = NEXT_TICKET.fetch_add(1, Ordering::Relaxed);
    let (sender, reply) = oneshot::channel();
    lock(&exchanges.pending).push((ticket, sender));
    let _forget = Ticket(exchanges, ticket);
    let asked = tokio::time::Instant::now();
    if !shared.platform.exchange(ticket, request) {
        return Reply::Unsupported;
    }
    let reply = match tokio::time::timeout(EXCHANGE_WAIT, reply).await {
        Ok(Ok(reply)) => reply,
        _ => Reply::Failed(Failure::Timeout),
    };
    let carry = match request.carry {
        Carry::Odoh => Some(0),
        Carry::Doh => Some(1),
        Carry::Dot => Some(2),
        Carry::Network => Some(3),
        Carry::Fetch => None,
    };
    if let (Some(carry), Reply::Answer(_), false) = (carry, &reply, request.own) {
        let took = u16::try_from(asked.elapsed().as_millis()).unwrap_or(u16::MAX);
        let mut times = lock(&shared.resolver.times);
        let kept = &mut times[carry];
        if kept.len() == TIMES_KEPT {
            kept.remove(0);
        }
        kept.push(took);
    }
    reply
}

/// Changes the way now by what a lookup with `config` came to, and tells the network part's Kotlin side when it changed
/// kind: a way, the fallback, failing. Nothing where `config` is no longer the resolver's ([`current`]): a lookup ends up to
/// [`LOOKUP_DEADLINE`] after it began, and one of the setting before says nothing of this one. Until 2026-12-25 one begun in
/// strict put "failing" in place of the fallback of the setting after it, and took its notification down (CI run
/// 51734703553).
fn told(shared: &Shared, config: &Arc<DnsConfig>, change: impl FnOnce(&mut Ladder)) {
    if current(shared, config) {
        changing(shared, change);
    }
}

/// Changes the ladder, and tells the network part's Kotlin side where the way now is of another kind for it.
fn changing<T>(shared: &Shared, change: impl FnOnce(&mut Ladder) -> T) -> T {
    let (out, changed) = {
        let mut ladder = lock(&shared.resolver.ladder);
        let before = std::mem::discriminant(&ladder.now());
        let out = change(&mut ladder);
        (out, before != std::mem::discriminant(&ladder.now()))
    };
    if changed {
        shared.platform.dns_changed();
    }
    out
}

/// A name of the internet, `name`, had no answer by the encrypted ways of `config`, and strict keeps it from the network's
/// resolver. That names have no answer is told only where no way is left that would give one ([`way_left`]), or where one is
/// and yet names of several domains in a row had none ([`Ladder::missed`]): a name whose own servers answer nobody fails
/// alone. Until 2026-12-26 each such name said so of all of them, and a page that asked one again and again had the screen
/// say it for as long as no other app's name was asked.
fn unanswered(shared: &Shared, config: &Arc<DnsConfig>, name: &str) {
    let left = way_left(shared, config);
    let domain = shared.resolver.domain(name);
    told(shared, config, |ladder| {
        if !left || ladder.missed(domain) {
            ladder.failing(shared.resolver.now());
        }
    });
}

/// Whether a way of `config` is left that answers: one that nothing holds, nor is it on trial, whose target's key is here,
/// and whose last own question ([`ask_own`]) had an answer or is under way; of the ways below the user's own resolver and the
/// direct pairs, which a lookup may end before it comes to, only one that has answered on this network.
fn way_left(shared: &Shared, config: &DnsConfig) -> bool {
    let below = shared.resolver.below(config);
    let mut steps = config.setup(shared.chain().is_some(), below).steps();
    // The keys' lock and the ladder's one after the other, never one within the other.
    steps.retain(|step| has_key(shared, config, *step));
    let ladder = lock(&shared.resolver.ladder);
    let own = lock(&shared.resolver.own);
    let own_failed = |step: Step| {
        let mut own = own.iter();
        own.any(|own| {
            own.step == step
                && own.epoch == ladder.epoch()
                && own
                    .failed
                    .is_some_and(|(_, at)| !ladder.heard_since(step, at))
        })
    };
    steps.into_iter().any(|step| {
        let first = matches!(step, Step::Choice | Step::Pair(_));
        ladder.unheld(step) && (first || ladder.has_answered(step)) && !own_failed(step)
    })
}

/// Keeps `answer`, which `step` gave, in `cache`, unless the setting in force lets no name be asked by it any more
/// ([`Resolver::allows`]): then the answer was on its way when "Only Oblivious `DoH`" came on, which forgets those kept before.
/// `None` for one that no step of the ladder gave.
///
/// Decided with the cache's lock held: [`Resolver::set`] has changed the setting before it clears the cache.
pub(super) fn keep(shared: &Shared, cache: &Mutex<DnsCache>, step: Option<Step>, answer: &[u8]) {
    let mut cache = lock(cache);
    if step.is_none_or(|step| shared.resolver.allows(step)) {
        cache.insert(answer, shared.clock.since_boot());
    }
}

/// Whether the setting in force lets a name of the internet go to the network's resolver: strict may have been turned on since
/// the lookup began, up to [`LOOKUP_DEADLINE`] ago.
fn plain_allowed(shared: &Shared) -> bool {
    shared.resolver.config().is_some_and(|now| !now.strict)
}

/// The answer to a direct app's `query` to the network part's DNS address, made the app's: over TCP (`tcp`) whole, over
/// UDP cut to what the app takes. `None` only for bytes too short to be a query with an ID.
///
/// Tracker blocking decides first, before the cache and its stale window, for every record type (W8, part 3a;
/// ADR 0053, decision 3): a question a row blocks for the app `uid` gets "no data" kept for no time and asks no
/// one; an answer whose CNAME chain a row blocks for it gets the same in its place.
pub(super) async fn answer(
    shared: &Arc<Shared>,
    query: &[u8],
    tcp: bool,
    uid: Option<u32>,
) -> Option<Vec<u8>> {
    let Some(asked) = hygiene::read(query) else {
        return crate::answers::failure(query);
    };
    if let Some(blocked) = shared.lookup_blocked(uid, query) {
        return Some(blocked);
    }
    let limit = (!tcp).then(|| asked.udp_limit());
    let mine = |upstream: &[u8]| {
        let mut out = asked.answer(upstream, limit)?;
        if shared.uncached_answers.load(Ordering::Relaxed) {
            crate::dns::uncache(&mut out);
        }
        shared.answer_blocked(uid, query, &mut out);
        Some(out)
    };
    let Some(config) = shared.resolver.config() else {
        return asked.failure();
    };
    let r = &shared.resolver;
    if is_local(&asked.name) {
        Counters::add(&r.counts.local);
        return match network(shared, &asked).await {
            Some(answer) => {
                shared.learn(&answer, None);
                mine(&answer)
            }
            None => asked.failure(),
        };
    }
    // A name under a search domain: the network's own only when the internet does not know it, so an encrypted
    // NXDOMAIN for it is never served from the cache.
    let searched = r.searched(&asked.name);
    let unknown =
        |answer: &Vec<u8>| searched && answer.get(3).is_some_and(|flags| flags & 0x0f == NXDOMAIN);
    let now = shared.clock.since_boot();
    let key = asked.as_query();
    let kept = lock(&r.cache).answer(&key, now).filter(|a| !unknown(a));
    if let Some(kept) = kept {
        Counters::add(&r.counts.cached);
        return mine(&kept);
    }
    let stale = lock(&r.cache).stale(&key, now).filter(|a| !unknown(a));
    if let Some(stale) = stale {
        Counters::add(&r.counts.stale);
        // One renewal per question at a time (W8's fix round, the security review's nit).
        let question = key.get(4..).unwrap_or_default().to_vec();
        let first = {
            let mut renewing = lock(&r.renewing);
            let first = !renewing.contains(&question);
            if first {
                renewing.push(question.clone());
            }
            first
        };
        if first {
            let (keeper, config, again) = (Arc::clone(shared), Arc::clone(&config), asked.clone());
            super::spawn_task(async move {
                if let Some((fresh, step)) = by_the_ways(&keeper, &config, &again, uid).await {
                    keeper.learn(&fresh, None);
                    keep(&keeper, &keeper.resolver.cache, step, &fresh);
                }
                lock(&keeper.resolver.renewing).retain(|q| *q != question);
            });
        }
        return mine(&stale);
    }
    if let Some((upstream, step)) = by_the_ways(shared, &config, &asked, uid).await {
        if unknown(&upstream) {
            Counters::add(&r.counts.local);
            if let Some(answer) = network(shared, &asked).await {
                shared.learn(&answer, None);
                return mine(&answer);
            }
            return mine(&upstream);
        }
        shared.learn(&upstream, None);
        keep(shared, &r.cache, step, &upstream);
        return mine(&upstream);
    }
    if config.strict || !plain_allowed(shared) {
        unanswered(shared, &config, &asked.name);
        Counters::add(&r.counts.failed);
        return asked.failure();
    }
    told(shared, &config, |l| l.fell_back(r.now()));
    if let Some(answer) = network(shared, &asked).await {
        Counters::add(&r.counts.network);
        shared.learn(&answer, None);
        mine(&answer)
    } else {
        Counters::add(&r.counts.failed);
        asked.failure()
    }
}

/// An answer, and the ladder's step that gave it; `None` for one of the tunnel, of the network's resolver or of the tool's path
/// while the encrypted resolver is not set.
type Given = (Vec<u8>, Option<Step>);

/// The encrypted ways' answer to a lookup of the app `uid` that goes directly ([`answer`]).
///
/// The tool's own lookup never goes through the tool: it may be of the server that the tool is to connect to, which it then
/// cannot carry, and the time spent on it took the name to the network's resolver in plain. One that Android names no app
/// for, as each on Android 10, may be the tool's own: it goes as where the tool has apps ([`answer_of_no_app`]), waiting for
/// the pairs through the tool for a time only, and with the tool's own path beside the ladder after [`TOOL_AFTER`]. Without
/// that path a tool that works is never asked where the direct pairs take their whole time.
async fn by_the_ways(
    shared: &Arc<Shared>,
    config: &Arc<DnsConfig>,
    asked: &Asked,
    uid: Option<u32>,
) -> Option<Given> {
    let tool_pairs = match shared.chain() {
        Some(chain) if uid == Some(AID_DNS) => {
            let rungs = vec![
                (Duration::ZERO, Rung::Encrypted(Arc::clone(config), true)),
                (TOOL_AFTER, Rung::Tool(chain)),
            ];
            return race(shared, asked, rungs).await.map(|(given, _)| given);
        }
        Some(chain) if uid != Some(chain.tool) => ToolPairs::InTurn,
        _ => ToolPairs::No,
    };
    resolve_with(shared, config, asked, None, tool_pairs)
        .await
        .map(|(answer, step)| (answer, Some(step)))
}

/// A rung of ADR 0058's decisions 3 and 4, in its order.
enum Rung {
    /// Through the default tunnel of this number, to its configuration's DNS server (decision 3).
    Tunnel(u32),
    /// The network part's encrypted ways, directly, and in the ladder's order the pairs through the tool, where one was
    /// given (`true`): for [`TOOL_TIME`], and never for a name the tool's own flows connected to.
    Encrypted(Arc<DnsConfig>, bool),
    /// The tool's path, as a chained app's questions other than A and AAAA go (ADR 0038), with the real answer.
    Tool(Arc<Chain>),
    /// The network's resolver in plain, outside strict, for a name the tool's own flows connected to in this run (the
    /// maintainer's word of 2026-12-09).
    Plain,
}

impl Rung {
    /// The rung's answer to `asked`, the resolver's (ID 0 or any), or `None`. The tool's answer counts only while the
    /// chain still goes through that tool, and the plain rung asks only while what let it in at the query's start
    /// still holds when its turn comes: strict off, the name still the tool's, no app held (the review of 2026-12-09,
    /// minor 3).
    async fn ask(self, shared: Arc<Shared>, asked: Asked) -> Option<Given> {
        match self {
            // Decided before "Only Oblivious `DoH`" came on: the tunnel's server sees the phone's address too.
            Self::Tunnel(_) if shared.resolver.only_odoh() => None,
            Self::Tunnel(t) => Some((through_tunnel(&shared, t, &asked).await?, None)),
            Self::Encrypted(config, tool) => {
                let by_tool = if tool {
                    ToolPairs::of_no_app(&shared, &asked.name)
                } else {
                    ToolPairs::No
                };
                resolve_with(&shared, &config, &asked, None, by_tool)
                    .await
                    .map(|(answer, step)| (answer, Some(step)))
            }
            Self::Tool(chain) => {
                let given = super::lookups::real_answer(&shared, &chain, &asked).await?;
                shared
                    .chain()
                    .is_some_and(|now| now.same_tool(&chain))
                    .then_some(given)
            }
            Self::Plain => {
                let strict = shared.resolver.config().is_some_and(|config| config.strict);
                if strict
                    || shared.tunnels.holds_every_app()
                    || !shared.tool_connected_to(&asked.name)
                {
                    return None;
                }
                Some((network(&shared, &asked).await?, None))
            }
        }
    }
}

/// How long the engine waits for its own query through a tunnel (decision 3): within the lookup's deadline.
const TUNNEL_WAIT: Duration = LOOKUP_DEADLINE;

/// The answer to `asked` from the DNS server of the tunnel `t`'s configuration, asked through the tunnel by the engine
/// itself (ADR 0058, decision 3), under a random ID. The tunnel's task starts if it does not run. `None` when it gives
/// none in time.
pub(super) async fn through_tunnel(shared: &Arc<Shared>, t: u32, asked: &Asked) -> Option<Vec<u8>> {
    /// The query's place in the tunnel's table, given back with the wait, whether the answer came or the lookup gave up.
    struct Asking<'a>(&'a Shared, super::tunnels::BackKey);
    impl Drop for Asking<'_> {
        fn drop(&mut self) {
            self.0.tunnels.forget_ask(self.1);
        }
    }
    let mut query = asked.upstream(false);
    getrandom::fill(query.get_mut(..2)?).ok()?;
    let (answer, key, start) = shared.tunnels.ask_dns(shared, t, &query)?;
    let _asking = Asking(shared, key);
    if let Some(t) = start {
        super::tunnels::start_task(shared, t);
    }
    let answer = tokio::time::timeout(TUNNEL_WAIT, answer).await.ok()?.ok()?;
    asked.answer(&answer, None).map(|_| answer)
}

/// Runs decision 4's rungs, each with its time after the start: the first at once, each next one once its time has come
/// or every rung started has failed, until one answers, within [`LOOKUP_DEADLINE`] in all, below the five seconds
/// after which Android asks again. The answer, and its rung's place.
async fn race(
    shared: &Arc<Shared>,
    asked: &Asked,
    rungs: Vec<(Duration, Rung)>,
) -> Option<(Given, usize)> {
    let start = tokio::time::Instant::now();
    let deadline = start + LOOKUP_DEADLINE;
    let mut rungs = rungs.into_iter().enumerate().peekable();
    let mut running = JoinSet::new();
    loop {
        while let Some((_, (after, _))) = rungs.peek() {
            if !running.is_empty() && tokio::time::Instant::now() < start + *after {
                break;
            }
            let Some((i, (_, rung))) = rungs.next() else {
                break;
            };
            let (shared, asked) = (Arc::clone(shared), asked.clone());
            running.spawn(async move { (i, rung.ask(shared, asked).await) });
        }
        if running.is_empty() {
            return None;
        }
        let next = rungs
            .peek()
            .map_or(deadline, |(_, (after, _))| (start + *after).min(deadline));
        tokio::select! {
            biased;
            () = tokio::time::sleep_until(deadline) => return None,
            Some(done) = running.join_next() => {
                if let Ok((i, Some(given))) = done {
                    return Some((given, i));
                }
            }
            () = tokio::time::sleep_until(next) => {}
        }
    }
}

/// The answer to a lookup Android names no app for, `query`, by its `way` (ADR 0058), made the app's as [`answer`] makes
/// it. Through the default tunnel (decision 3): by the configuration's DNS server, asked by the engine itself, or from
/// the tunnel's own answers. By the encrypted way (decision 4): by the network part's encrypted ways directly, the pairs
/// through the tool among them where one is on, before the ways whose operator sees address and name; after
/// [`TOOL_AFTER`] with no answer, or once they failed, also by the tool's path, if one; and last, outside strict, for a
/// name the tool's own flows connected to in this run, by the network's resolver in plain, once neither answered
/// ([`PLAIN_AFTER`]). Every other name never goes in plain. Either way, local names, and a name under the network's
/// search domains that the tunnel's server or the internet does not know, go to the network's resolver as a direct
/// app's do (decision 6). Tracker blocking decides first, as for a lookup of no app (ADR 0053, 5 b), by the `uid` that Android
/// named: its resolver's, or none. `None` only for bytes too short to be a query with an ID.
pub(super) async fn answer_of_no_app(
    shared: &Arc<Shared>,
    query: &[u8],
    tcp: bool,
    (uid, way): (Option<u32>, &LookupRoute),
) -> Option<Vec<u8>> {
    let Some(asked) = hygiene::read(query) else {
        return crate::answers::failure(query);
    };
    if let Some(blocked) = shared.lookup_blocked(uid, query) {
        return Some(blocked);
    }
    let limit = (!tcp).then(|| asked.udp_limit());
    let mine = |upstream: &[u8]| {
        let mut out = asked.answer(upstream, limit)?;
        if shared.uncached_answers.load(Ordering::Relaxed) {
            crate::dns::uncache(&mut out);
        }
        shared.answer_blocked(uid, query, &mut out);
        Some(out)
    };
    let r = &shared.resolver;
    let config = r.config();
    if is_local(&asked.name) {
        Counters::add(&r.counts.local);
        return match network(shared, &asked).await {
            Some(answer) => {
                shared.learn(&answer, None);
                mine(&answer)
            }
            None => asked.failure(),
        };
    }
    let searched = r.searched(&asked.name);
    let unknown =
        |answer: &Vec<u8>| searched && answer.get(3).is_some_and(|flags| flags & 0x0f == NXDOMAIN);
    let now = shared.clock.since_boot();
    let key = asked.as_query();
    if let Some(kept) = kept_for(shared, way, &key, now).filter(|a| !unknown(a)) {
        Counters::add(&r.counts.cached);
        return mine(&kept);
    }
    let rungs = rungs_for(shared, way, config.as_ref(), &asked.name);
    let kinds: Vec<u8> = rungs
        .iter()
        .map(|(_, rung)| match rung {
            Rung::Encrypted(..) => 0,
            Rung::Tool(_) => 1,
            Rung::Plain => 2,
            Rung::Tunnel(_) => 3,
        })
        .collect();
    let answered = race(shared, &asked, rungs).await;
    // Every app held meanwhile: held too (decision 1).
    let Some(((upstream, step), i)) = answered.filter(|_| !shared.tunnels.holds_every_app()) else {
        Counters::add(&r.counts.unnamed_failed);
        Counters::add(&r.counts.failed);
        if let Some(config) = config.filter(|c| c.strict) {
            unanswered(shared, &config, &asked.name);
        }
        return asked.failure();
    };
    let kind = kinds.get(i).copied().unwrap_or(0);
    if kind != 2 && unknown(&upstream) {
        Counters::add(&r.counts.local);
        if let Some(answer) = network(shared, &asked).await {
            shared.learn(&answer, None);
            return mine(&answer);
        }
        return mine(&upstream);
    }
    shared.learn(&upstream, None);
    match kind {
        0 => {
            Counters::add(&r.counts.unnamed_encrypted);
            keep(shared, &r.cache, step, &upstream);
        }
        1 => {
            Counters::add(&r.counts.unnamed_tool);
            keep(shared, &shared.tool_answers, step, &upstream);
        }
        3 => Counters::add(&r.counts.unnamed_tunnel),
        _ => {
            Counters::add(&r.counts.unnamed_plain);
            Counters::add(&r.counts.network);
        }
    }
    mine(&upstream)
}

/// The answer kept for `key`'s question on the way `way`: the tunnel's own; else the encrypted ways', as a direct app's
/// are served, then the tool's path's. Each cache's lock is taken alone, one after the other (the review of 2026-12-09,
/// nit 10).
fn kept_for(shared: &Shared, way: &LookupRoute, key: &[u8], now: Duration) -> Option<Vec<u8>> {
    if let LookupRoute::Tunnel(t) = way {
        return shared.tunnels.cached_answer(*t, key, now);
    }
    let encrypted = lock(&shared.resolver.cache).answer(key, now);
    encrypted.or_else(|| lock(&shared.tool_answers).answer(key, now))
}

/// The rungs of a lookup of `name` on the way `way`, each with its time after the start: the default tunnel alone
/// (decision 3); or the encrypted ways at once, the tool's path after [`TOOL_AFTER`], and, outside strict, for a name the
/// tool's own flows connected to, the network's resolver after [`PLAIN_AFTER`] (decision 4).
fn rungs_for(
    shared: &Shared,
    way: &LookupRoute,
    config: Option<&Arc<DnsConfig>>,
    name: &str,
) -> Vec<(Duration, Rung)> {
    let mut rungs = Vec::new();
    match way {
        LookupRoute::Tunnel(t) => rungs.push((Duration::ZERO, Rung::Tunnel(*t))),
        LookupRoute::Encrypted(tool) => {
            if let Some(config) = config {
                let rung = Rung::Encrypted(Arc::clone(config), tool.is_some());
                rungs.push((Duration::ZERO, rung));
            }
            if let Some(tool) = tool {
                rungs.push((TOOL_AFTER, Rung::Tool(Arc::clone(tool))));
            }
            if !config.is_some_and(|c| c.strict) && shared.tool_connected_to(name) {
                rungs.push((PLAIN_AFTER, Rung::Plain));
            }
        }
        LookupRoute::Route(_) => {}
    }
    rungs
}

/// DNS's response code for a name that does not exist (RFC 1035 4.1.1).
const NXDOMAIN: u8 = 3;

/// The counters' one operation.
struct Counters;

impl Counters {
    fn add(counter: &AtomicU64) {
        counter.fetch_add(1, Ordering::Relaxed);
    }
}

/// Asks the encrypted ways for `asked` by the ladder, directly or (with `tool`) every step through the user's
/// tool: the resolver's answer (ID 0) and the step that gave it, or `None` when none answered by the deadline.
/// The two pairs of ODoH are hedged: the second is asked [`HEDGE`] after the first, unless the first failed
/// sooner. Direct pairs that have not answered within [`PAIRS_TIME`] have the next step of the ladder's order asked beside
/// them. Steps on trial (their hold has ended, and they have not answered since) that have not answered within
/// [`TRIAL`] give way to the first way below that is known to answer, or that has not failed where a second rung has, if
/// any ([`Ladder::overdue`]). Any other step is asked once the one before it failed. Directly, the ladder
/// holds the pairs through the tool while a chain is on.
///
/// A name that has no answer by a step holds nothing by itself: after [`OWN_AFTER`], and by a step on trial at once, the engine
/// asks a question of its own there, and the step is held where that one has none either ([`ask_own`]).
async fn resolve(
    shared: &Arc<Shared>,
    config: &Arc<DnsConfig>,
    asked: &Asked,
    tool: Option<&Arc<Chain>>,
) -> Option<(Vec<u8>, Step)> {
    let by_tool = if shared.chain().is_some() {
        ToolPairs::InTurn
    } else {
        ToolPairs::No
    };
    resolve_with(shared, config, asked, tool, by_tool).await
}

/// The pairs through the user's tool in the direct ladder of one lookup.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum ToolPairs {
    /// None: no tool is on, or the tool's own UID asks.
    No,
    /// None: Android names no app for the lookup, and its name is one that the tool's own flows connected to
    /// ([`Ladder::overdue_for_the_tool`]).
    Own,
    /// In their turn, waited for as any step: the lookup of an app that is not the tool.
    InTurn,
    /// In their turn, for [`TOOL_TIME`] together: a lookup Android names no app for (ADR 0058, decision 4).
    ForATime,
}

impl ToolPairs {
    /// Of a lookup of `name` that Android names no app for, while a tool is on: none where the tool's own flows connected
    /// to that name, so that the tool finds its server again without waiting for itself.
    fn of_no_app(shared: &Shared, name: &str) -> Self {
        if shared.tool_connected_to(name) {
            Self::Own
        } else {
            Self::ForATime
        }
    }
}

/// The steps of a lookup, those of them on trial, and the ladder's epoch. Through the tool (`by_tool`): every step, in order,
/// none held (the tool's network is not the network beneath), and nothing recorded. Directly, the ladder's epoch with its
/// plan: what each step gives is recorded only while the network is the one it was planned on ([`Ladder::epoch`]), and while
/// `config` is still the resolver's ([`current`]).
fn planned(
    shared: &Shared,
    config: &DnsConfig,
    by_tool: bool,
    tool_pairs: ToolPairs,
) -> (Vec<Step>, Vec<Step>, Option<u64>) {
    let below = shared.resolver.below(config);
    if by_tool {
        let steps = config.setup(false, below).steps_through_tool();
        return (steps, Vec::new(), None);
    }
    let by_tool = matches!(tool_pairs, ToolPairs::InTurn | ToolPairs::ForATime);
    let setup = config.setup(by_tool, below);
    let ladder = lock(&shared.resolver.ladder);
    let now = shared.resolver.now();
    let plan = ladder.plan(&setup, now);
    let mut trial = plan.clone();
    trial.retain(|step| ladder.on_trial(*step, now));
    (plan, trial, Some(ladder.epoch()))
}

/// [`resolve`], with the pairs through the tool in the direct ladder as `tool_pairs` says.
async fn resolve_with(
    shared: &Arc<Shared>,
    config: &Arc<DnsConfig>,
    asked: &Asked,
    tool: Option<&Arc<Chain>>,
    tool_pairs: ToolPairs,
) -> Option<(Vec<u8>, Step)> {
    let (mut plan, trial, epoch) = planned(shared, config, tool.is_some(), tool_pairs);
    let through = tool.map(|chain| Through {
        proxy: chain.proxy,
        credentials: chain.credentials.clone(),
        tool: chain.tool,
    });
    let deadline = tokio::time::sleep(if tool.is_some() {
        TOOL_DEADLINE
    } else {
        LOOKUP_DEADLINE
    });
    tokio::pin!(deadline);
    let mut attempts = Attempts::default();
    if tool_pairs == ToolPairs::ForATime {
        attempts.tool_from = Some(tokio::time::Instant::now());
    }
    let mut next = 0;
    let start = |attempts: &mut Attempts, step: Step, beside: bool| {
        let (shared, config, asked) = (Arc::clone(shared), Arc::clone(config), asked.clone());
        let turn = Turn {
            through: through.clone(),
            beside,
            on_trial: trial.contains(&step),
            epoch,
        };
        attempts.begins(step, turn.on_trial, shared.resolver.now());
        attempts.running.spawn(async move {
            let got = take_turn(&shared, &config, step, &asked, turn).await;
            (step, got)
        });
    };
    loop {
        hold_a_silent_tool(shared, config, epoch, &mut attempts);
        while next < plan.len() && !attempts.waited_for() {
            // A pair through a tool that had no more time: unheld, it has its turn in the next lookup.
            if attempts.tool_over() && matches!(plan[next], Step::PairThroughTool(_)) {
                next += 1;
                continue;
            }
            start(&mut attempts, plan[next], false);
            next += 1;
        }
        if attempts.running.is_empty() {
            return None;
        }
        let hedgeable = next < plan.len()
            && matches!(plan[next - 1], Step::Pair(_))
            && matches!(plan[next], Step::Pair(_))
            && attempts.running.len() == 1;
        let more = next < plan.len();
        let by_tool = more && matches!(plan[next], Step::PairThroughTool(_));
        let hedge = beside(
            shared,
            config,
            hedgeable.then(|| plan[next - 1]),
            attempts.tool_second().filter(|_| by_tool),
        );
        let overdue = until(attempts.overdue().filter(|_| more));
        let pairs_over = until(attempts.pairs_end().filter(|_| more));
        let tool_over = until(attempts.tool_end().filter(|_| more));
        tokio::select! {
            () = &mut deadline => {
                // What the deadline cuts off runs on and is held once it fails ([`Attempts`]): until 2026-12-23 it never
                // was, and the next try waited it out again (CI run 51251202579).
                return None;
            }
            () = hedge => {
                start(&mut attempts, plan[next], true);
                next += 1;
            }
            // What has no time left is seen at the loop's head.
            () = pairs_over => {}
            () = tool_over => {}
            () = overdue => {
                let known = goes_on(shared, config, epoch, (&attempts, &plan[next..]), tool_pairs);
                if let Some(known) = known {
                    plan[next..=next + known].rotate_right(1);
                    start(&mut attempts, plan[next], false);
                    next += 1;
                } else {
                    // No way below is worth going on to: the steps on trial are waited for.
                    attempts.overdue = None;
                }
            }
            Some(done) = attempts.running.join_next() => {
                let Ok((step, got)) = done else { continue };
                attempts.under_way.retain(|(s, ..)| *s != step);
                attempts.on_trial.retain(|s| *s != step);
                if let Ok(answer) = got {
                    attempts.answered = true;
                    answered(shared, config, epoch, step);
                    return Some((answer, step));
                }
            }
        }
    }
}

/// The place in `rest`, what is left of a lookup's plan, of the way that it goes on to without the steps on trial, which are
/// held again; `None` where it waits for them ([`Ladder::overdue`]).
fn goes_on(
    shared: &Shared,
    config: &Arc<DnsConfig>,
    epoch: Option<u64>,
    (attempts, rest): (&Attempts, &[Step]),
    tool_pairs: ToolPairs,
) -> Option<usize> {
    let (asked, now) = (&attempts.on_trial, shared.resolver.now());
    let known = learn(shared, config, epoch, |ladder| {
        if tool_pairs == ToolPairs::Own {
            ladder.overdue_for_the_tool(asked, rest, now)
        } else {
            ladder.overdue(asked, rest, now)
        }
    });
    known.flatten()
}

/// A step's turn in a lookup.
struct Turn {
    /// The user's tool, for a lookup that goes through it alone.
    through: Option<Through>,
    /// Beside a pair that has not answered yet ([`attempt`]).
    beside: bool,
    /// Its hold has ended, and it has not answered since.
    on_trial: bool,
    /// The ladder's, as the lookup was planned; none for one that records nothing ([`planned`]).
    epoch: Option<u64>,
}

/// Asks `asked` by `step`, and tells the ladder what that says of the step. A name that has no answer there says nothing of it
/// alone: the engine asks its own question beside it, or once the name had an error for an answer, and only where both have none
/// is the step held ([`ask_own`]). A name that is dropped before its end, since another pair answered first, says nothing, and
/// the question beside it then holds nothing for its silence either: on a slow network its time can be too short for a way that
/// answers names in their three seconds.
async fn take_turn(
    shared: &Arc<Shared>,
    config: &Arc<DnsConfig>,
    step: Step,
    asked: &Asked,
    turn: Turn,
) -> Result<Vec<u8>, Failure> {
    let began = shared.resolver.now();
    let epoch = turn.epoch;
    let got = {
        let asking = attempt(
            shared,
            config,
            step,
            asked,
            turn.through,
            turn.beside,
            false,
        );
        let mut asking = std::pin::pin!(asking);
        tokio::select! {
            biased;
            got = &mut asking => got,
            () = silent(shared, config, step, turn.on_trial) => {
                ask_own(shared, config, step, epoch, Why::Name { silent: false });
                asking.await
            }
        }
    };
    let unsettled = learn(shared, config, epoch, |ladder| {
        match &got {
            Ok(_) => heard(shared, ladder, step),
            Err(Failure::Timeout | Failure::Answerless) => {
                return !settled(shared, ladder, step, began);
            }
            Err(failure) => ladder.failed(step, *failure, shared.resolver.now()),
        }
        false
    });
    if unsettled == Some(true) {
        ask_own(shared, config, step, epoch, Why::Name { silent: true });
    }
    got
}

/// `step` answered something ([`Ladder::heard`]). Not where the setting lets it be asked no more, as after a pause of "Only
/// Oblivious `DoH`": what a way answers that no name goes by says nothing of whether names have an answer.
fn heard(shared: &Shared, ladder: &mut Ladder, step: Step) {
    if shared.resolver.allows(step) {
        ladder.heard(step, shared.resolver.now());
    }
}

/// A name asked by `step` at `began` had no answer to its end. Whether nothing is left to ask: the step is held, or has answered
/// something since; or the engine's own question there had no answer either in the name's time, and the step is held now; or it
/// is under way, and is told of the name.
fn settled(shared: &Shared, ladder: &mut Ladder, step: Step, began: Duration) -> bool {
    let now = shared.resolver.now();
    if !ladder.open(step, now) || ladder.heard_since(step, began) {
        return true;
    }
    let epoch = ladder.epoch();
    let mut own = lock(&shared.resolver.own);
    let Some(own) = own.iter_mut().find(|o| o.step == step && o.epoch == epoch) else {
        return false;
    };
    own.silent = true;
    match own.failed {
        Some((failure, at)) if at >= began => {
            ladder.failed(step, failure, now);
            true
        }
        _ => own.under_way,
    }
}

/// Waits until a name asked by `step` has had no answer for [`OWN_AFTER`], from when its exchange was handed over, which is
/// once its target's key is here; for a step `on_trial`, until then alone.
async fn silent(shared: &Shared, config: &DnsConfig, step: Step, on_trial: bool) {
    let mut news = shared.resolver.key_news.subscribe();
    while !has_key(shared, config, step) {
        if news.changed().await.is_err() {
            return std::future::pending().await;
        }
    }
    if !on_trial {
        tokio::time::sleep(OWN_AFTER).await;
    }
}

/// The engine's own question: the root's name servers (`.` NS), which every resolver holds, and which says nothing of the user
/// or of any app.
const OWN_QUESTION: [u8; 28] = [
    0, 0, 1, 0, 0, 1, 0, 0, 0, 0, 0, 1, 0, 0, 2, 0, 1, 0, 0, 41, 0x04, 0xd0, 0, 0, 0, 0, 0, 0,
];

/// Why the engine asks its own question ([`ask_own`]).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum Why {
    /// A name has no answer by the way: none yet, or none to its end either (`silent`).
    Name { silent: bool },
    /// Names are out ([`ask_while_out`]). Where it was said since names of several domains had none though a way was left
    /// ([`Ladder::answers_no_name`]), that is `of_before`: none is left since.
    Out { of_before: bool },
}

/// Asks the engine's own question by `step`, where a name has no answer there, once at a time: whether it is the name that
/// nobody answers, or the way. Its answer frees the step, a late one too. That it has none, or an error for one, holds the step
/// once a name beside it had none to its end either (`silent`: one has already), unless the step has answered something since the
/// question began; so nothing is held for silence that was not held for the name's alone until 2026-12-25. A connection refused
/// or reset holds at once, as a name's does. Apart from any lookup, which does not wait for it. Nothing for a pair without its
/// target's key, which no name was asked by, nor for a lookup through the tool alone, which has no `epoch` and records nothing.
///
/// Asked while names are out ([`Why::Out`]) it has no name beside it: its answer frees the pair as any does, and however it
/// fails nothing is held for it, unless a name asked by the same pair meanwhile had none to its end either. The key of the
/// pair's target is then fetched for it, as for a name.
fn ask_own(
    shared: &Arc<Shared>,
    config: &Arc<DnsConfig>,
    step: Step,
    epoch: Option<u64>,
    why: Why,
) {
    let (Some(epoch), Some(question)) = (epoch, hygiene::read(&OWN_QUESTION)) else {
        return;
    };
    let of_a_name = matches!(why, Why::Name { .. });
    if of_a_name && !has_key(shared, config, step) {
        return;
    }
    let silent = why == Why::Name { silent: true };
    let of_this = move |own: &Own| own.step == step && own.epoch == epoch;
    {
        let mut own = lock(&shared.resolver.own);
        if let Some(own) = own.iter_mut().find(|o| of_this(o) && o.under_way) {
            own.silent |= silent;
            return;
        }
        own.retain(|o| o.step != step);
        own.push(Own {
            step,
            epoch,
            under_way: true,
            silent,
            failed: None,
        });
    }
    let (shared, config) = (Arc::clone(shared), Arc::clone(config));
    super::spawn_task(async move {
        let r = &shared.resolver;
        let began = r.now();
        let says = |got: Result<Vec<u8>, Failure>| {
            learn(&shared, &config, Some(epoch), |ladder| match got {
                Ok(_) => {
                    if why == (Why::Out { of_before: true }) {
                        ladder.forget_missed();
                    }
                    heard(&shared, ladder, step);
                }
                Err(failure)
                    if !of_a_name || matches!(failure, Failure::Timeout | Failure::Answerless) =>
                {
                    if ladder.heard_since(step, began) {
                        return;
                    }
                    let mut own = lock(&shared.resolver.own);
                    if let Some(own) = own.iter_mut().find(|o| of_this(o)) {
                        own.failed = Some((failure, r.now()));
                        if own.silent {
                            ladder.failed(step, failure, r.now());
                        }
                    }
                }
                Err(failure) => ladder.failed(step, failure, r.now()),
            });
        };
        let asked = attempt(&shared, &config, step, &question, None, false, true);
        let mut asked = std::pin::pin!(asked);
        let got = if let Ok(got) = tokio::time::timeout(OWN_WAIT, &mut asked).await {
            got
        } else {
            says(Err(Failure::Timeout));
            asked.await
        };
        says(got);
        let mut own = lock(&shared.resolver.own);
        if let Some(own) = own.iter_mut().find(|o| of_this(o)) {
            own.under_way = false;
        }
    });
}

/// Asks a pair the engine's own question while names are out ("Only Oblivious `DoH`" is on, not paused, and names have no
/// answer): under Android's Private DNS set to a provider hardly anyone but Android asks for a name here, and Android waits up
/// to ten minutes between its tries, so that apps would stay without names for as long after the relays answer again. How
/// often, and on what phone, is the network part's to say (`OnlyOdoh.askInMs`): each call asks once at the most.
///
/// By the pairs in turn, directly and through the user's tool, held or not, but none that is being asked by a lookup already,
/// which says as much, nor one whose target's key is missing and not to be fetched yet. Its answer frees the pair, and that
/// names have no answer is then said no more, which the network part has Android look at. It is no name's answer: the way now
/// is unknown, and a pause goes on. Where names are said to have none though a way is left that answers this question
/// ([`Ladder::answers_no_name`]), nothing is asked: its answer would say nothing new.
pub(super) fn ask_while_out(shared: &Arc<Shared>) {
    let r = &shared.resolver;
    let Some(config) = r.config().filter(|now| !r.below(now)) else {
        return;
    };
    let left = way_left(shared, &config);
    let (epoch, of_before) = {
        let ladder = lock(&r.ladder);
        let answers_no_name = ladder.answers_no_name();
        if !matches!(ladder.now(), Now::Failing(_)) || (left && answers_no_name) {
            return;
        }
        (ladder.epoch(), answers_no_name)
    };
    let steps = config.setup(shared.chain().is_some(), false).steps();
    let turn = r.asked_itself.load(Ordering::Relaxed) % steps.len().max(1);
    let mut in_turn = steps.iter().cycle().skip(turn).take(steps.len());
    let asking = lock(&r.asking).clone();
    let may = |step: &&Step| !asking.contains(step) && key_may_come(shared, &config, **step);
    let Some(&step) = in_turn.find(may) else {
        return;
    };
    r.asked_itself.fetch_add(1, Ordering::Relaxed);
    ask_own(shared, &config, step, Some(epoch), Why::Out { of_before });
}

/// The pairs through the tool that said nothing in their time ([`Attempts::silent_tool`]) are held now, not when they fail,
/// seconds later: until then each new lookup would wait for the tool again. One that still waits for its target's key was not
/// asked, which says nothing of the tool, and one that answered something since it was asked is not silent.
fn hold_a_silent_tool(
    shared: &Shared,
    config: &Arc<DnsConfig>,
    epoch: Option<u64>,
    attempts: &mut Attempts,
) {
    let mut silent = attempts.silent_tool();
    silent.retain(|(step, _)| has_key(shared, config, *step));
    for (step, asked) in silent {
        learn(shared, config, epoch, |ladder| {
            if !ladder.heard_since(step, asked) {
                ladder.failed(step, Failure::Timeout, shared.resolver.now());
            }
        });
    }
}

/// Waits until `at`, for ever without it.
async fn until(at: Option<tokio::time::Instant>) {
    match at {
        Some(at) => tokio::time::sleep_until(at).await,
        None => std::future::pending().await,
    }
}

/// Waits until the next pair is to be asked beside the one before it: beside the direct pair `first` ([`hedge_after`]), or
/// at `by_tool` beside one through the tool; for ever where neither is.
async fn beside(
    shared: &Shared,
    config: &DnsConfig,
    first: Option<Step>,
    by_tool: Option<tokio::time::Instant>,
) {
    match first {
        Some(first) => hedge_after(shared, config, first).await,
        None => until(by_tool).await,
    }
}

/// Waits until the second pair is to be asked beside `first`: [`HEDGE`] after the first is asked, which is once its
/// target's key is here, or [`KEY_HEDGE`] without the key.
async fn hedge_after(shared: &Shared, config: &DnsConfig, first: Step) {
    if let Step::Pair(i) = first
        && let Some(&(_, target)) = config.pairs.get(i)
    {
        let r = &shared.resolver;
        let mut news = r.key_news.subscribe();
        let here = async {
            while !lock(&r.keys).has(target) {
                if news.changed().await.is_err() {
                    return;
                }
            }
        };
        if tokio::time::timeout(KEY_HEDGE, here).await.is_err() {
            return;
        }
    }
    tokio::time::sleep(HEDGE).await;
}

/// `step` answered a lookup planned at `epoch` with `config` ([`learn`] says when that counts): it is the way now, and
/// the answer is counted by its kind. A pair's ends a pause of "Only Oblivious `DoH`", through the tool alone too: names go by it
/// again. The engine's own question does not come here, since a target may answer that and no name. What a way below answers
/// once the pause is over says nothing of now.
fn answered(shared: &Shared, config: &Arc<DnsConfig>, epoch: Option<u64>, step: Step) {
    if let Some(epoch) = epoch
        && shared.resolver.allows(step)
    {
        told(shared, config, |l| {
            if l.epoch() == epoch {
                l.answered(step);
            }
        });
    }
    let here = epoch.is_none_or(|epoch| lock(&shared.resolver.ladder).epoch() == epoch);
    if matches!(step, Step::Pair(_) | Step::PairThroughTool(_))
        && here
        && current(shared, config)
        && shared.resolver.pause.end()
    {
        shared.platform.dns_changed();
    }
    let counter = match step {
        Step::Pair(_) | Step::PairThroughTool(_) => &shared.resolver.counts.odoh,
        _ => match config.endpoint(step).map(|e| e.protocol) {
            Some(Protocol::Dot) => &shared.resolver.counts.dot,
            _ => &shared.resolver.counts.doh,
        },
    };
    Counters::add(counter);
}

/// The attempts of one lookup under way. Each records what it says of its step as it ends ([`learn`]). Those still running
/// when the lookup ends run on and record it too, but where another step's answer ended the lookup with no step on trial
/// under way, no direct pair past [`PAIRS_TIME`] and none through the tool past [`TOOL_TIME`]: a pair the hedge outran is
/// then dropped, and records nothing. So a step on trial is held again, or freed by a late answer; and a lookup that ran out
/// of its deadline, that a tool's path answered first, or that went on beside its silent pairs, still holds the ways that
/// say nothing.
#[derive(Default)]
struct Attempts {
    running: JoinSet<(Step, Result<Vec<u8>, Failure>)>,
    /// Their steps, each with when it was asked, and the same on the ladder's clock.
    under_way: Vec<(Step, tokio::time::Instant, Duration)>,
    /// When the direct pairs asked so far have had [`PAIRS_TIME`], from the first of them on.
    pairs_until: Option<tokio::time::Instant>,
    /// When the lookup began, where it waits for the tool for a time only ([`ToolPairs::ForATime`]).
    tool_from: Option<tokio::time::Instant>,
    /// When the pairs through the tool asked so far have had that time, from the first of them on.
    tool_until: Option<tokio::time::Instant>,
    /// Whether that time's end was seen ([`Attempts::silent_tool`]).
    tool_seen: bool,
    /// The steps on trial among them.
    on_trial: Vec<Step>,
    /// When the steps on trial asked so far have had [`TRIAL`], from the first of them on.
    overdue: Option<tokio::time::Instant>,
    /// Whether one of them gave the lookup its answer.
    answered: bool,
}

impl Attempts {
    /// `step` is asked now. A direct pair's time runs with that of the pairs asked before it, and so does that of a step
    /// `on_trial` with that of the steps on trial. `asked` is now on the ladder's clock.
    fn begins(&mut self, step: Step, on_trial: bool, asked: Duration) {
        let now = tokio::time::Instant::now();
        self.under_way.push((step, now, asked));
        if matches!(step, Step::Pair(_)) {
            self.pairs_until.get_or_insert(now + PAIRS_TIME);
        }
        if matches!(step, Step::PairThroughTool(_))
            && let Some(from) = self.tool_from
        {
            let asked = now.min(from + TOOL_AFTER);
            self.tool_until.get_or_insert(asked + TOOL_TIME);
        }
        if on_trial {
            self.on_trial.push(step);
            self.overdue.get_or_insert(now + TRIAL);
        }
    }

    /// When the direct pairs will have had their time, if they have not yet.
    fn pairs_end(&self) -> Option<tokio::time::Instant> {
        self.pairs_until.filter(|_| !self.pairs_over())
    }

    /// Whether the direct pairs have had their time.
    fn pairs_over(&self) -> bool {
        self.pairs_until
            .is_some_and(|at| tokio::time::Instant::now() >= at)
    }

    /// When the pairs through the tool will have had their time, if they have one and have not yet.
    fn tool_end(&self) -> Option<tokio::time::Instant> {
        self.tool_until.filter(|_| !self.tool_over())
    }

    /// Whether the pairs through the tool have had their time, asked or not: the tool's own path asks the tool from
    /// [`TOOL_AFTER`] on.
    fn tool_over(&self) -> bool {
        let latest = self.tool_from.map(|from| from + TOOL_AFTER + TOOL_TIME);
        self.tool_until
            .or(latest)
            .is_some_and(|at| tokio::time::Instant::now() >= at)
    }

    /// When a second pair through the tool is to be asked beside the only one under way, where they have a time together.
    fn tool_second(&self) -> Option<tokio::time::Instant> {
        self.tool_from?;
        let by_tool = |(step, ..): &&(Step, _, _)| matches!(step, Step::PairThroughTool(_));
        let mut under_way = self.under_way.iter().filter(by_tool);
        let (_, asked, _) = under_way.next()?;
        under_way.next().is_none().then(|| *asked + TOOL_HEDGE)
    }

    /// The pairs through the tool under way that have said nothing for [`TRIAL`] or longer when their time is over, each with
    /// when it was asked; once, then none.
    fn silent_tool(&mut self) -> Vec<(Step, Duration)> {
        if self.tool_seen || !self.tool_over() {
            return Vec::new();
        }
        self.tool_seen = true;
        let now = tokio::time::Instant::now();
        self.under_way
            .iter()
            .filter(|(step, at, _)| matches!(step, Step::PairThroughTool(_)) && *at + TRIAL <= now)
            .map(|(step, _, asked)| (*step, *asked))
            .collect()
    }

    /// Whether a step is under way that the next one waits for: any but a pair, directly or through the tool, whose time is
    /// over.
    fn waited_for(&self) -> bool {
        let (pairs, tool) = (self.pairs_over(), self.tool_over());
        self.under_way.iter().any(|(step, ..)| match step {
            Step::Pair(_) => !pairs,
            Step::PairThroughTool(_) => !tool,
            _ => true,
        })
    }

    /// When the lookup should go on without the steps on trial: only while nothing else is under way, but for a pair through
    /// the tool whose time is over.
    fn overdue(&self) -> Option<tokio::time::Instant> {
        let tool = self.tool_over();
        let nothing_else = self.under_way.iter().all(|(step, ..)| {
            self.on_trial.contains(step) || (tool && matches!(step, Step::PairThroughTool(_)))
        });
        self.overdue
            .filter(|_| !self.on_trial.is_empty() && nothing_else)
    }
}

impl Drop for Attempts {
    fn drop(&mut self) {
        let tool_over = self.tool_until.is_some() && self.tool_over();
        if !self.answered || !self.on_trial.is_empty() || self.pairs_over() || tool_over {
            self.running.detach_all();
        }
    }
}

/// Changes the ladder by what a lookup planned at `epoch` with `config` found, while the network is the one it was
/// planned on ([`Ladder::epoch`]) and `config` is still the resolver's ([`current`]); `None`, and nothing changed,
/// otherwise and for a lookup through the tool, which has no epoch.
fn learn<T>(
    shared: &Shared,
    config: &Arc<DnsConfig>,
    epoch: Option<u64>,
    change: impl FnOnce(&mut Ladder) -> T,
) -> Option<T> {
    let epoch = epoch.filter(|_| current(shared, config))?;
    changing(shared, |ladder| {
        (ladder.epoch() == epoch).then(|| change(ladder))
    })
}

/// Whether `config` is still the resolver's. A lookup can read it before the user chooses another resolver and plan
/// after: its steps are then the old choice's, while the ladder's epoch is already the new one's, and `Step::Choice`
/// names the new resolver (the review round's finding 3). Read before the ladder's lock, never under it: `set` swaps
/// the config before it raises the epoch, so a swap that comes between this and that lock is seen there.
fn current(shared: &Shared, config: &Arc<DnsConfig>) -> bool {
    shared
        .resolver
        .config()
        .is_some_and(|now| Arc::ptr_eq(&now, config))
}

impl Setup {
    /// Every step, for a question through the tool: the choice or the pairs, then the targets' operators, then
    /// the presets, each reached through the tool.
    fn steps_through_tool(&self) -> Vec<Step> {
        let mut steps = Vec::new();
        if self.choice != Choose::No {
            steps.push(Step::Choice);
            if self.choice == Choose::Only {
                return steps;
            }
        }
        steps.extend((0..self.pairs).map(Step::PairThroughTool));
        steps.extend(self.target_doh.iter().copied().map(Step::TargetDoh));
        steps.extend(self.presets.iter().copied().map(Step::Preset));
        steps
    }
}

/// One step's attempt at `asked`: the resolver's answer to its question, or how it failed. `beside` a pair that has not
/// answered yet, a pair whose target's key is missing has it fetched at once ([`key_for`]). `own` for the engine's own
/// question ([`ask_own`]).
async fn attempt(
    shared: &Arc<Shared>,
    config: &Arc<DnsConfig>,
    step: Step,
    asked: &Asked,
    through: Option<Through>,
    beside: bool,
    own: bool,
) -> Result<Vec<u8>, Failure> {
    let query = asked.upstream(true);
    let tool_only = through.is_some();
    let (pair, through) = match step {
        Step::Pair(i) => (Some(i), None),
        // Through the tool or not at all: a direct app's lookup is handed none, so the tool of now, and where it has gone
        // since the lookup was planned, the step fails rather than ask the relay directly under the tool's name.
        Step::PairThroughTool(i) => {
            let tool = through.or_else(|| tool_of(shared));
            (Some(i), Some(tool.ok_or(Failure::Refused)?))
        }
        _ => (None, through),
    };
    let Some(pair) = pair else {
        let endpoint = config.endpoint(step).ok_or(Failure::Refused)?;
        // The one gate: every way that sees address and name is asked here, a name or the engine's own question.
        if !shared.resolver.allows(step) {
            return Err(Failure::Closed);
        }
        let request = Exchange {
            own,
            ..ordinary(endpoint, query, through)
        };
        return checked(asked, ask(shared, &request).await);
    };
    let _asking = Asking::begin(&shared.resolver, step);
    let &(r, t) = config.pairs.get(pair).ok_or(Failure::Refused)?;
    let (relay, target) = (&config.catalogue.relays[r], &config.catalogue.targets[t]);
    let mut request = Exchange {
        carry: Carry::Odoh,
        url: format!(
            "{}?targethost={}&targetpath={}",
            relay.url.text(),
            target.host,
            target.path
        ),
        host: relay.url.host.clone(),
        addresses: relay.addresses.clone(),
        pins: relay.pins.clone(),
        through,
        body: Vec::new(),
        own,
    };
    // Once, and once more after a 401, with a key that is another by then: the one that came in while the name was asked, or
    // the one fetched now, where no other pair carries the names.
    for _ in 0..2 {
        let key = key_for(shared, config, pair, beside, tool_only)
            .await
            .ok_or(Failure::Key)?;
        let sealed = odoh::seal(&key, &query, 0).ok_or(Failure::Refused)?;
        request.body.clone_from(&sealed.body);
        match ask(shared, &request).await {
            Reply::Answer(body) => {
                let opened = odoh::open(&sealed, &body).ok_or(Failure::Answerless)?;
                return checked(asked, Reply::Answer(opened));
            }
            Reply::Status(status) if another_key(shared, t, &key, status) => {
                let carried = another_carries(shared, config, pair);
                let (delay, now) = (shared.resolver.delay(), shared.resolver.now());
                lock(&shared.resolver.keys).refused(t, &key, carried, delay, now);
            }
            other => return checked(asked, other),
        }
    }
    Err(Failure::Key)
}

/// Whether `status` says that the target `t` holds another key than `key`, which a query was sealed to: 401 (RFC 9230 4.3);
/// and 400, which targets of odoh-server-go answer (seen in the DNS lab, 2026-12-23), unless `key` was fetched just now,
/// since a target or its relay may mean something else by it. Otherwise the key, held until its target refuses it, would
/// keep the pair out for as long as the network part runs.
fn another_key(shared: &Shared, t: usize, key: &TargetKey, status: u16) -> bool {
    let young = || lock(&shared.resolver.keys).young(t, key, shared.resolver.now());
    status == 401 || (status == 400 && !young())
}

/// An ordinary DoH or DoT exchange of `query` with `endpoint`.
fn ordinary(endpoint: &Endpoint, query: Vec<u8>, through: Option<Through>) -> Exchange {
    let (carry, url) = match endpoint.protocol {
        Protocol::Doh => (Carry::Doh, endpoint.url.text()),
        Protocol::Dot => (
            Carry::Dot,
            format!("{}:{}", endpoint.url.host, endpoint.url.port),
        ),
    };
    Exchange {
        carry,
        url,
        host: endpoint.url.host.clone(),
        addresses: endpoint.addresses.clone(),
        pins: endpoint.pins.clone(),
        through,
        body: query,
        own: false,
    }
}

/// A reply read as the answer to `asked`, or how the attempt failed.
fn checked(asked: &Asked, reply: Reply) -> Result<Vec<u8>, Failure> {
    match reply {
        Reply::Answer(answer) if asked.answer(&answer, None).is_some() => Ok(answer),
        Reply::Answer(_) | Reply::Status(_) => Err(Failure::Answerless),
        Reply::Unsupported => Err(Failure::Refused),
        Reply::Failed(failure) => Err(failure),
    }
}

/// Whether the key of the target of `step`'s pair is here.
fn has_key(shared: &Shared, config: &DnsConfig, step: Step) -> bool {
    let (Step::Pair(i) | Step::PairThroughTool(i)) = step else {
        return true;
    };
    let target = config.pairs.get(i).map(|pair| pair.1);
    target.is_some_and(|target| lock(&shared.resolver.keys).has(target))
}

/// Whether the key of the target of `step`'s pair is here, or may be fetched now: not where a fetch that failed, or a key that
/// the target refused, has the next one wait.
fn key_may_come(shared: &Shared, config: &DnsConfig, step: Step) -> bool {
    let (Step::Pair(i) | Step::PairThroughTool(i)) = step else {
        return false;
    };
    let now = shared.resolver.now();
    config.pairs.get(i).is_some_and(|&(_, target)| {
        let missing = lock(&shared.resolver.keys).missing(target, now);
        missing.is_none_or(|left| left.is_zero())
    })
}

/// Whether another pair than `pair`, of another target, carries the names: its target's key is here, and nothing holds it
/// nor is it on trial.
fn another_carries(shared: &Shared, config: &DnsConfig, pair: usize) -> bool {
    let target = config.pairs.get(pair).map(|p| p.1);
    // The keys' lock and the ladder's one after the other, never one within the other.
    let with_a_key: Vec<usize> = {
        let keys = lock(&shared.resolver.keys);
        let pairs = config.pairs.iter().enumerate();
        pairs
            .filter(|(_, p)| Some(p.1) != target && keys.has(p.1))
            .map(|(i, _)| i)
            .collect()
    };
    let ladder = lock(&shared.resolver.ladder);
    with_a_key.into_iter().any(|i| ladder.unheld(Step::Pair(i)))
}

/// The key of the pair's target, fetched now and waited for where no other pair carries the names, or where the pair is
/// asked `beside` one that does not answer ([`Keys::want`]), but not beside it where a 401 lost the key ([`Keys::put_off`]).
/// `None` where it does not come in time, or is not to be fetched yet: the pair is then not asked for this name. The wait,
/// once begun, is for this pair's key: that another pair's came in first says nothing of the way to its relay. A lookup that
/// goes through the tool alone (`tool_only`) has the key fetched through the tool alone.
///
/// With the key here, the other targets' keys whose time has come are fetched aside, which this lookup does not wait for.
async fn key_for(
    shared: &Arc<Shared>,
    config: &Arc<DnsConfig>,
    pair: usize,
    beside: bool,
    tool_only: bool,
) -> Option<TargetKey> {
    let r = &shared.resolver;
    let target = config.pairs.get(pair)?.1;
    let mut news = r.key_news.subscribe();
    let mut until = None;
    loop {
        let alone = !another_carries(shared, config, pair);
        let now = r.now();
        let want = {
            let mut keys = lock(&r.keys);
            if !r.still_at(target, config) {
                return None;
            }
            let need = Need {
                now: until.is_some() || alone || (beside && !keys.put_off(target)),
                tool_only,
            };
            keys.want(target, need, now)
        };
        let left = match want {
            Want::Key(key) => {
                for &(_, other) in config.pairs.iter().filter(|p| p.1 != target) {
                    let delay = r.delay();
                    let mut keys = lock(&r.keys);
                    if !r.still_at(other, config) {
                        break;
                    }
                    keys.plan(other, delay, now);
                    let need = Need {
                        now: false,
                        tool_only,
                    };
                    if let Want::Aside(mark) = keys.want(other, need, now) {
                        fetch_key(shared, config, other, mark, tool_only);
                    }
                }
                return Some(key);
            }
            Want::Fetch(left, mark) => {
                fetch_key(shared, config, target, mark, tool_only);
                left
            }
            Want::Aside(mark) => {
                fetch_key(shared, config, target, mark, tool_only);
                return None;
            }
            Want::Wait(left) => left,
            Want::No => return None,
        };
        // The first wait's end is the wait's end, whatever fetch follows a change of network.
        let at = *until.get_or_insert_with(|| tokio::time::Instant::now() + left);
        tokio::time::timeout_at(at, news.changed())
            .await
            .ok()?
            .ok()?;
    }
}

/// Fetches the key of the target `t`, apart from any lookup, and tells those that wait.
fn fetch_key(shared: &Arc<Shared>, config: &Arc<DnsConfig>, t: usize, mark: Mark, tool_only: bool) {
    let (shared, config) = (Arc::clone(shared), Arc::clone(config));
    super::spawn_task(async move {
        let key = key_from_target(&shared, &config, t, tool_only).await;
        let r = &shared.resolver;
        let now = r.now();
        match key {
            Some(key) => _ = lock(&r.keys).got(t, key, mark, now),
            None => lock(&r.keys).failed(t, tool_only, mark, now),
        }
        r.key_news.send_modify(|n| *n = n.wrapping_add(1));
    });
}

/// The user's tool, while it is on.
fn tool_of(shared: &Shared) -> Option<Through> {
    shared.chain().map(|chain| Through {
        proxy: chain.proxy,
        credentials: chain.credentials.clone(),
        tool: chain.tool,
    })
}

/// The target's key from its `/.well-known/odohconfigs`, at its own addresses (or its DoH endpoint's, where that is
/// the same host, which also gives the port). Through the tool while it is on, so that the target does not see the phone's
/// address; directly where that fails, or beside it once it has said nothing for [`TOOL_ALONE`] (ADR 0042, point 5): the
/// target then sees the address and no name, where without the key the names go to an operator that sees both. A tool
/// remembered from the last run is on, and carries nothing, until a search confirms it.
async fn key_from_target(
    shared: &Arc<Shared>,
    config: &Arc<DnsConfig>,
    t: usize,
    tool_only: bool,
) -> Option<TargetKey> {
    let target = config.catalogue.targets.get(t)?;
    let same_host = target.doh.as_ref().filter(|d| d.url.host == target.host);
    let addresses = match same_host {
        Some(doh) if !doh.addresses.is_empty() => doh.addresses.clone(),
        _ => target.addresses.clone(),
    };
    let port = same_host.map_or(443, |d| d.url.port);
    let host = if port == 443 {
        target.host.clone()
    } else {
        format!("{}:{port}", target.host)
    };
    let mut request = Exchange {
        carry: Carry::Fetch,
        url: format!("https://{host}/.well-known/odohconfigs"),
        host: target.host.clone(),
        addresses,
        pins: target.pins.clone(),
        through: None,
        body: Vec::new(),
        own: false,
    };
    let fetch = async |request: &Exchange| match ask(shared, request).await {
        Reply::Answer(configs) => TargetKey::parse(&configs),
        _ => None,
    };
    let directly = request.clone();
    request.through = tool_of(shared);
    if request.through.is_none() {
        return if tool_only {
            None
        } else {
            fetch(&directly).await
        };
    }
    let mut by_tool = std::pin::pin!(fetch(&request));
    if tool_only {
        return by_tool.await;
    }
    if let Ok(key) = tokio::time::timeout(TOOL_ALONE, &mut by_tool).await {
        return match key {
            Some(key) => Some(key),
            None => fetch(&directly).await,
        };
    }
    let mut directly = std::pin::pin!(fetch(&directly));
    tokio::select! {
        key = &mut by_tool => match key {
            Some(key) => Some(key),
            None => directly.await,
        },
        key = &mut directly => match key {
            Some(key) => Some(key),
            None => by_tool.await,
        },
    }
}

/// The network's resolver's answer to `asked` (ID 0 asked, any back): through Android's resolver on the network
/// beneath where the network part's Kotlin side carries it, else from a protected socket to the network's DNS server.
pub(super) async fn network(shared: &Arc<Shared>, asked: &Asked) -> Option<Vec<u8>> {
    // A random ID, as `plain` sends (W8's fix round, review S-m1): plain DNS has only it and the source port
    // against an answer forged off the path. The app's own ID comes back in `Asked::answer`.
    let mut body = asked.upstream(false);
    getrandom::fill(body.get_mut(..2)?).ok()?;
    let request = Exchange {
        carry: Carry::Network,
        url: String::new(),
        host: String::new(),
        addresses: Vec::new(),
        pins: Vec::new(),
        through: None,
        body,
        own: false,
    };
    match ask(shared, &request).await {
        Reply::Answer(answer) => asked.answer(&answer, None).map(|_| answer),
        Reply::Unsupported => plain(shared, asked).await,
        _ => None,
    }
}

/// The network's resolver asked over plain DNS from a protected socket, under a random ID: the first datagram
/// with that ID that answers the question.
async fn plain(shared: &Arc<Shared>, asked: &Asked) -> Option<Vec<u8>> {
    let resolver = SocketAddr::new((*lock(&shared.upstream_dns))?, 53);
    let mut query = asked.upstream(false);
    let mut id = [0u8; 2];
    getrandom::fill(&mut id).ok()?;
    query.get_mut(..2)?.copy_from_slice(&id);
    let exchange = async {
        let socket = UdpSocket::bind(packet::unspecified_like(&resolver))
            .await
            .ok()?;
        protect(shared, socket.as_fd()).await.ok()?;
        socket.connect(resolver).await.ok()?;
        socket.send(&query).await.ok()?;
        let mut buffer = vec![0u8; 4_096];
        loop {
            let n = socket.recv(&mut buffer).await.ok()?;
            let answer = buffer.get(..n)?;
            if answer.get(..2) == Some(&id[..]) && asked.answer(answer, None).is_some() {
                return Some(answer.to_vec());
            }
        }
    };
    tokio::time::timeout(NETWORK_WAIT, exchange)
        .await
        .ok()
        .flatten()
}

/// A chained app's question of another type than A and AAAA, through the tool by the encrypted ways (ADR 0038
/// gives this to W8): the resolver's answer (ID 0) and the step that gave it, for its keeping ([`keep`]), or `None`, and the
/// app's question then gets an empty answer.
pub(super) async fn through_tool(
    shared: &Arc<Shared>,
    chain: &Arc<Chain>,
    asked: &Asked,
) -> Option<(Vec<u8>, Step)> {
    let config = shared.resolver.config()?;
    resolve(shared, &config, asked, Some(chain)).await
}

/// A `WireGuard` endpoint's addresses by the encrypted ways (W8 takes this over from W7): an IPv4 address
/// first, else an IPv6 one, never a loopback, multicast or unspecified one; and whether the name went
/// encrypted. Outside the strict setting, the network's resolver answers when no encrypted way does, and the
/// tunnel's state says so; in it, nothing does.
pub(super) async fn endpoint(shared: &Arc<Shared>, name: &str) -> Option<(IpAddr, bool)> {
    let config = shared.resolver.config()?;
    let usable = |address: &IpAddr| packet::unicast(*address) && !address.is_loopback();
    let mut fallback = None;
    for kind in [crate::answers::A, crate::answers::AAAA] {
        let asked = hygiene::query_for(name, kind)?;
        let found = resolve(shared, &config, &asked, None).await;
        let (answer, encrypted) = match found {
            Some((answer, _)) => (answer, true),
            // Told as an app's name is: with every app in the tunnel no other lookup comes, and nothing else would say why the
            // tunnel does not connect.
            None if config.strict || !plain_allowed(shared) => {
                unanswered(shared, &config, name);
                continue;
            }
            None => {
                told(shared, &config, |l| l.fell_back(shared.resolver.now()));
                let Some(answer) = network(shared, &asked).await else {
                    continue;
                };
                (answer, false)
            }
        };
        let address = crate::dns::response(&answer)?
            .addresses
            .into_iter()
            .map(|(a, _)| a)
            .find(usable);
        match address {
            Some(address) if encrypted => return Some((address, true)),
            Some(address) => fallback = fallback.or(Some((address, false))),
            None => {}
        }
    }
    fallback
}

impl Resolver {
    /// Whether `stream` goes to the engine's own listener of DNS over TCP ([`connect_lookups`]).
    pub(super) fn serves(&self, stream: &tokio::net::TcpStream) -> bool {
        let at = self.tcp.get();
        at.is_some_and(|at| stream.peer_addr().is_ok_and(|to| to == *at))
    }
}

/// How long a connection of DNS over TCP to the network part's address may stay idle before the network part closes it
/// (RFC 7766, 6.2.3: the client opens another when it needs one).
pub const TCP_IDLE: Duration = Duration::from_secs(10);

/// A connection to the engine's own listener of DNS over TCP, which answers each query the app sends on it by its
/// `route`: what a TCP connection to the network part's DNS address at port 53 is relayed to (W8, part 1, point 9), so
/// that such a lookup goes the way its app's UDP lookups go, never to the network's resolver.
pub(super) async fn connect_lookups(
    shared: &Arc<Shared>,
    route: TcpLookups,
) -> std::io::Result<tokio::net::TcpStream> {
    let at = *shared
        .resolver
        .tcp
        .get_or_try_init(|| async {
            let listener =
                tokio::net::TcpListener::bind((std::net::Ipv4Addr::LOCALHOST, 0)).await?;
            let at = listener.local_addr()?;
            super::spawn_task(serve_lookups(listener, Arc::clone(shared)));
            std::io::Result::Ok(at)
        })
        .await?;
    let socket = tokio::net::TcpSocket::new_v4()?;
    socket.bind((std::net::Ipv4Addr::LOCALHOST, 0).into())?;
    let port = socket.local_addr()?.port();
    lock(&shared.resolver.tcp_routes).push((port, route));
    let connected = socket.connect(at).await;
    if connected.is_err() {
        lock(&shared.resolver.tcp_routes).retain(|(p, _)| *p != port);
    }
    connected
}

/// The engine's listener of DNS over TCP: each connection from a port [`connect_lookups`] registered is served.
async fn serve_lookups(listener: tokio::net::TcpListener, shared: Arc<Shared>) {
    loop {
        let Ok((stream, peer)) = listener.accept().await else {
            tokio::time::sleep(Duration::from_millis(100)).await;
            continue;
        };
        let route = {
            let mut routes = lock(&shared.resolver.tcp_routes);
            let at = routes.iter().position(|(p, _)| *p == peer.port());
            at.map(|at| routes.swap_remove(at).1)
        };
        if let Some(route) = route {
            super::spawn_task(serve_connection(stream, route, Arc::clone(&shared)));
        }
    }
}

/// Answers each query of one connection (two bytes of length, then the message, RFC 1035 4.2.2) in turn, until the
/// app closes it or it is idle for [`TCP_IDLE`]. Android's resolver asks over TCP only for an answer cut short over
/// UDP, one question at a time.
async fn serve_connection(
    mut stream: tokio::net::TcpStream,
    route: TcpLookups,
    shared: Arc<Shared>,
) {
    use tokio::io::{AsyncReadExt, AsyncWriteExt};
    // The chain and the tunnels as they stood when the connection opened: a connection whose route was decided then, an
    // app's, or Android's resolver's opened before the engine could name it, ends once either is set anew, and Android's
    // resolver opens another, decided again (the review of 2026-12-09, minor 4).
    let began = shared.chains.load(Ordering::Acquire);
    loop {
        let mut length = [0u8; 2];
        if !matches!(
            tokio::time::timeout(TCP_IDLE, stream.read_exact(&mut length)).await,
            Ok(Ok(_))
        ) {
            break;
        }
        let mut query = vec![0u8; usize::from(u16::from_be_bytes(length))];
        if !matches!(
            tokio::time::timeout(TCP_IDLE, stream.read_exact(&mut query)).await,
            Ok(Ok(_))
        ) {
            break;
        }
        if !matches!(route, TcpLookups::Unnamed(..))
            && shared.chains.load(Ordering::Acquire) != began
        {
            break;
        }
        let (TcpLookups::Encrypted(uid) | TcpLookups::Tool(_, uid) | TcpLookups::Unnamed(_, uid)) =
            &route;
        let cut = !shared.passes(*uid).await;
        let answer = match &route {
            // Before every way and every cache (ADR 0067, decision 2 (c)).
            _ if cut => shared.cut_answer(*uid, &query),
            TcpLookups::Encrypted(uid) => {
                // Option B's prototype answers them under its `forced-all` alone (engine/standins_b.rs, step 8), as
                // `udp::answer_resolved` does over UDP.
                #[cfg(feature = "standins-b")]
                let answer = super::standins_b::answer_own(&shared, &query, true, *uid);
                #[cfg(not(feature = "standins-b"))]
                let answer = answer(&shared, &query, true, *uid);
                shared.unless_cut(*uid, &query, Box::pin(answer)).await
            }
            TcpLookups::Tool(chain, uid) => {
                let answer = Box::pin(super::lookups::answer(&shared, chain, &query, *uid));
                shared.unless_cut(*uid, &query, answer).await
            }
            TcpLookups::Unnamed(at, uid) => {
                match shared.lookups_route(*uid, crate::packet::TCP, *at) {
                    way @ (LookupRoute::Encrypted(_) | LookupRoute::Tunnel(_)) => {
                        // Option B's prototype answers them unless its mode is off (engine/standins_b.rs).
                        #[cfg(feature = "standins-b")]
                        let answer =
                            super::standins_b::answer(&shared, &query, true, (*uid, &way)).await;
                        #[cfg(not(feature = "standins-b"))]
                        let answer = answer_of_no_app(&shared, &query, true, (*uid, &way)).await;
                        answer
                    }
                    LookupRoute::Route(Route::Direct) => {
                        // Nothing routed: the encrypted resolver's, as over UDP (`udp::answer_resolved`), and B's under
                        // its `forced-all` alone (engine/standins_b.rs, step 8).
                        #[cfg(feature = "standins-b")]
                        let answer =
                            super::standins_b::answer_own(&shared, &query, true, *uid).await;
                        #[cfg(not(feature = "standins-b"))]
                        let answer = answer(&shared, &query, true, *uid).await;
                        answer
                    }
                    // Held: the connection ends, and Android's resolver opens another, which goes so (ADR 0058,
                    // decision 1).
                    LookupRoute::Route(_) => break,
                }
            }
        };
        let Some(answer) = answer else { continue };
        let Ok(length) = u16::try_from(answer.len()) else {
            continue;
        };
        let mut framed = length.to_be_bytes().to_vec();
        framed.extend_from_slice(&answer);
        if stream.write_all(&framed).await.is_err() {
            break;
        }
    }
    let _ = stream.shutdown().await;
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::catalogue;
    use crate::ladder::BACKOFF_FIRST;
    use crate::odoh::tests::{answer_as_target, target};
    use std::collections::HashMap;
    use std::net::Ipv4Addr;
    use std::sync::OnceLock;
    use std::sync::atomic::AtomicU16;
    use std::time::Instant;

    fn config(setting: &str) -> DnsConfig {
        DnsConfig::read(catalogue::tests::shipped(), setting)
    }

    /// A target's private key, and its configurations as it serves them.
    type KeyPair = ([u8; 32], Vec<u8>);

    /// What the fake Kotlin side does with each kind of exchange.
    #[derive(Clone, Copy, Debug, PartialEq, Eq)]
    enum Does {
        /// Answers: ODoH as the target would, DoH and DoT and the network with their own address.
        Answer,
        /// Fails so.
        Fail(Failure),
    }

    /// The network part's Kotlin side as the tests play it: records each exchange and answers by [`Does`], per carry.
    struct Fake {
        exchanges: OnceLock<Arc<Exchanges>>,
        seen: Mutex<Vec<Exchange>>,
        does: Mutex<HashMap<u8, Does>>,
        /// The relay that answers late, by host, and the target key pairs, by target host.
        keys: Mutex<HashMap<String, KeyPair>>,
        /// How late a target's configurations come, in milliseconds, by its host, where set.
        late_fetch: Mutex<HashMap<&'static str, u64>>,
        late_relay: Mutex<Option<(String, u64)>>,
        /// The servers whose packets the network drops: no direct connection opens, as the Kotlin side says after 2.5 s.
        dropped: Mutex<Vec<&'static str>>,
        /// What every exchange through the tool does, whatever its carry, where set (ADR 0058's rungs).
        through: Mutex<Option<Does>>,
        /// How late every direct exchange answers, in milliseconds, where set.
        direct_late: Mutex<Option<u64>>,
        /// How late every exchange through the tool answers, in milliseconds, where set.
        through_late: Mutex<Option<u64>>,
        /// A server that refuses a connection through the tool, and after how many milliseconds.
        tool_refused: Mutex<Option<(&'static str, u64)>>,
        changed: AtomicU64,
        clock: Arc<super::super::clock::ManualClock>,
        /// When the fake was made, on tokio's clock: its own runs on with it, paused or not.
        began: tokio::time::Instant,
        /// The servers that refuse every direct connection.
        refused: Mutex<Vec<&'static str>>,
        /// How long after a dropped connection began the Kotlin side says so, in milliseconds.
        drop_after: AtomicU64,
        /// What a target answers to a query sealed to another key than its own.
        other_key: AtomicU16,
        /// The engine's own question has no answer from any server, whatever else has.
        own_silent: std::sync::atomic::AtomicBool,
    }

    /// How long after a name was asked the Kotlin side says that nobody answered it, in milliseconds.
    const NO_ANSWER: u64 = 3_000;

    /// The phone's clocks as the tests move them: on with tokio's time, and by hand through a sleep, in which that stands
    /// still.
    struct Running(Arc<super::super::clock::ManualClock>, tokio::time::Instant);

    impl Clock for Running {
        fn wall_ms(&self) -> u64 {
            self.0.wall_ms() + u64::try_from(self.1.elapsed().as_millis()).unwrap_or(0)
        }

        fn since_boot(&self) -> Duration {
            self.0.since_boot() + self.1.elapsed()
        }
    }

    /// The fixed answer of each carry: 10.53.1.N for ODoH to the target of index N's host, 10.53.3.3 for DoH,
    /// 10.53.4.4 for DoT, 10.53.5.5 for the network's resolver.
    fn answer_with(query: &[u8], address: Ipv4Addr) -> Vec<u8> {
        let asked = hygiene::read(query).unwrap_or_else(|| unreachable!("a query"));
        let mut out = asked.as_query();
        out[2] = 0x81;
        out[3] = 0x80;
        out[7] = 1;
        out.extend_from_slice(&[0xc0, 12, 0, 1, 0, 1, 0, 0, 0, 60, 0, 4]);
        out.extend_from_slice(&address.octets());
        out
    }

    /// An encrypted way's answer: as [`answer_with`], but "no such name" (NXDOMAIN) for a name whose first label
    /// is `intranet`, which only the network knows.
    ///
    /// A name whose first label begins with `public` has an address of the internet's, 198.51.100.7, from every encrypted way,
    /// as option B gives a stand-in for: the ways' own are local ones.
    ///
    /// A name whose first label begins with `dead` has no answer from any server, and one with `odd` an HTTP error from each
    /// ([`nobodys`]).
    fn internet_answer(query: &[u8], address: Ipv4Addr) -> Vec<u8> {
        let asked = hygiene::read(query).unwrap_or_else(|| unreachable!("a query"));
        if asked.name.starts_with("public") {
            return answer_with(query, Ipv4Addr::new(198, 51, 100, 7));
        }
        if !asked.name.starts_with("intranet.") {
            return answer_with(query, address);
        }
        let mut out = asked.as_query();
        out[2] = 0x81;
        out[3] = 0x83;
        out
    }

    /// What every server does with the name that `query` asks, where it is one that nobody answers: nothing, which reads
    /// [`Reply::Unsupported`] here, or an HTTP error.
    fn nobodys(query: &[u8]) -> Option<Reply> {
        let name = hygiene::read(query).map(|a| a.name).unwrap_or_default();
        if name.starts_with("dead") {
            return Some(Reply::Unsupported);
        }
        name.starts_with("odd").then_some(Reply::Status(502))
    }

    /// The network's resolver's answer: as [`answer_with`] with 10.53.5.5, but "no such name" for a name whose
    /// first label is `gone`, as the DNS lab's resolver answers a local name it does not hold.
    fn network_answer(query: &[u8]) -> Vec<u8> {
        let asked = hygiene::read(query).unwrap_or_else(|| unreachable!("a query"));
        if !asked.name.starts_with("gone.") {
            return answer_with(query, Ipv4Addr::new(10, 53, 5, 5));
        }
        let mut out = asked.as_query();
        out[2] = 0x81;
        out[3] = 0x83;
        out
    }

    impl Fake {
        fn new(targets: &[(&str, [u8; 32])]) -> Arc<Self> {
            Arc::new(Self {
                exchanges: OnceLock::new(),
                seen: Mutex::default(),
                does: Mutex::default(),
                keys: Mutex::new(
                    targets
                        .iter()
                        .map(|(host, ikm)| ((*host).to_owned(), target(ikm)))
                        .collect(),
                ),
                late_fetch: Mutex::default(),
                late_relay: Mutex::default(),
                dropped: Mutex::default(),
                through: Mutex::default(),
                direct_late: Mutex::default(),
                through_late: Mutex::default(),
                tool_refused: Mutex::default(),
                changed: AtomicU64::new(0),
                clock: super::super::clock::ManualClock::at(1_800_000_000_000),
                began: tokio::time::Instant::now(),
                refused: Mutex::default(),
                drop_after: AtomicU64::new(2_500),
                other_key: AtomicU16::new(401),
                own_silent: false.into(),
            })
        }

        fn does(&self, carry: Carry, does: Does) {
            lock(&self.does).insert(carry as u8, does);
        }

        fn seen(&self, carry: Carry) -> Vec<Exchange> {
            lock(&self.seen)
                .iter()
                .filter(|e| e.carry == carry)
                .cloned()
                .collect()
        }

        /// The target of this host makes a new key.
        fn rotates(&self, host: &str, ikm: [u8; 32]) {
            lock(&self.keys).insert(host.to_owned(), target(&ikm));
        }

        /// The hosts whose configurations were asked for, in order, each with whether it was through the tool.
        fn fetches(&self) -> Vec<(String, bool)> {
            let seen = self.seen(Carry::Fetch).into_iter();
            seen.map(|e| (e.host, e.through.is_some())).collect()
        }

        fn reply(&self, request: &Exchange) -> Reply {
            let keys = lock(&self.keys).clone();
            let through = request.through.as_ref().and_then(|_| *lock(&self.through));
            if !matches!(request.carry, Carry::Odoh | Carry::Fetch)
                && let Some(reply) = nobodys(&request.body)
            {
                return reply;
            }
            let does = through.unwrap_or_else(|| {
                lock(&self.does)
                    .get(&(request.carry as u8))
                    .copied()
                    .unwrap_or(Does::Answer)
            });
            match does {
                Does::Fail(failure) => return Reply::Failed(failure),
                Does::Answer => {}
            }
            match request.carry {
                Carry::Odoh => {
                    let host = request
                        .url
                        .split("targethost=")
                        .nth(1)
                        .and_then(|r| r.split('&').next())
                        .unwrap_or("");
                    let Some((sk, configs)) = keys.get(host) else {
                        return Reply::Status(400);
                    };
                    let index = u8::try_from(keys.keys().filter(|k| k.as_str() < host).count())
                        .unwrap_or(0);
                    let mut nonce = [0u8; 16];
                    nonce[0] = index;
                    // A query to another key does not open: the target answers 401 (RFC 9230 4.3).
                    let Some((query, _)) = answer_as_target(sk, configs, &request.body, b"", nonce)
                    else {
                        return Reply::Status(self.other_key.load(Ordering::Relaxed));
                    };
                    if let Some(reply) = nobodys(&query) {
                        return reply;
                    }
                    let dns = internet_answer(&query, Ipv4Addr::new(10, 53, 1, index + 1));
                    answer_as_target(sk, configs, &request.body, &dns, nonce)
                        .map_or(Reply::Status(400), |(_, sealed)| Reply::Answer(sealed))
                }
                Carry::Doh => {
                    Reply::Answer(internet_answer(&request.body, Ipv4Addr::new(10, 53, 3, 3)))
                }
                Carry::Dot => {
                    Reply::Answer(internet_answer(&request.body, Ipv4Addr::new(10, 53, 4, 4)))
                }
                Carry::Network => Reply::Answer(network_answer(&request.body)),
                Carry::Fetch => {
                    // The network part's Kotlin side never looks a name up: a fetch with no address to go to fails.
                    if request.addresses.is_empty() {
                        return Reply::Failed(Failure::Refused);
                    }
                    let host = request.host.as_str();
                    keys.get(host).map_or(Reply::Status(404), |(_, configs)| {
                        Reply::Answer(configs.clone())
                    })
                }
            }
        }
    }

    impl super::super::Platform for Fake {
        fn owner(&self, _: u8, _: SocketAddr, _: SocketAddr) -> Option<u32> {
            None
        }
        fn protect(&self, _: std::os::fd::RawFd) -> bool {
            true
        }
        fn log(&self, _: &[u8]) {}
        fn exchange(&self, ticket: u64, request: &Exchange) -> bool {
            lock(&self.seen).push(request.clone());
            let Some(exchanges) = self.exchanges.get().cloned() else {
                return false;
            };
            let reply = self.reply(request);
            let host = request.host.as_str();
            let later = |ms, reply| {
                let exchanges = Arc::clone(&exchanges);
                tokio::spawn(async move {
                    tokio::time::sleep(Duration::from_millis(ms)).await;
                    exchanges.complete(ticket, reply);
                });
                true
            };
            if request.through.is_none() && lock(&self.refused).contains(&host) {
                exchanges.complete(ticket, Reply::Failed(Failure::Refused));
                return true;
            }
            if request.through.is_none() && lock(&self.dropped).contains(&host) {
                let after = self.drop_after.load(Ordering::Relaxed);
                return later(after, Reply::Failed(Failure::Timeout));
            }
            let by_tool = lock(&self.tool_refused).filter(|_| request.through.is_some());
            if let Some((_, after)) = by_tool.filter(|(refuses, _)| *refuses == host) {
                return later(after, Reply::Failed(Failure::Refused));
            }
            if reply == Reply::Unsupported || request.own && self.own_silent.load(Ordering::Relaxed)
            {
                return later(NO_ANSWER, Reply::Failed(Failure::Timeout));
            }
            let fetch = request.carry == Carry::Fetch;
            let late_relay = lock(&self.late_relay).clone();
            let late_relay = late_relay.filter(|(late, _)| late == host).map(|l| l.1);
            let late_fetch = lock(&self.late_fetch).get(host).copied().filter(|_| fetch);
            let by_way = if request.through.is_some() {
                *lock(&self.through_late)
            } else {
                lock(&self.direct_late).filter(|_| !fetch)
            };
            let late = if request.through.is_some() {
                by_way.or(late_relay).or(late_fetch)
            } else {
                late_relay.or(late_fetch).or(by_way)
            };
            if let Some(ms) = late {
                return later(ms, reply);
            }
            exchanges.complete(ticket, reply);
            true
        }
        fn dns_changed(&self) {
            self.changed.fetch_add(1, Ordering::Relaxed);
        }
        fn clock(&self) -> Arc<dyn super::super::Clock> {
            Arc::new(Running(Arc::clone(&self.clock), self.began))
        }
    }

    /// The lab's tables of ways in miniature: two relays and three targets of distinct operators and
    /// jurisdictions, each target with a key of the test's and its own DoH, and two presets.
    fn tables() -> (String, String, String, String) {
        let hex = |ikm: &[u8; 32]| {
            target(ikm).1.iter().fold(String::new(), |mut out, b| {
                let _ = write!(out, "{b:02x}");
                out
            })
        };
        let relays = "ra\thttps://relay-a.test/proxy\t192.0.2.1\t-\tRelay A\tPerson A\tXA\tAS64501\t-\t-\tlab\n\
                      rb\thttps://relay-b.test/proxy\t192.0.2.2\t-\tRelay B\tPerson B\tXB\tAS64502\t-\t-\tlab\n"
            .to_owned();
        let targets = format!(
            "ta\ttarget-a.test\t/dns-query\t192.0.2.13\t-\tTarget A\tPerson C\tXC\tAS64503\t-\tno\thttps://doh-a.test/dns-query\t192.0.2.3\t-\t-\t{}\tlab\n\
             tb\ttarget-b.test\t/dns-query\t192.0.2.14\t-\tTarget B\tPerson D\tXD\tAS64504\t-\tno\thttps://doh-b.test/dns-query\t192.0.2.4\t-\t-\t{}\tlab\n\
             tc\ttarget-c.test\t/dns-query\t-\t-\tTarget C\tPerson E\tXE\tAS64505\t-\tno\t-\t-\t-\t-\t{}\tlab\n",
            hex(&[1; 32]),
            hex(&[2; 32]),
            hex(&[3; 32])
        );
        let pairs = "ra\tta\nrb\ttb\n".to_owned();
        let presets = "pdoh\tP DoH\tPreset Co\tXF\tdoh\thttps://p.test/dns-query\t192.0.2.5\t-\tno logs\t-\tnone\thttps://p.test/policy\t-\t-\n\
                       pdot\tP DoT\tPreset Co\tXF\tdot\tp.test\t192.0.2.5\t-\tno logs\t-\tnone\thttps://p.test/policy\t-\t-\n\
                       pta\tTarget A's DoH\tTarget A\tXC\tdoh\thttps://ta-dns.test/dns-query\t192.0.2.6\t-\tno logs\t-\tnone\thttps://ta.test/policy\t-\t-\n"
            .to_owned();
        (relays, targets, pairs, presets)
    }

    fn lab_config(setting: &str) -> Arc<DnsConfig> {
        let (relays, targets, pairs, presets) = tables();
        Arc::new(DnsConfig::read(
            Catalogue::parse(&relays, &targets, &pairs, &presets),
            setting,
        ))
    }

    /// A shared engine state with the fake Kotlin side and the resolver set to `setting` over the lab's tables.
    fn resolving(setting: &str) -> (Arc<Shared>, Arc<Fake>) {
        let fake = Fake::new(&[
            ("target-a.test", [1; 32]),
            ("target-b.test", [2; 32]),
            ("target-c.test", [3; 32]),
        ]);
        let shared = Arc::new(super::super::tests::shared_with(
            Arc::clone(&fake) as Arc<dyn super::super::Platform>
        ));
        let _ = fake.exchanges.set(Arc::clone(&shared.resolver.exchanges));
        shared.resolver.set(Some(lab_config(setting)));
        hold_the_tables_keys(&shared);
        (shared, fake)
    }

    /// The tables' keys as fetched by the engine before: what most tests are about begins once the keys are here.
    fn hold_the_tables_keys(shared: &Shared) {
        let targets = lab_config("").catalogue.targets.clone();
        let keys = targets.into_iter().filter_map(|t| Some((t.host, t.key?)));
        shared.resolver.take_over(keys.collect());
    }

    /// A start: no key fetched yet, and every target has another than the pack's.
    fn starting(setting: &str) -> (Arc<Shared>, Arc<Fake>) {
        let (shared, fake) = resolving(setting);
        lock(&shared.resolver.keys).clear();
        for (host, n) in [("target-a.test", 9), ("target-b.test", 8)] {
            fake.rotates(host, [n; 32]);
        }
        (shared, fake)
    }

    /// A direct app's name, looked up: its address and the way now.
    async fn look_up(shared: &Arc<Shared>, name: &str) -> (Option<IpAddr>, String) {
        let query = app_query(&format!("{name}.example.com"), 1);
        let (address, _) = read(answer(shared, &query, false, None).await);
        let status = shared.resolver.status();
        let way = status.lines().next().unwrap_or_default();
        (address, way.trim_start_matches("way ").to_owned())
    }

    fn app_query(name: &str, kind: u16) -> Vec<u8> {
        let mut q = vec![0x77, 0x01, 0x01, 0x00, 0, 1, 0, 0, 0, 0, 0, 1];
        for label in name.split('.') {
            q.push(u8::try_from(label.len()).unwrap_or(0));
            q.extend_from_slice(label.as_bytes());
        }
        q.push(0);
        q.extend_from_slice(&kind.to_be_bytes());
        q.extend_from_slice(&[0, 1]);
        // EDNS with a client subnet, which must never leave.
        q.extend_from_slice(&[
            0, 0, 41, 0x04, 0xd0, 0, 0, 0, 0, 0, 11, 0, 8, 0, 7, 0, 1, 24, 0, 192, 0, 2,
        ]);
        q
    }

    /// The address an answer gives, and its RCODE.
    fn read(answer: Option<Vec<u8>>) -> (Option<IpAddr>, u8) {
        let answer = answer.unwrap_or_default();
        let rcode = answer.get(3).map_or(255, |f| f & 0x0f);
        let address = crate::dns::response(&answer).and_then(|r| r.addresses.first().map(|a| a.0));
        (address, rcode)
    }

    /// An AAAA question's type.
    const AAAA_KIND: u16 = 28;

    fn v4(a: u8, b: u8, c: u8, d: u8) -> IpAddr {
        IpAddr::V4(Ipv4Addr::new(a, b, c, d))
    }

    #[test]
    fn the_setting_reads_choice_pairs_and_strict() {
        let c = config("strict 1\nchoice preset quad9-unsecured-doh\npairs numa>cloudflare");
        assert!(c.strict);
        assert_eq!(
            c.choice,
            Choice::Preset(
                c.catalogue
                    .presets
                    .iter()
                    .position(|p| p.id == "quad9-unsecured-doh")
                    .unwrap_or(99)
            )
        );
        assert_eq!(c.pairs.len(), 1);
        let custom = config("choice dot dns.example.net:8853 192.0.2.1,2001:db8::1");
        let Choice::Custom(endpoint) = custom.choice else {
            unreachable!("custom")
        };
        assert_eq!(endpoint.protocol, Protocol::Dot);
        assert_eq!(endpoint.url.port, 8853);
        assert_eq!(endpoint.addresses.len(), 2);
        // A pairs line the rule refuses whole keeps the defaults.
        assert_eq!(config("pairs numa>dnscry-pt-fra01").pairs.len(), 2);
        assert!(!config("nonsense\nstrict yes").strict);
    }

    #[test]
    fn the_ladder_holds_the_pairs_targets_and_unfiltered_presets_only() {
        let c = config("");
        let setup = c.setup(false, true);
        assert_eq!(setup.pairs, 2);
        let targets: Vec<&str> = setup
            .target_doh
            .iter()
            .map(|&t| c.catalogue.targets[t].id.as_str())
            .collect();
        assert_eq!(targets, ["cloudflare", "dnscry-pt-fra01"]);
        let presets: Vec<&str> = setup
            .presets
            .iter()
            .map(|&p| c.catalogue.presets[p].id.as_str())
            .collect();
        assert!(!presets.contains(&"quad9-doh"), "it filters malware");
        assert!(
            !presets.contains(&"cloudflare-doh"),
            "the same host as a target's operator's DoH"
        );
        assert!(presets.contains(&"quad9-unsecured-doh"));
        assert!(presets.contains(&"cloudflare-dot"));
        assert!(
            presets.iter().all(|p| !p.starts_with("dns4eu")),
            "court-ordered blocks are filtering"
        );
        let chosen = config("choice preset quad9-unsecured-dot").setup(true, true);
        assert!(chosen.choice == Choose::First && chosen.tool);
        assert!(
            !chosen
                .presets
                .iter()
                .any(|&p| c.catalogue.presets[p].id == "quad9-unsecured-dot"),
            "the choice is not a preset step too"
        );
    }

    #[test]
    fn local_names_are_the_networks() {
        for name in [
            "printer",
            "printer.home.arpa",
            "ipv4only.arpa",
            "_dns.resolver.arpa",
            "1.1.168.192.in-addr.arpa",
            "5.20.172.in-addr.arpa",
            "9.70.100.in-addr.arpa",
            "b.e.f.ip6.arpa",
        ] {
            assert!(is_local(name), "{name}");
        }
        // A network's search domain is not local by itself (review S-C1): see the searched names' test.
        for name in [
            "example.com",
            "intranet.corp.example",
            "corp.example",
            "5.15.172.in-addr.arpa",
            "5.32.172.in-addr.arpa",
            "9.128.100.in-addr.arpa",
            "9.10.100.in-addr.arpa",
            "1.1.1.1.in-addr.arpa",
            "home.arpa.example.com",
            "myhome.arpa",
        ] {
            assert!(!is_local(name), "{name}");
        }
    }

    #[test]
    fn a_ticket_given_up_is_forgotten_and_its_reply_goes_nowhere() {
        let exchanges = Exchanges::default();
        let (sender, _reply) = oneshot::channel();
        lock(&exchanges.pending).push((7, sender));
        {
            let _ticket = Ticket(&exchanges, 7);
        }
        assert_eq!(exchanges.waiting(), 0);
        assert!(!exchanges.complete(7, Reply::Status(200)));
    }

    #[tokio::test(flavor = "current_thread")]
    async fn a_direct_apps_name_goes_by_odoh_padded_without_its_subnet_and_never_to_the_network() {
        let (shared, fake) = resolving("");
        let got = answer(&shared, &app_query("www.example.com", 1), false, None).await;
        let (address, rcode) = read(got.clone());
        assert_eq!(
            (address, rcode),
            (Some(v4(10, 53, 1, 1)), 0),
            "the first pair's target answered"
        );
        assert_eq!(
            got.as_deref().map(|a| a[..2].to_vec()),
            Some(vec![0x77, 0x01]),
            "the app's ID"
        );
        let odoh = fake.seen(Carry::Odoh);
        assert_eq!(odoh.len(), 1);
        assert_eq!(
            odoh[0].url,
            "https://relay-a.test/proxy?targethost=target-a.test&targetpath=/dns-query"
        );
        assert_eq!(
            odoh[0].addresses,
            vec![IpAddr::V4(Ipv4Addr::new(192, 0, 2, 1))]
        );
        assert!(odoh[0].through.is_none());
        assert!(
            fake.seen(Carry::Network).is_empty(),
            "nothing to the network's resolver"
        );
        assert!(shared.resolver.status().starts_with("way odoh ra ta\n"));
        assert!(
            shared.resolver.status().contains("\nlatency odoh 1 "),
            "the exchange timed as ODoH's"
        );
        assert!(shared.resolver.status().contains("\nlatency doh 0 "));
        // Kept: the same name again asks nothing.
        let again = answer(&shared, &app_query("www.example.com", 1), false, None).await;
        assert_eq!(read(again).0, Some(v4(10, 53, 1, 1)));
        assert_eq!(fake.seen(Carry::Odoh).len(), 1);
    }

    /// The latencies kept are read in order: each way's count, median and 95th percentile (the cold paths' third
    /// pass: their sort shared, ADR 0053).
    #[test]
    fn the_status_reads_each_ways_latencies_in_order() {
        let (shared, _fake) = resolving("");
        *lock(&shared.resolver.times) = [
            vec![30, 10, 20],
            Vec::new(),
            (1..=100).rev().collect(),
            vec![7],
        ];
        let status = shared.resolver.status();
        assert!(status.contains("\nlatency odoh 3 20 30\n"), "{status}");
        assert!(status.contains("\nlatency doh 0 0 0\n"), "{status}");
        assert!(status.contains("\nlatency dot 100 51 96\n"), "{status}");
        assert!(status.ends_with("\nlatency network 1 7 7\n"), "{status}");
    }

    #[tokio::test(flavor = "current_thread")]
    async fn a_local_names_nxdomain_is_timed_and_clearing_the_times_leaves_the_answers_counted() {
        let (shared, _fake) = resolving("");
        let _ = answer(&shared, &app_query("www.example.com", 1), false, None).await;
        let got = answer(&shared, &app_query("gone.home.arpa", 1), false, None).await;
        assert_eq!(read(got).1, 3, "the network's NXDOMAIN reached the app");
        let status = shared.resolver.status();
        assert!(status.contains("\nlatency odoh 1 "), "{status}");
        assert!(
            status.contains("\nlatency network 1 "),
            "the NXDOMAIN timed as the network's answer, as the speed budget's baseline needs: {status}"
        );
        shared.resolver.clear_times();
        let status = shared.resolver.status();
        for carry in ["odoh", "doh", "dot", "network"] {
            assert!(
                status.contains(&format!("\nlatency {carry} 0 0 0\n")),
                "{carry} forgotten: {status}"
            );
        }
        assert!(
            status.contains("\nanswers odoh 1 "),
            "the answers still counted: {status}"
        );
        assert!(status.contains(" local 1 "), "{status}");
        let _ = answer(&shared, &app_query("gone-again.home.arpa", 1), false, None).await;
        assert!(
            shared.resolver.status().contains("\nlatency network 1 "),
            "timed again after"
        );
    }

    #[tokio::test(flavor = "current_thread")]
    async fn what_leaves_carries_no_client_subnet_and_is_padded() {
        let (shared, fake) = resolving("choice preset pdoh");
        let _ = answer(&shared, &app_query("www.example.com", 1), false, None).await;
        let doh = fake.seen(Carry::Doh);
        assert_eq!(doh.len(), 1);
        assert_eq!(doh[0].body.len() % hygiene::QUERY_BLOCK, 0);
        assert_eq!(doh[0].body[..2], [0, 0]);
        assert!(!doh[0].body.windows(4).any(|w| w == [0, 8, 0, 7]));
    }

    #[tokio::test(flavor = "current_thread")]
    async fn strict_with_every_way_down_fails_at_once_and_sends_nothing_to_the_network() {
        let (shared, fake) = resolving("strict 1");
        for carry in [Carry::Odoh, Carry::Doh, Carry::Dot] {
            fake.does(carry, Does::Fail(Failure::Tampered));
        }
        let (address, rcode) =
            read(answer(&shared, &app_query("www.example.com", 1), false, None).await);
        assert_eq!((address, rcode), (None, 2), "server failure");
        assert_eq!(fake.seen(Carry::Network).len(), 0);
        assert!(shared.resolver.status().starts_with("way failing "));
        // Every step held now: the next lookup fails at once, without asking anything.
        let asked = lock(&fake.seen).len();
        let started = Instant::now();
        let (_, rcode) =
            read(answer(&shared, &app_query("other.example.com", 1), false, None).await);
        assert_eq!(rcode, 2);
        assert!(started.elapsed() < Duration::from_millis(100), "at once");
        assert_eq!(lock(&fake.seen).len(), asked, "nothing asked");
        assert_eq!(fake.seen(Carry::Network).len(), 0);
    }

    /// Review R-M1: when the user's resolver fails, Oblivious DoH carries the names next; with "only this
    /// resolver", nothing else is asked, the network's resolver included, strict off or on.
    #[tokio::test(flavor = "current_thread")]
    async fn a_failing_choice_falls_to_odoh_and_only_this_resolver_asks_nothing_else() {
        let (shared, fake) = resolving("choice dot p.test 192.0.2.5");
        fake.does(Carry::Dot, Does::Fail(Failure::Refused));
        let (address, _) = read(answer(&shared, &app_query("a.example.com", 1), false, None).await);
        assert_eq!(address, Some(v4(10, 53, 1, 1)), "the first pair's target");
        assert!(shared.resolver.status().starts_with("way odoh ra ta\n"));
        // Another one is chosen, because this one failed: nothing is said of it before it was asked (CI run 52942083607).
        shared
            .resolver
            .set(Some(lab_config("choice dot q.test 192.0.2.6")));
        assert!(shared.resolver.status().starts_with("way none\n"));
        fake.does(Carry::Dot, Does::Answer);
        let _ = answer(&shared, &app_query("c.example.com", 1), false, None).await;
        assert!(shared.resolver.status().starts_with("way choice\n"));
        // None is chosen any more: that a pair answered last stays said, once one did.
        shared.resolver.set(Some(lab_config("")));
        let _ = answer(&shared, &app_query("d.example.com", 1), false, None).await;
        assert!(shared.resolver.status().starts_with("way odoh ra ta\n"));
        let (shared, fake) = resolving("choice dot p.test 192.0.2.5\nonly 1");
        fake.does(Carry::Dot, Does::Fail(Failure::Refused));
        let failed = answer(&shared, &app_query("b.example.com", 1), false, None)
            .await
            .unwrap_or_default();
        assert_eq!(failed.get(3).map(|f| f & 0x0f), Some(2), "server failure");
        assert_eq!(fake.seen(Carry::Dot).len(), 1);
        for carry in [Carry::Odoh, Carry::Doh, Carry::Network] {
            assert!(fake.seen(carry).is_empty(), "{carry:?} asked");
        }
        assert!(shared.resolver.status().starts_with("way failing "));
    }

    /// Review S-m1: the network's resolver gets a random ID, never 0, and the app its own back.
    #[tokio::test(flavor = "current_thread")]
    async fn the_networks_resolver_gets_a_random_id_and_the_app_its_own() {
        let (shared, fake) = resolving("");
        for _ in 0..4 {
            let answered = answer(&shared, &app_query("printer.home.arpa", 1), false, None)
                .await
                .unwrap_or_default();
            assert_eq!(answered.get(..2), Some(&[0x77, 0x01][..]), "the app's ID");
        }
        let ids: Vec<u16> = fake
            .seen(Carry::Network)
            .iter()
            .map(|e| u16::from_be_bytes([e.body[0], e.body[1]]))
            .collect();
        assert_eq!(ids.len(), 4);
        assert!(ids.iter().any(|&id| id != 0), "{ids:?}");
    }

    /// The security review's nit: a stale answer served twice at once is renewed once.
    #[tokio::test(flavor = "current_thread")]
    async fn a_stale_answer_is_renewed_once_at_a_time() {
        let (shared, fake) = resolving("");
        let _ = answer(&shared, &app_query("www.example.com", 1), false, None).await;
        assert_eq!(fake.seen(Carry::Odoh).len(), 1);
        fake.clock.pass(61_000);
        for _ in 0..3 {
            let (address, _) =
                read(answer(&shared, &app_query("www.example.com", 1), false, None).await);
            assert_eq!(address, Some(v4(10, 53, 1, 1)), "the stale answer");
        }
        tokio::time::sleep(Duration::from_millis(50)).await;
        assert_eq!(fake.seen(Carry::Odoh).len(), 2, "one renewal");
        assert!(lock(&shared.resolver.renewing).is_empty());
    }

    /// A stale answer to the tool's own lookup is renewed by the ways that its lookup itself has, never through the tool.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn the_tools_own_stale_answer_is_not_renewed_through_the_tool() {
        for (uid, by_tool) in [(10_200, false), (10_300, true)] {
            let (shared, fake) = relays_reset("");
            let query = app_query("server.example.com", 1);
            let _ = answer(&shared, &query, false, Some(uid)).await;
            let asked = through(&fake);
            assert_eq!(asked > 0, by_tool, "{uid}");
            fake.clock.pass(61_000);
            let _ = answer(&shared, &query, false, Some(uid)).await;
            tokio::time::sleep(Duration::from_millis(50)).await;
            assert!(lock(&shared.resolver.renewing).is_empty());
            assert_eq!(through(&fake) > asked, by_tool, "{uid}");
        }
    }

    /// The global proxy's review, m1: a way through the resolver's proxy opening clears the holds of the steps that
    /// failed without it, so that they are tried again at once, and keeps the answers.
    #[tokio::test(flavor = "current_thread")]
    async fn a_way_through_the_proxy_opening_clears_the_holds_and_keeps_the_answers() {
        let (shared, fake) = resolving("");
        fake.does(Carry::Odoh, Does::Fail(Failure::Refused));
        let (address, _) = read(answer(&shared, &app_query("a.example.com", 1), false, None).await);
        assert!(address.is_some(), "a target's DoH answered");
        let held = |shared: &Arc<Shared>| lock(&shared.resolver.ladder).held(shared.resolver.now());
        assert_eq!(held(&shared), 2, "both pairs held");
        let kept = lock(&shared.resolver.cache).len();
        assert!(kept > 0, "the answer is kept");
        shared.resolver.ways_changed();
        assert_eq!(held(&shared), 0, "the holds go");
        assert_eq!(
            lock(&shared.resolver.cache).len(),
            kept,
            "the answers kept stay"
        );
    }

    /// Review R-m1: turning strict on, or choosing another resolver, keeps what was learned on this network (a
    /// held pair stays held, the way now stays); other pairs start afresh.
    #[tokio::test(flavor = "current_thread")]
    async fn a_change_of_strict_or_choice_keeps_the_holds() {
        let (shared, fake) = resolving("");
        fake.does(Carry::Odoh, Does::Fail(Failure::Tampered));
        let _ = answer(&shared, &app_query("a.example.com", 1), false, None).await;
        let held = |shared: &Arc<Shared>| lock(&shared.resolver.ladder).held(shared.resolver.now());
        assert_eq!(held(&shared), 2, "both pairs held");
        let way = shared.resolver.status().lines().next().map(str::to_owned);
        shared.resolver.set(Some(lab_config("strict 1")));
        assert_eq!(held(&shared), 2, "strict on: still held");
        assert_eq!(
            shared.resolver.status().lines().next().map(str::to_owned),
            way
        );
        shared
            .resolver
            .set(Some(lab_config("strict 1\nchoice preset pdoh")));
        assert_eq!(held(&shared), 2, "another choice: still held");
        assert!(shared.resolver.status().starts_with("way none\n"));
        shared.resolver.set(Some(lab_config("pairs rb>ta")));
        assert_eq!(held(&shared), 0, "other pairs: afresh");
        assert_eq!(shared.resolver.keys_held().len(), 3, "the keys stay");
        assert_eq!(
            config("refresh 1 3").refresh,
            Some((Duration::from_secs(1), Duration::from_secs(3)))
        );
    }

    /// The DoT crash's review, note 5: a lookup planned on the network before a change, whose ways fail and answer
    /// only after it, records nothing on the new network's ladder: nothing held, nothing learned, no way now.
    #[tokio::test(flavor = "current_thread")]
    async fn a_lookup_across_a_change_of_network_records_nothing_on_the_new_one() {
        let (shared, fake) = resolving("");
        fake.does(Carry::Odoh, Does::Fail(Failure::Tampered));
        *lock(&fake.late_relay) = Some(("relay-a.test".into(), 300));
        let lookup = {
            let shared = Arc::clone(&shared);
            tokio::spawn(async move {
                answer(&shared, &app_query("a.example.com", 1), false, None).await
            })
        };
        tokio::time::sleep(Duration::from_millis(100)).await;
        let held = |shared: &Arc<Shared>| lock(&shared.resolver.ladder).held(shared.resolver.now());
        assert_eq!(held(&shared), 0, "nothing came back before the change");
        shared.resolver.network_moved();
        let Ok(found) = lookup.await else {
            unreachable!("the lookup ends")
        };
        let (address, _) = read(found);
        assert!(address.is_some(), "the app still gets its answer");
        assert_eq!(
            fake.seen(Carry::Doh).len(),
            1,
            "the pairs failed, then a target's DoH answered"
        );
        let ladder = lock(&shared.resolver.ladder);
        assert_eq!(
            ladder.held(shared.resolver.now()),
            0,
            "no hold on the new network"
        );
        assert_eq!(ladder.now(), Now::Unknown, "no way learned there");
    }

    /// The plan's audit, finding 2: the user chooses another resolver while a lookup still waits on the old one,
    /// whose reset comes after: the new choice is not held for it.
    #[tokio::test(flavor = "current_thread")]
    async fn the_old_choices_late_failure_does_not_hold_the_new_one() {
        let (shared, fake) = resolving("choice preset pdot");
        fake.does(Carry::Dot, Does::Fail(Failure::Tampered));
        *lock(&fake.late_relay) = Some(("p.test".into(), 300));
        let lookup = {
            let shared = Arc::clone(&shared);
            tokio::spawn(async move {
                answer(&shared, &app_query("a.example.com", 1), false, None).await
            })
        };
        tokio::time::sleep(Duration::from_millis(100)).await;
        let held = |shared: &Arc<Shared>| lock(&shared.resolver.ladder).held(shared.resolver.now());
        assert_eq!(held(&shared), 0, "nothing came back before the change");
        shared.resolver.set(Some(lab_config("choice preset pdoh")));
        let Ok(found) = lookup.await else {
            unreachable!("the lookup ends")
        };
        let (address, _) = read(found);
        assert!(address.is_some(), "the app still gets its answer");
        assert_eq!(fake.seen(Carry::Dot).len(), 1, "the old choice was asked");
        assert_eq!(
            lock(&shared.resolver.ladder).held(shared.resolver.now()),
            0,
            "the new choice is not held"
        );
    }

    /// The review round's finding 3: a lookup that read the config before the user chose another resolver, and plans
    /// after, asks the old choice; its failure does not hold the new one.
    #[tokio::test(flavor = "current_thread")]
    async fn a_lookup_with_the_config_before_a_new_choice_records_nothing() {
        let (shared, fake) = resolving("choice preset pdot");
        fake.does(Carry::Dot, Does::Fail(Failure::Tampered));
        let Some(old) = shared.resolver.config() else {
            unreachable!("a config")
        };
        shared.resolver.set(Some(lab_config("choice preset pdoh")));
        let Some(asked) = hygiene::read(&app_query("a.example.com", 1)) else {
            unreachable!("a query")
        };
        let found = resolve(&shared, &old, &asked, None).await;
        assert!(found.is_some(), "a later step answers");
        assert_eq!(fake.seen(Carry::Dot).len(), 1, "the old choice was asked");
        assert_eq!(
            lock(&shared.resolver.ladder).held(shared.resolver.now()),
            0,
            "the new choice is not held"
        );
    }

    #[tokio::test(flavor = "current_thread")]
    async fn local_names_go_to_the_network_even_in_strict() {
        let (shared, fake) = resolving("strict 1");
        let (address, _) =
            read(answer(&shared, &app_query("printer.home.arpa", 1), false, None).await);
        assert_eq!(address, Some(v4(10, 53, 5, 5)));
        let (address, _) = read(answer(&shared, &app_query("printer", 1), false, None).await);
        assert_eq!(address, Some(v4(10, 53, 5, 5)));
        assert!(
            fake.seen(Carry::Odoh).is_empty(),
            "no local name to a target"
        );
    }

    /// Review S-C1: a name under a search domain goes the encrypted way first, and to the network's resolver
    /// only when that way says it does not exist, in strict too; that "no such name" is never served from the
    /// cache, and a name under no search domain never goes to the network for it.
    #[tokio::test(flavor = "current_thread")]
    async fn a_searched_name_goes_encrypted_first_and_to_the_network_only_when_unknown() {
        let (shared, fake) = resolving("strict 1");
        shared.resolver.network(false, true, "corp.example");
        let (address, _) =
            read(answer(&shared, &app_query("www.corp.example", 1), false, None).await);
        assert_eq!(address, Some(v4(10, 53, 1, 1)), "the internet knows it");
        assert!(
            fake.seen(Carry::Network).is_empty(),
            "nothing to the network"
        );
        for _ in 0..2 {
            let (address, _) =
                read(answer(&shared, &app_query("intranet.corp.example", 1), false, None).await);
            assert_eq!(address, Some(v4(10, 53, 5, 5)), "the network's own name");
        }
        assert_eq!(fake.seen(Carry::Network).len(), 2, "never from the cache");
        let unknown = answer(
            &shared,
            &app_query("intranet.other.example", 1),
            false,
            None,
        )
        .await
        .unwrap_or_default();
        assert_eq!(unknown.get(3).map(|f| f & 0x0f), Some(NXDOMAIN));
        assert_eq!(fake.seen(Carry::Network).len(), 2, "under no search domain");
    }

    /// Review S-C1's case: a network that sets `com` as its domain gets nothing of `*.com`, strict or not; the
    /// domains in use are in the status, and go with the network.
    #[tokio::test(flavor = "current_thread")]
    async fn a_search_domain_of_one_label_is_refused_and_goes_with_the_network() {
        let (shared, fake) = resolving("");
        shared
            .resolver
            .network(false, true, "com, corp.example. .net");
        assert!(shared.resolver.status().contains("\nsearch corp.example\n"));
        let unknown = answer(&shared, &app_query("intranet.example.com", 1), false, None)
            .await
            .unwrap_or_default();
        assert_eq!(unknown.get(3).map(|f| f & 0x0f), Some(NXDOMAIN));
        let (address, _) =
            read(answer(&shared, &app_query("secret.example.com", 1), false, None).await);
        assert_eq!(address, Some(v4(10, 53, 1, 1)));
        assert!(
            fake.seen(Carry::Network).is_empty(),
            "nothing to the network"
        );
        shared.resolver.network_moved();
        assert!(shared.resolver.status().contains("\nsearch \n"));
    }

    #[tokio::test(flavor = "current_thread")]
    async fn outside_strict_the_fallback_shows_and_ends_when_a_way_answers() {
        let (shared, fake) = resolving("");
        for carry in [Carry::Odoh, Carry::Doh, Carry::Dot] {
            fake.does(carry, Does::Fail(Failure::Refused));
        }
        let (address, _) = read(answer(&shared, &app_query("a.example.com", 1), false, None).await);
        assert_eq!(address, Some(v4(10, 53, 5, 5)), "the network's resolver");
        assert!(shared.resolver.status().starts_with("way fallback "));
        assert!(fake.changed.load(Ordering::Relaxed) >= 1, "Kotlin told");
        // The ways come back; once their back-off ends, the next lookup climbs back up.
        for carry in [Carry::Odoh, Carry::Doh, Carry::Dot] {
            fake.does(carry, Does::Answer);
        }
        lock(&shared.resolver.ladder).reset();
        let (address, _) = read(answer(&shared, &app_query("b.example.com", 1), false, None).await);
        assert_eq!(address, Some(v4(10, 53, 1, 1)));
        assert!(shared.resolver.status().starts_with("way odoh ra ta\n"));
    }

    /// CI run 51734703553, dns on Android 14: a lookup begun in strict ended after strict was turned off, and its "failing"
    /// took the place of the fallback that another lookup had come to since, and its notification down. A lookup's end says
    /// how names go only under the setting it began with, whichever way that was turned; and once strict is on, no name goes to
    /// the network's resolver any more, nor one whose lookup began before.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_lookup_of_the_setting_before_says_nothing_of_how_names_go_now() {
        for (before, after, now) in [("strict 1", "", "fallback"), ("", "strict 1", "failing")] {
            let (shared, fake) = resolving(before);
            let every = [&DROPPED[..], &["p.test", "ta-dns.test"]].concat();
            lock(&fake.dropped).clone_from(&every);
            let first = {
                let shared = Arc::clone(&shared);
                tokio::spawn(async move { look_up(&shared, "one").await })
            };
            tokio::time::sleep(Duration::from_secs(1)).await;
            shared.resolver.set(Some(lab_config(after)));
            // From here on every way fails at once: the second lookup ends before the first.
            *lock(&fake.refused) = every;
            let (_, way) = look_up(&shared, "two").await;
            assert!(way.starts_with(now), "{way}");
            assert!(!first.is_finished(), "the first lookup is under way");
            assert_eq!(fake.changed.load(Ordering::Relaxed), 1);
            let Ok((_, way)) = first.await else {
                unreachable!("the first lookup ends")
            };
            assert!(way.starts_with(now), "after the first lookup's end: {way}");
            let plain = fake.seen(Carry::Network).into_iter();
            let plain = plain.filter_map(|e| hygiene::read(&e.body).map(|a| a.name));
            let two = after.is_empty().then(|| "two.example.com".to_owned());
            assert!(plain.eq(two), "the second alone, outside strict");
            assert_eq!(fake.changed.load(Ordering::Relaxed), 1, "told once");
        }
    }

    #[tokio::test(flavor = "current_thread")]
    async fn a_slow_first_pair_is_hedged_by_the_second_sealed_afresh() {
        let (shared, fake) = resolving("");
        *lock(&fake.late_relay) = Some(("relay-a.test".into(), 2_000));
        let started = Instant::now();
        let (address, _) =
            read(answer(&shared, &app_query("www.example.com", 1), false, None).await);
        assert_eq!(
            address,
            Some(v4(10, 53, 1, 2)),
            "the second pair's target answered first"
        );
        assert!(started.elapsed() < Duration::from_millis(1_500));
        let odoh = fake.seen(Carry::Odoh);
        assert_eq!(odoh.len(), 2);
        assert_ne!(odoh[0].body, odoh[1].body, "each sealed afresh");
    }

    /// The engine with the tables' keys, of which target A's has changed since ([9; 32] for [1; 32]): it answers 401.
    fn rotated() -> (Arc<Shared>, Arc<Fake>) {
        let (shared, fake) = resolving("");
        fake.rotates("target-a.test", [9; 32]);
        shared
            .resolver
            .set_refresh_delay(Duration::from_millis(300), Duration::from_millis(300));
        (shared, fake)
    }

    async fn wait_for(what: impl Fn() -> bool) {
        for _ in 0..200 {
            if what() {
                return;
            }
            tokio::time::sleep(Duration::from_millis(20)).await;
        }
    }

    /// Reviews S-C2 and S-M1: at a 401 the other pair carries the names; the key is fetched minutes later in the product,
    /// at the target's own addresses, by a lookup that does not wait for it, and by no preset.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn while_the_other_pair_carries_the_names_a_new_key_is_fetched_later_and_aside() {
        let (shared, fake) = rotated();
        let b = Some(v4(10, 53, 1, 2));
        assert_eq!(look_up(&shared, "one").await.0, b, "the second pair");
        assert_eq!(look_up(&shared, "two").await.0, b);
        assert_eq!(fake.fetches(), [], "nothing fetched with the lookups");
        // The status names what is missing: a check that takes any hold for a 401 is wrong (CI run 51237755030).
        let status = shared.resolver.status();
        assert!(
            status.contains("\nheld 0\nholds odoh ra ta key 1;\n"),
            "{status}"
        );
        let to_a = || {
            let seen = fake.seen(Carry::Odoh);
            seen.iter()
                .filter(|e| e.url.contains("target-a.test"))
                .count()
        };
        assert_eq!(to_a(), 1, "one 401, then the second pair alone");
        tokio::time::sleep(Duration::from_millis(320)).await;
        *lock(&fake.late_fetch) = [("target-a.test", 400)].into();
        let began = tokio::time::Instant::now();
        assert_eq!(look_up(&shared, "three").await.0, b);
        assert!(
            began.elapsed() < Duration::from_millis(200),
            "not waited for"
        );
        let fetched = fake.seen(Carry::Fetch);
        assert_eq!(fetched.len(), 1);
        assert_eq!(
            fetched[0].url,
            "https://target-a.test/.well-known/odohconfigs"
        );
        assert_eq!(fetched[0].addresses, [v4(192, 0, 2, 13)], "its own address");
        assert!(fetched[0].through.is_none());
        wait_for(|| shared.resolver.status().contains("\nholds \n")).await;
        shared.resolver.network_moved();
        let (address, way) = look_up(&shared, "four").await;
        assert_eq!(
            address,
            Some(v4(10, 53, 1, 1)),
            "the first pair, with its key"
        );
        assert_eq!(way, "odoh ra ta");
        assert_eq!(fake.fetches().len(), 1, "a new network keeps the key");
        assert_eq!(fake.seen(Carry::Doh), []);
        assert_eq!(fake.seen(Carry::Dot), []);
    }

    /// The audit of the old keys, "R": at a start no pair has a key. The first pair's is fetched at once, once for all the
    /// names, which wait for it and go by the pair, and none by an operator that sees address and name. The second
    /// target's comes minutes later, aside.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn at_a_start_names_wait_for_the_first_pairs_key_and_the_seconds_comes_later() {
        let (shared, fake) = starting("");
        shared
            .resolver
            .set_refresh_delay(Duration::from_millis(600), Duration::from_millis(600));
        *lock(&fake.late_fetch) = [("target-a.test", 300)].into();
        let names = ["one", "two", "three"].map(|name| look_up(&shared, name));
        let [one, two, three] = names;
        let (one, two, three) = tokio::join!(one, two, three);
        for (address, way) in [one, two, three] {
            assert_eq!(address, Some(v4(10, 53, 1, 1)));
            assert_eq!(way, "odoh ra ta");
        }
        assert_eq!(fake.fetches(), [("target-a.test".to_owned(), false)]);
        assert_eq!(
            fake.seen(Carry::Odoh).len(),
            3,
            "each name once, by the new key"
        );
        look_up(&shared, "four").await;
        assert_eq!(fake.fetches().len(), 1);
        tokio::time::sleep(Duration::from_millis(620)).await;
        assert_eq!(look_up(&shared, "five").await.0, Some(v4(10, 53, 1, 1)));
        tokio::task::yield_now().await;
        assert_eq!(fake.fetches()[1..], [("target-b.test".to_owned(), false)]);
        assert_eq!(fake.seen(Carry::Doh), []);
    }

    /// A key slower than the hedge: the second target does not see the phone's address for it.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_slow_key_does_not_have_the_second_pair_asked_too() {
        let (shared, fake) = starting("");
        *lock(&fake.late_fetch) = [("target-a.test", 700)].into();
        assert_eq!(look_up(&shared, "one").await.1, "odoh ra ta");
        assert_eq!(fake.fetches().len(), 1);
        assert_eq!(fake.seen(Carry::Odoh).len(), 1);
    }

    /// The audit's C1: a tool remembered from the last run carries nothing until a search confirms it. The key is then
    /// fetched directly, and the names go by the pair.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_tool_not_confirmed_yet_does_not_keep_the_key_away() {
        let (shared, fake) = starting("");
        *lock(&shared.chain) = Some(tool_chain());
        *lock(&fake.through) = Some(Does::Fail(Failure::Refused));
        for name in ["one", "two", "three"] {
            assert_eq!(look_up(&shared, name).await.1, "odoh ra ta");
        }
        let a = "target-a.test".to_owned();
        assert_eq!(fake.fetches(), [(a.clone(), true), (a, false)]);
        assert_eq!(fake.seen(Carry::Doh), []);
    }

    /// A tool that answers brings the key, and the target does not see the phone's address.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn the_key_comes_through_a_tool_that_answers_alone() {
        let (shared, fake) = starting("");
        *lock(&shared.chain) = Some(tool_chain());
        *lock(&fake.through) = Some(Does::Answer);
        assert_eq!(look_up(&shared, "one").await.1, "odoh ra ta");
        assert_eq!(fake.fetches(), [("target-a.test".to_owned(), true)]);
    }

    /// A tool that says nothing: after a second the key is fetched directly beside it.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_silent_tool_has_the_key_fetched_directly_after_a_second() {
        let (shared, fake) = starting("");
        *lock(&shared.chain) = Some(tool_chain());
        *lock(&fake.through_late) = Some(2_800);
        *lock(&fake.late_fetch) = [("target-a.test", 400)].into();
        let began = tokio::time::Instant::now();
        assert_eq!(look_up(&shared, "one").await.1, "odoh ra ta");
        assert_eq!(
            began.elapsed().as_millis() / 10,
            140,
            "400 ms after a second"
        );
        let a = "target-a.test".to_owned();
        assert_eq!(
            fake.fetches(),
            [(a.clone(), true), (a, false)],
            "and the second target sees nothing of it"
        );
        assert_eq!(fake.seen(Carry::Doh), []);
    }

    /// A chained app's question goes through the tool alone, and so does the fetch it needs, once.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_chained_apps_question_has_no_key_fetched_directly() {
        let (shared, fake) = starting("pairs ra>ta");
        *lock(&shared.chain) = Some(tool_chain());
        *lock(&fake.through) = Some(Does::Fail(Failure::Refused));
        let asked = hygiene::read(&app_query("www.example.com", 1))
            .unwrap_or_else(|| unreachable!("a query"));
        assert!(through_tool(&shared, &tool_chain(), &asked).await.is_none());
        assert_eq!(fake.fetches(), [("target-a.test".to_owned(), true)]);
        // What failed there does not keep a direct app's name waiting for the next try.
        assert_eq!(look_up(&shared, "one").await.1, "odoh ra ta");
    }

    /// The audit's C2: a network that drops the fetches and the relays, outside strict. The wait takes the place of the
    /// pairs' time: the names reach the way below within the lookup's deadline, and none the network's resolver.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_network_that_drops_the_fetches_and_the_relays_gets_no_name_in_plain() {
        let (shared, fake) = starting("");
        *lock(&fake.dropped) = vec![
            "target-a.test",
            "target-b.test",
            "relay-a.test",
            "relay-b.test",
        ];
        let (one, two) = tokio::join!(look_up(&shared, "one"), look_up(&shared, "two"));
        for (address, way) in [one, two] {
            assert_eq!(address, Some(v4(10, 53, 3, 3)));
            assert_eq!(way, "doh-target ta");
        }
        assert_eq!(fake.seen(Carry::Network).len(), 0);
        assert_eq!(
            fake.seen(Carry::Odoh).len(),
            0,
            "no pair asked without its key"
        );
        assert_eq!(fake.fetches().len(), 2, "each key once");
    }

    /// Both fetches fail at once: nothing is waited for, and the next names ask for no key before its time.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn fetches_that_are_refused_cost_a_name_no_wait() {
        let (shared, fake) = starting("");
        fake.does(Carry::Fetch, Does::Fail(Failure::Refused));
        let began = tokio::time::Instant::now();
        assert_eq!(look_up(&shared, "one").await.1, "doh-target ta");
        assert_eq!(look_up(&shared, "two").await.1, "doh-target ta");
        assert!(began.elapsed() < Duration::from_millis(300));
        assert_eq!(fake.fetches().len(), 2);
        let status = shared.resolver.status();
        assert!(
            status.contains("\nholds odoh ra ta key 15;odoh rb tb key 15;\n"),
            "{status}"
        );
    }

    /// The audit's M1: both keys change, and change again within four hours. With no pair left a key is fetched at once,
    /// and one pair carries the names each time.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn both_keys_changed_twice_within_four_hours_leave_no_name_without_a_pair() {
        let (shared, fake) = resolving("");
        for (round, n) in [("one", 20), ("two", 30)] {
            fake.rotates("target-a.test", [n; 32]);
            fake.rotates("target-b.test", [n + 1; 32]);
            for i in 0..3 {
                let (_, way) = look_up(&shared, &format!("{round}-{i}")).await;
                assert!(way.starts_with("odoh "), "{round} {i}: {way}");
            }
            // An hour passes, asleep.
            fake.clock.pass(3_600_000);
        }
        assert_eq!(fake.seen(Carry::Doh), []);
    }

    /// The audit's M2: two names on their way with the key of before when the new one comes in. The second's 401 says
    /// nothing of the new key; both names are asked again with it.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_late_401_of_the_old_key_does_not_cost_the_new_one() {
        for status in [401, 400] {
            let (shared, fake) = resolving("pairs ra>ta");
            fake.other_key.store(status, Ordering::Relaxed);
            fake.rotates("target-a.test", [9; 32]);
            *lock(&fake.late_relay) = Some(("relay-a.test".into(), 200));
            let second = async {
                tokio::time::sleep(Duration::from_millis(100)).await;
                look_up(&shared, "two").await
            };
            let (one, two) = tokio::join!(look_up(&shared, "one"), second);
            assert_eq!(
                (one.1.as_str(), two.1.as_str()),
                ("odoh ra ta", "odoh ra ta")
            );
            assert_eq!(fake.fetches().len(), 1);
            assert_eq!(fake.seen(Carry::Odoh).len(), 4, "each name twice");
            assert_eq!(look_up(&shared, "three").await.1, "odoh ra ta");
            assert_eq!(fake.seen(Carry::Doh), []);
        }
    }

    /// A key that comes after the wait: the name went below, the next go by the pair.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_key_later_than_the_wait_serves_the_next_names() {
        let (shared, fake) = starting("pairs ra>ta");
        *lock(&fake.late_fetch) = [("target-a.test", 2_150)].into();
        let began = tokio::time::Instant::now();
        assert_eq!(look_up(&shared, "one").await.1, "doh-target ta");
        assert_eq!(began.elapsed().as_millis() / 10, 200);
        wait_for(|| !shared.resolver.keys_held().is_empty()).await;
        for name in ["two", "three"] {
            assert_eq!(look_up(&shared, name).await.1, "odoh ra ta");
        }
        assert_eq!(fake.fetches().len(), 1);
    }

    /// The audit's M4: the first relay is silent and the second target's key comes late: the names wait for the pair that
    /// can carry them.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn with_the_first_relay_dropped_names_wait_for_the_second_pairs_key() {
        let (shared, fake) = starting("");
        *lock(&fake.dropped) = vec!["relay-a.test"];
        *lock(&fake.late_fetch) = [("target-b.test", 900)].into();
        let (one, two) = tokio::join!(look_up(&shared, "one"), look_up(&shared, "two"));
        assert_eq!(
            (one.1.as_str(), two.1.as_str()),
            ("odoh rb tb", "odoh rb tb")
        );
        assert_eq!(fake.seen(Carry::Doh), []);
    }

    /// The audit's M5: nothing is fetched where no name goes by a pair: the user's own resolver, "only this resolver", and
    /// a default tunnel, whose names go to its own server.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn no_key_is_fetched_where_no_name_goes_by_a_pair() {
        for setting in ["choice preset pdoh", "choice preset pdoh\nonly 1"] {
            let (shared, fake) = starting(setting);
            assert_eq!(look_up(&shared, "one").await.1, "choice");
            assert_eq!(fake.fetches(), [], "{setting}");
        }
        let (shared, fake) = starting("");
        let query = app_query("www.example.com", 1);
        let _ = answer_unnamed(&shared, &query, false, &LookupRoute::Tunnel(7)).await;
        assert_eq!(fake.fetches(), []);
    }

    /// Behind a portal the fetches fail; the sign-in has them made again at once, and so has a proxy's way that opens.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_sign_in_and_a_proxys_way_have_the_keys_fetched_again_at_once() {
        let (shared, fake) = starting("");
        shared.resolver.network(true, false, "");
        fake.does(Carry::Fetch, Does::Fail(Failure::Tampered));
        assert_eq!(look_up(&shared, "one").await.1, "doh-target ta");
        assert_eq!(look_up(&shared, "two").await.1, "doh-target ta");
        assert_eq!(fake.fetches().len(), 2);
        shared.resolver.network(false, true, "");
        assert_eq!(look_up(&shared, "three").await.1, "doh-target ta");
        assert_eq!(fake.fetches().len(), 4, "tried again after the sign-in");
        fake.does(Carry::Fetch, Does::Answer);
        assert_eq!(look_up(&shared, "four").await.1, "doh-target ta");
        shared.resolver.ways_changed();
        assert_eq!(look_up(&shared, "five").await.1, "odoh ra ta");
    }

    /// The network's callbacks come after the first names have begun (the audit's m1): the fetch under way is the one the
    /// new network waits for.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_change_of_network_during_the_wait_makes_no_second_fetch() {
        let (shared, fake) = starting("");
        *lock(&fake.late_fetch) = [("target-a.test", 400)].into();
        let moved = async {
            tokio::time::sleep(Duration::from_millis(100)).await;
            shared.resolver.network_moved();
        };
        let ((address, _), ()) = tokio::join!(look_up(&shared, "one"), moved);
        assert_eq!(address, Some(v4(10, 53, 1, 1)));
        assert_eq!(fake.fetches().len(), 1);
    }

    /// The keys go to the engine that takes over by their target's host: its pack may order the targets otherwise, or know
    /// one no more.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_new_engine_with_another_pack_takes_the_keys_of_the_targets_it_knows() {
        let (shared, _) = resolving("");
        let held = shared.resolver.keys_held();
        assert_eq!(held.len(), 3);
        let (next, fake) = starting("");
        let (relays, targets, pairs, presets) = tables();
        let mut lines: Vec<&str> = targets.lines().take(2).collect();
        lines.reverse();
        let targets = lines.join("\n") + "\n";
        let catalogue = Catalogue::parse(&relays, &targets, &pairs, &presets);
        next.resolver
            .set(Some(Arc::new(DnsConfig::read(catalogue, ""))));
        for (host, n) in [("target-a.test", 1), ("target-b.test", 2)] {
            fake.rotates(host, [n; 32]);
        }
        next.resolver.take_over(held);
        assert_eq!(next.resolver.keys_held().len(), 2);
        assert_eq!(look_up(&next, "one").await.1, "odoh ra ta");
        *lock(&fake.dropped) = vec!["relay-a.test"];
        assert_eq!(look_up(&next, "two").await.1, "odoh rb tb");
        assert_eq!(fake.fetches(), [], "each at its own place");
    }

    /// The status's line of what is held or missing.
    fn holds(shared: &Shared) -> String {
        let status = shared.resolver.status();
        let line = status.lines().find_map(|l| l.strip_prefix("holds "));
        line.unwrap_or_default().to_owned()
    }

    /// A chained app's question that goes through the tool alone.
    async fn chained(shared: &Arc<Shared>, name: &str) -> bool {
        let asked = hygiene::read(&app_query(&format!("{name}.example.com"), 65));
        let asked = asked.unwrap_or_else(|| unreachable!("a query"));
        through_tool(shared, &tool_chain(), &asked).await.is_some()
    }

    fn fetched(hosts: &[(&str, bool)]) -> Vec<(String, bool)> {
        hosts.iter().map(|(h, t)| ((*h).to_owned(), *t)).collect()
    }

    /// The review of 2026-12-23, finding 1: at a start the network lets the keys through, however late, and drops the
    /// relays. The pairs' waits and their exchanges together keep to the pairs' time, and the way below still answers within
    /// the lookup's: no name reaches the network's resolver, and in strict none fails. The silent pairs are held after.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn with_the_relays_dropped_after_a_wait_for_the_keys_the_way_below_still_answers() {
        for setting in ["", "strict 1"] {
            for (fetch, drop_after) in [(200, 2_500), (400, 3_000), (900, 3_000), (1_900, 3_000)] {
                let (shared, fake) = starting(setting);
                *lock(&fake.dropped) = vec!["relay-a.test", "relay-b.test"];
                fake.drop_after.store(drop_after, Ordering::Relaxed);
                *lock(&fake.late_fetch) =
                    [("target-a.test", fetch), ("target-b.test", fetch)].into();
                *lock(&fake.late_relay) = Some(("doh-a.test".into(), 700));
                let (address, way) = look_up(&shared, "one").await;
                assert_eq!(
                    (address, way.as_str()),
                    (Some(v4(10, 53, 3, 3)), "doh-target ta"),
                    "{setting} {fetch} {drop_after}"
                );
                assert_eq!(fake.seen(Carry::Network), []);
                // The pairs run on, and what they say of the network counts.
                tokio::time::sleep(Duration::from_secs(3)).await;
                let held = holds(&shared);
                assert!(held.contains("odoh ra ta failed"), "{held}");
                assert!(held.contains("odoh rb tb failed"), "{held}");
                let asked = fake.seen(Carry::Odoh).len();
                assert_eq!(look_up(&shared, "two").await.1, "doh-target ta");
                assert_eq!(fake.seen(Carry::Odoh).len(), asked);
            }
        }
    }

    /// The same with the user's tool on: beside the silent pairs the next step is the one of the ladder's order, Oblivious
    /// DoH through the tool, and no operator that sees address and name is asked. A tool that refuses ends its steps at
    /// once, and the way below has its turn, though the pairs are still under way.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn beside_silent_pairs_the_tool_comes_before_the_ways_below() {
        for (tool, way) in [
            (Does::Answer, "odoh-tool ra ta"),
            (Does::Fail(Failure::Refused), "doh-target ta"),
        ] {
            let (shared, fake) = starting("");
            *lock(&shared.chain) = Some(tool_chain());
            *lock(&fake.through) = Some(tool);
            *lock(&fake.dropped) = vec!["relay-a.test", "relay-b.test"];
            fake.drop_after.store(3_000, Ordering::Relaxed);
            *lock(&fake.late_fetch) = [("target-a.test", 900), ("target-b.test", 900)].into();
            assert_eq!(look_up(&shared, "one").await.1, way);
            assert_eq!(fake.seen(Carry::Network), []);
            assert_eq!(fake.seen(Carry::Doh).is_empty(), tool == Does::Answer);
        }
    }

    /// The tool looks up its server on a network that drops the relays, and carries nothing before it has the answer: it gets it
    /// by the way below the pairs once they had their time, in strict too, never through itself nor from the network's
    /// resolver. Another app's lookup does ask the tool then (ADR 0042, point 5, says what that costs).
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn the_tools_own_lookup_never_waits_for_the_tool() {
        const TOOL: Option<u32> = Some(10_200);
        for setting in ["", "strict 1"] {
            let (shared, fake) = resolving(setting);
            *lock(&shared.chain) = Some(tool_chain());
            *lock(&fake.through_late) = Some(60_000);
            *lock(&fake.dropped) = vec!["relay-a.test", "relay-b.test"];
            fake.drop_after.store(3_000, Ordering::Relaxed);
            let query = app_query("server.example.com", 1);
            let began = tokio::time::Instant::now();
            let answered = read(answer(&shared, &query, false, TOOL).await);
            assert_eq!(answered, (Some(v4(10, 53, 3, 3)), 0), "{setting}");
            assert!(began.elapsed() <= PAIRS_TIME, "{:?}", began.elapsed());
            assert_eq!(through(&fake), 0, "asked through itself");
            assert_eq!(fake.seen(Carry::Network), []);
            let query = app_query("site.example.com", 1);
            let _ = answer(&shared, &query, false, Some(10_300)).await;
            assert_ne!(through(&fake), 0, "another app's asks the tool");
        }
    }

    /// Finding 2, review S-C2 again: the second pair, asked beside a slow first one, meets a 401. Its key's fetch waits its
    /// minutes all the same, or the target would have the phone's address in the moment of a name it chose.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_401_to_a_hedged_name_has_no_key_fetched_at_once() {
        let (shared, fake) = resolving("");
        *lock(&fake.late_relay) = Some(("relay-a.test".into(), 900));
        fake.rotates("target-b.test", [8; 32]);
        for name in ["one", "two"] {
            assert_eq!(look_up(&shared, name).await.1, "odoh ra ta");
        }
        assert_eq!(fake.fetches(), []);
        fake.clock.pass(11 * 60_000);
        look_up(&shared, "three").await;
        assert_eq!(fake.fetches(), fetched(&[("target-b.test", false)]));
    }

    /// Finding 3: the second pair's key comes in before the first's, and its relay is dropped. The wait for the first goes
    /// on: a key says nothing of the way to a relay.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn the_second_pairs_key_does_not_end_the_wait_for_the_firsts() {
        let (shared, fake) = starting("");
        *lock(&fake.dropped) = vec!["relay-b.test"];
        *lock(&fake.late_fetch) = [("target-a.test", 1_800), ("target-b.test", 100)].into();
        let began = tokio::time::Instant::now();
        assert_eq!(look_up(&shared, "one").await.1, "odoh ra ta");
        assert_eq!(began.elapsed().as_millis() / 10, 180);
        assert_eq!(fake.seen(Carry::Doh), []);
    }

    /// A first key that never comes: the second pair, its key fetched after a second and a half, carries the name.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_first_key_that_does_not_come_leaves_the_name_to_the_second_pair() {
        let (shared, fake) = starting("");
        *lock(&fake.dropped) = vec!["target-a.test"];
        *lock(&fake.late_fetch) = [("target-b.test", 200)].into();
        let began = tokio::time::Instant::now();
        assert_eq!(look_up(&shared, "one").await.1, "odoh rb tb");
        assert_eq!(began.elapsed().as_millis() / 10, 170);
    }

    /// Finding 4: a chained app's question has a key fetched through the tool alone, and the tool says nothing. A direct
    /// app's name asked meanwhile has it fetched by itself, and goes by the pair.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_chained_question_does_not_keep_a_direct_name_from_its_key() {
        for after in [100, 2_200, 2_900, 3_100] {
            let (shared, fake) = starting("");
            *lock(&shared.chain) = Some(tool_chain());
            *lock(&fake.through) = Some(Does::Fail(Failure::Timeout));
            *lock(&fake.through_late) = Some(3_000);
            let direct = async {
                tokio::time::sleep(Duration::from_millis(after)).await;
                look_up(&shared, "one").await
            };
            let (_, (_, way)) = tokio::join!(chained(&shared, "www"), direct);
            assert_eq!(way, "odoh ra ta", "asked after {after} ms");
            assert_eq!(fake.seen(Carry::Network), []);
            let below = fake.seen(Carry::Doh);
            assert!(below.iter().all(|e| e.through.is_some()));
        }
    }

    /// The review's minor 8: chained apps' questions whose fetches fail have a key fetched again after fifteen seconds, not
    /// each of them.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn chained_questions_do_not_each_have_a_key_fetched() {
        let (shared, fake) = starting("");
        *lock(&shared.chain) = Some(tool_chain());
        *lock(&fake.through) = Some(Does::Fail(Failure::Refused));
        for round in 1..=2 {
            for i in 0..10 {
                assert!(!chained(&shared, &format!("w{round}-{i}")).await);
            }
            assert_eq!(fake.fetches().len(), 2 * round, "one for each target");
            tokio::time::sleep(Duration::from_secs(16)).await;
        }
    }

    /// A chained app's question that finds the other target's fetch due has it made through the tool alone too, and where the
    /// tool brings nothing, not directly.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_chained_questions_fetch_aside_never_goes_directly() {
        let (shared, fake) = resolving("");
        *lock(&shared.chain) = Some(tool_chain());
        let key = shared.resolver.keys_held().swap_remove(0);
        assert_eq!(key.0, "target-a.test");
        lock(&shared.resolver.keys).clear();
        shared.resolver.take_over(vec![key]);
        shared
            .resolver
            .set_refresh_delay(Duration::ZERO, Duration::ZERO);
        fake.does(Carry::Fetch, Does::Fail(Failure::Refused));
        assert!(chained(&shared, "one").await);
        tokio::time::sleep(Duration::from_secs(5)).await;
        assert_eq!(fake.fetches(), fetched(&[("target-b.test", true)]));
    }

    /// Finding 5: until a search confirms the remembered tool it refuses everything, and the pairs through it are held. Once
    /// it is there they are asked at once.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_tool_confirmed_carries_the_next_name_whatever_held_its_pairs() {
        let (shared, fake) = resolving("");
        *lock(&shared.chain) = Some(tool_chain());
        *lock(&fake.through) = Some(Does::Fail(Failure::Refused));
        *lock(&fake.refused) = vec!["relay-a.test", "relay-b.test"];
        assert_eq!(look_up(&shared, "one").await.1, "doh-target ta");
        *lock(&fake.through) = Some(Does::Answer);
        assert_eq!(look_up(&shared, "two").await.1, "doh-target ta", "held");
        shared.resolver.tool_moved();
        assert_eq!(look_up(&shared, "three").await.1, "odoh-tool ra ta");
    }

    /// A target that answers 400 to a key it no longer holds, as odoh-server-go does: the key goes, and the names go by the
    /// new one. To a young key a 400 is a failure of the way, as before: no target has a key fetched again and again by it.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_400_to_an_old_key_is_taken_for_another_key_and_to_a_young_one_is_not() {
        let (shared, fake) = resolving("pairs ra>ta");
        fake.other_key.store(400, Ordering::Relaxed);
        fake.rotates("target-a.test", [9; 32]);
        assert_eq!(look_up(&shared, "one").await.1, "odoh ra ta");
        assert_eq!(fake.fetches().len(), 1);
        fake.rotates("target-a.test", [10; 32]);
        for name in ["two", "three"] {
            assert_eq!(look_up(&shared, name).await.1, "doh-target ta");
        }
        assert_eq!(fake.fetches().len(), 1);
        // The engine's own question has the same answer, and holds the pair.
        wait_for(|| !holds(&shared).is_empty()).await;
        assert_eq!(holds(&shared), "odoh ra ta failed 5 of 5;");
    }

    /// The review's minor 9: a phone's clock that stands still in its sleep would call a key of the evening young in the
    /// morning, and its 401 a failure to wait after.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_key_of_the_evening_is_no_young_one_in_the_morning() {
        for (asleep, way) in [(0, "doh-target ta"), (8 * 3_600_000, "odoh ra ta")] {
            let (shared, fake) = starting("pairs ra>ta");
            assert_eq!(look_up(&shared, "one").await.1, "odoh ra ta");
            fake.rotates("target-a.test", [10; 32]);
            fake.clock.pass(asleep);
            assert_eq!(look_up(&shared, "two").await.1, way);
        }
    }

    /// The review's minor 6: a lookup that began with the table before comes to its pair after another table was set, in
    /// which the target's place is another's. It fetches nothing there, and no key ends at the wrong target.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_lookup_of_the_table_before_leaves_no_key_in_the_new_one() {
        let (shared, fake) = resolving("");
        let before = shared.resolver.config();
        let before = before.unwrap_or_else(|| unreachable!("the table"));
        let (relays, targets, pairs, presets) = tables();
        let mut lines: Vec<&str> = targets.lines().take(2).collect();
        lines.reverse();
        let targets = lines.join("\n") + "\n";
        let catalogue = Catalogue::parse(&relays, &targets, &pairs, &presets);
        let now = DnsConfig::read(catalogue, "");
        shared.resolver.set(Some(Arc::new(now)));
        assert_eq!(shared.resolver.keys_held(), [], "of the table before");
        let asked = hygiene::read(&app_query("old.example.com", 1));
        let asked = asked.unwrap_or_else(|| unreachable!("a query"));
        let got = attempt(&shared, &before, Step::Pair(0), &asked, None, false, false).await;
        assert_eq!(got, Err(Failure::Key));
        assert_eq!(fake.fetches(), []);
        assert_eq!(look_up(&shared, "one").await.1, "odoh ra ta");
        let held = shared.resolver.keys_held();
        assert_eq!(held.len(), 1);
        assert_eq!(held[0].0, "target-a.test");
    }

    /// The review's minor 10: the fetches hang on a network that lets nothing through, and the phone moves to another. The
    /// next name has its key fetched there, and does not go below since the old fetches have had their time.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn fetches_that_hang_on_the_network_before_do_not_keep_the_keys_from_this_one() {
        let (shared, fake) = starting("");
        *lock(&fake.dropped) = ["target-a.test", "target-b.test"]
            .into_iter()
            .chain(DROPPED)
            .collect();
        fake.drop_after.store(3_000, Ordering::Relaxed);
        let second = async {
            tokio::time::sleep(Duration::from_millis(2_300)).await;
            lock(&fake.dropped).clear();
            shared.resolver.network_moved();
            look_up(&shared, "two").await
        };
        let (_, (_, way)) = tokio::join!(look_up(&shared, "one"), second);
        assert_eq!(way, "odoh ra ta");
    }

    /// Fetches that failed are made again at once on another network.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn another_network_has_a_failed_fetch_made_again_at_once() {
        let (shared, fake) = starting("pairs ra>ta");
        fake.does(Carry::Fetch, Does::Fail(Failure::Refused));
        assert_eq!(look_up(&shared, "one").await.1, "doh-target ta");
        fake.does(Carry::Fetch, Does::Answer);
        assert_eq!(look_up(&shared, "two").await.1, "doh-target ta");
        shared.resolver.network_moved();
        assert_eq!(look_up(&shared, "three").await.1, "odoh ra ta");
    }

    /// A wait's end is the first one's, whatever fetch follows in it: here the network changes while the first is under way,
    /// which then fails and counts for nothing.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_second_fetch_in_a_wait_does_not_lengthen_it() {
        let (shared, fake) = starting("pairs ra>ta");
        fake.does(Carry::Fetch, Does::Fail(Failure::Refused));
        *lock(&fake.late_fetch) = [("target-a.test", 1_200)].into();
        let moved = async {
            tokio::time::sleep(Duration::from_secs(1)).await;
            shared.resolver.network_moved();
        };
        let began = tokio::time::Instant::now();
        let ((address, _), ()) = tokio::join!(look_up(&shared, "one"), moved);
        assert_eq!(address, Some(v4(10, 53, 3, 3)));
        assert_eq!(began.elapsed().as_millis() / 10, 200);
        assert_eq!(fake.fetches().len(), 2);
    }

    /// A pair with a key whose relay does not answer carries no names: the other's key is fetched at once.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_held_pair_with_its_key_does_not_put_off_the_others() {
        let (shared, fake) = resolving("");
        let key = shared.resolver.keys_held().swap_remove(1);
        assert_eq!(key.0, "target-b.test");
        lock(&shared.resolver.keys).clear();
        shared.resolver.take_over(vec![key]);
        lock(&shared.resolver.ladder).failed(
            Step::Pair(1),
            Failure::Timeout,
            shared.resolver.now(),
        );
        assert_eq!(look_up(&shared, "one").await.1, "odoh ra ta");
        assert_eq!(fake.fetches(), fetched(&[("target-a.test", false)]));
    }

    /// The tool says after more than its second that it cannot, or answers after the direct fetch failed: either way the key
    /// that comes is taken.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn of_the_tools_fetch_and_the_direct_one_beside_it_the_one_that_brings_the_key_counts() {
        for (tool, tool_late, refused) in [
            (Does::Fail(Failure::Timeout), 1_200, vec![]),
            (Does::Answer, 1_800, vec!["target-a.test"]),
        ] {
            let (shared, fake) = starting("pairs ra>ta");
            *lock(&shared.chain) = Some(tool_chain());
            *lock(&fake.through) = Some(tool);
            *lock(&fake.through_late) = Some(tool_late);
            *lock(&fake.late_fetch) = [("target-a.test", 400)].into();
            *lock(&fake.refused) = refused;
            assert_eq!(look_up(&shared, "one").await.1, "odoh ra ta", "{tool:?}");
            let a = "target-a.test";
            assert_eq!(fake.fetches(), fetched(&[(a, true), (a, false)]));
        }
    }

    /// The minutes a fetch aside waits, as ADR 0042, point 5, and PRIVACY.md give them.
    #[test]
    fn a_fetch_aside_waits_two_to_ten_minutes() {
        assert_eq!(
            (REFRESH_DELAY.0.as_secs(), REFRESH_DELAY.1.as_secs()),
            (120, 600)
        );
        assert!(KEY_HEDGE > TOOL_ALONE);
        assert!(PAIRS_TIME < LOOKUP_DEADLINE);
    }

    #[tokio::test(flavor = "current_thread")]
    async fn dns_over_tcp_to_the_tunnels_dns_address_is_answered_by_the_resolver() {
        use tokio::io::{AsyncReadExt, AsyncWriteExt};
        let (shared, fake) = resolving("");
        let mut stream = connect_lookups(&shared, TcpLookups::Encrypted(None))
            .await
            .unwrap_or_else(|_| unreachable!("connects"));
        let query = app_query("tcp.example.com", 1);
        let mut framed = u16::try_from(query.len())
            .unwrap_or(0)
            .to_be_bytes()
            .to_vec();
        framed.extend_from_slice(&query);
        stream
            .write_all(&framed)
            .await
            .unwrap_or_else(|_| unreachable!("written"));
        let mut length = [0u8; 2];
        stream
            .read_exact(&mut length)
            .await
            .unwrap_or_else(|_| unreachable!("read"));
        let mut got = vec![0u8; usize::from(u16::from_be_bytes(length))];
        stream
            .read_exact(&mut got)
            .await
            .unwrap_or_else(|_| unreachable!("read"));
        assert_eq!(read(Some(got)).0, Some(v4(10, 53, 1, 1)));
        assert_eq!(fake.seen(Carry::Odoh).len(), 1);
        assert_eq!(fake.seen(Carry::Network).len(), 0);
    }

    #[tokio::test(flavor = "current_thread")]
    async fn a_chained_apps_other_question_goes_encrypted_through_the_tool() {
        let (shared, fake) = resolving("");
        let chain = Arc::new(Chain {
            proxy: SocketAddr::from(([127, 0, 0, 1], 10_808)),
            credentials: None,
            tool: 10_200,
            apps: None,
            udp: true,
            log_destinations: false,
        });
        let asked = hygiene::read(&app_query("txt.example.com", 16))
            .unwrap_or_else(|| unreachable!("a query"));
        let got = through_tool(&shared, &chain, &asked).await;
        assert!(got.is_some());
        let odoh = fake.seen(Carry::Odoh);
        assert_eq!(odoh.len(), 1);
        assert_eq!(
            odoh[0].through.as_ref().map(|t| t.proxy),
            Some(SocketAddr::from(([127, 0, 0, 1], 10_808))),
            "through the tool"
        );
        assert_eq!(fake.seen(Carry::Network).len(), 0);
    }

    /// Option B's prototype (its plan's audit, C1): a direct app's connection to a stand-in is resolved by option A's own
    /// rungs and plain rule, the network's resolver in plain only for the tool's own name, never for another.
    #[cfg(feature = "standins-b")]
    #[tokio::test(flavor = "current_thread")]
    async fn bs_direct_dial_resolves_by_as_rungs_and_plain_rule() {
        let (shared, fake) = resolving("");
        *lock(&shared.chain) = Some(tool_chain());
        shared.tool_name_for_tests("vpn.tool.example");
        ways_blocked(&fake);
        *lock(&fake.through) = Some(Does::Fail(Failure::Refused));
        let resolve = |name: &'static str| {
            use super::super::standins_b::{AWay, resolve_direct};
            let shared = Arc::clone(&shared);
            async move { resolve_direct(&shared, Some(10_123), name, AWay::Unnamed).await }
        };
        assert_eq!(resolve("other.example").await, Vec::<IpAddr>::new());
        assert_eq!(
            fake.seen(Carry::Network).len(),
            0,
            "never to the network's resolver in plain"
        );
        assert_eq!(resolve("vpn.tool.example").await, [v4(10, 53, 5, 5)]);
        assert_eq!(
            fake.seen(Carry::Network).len(),
            1,
            "the tool's own name alone"
        );
    }

    /// What option B adds at a new name where Oblivious `DoH` and the targets' own `DoH` are dropped and held (its lab's way
    /// direct-censored; run 52082536132): the lookup is A's, one question to the preset that answers and no wait beside it, and
    /// the connection asks once more where nothing kept the answer, by the same preset at once, or not at all where it is kept.
    #[cfg(feature = "standins-b")]
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn b_adds_one_lookup_and_no_wait_where_the_ways_above_are_dropped() {
        use super::super::standins_b::{AWay, answer as unnamed_b, gave_stand_in, resolve_direct};
        const ONE: u128 = 5;
        let (shared, fake) = resolving("");
        *lock(&shared.chain) = Some(tool_chain());
        *lock(&fake.through) = Some(Does::Fail(Failure::Refused));
        *lock(&fake.dropped) = DROPPED.to_vec();
        *lock(&fake.direct_late) = Some(5);
        let asked = || {
            let seen = lock(&fake.seen);
            let names = seen.iter().filter(|e| !e.own && e.through.is_none());
            names.map(|e| e.host.clone()).collect::<Vec<_>>()
        };
        // A's first name waits the dropped ways out, asked again as Android asks, and holds them.
        let mut waits = Vec::new();
        while waits.last() != Some(&ONE) && waits.len() < 5 {
            waits.push(no_app(&shared, &format!("first{}", waits.len())).await.2);
        }
        assert!(waits[0] > 1_000 && waits.last() == Some(&ONE), "{waits:?}");
        let from = asked().len();
        assert_eq!(no_app(&shared, "a").await.2, ONE, "A's next, {waits:?}");
        let preset = asked().split_off(from);
        assert_eq!(preset.len(), 1, "{preset:?}");
        shared.standins_b_command("mode auto");
        let way = LookupRoute::Encrypted(Some(tool_chain()));
        for (name, kept) in [
            ("public-new.example.com", false),
            ("public-kept.example.com", true),
        ] {
            let from = asked().len();
            let began = tokio::time::Instant::now();
            let query = app_query(name, 1);
            let given = unnamed_b(&shared, &query, false, (Some(AID_DNS), &way)).await;
            assert!(given.is_some_and(|answer| gave_stand_in(&answer)), "{name}");
            assert_eq!(asked().split_off(from), preset, "{name}'s lookup");
            assert_eq!(began.elapsed().as_millis(), ONE, "{name}'s lookup");
            if !kept {
                shared.resolver.forget_answers();
            }
            let from = asked().len();
            let began = tokio::time::Instant::now();
            let addresses = resolve_direct(&shared, Some(10_300), name, AWay::Unnamed).await;
            assert_eq!(addresses, [v4(198, 51, 100, 7)], "{name}");
            let again = if kept { Vec::new() } else { preset.clone() };
            assert_eq!(asked().split_off(from), again, "{name}'s connection");
            let took = began.elapsed().as_millis();
            assert_eq!(took, if kept { 0 } else { ONE }, "{name}'s connection");
        }
    }

    /// Option B's prototype, step 7 (ADR 0058, decision 4's third rung): the chained tool's own TCP and UDP to a B
    /// stand-in, dialled to the address option A's way gave its name, teach the name as the tool's flow to that address
    /// would under A, so that a lookup Android names no app for then asks it of the network's resolver in plain once
    /// nothing else answers. No other name goes so: one another app's flow was named by, one the tool's flow carried for
    /// a chained app's request, one A's way gave no address (B's `fetch off` gives a stand-in before any answer), nor one
    /// the tool reached while an app's own lookup says the phone's resolver names apps.
    #[cfg(feature = "standins-b")]
    #[tokio::test(flavor = "current_thread")]
    async fn bs_tool_teaches_the_plain_rung_its_own_names_alone() -> std::io::Result<()> {
        use super::super::standins_b::{UdpB, dial_direct, udp_way};
        const TOOL: u32 = 10_200;
        const OTHER: u32 = 10_321;
        let listener = tokio::net::TcpListener::bind((Ipv4Addr::LOCALHOST, 0)).await?;
        let port = listener.local_addr()?.port();
        let (shared, fake) = resolving("");
        super::super::standins_b::tests::reach_loopback(&shared);
        *lock(&shared.chain) = Some(tool_chain());
        ways_blocked(&fake);
        *lock(&fake.through) = Some(Does::Fail(Failure::Refused));
        shared.lookup_asked(Some(AID_DNS));
        // `name`'s B stand-in at the listener's port; with `kept`, its answer on A's way, the loopback, kept.
        let stand_in = |name: &str, kept: bool| {
            if kept {
                let answer = answer_with(&app_query(name, 1), Ipv4Addr::LOCALHOST);
                shared
                    .resolver
                    .keep_for_tests(&answer, shared.clock.since_boot());
            }
            let at = lock(&shared.stand_ins)
                .address_b(name)
                .unwrap_or(Ipv4Addr::UNSPECIFIED);
            SocketAddr::new(IpAddr::V4(at), port)
        };
        let dialled = |uid: u32, to: SocketAddr| {
            let shared = Arc::clone(&shared);
            async move {
                matches!(
                    dial_direct(
                        &shared,
                        Some(uid),
                        (&super::super::tcp::FlowNumber::default(), to)
                    )
                    .await,
                    Some((Ok(_), false))
                )
            }
        };
        assert!(dialled(TOOL, stand_in("tcp.tool.example", true)).await);
        let (_accepted, _) = listener.accept().await?;
        let udp = udp_way(
            &shared,
            Some(TOOL),
            stand_in("udp.tool.example", true),
            None,
        )
        .await;
        assert!(matches!(udp, Some(UdpB::Direct(..))), "{udp:?}");
        // Another app's flow, dialled and begun: it names its name, which the tool's own then never teaches.
        let site = stand_in("site.example", true);
        assert!(dialled(OTHER, site).await);
        let (_accepted, _) = listener.accept().await?;
        let _ = shared.begin(site, Some(OTHER));
        assert!(dialled(TOOL, site).await);
        let (_accepted, _) = listener.accept().await?;
        // A chained app's connection asks the tool for the name, whose direct flow carries it.
        let carried = stand_in("carried.example", true);
        assert!(shared.tool_target(Some(10_123), carried).is_some());
        assert!(dialled(TOOL, carried).await);
        let (_accepted, _) = listener.accept().await?;
        // No address on A's way: the tool's connection is refused, and its datagrams too.
        assert!(!dialled(TOOL, stand_in("unanswered.example", false)).await);
        let unanswered =
            udp_way(&shared, Some(TOOL), stand_in("unsent.example", false), None).await;
        assert!(
            matches!(unanswered, Some(UdpB::Refused(_))),
            "{unanswered:?}"
        );
        // An app's own lookup in the last minute: the resolver's answers teach nothing, nor do B's stand-ins.
        shared.lookup_asked(Some(OTHER));
        assert!(dialled(TOOL, stand_in("late.example", true)).await);
        let (_accepted, _) = listener.accept().await?;
        assert_eq!(fake.seen(Carry::Network).len(), 0, "nothing in plain yet");
        let dns = SocketAddr::new(IpAddr::V4(shared.addresses.dns4), 53);
        let Some(way) = shared.lookup_route(Some(AID_DNS), packet::UDP, dns) else {
            unreachable!("a lookup's way")
        };
        let mut plain = Vec::new();
        for name in [
            "tcp.tool.example",
            "udp.tool.example",
            "site.example",
            "carried.example",
            "unanswered.example",
            "unsent.example",
            "late.example",
        ] {
            let before = fake.seen(Carry::Network).len();
            let _ = answer_unnamed(&shared, &app_query(name, AAAA_KIND), false, &way).await;
            if fake.seen(Carry::Network).len() > before {
                plain.push(name);
            }
            assert_eq!(
                shared.tool_connected_to(name),
                plain.last() == Some(&name),
                "{name}"
            );
        }
        assert_eq!(plain, ["tcp.tool.example", "udp.tool.example"]);
        Ok(())
    }

    /// The exchanges the fake Kotlin side saw from the `from`th on: each one's carry, whether it went through the tool,
    /// and its host.
    #[cfg(feature = "standins-b")]
    fn asked_since(fake: &Fake, from: usize) -> Vec<(u8, bool, String)> {
        lock(&fake.seen)
            .get(from..)
            .unwrap_or_default()
            .iter()
            .map(|e| (e.carry as u8, e.through.is_some(), e.host.clone()))
            .collect()
    }

    /// Option B's prototype, step 8 (its plan's audit, C1): under `forced-all` a direct app's own lookup asks exactly what
    /// option A asks for it, the encrypted resolver's ladder for the app, and with the fetch off nothing. A connection to
    /// a stand-in only apps' own lookups were given resolves its name on that same way, its plain fallback outside strict
    /// included, as A's next lookup of the app would; never by the way of a lookup Android names no app for, whose rungs
    /// (the encrypted ways without the tool's pairs, the tool's path, a default tunnel) A never sends an app's own name
    /// to, and whose plain rung differs.
    #[cfg(feature = "standins-b")]
    #[tokio::test(flavor = "current_thread")]
    async fn bs_forced_all_sends_an_apps_own_name_only_where_a_does() {
        use super::super::standins_b::{UdpB, answer as unnamed_b, answer_own, udp_way};
        const DIRECT: u32 = 10_321;
        let (shared, fake) = resolving("");
        *lock(&shared.chain) = Some(tool_chain());
        shared.standins_b_command("mode forced-all");
        let seen = || lock(&fake.seen).len();
        let dns = SocketAddr::new(IpAddr::V4(shared.addresses.dns4), 53);
        let Some(no_app) = shared.lookup_route(Some(AID_DNS), packet::UDP, dns) else {
            unreachable!("a lookup's way")
        };
        // The stand-in `name`'s lookup was given, the fetch off: by the app's own lookup, or by one of no app.
        let given = async |name: &str, own: bool| {
            let query = app_query(name, 1);
            let answer = if own {
                answer_own(&shared, &query, false, Some(DIRECT)).await
            } else {
                unnamed_b(&shared, &query, false, (Some(AID_DNS), &no_app)).await
            };
            let at = read(answer).0.unwrap_or(IpAddr::from([0, 0, 0, 0]));
            assert!(crate::standins::is_stand_in(at), "{name}");
            SocketAddr::new(at, 443)
        };
        // The app's datagram to `to`: what its name's resolution asked, and whether it may leave.
        let sent = async |to: SocketAddr| {
            let from = lock(&fake.seen).len();
            let way = udp_way(&shared, Some(DIRECT), to, None).await;
            (asked_since(&fake, from), way)
        };
        // The ladder settled and the targets' keys fetched by a first lookup, A's own for a direct app.
        let _ = answer(&shared, &app_query("warm.example", 1), false, Some(DIRECT)).await;
        let from = seen();
        let a = answer(&shared, &app_query("a.example", 1), false, Some(DIRECT)).await;
        let as_asks = asked_since(&fake, from);
        assert_eq!(read(a).0, Some(v4(10, 53, 1, 1)));
        assert_ne!(as_asks, Vec::<(u8, bool, String)>::new());
        // B's fetch asks the same; the fake's answers are local (10.53.0.0/16), so A's answer passes.
        let from = seen();
        let b = answer_own(&shared, &app_query("b.example", 1), false, Some(DIRECT)).await;
        assert_eq!(
            asked_since(&fake, from),
            as_asks,
            "B's fetch asks what A asks"
        );
        assert_eq!(read(b).0, Some(v4(10, 53, 1, 1)));
        shared.standins_b_command("fetch off");
        let from = seen();
        let off = given("off.example", true).await;
        assert!(lock(&shared.stand_ins).given(off.ip()).own);
        assert_eq!(seen(), from, "nothing asked");
        // The connection, the name's answer not kept: the app's own way, as A asks it.
        let (asked, _) = sent(off).await;
        assert_eq!(asked, as_asks, "the datagram's name asks what A asks");
        // Every encrypted way failing: an app's own name goes where A's own next lookup goes, the network's resolver
        // included; one a lookup of no app was given goes that lookup's way, the tool's path, and never in plain.
        ways_blocked(&fake);
        *lock(&fake.through) = Some(Does::Fail(Failure::Refused));
        let _ = answer(
            &shared,
            &app_query("settle.example", 1),
            false,
            Some(DIRECT),
        )
        .await;
        let from = seen();
        let _ = answer(
            &shared,
            &app_query("a-blocked.example", 1),
            false,
            Some(DIRECT),
        )
        .await;
        let as_falls_back = asked_since(&fake, from);
        assert!(as_falls_back.contains(&(Carry::Network as u8, false, String::new())));
        let (asked, _) = sent(given("own-blocked.example", true).await).await;
        assert_eq!(asked, as_falls_back, "the datagram's name asks what A asks");
        let (no_apps, refused) = sent(given("no-app.example", false).await).await;
        assert!(matches!(refused, Some(UdpB::Refused(_))), "{refused:?}");
        assert!(
            no_apps.iter().any(|(_, through, _)| *through),
            "the tool's path: {no_apps:?}"
        );
        assert!(
            no_apps
                .iter()
                .all(|(carry, ..)| *carry != Carry::Network as u8),
            "{no_apps:?}"
        );
    }

    /// Option B's prototype, step 8 (ADR 0058, decision 4's third rung): under `forced-all`, where the phone's resolver
    /// names apps (the A40, Android 11), the chained tool's own direct flows to the stand-ins its own lookups were given
    /// teach their names, as A teaches from the tool's own lookups' answers; none teaches for a stand-in given only to
    /// another app's own lookup (whose zone may point at the tool's server: the review of 2026-12-09, critical 1), even
    /// where the resolver alone asked in the last minute, nor for one given to a lookup Android names no app for while
    /// apps ask, nor for one another app's flow began with.
    #[cfg(feature = "standins-b")]
    #[tokio::test(flavor = "current_thread")]
    async fn bs_forced_all_teaches_the_tools_names_from_its_own_lookups_alone()
    -> std::io::Result<()> {
        use super::super::standins_b::{UdpB, answer_own, dial_direct, udp_way};
        const TOOL: u32 = 10_200;
        const OTHER: u32 = 10_321;
        let listener = tokio::net::TcpListener::bind((Ipv4Addr::LOCALHOST, 0)).await?;
        let port = listener.local_addr()?.port();
        let (shared, fake) = resolving("");
        super::super::standins_b::tests::reach_loopback(&shared);
        *lock(&shared.chain) = Some(tool_chain());
        ways_blocked(&fake);
        *lock(&fake.through) = Some(Does::Fail(Failure::Refused));
        shared.standins_b_command("mode forced-all");
        let keep = |name: &str, address: Ipv4Addr| {
            let answer = answer_with(&app_query(name, 1), address);
            shared
                .resolver
                .keep_for_tests(&answer, shared.clock.since_boot());
        };
        let public = Ipv4Addr::new(203, 0, 113, 7);
        // `name` looked up by `uid`'s own lookup, A's answer kept: its stand-in, at the listener's port.
        let own = |name: &'static str, uid: u32| {
            keep(name, public);
            let shared = Arc::clone(&shared);
            async move {
                let answer = answer_own(&shared, &app_query(name, 1), false, Some(uid)).await;
                let at = read(answer)
                    .0
                    .filter(|ip| crate::standins::is_stand_in(*ip));
                assert!(at.is_some(), "{name}: a stand-in");
                SocketAddr::new(at.unwrap_or(IpAddr::from([0, 0, 0, 0])), port)
            }
        };
        let sent = |to: SocketAddr| {
            let shared = Arc::clone(&shared);
            async move {
                matches!(
                    udp_way(&shared, Some(TOOL), to, None).await,
                    Some(UdpB::Direct(..))
                )
            }
        };
        // The phone's resolver alone asked in the last minute: another app's own lookup still teaches nothing.
        shared.lookup_asked(Some(AID_DNS));
        assert!(sent(own("zone.other.example", OTHER).await).await);
        // An app's own lookup since, as on Android 11.
        shared.lookup_asked(Some(OTHER));
        assert!(sent(own("udp.tool.example", TOOL).await).await);
        let tcp = own("tcp.tool.example", TOOL).await;
        keep("tcp.tool.example", Ipv4Addr::LOCALHOST);
        assert!(matches!(
            dial_direct(
                &shared,
                Some(TOOL),
                (&super::super::tcp::FlowNumber::default(), tcp)
            )
            .await,
            Some((Ok(_), false))
        ));
        let (_accepted, _) = listener.accept().await?;
        let dns = SocketAddr::new(IpAddr::V4(shared.addresses.dns4), 53);
        let Some(way) = shared.lookup_route(Some(AID_DNS), packet::UDP, dns) else {
            unreachable!("a lookup's way")
        };
        keep("resolver.example", public);
        let unnamed = super::super::standins_b::answer(
            &shared,
            &app_query("resolver.example", 1),
            false,
            (Some(AID_DNS), &way),
        )
        .await;
        let unnamed = read(unnamed).0.unwrap_or(IpAddr::from([0, 0, 0, 0]));
        assert!(lock(&shared.stand_ins).given(unnamed).unnamed);
        assert!(sent(SocketAddr::new(unnamed, port)).await);
        // Another app's flow began with the name first: the tool's own lookup of it then teaches nothing.
        let named = own("shared.example", OTHER).await;
        let _ = shared.begin(named, Some(OTHER));
        assert_eq!(own("shared.example", TOOL).await, named);
        assert!(sent(named).await);
        assert_eq!(fake.seen(Carry::Network).len(), 0, "nothing in plain yet");
        let mut plain = Vec::new();
        for name in [
            "zone.other.example",
            "udp.tool.example",
            "tcp.tool.example",
            "resolver.example",
            "shared.example",
        ] {
            let before = fake.seen(Carry::Network).len();
            let _ = answer_unnamed(&shared, &app_query(name, AAAA_KIND), false, &way).await;
            if fake.seen(Carry::Network).len() > before {
                plain.push(name);
            }
            assert_eq!(
                shared.tool_connected_to(name),
                plain.last() == Some(&name),
                "{name}"
            );
        }
        assert_eq!(plain, ["udp.tool.example", "tcp.tool.example"]);
        Ok(())
    }

    /// Option B's prototype, step 8: DNS over TCP to the network part's address is answered as over UDP. A direct app's
    /// lookup, and Android's resolver's while nothing is routed, get stand-ins under `forced-all` alone, marked as whose
    /// lookup each was; under `auto` they get A's answer.
    #[cfg(feature = "standins-b")]
    #[tokio::test(flavor = "current_thread")]
    async fn bs_forced_all_answers_dns_over_tcp_as_over_udp() -> std::io::Result<()> {
        use tokio::io::{AsyncReadExt, AsyncWriteExt};
        let (shared, _fake) = resolving("");
        let at = SocketAddr::new(IpAddr::V4(shared.addresses.dns4), 53);
        // Public answers kept, which B stands in for (the fake's own are local).
        let public = Ipv4Addr::new(203, 0, 113, 9);
        for name in ["app.example", "os.example"] {
            let answer = answer_with(&app_query(name, 1), public);
            shared
                .resolver
                .keep_for_tests(&answer, shared.clock.since_boot());
        }
        let over_tcp = |route: TcpLookups, name: &'static str| {
            let shared = Arc::clone(&shared);
            async move {
                let mut stream = connect_lookups(&shared, route).await?;
                let query = app_query(name, 1);
                let mut framed = u16::try_from(query.len())
                    .unwrap_or(0)
                    .to_be_bytes()
                    .to_vec();
                framed.extend_from_slice(&query);
                stream.write_all(&framed).await?;
                let mut length = [0u8; 2];
                stream.read_exact(&mut length).await?;
                let mut got = vec![0u8; usize::from(u16::from_be_bytes(length))];
                stream.read_exact(&mut got).await?;
                std::io::Result::Ok(read(Some(got)).0)
            }
        };
        shared.standins_b_command("mode auto");
        let app = over_tcp(TcpLookups::Encrypted(Some(10_321)), "app.example").await?;
        assert_eq!(app, Some(IpAddr::V4(public)));
        assert_eq!(
            over_tcp(TcpLookups::Unnamed(at, Some(AID_DNS)), "os.example").await?,
            app
        );
        shared.standins_b_command("mode forced-all");
        let marks = |ip: Option<IpAddr>| {
            assert!(ip.is_some_and(crate::standins::is_stand_in), "{ip:?}");
            lock(&shared.stand_ins).given(ip.unwrap_or(IpAddr::from([0, 0, 0, 0])))
        };
        let app = marks(over_tcp(TcpLookups::Encrypted(Some(10_321)), "app.example").await?);
        assert!(app.own && !app.unnamed);
        let os = marks(over_tcp(TcpLookups::Unnamed(at, Some(AID_DNS)), "os.example").await?);
        assert!(os.unnamed && !os.own);
        Ok(())
    }

    /// The tool of ADR 0058's tests, chaining one app.
    fn tool_chain() -> Arc<Chain> {
        Arc::new(Chain {
            proxy: SocketAddr::from(([127, 0, 0, 1], 10_808)),
            credentials: None,
            tool: 10_200,
            apps: Some([10_123].into_iter().collect()),
            udp: true,
            log_destinations: false,
        })
    }

    /// Every encrypted way fails directly, as where the network blocks them.
    fn ways_blocked(fake: &Fake) {
        for carry in [Carry::Odoh, Carry::Doh, Carry::Dot] {
            fake.does(carry, Does::Fail(Failure::Refused));
        }
    }

    fn through(fake: &Fake) -> usize {
        lock(&fake.seen)
            .iter()
            .filter(|e| e.through.is_some())
            .count()
    }

    fn unnamed_counts(shared: &Shared) -> [u64; 4] {
        let c = &shared.resolver.counts;
        [
            &c.unnamed_encrypted,
            &c.unnamed_tool,
            &c.unnamed_plain,
            &c.unnamed_failed,
        ]
        .map(|n| n.load(Ordering::Relaxed))
    }

    /// ADR 0058, decision 4's first rung: a lookup Android names no app for goes by the encrypted ways directly, with the
    /// real answer, and where they answer nothing reaches the tool nor the network's resolver.
    #[tokio::test(flavor = "current_thread")]
    async fn a_lookup_of_no_app_goes_by_the_encrypted_ways_first() {
        let (shared, fake) = resolving("");
        *lock(&shared.chain) = Some(tool_chain());
        let (address, rcode) = read(
            answer_unnamed(
                &shared,
                &app_query("site.example", 1),
                false,
                &LookupRoute::Encrypted(Some(tool_chain())),
            )
            .await,
        );
        assert_eq!(rcode, 0);
        assert!(
            address.is_some_and(|a| !crate::standins::is_stand_in(a)),
            "a real address, never a stand-in: {address:?}"
        );
        assert_eq!(through(&fake), 0, "nothing through the tool");
        assert_eq!(fake.seen(Carry::Network).len(), 0);
        assert_eq!(unnamed_counts(&shared), [1, 0, 0, 0]);
        // Over TCP too, whole.
        let (_, rcode) = read(
            answer_unnamed(
                &shared,
                &app_query("other.example", 1),
                true,
                &LookupRoute::Encrypted(Some(tool_chain())),
            )
            .await,
        );
        assert_eq!(rcode, 0);
        assert_eq!(through(&fake), 0);
        // With every encrypted way failing the lookup would come to the pairs through the tool; none was given to this one,
        // and the chain that is on is not asked for one.
        ways_blocked(&fake);
        *lock(&fake.through) = Some(Does::Fail(Failure::Refused));
        let before = through(&fake);
        let _ = answer_unnamed(
            &shared,
            &app_query("third.example", 1),
            false,
            &LookupRoute::Encrypted(None),
        )
        .await;
        assert_eq!(through(&fake), before, "no tool given, nothing through it");
    }

    /// A name looked up by Android's resolver for no app, with the tool on: its address, the way now, and how long it took,
    /// in milliseconds.
    async fn no_app(shared: &Arc<Shared>, name: &str) -> (Option<IpAddr>, String, u128) {
        let query = app_query(&format!("{name}.example.com"), 1);
        let way = LookupRoute::Encrypted(Some(tool_chain()));
        let began = tokio::time::Instant::now();
        let (address, _) = read(answer_unnamed(shared, &query, false, &way).await);
        let took = began.elapsed().as_millis();
        let status = shared.resolver.status();
        let now = status.lines().next().unwrap_or_default();
        (address, now.trim_start_matches("way ").to_owned(), took)
    }

    /// The tool is on, and the network resets every connection to a relay.
    fn relays_reset(setting: &str) -> (Arc<Shared>, Arc<Fake>) {
        let (shared, fake) = resolving(setting);
        *lock(&shared.chain) = Some(tool_chain());
        *lock(&fake.through) = Some(Does::Answer);
        fake.does(Carry::Odoh, Does::Fail(Failure::Tampered));
        (shared, fake)
    }

    /// Whether an operator was asked directly by a way on which it sees the phone's address and the name.
    fn asked_openly(fake: &Fake) -> bool {
        let open = [Carry::Doh, Carry::Dot, Carry::Network];
        let mut asked = open.into_iter().flat_map(|carry| fake.seen(carry));
        asked.any(|e| e.through.is_none())
    }

    /// CI run 51585185826, Android 10, where every app's lookup is one of no app: the network resets the relays and the tool
    /// is on. The names go by Oblivious DoH through the tool, the first and those after it, with the direct pairs held; until
    /// 2026-12-24 they went to the target's own DoH, which sees the phone's address and the names.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn with_the_relays_reset_a_lookup_of_no_app_goes_through_the_tool() {
        for setting in ["", "strict 1"] {
            let (shared, fake) = relays_reset(setting);
            for name in ["one", "two", "three"] {
                let (address, way, took) = no_app(&shared, name).await;
                assert!(address.is_some_and(|a| !crate::standins::is_stand_in(a)));
                assert_eq!((way.as_str(), took), ("odoh-tool ra ta", 0), "{name}");
            }
            assert!(!asked_openly(&fake));
            assert_eq!(unnamed_counts(&shared), [3, 0, 0, 0]);
            assert_eq!(fake.seen(Carry::Odoh).len(), 5, "each pair directly once");
        }
    }

    /// Such a lookup may be the tool's own, of its server: a tool that says nothing has two seconds, then the way below is
    /// asked, and both pairs are held at once, not when their exchanges run out: no lookup after it waits. A late answer
    /// frees its pair.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_lookup_of_no_app_waits_for_a_silent_tool_for_two_seconds() {
        let (shared, fake) = relays_reset("strict 1");
        *lock(&fake.through_late) = Some(2_700);
        let way = |n: u128| (Some(v4(10, 53, 3, 3)), "doh-target ta".to_owned(), n);
        assert_eq!(no_app(&shared, "one").await, way(2_000));
        let held = holds(&shared);
        assert!(held.contains("odoh-tool ra ta failed"), "{held}");
        assert!(held.contains("odoh-tool rb tb failed"), "{held}");
        assert_eq!(no_app(&shared, "two").await, way(0));
        assert_eq!(no_app(&shared, "three").await, way(0));
        tokio::time::sleep(Duration::from_secs(1)).await;
        let held = holds(&shared);
        assert!(!held.contains("odoh-tool ra ta"), "{held}");
        assert!(held.contains("odoh-tool rb tb failed"), "{held}");
    }

    /// The two seconds are both pairs' together: where the first fails in the middle, the second has what is left.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn the_pairs_through_the_tool_have_their_two_seconds_together() {
        let (shared, fake) = relays_reset("");
        *lock(&fake.through_late) = Some(60_000);
        *lock(&fake.tool_refused) = Some(("relay-a.test", 600));
        *lock(&fake.late_relay) = Some(("doh-a.test".into(), 700));
        let (_, way, took) = no_app(&shared, "one").await;
        assert_eq!((way.as_str(), took), ("doh-target ta", 2_700));
        let held = holds(&shared);
        assert!(held.contains("odoh-tool ra ta"), "{held}");
        assert!(held.contains("odoh-tool rb tb"), "{held}");
    }

    /// A tool that is slow and works carries the names all the same, at its start with no key here too, and for ten lookups
    /// at once: no operator sees the address with a name.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_slow_tool_that_works_carries_the_lookups_of_no_app() {
        for cold in [false, true] {
            let (shared, fake) = relays_reset("");
            *lock(&fake.through_late) = Some(1_400);
            if cold {
                lock(&shared.resolver.keys).clear();
                *lock(&fake.late_fetch) = [("target-a.test", 300), ("target-b.test", 300)].into();
            }
            let mut asked = JoinSet::new();
            for n in 0..10 {
                let shared = Arc::clone(&shared);
                asked.spawn(async move { no_app(&shared, &format!("at-once-{n}")).await });
            }
            while let Some(answered) = asked.join_next().await {
                let (address, _, took) = answered.unwrap_or_else(|e| unreachable!("{e}"));
                assert!(address.is_some() && took < 3_000, "{cold} {took}");
            }
            for n in 0..5 {
                let (address, way, took) = no_app(&shared, &format!("then-{n}")).await;
                assert!(address.is_some(), "{cold}");
                assert_eq!((way.as_str(), took), ("odoh-tool ra ta", 1_400), "{cold}");
            }
            assert!(!asked_openly(&fake), "{cold}");
        }
    }

    /// The name of the tool's server, once its own flows connected to it, waits for no tool.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn the_tools_own_server_name_waits_for_no_tool_as_a_lookup_of_no_app() {
        let (shared, fake) = relays_reset("");
        *lock(&fake.through_late) = Some(60_000);
        shared.tool_name_for_tests("server.example.com");
        let (_, way, took) = no_app(&shared, "server").await;
        assert_eq!((way.as_str(), took), ("doh-target ta", 0));
        assert_eq!(through(&fake), 0, "asked through itself");
    }

    /// A network that drops the relays, the tool carrying the names, and then without its server: the lookup of that server
    /// finds the direct pairs on trial, and goes on to the way below after their second, also where a search has found the
    /// tool again since. Until it did, the network's resolver was asked for it in plain, after three seconds.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn the_tools_own_server_name_does_not_wait_out_pairs_that_the_tool_stood_in_for() {
        for (setting, found_again) in [("", false), ("", true), ("strict 1", false)] {
            let (shared, fake) = resolving(setting);
            *lock(&shared.chain) = Some(tool_chain());
            *lock(&fake.dropped) = vec!["relay-a.test", "relay-b.test"];
            shared.tool_name_for_tests("server.example.com");
            put_on_trial(&shared, &[Step::Pair(0), Step::Pair(1)]);
            lock(&shared.resolver.ladder).answered(Step::PairThroughTool(0));
            if found_again {
                shared.resolver.tool_moved();
            }
            *lock(&fake.through_late) = Some(60_000);
            let (address, way, took) = no_app(&shared, "server").await;
            assert_eq!(address, Some(v4(10, 53, 3, 3)), "{setting} {found_again}");
            assert_eq!((way.as_str(), took), ("doh-target ta", 1_000));
            assert_eq!(fake.seen(Carry::Network), []);
        }
    }

    /// Beside a pair through the tool that said nothing in its time, a step on trial has its second, as it has alone: the
    /// lookup goes on to the way known to answer, and does not wait the step out.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn beside_a_silent_tool_a_step_on_trial_still_has_a_second() {
        let (shared, fake) = relays_reset("strict 1");
        *lock(&fake.through_late) = Some(60_000);
        *lock(&fake.dropped) = vec!["doh-a.test", "doh-b.test"];
        put_on_trial(&shared, &[Step::TargetDoh(0), Step::TargetDoh(1)]);
        lock(&shared.resolver.ladder).answered(Step::Preset(0));
        let (address, way, took) = no_app(&shared, "one").await;
        assert_eq!(address, Some(v4(10, 53, 3, 3)));
        assert_eq!((way.as_str(), took), ("preset pdoh", 3_000));
    }

    /// Where the network drops the relays instead, the tool's own path has asked the tool from a second on: once the direct
    /// pairs had their time the way below is asked at once, and a tool that is not connected yet has its server's address
    /// no later than before, whether the keys are here or not.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn with_the_relays_dropped_a_lookup_of_no_app_waits_for_a_silent_tool_no_longer() {
        // The network says after so long that it drops a relay's packets; the way below is asked then, and by the pairs'
        // own time, or by the third second at the latest where the ladder comes to the tool before it.
        for (setting, cold, after, below, by_tool) in [
            ("", false, 2_900, 3_300, 1),
            ("strict 1", false, 2_900, 3_300, 1),
            ("", true, 2_900, 3_400, 1),
            ("", false, 1_900, 3_000, 2),
        ] {
            let (shared, fake) = resolving(setting);
            *lock(&shared.chain) = Some(tool_chain());
            *lock(&fake.through_late) = Some(60_000);
            *lock(&fake.dropped) = vec!["relay-a.test", "relay-b.test"];
            fake.drop_after.store(after, Ordering::Relaxed);
            *lock(&fake.late_relay) = Some(("doh-a.test".into(), 700));
            if cold {
                lock(&shared.resolver.keys).clear();
                *lock(&fake.late_fetch) = [("target-a.test", 300), ("target-b.test", 300)].into();
            }
            let (address, way, took) = no_app(&shared, "one").await;
            let what = format!("{setting} {cold} {after}");
            assert_eq!(address, Some(v4(10, 53, 3, 3)), "{what}");
            assert_eq!(
                (way.as_str(), took),
                ("doh-target ta", below + 700),
                "{what}"
            );
            assert_eq!(fake.seen(Carry::Network), []);
            let asked = fake.seen(Carry::Odoh);
            let names = asked.iter().filter(|e| !e.own);
            let through = names.filter(|e| e.through.is_some()).count();
            assert_eq!(
                through, by_tool,
                "the tool's own path, and the ladder's: {what}"
            );
            assert!(!holds(&shared).contains("odoh-tool"), "{what}");
        }
    }

    /// The pairs through the tool on trial, silent still: a second, as any step on trial, and they are held again.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_lookup_of_no_app_holds_a_silent_tool_on_trial_again() {
        let (shared, fake) = relays_reset("");
        *lock(&fake.through_late) = Some(60_000);
        assert_eq!(no_app(&shared, "one").await.1, "doh-target ta");
        lock(&shared.resolver.ladder).forget_tool();
        put_on_trial(
            &shared,
            &[Step::PairThroughTool(0), Step::PairThroughTool(1)],
        );
        let (_, way, took) = no_app(&shared, "two").await;
        assert_eq!((way.as_str(), took), ("doh-target ta", 1_000));
        let held = holds(&shared);
        assert!(held.contains("odoh-tool ra ta failed"), "{held}");
        assert!(held.contains("odoh-tool rb tb failed"), "{held}");
        assert_eq!(no_app(&shared, "three").await.2, 0);
    }

    /// A pair through the tool whose target's key does not come was not asked, and is not held.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_lookup_of_no_app_holds_no_pair_that_waits_for_its_key() {
        let (shared, fake) = relays_reset("");
        assert_eq!(no_app(&shared, "one").await.1, "odoh-tool ra ta");
        lock(&shared.resolver.keys).clear();
        *lock(&fake.through_late) = Some(60_000);
        *lock(&fake.late_fetch) = [("target-a.test", 60_000), ("target-b.test", 60_000)].into();
        let (address, _, took) = no_app(&shared, "two").await;
        assert_eq!((address, took), (Some(v4(10, 53, 3, 3)), 2_000));
        assert!(!holds(&shared).contains("odoh-tool"));
    }

    /// With the tool on and none of its apps installed, a lookup of Android's resolver goes as a direct app's: by the
    /// same ways, and waiting for the tool no longer. An app's own lookup, which is not the tool's, waits for it.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn only_an_apps_own_lookup_waits_for_the_tool_as_for_any_step() {
        for (uid, late, way, took) in [
            (AID_DNS, 60_000, "doh-target ta", 2_000),
            (AID_DNS, 1_400, "odoh-tool ra ta", 1_400),
            (10_300, 2_500, "odoh-tool ra ta", 2_500),
        ] {
            let (shared, fake) = relays_reset("");
            *lock(&fake.through_late) = Some(late);
            let began = tokio::time::Instant::now();
            let query = app_query("one.example.com", 1);
            let (address, _) = read(answer(&shared, &query, false, Some(uid)).await);
            assert!(address.is_some());
            assert_eq!(began.elapsed().as_millis(), took, "{uid} {late}");
            let status = shared.resolver.status();
            assert_eq!(status.lines().next(), Some(format!("way {way}").as_str()));
            shared.tool_name_for_tests("server.example.com");
            lock(&shared.resolver.ladder).forget_tool();
            let asked = through(&fake);
            let query = app_query("server.example.com", 1);
            let _ = answer(&shared, &query, false, Some(uid)).await;
            assert_eq!(through(&fake) == asked, uid == AID_DNS, "{uid} {late}");
        }
    }

    /// Likewise with the relays dropped, where the direct pairs take their whole time: the tool's path is asked beside them
    /// after a second, so that a tool that works carries the name, and none goes to an operator that sees the address too,
    /// or in plain. Past a silent one the way below is asked as soon as where the tool has apps.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn with_the_tool_on_for_no_app_a_lookup_of_no_app_has_the_tools_path_too() {
        let relays = ["relay-a.test", "relay-b.test"];
        for (dropped, silent) in [(&relays[..], false), (&DROPPED[..], false), (&relays, true)] {
            let (shared, fake) = resolving("");
            *lock(&shared.chain) = Some(tool_chain());
            *lock(&fake.dropped) = dropped.to_vec();
            fake.drop_after.store(3_000, Ordering::Relaxed);
            *lock(&fake.through_late) = silent.then_some(60_000);
            let began = tokio::time::Instant::now();
            let query = app_query("one.example.com", 1);
            let (address, _) = read(answer(&shared, &query, false, Some(AID_DNS)).await);
            let took = began.elapsed().as_millis();
            let (by, after) = if silent {
                (v4(10, 53, 3, 3), 3_400)
            } else {
                (v4(10, 53, 1, 1), 1_000)
            };
            assert_eq!((address, took), (Some(by), after), "{dropped:?}");
            assert_eq!(asked_openly(&fake), silent, "{dropped:?}");
            assert_eq!(fake.seen(Carry::Network), []);
        }
    }

    /// Decision 4's second rung: once the encrypted ways have not answered for about a second, the tool's path is asked
    /// beside them, and its real answer, no stand-in, reaches the app; at once where they failed sooner.
    #[tokio::test(flavor = "current_thread")]
    async fn the_tools_path_answers_after_a_second_with_the_real_answer() {
        let (shared, fake) = resolving("");
        *lock(&shared.chain) = Some(tool_chain());
        *lock(&fake.direct_late) = Some(2_500);
        let began = Instant::now();
        let (address, rcode) = read(
            answer_unnamed(
                &shared,
                &app_query("slow.example", 1),
                false,
                &LookupRoute::Encrypted(Some(tool_chain())),
            )
            .await,
        );
        let took = began.elapsed();
        assert_eq!(rcode, 0);
        assert!(address.is_some_and(|a| !crate::standins::is_stand_in(a)));
        assert!(
            took >= TOOL_AFTER && took < Duration::from_millis(2_400),
            "after about a second: {took:?}"
        );
        assert!(through(&fake) >= 1);
        assert_eq!(unnamed_counts(&shared), [0, 1, 0, 0]);
        // An AAAA question gets the tool's real answer too, never the chained apps' empty one.
        *lock(&fake.direct_late) = None;
        ways_blocked(&fake);
        *lock(&fake.through) = Some(Does::Answer);
        let began = Instant::now();
        let (_, rcode) = read(
            answer_unnamed(
                &shared,
                &app_query("six.example", AAAA_KIND),
                false,
                &LookupRoute::Encrypted(Some(tool_chain())),
            )
            .await,
        );
        assert_eq!(rcode, 0);
        assert!(
            began.elapsed() < TOOL_AFTER,
            "the encrypted ways failed: the tool at once"
        );
        assert_eq!(
            fake.seen(Carry::Network).len(),
            0,
            "never to the network's resolver"
        );
    }

    /// Decision 4's third rung (the maintainer, 2026-12-09): a name the tool's own flows connected to goes to the
    /// network's resolver in plain only once neither the encrypted ways nor the tool's path answered, and only outside
    /// strict; any other name never; and it is learned from the tool's direct flows alone.
    #[tokio::test(flavor = "current_thread")]
    async fn only_the_tools_own_name_goes_plain_after_both_rungs_fail_outside_strict() {
        let (shared, fake) = resolving("");
        *lock(&shared.chain) = Some(tool_chain());
        shared.tool_name_for_tests("vpn.tool.example");
        ways_blocked(&fake);
        *lock(&fake.through) = Some(Does::Fail(Failure::Refused));
        let (address, rcode) = read(
            answer_unnamed(
                &shared,
                &app_query("vpn.tool.example", 1),
                false,
                &LookupRoute::Encrypted(Some(tool_chain())),
            )
            .await,
        );
        assert_eq!(
            (address, rcode),
            (Some(v4(10, 53, 5, 5)), 0),
            "the network's resolver, once both failed"
        );
        assert_eq!(fake.seen(Carry::Network).len(), 1);
        assert!(through(&fake) >= 1, "the tool's path was asked first");
        for name in ["other.example", "app.example"] {
            let (_, rcode) = read(
                answer_unnamed(
                    &shared,
                    &app_query(name, 1),
                    false,
                    &LookupRoute::Encrypted(Some(tool_chain())),
                )
                .await,
            );
            assert_eq!(rcode, 2, "{name}: server failure, never in plain");
        }
        assert_eq!(fake.seen(Carry::Network).len(), 1);
        assert_eq!(unnamed_counts(&shared), [0, 0, 1, 2]);
        // An encrypted way that answers, or the tool's path, leaves the network's resolver unasked.
        *lock(&fake.through) = Some(Does::Answer);
        let (_, rcode) = read(
            answer_unnamed(
                &shared,
                &app_query("vpn.tool.example", 28),
                false,
                &LookupRoute::Encrypted(Some(tool_chain())),
            )
            .await,
        );
        assert_eq!(rcode, 0);
        assert_eq!(fake.seen(Carry::Network).len(), 1, "the tool answered");
        // The failed ways are held now (the ladder's back-off): a fresh resolver's encrypted ways answer.
        let (shared, fake) = resolving("");
        *lock(&shared.chain) = Some(tool_chain());
        shared.tool_name_for_tests("vpn.tool.example");
        *lock(&fake.through) = Some(Does::Fail(Failure::Refused));
        let (_, rcode) = read(
            answer_unnamed(
                &shared,
                &app_query("vpn.tool.example", 16),
                false,
                &LookupRoute::Encrypted(Some(tool_chain())),
            )
            .await,
        );
        assert_eq!(rcode, 0);
        assert_eq!(
            fake.seen(Carry::Network).len(),
            0,
            "an encrypted way answered"
        );
        // In strict, never in plain.
        let (shared, fake) = resolving("strict 1");
        *lock(&shared.chain) = Some(tool_chain());
        shared.tool_name_for_tests("vpn.tool.example");
        ways_blocked(&fake);
        *lock(&fake.through) = Some(Does::Fail(Failure::Refused));
        let (_, rcode) = read(
            answer_unnamed(
                &shared,
                &app_query("vpn.tool.example", 1),
                false,
                &LookupRoute::Encrypted(Some(tool_chain())),
            )
            .await,
        );
        assert_eq!(rcode, 2);
        assert_eq!(
            fake.seen(Carry::Network).len(),
            0,
            "strict sends nothing in plain"
        );
    }

    /// Decision 6: local names, and a name under the network's search domains that the internet does not know, go to
    /// the network's resolver, as a direct app's do, also under strict.
    #[tokio::test(flavor = "current_thread")]
    async fn local_names_of_a_lookup_of_no_app_go_to_the_network_even_in_strict() {
        let (shared, fake) = resolving("strict 1");
        *lock(&shared.chain) = Some(tool_chain());
        let (address, _) = read(
            answer_unnamed(
                &shared,
                &app_query("printer.home.arpa", 1),
                false,
                &LookupRoute::Encrypted(Some(tool_chain())),
            )
            .await,
        );
        assert_eq!(address, Some(v4(10, 53, 5, 5)));
        shared.resolver.network(false, true, "office.example");
        let (address, _) = read(
            answer_unnamed(
                &shared,
                &app_query("intranet.office.example", 1),
                false,
                &LookupRoute::Encrypted(Some(tool_chain())),
            )
            .await,
        );
        assert_eq!(
            address,
            Some(v4(10, 53, 5, 5)),
            "unknown to the internet, the network's own"
        );
        assert_eq!(fake.seen(Carry::Network).len(), 2);
        assert_eq!(through(&fake), 0);
    }

    /// DNS over TCP of Android's resolver is decided again at each query (ADR 0058, the audit): a connection opened while
    /// the chain carried an app is answered by the encrypted way, and once every app is held, it ends.
    #[tokio::test(flavor = "current_thread")]
    async fn a_tcp_connection_of_the_resolver_is_decided_again_at_each_query() -> std::io::Result<()>
    {
        use tokio::io::{AsyncReadExt, AsyncWriteExt};
        let (shared, fake) = resolving("");
        *lock(&shared.chain) = Some(tool_chain());
        let at = SocketAddr::new(IpAddr::V4(shared.addresses.dns4), 53);
        let mut stream = connect_lookups(&shared, TcpLookups::Unnamed(at, Some(AID_DNS))).await?;
        let ask = |name: &str| {
            let query = app_query(name, 1);
            let mut framed = u16::try_from(query.len())
                .unwrap_or(0)
                .to_be_bytes()
                .to_vec();
            framed.extend_from_slice(&query);
            framed
        };
        stream.write_all(&ask("one.example")).await?;
        let mut length = [0u8; 2];
        stream.read_exact(&mut length).await?;
        let mut answer = vec![0u8; usize::from(u16::from_be_bytes(length))];
        stream.read_exact(&mut answer).await?;
        assert_eq!(read(Some(answer)).1, 0);
        assert_eq!(unnamed_counts(&shared), [1, 0, 0, 0]);
        // Every app held now: the next query ends the connection, unanswered, and Android's resolver's next one is held.
        shared.tunnels.set(&super::super::TunnelSetting {
            held: true,
            ..super::super::TunnelSetting::default()
        });
        stream.write_all(&ask("two.example")).await?;
        let mut rest = Vec::new();
        let read_back =
            tokio::time::timeout(Duration::from_secs(3), stream.read_to_end(&mut rest)).await;
        assert!(
            matches!(read_back, Ok(Ok(0))),
            "closed with no answer: {read_back:?}"
        );
        assert_eq!(unnamed_counts(&shared), [1, 0, 0, 0]);
        assert_eq!(fake.seen(Carry::Network).len(), 0);
        Ok(())
    }

    /// ADR 0058, decisions 3 and 6 (the review of 2026-12-09, major 2): while a tunnel carries an app, the engine answers
    /// a lookup of Android's resolver through the default tunnel, by the configuration's DNS server, and from the
    /// tunnel's answers after; a local name by the network's resolver, never through the tunnel; a name under the
    /// network's search domains that the tunnel's server does not know, by the network's resolver too.
    #[tokio::test(flavor = "current_thread")]
    async fn through_the_default_tunnel_local_names_still_go_to_the_network() {
        let (shared, fake) = resolving("");
        shared.tunnels.set(&super::super::TunnelSetting {
            tunnels: vec![super::super::tunnels::tests::configured(
                1,
                "0.0.0.0/0",
                false,
            )],
            routes: [(10_124, 1)].into_iter().collect(),
            known: Some(Arc::new([10_124].into_iter().collect())),
            ..super::super::TunnelSetting::default()
        });
        let at = SocketAddr::new(IpAddr::V4(shared.addresses.dns4), 53);
        let way = shared.lookups_route(Some(AID_DNS), crate::packet::UDP, at);
        assert!(
            matches!(way, LookupRoute::Tunnel(1)),
            "the default tunnel's way"
        );
        // The tunnel's server answers, as its way back hands the engine what it asked.
        let server = |answer: Vec<u8>| {
            let shared = Arc::clone(&shared);
            tokio::spawn(async move {
                for _ in 0..200 {
                    if shared.tunnels.answer_ask_for_tests(&shared, 1, &answer) {
                        return true;
                    }
                    tokio::time::sleep(Duration::from_millis(5)).await;
                }
                false
            })
        };
        let site = app_query("site.example", 1);
        let answering = server(answer_with(&site, Ipv4Addr::new(10, 77, 0, 9)));
        let (address, rcode) = read(answer_unnamed(&shared, &site, false, &way).await);
        assert_eq!(
            (address, rcode),
            (Some(v4(10, 77, 0, 9)), 0),
            "the configuration's server answered"
        );
        assert!(answering.await.unwrap_or(false));
        assert_eq!(fake.seen(Carry::Network).len(), 0);
        assert_eq!(
            fake.seen(Carry::Odoh).len(),
            0,
            "never the encrypted way while the tunnel answers"
        );
        // Asked again: from the tunnel's answers, nothing asked.
        let (address, _) = read(answer_unnamed(&shared, &site, false, &way).await);
        assert_eq!(address, Some(v4(10, 77, 0, 9)));
        // A local name: the network's resolver, never the tunnel.
        let (address, _) =
            read(answer_unnamed(&shared, &app_query("printer.home.arpa", 1), false, &way).await);
        assert_eq!(address, Some(v4(10, 53, 5, 5)));
        assert_eq!(fake.seen(Carry::Network).len(), 1);
        assert!(
            !shared.tunnels.answer_ask_for_tests(&shared, 1, &site),
            "nothing asked through the tunnel"
        );
        // A name under the network's own domain that the tunnel's server does not know: the network's resolver.
        shared.resolver.network(false, true, "office.example");
        let intranet = app_query("intranet.office.example", 1);
        let mut unknown = intranet.clone();
        unknown[2] = 0x81;
        unknown[3] = 0x83;
        unknown[10..12].copy_from_slice(&[0, 0]);
        let answering = server(unknown[..unknown.len() - 22].to_vec());
        let (address, _) = read(answer_unnamed(&shared, &intranet, false, &way).await);
        assert!(
            answering.await.unwrap_or(false),
            "the tunnel's server asked first"
        );
        assert_eq!(address, Some(v4(10, 53, 5, 5)), "then the network's");
        assert_eq!(fake.seen(Carry::Network).len(), 2);
    }

    /// Minor 3 of the review of 2026-12-09: the plain rung decides when its turn comes, not at the query's start: strict
    /// turned on meanwhile, the name no longer the tool's, or every app held, and it asks nothing.
    #[tokio::test(flavor = "current_thread")]
    async fn the_plain_rung_decides_again_when_its_turn_comes() {
        let started = Instant::now();
        for change in ["strict", "name", "held"] {
            let (shared, fake) = resolving("");
            *lock(&shared.chain) = Some(tool_chain());
            shared.tool_name_for_tests("vpn.tool.example");
            ways_blocked(&fake);
            // The tool's path answers nothing, slowly: the plain rung's turn comes at its time, three seconds in.
            *lock(&fake.through) = Some(Does::Fail(Failure::Timeout));
            *lock(&fake.through_late) = Some(4_400);
            let changer = {
                let shared = Arc::clone(&shared);
                tokio::spawn(async move {
                    tokio::time::sleep(Duration::from_millis(1_500)).await;
                    match change {
                        "strict" => shared.set_dns(Some(lab_config("strict 1"))),
                        "name" => lock(&shared.tool_names).clear(),
                        _ => shared.tunnels.set(&super::super::TunnelSetting {
                            held: true,
                            ..super::super::TunnelSetting::default()
                        }),
                    }
                })
            };
            let (_, rcode) = read(
                answer_unnamed(
                    &shared,
                    &app_query("vpn.tool.example", 1),
                    false,
                    &LookupRoute::Encrypted(Some(tool_chain())),
                )
                .await,
            );
            let _ = changer.await;
            assert_eq!(rcode, 2, "{change}: no answer");
            assert_eq!(
                fake.seen(Carry::Network).len(),
                0,
                "{change}: nothing in plain"
            );
        }
        assert!(
            started.elapsed() >= Duration::from_secs(9),
            "each waited for the plain rung's turn"
        );
    }

    #[tokio::test(flavor = "current_thread")]
    async fn a_wireguard_endpoints_name_goes_the_encrypted_way() {
        let (shared, fake) = resolving("");
        let found = endpoint(&shared, "vpn.example.net").await;
        assert_eq!(found, Some((IpAddr::V4(Ipv4Addr::new(10, 53, 1, 1)), true)));
        assert_eq!(fake.seen(Carry::Network).len(), 0);
        // In strict with every way down: nothing, and nothing to the network.
        let (shared, fake) = resolving("strict 1");
        for carry in [Carry::Odoh, Carry::Doh, Carry::Dot] {
            fake.does(carry, Does::Fail(Failure::Timeout));
        }
        assert_eq!(endpoint(&shared, "vpn.example.net").await, None);
        assert_eq!(fake.seen(Carry::Network).len(), 0);
    }

    /// The fix's review, 2026-12-11: a network can make Android say it is behind a captive portal, so the ways that
    /// fail behind one are held too (a reset as briefly as a refusal), and the next lookup goes to the next way at
    /// once; the sign-in, when Android validates the network, frees them.
    #[tokio::test(flavor = "current_thread")]
    async fn behind_a_captive_portal_the_failing_ways_are_held_until_the_sign_in() {
        let (shared, fake) = resolving("");
        shared.resolver.network(true, false, "");
        assert!(
            shared
                .resolver
                .status()
                .contains("\nvalidated 0\nportal 1\nheld 0\n")
        );
        fake.does(Carry::Odoh, Does::Fail(Failure::Tampered));
        let (first, _) =
            read(answer(&shared, &app_query("first.example.com", 1), false, None).await);
        assert!(first.is_some(), "the next way answered");
        let asked = fake.seen(Carry::Odoh).len();
        assert!(asked >= 1);
        assert!(!shared.resolver.status().contains("\nheld 0\n"));
        let (second, _) =
            read(answer(&shared, &app_query("second.example.com", 1), false, None).await);
        assert!(second.is_some());
        assert_eq!(
            fake.seen(Carry::Odoh).len(),
            asked,
            "ODoH held, not asked again"
        );
        shared.resolver.network(false, true, "");
        assert!(
            shared
                .resolver
                .status()
                .contains("\nvalidated 1\nportal 0\nheld 0\n")
        );
    }

    /// 2026-12-11: on a network Android does not validate, and that is not behind a portal, the ways that fail are
    /// held, so that the next lookup goes to the next way at once rather than waiting them out again.
    #[tokio::test(flavor = "current_thread")]
    async fn on_a_network_not_validated_the_failing_ways_are_held() {
        let (shared, fake) = resolving("");
        shared.resolver.network(false, false, "");
        assert!(
            shared
                .resolver
                .status()
                .contains("\nvalidated 0\nportal 0\nheld 0\n")
        );
        fake.does(Carry::Odoh, Does::Fail(Failure::Tampered));
        let (first, _) =
            read(answer(&shared, &app_query("first.example.com", 1), false, None).await);
        assert!(first.is_some(), "the next way answered");
        let asked = fake.seen(Carry::Odoh).len();
        assert!(asked >= 1);
        assert!(!shared.resolver.status().contains("\nheld 0\n"));
        let (second, _) =
            read(answer(&shared, &app_query("second.example.com", 1), false, None).await);
        assert!(second.is_some());
        assert_eq!(
            fake.seen(Carry::Odoh).len(),
            asked,
            "ODoH held, not asked again"
        );
        // Android validates the network: the holds go, and ODoH is asked again.
        shared.resolver.network(false, true, "");
        assert!(
            shared
                .resolver
                .status()
                .contains("\nvalidated 1\nportal 0\nheld 0\n")
        );
        let _ = answer(&shared, &app_query("third.example.com", 1), false, None).await;
        assert!(fake.seen(Carry::Odoh).len() > asked);
    }

    /// The holds of `steps` ended a moment ago, after a timeout each: the steps are on trial.
    fn put_on_trial(shared: &Shared, steps: &[Step]) {
        let mut ladder = lock(&shared.resolver.ladder);
        for &step in steps {
            let before = shared.resolver.now().saturating_sub(BACKOFF_FIRST);
            ladder.failed(step, Failure::Timeout, before);
        }
    }

    const PAIRS_AND_TARGETS: [Step; 4] = [
        Step::Pair(0),
        Step::Pair(1),
        Step::TargetDoh(0),
        Step::TargetDoh(1),
    ];

    const DROPPED: [&str; 4] = ["relay-a.test", "relay-b.test", "doh-a.test", "doh-b.test"];

    /// CI run 51251202579, Android 10: on a network that drops ODoH and the targets' own DoH, whose holds had all ended
    /// at once, the lookup after five answered at once by a preset failed twice at its deadline and was answered after
    /// 11.5 s. The preset is known to answer: each lookup that finds steps on trial is answered within about a second,
    /// and holds what it asked again, so that no later one waits for the same step.
    #[tokio::test(flavor = "current_thread")]
    async fn dropped_ways_whose_holds_end_cost_a_lookup_a_second_not_its_deadline() {
        let (shared, fake) = resolving("strict 1");
        *lock(&fake.dropped) = DROPPED.to_vec();
        put_on_trial(&shared, &PAIRS_AND_TARGETS);
        lock(&shared.resolver.ladder).answered(Step::Preset(0));
        let mut took = Vec::new();
        for name in ["one", "two", "three", "four"] {
            let started = Instant::now();
            let query = app_query(&format!("{name}.example.com"), 1);
            let (address, _) = read(answer(&shared, &query, false, None).await);
            assert_eq!(address, Some(v4(10, 53, 3, 3)), "{name}, by the preset");
            took.push(started.elapsed());
        }
        // The pairs; then the first target's own DoH; then the second's; then none is left to try.
        for (i, took) in took.iter().enumerate().take(3) {
            assert!(
                (TRIAL..TRIAL * 2).contains(took),
                "lookup {i} waited {took:?}"
            );
        }
        assert!(
            took[3] < TRIAL / 2,
            "nothing on trial, and it waited {:?}",
            took[3]
        );
        assert!(shared.resolver.status().contains("\nheld 4\n"));
        // The attempts' own timeouts, after the lookups went on, are no second failure: 10 s from the first, not 20.
        tokio::time::sleep(Duration::from_millis(1_700)).await;
        let longest = lock(&shared.resolver.ladder)
            .holds(shared.resolver.now())
            .map(|(_, left, _)| left)
            .max();
        assert!(
            longest.is_some_and(|left| left < Duration::from_secs(10)),
            "{longest:?}"
        );
        assert_eq!(fake.seen(Carry::Network).len(), 0);
    }

    /// CI run 51393811789, Android 14: on such a network, where nothing had answered yet, the lookup that found the holds of
    /// the first one ended waited each out once more, and failed after nine seconds. The preset, never asked, has it within
    /// about a second.
    #[tokio::test(flavor = "current_thread")]
    async fn the_second_lookup_where_nothing_answered_yet_comes_to_the_preset() {
        let (shared, fake) = resolving("strict 1");
        *lock(&fake.dropped) = DROPPED.to_vec();
        put_on_trial(&shared, &PAIRS_AND_TARGETS);
        for name in ["one", "two"] {
            let started = Instant::now();
            let query = app_query(&format!("{name}.example.com"), 1);
            let (address, _) = read(answer(&shared, &query, false, None).await);
            let took = started.elapsed();
            assert_eq!(address, Some(v4(10, 53, 3, 3)), "{name}, by the preset");
            assert!((TRIAL..TRIAL * 2).contains(&took), "{name}: {took:?}");
        }
    }

    /// A pair on trial that answers within its second carries the name, and nothing below is asked.
    #[tokio::test(flavor = "current_thread")]
    async fn a_pair_on_trial_that_answers_in_time_carries_the_name_alone() {
        let (shared, fake) = resolving("pairs ra>ta");
        *lock(&fake.late_relay) = Some(("relay-a.test".into(), 600));
        put_on_trial(&shared, &[Step::Pair(0), Step::TargetDoh(0)]);
        lock(&shared.resolver.ladder).answered(Step::Preset(0));
        let query = app_query("www.example.com", 1);
        let (address, _) = read(answer(&shared, &query, false, None).await);
        assert_eq!(address, Some(v4(10, 53, 1, 1)));
        assert_eq!(fake.seen(Carry::Doh).len(), 0, "no way below was asked");
        let status = shared.resolver.status();
        assert!(status.starts_with("way odoh ra ta\n"), "{status}");
        assert!(
            status.contains("\nheld 0\nholds doh-target ta failed 0 of 5;\n"),
            "{status}"
        );
    }

    /// What a pair on trial says after the lookup has ended counts: a late answer ends its hold, and it carries the next
    /// name.
    #[tokio::test(flavor = "current_thread")]
    async fn a_late_answer_of_a_pair_on_trial_frees_it() {
        let (shared, fake) = resolving("pairs ra>ta");
        *lock(&fake.late_relay) = Some(("relay-a.test".into(), 1_400));
        put_on_trial(&shared, &[Step::Pair(0)]);
        lock(&shared.resolver.ladder).answered(Step::Preset(0));
        let (address, _) =
            read(answer(&shared, &app_query("one.example.com", 1), false, None).await);
        assert_eq!(address, Some(v4(10, 53, 3, 3)));
        assert!(
            shared
                .resolver
                .status()
                .contains("\nholds odoh ra ta failed 10 of 10;\n"),
            "held meanwhile"
        );
        wait_for(|| shared.resolver.status().contains("\nholds \n")).await;
        let (address, _) =
            read(answer(&shared, &app_query("two.example.com", 1), false, None).await);
        assert_eq!(address, Some(v4(10, 53, 1, 1)), "the pair again");
        assert_eq!(fake.seen(Carry::Doh).len(), 1);
    }

    /// Likewise a reset that comes after the lookup has ended holds the pair for the reset's six minutes.
    #[tokio::test(flavor = "current_thread")]
    async fn a_late_reset_of_a_pair_on_trial_holds_it_as_a_reset() {
        let (shared, fake) = resolving("pairs ra>ta");
        fake.does(Carry::Odoh, Does::Fail(Failure::Tampered));
        *lock(&fake.late_relay) = Some(("relay-a.test".into(), 1_300));
        put_on_trial(&shared, &[Step::Pair(0)]);
        lock(&shared.resolver.ladder).answered(Step::Preset(0));
        let (address, _) =
            read(answer(&shared, &app_query("one.example.com", 1), false, None).await);
        assert_eq!(address, Some(v4(10, 53, 3, 3)));
        let reset = "\nholds odoh ra ta failed 360 of 360;\n";
        wait_for(|| shared.resolver.status().contains(reset)).await;
        assert!(shared.resolver.status().contains(reset));
    }

    /// With no way below known to answer (after an outage of everything, all is on trial), the pair is waited for.
    #[tokio::test(flavor = "current_thread")]
    async fn a_slow_pair_on_trial_is_waited_for_where_no_way_below_is_known() {
        let (shared, fake) = resolving("pairs ra>ta");
        *lock(&fake.late_relay) = Some(("relay-a.test".into(), 1_600));
        put_on_trial(
            &shared,
            &[
                Step::Pair(0),
                Step::TargetDoh(0),
                Step::Preset(0),
                Step::Preset(1),
                Step::Preset(2),
            ],
        );
        let query = app_query("www.example.com", 1);
        let (address, _) = read(answer(&shared, &query, false, None).await);
        assert_eq!(address, Some(v4(10, 53, 1, 1)));
        assert_eq!(fake.seen(Carry::Doh).len(), 0);
        assert!(!shared.resolver.status().contains("odoh ra ta failed"));
    }

    /// Where the network refuses the relays, a direct app's name goes by Oblivious DoH through the user's tool: through it
    /// in fact, not to the relay directly a second time, and by no operator that sees address and name both.
    #[tokio::test(flavor = "current_thread")]
    async fn a_direct_apps_name_goes_by_odoh_through_the_tool_where_the_relays_are_blocked() {
        let (shared, fake) = resolving("");
        *lock(&shared.chain) = Some(tool_chain());
        ways_blocked(&fake);
        *lock(&fake.through) = Some(Does::Answer);
        let query = app_query("www.example.com", 1);
        let (address, _) = read(answer(&shared, &query, false, None).await);
        assert_eq!(address, Some(v4(10, 53, 1, 1)));
        let odoh = fake.seen(Carry::Odoh);
        let through: Vec<bool> = odoh.iter().map(|e| e.through.is_some()).collect();
        assert_eq!(
            through,
            [false, false, true],
            "each relay once, then the tool"
        );
        assert_eq!(odoh[2].through.as_ref().map(|t| t.tool), Some(10_200));
        assert_eq!(fake.seen(Carry::Doh).len(), 0, "no target's own DoH");
        assert!(
            shared
                .resolver
                .status()
                .starts_with("way odoh-tool ra ta\n")
        );
    }

    /// The tool gone between a lookup's plan and the step's turn: nothing is sent.
    #[tokio::test(flavor = "current_thread")]
    async fn a_pair_through_a_tool_that_is_gone_is_not_asked_directly() {
        let (shared, fake) = resolving("");
        let config = lab_config("");
        let asked = hygiene::read(&app_query("www.example.com", 1))
            .unwrap_or_else(|| unreachable!("a query"));
        let step = Step::PairThroughTool(0);
        let got = attempt(&shared, &config, step, &asked, None, false, false).await;
        assert_eq!(got, Err(Failure::Refused));
        assert!(lock(&fake.seen).is_empty());
    }

    /// The pairs on trial and silent, a preset known to answer, and the tool turned on since: the lookup goes on to the
    /// pair through the tool, never asked yet, before the preset.
    #[tokio::test(flavor = "current_thread")]
    async fn a_trial_ends_at_a_pair_through_the_tool_before_a_way_known_below() {
        let (shared, fake) = resolving("");
        *lock(&shared.chain) = Some(tool_chain());
        *lock(&fake.dropped) = DROPPED.to_vec();
        put_on_trial(&shared, &PAIRS_AND_TARGETS);
        lock(&shared.resolver.ladder).answered(Step::Preset(0));
        let started = Instant::now();
        let query = app_query("www.example.com", 1);
        let (address, _) = read(answer(&shared, &query, false, None).await);
        assert_eq!(address, Some(v4(10, 53, 1, 1)));
        assert!((TRIAL..TRIAL * 2).contains(&started.elapsed()));
        assert_eq!(fake.seen(Carry::Doh).len(), 0);
        assert!(
            shared
                .resolver
                .status()
                .starts_with("way odoh-tool ra ta\n")
        );
    }

    /// Two names, the second begun while the first waits for a pair on trial. The pair's late answer to the first ends its
    /// hold; when the second's own second is up the pair is no longer on trial, so it is waited for, and carries it.
    #[tokio::test(flavor = "current_thread")]
    async fn a_pair_freed_by_another_lookups_late_answer_is_waited_for() {
        let (shared, fake) = resolving("pairs ra>ta");
        *lock(&fake.late_relay) = Some(("relay-a.test".into(), 1_200));
        put_on_trial(&shared, &[Step::Pair(0)]);
        lock(&shared.resolver.ladder).answered(Step::Preset(0));
        let (one, two) = (
            app_query("one.example.com", 1),
            app_query("two.example.com", 1),
        );
        let second = async {
            tokio::time::sleep(Duration::from_millis(300)).await;
            answer(&shared, &two, false, None).await
        };
        let (first, second) = tokio::join!(answer(&shared, &one, false, None), second);
        assert_eq!(read(first).0, Some(v4(10, 53, 3, 3)));
        assert_eq!(read(second).0, Some(v4(10, 53, 1, 1)), "by the pair");
        assert_eq!(fake.seen(Carry::Doh).len(), 1, "for the first name alone");
        assert!(shared.resolver.status().contains("\nholds \n"));
    }

    /// Likewise where the pair answers the first name within its second and the second name takes longer.
    #[tokio::test(flavor = "current_thread")]
    async fn a_pair_that_answered_another_lookup_in_time_is_waited_for() {
        let (shared, fake) = resolving("pairs ra>ta");
        *lock(&fake.late_relay) = Some(("relay-a.test".into(), 300));
        put_on_trial(&shared, &[Step::Pair(0)]);
        lock(&shared.resolver.ladder).answered(Step::Preset(0));
        let (one, two) = (
            app_query("one.example.com", 1),
            app_query("two.example.com", 1),
        );
        let second = async {
            tokio::time::sleep(Duration::from_millis(50)).await;
            *lock(&fake.late_relay) = Some(("relay-a.test".into(), 1_400));
            answer(&shared, &two, false, None).await
        };
        let (first, second) = tokio::join!(answer(&shared, &one, false, None), second);
        assert_eq!(read(first).0, Some(v4(10, 53, 1, 1)));
        assert_eq!(read(second).0, Some(v4(10, 53, 1, 1)));
        assert_eq!(fake.seen(Carry::Doh).len(), 0);
        assert!(shared.resolver.status().contains("\nholds \n"));
    }

    /// A preset that answered before the pair last did is not known to answer now: the pair on trial is waited for.
    #[tokio::test(flavor = "current_thread")]
    async fn a_way_below_that_answered_long_ago_does_not_end_a_trial() {
        let (shared, fake) = resolving("pairs ra>ta");
        *lock(&fake.late_relay) = Some(("relay-a.test".into(), 1_300));
        lock(&shared.resolver.ladder).answered(Step::Preset(0));
        lock(&shared.resolver.ladder).answered(Step::Pair(0));
        put_on_trial(&shared, &[Step::Pair(0)]);
        let query = app_query("www.example.com", 1);
        let (address, _) = read(answer(&shared, &query, false, None).await);
        assert_eq!(address, Some(v4(10, 53, 1, 1)));
        assert_eq!(fake.seen(Carry::Doh).len(), 0);
    }

    /// A lookup of no app that the tool's path answers, while every encrypted way is silent, still holds the ways it asked
    /// once they fail: the next one does not ask them again.
    #[tokio::test(flavor = "current_thread")]
    async fn a_lookup_the_tools_path_answers_holds_the_silent_ways() {
        let (shared, fake) = resolving("");
        *lock(&shared.chain) = Some(tool_chain());
        *lock(&fake.dropped) = [&DROPPED[..], &["p.test", "ta-dns.test"]].concat();
        let direct_pairs = || {
            let seen = fake.seen(Carry::Odoh);
            let names = seen.iter().filter(|e| !e.own);
            names.filter(|e| e.through.is_none()).count()
        };
        let route = LookupRoute::Encrypted(Some(tool_chain()));
        let one = app_query("one.example", 1);
        let (address, _) = read(answer_unnamed(&shared, &one, false, &route).await);
        assert!(address.is_some(), "by the tool");
        assert_eq!(direct_pairs(), 2);
        let both = || {
            let status = shared.resolver.status();
            status.contains("odoh ra ta failed 5 of 5;")
                && status.contains("odoh rb tb failed 5 of 5;")
        };
        // Their own 2.5 s: past the lookup's end, which came at about one.
        wait_for(both).await;
        assert!(both(), "{}", shared.resolver.status());
        let two = app_query("two.example", 1);
        let (address, _) = read(answer_unnamed(&shared, &two, false, &route).await);
        assert!(address.is_some());
        assert_eq!(direct_pairs(), 2, "held, not asked again");
    }

    /// Asks a name that begins with `kind` at each of `at`, in milliseconds, apart from the test.
    fn page(shared: &Arc<Shared>, kind: &'static str, at: &[u64]) -> JoinSet<()> {
        let mut asking = JoinSet::new();
        for (n, &at) in at.iter().enumerate() {
            let shared = Arc::clone(shared);
            asking.spawn(async move {
                tokio::time::sleep(Duration::from_millis(at)).await;
                let query = app_query(&format!("{kind}{n}.page{}.example", n % 2), 1);
                let _ = answer(&shared, &query, false, None).await;
            });
        }
        asking
    }

    /// The names that an operator was asked by a way on which it sees the phone's address too.
    fn shown(fake: &Fake) -> Vec<String> {
        let open = [Carry::Doh, Carry::Dot, Carry::Network];
        let asked = open.into_iter().flat_map(|carry| fake.seen(carry));
        let asked = asked.filter(|e| e.through.is_none() && !e.own);
        asked
            .filter_map(|e| hygiene::read(&e.body).map(|a| a.name))
            .collect()
    }

    /// The repair of 2026-12-25: a name that nobody answers, as a dead tracker's, held every way it had been asked by, and
    /// the names of all apps went by operators that see the phone's address too, or to the network's resolver. Whatever a
    /// page asks, every other name goes by Oblivious DoH and is shown to nobody else, in strict or not, on a phone that asks
    /// much or little.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn names_that_nobody_answers_take_no_other_name_off_oblivious_doh() {
        let each = |step: usize, from: u64, to: u64| (from..to).step_by(step).collect::<Vec<u64>>();
        for (what, kind, asked, others) in [
            ("one", "dead", vec![0], each(500, 250, 12_000)),
            (
                "one now and then",
                "dead",
                each(3_000, 0, 60_000),
                each(2_000, 250, 60_000),
            ),
            (
                "a quiet phone",
                "dead",
                each(3_000, 0, 150_000),
                each(5_000, 121_000, 150_000),
            ),
            ("40 at once", "dead", vec![0; 40], each(500, 250, 12_000)),
            (
                "an error for each",
                "odd",
                each(5_000, 0, 60_000),
                each(2_000, 250, 60_000),
            ),
        ] {
            for setting in ["", "strict 1"] {
                let (shared, fake) = resolving(setting);
                let _page = page(&shared, kind, &asked);
                let began = tokio::time::Instant::now();
                for at in &others {
                    tokio::time::sleep_until(began + Duration::from_millis(*at)).await;
                    let (address, way) = look_up(&shared, &format!("other{at}")).await;
                    assert_eq!(
                        (address, way.as_str()),
                        (Some(v4(10, 53, 1, 1)), "odoh ra ta"),
                        "{what}, {setting}, at {at}: {}",
                        holds(&shared)
                    );
                }
                let shown = shown(&fake);
                assert!(!shown.iter().any(|n| n.starts_with("other")), "{shown:?}");
            }
        }
    }

    /// A network that drops the ways is told as soon as before: names come to a way below as they did, at each moment of the
    /// holds. The times, in milliseconds, were measured with this test on the code before the repair of 2026-12-25 too.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn on_a_network_that_drops_the_relays_names_come_to_the_way_below_as_soon_as_before() {
        // Android asks a name again after 5 s; the names from the 11th second on find the first holds ended.
        const AT: [u64; 9] = [
            0, 5_000, 6_000, 11_000, 12_000, 13_000, 14_000, 40_000, 42_000,
        ];
        for (dropped, first, way, times) in [
            (
                2,
                "",
                "doh-target ta",
                [3_400, 0, 0, 1_000, 0, 0, 0, 1_000, 0],
            ),
            (
                4,
                "no way",
                "preset pdoh",
                [4_500, 4_500, 4_500, 1_000, 0, 0, 0, 1_000, 1_000],
            ),
        ] {
            for setting in ["", "strict 1"] {
                let (shared, fake) = resolving(setting);
                *lock(&fake.dropped) = DROPPED[..dropped].to_vec();
                fake.drop_after.store(NO_ANSWER, Ordering::Relaxed);
                for (n, (at, expected)) in AT.into_iter().zip(times).enumerate() {
                    tokio::time::sleep_until(fake.began + Duration::from_millis(at)).await;
                    let began = tokio::time::Instant::now();
                    let (address, now) = look_up(&shared, &format!("n{at}")).await;
                    let took = began.elapsed().as_millis();
                    let what = format!("{setting}, {dropped} dropped, at {at}: {now}");
                    assert_eq!(took, expected, "{what}");
                    if first.is_empty() || n > 2 {
                        assert_eq!(now, way, "{what}");
                    } else {
                        // Every way that was asked is dropped: the network's resolver, or in strict nobody.
                        assert_eq!(address.is_some(), setting.is_empty(), "{what}");
                    }
                }
            }
        }
    }

    /// The same where a connection does not open, which the Kotlin side says after 2.5 s: the way that the first name leaves behind
    /// is held as its exchange ends, at 5.4 s, and not half a second later, so that a name 5.6 s after the first finds the
    /// next way. Until the repair's review that name went to the network's resolver in plain, or in strict had no answer.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_way_whose_connection_does_not_open_is_held_as_the_names_exchange_ends() {
        for setting in ["", "strict 1"] {
            let (shared, fake) = resolving(setting);
            *lock(&fake.dropped) = DROPPED.to_vec();
            let (address, _) = look_up(&shared, "one").await;
            assert_eq!(address.is_some(), setting.is_empty(), "every way dropped");
            tokio::time::sleep_until(fake.began + Duration::from_millis(5_600)).await;
            let began = tokio::time::Instant::now();
            assert_eq!(look_up(&shared, "two").await.1, "preset pdoh");
            assert_eq!(began.elapsed().as_millis(), 2_500);
        }
    }

    /// The engine's own question is asked once by each way at a time, however many names wait there, only where one had no
    /// answer for a second, and is no part of the ways' latencies.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn the_engines_own_question_is_asked_once_and_only_beside_a_silent_name() {
        let own = |fake: &Fake| {
            let seen = [Carry::Odoh, Carry::Doh, Carry::Dot].map(|c| fake.seen(c));
            let own = seen.into_iter().flatten().filter(|e| e.own);
            own.map(|e| e.host).collect::<Vec<_>>()
        };
        let (shared, fake) = resolving("");
        *lock(&fake.direct_late) = Some(900);
        assert_eq!(look_up(&shared, "slow").await.1, "odoh ra ta");
        assert_eq!(own(&fake), Vec::<String>::new(), "each name had its answer");
        // The second runs from when the name was asked, not from when its target's key was waited for.
        let (late, by_late) = starting("pairs ra>ta");
        *lock(&by_late.late_fetch) = [("target-a.test", 600)].into();
        *lock(&by_late.direct_late) = Some(700);
        assert_eq!(look_up(&late, "after-the-key").await.1, "odoh ra ta");
        assert_eq!(own(&by_late), Vec::<String>::new(), "asked for 700 ms");
        lock(&shared.resolver.times)[0].clear();
        *lock(&fake.direct_late) = Some(100);
        let _page = page(&shared, "dead", &[0; 40]);
        tokio::time::sleep(Duration::from_millis(3_300)).await;
        assert_eq!(own(&fake), ["relay-a.test", "relay-b.test"]);
        assert_eq!(lock(&shared.resolver.times)[0].len(), 0);
        tokio::time::sleep(Duration::from_millis(1_500)).await;
        assert_eq!(own(&fake), ["relay-a.test", "relay-b.test", "doh-a.test"]);
    }

    /// The engine's own question holds a way by how it fails there: briefly where the server refuses or says nothing, and six
    /// minutes for a reset. The name beside it, silent all the while, holds nothing; without the target's key nothing is
    /// asked and nothing held; and what comes after a change of network says nothing of the new one.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn the_engines_own_question_holds_a_way_by_how_it_fails() {
        for (what, held) in [
            ("answers", ""),
            ("says nothing", "odoh ra ta failed 5 of 5;"),
            ("refuses", "odoh ra ta failed 4 of 5;"),
            ("resets", "odoh ra ta failed 359 of 360;"),
            ("answers a name alone", ""),
            ("no key", ""),
            ("another network", ""),
        ] {
            let (shared, fake) = resolving("pairs ra>ta");
            let _page = page(&shared, "dead", &[0]);
            tokio::time::sleep(Duration::from_millis(500)).await;
            match what {
                "says nothing" => *lock(&fake.dropped) = vec!["relay-a.test"],
                "refuses" => *lock(&fake.refused) = vec!["relay-a.test"],
                "resets" => fake.does(Carry::Odoh, Does::Fail(Failure::Tampered)),
                "answers a name alone" => fake.own_silent.store(true, Ordering::Relaxed),
                "no key" => {
                    fake.does(Carry::Fetch, Does::Fail(Failure::Timeout));
                    lock(&shared.resolver.keys).clear();
                }
                _ => {}
            }
            if what == "another network" {
                *lock(&fake.dropped) = vec!["relay-a.test"];
                tokio::time::sleep(Duration::from_secs(1)).await;
                shared.resolver.network_moved();
            }
            // The question goes out at a second; the way is held as the name ends, at the third.
            tokio::time::sleep_until(fake.began + Duration::from_millis(1_999)).await;
            let early = holds(&shared);
            if what == "answers a name alone" {
                assert_eq!(look_up(&shared, "other").await.1, "odoh ra ta");
            }
            assert_eq!(
                early.is_empty(),
                !matches!(what, "refuses" | "resets"),
                "{what}: {early}"
            );
            tokio::time::sleep_until(fake.began + Duration::from_millis(3_001)).await;
            let before_the_end = what == "refuses" || what == "resets";
            let now = holds(&shared);
            if before_the_end {
                // What is left of it is the machine's to say; how long it is in all tells a reset's from a refusal's.
                let of = |line: &str| line.split_once(" of ").map(|(_, whole)| whole.to_owned());
                assert!(now.starts_with("odoh ra ta failed "), "{what}: {now}");
                assert_eq!(of(&now), of(held), "{what}: {now}");
            } else {
                assert_eq!(now, held, "{what}");
            }
            let own = fake.seen(Carry::Odoh).iter().filter(|e| e.own).count();
            assert_eq!(own, usize::from(what != "no key"), "{what}");
            assert_eq!(fake.fetches(), [], "{what}");
        }
    }

    /// On a slow network, where each exchange takes 2.5 s, the first pair answers every name and the second is outrun each time.
    /// The engine's own question there has its answer after its time ([`OWN_WAIT`]), and until the repair's review it held the pair, so
    /// that a name that the first one lost went by its target's own DoH. A pair that was outrun is held for no silence.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn on_a_slow_network_the_pair_that_another_outran_is_there_when_that_one_fails() {
        for late in [2_100, 2_500, 2_900] {
            let (shared, fake) = resolving("");
            *lock(&fake.direct_late) = Some(late);
            for name in 0..5 {
                assert_eq!(look_up(&shared, &format!("n{name}")).await.1, "odoh ra ta");
                // The second pair was asked at 0.4 s, and the question there at 1.4 s.
                for _ in 0..10 {
                    tokio::time::sleep(Duration::from_millis(200)).await;
                    assert_eq!(holds(&shared), "", "{late} ms");
                }
            }
            *lock(&fake.dropped) = vec!["relay-a.test"];
            assert_eq!(look_up(&shared, "last").await.1, "odoh rb tb");
            assert_eq!(shown(&fake), Vec::<String>::new());
        }
    }

    /// The same network and a name that nobody answers: the question beside it is answered after its time, and the pair,
    /// held as the name ended, is free again then. And a question that had no answer in time says nothing of a name asked
    /// long after it: that one has a question of its own.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_late_answer_to_the_engines_question_frees_and_an_old_silence_holds_nothing() {
        let (shared, fake) = resolving("pairs ra>ta");
        *lock(&fake.direct_late) = Some(2_500);
        let _page = page(&shared, "dead", &[0]);
        for (at, held) in [
            (2_900, ""),
            (3_100, "odoh ra ta failed 5 of 5;"),
            (3_600, ""),
        ] {
            tokio::time::sleep_until(fake.began + Duration::from_millis(at)).await;
            assert_eq!(holds(&shared), held, "at {at}");
        }
        let (shared, fake) = resolving("");
        *lock(&fake.direct_late) = Some(2_900);
        // The question beside the second pair, outrun at 2.9 s, has no answer to its exchange's end.
        fake.own_silent.store(true, Ordering::Relaxed);
        assert_eq!(look_up(&shared, "slow").await.1, "odoh ra ta");
        tokio::time::sleep(Duration::from_secs(20)).await;
        assert_eq!(holds(&shared), "");
        fake.own_silent.store(false, Ordering::Relaxed);
        *lock(&fake.direct_late) = None;
        let _page = page(&shared, "odd", &[0]);
        tokio::time::sleep(Duration::from_millis(100)).await;
        assert_eq!(
            holds(&shared),
            "",
            "the question is asked anew, and answered"
        );
        assert_eq!(look_up(&shared, "other").await.1, "odoh ra ta");
        // A name that had an error for an answer, and a question that has none: held, unless another name was answered meanwhile.
        for another in [true, false] {
            let (shared, fake) = resolving("pairs ra>ta");
            fake.own_silent.store(true, Ordering::Relaxed);
            let _page = page(&shared, "odd", &[0]);
            tokio::time::sleep(Duration::from_millis(500)).await;
            if another {
                assert_eq!(look_up(&shared, "other").await.1, "odoh ra ta");
            }
            tokio::time::sleep_until(fake.began + Duration::from_millis(1_501)).await;
            // The ways below had the same two, and no other name.
            let now = holds(&shared);
            assert!(now.contains("doh-target ta failed 5 of 5;"), "{now}");
            assert_eq!(now.contains("odoh ra ta failed 5 of 5;"), !another, "{now}");
        }
    }

    /// A pair whose hold has ended and that answers again is free at once, though the name that finds it on trial has no
    /// answer: the names beside it go by it, and by no way below that answered meanwhile.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_pair_on_trial_that_answers_the_engines_question_is_free_beside_a_silent_name() {
        let (shared, fake) = resolving("");
        put_on_trial(&shared, &[Step::Pair(0), Step::Pair(1)]);
        lock(&shared.resolver.ladder).answered(Step::TargetDoh(0));
        let _page = page(&shared, "dead", &[0, 3_000]);
        tokio::time::sleep(Duration::from_millis(1_100)).await;
        assert_eq!(holds(&shared), "");
        assert_eq!(look_up(&shared, "other").await.1, "odoh ra ta");
        tokio::time::sleep(Duration::from_secs(6)).await;
        assert_eq!(look_up(&shared, "another").await.1, "odoh ra ta");
        let shown = shown(&fake);
        assert!(shown.iter().all(|n| n.starts_with("dead")), "{shown:?}");
    }

    /// Android 10, where every app's lookup is one of no app: a name that nobody answers holds no pair through a tool that
    /// answers, and one through a tool that says nothing is held as before.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_silent_name_of_no_app_holds_no_pair_through_a_tool_that_answers() {
        let (shared, fake) = relays_reset("");
        let _ = no_app(&shared, "dead").await;
        tokio::time::sleep(Duration::from_secs(3)).await;
        assert!(!holds(&shared).contains("odoh-tool"), "{}", holds(&shared));
        let (_, way, took) = no_app(&shared, "other").await;
        assert_eq!((way.as_str(), took), ("odoh-tool ra ta", 0));
        assert!(!shown(&fake).iter().any(|n| n.starts_with("other")));
        *lock(&fake.through_late) = Some(60_000);
        let _ = no_app(&shared, "third").await;
        assert!(holds(&shared).contains("odoh-tool ra ta failed"));
    }

    /// A pair the hedge outran, not on trial, is dropped with the lookup and records nothing.
    #[tokio::test(flavor = "current_thread")]
    async fn a_pair_the_hedge_outran_is_not_held() {
        let (shared, fake) = resolving("");
        *lock(&fake.dropped) = vec!["relay-a.test"];
        let query = app_query("www.example.com", 1);
        let (address, _) = read(answer(&shared, &query, false, None).await);
        assert_eq!(address, Some(v4(10, 53, 1, 2)));
        tokio::time::sleep(Duration::from_millis(2_600)).await;
        assert!(shared.resolver.status().contains("\nholds \n"));
    }

    /// The second is the trial's alone: while a pair that is not on trial is under way, however slow, the lookup waits for
    /// it, and no way below is asked.
    #[tokio::test(flavor = "current_thread")]
    async fn a_pair_not_on_trial_keeps_its_time_beside_one_that_is() {
        let (shared, fake) = resolving("");
        *lock(&fake.dropped) = vec!["relay-a.test"];
        *lock(&fake.late_relay) = Some(("relay-b.test".into(), 1_200));
        put_on_trial(&shared, &[Step::Pair(0)]);
        lock(&shared.resolver.ladder).answered(Step::Preset(0));
        let query = app_query("www.example.com", 1);
        let (address, _) = read(answer(&shared, &query, false, None).await);
        assert_eq!(address, Some(v4(10, 53, 1, 2)), "the second pair");
        assert_eq!(fake.seen(Carry::Doh).len(), 0);
    }

    /// CI run 51251202579: the step the deadline cuts off is held once its own time is out, so that the next try of
    /// Android's, five seconds after the first, does not wait it out again from the start.
    #[tokio::test(flavor = "current_thread")]
    async fn a_step_the_deadline_cuts_off_is_held_when_it_fails() {
        let (shared, fake) = resolving("strict 1");
        *lock(&fake.dropped) = DROPPED.to_vec();
        let started = Instant::now();
        let (address, rcode) =
            read(answer(&shared, &app_query("one.example.com", 1), false, None).await);
        assert_eq!((address, rcode), (None, 2), "server failure");
        assert!(started.elapsed() >= LOOKUP_DEADLINE);
        assert!(!shared.resolver.status().contains("doh-target ta failed"));
        wait_for(|| {
            shared
                .resolver
                .status()
                .contains("doh-target ta failed 5 of 5;")
        })
        .await;
        assert!(
            shared
                .resolver
                .status()
                .contains("doh-target ta failed 5 of 5;")
        );
    }

    /// [`answer_of_no_app`] for a lookup of Android's resolver.
    async fn answer_unnamed(
        shared: &Arc<Shared>,
        query: &[u8],
        tcp: bool,
        way: &LookupRoute,
    ) -> Option<Vec<u8>> {
        answer_of_no_app(shared, query, tcp, (Some(AID_DNS), way)).await
    }

    /// The way now, as the status says it, without how long.
    fn way(shared: &Shared) -> String {
        let status = shared.resolver.status();
        let way = status.lines().next().unwrap_or_default();
        let way = way.trim_start_matches("way ");
        way.split_once(" 0")
            .map_or(way, |(kind, _)| kind)
            .to_owned()
    }

    /// An app's lookup of `name`, whole: whether it had an address.
    async fn found(shared: &Arc<Shared>, name: &str) -> bool {
        let answer = answer(shared, &app_query(name, 1), false, None).await;
        read(answer).0.is_some()
    }

    /// The audit's trial A (2026-12-25): a page that asks one dead name every six seconds had the screen say, for as long as
    /// no other app's name was asked, that names have no answer. It fails alone: the pairs answer the engine's own question.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn one_dead_name_does_not_say_that_names_have_no_answer() {
        for kind in ["dead", "odd"] {
            let (shared, fake) = resolving("strict 1");
            assert!(found(&shared, "good.example.com").await);
            let _page = page(&shared, kind, &[0, 6_000, 12_000, 18_000, 24_000, 30_000]);
            for at in 1..36 {
                tokio::time::sleep_until(fake.began + Duration::from_secs(at)).await;
                assert_eq!(way(&shared), "odoh ra ta", "{kind} at {at} s");
            }
            assert_eq!(fake.changed.load(Ordering::Relaxed), 1);
        }
        // The same of no app, as each on Android 10, and at a start, where no name was answered yet.
        let (shared, _fake) = resolving("strict 1");
        *lock(&shared.chain) = Some(tool_chain());
        for _ in 0..4 {
            assert_eq!(no_app(&shared, "dead").await.0, None);
            assert_eq!(way(&shared), "none");
        }
    }

    /// With no way left it is said as the first lookup ends, for an app's name and for one of no app; and it ends once a way
    /// answers anything, though the only name still asked is a dead one.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn with_no_way_left_names_have_no_answer_until_one_answers() {
        let all = [&DROPPED[..], &["p.test", "ta-dns.test"]].concat();
        for of_no_app in [false, true] {
            let (shared, fake) = resolving("strict 1");
            *lock(&fake.dropped) = all.clone();
            let _ = if of_no_app {
                no_app(&shared, "first").await.0
            } else {
                look_up(&shared, "first").await.0
            };
            assert!(way(&shared).starts_with("failing"), "{of_no_app}");
            assert_eq!(fake.changed.load(Ordering::Relaxed), 1, "told");
            lock(&fake.dropped).clear();
            // At a hold's end the dead name has the question asked at once.
            tokio::time::sleep(Duration::from_secs(20)).await;
            assert!(!found(&shared, "dead.example.com").await);
            assert_eq!(way(&shared), "none");
            assert_eq!(fake.changed.load(Ordering::Relaxed), 2, "and told");
        }
        // The keys that do not come are no way left either.
        let (shared, fake) = starting("strict 1");
        fake.does(Carry::Fetch, Does::Fail(Failure::Refused));
        fake.does(Carry::Doh, Does::Fail(Failure::Refused));
        fake.does(Carry::Dot, Does::Fail(Failure::Refused));
        assert!(!found(&shared, "first.example.com").await);
        assert!(way(&shared).starts_with("failing"));
    }

    /// In strict, with the relays blocked, the targets' own `DoH` carries the names: a dead one says nothing of them there.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_dead_name_says_nothing_of_a_way_below_that_answers() {
        let (shared, fake) = resolving("strict 1");
        fake.does(Carry::Odoh, Does::Fail(Failure::Refused));
        assert!(found(&shared, "good.example.com").await);
        assert_eq!(way(&shared), "doh-target ta");
        assert!(!found(&shared, "dead.example.com").await);
        assert_eq!(way(&shared), "doh-target ta");
    }

    /// Both targets' resolvers answer the engine's own question and no name, as when what is behind them is down: said after
    /// names of three domains, and not taken back by that question's next answer.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn targets_that_answer_no_name_are_told_after_names_of_three_domains() {
        let (shared, _fake) = resolving("strict 1");
        for (name, said) in [
            ("dead.one.example", false),
            ("dead2.one.example", false),
            ("dead.two.example", false),
            ("dead.three.example", true),
            ("dead.one.example", true),
        ] {
            assert!(!found(&shared, name).await);
            assert_eq!(way(&shared).starts_with("failing"), said, "{name}");
        }
        tokio::time::sleep(Duration::from_secs(10)).await;
        assert!(way(&shared).starts_with("failing"));
        assert!(found(&shared, "good.example.com").await);
        assert_eq!(way(&shared), "odoh ra ta");
    }

    /// The audit's trial C: a tunnel's server name that no way answers is told as an app's name is, since with every app in the
    /// tunnel nothing else is looked up.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_servers_name_without_an_answer_is_told_as_an_apps_is() {
        let (shared, fake) = resolving("strict 1");
        ways_blocked(&fake);
        assert_eq!(endpoint(&shared, "vpn.example.net").await, None);
        assert!(way(&shared).starts_with("failing"));
        assert_eq!(fake.changed.load(Ordering::Relaxed), 1);
        // A server's name that is dead says nothing of the others.
        let (shared, _fake) = resolving("strict 1");
        assert_eq!(endpoint(&shared, "dead.example.net").await, None);
        assert_eq!(way(&shared), "none");
    }

    /// The audit's M9: a relay that failed for a moment before the night is asked at the first name of the morning. The holds
    /// had a clock that stands still in a sleep, and were still there for up to a minute of waking time.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_hold_of_the_evening_is_over_in_the_morning() {
        for failure in [Failure::Refused, Failure::Tampered] {
            let (shared, fake) = resolving("strict 1");
            fake.does(Carry::Odoh, Does::Fail(failure));
            assert_eq!(look_up(&shared, "evening").await.1, "doh-target ta");
            fake.does(Carry::Odoh, Does::Answer);
            assert_eq!(look_up(&shared, "still").await.1, "doh-target ta");
            fake.clock.pass(8 * 3_600_000);
            assert_eq!(look_up(&shared, "morning").await.1, "odoh ra ta");
        }
    }

    /// "Only Oblivious `DoH`", as the network part writes it.
    const ONLY: &str = "strict 0\nonly 0\nonly-odoh 1\nchoice odoh\npairs default";

    /// The setting of now, handed as the network part hands it.
    fn sets(shared: &Shared, setting: &str) {
        shared.set_dns(Some(lab_config(setting)));
    }

    #[test]
    fn only_odoh_reads_as_strict_with_the_pairs_alone_whatever_else_is_told() {
        let c = config(ONLY);
        assert!(c.only_odoh && c.strict && !c.only);
        assert!(!config("only-odoh 0").only_odoh && !config("").only_odoh);
        // A resolver of the user's own beside it: the switch wins.
        for setting in [
            "only-odoh 1\nchoice preset quad9-unsecured-dot\nonly 1",
            "choice doh https://dns.example/dns-query 192.0.2.1\nonly 1\nonly-odoh 1",
        ] {
            let c = config(setting);
            assert_eq!(c.choice, Choice::Odoh);
            assert!(c.only_odoh && c.strict && !c.only);
        }
        for tool in [false, true] {
            let steps = c.setup(tool, false).steps();
            let pair = |s: &Step| matches!(s, Step::Pair(_) | Step::PairThroughTool(_));
            assert!(steps.iter().all(pair), "{steps:?}");
            assert_eq!(steps.len(), if tool { 4 } else { 2 });
            assert_eq!(
                c.setup(tool, false).steps_through_tool(),
                [Step::PairThroughTool(0), Step::PairThroughTool(1)]
            );
        }
        let (shared, _) = resolving(ONLY);
        assert!(
            shared
                .resolver
                .status()
                .contains("\nstrict 1\nonly-odoh on\n")
        );
        sets(&shared, "strict 1");
        assert!(
            shared
                .resolver
                .status()
                .contains("\nstrict 1\nonly-odoh off\n")
        );
    }

    /// The tap in the middle of an app's lookup, of a renewal, of a name of no app, of a server's name, of a chained app's
    /// question and of the tool's own name: from then on nothing goes by a way below, the engine's own question to one among
    /// it, nor to the network's resolver, though each lookup began with the ways below in its list. The same where the user's
    /// pause ends in the middle of one, at their word or by its hour.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn once_only_odoh_is_on_no_lookup_under_way_goes_by_a_way_below() {
        for how in ["tap", "end", "hour"] {
            // Each was tapped at before a way below was asked, and among them: else the test asks nothing.
            for what in ["app", "renewal", "no app", "server", "chained", "tool"] {
                let mut asked = Vec::new();
                // Long enough for each in turn: the pairs, a target's own `DoH` after them, the presets, the network.
                for at in (0..4_400).step_by(200) {
                    asked.push(tapped_in_a_lookup(how, what, at).await);
                }
                assert!(asked.contains(&0), "{how} {what}");
                assert!(asked.iter().any(|n| *n > 0), "{how} {what}");
            }
        }
    }

    /// A lookup of the kind `what`, and `at` milliseconds into it the end of what lets it go by a way below, as `how` says: how
    /// many exchanges had gone so by then, after which none does.
    async fn tapped_in_a_lookup(how: &str, what: &'static str, at: u64) -> usize {
        let (shared, fake) = resolving(if how == "tap" { "" } else { ONLY });
        if what == "renewal" {
            assert_eq!(look_up(&shared, "name").await.1, "odoh ra ta");
            fake.clock.pass(61_000);
        }
        if matches!(what, "no app" | "chained" | "tool") {
            *lock(&shared.chain) = Some(tool_chain());
            // Late enough that each step through the tool fails in its turn.
            *lock(&fake.through) = Some(Does::Fail(Failure::Refused));
            *lock(&fake.through_late) = Some(700);
            shared.tool_name_for_tests("name.example.com");
        }
        *lock(&fake.dropped) = DROPPED[..2].to_vec();
        fake.drop_after.store(900, Ordering::Relaxed);
        fake.does(Carry::Doh, Does::Fail(Failure::Refused));
        fake.does(Carry::Dot, Does::Fail(Failure::Refused));
        *lock(&fake.direct_late) = Some(300);
        lock(&fake.seen).clear();
        assert_eq!(shared.pause_only_odoh(true), how != "tap");
        let asking = {
            let shared = Arc::clone(&shared);
            tokio::spawn(async move {
                let query = app_query("name.example.com", 1);
                match what {
                    "app" | "renewal" => _ = answer(&shared, &query, false, None).await,
                    "tool" => _ = answer(&shared, &query, false, Some(TOOL)).await,
                    "no app" => _ = no_app(&shared, "name").await,
                    "server" => _ = endpoint(&shared, "vpn.example.net").await,
                    _ => _ = chained(&shared, "name").await,
                }
            })
        };
        tokio::time::sleep(Duration::from_millis(at)).await;
        match how {
            "tap" => sets(&shared, ONLY),
            "end" => assert!(!shared.pause_only_odoh(false)),
            _ => fake.clock.pass(3_600_000),
        }
        let before = below(&fake);
        tokio::time::sleep(Duration::from_secs(12)).await;
        assert!(asking.is_finished());
        assert_eq!(below(&fake), before, "{how}: {what}, at {at} ms");
        before
    }

    /// How many exchanges went by a way below the pairs, directly or through the tool, or to the network's resolver.
    fn below(fake: &Fake) -> usize {
        let ways = [Carry::Doh, Carry::Dot, Carry::Network];
        ways.into_iter().map(|carry| fake.seen(carry).len()).sum()
    }

    /// An answer of a way below that was on its way at the tap reaches its app and is not kept, for an app's name, a renewal,
    /// one of no app and a chained app's question; one by a pair is.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn an_answer_of_a_way_below_that_comes_after_the_tap_is_not_kept() {
        for (what, by_pair) in [
            ("app", false),
            ("app", true),
            ("no app", false),
            ("chained", false),
        ] {
            let (shared, fake) = resolving("");
            if !by_pair {
                fake.does(Carry::Odoh, Does::Fail(Failure::Refused));
            }
            *lock(&fake.direct_late) = Some(1_000);
            *lock(&fake.through_late) = Some(1_000);
            if what != "app" {
                *lock(&shared.chain) = Some(tool_chain());
            }
            let asking = {
                let shared = Arc::clone(&shared);
                tokio::spawn(async move {
                    match what {
                        "app" => look_up(&shared, "name").await.0.is_some(),
                        "no app" => no_app(&shared, "name").await.0.is_some(),
                        _ => {
                            let (query, chain) = (app_query("name.example.com", 65), tool_chain());
                            let uid = Some(10_123);
                            let answer =
                                super::super::lookups::answer(&shared, &chain, &query, uid);
                            answer.await.is_some_and(|a| a[3].trailing_zeros() >= 4)
                        }
                    }
                })
            };
            // Handed over, and a second from its answer.
            if by_pair {
                tokio::time::sleep(Duration::from_millis(500)).await;
            } else {
                wait_for(|| below(&fake) > 0).await;
            }
            let handed = below(&fake);
            sets(&shared, ONLY);
            assert!(
                asking.await.unwrap_or(false),
                "{what}: the app has its answer"
            );
            assert_eq!(below(&fake), handed);
            let kept = shared.resolver.kept_for_tests().0 + lock(&shared.tool_answers).len();
            assert_eq!(kept, usize::from(by_pair), "{what}");
        }
    }

    /// Turned on, the switch forgets the holds, what was learned, the answers and the waits of the keys' fetches; handed again
    /// with nothing changed, as at each set-up of the tunnel, or turned off, it forgets nothing.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn turning_only_odoh_on_forgets_the_holds_and_the_answers_and_off_keeps_them() {
        // The relays reset the connections, a hold of six minutes; then, in another run, no key came, a wait of fifteen seconds.
        let (shared, fake) = resolving("");
        fake.does(Carry::Odoh, Does::Fail(Failure::Tampered));
        assert_eq!(look_up(&shared, "one").await.1, "doh-target ta");
        assert!(holds(&shared).contains("odoh ra ta failed 360 of 360;"));
        fake.does(Carry::Odoh, Does::Answer);
        sets(&shared, ONLY);
        assert_eq!(holds(&shared), "");
        assert_eq!(look_up(&shared, "two").await.1, "odoh ra ta", "at once");
        let (shared, fake) = starting("");
        fake.does(Carry::Fetch, Does::Fail(Failure::Refused));
        assert_eq!(look_up(&shared, "one").await.1, "doh-target ta");
        lock(&shared.tool_answers).insert(
            &answer_with(&app_query("t.example.com", 1), Ipv4Addr::LOCALHOST),
            shared.clock.since_boot(),
        );
        assert_ne!(holds(&shared), "");
        assert_eq!(shared.resolver.kept_for_tests().0, 1);
        fake.does(Carry::Odoh, Does::Answer);
        fake.does(Carry::Fetch, Does::Answer);
        let chains = shared.chains.load(Ordering::Acquire);
        sets(&shared, ONLY);
        assert_eq!(
            (holds(&shared), way(&shared)),
            (String::new(), "none".into())
        );
        assert_eq!(shared.resolver.kept_for_tests().0, 0);
        assert_eq!(lock(&shared.tool_answers).len(), 0);
        assert_ne!(
            shared.chains.load(Ordering::Acquire),
            chains,
            "open flows are decided again"
        );
        assert_eq!(look_up(&shared, "two").await.1, "odoh ra ta", "at once");
        *lock(&fake.refused) = vec!["relay-a.test"];
        assert_eq!(look_up(&shared, "three").await.1, "odoh rb tb");
        let (held, chains) = (holds(&shared), shared.chains.load(Ordering::Acquire));
        assert!(held.contains("odoh ra ta failed"));
        sets(&shared, ONLY);
        assert_eq!(
            (holds(&shared), shared.resolver.kept_for_tests().0),
            (held.clone(), 2)
        );
        assert_eq!(shared.chains.load(Ordering::Acquire), chains);
        sets(&shared, "");
        assert_eq!(
            (holds(&shared), shared.resolver.kept_for_tests().0),
            (held, 2)
        );
        assert_ne!(shared.chains.load(Ordering::Acquire), chains);
        assert_eq!(
            shared.resolver.keys_held().len(),
            2,
            "the keys stay either way"
        );
    }

    /// The tool's own names go by the pairs directly, never through the tool, which may be waiting for that very name; a
    /// chained app's other questions by the pairs through the tool; and where the relays are blocked neither gets an answer.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn the_tools_own_names_and_a_chained_apps_questions_have_the_pairs_alone() {
        let (shared, fake) = resolving(ONLY);
        *lock(&shared.chain) = Some(tool_chain());
        let of_tool = async |name: &str| {
            let query = app_query(&format!("{name}.example.com"), 1);
            read(answer(&shared, &query, false, Some(10_200)).await).0
        };
        assert!(of_tool("server").await.is_some());
        assert_eq!(through(&fake), 0);
        assert!(chained(&shared, "https").await);
        assert_eq!((through(&fake), below(&fake)), (1, 0));
        *lock(&fake.dropped) = vec!["relay-a.test", "relay-b.test"];
        let began = tokio::time::Instant::now();
        assert_eq!(of_tool("other").await, None);
        assert!(began.elapsed() <= LOOKUP_DEADLINE);
        assert_eq!((through(&fake), below(&fake)), (1, 0));
        *lock(&fake.through) = Some(Does::Fail(Failure::Refused));
        assert!(!chained(&shared, "another").await);
        assert_eq!(below(&fake), 0);
    }

    /// One reset costs five seconds with nothing below the pairs, not six minutes; with the ways below it is as before.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn with_only_odoh_one_reset_does_not_take_the_names_away_for_minutes() {
        for (setting, back) in [(ONLY, "odoh ra ta"), ("strict 1", "doh-target ta")] {
            let (shared, fake) = resolving(setting);
            fake.does(Carry::Odoh, Does::Fail(Failure::Tampered));
            let _ = look_up(&shared, "one").await;
            fake.does(Carry::Odoh, Does::Answer);
            tokio::time::sleep(Duration::from_secs(6)).await;
            assert_eq!(look_up(&shared, "two").await.1, back);
        }
    }

    /// After an outage of the targets' keys for an hour, the names are back within a minute, where they would have waited up to
    /// an hour for the next fetch; with the ways below the waits are as before.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn with_only_odoh_names_are_back_within_a_minute_of_the_keys() {
        for (setting, soon) in [(ONLY, true), ("strict 1", false)] {
            let (shared, fake) = starting(setting);
            fake.does(Carry::Fetch, Does::Fail(Failure::Timeout));
            for n in 0..120 {
                let _ = look_up(&shared, &format!("out{n}")).await;
                tokio::time::sleep(Duration::from_secs(30)).await;
            }
            fake.does(Carry::Fetch, Does::Answer);
            tokio::time::sleep(Duration::from_secs(60)).await;
            assert_eq!(
                look_up(&shared, "back").await.1 == "odoh ra ta",
                soon,
                "{setting}"
            );
        }
    }

    /// How a lookup of `uid` over UDP or TCP goes, as `udp::way_for` and `tcp::upstream` send it, and what it gets: its
    /// address, and its RCODE; `None` where it goes nowhere or into its app's own tunnel.
    async fn asks(
        shared: &Arc<Shared>,
        uid: Option<u32>,
        tcp: bool,
        query: &[u8],
    ) -> Option<(Option<IpAddr>, u8)> {
        let to = SocketAddr::new(IpAddr::V4(shared.addresses.dns4), 53);
        let protocol = if tcp { packet::TCP } else { packet::UDP };
        let answer = match shared.lookups_route(uid, protocol, to) {
            way @ (LookupRoute::Encrypted(_) | LookupRoute::Tunnel(_)) => {
                answer_of_no_app(shared, query, tcp, (uid, &way)).await
            }
            LookupRoute::Route(Route::Direct) => answer(shared, query, tcp, uid).await,
            LookupRoute::Route(Route::Tool(chain)) => {
                super::super::lookups::answer(shared, &chain, query, uid).await
            }
            LookupRoute::Route(Route::Tunnel(_) | Route::Refused | Route::Cut) => return None,
        };
        Some(read(answer))
    }

    const APP: u32 = 10_500;
    const CHAINED: u32 = 10_123;
    const TUNNELLED: u32 = 10_300;
    const TOOL: u32 = 10_200;

    /// A tunnel that carries every destination, with one app sent through it.
    fn tunnel_of_an_app() -> super::super::TunnelSetting {
        let all = super::super::tunnels::tests::configured(1, "0.0.0.0/0, ::/0", false);
        super::super::TunnelSetting {
            tunnels: vec![all],
            routes: [(TUNNELLED, 1)].into_iter().collect(),
            ..super::super::TunnelSetting::default()
        }
    }

    /// The promise itself: whoever asks (an app that goes directly, one through the tool, the tool, Android's resolver, nobody
    /// that Android names), whatever carries apps (nothing, a tool, a tunnel, both), whatever is down, over UDP and TCP, no
    /// name but the network's own reaches anyone who sees the phone's address too; and who gets no answer is told so within
    /// 4.5 s, never left waiting.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn with_only_odoh_no_name_reaches_who_sees_the_address_too() {
        let relays = vec!["relay-a.test", "relay-b.test"];
        for (tool, tunnel) in [(false, false), (true, false), (false, true), (true, true)] {
            for down in ["nothing", "reset", "dropped", "no key", "all"] {
                for tcp in [false, true] {
                    let (shared, fake) = if down == "no key" {
                        starting(ONLY)
                    } else {
                        resolving(ONLY)
                    };
                    if tool {
                        *lock(&shared.chain) = Some(tool_chain());
                    }
                    if tunnel {
                        shared.tunnels.set(&tunnel_of_an_app());
                    }
                    match down {
                        "reset" => {
                            fake.does(Carry::Odoh, Does::Fail(Failure::Tampered));
                            *lock(&fake.through) = Some(Does::Answer);
                        }
                        "dropped" => lock(&fake.dropped).clone_from(&relays),
                        "no key" => fake.does(Carry::Fetch, Does::Fail(Failure::Refused)),
                        "all" => {
                            ways_blocked(&fake);
                            fake.does(Carry::Fetch, Does::Fail(Failure::Refused));
                        }
                        _ => {}
                    }
                    for round in 0..3 {
                        for uid in [Some(APP), Some(CHAINED), Some(TOOL), Some(AID_DNS), None] {
                            let what =
                                format!("{uid:?}, tool {tool}, tunnel {tunnel}, {down}, tcp {tcp}");
                            let chained = tool && uid == Some(CHAINED);
                            let kind = if chained { 65 } else { 1 };
                            let name = format!("n{round}-{}.example.com", uid.unwrap_or(0));
                            let began = tokio::time::Instant::now();
                            let got = asks(&shared, uid, tcp, &app_query(&name, kind)).await;
                            let took = began.elapsed();
                            assert!(
                                took <= if chained {
                                    TOOL_DEADLINE
                                } else {
                                    LOOKUP_DEADLINE
                                },
                                "{what}"
                            );
                            // A lookup of no owner beside a tool's apps goes nowhere, as it always has.
                            let nowhere = uid.is_none() && tool && !tunnel;
                            assert_eq!(got.is_none(), nowhere, "{what}");
                            let Some((address, rcode)) = got else {
                                continue;
                            };
                            if down == "nothing" {
                                assert_eq!(rcode, 0, "{what}");
                            } else if address.is_none() && !chained {
                                assert_eq!(rcode, 2, "{what}: server failure");
                            }
                            assert_eq!(below(&fake), 0, "{what}");
                        }
                        tokio::time::sleep(Duration::from_secs(7)).await;
                    }
                    // The network's own names go to it, for each of them.
                    for uid in [Some(APP), Some(TOOL), Some(AID_DNS)] {
                        let query = app_query("printer.home.arpa", 1);
                        let got = asks(&shared, uid, tcp, &query).await;
                        assert_eq!(got, Some((Some(v4(10, 53, 5, 5)), 0)));
                    }
                    assert_eq!(fake.seen(Carry::Network).len(), 3);
                    assert_eq!(below(&fake), 3);
                }
            }
        }
    }

    /// A lookup that was to go through the tunnel a moment before the tap is not asked there after it.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn with_only_odoh_the_engine_asks_no_tunnels_server() {
        for (setting, asked) in [("strict 1", true), (ONLY, false)] {
            let (shared, _fake) = resolving(setting);
            shared.tunnels.set(&tunnel_of_an_app());
            let query = app_query("one.example.com", 1);
            let _ = answer_unnamed(&shared, &query, false, &LookupRoute::Tunnel(1)).await;
            let sent = shared.counters.bytes_up.load(Ordering::Relaxed);
            assert_eq!(sent > 0, asked, "{setting}");
        }
    }

    /// `DNS` over `TCP` on a connection of no owner, or of Android's resolver, that was opened before the tap: each question on
    /// it is decided again.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn an_open_connection_of_lookups_of_no_app_follows_only_odoh() {
        use tokio::io::{AsyncReadExt, AsyncWriteExt};
        for uid in [None, Some(AID_DNS)] {
            let (shared, fake) = resolving("strict 1");
            shared.tunnels.set(&tunnel_of_an_app());
            let at = SocketAddr::new(IpAddr::V4(shared.addresses.dns4), 53);
            let stream = connect_lookups(&shared, TcpLookups::Unnamed(at, uid)).await;
            let mut stream = stream.unwrap_or_else(|_| unreachable!("connects"));
            sets(&shared, ONLY);
            let query = app_query("tcp.example.com", 1);
            let mut framed = u16::try_from(query.len())
                .unwrap_or(0)
                .to_be_bytes()
                .to_vec();
            framed.extend_from_slice(&query);
            assert!(stream.write_all(&framed).await.is_ok());
            let mut length = [0u8; 2];
            assert!(stream.read_exact(&mut length).await.is_ok(), "{uid:?}");
            let mut got = vec![0u8; usize::from(u16::from_be_bytes(length))];
            assert!(stream.read_exact(&mut got).await.is_ok());
            assert_eq!(read(Some(got)).0, Some(v4(10, 53, 1, 1)));
            assert_eq!((fake.seen(Carry::Odoh).len(), below(&fake)), (1, 0));
        }
    }

    /// The status's line of the switch.
    fn switch(shared: &Shared) -> String {
        let status = shared.resolver.status();
        let line = status.lines().find_map(|l| l.strip_prefix("only-odoh "));
        line.unwrap_or_default().to_owned()
    }

    /// The network blocks the relays, and the user pauses the switch: names go by the ways below after the pairs, encrypted,
    /// and never to the network's resolver; where none of those answers either, that is said. Without the switch there is
    /// nothing to pause.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_pause_lets_names_go_by_the_other_encrypted_ways_and_never_in_plain() {
        let (shared, fake) = resolving(ONLY);
        fake.does(Carry::Odoh, Does::Fail(Failure::Tampered));
        assert_eq!(look_up(&shared, "one").await.0, None);
        assert!(way(&shared).starts_with("failing"));
        assert_eq!(switch(&shared), "on");
        let told = fake.changed.load(Ordering::Relaxed);
        assert!(shared.pause_only_odoh(true));
        assert_eq!(
            way(&shared),
            "none",
            "that names had no answer is of before"
        );
        assert_eq!(switch(&shared), "paused 3600");
        assert_eq!(
            look_up(&shared, "two").await,
            (Some(v4(10, 53, 3, 3)), "doh-target ta".into())
        );
        assert!(fake.changed.load(Ordering::Relaxed) > told);
        assert_eq!(look_up(&shared, "three").await.1, "doh-target ta");
        ways_blocked(&fake);
        for name in ["four", "five", "six"] {
            assert_eq!(look_up(&shared, name).await.0, None);
            tokio::time::sleep(Duration::from_secs(5)).await;
        }
        assert!(way(&shared).starts_with("failing"));
        assert!(switch(&shared).starts_with("paused"));
        assert_eq!(fake.seen(Carry::Network).len(), 0);
        for setting in ["", "strict 1"] {
            let (shared, _) = resolving(setting);
            assert!(!shared.pause_only_odoh(true));
            assert_eq!(switch(&shared), "off");
        }
    }

    /// The switch turned on and paused at once, in the middle of a lookup that began with the network's resolver as its last way: it
    /// may go by the other encrypted ways still, and not to that one.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_lookup_from_before_the_switch_does_not_go_in_plain_in_its_pause() {
        for paused in [false, true] {
            let (shared, fake) = resolving("");
            for carry in [Carry::Odoh, Carry::Doh, Carry::Dot] {
                fake.does(carry, Does::Fail(Failure::Refused));
            }
            *lock(&fake.direct_late) = Some(300);
            let asking = {
                let shared = Arc::clone(&shared);
                tokio::spawn(async move { found(&shared, "name.example.com").await })
            };
            tokio::time::sleep(Duration::from_millis(400)).await;
            if paused {
                sets(&shared, ONLY);
                assert!(shared.pause_only_odoh(true));
            }
            assert_eq!(asking.await.unwrap_or(false), !paused);
            assert!(fake.seen(Carry::Doh).len() + fake.seen(Carry::Dot).len() > 0);
            assert_eq!(fake.seen(Carry::Network).is_empty(), paused);
        }
    }

    /// The pause ends once a pair answers a name: directly, through the tool, for an app's name, for one of no app, for a
    /// server's or for a chained app's question. Not once it answers the engine's own question, which a target answers also when
    /// it answers no name.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_pause_ends_once_a_pair_answers_a_name() {
        for what in ["app", "app by the tool", "no app", "server", "chained"] {
            let (shared, fake) = resolving(ONLY);
            *lock(&fake.refused) = vec!["relay-a.test", "relay-b.test"];
            if matches!(what, "app by the tool" | "no app" | "chained") {
                *lock(&shared.chain) = Some(tool_chain());
                *lock(&fake.through) = Some(Does::Fail(Failure::Refused));
            }
            assert!(shared.pause_only_odoh(true));
            assert_eq!(look_up(&shared, "before").await.1, "doh-target ta");
            assert!(switch(&shared).starts_with("paused"), "{what}");
            let told = fake.changed.load(Ordering::Relaxed);
            tokio::time::sleep(Duration::from_secs(20)).await;
            *lock(&fake.through) = None;
            match what {
                "app by the tool" => _ = look_up(&shared, "now").await,
                "no app" => _ = no_app(&shared, "now").await,
                "chained" => assert!(chained(&shared, "now").await),
                _ => {
                    lock(&fake.refused).clear();
                    if what == "app" {
                        _ = look_up(&shared, "now").await;
                    } else {
                        assert!(endpoint(&shared, "vpn.example.net").await.is_some());
                    }
                }
            }
            assert_eq!(switch(&shared), "on", "{what}");
            assert!(fake.changed.load(Ordering::Relaxed) > told, "{what}: told");
        }
        let (shared, fake) = resolving(ONLY);
        assert!(shared.pause_only_odoh(true));
        assert!(!found(&shared, "dead.example.com").await);
        assert!(fake.seen(Carry::Odoh).iter().any(|e| e.own));
        assert!(switch(&shared).starts_with("paused"));
    }

    /// What may end a pause: its name, what does it, and the switch's line after it.
    type Ends<'a> = (&'a str, &'a dyn Fn(&Shared), &'a str);

    /// It ends on another network, by another setting and with the switch, not by the same setting handed again, nor by the
    /// clear of what the engine keeps, as at a wipe: whoever holds the phone then would else see that something was cleared.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_pause_ends_on_another_network_and_by_another_setting() {
        let other = format!("{ONLY}\npairs ra>ta");
        let ends: [Ends; 6] = [
            ("handed again", &|s| sets(s, ONLY), "paused 3600"),
            ("cleared", &|s| s.clear_activity(), "paused 3600"),
            (
                "a proxy's way",
                &|s| s.resolver.ways_changed(),
                "paused 3600",
            ),
            ("network", &|s| s.resolver.network_moved(), "on"),
            ("pairs", &|s| sets(s, &other), "on"),
            ("off", &|s| sets(s, "strict 1"), "off"),
        ];
        for (what, end, left) in ends {
            let (shared, _fake) = resolving(ONLY);
            assert!(shared.pause_only_odoh(true));
            end(&shared);
            assert_eq!(switch(&shared), left, "{what}");
            // Turned on again, it is on, whatever was before.
            if what == "off" {
                sets(&shared, ONLY);
                assert_eq!(switch(&shared), "on");
            }
        }
    }

    /// The hour runs on while the phone sleeps, and ends the pause at its moment with no timer: nothing goes by a way below
    /// from then on, and none is said to be the way now.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_pause_ends_after_an_hour_also_in_a_sleep() {
        let (shared, fake) = resolving(ONLY);
        fake.does(Carry::Odoh, Does::Fail(Failure::Refused));
        assert!(shared.pause_only_odoh(true));
        assert_eq!(look_up(&shared, "one").await.1, "doh-target ta");
        fake.clock.pass(3_599_000);
        assert_eq!(switch(&shared), "paused 1");
        assert_eq!(look_up(&shared, "two").await.1, "doh-target ta");
        let before = below(&fake);
        fake.clock.pass(1_000);
        assert_eq!(
            (switch(&shared), way(&shared)),
            ("on".into(), "none".into())
        );
        assert_eq!(look_up(&shared, "three").await.0, None);
        assert_eq!(below(&fake), before);
        // Tapped again, it is an hour from then.
        assert!(shared.pause_only_odoh(true));
        fake.clock.pass(60_000);
        assert!(shared.pause_only_odoh(true));
        assert_eq!(switch(&shared), "paused 3600");
        // A clock that cannot be read lets nothing through.
        fake.clock.fail_boot();
        assert_eq!(switch(&shared), "on");
        assert!(!shared.pause_only_odoh(true));
    }

    /// What a way below answers once the pause is over reaches its app, is not kept, and is not said to be the way now.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn an_answer_of_a_way_below_after_the_pause_is_not_kept_nor_the_way_now() {
        let (shared, fake) = resolving(ONLY);
        *lock(&fake.refused) = vec!["relay-a.test", "relay-b.test"];
        assert!(shared.pause_only_odoh(true));
        assert_eq!(look_up(&shared, "kept").await.1, "doh-target ta");
        assert_eq!(shared.resolver.kept_for_tests().0, 1);
        *lock(&fake.direct_late) = Some(1_000);
        let asking = {
            let shared = Arc::clone(&shared);
            tokio::spawn(async move { found(&shared, "late.example.com").await })
        };
        tokio::time::sleep(Duration::from_millis(500)).await;
        shared.pause_only_odoh(false);
        // Another name says meanwhile that none has an answer now, and the late one takes nothing of that back.
        assert_eq!(look_up(&shared, "other").await.0, None);
        assert!(way(&shared).starts_with("failing"));
        assert!(asking.await.unwrap_or(false), "the app has its answer");
        assert_eq!(shared.resolver.kept_for_tests().0, 1);
        assert_eq!(switch(&shared), "on");
        assert!(way(&shared).starts_with("failing"));
        assert!(shared.pause_only_odoh(true));
        assert_eq!(way(&shared), "none", "of the pause before");
    }

    /// A pair answers late what was asked on the network before, or by the setting before, the switch turned off and on: that says
    /// nothing of the pause that began since. A chained app's question, which the ladder records nothing of, among them.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_pairs_answer_of_before_does_not_end_the_pause_of_now() {
        for what in ["network", "setting", "setting, chained", "neither"] {
            let (shared, fake) = resolving(ONLY);
            *lock(&fake.direct_late) = Some(1_000);
            *lock(&fake.through_late) = Some(1_000);
            let by_tool = what.ends_with("chained");
            if by_tool {
                *lock(&shared.chain) = Some(tool_chain());
            }
            let asking = {
                let shared = Arc::clone(&shared);
                tokio::spawn(async move {
                    if by_tool {
                        chained(&shared, "late").await
                    } else {
                        found(&shared, "late.example.com").await
                    }
                })
            };
            tokio::time::sleep(Duration::from_millis(500)).await;
            assert!(!fake.seen(Carry::Odoh).is_empty(), "handed over");
            match what {
                "network" => shared.resolver.network_moved(),
                "setting" | "setting, chained" => {
                    sets(&shared, "strict 1");
                    sets(&shared, ONLY);
                }
                _ => {}
            }
            assert!(shared.pause_only_odoh(true));
            assert!(asking.await.unwrap_or(false), "the app has its answer");
            let paused = switch(&shared).starts_with("paused");
            assert_eq!(paused, what != "neither", "{what}");
        }
    }

    /// An engine that takes over with the switch off ends the pause that it was handed: turned on again while no engine is in place,
    /// the switch is on.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn an_engine_that_takes_over_with_the_switch_off_ends_the_pause() {
        let (shared, _) = resolving(ONLY);
        assert!(shared.pause_only_odoh(true));
        let next = |setting: &str| {
            let mut next = Resolver::new(Arc::clone(&shared.resolver.clock));
            next.pause = Arc::clone(&shared.resolver.pause);
            next.set(Some(lab_config(setting)));
            next.pause.left(next.now()).is_some()
        };
        assert!(next(ONLY), "the same setting");
        assert!(!next("strict 1"));
        assert!(!next(ONLY), "turned on again");
    }

    /// A way that is on trial, or that had no answer to the engine's own question, is none that is left; what that question came to
    /// on the network before says nothing of this one, where a dead name would else be told of all.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_way_is_left_by_what_is_known_of_it_on_this_network() {
        let (shared, _) = resolving("pairs ra>ta\nonly-odoh 1");
        let left = || {
            let config = shared.resolver.config();
            config.is_some_and(|config| way_left(&shared, &config))
        };
        assert!(left());
        put_on_trial(&shared, &[Step::Pair(0)]);
        assert!(!left(), "on trial");
        lock(&shared.resolver.ladder).heard(Step::Pair(0), shared.resolver.now());
        assert!(left());
        let epoch = lock(&shared.resolver.ladder).epoch();
        lock(&shared.resolver.own).push(Own {
            step: Step::Pair(0),
            epoch,
            under_way: false,
            silent: false,
            failed: Some((Failure::Timeout, shared.resolver.now())),
        });
        assert!(!left(), "its own question had none");
        shared.resolver.network_moved();
        assert!(left(), "another network");
    }

    /// Turned off while names had no answer, the switch takes that word with it, whatever strict says: other ways are asked now.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn turned_off_the_switch_no_longer_says_that_names_have_no_answer() {
        for after in ["", "strict 1"] {
            let (shared, fake) = resolving(ONLY);
            fake.does(Carry::Odoh, Does::Fail(Failure::Refused));
            assert_eq!(look_up(&shared, "one").await.0, None);
            assert!(way(&shared).starts_with("failing"));
            sets(&shared, after);
            assert_eq!(way(&shared), "none", "{after}");
            assert_ne!(holds(&shared), "", "the holds stay");
            assert_eq!(look_up(&shared, "two").await.1, "doh-target ta");
        }
    }

    /// The pause changes the list of ways and nothing else: a lookup of no app still goes through no tunnel.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn in_a_pause_no_lookup_of_no_app_goes_through_a_tunnel() {
        let (shared, fake) = resolving(ONLY);
        shared.tunnels.set(&tunnel_of_an_app());
        ways_blocked(&fake);
        assert!(shared.pause_only_odoh(true));
        for uid in [None, Some(AID_DNS)] {
            for tcp in [false, true] {
                let got = asks(&shared, uid, tcp, &app_query("name.example.com", 1)).await;
                assert_eq!(got, Some((None, 2)));
            }
        }
        assert_ne!(below(&fake), 0);
        assert_eq!(shared.counters.bytes_up.load(Ordering::Relaxed), 0);
    }

    /// A configuration whose server is known by name, on a network that blocks the relays: once the user pauses the switch, or
    /// turns it off, the tunnel asks for the name again within five seconds, not a minute later.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_tunnel_that_waits_for_its_servers_name_asks_again_once_the_switch_is_paused() {
        for off in [false, true] {
            let (shared, fake) = resolving(ONLY);
            *lock(&fake.refused) = vec!["relay-a.test", "relay-b.test"];
            let connecting = super::super::tunnels::tests::connecting_by_name(&shared);
            // Past its first tries, five, ten and twenty seconds apart: the next is forty after the third.
            tokio::time::sleep(Duration::from_secs(40)).await;
            assert_eq!(below(&fake), 0);
            assert!(way(&shared).starts_with("failing"), "nothing else says why");
            assert_eq!(
                super::super::tunnels::tests::error_of(&shared),
                Some("resolve")
            );
            if off {
                sets(&shared, "strict 1");
            } else {
                assert!(shared.pause_only_odoh(true));
            }
            tokio::time::sleep(Duration::from_secs(1)).await;
            assert!(below(&fake) > 0, "{off}");
            connecting.abort();
        }
    }

    const RELAYS: [&str; 2] = ["relay-a.test", "relay-b.test"];

    /// Names are out: the relays refuse every connection, and a name has just asked both.
    async fn out(setting: &str) -> (Arc<Shared>, Arc<Fake>) {
        let (shared, fake) = resolving(setting);
        *lock(&fake.refused) = RELAYS.to_vec();
        assert!(!found(&shared, "first.example.com").await);
        assert!(way(&shared).starts_with("failing"));
        (shared, fake)
    }

    /// How often the engine asked a pair of its own accord, by the status.
    fn asked_itself(shared: &Shared) -> usize {
        let status = shared.resolver.status();
        let line = status.lines().find_map(|l| l.strip_prefix("asked-itself "));
        line.and_then(|n| n.parse().ok()).unwrap_or(usize::MAX)
    }

    /// Whom the engine asked its own question, in order, each with whether it was through the tool.
    fn own_asked(fake: &Fake) -> Vec<(String, bool)> {
        let own = fake.seen(Carry::Odoh).into_iter().filter(|e| e.own);
        own.map(|e| (e.host, e.through.is_some())).collect()
    }

    /// The minute is over: the engine is told to ask, and the question has its time.
    async fn asks_itself(shared: &Arc<Shared>) {
        ask_while_out(shared);
        tokio::time::sleep(Duration::from_millis(100)).await;
    }

    /// Under Android's Private DNS set to a provider hardly anyone asks for a name: the relays answer again and nobody would notice.
    /// The engine asks a pair itself, held or not. While it has no answer nothing changes; its answer frees that pair alone, ends
    /// what is said of the names and is told, and is taken for no name's: the way is not known yet, and no lookup is counted.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn while_names_are_out_a_pair_is_asked_and_its_answer_is_no_names() {
        let (shared, fake) = out(ONLY).await;
        assert_eq!(own_asked(&fake), []);
        let told = fake.changed.load(Ordering::Relaxed);
        lock(&fake.refused).clear();
        let counted = |shared: &Shared| {
            let status = shared.resolver.status();
            let line = status.lines().find(|l| l.starts_with("answers "));
            line.unwrap_or_default().to_owned()
        };
        let before = counted(&shared);
        assert!(holds(&shared).contains("odoh ra ta failed 5 of 5;"));
        asks_itself(&shared).await;
        assert_eq!(own_asked(&fake), fetched(&[("relay-a.test", false)]));
        assert_eq!(asked_itself(&shared), 1);
        assert_eq!(way(&shared), "none");
        assert_eq!(fake.changed.load(Ordering::Relaxed), told + 1);
        assert_eq!(holds(&shared), "odoh rb tb failed 5 of 5;");
        assert_eq!(counted(&shared), before);
        assert_eq!(lock(&shared.resolver.times)[0].len(), 0);
        // Names have a way again: nothing more is asked, and the next name goes by it.
        asks_itself(&shared).await;
        assert_eq!(asked_itself(&shared), 1);
        assert_eq!(look_up(&shared, "next").await.1, "odoh ra ta");
    }

    /// Only while names are out: each other state asks nothing.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn the_engine_asks_nothing_of_its_own_accord_while_names_are_not_out() {
        for (what, asks) in [
            ("out", 1),
            ("out, the holds gone with the network's validation", 1),
            ("nothing asked yet", 0),
            ("answered", 0),
            ("paused", 0),
            ("strict alone", 0),
            ("the switch turned off", 0),
            ("no resolver", 0),
            ("another network", 0),
        ] {
            let (shared, _fake) = match what {
                "nothing asked yet" => resolving(ONLY),
                "answered" => {
                    let (shared, fake) = resolving(ONLY);
                    assert!(found(&shared, "good.example.com").await);
                    (shared, fake)
                }
                "strict alone" => {
                    let (shared, fake) = resolving("strict 1");
                    ways_blocked(&fake);
                    assert!(!found(&shared, "first.example.com").await);
                    assert!(way(&shared).starts_with("failing"));
                    (shared, fake)
                }
                _ => out(ONLY).await,
            };
            match what {
                "paused" => {
                    assert!(shared.pause_only_odoh(true));
                    assert!(!found(&shared, "dead.example.com").await);
                    lock(&shared.resolver.ladder).failing(shared.resolver.now());
                }
                "the switch turned off" => {
                    sets(&shared, "strict 1");
                    lock(&shared.resolver.ladder).failing(shared.resolver.now());
                }
                "no resolver" => _ = shared.resolver.set(None),
                "another network" => shared.resolver.network_moved(),
                "out, the holds gone with the network's validation" => {
                    shared.resolver.network(false, false, "");
                    shared.resolver.network(false, true, "");
                    assert_eq!(holds(&shared), "");
                    assert!(way(&shared).starts_with("failing"));
                }
                _ => {}
            }
            asks_itself(&shared).await;
            assert_eq!(asked_itself(&shared), asks, "{what}");
        }
    }

    /// Each pair has its turn, through the user's tool too while one is on, held or not and whatever holds it; one that a lookup
    /// asks at that moment, or the engine's own question beside it, is passed over, and where that is every one nothing is asked.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn the_pairs_are_asked_in_turn_and_never_beside_a_lookup() {
        let (a, b) = (("relay-a.test", false), ("relay-b.test", false));
        let (ta, tb) = (("relay-a.test", true), ("relay-b.test", true));
        for tool in [false, true] {
            let (shared, fake) = resolving(ONLY);
            *lock(&fake.refused) = RELAYS.to_vec();
            if tool {
                *lock(&shared.chain) = Some(tool_chain());
                *lock(&fake.through) = Some(Does::Fail(Failure::Refused));
            }
            assert!(!found(&shared, "first.example.com").await);
            for _ in 0..5 {
                asks_itself(&shared).await;
            }
            let turns: &[_] = if tool {
                &[a, b, ta, tb, a]
            } else {
                &[a, b, a, b, a]
            };
            assert_eq!(own_asked(&fake), fetched(turns), "{tool}");
        }
        // The holds are over, and a name asks the first pair, then the second beside it.
        let (shared, fake) = out(ONLY).await;
        lock(&fake.refused).clear();
        *lock(&fake.dropped) = RELAYS.to_vec();
        tokio::time::sleep(Duration::from_secs(20)).await;
        let _page = page(&shared, "name", &[0]);
        tokio::time::sleep(Duration::from_millis(100)).await;
        let asked = |fake: &Fake| {
            fake.seen(Carry::Odoh)
                .last()
                .map(|e| (e.host.clone(), e.own))
        };
        assert_eq!(asked(&fake), Some(("relay-a.test".into(), true)), "its own");
        ask_while_out(&shared);
        tokio::time::sleep(Duration::from_millis(100)).await;
        assert_eq!(asked(&fake), Some(("relay-b.test".into(), true)));
        assert_eq!(asked_itself(&shared), 1);
        tokio::time::sleep(Duration::from_millis(500)).await;
        ask_while_out(&shared);
        assert_eq!(asked_itself(&shared), 1, "both are asked by the name");
        tokio::time::sleep(Duration::from_secs(10)).await;
        ask_while_out(&shared);
        assert_eq!(asked_itself(&shared), 2, "none is any more");
    }

    /// Both pairs are held, one for a reset that grew and one for silence: the one whose turn it is is asked in the middle of its hold,
    /// and only its own goes.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_long_hold_does_not_keep_a_pair_from_its_turn() {
        let (shared, _fake) = resolving(ONLY);
        let now = shared.resolver.now();
        {
            let mut ladder = lock(&shared.resolver.ladder);
            for ago in [300, 200, 150, 100, 0] {
                let at = now.saturating_sub(Duration::from_secs(ago));
                ladder.failed(Step::Pair(0), Failure::Tampered, at);
            }
            ladder.failed(Step::Pair(1), Failure::Timeout, now);
            ladder.failing(now);
        }
        assert_eq!(
            holds(&shared),
            "odoh ra ta failed 80 of 80;odoh rb tb failed 5 of 5;"
        );
        asks_itself(&shared).await;
        assert_eq!(holds(&shared), "odoh rb tb failed 5 of 5;");
        assert_eq!(look_up(&shared, "next").await.1, "odoh ra ta");
    }

    /// However the question fails, nothing changes by it: how long names have had no answer, what is told, the holds as they
    /// stand, and how long the next name's failure holds the pairs.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn the_engines_question_while_names_are_out_changes_nothing_by_its_silence() {
        for how in ["silent", "refused", "reset", "an error"] {
            let mut seen = Vec::new();
            for asks in [false, true] {
                let (shared, fake) = out("only-odoh 1\npairs ra>ta").await;
                // The hold is over: another failure now would make the next twice as long.
                tokio::time::sleep(Duration::from_secs(10)).await;
                if how != "refused" {
                    lock(&fake.refused).clear();
                }
                match how {
                    "silent" => *lock(&fake.dropped) = RELAYS.to_vec(),
                    "reset" => fake.does(Carry::Odoh, Does::Fail(Failure::Tampered)),
                    "an error" => fake.own_silent.store(true, Ordering::Relaxed),
                    _ => {}
                }
                if asks {
                    ask_while_out(&shared);
                    assert_eq!(asked_itself(&shared), 1, "{how}");
                }
                tokio::time::sleep(Duration::from_secs(4)).await;
                let said = lock(&shared.resolver.ladder).now();
                let told = fake.changed.load(Ordering::Relaxed);
                let after = holds(&shared);
                fake.does(Carry::Odoh, Does::Fail(Failure::Refused));
                assert!(!found(&shared, "next.example.com").await);
                let since = matches!(said, Now::Failing(at) if at < shared.resolver.now());
                seen.push((since, told, after, holds(&shared)));
            }
            assert_eq!(seen[0], seen[1], "{how}");
            assert_eq!(seen[1].2, "odoh ra ta failed 0 of 5;", "{how}");
            assert_eq!(seen[1].3, "odoh ra ta failed 10 of 10;", "{how}");
        }
    }

    /// A name that is asked by the same pair while the question is under way, and has no answer to its end, holds the pair as it
    /// would without the question, at the same moment and for as long.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_name_beside_the_engines_question_holds_the_pair_as_without_it() {
        let mut seen = Vec::new();
        for asks in [false, true] {
            let (shared, fake) = out("only-odoh 1\npairs ra>ta").await;
            lock(&fake.refused).clear();
            *lock(&fake.dropped) = RELAYS.to_vec();
            tokio::time::sleep(Duration::from_secs(10)).await;
            if asks {
                ask_while_out(&shared);
            }
            tokio::time::sleep(Duration::from_millis(500)).await;
            let _page = page(&shared, "name", &[0]);
            let mut held = Vec::new();
            for _ in 0..8 {
                tokio::time::sleep(Duration::from_millis(501)).await;
                held.push(holds(&shared));
            }
            assert_eq!(asked_itself(&shared), usize::from(asks));
            seen.push(held);
        }
        assert_eq!(seen[0], seen[1]);
        assert_eq!(seen[1][7], "odoh ra ta failed 9 of 10;");
    }

    /// What ends the state while a question is under way ends what it says: another network, on which names came to be out
    /// meanwhile, or the switch turned off. The user's pause goes on: a target may answer this question and no name.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn the_engines_question_says_nothing_past_the_state_that_it_was_asked_in() {
        for what in ["another network", "the switch turned off", "paused"] {
            let (shared, fake) = out(ONLY).await;
            lock(&fake.refused).clear();
            *lock(&fake.direct_late) = Some(1_000);
            ask_while_out(&shared);
            assert_eq!(asked_itself(&shared), 1);
            tokio::time::sleep(Duration::from_millis(200)).await;
            match what {
                "another network" => {
                    shared.resolver.network_moved();
                    *lock(&fake.refused) = RELAYS.to_vec();
                    assert!(!found(&shared, "second.example.com").await);
                }
                "the switch turned off" => sets(&shared, "strict 1"),
                _ => assert!(shared.pause_only_odoh(true)),
            }
            tokio::time::sleep(Duration::from_secs(2)).await;
            let out = what == "another network";
            assert_eq!(way(&shared).starts_with("failing"), out, "{what}");
            let held = holds(&shared).contains("odoh ra ta");
            assert_eq!(held, what != "paused", "{what}: the pair is freed");
            let paused = switch(&shared).starts_with("paused");
            assert_eq!(paused, what == "paused", "{what}");
        }
    }

    /// Targets that answer the question and no name. Said to give names no answer after names of three domains, they are asked
    /// nothing, since a way is left that answers it. Once the relays are blocked as well there is none, and the question's
    /// answer then has names asked anew.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn targets_that_answer_no_name_are_not_asked_until_none_answers() {
        let (shared, fake) = resolving(ONLY);
        for name in ["dead.one.example", "dead.two.example", "dead.three.example"] {
            assert!(!found(&shared, name).await);
        }
        assert!(way(&shared).starts_with("failing"));
        asks_itself(&shared).await;
        assert_eq!(asked_itself(&shared), 0, "a way is left");
        assert!(way(&shared).starts_with("failing"));
        *lock(&fake.refused) = RELAYS.to_vec();
        assert!(!found(&shared, "dead.one.example").await);
        lock(&fake.refused).clear();
        asks_itself(&shared).await;
        assert_eq!(asked_itself(&shared), 1);
        assert_eq!(way(&shared), "none");
    }

    /// A relay that answers the question and no name: Android, told once, asks for its provider's name again and again and has
    /// none. That names have a way again is told once for all of it, not at each question or at each name.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_relay_that_answers_no_name_has_android_told_once() {
        let (shared, fake) = out(ONLY).await;
        lock(&fake.refused).clear();
        let told = fake.changed.load(Ordering::Relaxed);
        for _ in 0..10 {
            asks_itself(&shared).await;
            for _ in 0..6 {
                assert!(!found(&shared, "dead.provider.example").await);
                tokio::time::sleep(Duration::from_secs(6)).await;
            }
        }
        assert_eq!(asked_itself(&shared), 1);
        assert_eq!(fake.changed.load(Ordering::Relaxed), told + 1);
    }

    /// Without its target's key a pair cannot be asked: the key is fetched for the question as for a name, once its time has come.
    /// Until then the other pair has the turn, and where neither may be asked none is.
    #[tokio::test(flavor = "current_thread", start_paused = true)]
    async fn a_question_while_names_are_out_fetches_the_key_that_it_needs() {
        let (shared, fake) = starting(ONLY);
        fake.does(Carry::Fetch, Does::Fail(Failure::Refused));
        assert!(!found(&shared, "first.example.com").await);
        assert!(way(&shared).starts_with("failing"));
        fake.does(Carry::Fetch, Does::Answer);
        let before = fake.fetches().len();
        asks_itself(&shared).await;
        assert_eq!((asked_itself(&shared), fake.fetches().len()), (0, before));
        tokio::time::sleep(Duration::from_secs(20)).await;
        asks_itself(&shared).await;
        assert_eq!(asked_itself(&shared), 1);
        assert_eq!(
            fake.fetches()[before..],
            fetched(&[("target-a.test", false)])
        );
        assert_eq!(own_asked(&fake), fetched(&[("relay-a.test", false)]));
        assert_eq!(way(&shared), "none");
        // The second pair's key is here, and the first's not to be fetched yet.
        let (shared, fake) = out(ONLY).await;
        let now = shared.resolver.now();
        let key = lock(&shared.resolver.keys).held().swap_remove(0).1;
        lock(&shared.resolver.keys).refused(0, &key, true, Duration::from_secs(300), now);
        asks_itself(&shared).await;
        assert_eq!(own_asked(&fake), fetched(&[("relay-b.test", false)]));
        assert_eq!(fake.fetches(), []);
    }

    /// The running engine asks on its own thread, at a word from another ([`super::super::Engine::ask_relay`]).
    #[test]
    fn a_running_engine_asks_at_the_network_parts_word() -> std::io::Result<()> {
        let fake = Fake::new(&[("target-a.test", [1; 32]), ("target-b.test", [2; 32])]);
        let (end, _app) = std::os::unix::net::UnixDatagram::pair()?;
        end.set_nonblocking(true)?;
        let config = super::super::Config {
            mtu: 1_500,
            keep_flows: 0,
            addresses: super::super::Addresses::COMMON,
            limits: super::super::Limits::default(),
        };
        let platform = Arc::clone(&fake) as Arc<dyn super::super::Platform>;
        let mut engine =
            super::super::Engine::start(std::os::fd::OwnedFd::from(end), config, platform, None)?;
        let _ = fake.exchanges.set(engine.exchanges());
        engine.dns(Some(lab_config(ONLY)));
        hold_the_tables_keys(&engine.shared);
        let now = engine.shared.resolver.now();
        lock(&engine.shared.resolver.ladder).failed(Step::Pair(0), Failure::Refused, now);
        lock(&engine.shared.resolver.ladder).failed(Step::Pair(1), Failure::Refused, now);
        lock(&engine.shared.resolver.ladder).failing(now);
        assert_eq!(way(&engine.shared), "failing");
        engine.ask_relay();
        let began = Instant::now();
        while way(&engine.shared) != "none" && began.elapsed() < Duration::from_secs(10) {
            std::thread::sleep(Duration::from_millis(5));
        }
        assert_eq!(way(&engine.shared), "none");
        assert_eq!(own_asked(&fake), fetched(&[("relay-a.test", false)]));
        engine.stop();
        Ok(())
    }
}
