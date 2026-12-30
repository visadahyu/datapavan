//! Option B of ADR 0058's point 9, a prototype for the lab alone (the strategy repository's
//! `research/2026-11-w9/b-prototype-plan-2026-12-10.md`): stand-in addresses for the lookups Android names no app for,
//! and each connection to one dialled by name on its own app's way, so that routing, blocking and naming are exact per
//! app on Android 10. Every line of it is under the `standins-b` feature, which only the lab's debug build turns on
//! (-Pdatapavan.standInsB=true); a release build refuses the feature, and the engine built without it is main's.
//!
//! B is off by default there too: the debug dump's `standins-b` commands set its mode ([`Engine::standins_b`]), and the
//! handover carries the setting to the next engine.
//!
//! **The gate is per lookup** (BH8's unit 1, 2026-12-22): in `auto`, B answers each lookup Android names no app for
//! while an app is routed, whoever else asks beside it; a lookup an app makes under its own UID, as Chrome's own DNS
//! client does on Android 10 too, keeps option A's way, by that app's route, and turns nothing off. Until then `auto`
//! went by the last minute's askers ([`Shared::only_resolver_asks`]) and was off for a minute at each such lookup, so
//! whenever a browser was used (experiment 5 of 2026-12-11: no lookup answered by B in either case with the image's
//! apps), and `forced` was today's `auto`.
//!
//! **The lookups** ([`answer`]): in `auto`, an A question gets a stand-in, given only once option A's own way gave a
//! real answer with addresses (the fetch, the design), so that B sends no name anywhere A would not; an
//! answer with none passes as A gives it, and so does every answer for a name of [`Shared::always_real`]'s. AAAA gets
//! no data where the name's A question gets a stand-in, so that the app connects over IPv4 to it (ADR 0038), and its real
//! answer else. A stand-in's reverse lookup gets "no such name", since Android does not say who asks. Every other question
//! goes A's way, HTTPS and SVCB without their address hints.
//!
//! **`forced-all`** (step 8), for experiment 5 on a phone of Android 11 or later, where lookups carry their app's UID:
//! direct apps' own lookups to the network part's DNS address get stand-ins too, by the same rules, fetched on the way
//! option A answers them, the network part's encrypted resolver for the app ([`answer_own`]); in every other mode they
//! are A's, untouched. Each stand-in records which lookups were given it (`crate::standins::Given`), and a direct app's
//! connection resolves its name on the way of one of them ([`AWay`]), so that a name only apps' own lookups asked for
//! never goes to the tool's path or a default tunnel, where A sends a lookup Android names no app for.
//!
//! **The connections** to a stand-in the map holds with B's mark go by the connecting app's route, whatever the mode is
//! now: a direct app's TCP is dialled by name ([`dial_direct`]); a tunnelled app's TCP and UDP go into its tunnel to
//! the name's IPv4 address, resolved in that tunnel ([`tunnel_to`]), the tunnel's swap writing the address in the
//! stand-in's place both ways, with a source port of the engine's choosing where two stand-ins of one address would
//! share the way back (`tunnels::Tunnels::admit_b`); a direct app's UDP, and a tunnelled app's whose answer "local
//! network directly" sends past its tunnel, leave from the app socket's mapping for the name's IPv4 address, whose
//! answers and errors reach the app from the stand-in ([`udp_way`]); a chained app's go to the tool by name, as before.
//! No local address is dialled for a name ([`skipped_as_local`]); where one address of a name is silent or refuses, TCP
//! goes on to the next ([`dial_in_turn`], `tunnels::Next`), the app's route read again before each ([`still_goes`]).
//!
//! **An app that tries the range** for the names other apps looked up, by connecting to one address after another, is
//! refused every stand-in for a while ([`Shared::stand_in_refused`]); what is left of that is ADR 0065's to say.
//!
//! **Android's Private DNS in strict mode** (BH8's unit 1): the provider's own name is looked up at the network part's DNS
//! address like any other, so Android 10's resolver holds a stand-in for its provider, and its DNS over TLS flows go to
//! one: those are dialled by name, directly, as decision 1 (b) sends them to the provider's address under A
//! ([`Shared::encrypted_dns_to_b`]), and the map keeps that one stand-in through its clears and its cap
//! (`crate::standins::StandIns::pin`), since Android asks the provider's name once and holds the address for as long as
//! the network lasts.
//!
//! **The tool's names:** the chained tool's own direct TCP and UDP to a B stand-in teach its name to option A's plain
//! rung (ADR 0058, decision 4) where B dials it, once A's way gave the name addresses, as its flow to those addresses
//! would under A: for a stand-in given to the tool's own lookup, or to one Android names no app for while the phone's
//! resolver names none, as A teaches from those lookups' answers alone; any other app's flow to one names its name,
//! never the tool's then (`Shared::tool_dialled_b`, `Shared::b_flow_named`).

use super::beneath::{self, Tried};
use super::blocks::Path;
use super::chain::Route;
use super::resolver;
use super::tcp::{Blocked, FlowNumber};
use super::unnamed::{AID_DNS, DOH, DOT, LookupRoute, ROOT};
use super::upstream::{connect_tcp, local_refused};
use super::{Counters, Engine, Shared, lock};
use crate::answers::{self, A, AAAA, TYPE_PTR};
use crate::packet::{TCP, UDP};
use crate::standins::{CAPACITY, CAPACITY_B, FLOOR, Given, is_stand_in};
use std::collections::{HashMap, VecDeque};
use std::fmt::Write as _;
use std::io;
use std::net::{IpAddr, SocketAddr};
use std::sync::Arc;
use std::sync::Mutex;
use std::sync::atomic::{AtomicBool, AtomicU8, AtomicU64, Ordering};
use std::task::Poll;
use std::time::Duration;
use tokio::net::TcpStream;

/// The internet's class.
const CLASS_IN: u16 = 1;

/// HTTPS's and SVCB's types (RFC 9460), whose address hints B removes, as ADR 0038 does for chained apps, so that every
/// connection of the name goes to its stand-in.
const TYPE_SVCB: u16 = 64;
const TYPE_HTTPS: u16 = 65;

/// How many UIDs of apps that made lookups of their own are kept, the latest last (the plan's audit, M4).
const ASKERS: usize = 8;

/// The most names the lab adds to [`Shared::always_real`]'s.
const REAL_NAMES: usize = 256;

/// The zones whose names always get option A's real answer, seeded from mihomo's default `fake-ip-filter`: time
/// servers, apps' and systems' connectivity checks, and the consoles' and calls' relays, which apps reach by address
/// or check against their own lookups. A name is listed when it is one of these or under one.
const ALWAYS_REAL: &[&str] = &[
    "pool.ntp.org",
    "time.android.com",
    "msftconnecttest.com",
    "msftncsi.com",
    "connectivitycheck.gstatic.com",
    "connectivitycheck.android.com",
    "captive.apple.com",
    "detectportal.firefox.com",
    "nmcheck.gnome.org",
    "network-test.debian.org",
    "srv.nintendo.net",
    "stun.playstation.net",
    "xboxlive.com",
    "stun.twilio.com",
    "turn.twilio.com",
];

/// When the engine answers lookups with stand-ins. The mode decides lookups only: a connection to a stand-in the map
/// holds with B's mark is dialled whatever the mode is now (the plan's audit, M4).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(super) enum Mode {
    /// Never: every lookup is answered as option A answers it. The default.
    Off,
    /// For each lookup Android names no app for while an app is routed: read from the UID of that lookup alone, never
    /// from the API level nor from who else asked.
    Auto,
    /// As `Auto`, and for direct apps' own lookups too, which the network part's encrypted resolver answers, and
    /// Android's resolver's while nothing is routed ([`answer_own`]): experiments 5, 7 and 11 on a phone of Android 11
    /// or later only, with that resolver on.
    ForcedAll,
}

impl Mode {
    const ALL: [Self; 3] = [Self::Off, Self::Auto, Self::ForcedAll];

    /// The mode's word in the dump's commands and status.
    fn word(self) -> &'static str {
        match self {
            Self::Off => "off",
            Self::Auto => "auto",
            Self::ForcedAll => "forced-all",
        }
    }

    fn of(word: &str) -> Option<Self> {
        Self::ALL.into_iter().find(|mode| mode.word() == word)
    }

    fn of_byte(byte: u8) -> Self {
        Self::ALL
            .into_iter()
            .find(|mode| *mode as u8 == byte)
            .unwrap_or(Self::Off)
    }
}

/// B's switch as it is set, handed over to the next engine with the rest of the engine's state.
#[derive(Clone, Debug)]
pub(super) struct Setting {
    mode: Mode,
    /// Whether a lookup's real answer is fetched, on option A's own way, before its stand-in is given: the design.
    /// Off is a measurement of experiment 4 alone, under which the stand-in is given at once.
    fetch: bool,
    /// The names the lab added to those that always get real answers.
    real: Vec<String>,
}

impl Default for Setting {
    fn default() -> Self {
        Self {
            mode: Mode::Off,
            fetch: true,
            real: Vec::new(),
        }
    }
}

/// What B counts, for the dump's status line: counts only, never a name.
#[derive(Debug, Default)]
struct Counts {
    /// B's lookups the map took no name for, its room or the name's zone's share of it being full of names used within the
    /// floor (`crate::standins::FLOOR`).
    full: AtomicU64,
    /// Lookups that reached B with its mode off, and on.
    off: AtomicU64,
    asked: AtomicU64,
    /// Of those, the A questions given a stand-in, and the A and AAAA questions answered with A's real answer.
    given: AtomicU64,
    real: AtomicU64,
    /// Reverse lookups of a stand-in, answered from the map.
    ptr: AtomicU64,
    /// Flows of lookups to the network part's DNS address under an app's own UID, which keep option A's way: what the
    /// lookups of [`Counts::asked`] are read beside.
    named: AtomicU64,
    /// Direct apps' connections to B's stand-ins: dialled by name, failed (no address answered, or none was given),
    /// and addresses skipped as local ([`skipped_as_local`], and Android 17's local-network rule) or by tracker blocking's
    /// address ties.
    dialled: AtomicU64,
    failed: AtomicU64,
    /// Any app's connections and UDP flows to a stand-in the map does not hold, refused; of the rest, those refused to an
    /// app that had met too many the map never gave ([`Strangers`]).
    unknown: AtomicU64,
    refused_stranger: AtomicU64,
    refused_local: AtomicU64,
    refused_tie: AtomicU64,
    /// Tunnelled apps' connections to B's stand-ins: sent into their tunnel to the name's address, refused for a name
    /// with IPv6 addresses alone (the tunnel's swap keeps a packet's IP version, and so does a mapping's socket on the
    /// direct path), and refused for want of a source port the way back holds no other flow by (the plan's audit, M2).
    tunnelled: AtomicU64,
    v6only: AtomicU64,
    collision: AtomicU64,
    /// UDP flows to B's stand-ins that leave directly from their app socket's mapping for the name's address, and those
    /// refused there because another peer of the same mapping has that address and port already, whose answers the
    /// mapping could not tell from theirs (the plan's audit, M1).
    udp_direct: AtomicU64,
    udp_collision: AtomicU64,
    /// Of the lookups that reached B with its mode on, those `forced-all` adds ([`answer_own`]): apps' own, and
    /// Android's resolver's while nothing is routed.
    own: AtomicU64,
}

/// B's state in the running engine.
#[derive(Debug)]
pub(super) struct StandInsB {
    mode: AtomicU8,
    fetch: AtomicBool,
    counts: Counts,
    /// The last UIDs whose own lookups came to the network part's DNS address, the latest last: UIDs only.
    askers: Mutex<VecDeque<u32>>,
    /// The names the lab added to those that always get real answers.
    real: Mutex<Vec<String>>,
    /// The apps that met stand-ins the map never gave, by UID, for [`STRANGERS_FOR`].
    strangers: Mutex<HashMap<u32, Strangers>>,
    /// The tests' servers listen on this computer's loopback, which no build dials for a name ([`skipped_as_local`]): set
    /// by the tests that reach one, and there alone.
    #[cfg(test)]
    pub(super) loopback: AtomicBool,
}

impl Default for StandInsB {
    fn default() -> Self {
        Self::new(Setting::default())
    }
}

impl StandInsB {
    pub(super) fn new(setting: Setting) -> Self {
        Self {
            mode: AtomicU8::new(setting.mode as u8),
            fetch: AtomicBool::new(setting.fetch),
            counts: Counts::default(),
            askers: Mutex::default(),
            real: Mutex::new(setting.real),
            strangers: Mutex::new(crate::map()),
            #[cfg(test)]
            loopback: AtomicBool::new(false),
        }
    }

    /// The setting now, for the handover.
    pub(super) fn setting(&self) -> Setting {
        Setting {
            mode: self.mode(),
            fetch: self.fetch(),
            real: lock(&self.real).clone(),
        }
    }

    pub(super) fn mode(&self) -> Mode {
        Mode::of_byte(self.mode.load(Ordering::Relaxed))
    }

    pub(super) fn fetch(&self) -> bool {
        self.fetch.load(Ordering::Relaxed)
    }

    fn set_mode(&self, mode: Mode) {
        self.mode.store(mode as u8, Ordering::Relaxed);
    }

    fn set_fetch(&self, fetch: bool) {
        self.fetch.store(fetch, Ordering::Relaxed);
    }

    /// The map took no name, being full of names used within the floor.
    pub(super) fn count_full(&self) {
        count(&self.counts.full);
    }

    /// A tunnelled flow found no source port the way back holds no other flow by (`tunnels::Tunnels::admit_b`).
    pub(super) fn count_collision(&self) {
        count(&self.counts.collision);
    }

    /// A UDP flow to a B stand-in became a peer of its app socket's mapping, its datagrams leaving for its name's
    /// address.
    pub(super) fn count_udp_direct(&self) {
        count(&self.counts.udp_direct);
    }

    /// A UDP flow to a B stand-in was refused there: another peer of the mapping has its name's address and port
    /// (`udp::Mapping::b_collides`).
    pub(super) fn count_udp_collision(&self) {
        count(&self.counts.udp_collision);
    }

    /// A flow of lookups of the app `uid`'s own reached the network part's DNS address, which stays A's: counted, and its
    /// UID kept, for the measurement of `auto` (the plan's audit, M4).
    pub(super) fn note_asker(&self, uid: u32) {
        count(&self.counts.named);
        let mut askers = lock(&self.askers);
        askers.retain(|&kept| kept != uid);
        if askers.len() == ASKERS {
            askers.pop_front();
        }
        askers.push_back(uid);
    }
}

fn count(counter: &AtomicU64) {
    counter.fetch_add(1, Ordering::Relaxed);
}

/// Whether `name` is `zone` or under it.
fn under(name: &str, zone: &str) -> bool {
    name.strip_suffix(zone)
        .is_some_and(|rest| rest.is_empty() || rest.ends_with('.'))
}

/// Whether a label names a STUN or TURN server, as mihomo's filter reads them (`stun`, `turn`, `stuns`, `stun2` ...), or
/// is a first label that names a time server (`time`, `ntp`, `time1` ...).
fn relay_or_time(name: &str) -> bool {
    let numbered = |label: &str, stems: &[&str]| {
        stems.iter().any(|stem| {
            label
                .strip_prefix(stem)
                .is_some_and(|rest| rest.bytes().all(|b| b.is_ascii_digit()))
        })
    };
    name.split('.')
        .any(|label| numbered(label, &["stun", "stuns", "turn", "turns"]))
        || name
            .split('.')
            .next()
            .is_some_and(|first| numbered(first, &["time", "ntp"]))
}

/// The names `fill` puts in the map for experiment 11: under `.invalid` (RFC 6761), which no resolver answers, each of
/// 25 characters, about the length of a site's name, a hundred in a zone, under a zone's share
/// (`crate::standins::SHARE`).
fn filled(i: usize) -> String {
    format!("b{i:06}.fill-z{:03}.invalid", i / 100)
}

/// How many stand-ins the map never gave an app may meet within [`STRANGERS_FOR`] before every stand-in is refused to it
/// for as long: "a few", since an app may hold an address from before the network part's process began, and one that
/// tries the range in turn meets one of a phone's names in thousands of tries ([`Strangers`]).
const STRANGERS: usize = 8;
/// The same within `crate::standins::FLOOR` of the map's beginning, when what an app met before it is still in the caches
/// above Android's resolver, as a browser's minute of names is.
const STRANGERS_AT_FIRST: usize = 32;
/// See [`STRANGERS`].
const STRANGERS_FOR: Duration = Duration::from_mins(10);

/// The stand-ins never given that an app met (BH8's review, C1): the map keeps no asker, so any app may connect to any
/// stand-in and is dialled to its name, whose server's certificate then says it. Addresses are at random over the
/// range, so an app that looks for them meets many no name ever had.
#[derive(Debug, Default)]
struct Strangers {
    /// Those met since `since`, each once.
    met: Vec<IpAddr>,
    /// When the first of them was met, or when the app met one too many: on the boot clock.
    since: Duration,
    refused: bool,
}

impl Shared {
    /// Whether a TCP flow of `uid` to `destination` is Android's encrypted DNS to its provider by a stand-in the map
    /// holds with B's mark: DNS over TLS of Android's resolver's UID or root's, or DNS over HTTPS of the resolver's, as
    /// decision 1 (b) names them by their shape ([`Shared::is_unnamed`], which leaves every stand-in out). Android looked
    /// the provider's name up at the network part's DNS address, where B answered it. Its DNS over QUIC to a stand-in
    /// (Android 13 and later, UDP) stays refused, and Android falls back to TCP: there the provider's name is looked up
    /// under the network stack's own UID, whose lookups stay A's.
    pub(super) fn encrypted_dns_to_b(&self, uid: Option<u32>, destination: SocketAddr) -> bool {
        let shape = match uid {
            Some(AID_DNS) => matches!(destination.port(), DOT | DOH),
            Some(ROOT) => destination.port() == DOT,
            _ => false,
        };
        shape && is_stand_in(destination.ip()) && lock(&self.stand_ins).is_b(destination.ip())
    }

    /// Whether `name` gets option A's real answer whatever the mode: a local name or one under the network's search
    /// domains, a name the tool's own flows connected to (ADR 0058, decision 4), a STUN, TURN or time server's, one of
    /// [`ALWAYS_REAL`]'s zones, or one the lab added.
    pub(super) fn always_real(&self, name: &str) -> bool {
        resolver::is_local(name)
            || self.resolver.searched(name)
            || self.tool_connected_to(name)
            || relay_or_time(name)
            || ALWAYS_REAL.iter().any(|zone| under(name, zone))
            || lock(&self.standins_b.real)
                .iter()
                .any(|zone| under(name, zone))
    }

    /// Whether the app `uid`'s new flow to `destination` is refused before its route is asked, as `tcp::upstream` and
    /// `udp::open_mapped` ask of every flow once Android named its app: one to a stand-in, held or not, of an app that met
    /// too many the map never gave ([`Strangers`]). One the map does not hold is counted here, where every route refuses
    /// it (`Shared::route`, `Shared::tool_target`), so that a stand-in the map lost shows in the status whichever app's
    /// flow met it (BH8's review, M3). A flow of no named app is no app's to hold it against: once the network part asks
    /// Android no more whose flows are (ADR 0066), one app that tries the range would else take every other's stand-ins.
    pub(super) fn stand_in_refused(&self, uid: Option<u32>, destination: SocketAddr) -> bool {
        let ip = destination.ip().to_canonical();
        if !is_stand_in(ip) {
            return false;
        }
        let b = &self.standins_b;
        let (held, once, began) = {
            let map = lock(&self.stand_ins);
            (map.holds(ip), map.once_given(ip), map.began())
        };
        if !held {
            count(&b.counts.unknown);
        }
        let Some(uid) = uid else {
            return false;
        };
        let now = self.clock.since_boot();
        let mut strangers = lock(&b.strangers);
        strangers.retain(|_, app| now.saturating_sub(app.since) < STRANGERS_FOR);
        if !held && !once {
            let app = strangers.entry(uid).or_insert_with(|| Strangers {
                since: now,
                ..Strangers::default()
            });
            if !app.refused && !app.met.contains(&ip) {
                app.met.push(ip);
                let most = if now.saturating_sub(began) < FLOOR {
                    STRANGERS_AT_FIRST
                } else {
                    STRANGERS
                };
                if app.met.len() > most {
                    *app = Strangers {
                        met: Vec::new(),
                        since: now,
                        refused: true,
                    };
                }
            }
        }
        let refused = strangers.get(&uid).is_some_and(|app| app.refused);
        if refused && held {
            count(&b.counts.refused_stranger);
        }
        refused
    }

    /// B's status for the dump: one line, counts only, never a name. `held` is every name the map holds, `b` those
    /// with B's mark.
    pub(super) fn standins_b_status(&self) -> String {
        let b = &self.standins_b;
        let (held, marked) = {
            let map = lock(&self.stand_ins);
            (map.len(), map.b_len())
        };
        let n = |counter: &AtomicU64| counter.load(Ordering::Relaxed);
        let askers: Vec<String> = lock(&b.askers).iter().map(u32::to_string).collect();
        let c = &b.counts;
        let mut out = String::new();
        let _ = writeln!(
            out,
            "standins-b mode {} fetch {} held {held} b {marked} full {} off {} asked {} given {} real {} ptr {} named {} \
             asked-by {} dialled {} failed {} unknown {} refused-local {} refused-tie {} tunnelled {} v6only {} \
             collision {} udp-direct {} udp-collision {} own {} refused-stranger {}",
            b.mode().word(),
            if b.fetch() { "on" } else { "off" },
            n(&c.full),
            n(&c.off),
            n(&c.asked),
            n(&c.given),
            n(&c.real),
            n(&c.ptr),
            n(&c.named),
            if askers.is_empty() {
                "-".to_owned()
            } else {
                askers.join(",")
            },
            n(&c.dialled),
            n(&c.failed),
            n(&c.unknown),
            n(&c.refused_local),
            n(&c.refused_tie),
            n(&c.tunnelled),
            n(&c.v6only),
            n(&c.collision),
            n(&c.udp_direct),
            n(&c.udp_collision),
            n(&c.own),
            n(&c.refused_stranger),
        );
        out
    }
}

impl Shared {
    /// The lab's `standins-b` command `command`, as the debug dump gives it after its word, and the status after it:
    /// `mode off|auto|forced-all`, `fetch on|off`, `fill N` (N names of experiment 11 put in the map: B's room with its
    /// mark first, until the floor stops it, then the chain's, 1 to both rooms' sizes together), `clear` (every name let
    /// go), or `status` (or nothing). Any other command is answered `standins-b unknown`, and changes nothing.
    pub(super) fn standins_b_command(&self, command: &str) -> String {
        let words: Vec<&str> = command.split_whitespace().collect();
        match words.as_slice() {
            [] | ["status"] => {}
            ["mode", word] => match Mode::of(word) {
                Some(mode) => self.standins_b.set_mode(mode),
                None => return "standins-b unknown\n".to_owned(),
            },
            ["fetch", "on"] => self.standins_b.set_fetch(true),
            ["fetch", "off"] => self.standins_b.set_fetch(false),
            ["fill", n] => match n.parse::<usize>() {
                Ok(n) if (1..=CAPACITY_B + CAPACITY).contains(&n) => {
                    let mut map = lock(&self.stand_ins);
                    for i in 0..n {
                        if i >= CAPACITY_B {
                            let _ = map.address(&filled(i));
                        } else if map.address_b(&filled(i)).is_none() {
                            self.standins_b.count_full();
                            break;
                        }
                    }
                }
                _ => return "standins-b unknown\n".to_owned(),
            },
            ["clear"] => lock(&self.stand_ins).forget_all_but(|_| false),
            ["real", name] if crate::hygiene::query_for(name, A).is_some() => {
                let mut real = lock(&self.standins_b.real);
                let name = name.to_ascii_lowercase();
                if !real.contains(&name) {
                    if real.len() == REAL_NAMES {
                        real.remove(0);
                    }
                    real.push(name);
                }
            }
            _ => return "standins-b unknown\n".to_owned(),
        }
        self.standins_b_status()
    }
}

/// The answer to `query`, a lookup Android names no app for, sent over UDP or `tcp` to the network part's DNS address by
/// `uid`, Android's resolver or no owner at all, whose way is option A's `way` (a tunnel's or the encrypted one): B's,
/// unless its mode is off, else A's (`resolver::answer_of_no_app`) as it is. That it reached here is the gate, which only a
/// lookup Android names no app for does, while an app is routed (`Shared::lookup_route`), and that it is Android's
/// resolver's: one of no owner at all, as each is once Android is asked no more whose flows are (ADR 0066) and "Only
/// Oblivious `DoH`" sends them here, stays A's, since the connections after it have no owner either, and go by no app's
/// way. See the module's comment.
pub(super) async fn answer(
    shared: &Arc<Shared>,
    query: &[u8],
    tcp: bool,
    (uid, way): (Option<u32>, &LookupRoute),
) -> Option<Vec<u8>> {
    let a = |query: Vec<u8>| async move {
        resolver::answer_of_no_app(shared, &query, tcp, (uid, way)).await
    };
    if uid != Some(AID_DNS) {
        return a(query.to_vec()).await;
    }
    if shared.standins_b.mode() == Mode::Off {
        count(&shared.standins_b.counts.off);
        return a(query.to_vec()).await;
    }
    given(shared, query, Asker::Unnamed, a).await
}

/// The answer to `query`, a lookup of the app `uid` sent over UDP or `tcp` to the network part's DNS address that
/// option A answers by the network part's encrypted resolver (`resolver::answer`): a direct app's own, or Android's
/// resolver's while nothing is routed (`udp::answer_resolved`, `resolver::TcpLookups`). B's under `forced-all` alone
/// (step 8), by [`answer`]'s rules, its fetch asking exactly that resolver for the app; in every other mode A's, and
/// nothing counted. Each stand-in it gives is marked as given to an app's own lookup, the tool's with its UID, or to
/// Android's resolver's.
pub(super) async fn answer_own(
    shared: &Arc<Shared>,
    query: &[u8],
    tcp: bool,
    uid: Option<u32>,
) -> Option<Vec<u8>> {
    let a = |query: Vec<u8>| async move { resolver::answer(shared, &query, tcp, uid).await };
    if shared.standins_b.mode() != Mode::ForcedAll {
        return a(query.to_vec()).await;
    }
    count(&shared.standins_b.counts.own);
    // The tool's own lookups are noted as A notes them for its names (`Shared::notes_asker`): the chained tool's, or a
    // tool handed to the network part.
    let asker = match uid {
        Some(AID_DNS) => Asker::Unnamed,
        uid => Asker::Own(uid.filter(|_| shared.is_tool(uid))),
    };
    given(shared, query, asker, a).await
}

/// Whose lookup B answers ([`given`]), for the map's marks (`crate::standins::Given`).
#[derive(Clone, Copy)]
enum Asker {
    /// Android's resolver's, which names no app.
    Unnamed,
    /// An app's own, with the UID of the circumvention tool whose it is, if it is one's.
    Own(Option<u32>),
}

/// B's answer to `query` of `asker`'s, its mode on, A's own answer asked of `a` (the way option A answers it).
async fn given<F, T>(shared: &Arc<Shared>, query: &[u8], asker: Asker, a: F) -> Option<Vec<u8>>
where
    F: Fn(Vec<u8>) -> T + Copy,
    T: Future<Output = Option<Vec<u8>>>,
{
    let Some(question) = answers::question(query).filter(|q| q.class == CLASS_IN) else {
        return a(query.to_vec()).await;
    };
    let b = &shared.standins_b;
    count(&b.counts.asked);
    match question.kind {
        TYPE_PTR => {
            if !answers::reverse_v4(&question.name).is_some_and(|v4| is_stand_in(IpAddr::V4(v4))) {
                return a(query.to_vec()).await;
            }
            // Never the name, held or not (BH8's review, C1): Android does not say who asks, and an app that asked for
            // one address after another would read the names every app looked up.
            count(&b.counts.ptr);
            answers::no_such_name(query, &question)
        }
        A | AAAA if shared.always_real(&question.name) => {
            count(&b.counts.real);
            a(query.to_vec()).await
        }
        AAAA if !b.fetch() => answers::no_data(query, &question),
        AAAA => {
            let real = a(query.to_vec()).await?;
            // Only where the A question gets a stand-in: one whose A answer passes as it is, a home server's local address,
            // keeps its public IPv6 address too, by which it is reached from outside (BH8's review, m1).
            if answers::wants_stand_in(&real) && four_stands_in(query, a).await {
                answers::no_data(query, &question)
            } else {
                count(&b.counts.real);
                Some(real)
            }
        }
        A => {
            let real = if b.fetch() {
                let real = a(query.to_vec()).await?;
                if !answers::wants_stand_in(&real) && !six_only(&real, query, a).await {
                    count(&b.counts.real);
                    return Some(real);
                }
                Some(real)
            } else {
                None
            };
            let address = {
                let mut map = lock(&shared.stand_ins);
                match asker {
                    Asker::Unnamed => map.address_b(&question.name),
                    Asker::Own(tool) => map.address_own(&question.name, tool),
                }
            };
            if let Some(address) = address {
                count(&b.counts.given);
                return answers::address(query, &question, address);
            }
            // The map is full of names used within the floor: A's own answer.
            b.count_full();
            if real.is_some() {
                real
            } else {
                a(query.to_vec()).await
            }
        }
        TYPE_HTTPS | TYPE_SVCB => {
            let answer = a(query.to_vec()).await?;
            answers::rebuilt(&answer).or(Some(answer))
        }
        _ => a(query.to_vec()).await,
    }
}

/// Whether `real`, A's answer to the A question `query`, is "no data" for a name that has IPv6 addresses only: asked
/// once more as AAAA on A's own way (`ask`), so that such a name gets its IPv4 stand-in too.
async fn six_only<F, T>(real: &[u8], query: &[u8], ask: F) -> bool
where
    F: FnOnce(Vec<u8>) -> T,
    T: Future<Output = Option<Vec<u8>>>,
{
    if !no_data(real) {
        return false;
    }
    let Some(aaaa) = asking(query, AAAA) else {
        return false;
    };
    ask(aaaa)
        .await
        .is_some_and(|answer| answers::wants_stand_in(&answer))
}

/// Whether the A question beside the AAAA question `query`, whose name has a public IPv6 address, gets a stand-in, by its
/// answer on A's own way (`ask`): one with a public address, or "no data" ([`six_only`]).
async fn four_stands_in<F, T>(query: &[u8], ask: F) -> bool
where
    F: FnOnce(Vec<u8>) -> T,
    T: Future<Output = Option<Vec<u8>>>,
{
    let Some(four) = asking(query, A) else {
        return false;
    };
    ask(four)
        .await
        .is_some_and(|answer| answers::wants_stand_in(&answer) || no_data(&answer))
}

/// Whether `answer` has no error and no address.
fn no_data(answer: &[u8]) -> bool {
    answer.get(3).map(|flags| flags & 0x0f) == Some(0)
        && crate::dns::response(answer).is_none_or(|read| read.addresses.is_empty())
}

/// `query`, a query of one question, asking for `kind` in place of its own type.
fn asking(query: &[u8], kind: u16) -> Option<Vec<u8>> {
    let question = answers::question(query)?;
    let mut asked = query.to_vec();
    asked
        .get_mut(question.end - 4..question.end - 2)?
        .copy_from_slice(&kind.to_be_bytes());
    Some(asked)
}

/// Whether `answer`, B's answer to a lookup, gives a stand-in: such an answer is not one Android's resolver passed on
/// with real addresses, so the engine notes nothing of it for its names (`Shared::passed`).
pub(super) fn gave_stand_in(answer: &[u8]) -> bool {
    crate::dns::response(answer).is_some_and(|read| {
        read.addresses
            .first()
            .is_some_and(|&(ip, _)| is_stand_in(ip))
    })
}

/// A direct app's TCP connection to a stand-in the map holds with B's mark, dialled by its name (the plan's point 5),
/// as `tcp::upstream` asks for the flow `flow` once Android named its app `uid`: whatever B's mode is now (the plan's audit, M4),
/// for an app whose route is direct, the chained tool's own included, and for Android's encrypted DNS to its provider,
/// which goes directly whatever is routed (ADR 0058, decision 2; [`Shared::encrypted_dns_to_b`]) and whose stand-in the
/// map then keeps. `None` for any other connection: a chained app's goes to the tool by name, a tunnelled app's into its
/// tunnel ([`tunnel_of`], [`through_tunnel`]), and a stand-in the map does not hold, or holds for the chain alone, is
/// refused (`Shared::route`).
///
/// The name is resolved as option A would resolve it now ([`resolve_direct`], the plan's audit, C1), and each address,
/// IPv4 first, is checked again before anything leaves for it (M3): that it is no local address, Android 17's
/// local-network rule for the app's own grant, tracker blocking's address ties, and the network's own proxy, which takes
/// the dialled address. An address a
/// check refuses is skipped; the first that answers is the connection, each beginning a quarter of a second after the
/// last ([`dial_in_turn`]), all within the time one address of a direct connection has. With none, the app gets the first
/// refusal (a reset, or tracker blocking's) or the last failure. The second value says whether it went through the network's
/// proxy. Once A's way gave the name addresses, the chained tool's own connection teaches it to decision 4's third rung,
/// as its connection to those addresses would under A (`Shared::tool_dialled_b`, step 7).
pub(super) async fn dial_direct(
    shared: &Arc<Shared>,
    uid: Option<u32>,
    (flow, destination): (&FlowNumber, SocketAddr),
) -> Option<(io::Result<TcpStream>, bool)> {
    if !is_stand_in(destination.ip()) || !lock(&shared.stand_ins).is_b(destination.ip()) {
        return None;
    }
    let provider = shared.encrypted_dns_to_b(uid, destination);
    if !provider && !matches!(shared.app_route(uid), Route::Direct) {
        return None;
    }
    let b = &shared.standins_b;
    let refused = || io::Error::from(io::ErrorKind::ConnectionRefused);
    if shared.tunnels.holds_every_app() {
        return Some((Err(refused()), false));
    }
    if provider {
        lock(&shared.stand_ins).pin(destination.ip());
    }
    let (Some(name), way) = held(shared, destination) else {
        count(&b.counts.unknown);
        return Some((Err(refused()), false));
    };
    let addresses = resolve_direct(shared, uid, &name, way).await;
    if !addresses.is_empty() {
        shared.tool_dialled_b(uid, destination, &name);
    }
    let by = if provider { By::Android } else { By::App };
    let bound = shared.limits.connect_timeout;
    let dialled = dial_in_turn(shared, uid, (flow, destination.port()), addresses, by);
    let dialled = match tokio::time::timeout(bound, dialled).await {
        Ok(dialled) => dialled,
        Err(_) => Err(io::ErrorKind::TimedOut.into()),
    };
    match dialled {
        Ok((stream, proxied)) => {
            count(&b.counts.dialled);
            Some((Ok(stream), proxied))
        }
        Err(error) => {
            count(&b.counts.failed);
            Some((Err(error), false))
        }
    }
}

/// Whether the app `uid` still goes where its flow to a stand-in was to go before the name was asked for, which may take
/// seconds (BH8's review, m3): into the tunnel `tunnel`, or directly where there is none, and no hold on every app since.
fn still_goes(shared: &Shared, uid: Option<u32>, tunnel: Option<u32>) -> bool {
    let same = match shared.app_route(uid) {
        Route::Tunnel(now) => tunnel == Some(now),
        Route::Direct => tunnel.is_none(),
        Route::Tool(_) | Route::Refused | Route::Cut => false,
    };
    same && !shared.tunnels.holds_every_app()
}

/// How long the addresses of a stand-in's name wait for one another: the next is dialled this long after the last, the
/// ones before it going on, or at once when one fails (RFC 8305, section 5: the connection attempt delay).
const NEXT_ADDRESS: Duration = Duration::from_millis(250);
/// The most addresses of a name dialled for one connection.
const ADDRESSES: usize = 8;

/// The connection of the app `uid`'s flow `flow` to the first of `addresses` that answers at `port` ([`dial_address`]):
/// under option A the app holds them all and tries the next where one is silent, as an address that is blocked is; under
/// B it holds one stand-in, so the engine does (BH8's review, M6). The caller bounds the whole. The app's route and the
/// hold on every app are read again before each dial, since the name may have been asked for seconds (its m3): an app
/// routed otherwise since is refused, and what was begun is let go. With none, the last failure, else the first refusal.
async fn dial_in_turn(
    shared: &Arc<Shared>,
    uid: Option<u32>,
    (flow, port): (&FlowNumber, u16),
    addresses: Vec<IpAddr>,
    by: By,
) -> io::Result<(TcpStream, bool)> {
    let refused = || io::Error::from(io::ErrorKind::ConnectionRefused);
    let mut waiting = addresses.into_iter().take(ADDRESSES);
    let mut dials = Vec::new();
    let mut refusal: Option<io::Error> = None;
    let mut failure: Option<io::Error> = None;
    loop {
        if let Some(ip) = waiting.next() {
            let goes = if by == By::Android {
                !shared.tunnels.holds_every_app()
            } else {
                still_goes(shared, uid, None)
            };
            if !goes {
                return Err(refused());
            }
            let to = (flow, SocketAddr::new(ip, port));
            dials.push(Box::pin(dial_address(shared, uid, to, by)));
        } else if dials.is_empty() {
            return Err(failure.or(refusal).unwrap_or_else(refused));
        }
        // The first of them to end.
        let ended = std::future::poll_fn(|context| {
            for at in 0..dials.len() {
                if let Poll::Ready(ended) = dials[at].as_mut().poll(context) {
                    drop(dials.remove(at));
                    return Poll::Ready(ended);
                }
            }
            Poll::Pending
        });
        let ended = tokio::select! {
            biased;
            ended = ended => ended,
            () = tokio::time::sleep(NEXT_ADDRESS), if waiting.len() > 0 => continue,
        };
        match ended {
            Ok(dialled) => return Ok(dialled),
            Err(Missed::Refused(error)) => {
                refusal.get_or_insert(error);
            }
            Err(Missed::Failed(error)) => failure = Some(error),
        }
    }
}

/// Whose connection is dialled to an address of a stand-in's name, for the checks that read the address.
#[derive(Clone, Copy, PartialEq, Eq)]
enum By {
    /// A direct app's.
    App,
    /// Android's own encrypted DNS ([`Shared::encrypted_dns_to_b`]), whose owner can hold no grant of the local network's
    /// (ADR 0058, decision 1).
    Android,
    /// A tunnelled app's, whose tunnel's "local network directly" chose the address.
    LocalNetwork,
}

/// Whether `ip`, an address of a stand-in's name, is skipped for being local (`answers::local`; BH8's review, M1): the
/// phone's own loopback, its network, or no address of the internet's. A stand-in is only given to a name with an address
/// that is none of these ([`given`]), so such an address came since, or beside it: a site that points its name at the
/// phone or at the router behind it, for a browser that believes it is still at the site. A name of local addresses alone
/// is never dialled: the app looks it up again and gets them as they are. Only "local network directly" chooses one.
fn skipped_as_local(shared: &Shared, ip: IpAddr, by: By) -> bool {
    #[cfg(test)]
    if shared.standins_b.loopback.load(Ordering::Relaxed) && ip.is_loopback() {
        return false;
    }
    let skipped = by != By::LocalNetwork && answers::local(ip);
    if skipped {
        count(&shared.standins_b.counts.refused_local);
    }
    skipped
}

/// Why an address of a stand-in's name was not dialled ([`dial_address`]).
enum Missed {
    /// A check refused it before anything left: as local ([`skipped_as_local`], or Android 17's local-network rule: a
    /// refusal) or by tracker blocking's address ties (its row's).
    Refused(io::Error),
    /// It was dialled, and did not answer.
    Failed(io::Error),
}

/// A connection of the app `uid`'s flow `flow` to `target`, an address of a stand-in's name, from the engine's own socket,
/// each check that reads a destination address run on `target` before anything leaves for it (the plan's audit, M3): the
/// local addresses' ([`skipped_as_local`]), Android 17's local-network rule for the app's own grant but for Android's own
/// ([`By::Android`]), tracker blocking's address ties, and the network's own proxy, which takes `target`. The stream, and
/// whether it went through that proxy.
async fn dial_address(
    shared: &Arc<Shared>,
    uid: Option<u32>,
    (flow, target): (&FlowNumber, SocketAddr),
    by: By,
) -> Result<(TcpStream, bool), Missed> {
    let b = &shared.standins_b;
    if skipped_as_local(shared, target.ip(), by) {
        return Err(Missed::Refused(io::ErrorKind::ConnectionRefused.into()));
    }
    if by != By::Android
        && shared.to_local_network(target)
        && local_refused(shared, uid, target).await
    {
        count(&b.counts.refused_local);
        return Err(Missed::Refused(io::ErrorKind::ConnectionRefused.into()));
    }
    if let Some(entry) = shared.address_verdict(uid, target.ip()) {
        Counters::add(&shared.counters.blocked_addresses, 1);
        count(&b.counts.refused_tie);
        return Err(Missed::Refused(Blocked::error(entry)));
    }
    let tried = match shared.beneath_for(target) {
        None => Tried::Done(connect_tcp(shared, uid, target).await),
        Some(held) => beneath::first(shared, uid, held, target).await,
    };
    match beneath::finish(shared, tried, uid, (flow, target)).await {
        (Ok(stream), proxied) => Ok((stream, proxied)),
        (Err(error), _) => Err(Missed::Failed(error)),
    }
}

/// The tunnel a connection of the app `uid` to `destination` goes into when `destination` is a stand-in the map holds
/// with B's mark and the app's route is a tunnel (the plan's point 5): whatever B's mode is now (the plan's
/// audit, M4). `None` for any other connection, which goes by `Shared::route` as before: a stand-in of the chain alone,
/// or one the map does not hold, is refused.
pub(super) fn tunnel_of(shared: &Shared, uid: Option<u32>, destination: SocketAddr) -> Option<u32> {
    if !is_stand_in(destination.ip()) || !lock(&shared.stand_ins).is_b(destination.ip()) {
        return None;
    }
    match shared.app_route(uid) {
        Route::Tunnel(t) => Some(t),
        Route::Direct | Route::Tool(_) | Route::Refused | Route::Cut => None,
    }
}

/// Where a tunnelled app's connection to a B stand-in goes once its name was resolved in its tunnel ([`tunnel_to`]).
#[derive(Debug)]
pub(super) enum Tunnelled {
    /// Into the tunnel, to the first of these IPv4 addresses, which the tunnel's swap writes in the stand-in's place, and
    /// for TCP to the next while a SYN gets no answer (`tunnels::Next`). At least one.
    Tunnel(Vec<IpAddr>),
    /// Past the tunnel, to this address on the local network, by the tunnel's "local network directly" (ADR 0035,
    /// question 8).
    Direct(IpAddr),
    /// Nowhere: the error the app's refusal is made from, tracker blocking's row in it where blocking refused it.
    Refused(io::Error),
}

/// Where the app `uid`'s connection over `protocol` to the B stand-in `destination` goes through its tunnel `t`, its
/// name resolved inside that tunnel as a tunnelled app's own lookup is on Android 11 (the plan's point 4): the tunnel's
/// kept answer, else asked through the tunnel of the engine itself, then the app's own blocking rows. UDP asks the
/// name's verdict first, as `tcp::upstream` asked TCP's (`blocked_before`; the plan's audit, m1).
///
/// Each IPv4 address is checked before anything leaves for it (M3): tracker blocking's address ties first; a local one
/// the tunnel's "local network directly" sends past the tunnel goes there where it is the first, and the dial checks it
/// again, but for a TCP connection Android names no app for, which keeps to the tunnel there too (`Shared::tcp_route`);
/// else those the tunnel's peer allows, else the first, which the tunnel refuses as it refuses any address outside
/// its `AllowedIPs`. IPv4 alone, for TCP and UDP alike: the stand-in is IPv4, and the tunnel's swap keeps a packet's IP
/// version (`packet::set_ends`), so a name with IPv6 addresses alone is refused, and counted (the plan's audit, m2, as
/// corrected at this step). Every app held, nothing is asked.
pub(super) async fn tunnel_to(
    shared: &Arc<Shared>,
    uid: Option<u32>,
    t: u32,
    destination: SocketAddr,
    protocol: u8,
) -> Tunnelled {
    let b = &shared.standins_b;
    let refused = || io::Error::from(io::ErrorKind::ConnectionRefused);
    if shared.tunnels.holds_every_app() {
        return Tunnelled::Refused(refused());
    }
    let Some(name) = lock(&shared.stand_ins).name(destination.ip()) else {
        count(&b.counts.unknown);
        return Tunnelled::Refused(refused());
    };
    if protocol == UDP
        && let Some(entry) = shared.verdict(uid, &name, Path::Connection)
    {
        return Tunnelled::Refused(Blocked::error(entry));
    }
    let (four, six) = resolve_in_tunnel(shared, uid, t, &name).await;
    if four.is_empty() {
        count(if six {
            &b.counts.v6only
        } else {
            &b.counts.failed
        });
        return Tunnelled::Refused(refused());
    }
    let mut refusal: Option<io::Error> = None;
    let mut outside: Option<IpAddr> = None;
    let mut inside = Vec::new();
    for ip in four {
        if let Some(entry) = shared.address_verdict(uid, ip) {
            Counters::add(&shared.counters.blocked_addresses, 1);
            count(&b.counts.refused_tie);
            refusal.get_or_insert_with(|| Blocked::error(entry));
            continue;
        }
        if (uid.is_some() || protocol == UDP) && shared.tunnels.local_directly(t, ip, shared) {
            if inside.is_empty() {
                return Tunnelled::Direct(ip);
            }
        } else if !shared.tunnels.allows(t, ip) {
            outside.get_or_insert(ip);
        } else if inside.len() < ADDRESSES {
            inside.push(ip);
        }
    }
    if !inside.is_empty() {
        count(&b.counts.tunnelled);
        return Tunnelled::Tunnel(inside);
    }
    match outside {
        Some(ip) => Tunnelled::Tunnel(vec![ip]),
        None => Tunnelled::Refused(refusal.unwrap_or_else(refused)),
    }
}

/// The IPv4 addresses of `name` in the tunnel `t` for the app `uid` ([`tunnel_to`]), and, where its A answer had none
/// and failed not, whether its AAAA answer has any: asked once, so that a name with IPv6 addresses alone is told from
/// one that failed. The connection of no owner with "Only Oblivious `DoH`" on has its name asked as a lookup of no owner is
/// then, by the pairs and never in the tunnel, whose provider would see a name that may be any app's (ADR 0058, decision 3
/// as amended on 2026-12-25; `Shared::lookup_route`).
async fn resolve_in_tunnel(
    shared: &Arc<Shared>,
    uid: Option<u32>,
    t: u32,
    name: &str,
) -> (Vec<IpAddr>, bool) {
    let dns = SocketAddr::new(IpAddr::V4(shared.addresses.dns4), 53);
    let ownerless = uid
        .is_none()
        .then(|| shared.lookup_route(None, UDP, dns))
        .flatten();
    let ownerless = ownerless.as_ref();
    let ask = |kind: u16| async move {
        let asked = crate::hygiene::query_for(name, kind)?;
        let query = asked.as_query();
        let mut answer = match ownerless {
            None => {
                let now = shared.clock.since_boot();
                match shared.tunnels.cached_answer(t, &query, now) {
                    Some(answer) => answer,
                    None => resolver::through_tunnel(shared, t, &asked).await?,
                }
            }
            Some(LookupRoute::Route(_)) => return None,
            Some(way) => resolver::answer_of_no_app(shared, &query, true, (None, way)).await?,
        };
        shared.answer_blocked(uid, &query, &mut answer);
        let rcode = answer.get(3).map_or(255, |flags| flags & 0x0f);
        let addresses: Vec<IpAddr> = crate::dns::response(&answer)
            .map(|read| read.addresses.into_iter().map(|(ip, _)| ip).collect())
            .unwrap_or_default();
        Some((addresses, rcode))
    };
    match ask(A).await {
        Some((addresses, rcode)) => {
            let four: Vec<IpAddr> = addresses.into_iter().filter(IpAddr::is_ipv4).collect();
            if !four.is_empty() || rcode != 0 {
                return (four, false);
            }
        }
        None => return (Vec::new(), false),
    }
    let six = ask(AAAA)
        .await
        .is_some_and(|(addresses, _)| addresses.iter().any(IpAddr::is_ipv6));
    (Vec::new(), six)
}

/// A held SYN's way as `tcp::open` has it from `tcp::upstream`, for a tunnelled app's connection to a B stand-in
/// ([`tunnel_of`]) settled here, before the SYN's port in the engine's table is let go, so that the app's repeated SYN
/// is absorbed meanwhile (the plan's audit, m3); the wait, at most the tunnel's lookup deadline, also holds the app's
/// place in its share. Into the tunnel, with the name's addresses for `tunnels::open_tcp` to swap in; past the tunnel to
/// the local network, dialled here as a direct app's address is, every check run on it; or refused, the tunnel let go,
/// for `tcp::open` to record and answer with a reset, never dialled another way. Refused so too where the app's route is
/// another by the time the name was resolved, or every app is held (BH8's review, m3). Any other way passes as it is,
/// with no address.
pub(super) async fn through_tunnel(
    shared: &Arc<Shared>,
    uid: Option<u32>,
    (flow, destination): (&FlowNumber, SocketAddr),
    (upstream, tunnel, proxied): (io::Result<TcpStream>, Option<u32>, bool),
) -> (io::Result<TcpStream>, Option<u32>, bool, Vec<IpAddr>) {
    let Some(t) = tunnel.filter(|_| is_stand_in(destination.ip())) else {
        return (upstream, tunnel, proxied, Vec::new());
    };
    let b = &shared.standins_b;
    let settled = tunnel_to(shared, uid, t, destination, TCP).await;
    if !still_goes(shared, uid, Some(t)) {
        let refused = io::ErrorKind::ConnectionRefused.into();
        return (Err(refused), None, false, Vec::new());
    }
    match settled {
        Tunnelled::Tunnel(to) => (upstream, Some(t), proxied, to),
        Tunnelled::Direct(ip) => {
            let target = SocketAddr::new(ip, destination.port());
            match dial_address(shared, uid, (flow, target), By::LocalNetwork).await {
                Ok((stream, proxied)) => {
                    count(&b.counts.dialled);
                    (Ok(stream), None, proxied, Vec::new())
                }
                Err(Missed::Refused(error) | Missed::Failed(error)) => {
                    count(&b.counts.failed);
                    (Err(error), None, false, Vec::new())
                }
            }
        }
        Tunnelled::Refused(error) => (Err(error), None, false, Vec::new()),
    }
}

/// Where an app's UDP flow to a B stand-in goes ([`udp_way`]).
#[derive(Debug)]
pub(super) enum UdpB {
    /// Into the app's tunnel, by its number, to this IPv4 address, which the tunnel's swap writes in the stand-in's
    /// place both ways.
    Tunnel(u32, IpAddr),
    /// Directly, from the app socket's mapping, to this address at the stand-in's port, the peer's answers and errors
    /// reaching the app from the stand-in; with the stand-in's name for a new peer, none for a live peer's, which keeps
    /// its own way.
    Direct(SocketAddr, Option<String>),
    /// Nowhere: the error the app's refusal is made from, tracker blocking's row in it where blocking refused it.
    Refused(io::Error),
}

/// Where the app `uid`'s UDP flow to `destination` goes when that is a stand-in the map holds with B's mark, as
/// `udp::open_mapped` asks before what waits is sorted, whatever B's mode is now (the plan's point 5, its
/// audit's M1, M3 and M4): `None` for any other destination, and for a chained app's, which goes to the tool by name
/// as before (`Shared::route`).
///
/// - A tunnelled app's goes into its tunnel ([`tunnel_to`]); one whose name's address the tunnel's "local network
///   directly" sends past it goes directly, under the checks below (step 5 refused it until direct UDP was built).
/// - A direct app's leaves from its app socket's mapping for the name's address, resolved as option A would resolve it
///   now ([`resolve_direct`], the plan's audit, C1). IPv4 alone: the stand-in is IPv4, so the app socket's mapping is,
///   and its socket keeps its IP version, so a name with IPv6 addresses alone is refused and counted.
/// - `kept`, the address a live peer of the app socket's mapping already has for the stand-in, stays its address, so
///   that a flow Android is asked about again after a pause is not resolved anew; only the checks run again, as a
///   direct destination meets Android 17's rule at each new flow.
///
/// Each address meets the checks that read a destination address before anything leaves for it ([`sendable`]): the
/// first that passes is the flow's; with none, the app gets the first refusal. Every app held, nothing leaves. Once A's
/// way gave a direct app's name addresses, the chained tool's own flow teaches it, as [`dial_direct`] does.
pub(super) async fn udp_way(
    shared: &Arc<Shared>,
    uid: Option<u32>,
    destination: SocketAddr,
    kept: Option<SocketAddr>,
) -> Option<UdpB> {
    if !is_stand_in(destination.ip()) || !lock(&shared.stand_ins).is_b(destination.ip()) {
        return None;
    }
    let tunnel = match shared.app_route(uid) {
        Route::Tunnel(t) => Some(t),
        Route::Direct => None,
        Route::Tool(_) | Route::Refused | Route::Cut => return None,
    };
    let b = &shared.standins_b;
    let refused = || io::Error::from(io::ErrorKind::ConnectionRefused);
    if shared.tunnels.holds_every_app() {
        return Some(UdpB::Refused(refused()));
    }
    let by = if tunnel.is_some() {
        By::LocalNetwork
    } else {
        By::App
    };
    if let Some(real) = kept {
        return Some(match sendable(shared, uid, real, by).await {
            Ok(()) => UdpB::Direct(real, None),
            Err(error) => UdpB::Refused(error),
        });
    }
    let (addresses, name) = if let Some(t) = tunnel {
        let settled = tunnel_to(shared, uid, t, destination, UDP).await;
        if !still_goes(shared, uid, tunnel) {
            return Some(UdpB::Refused(refused()));
        }
        match settled {
            // A datagram says nothing of an address that is silent: the first alone.
            Tunnelled::Tunnel(to) => {
                let to = to.first().copied();
                return Some(to.map_or_else(|| UdpB::Refused(refused()), |ip| UdpB::Tunnel(t, ip)));
            }
            Tunnelled::Direct(ip) => (vec![ip], lock(&shared.stand_ins).name(destination.ip())),
            Tunnelled::Refused(error) => return Some(UdpB::Refused(error)),
        }
    } else {
        let (Some(name), way) = held(shared, destination) else {
            count(&b.counts.unknown);
            return Some(UdpB::Refused(refused()));
        };
        // Tracker blocking by the name first, as `tcp::upstream` meets TCP's and `tunnel_to` a tunnelled app's UDP (the
        // plan's audit, m1): its row's refusal, not a failed lookup of a name it blocks.
        if let Some(entry) = shared.verdict(uid, &name, Path::Connection) {
            return Some(UdpB::Refused(Blocked::error(entry)));
        }
        let addresses = resolve_direct(shared, uid, &name, way).await;
        if !still_goes(shared, uid, None) {
            return Some(UdpB::Refused(refused()));
        }
        if !addresses.is_empty() {
            shared.tool_dialled_b(uid, destination, &name);
        }
        let four: Vec<IpAddr> = addresses.iter().copied().filter(IpAddr::is_ipv4).collect();
        if four.is_empty() {
            count(if addresses.is_empty() {
                &b.counts.failed
            } else {
                &b.counts.v6only
            });
            return Some(UdpB::Refused(refused()));
        }
        (four, Some(name))
    };
    let mut refusal: Option<io::Error> = None;
    for ip in addresses {
        let target = SocketAddr::new(ip, destination.port());
        match sendable(shared, uid, target, by).await {
            Ok(()) => return Some(UdpB::Direct(target, name)),
            Err(error) => {
                refusal.get_or_insert(error);
            }
        }
    }
    Some(UdpB::Refused(refusal.unwrap_or_else(refused)))
}

/// Whether the app `uid`'s datagrams may leave from the engine's own socket for `target`, an address of a B stand-in's
/// name (the plan's audit, M3): the local addresses' check, Android 17's local-network rule for the app's own grant, and
/// tracker blocking's address ties, each refusal counted, as [`dial_address`] checks a TCP connection's. The network's own
/// proxy carries no UDP: main's direct datagrams leave from the engine's socket whatever it is, and B's do the same.
async fn sendable(
    shared: &Arc<Shared>,
    uid: Option<u32>,
    target: SocketAddr,
    by: By,
) -> io::Result<()> {
    let b = &shared.standins_b;
    if skipped_as_local(shared, target.ip(), by) {
        return Err(io::ErrorKind::ConnectionRefused.into());
    }
    if local_refused(shared, uid, target).await {
        count(&b.counts.refused_local);
        return Err(io::ErrorKind::ConnectionRefused.into());
    }
    if let Some(entry) = shared.address_verdict(uid, target.ip()) {
        Counters::add(&shared.counters.blocked_addresses, 1);
        count(&b.counts.refused_tie);
        return Err(Blocked::error(entry));
    }
    Ok(())
}

/// Which of option A's ways a direct app's connection to a B stand-in resolves its name on ([`resolve_direct`]): that
/// of a lookup the stand-in was given to, read from the map's marks, so that the name goes nowhere A would not have
/// sent it (the plan's audit, C1).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(super) enum AWay {
    /// A lookup Android names no app for was given it: decision 1's way for one now.
    Unnamed,
    /// Only apps' own lookups were (`forced-all`): an app's own lookup's way, the network part's encrypted resolver for
    /// the connecting app, never the tool's path or a default tunnel, which carry a lookup Android names no app for.
    Own,
}

impl AWay {
    fn of(given: Given) -> Self {
        if given.own && !given.unnamed {
            Self::Own
        } else {
            Self::Unnamed
        }
    }
}

/// The name the stand-in `destination` stands for, if the map holds it, and the way it is resolved on.
fn held(shared: &Shared, destination: SocketAddr) -> (Option<String>, AWay) {
    let mut map = lock(&shared.stand_ins);
    let way = AWay::of(map.given(destination.ip()));
    (map.name(destination.ip()), way)
}

/// The addresses of `name` for a direct app `uid`'s connection, IPv4 first, as option A resolves the lookups its
/// stand-in was given to now ([`AWay`]; the plan's audit, C1).
/// - A lookup Android names no app for: from the answer A's own way gave and keeps, the default tunnel's, the encrypted
///   ways' or the tool's, and once that ran out, from that way again by exactly A's rungs and A's plain rule (plain only
///   for local names and the tool's learned names, outside strict); with nothing routed any more, by the way A sends
///   such a lookup then.
/// - Apps' own lookups alone (`forced-all`): as A answers the app's own lookup, by the network part's encrypted resolver
///   for it (its cache, its ladder, and outside strict the network's resolver once that fails, as for any of its
///   lookups), or the network's resolver while that resolver is off.
///
/// Never a new path to the network's resolver. AAAA is asked only for a name with no IPv4 address. The app's own
/// blocking rows then apply to the answer, its CNAME chain included.
pub(super) async fn resolve_direct(
    shared: &Arc<Shared>,
    uid: Option<u32>,
    name: &str,
    by: AWay,
) -> Vec<IpAddr> {
    let (way, of) = match by {
        AWay::Unnamed => {
            let dns = SocketAddr::new(IpAddr::V4(shared.addresses.dns4), 53);
            let Some(way) = shared.lookup_route(Some(AID_DNS), UDP, dns) else {
                return Vec::new();
            };
            (way, Some(AID_DNS))
        }
        // A direct app's own lookup goes by its route, direct (`udp::way_for`).
        AWay::Own => (LookupRoute::Route(Route::Direct), uid),
    };
    for kind in [A, AAAA] {
        let Some(asked) = crate::hygiene::query_for(name, kind) else {
            return Vec::new();
        };
        let query = asked.as_query();
        let answer = match &way {
            LookupRoute::Tunnel(_) | LookupRoute::Encrypted(_) => {
                resolver::answer_of_no_app(shared, &query, true, (of, &way)).await
            }
            LookupRoute::Route(Route::Direct) if shared.resolver.on() => {
                resolver::answer(shared, &query, true, of).await
            }
            LookupRoute::Route(Route::Direct) => resolver::network(shared, &asked)
                .await
                .and_then(|upstream| asked.answer(&upstream, None)),
            LookupRoute::Route(_) => return Vec::new(),
        };
        let Some(mut answer) = answer else {
            continue;
        };
        shared.answer_blocked(uid, &query, &mut answer);
        let addresses: Vec<IpAddr> = crate::dns::response(&answer)
            .map(|read| read.addresses.into_iter().map(|(ip, _)| ip).collect())
            .unwrap_or_default();
        if !addresses.is_empty() {
            return addresses;
        }
    }
    Vec::new()
}

impl Engine {
    /// The lab's `standins-b` command `command`, and B's status after it ([`Shared::standins_b_command`]).
    #[must_use]
    pub fn standins_b(&self, command: &str) -> String {
        self.shared.standins_b_command(command)
    }
}

#[cfg(test)]
pub(super) mod tests {
    use super::super::tests::shared;
    use super::*;

    /// The status's leading fields: the mode, the fetch, and the map's counts.
    fn head(status: &str) -> String {
        status
            .split_whitespace()
            .take(11)
            .collect::<Vec<_>>()
            .join(" ")
    }

    #[test]
    fn the_modes_words_go_both_ways() {
        for mode in Mode::ALL {
            assert_eq!(Mode::of(mode.word()), Some(mode));
            assert_eq!(Mode::of_byte(mode as u8), mode);
        }
        assert_eq!(Mode::of("on"), None);
        assert_eq!(Mode::of_byte(200), Mode::Off, "an unknown byte is off");
    }

    /// B is off by default, its fetch on, and its status names no name.
    #[test]
    fn b_is_off_by_default() {
        let shared = shared();
        assert_eq!(shared.standins_b.mode(), Mode::Off);
        assert!(shared.standins_b.fetch());
        assert_eq!(
            head(&shared.standins_b_status()),
            "standins-b mode off fetch on held 0 b 0 full 0"
        );
    }

    /// The commands set the mode and the fetch, and answer with the status; any other changes nothing.
    #[test]
    fn the_commands_set_the_mode_and_the_fetch() {
        let shared = shared();
        assert_eq!(
            head(&shared.standins_b_command("mode auto")),
            "standins-b mode auto fetch on held 0 b 0 full 0"
        );
        assert_eq!(
            head(&shared.standins_b_command(" fetch  off ")),
            "standins-b mode auto fetch off held 0 b 0 full 0"
        );
        assert_eq!(
            head(&shared.standins_b_command("mode forced-all")),
            "standins-b mode forced-all fetch off held 0 b 0 full 0"
        );
        for unknown in [
            "mode on",
            "fetch",
            "fetch maybe",
            "mode",
            "clear everything",
        ] {
            assert_eq!(shared.standins_b_command(unknown), "standins-b unknown\n");
        }
        assert_eq!(shared.standins_b.mode(), Mode::ForcedAll);
        assert_eq!(
            head(&shared.standins_b_command("")),
            "standins-b mode forced-all fetch off held 0 b 0 full 0"
        );
    }

    /// The engine's command reaches its state, and a handover carries B's setting to the next engine.
    #[test]
    fn a_handover_carries_bs_setting() -> std::io::Result<()> {
        use super::super::tests::NoPlatform;
        use super::super::{Addresses, Config, Limits};
        use std::os::fd::OwnedFd;
        use std::sync::Arc;
        let config = || Config {
            limits: Limits::default(),
            mtu: 1500,
            keep_flows: 0,
            addresses: Addresses::COMMON,
        };
        let (end, _app) = std::os::unix::net::UnixDatagram::pair()?;
        end.set_nonblocking(true)?;
        let engine = Engine::start(OwnedFd::from(end), config(), Arc::new(NoPlatform), None)?;
        assert_eq!(
            head(&engine.standins_b("mode auto")),
            "standins-b mode auto fetch on held 0 b 0 full 0"
        );
        assert_eq!(
            head(&engine.standins_b("fetch off")),
            "standins-b mode auto fetch off held 0 b 0 full 0"
        );
        assert_eq!(
            head(&engine.standins_b("fill 3")),
            "standins-b mode auto fetch off held 3 b 3 full 0"
        );
        let handover = engine.hand_over();
        let (end, _next_app) = std::os::unix::net::UnixDatagram::pair()?;
        end.set_nonblocking(true)?;
        let mut next = Engine::start_with(
            OwnedFd::from(end),
            config(),
            Arc::new(NoPlatform),
            None,
            (Some(handover), None),
        )?;
        assert_eq!(
            head(&next.standins_b("")),
            "standins-b mode auto fetch off held 3 b 3 full 0",
            "the map, with its marks, crosses too"
        );
        next.stop();
        Ok(())
    }

    /// `fill` puts names of experiment 11 in the map with B's mark, and stops at the floor; `clear` lets every name go.
    #[test]
    fn fill_stops_at_the_floor_and_clear_empties_the_map() {
        use crate::standins::{BootClock, StandIns};
        let shared = shared();
        assert_eq!(
            head(&shared.standins_b_command("fill 5")),
            "standins-b mode off fetch on held 5 b 5 full 0"
        );
        assert_eq!(
            head(&shared.standins_b_command("clear")),
            "standins-b mode off fetch on held 0 b 0 full 0"
        );
        for refused in ["fill 0", "fill x", "fill -1", "clear now"] {
            assert_eq!(shared.standins_b_command(refused), "standins-b unknown\n");
        }
        // Both rooms are fill's most: one name more is refused, as many as they hold fill them.
        let all = CAPACITY_B + CAPACITY;
        let over = format!("fill {}", all + 1);
        assert_eq!(shared.standins_b_command(&over), "standins-b unknown\n");
        assert_eq!(
            head(&shared.standins_b_command(&format!("fill {all}"))),
            format!("standins-b mode off fetch on held {all} b {CAPACITY_B} full 0")
        );
        let _ = shared.standins_b_command("clear");
        // A map of three names on a clock that stands still: every name is younger than the floor.
        let mut map = StandIns::with_capacity(3);
        map.set_clock(BootClock::new(|| std::time::Duration::from_secs(5)));
        *lock(&shared.stand_ins) = map;
        assert_eq!(
            head(&shared.standins_b_command("fill 5")),
            "standins-b mode off fetch on held 3 b 3 full 1"
        );
    }

    /// BH8's review, M5: a flood of the lookups Android names no app for takes nothing from chained apps, whose own keep
    /// ADR 0038's rule: with both rooms full of young names, a chained app's new name gets its stand-in, the chain's
    /// oldest giving way, and a flooded zone's gets option A's own answer.
    #[tokio::test(flavor = "current_thread")]
    async fn a_flood_takes_no_chained_apps_name() {
        use super::super::Chain;
        use crate::standins::{BootClock, StandIns};
        let shared = Arc::new(shared());
        // Eight names to a room, and two of the chain's to an app.
        let mut map = StandIns::with_capacity(8);
        map.set_clock(BootClock::new(|| Duration::from_secs(5)));
        *lock(&shared.stand_ins) = map;
        shared.standins_b_command("mode auto");
        let chain = Arc::new(Chain {
            proxy: SocketAddr::from(([127, 0, 0, 1], 9)),
            credentials: None,
            tool: 10_200,
            apps: None,
            udp: true,
            log_destinations: false,
        });
        let ask = |name: &'static str| {
            let (shared, chain) = (Arc::clone(&shared), Arc::clone(&chain));
            async move {
                let query = app_query(name, A);
                super::super::lookups::answer(&shared, &chain, &query, Some(CHAINED)).await
            }
        };
        let way = LookupRoute::Encrypted(None);
        for (name, given) in (0..9).map(|i| (format!("n{i}.wild.example"), i < 8)) {
            let query = app_query(&name, A);
            keep(&shared, &upstream(&query, A, &SITE));
            let answer = answer(&shared, &query, false, (Some(AID_DNS), &way)).await;
            assert_eq!(stands_in(answer.as_ref()).is_some(), given, "{name}");
            if !given {
                assert_eq!(
                    read(answer.as_ref()).0,
                    [(IpAddr::from(SITE), 60)],
                    "A's answer"
                );
            }
        }
        let first = stands_in(ask("one.example").await.as_ref());
        assert!(first.is_some());
        for name in ["two.example", "three.example"] {
            assert!(stands_in(ask(name).await.as_ref()).is_some(), "{name}");
        }
        assert!(!lock(&shared.stand_ins).holds(first.unwrap_or(IpAddr::from(SITE))));
        assert!(head(&shared.standins_b_status()).ends_with("held 10 b 8 full 1"));
    }

    /// BH8's review, C1: an app that tries the range for the names other apps looked up is refused every stand-in after a
    /// few no name ever had, for a while, over TCP and UDP alike and by the tool's way too; another app is not, nor one
    /// that meets a stand-in let go since, which an app may still hold. A stand-in the map does not hold is counted
    /// wherever it is refused (M3).
    #[tokio::test(flavor = "current_thread")]
    async fn an_app_that_tries_the_range_is_refused_for_a_while() {
        use crate::standins::{BootClock, StandIns};
        let mut shared = shared();
        let clock = Arc::new(super::super::clock::ManualClock::at(1_000));
        shared.clock = Arc::<super::super::clock::ManualClock>::clone(&clock);
        let shared = Arc::new(shared);
        let boot = Arc::clone(&shared.clock);
        let mut map = StandIns::default();
        map.set_clock(BootClock::new(move || boot.since_boot()));
        *lock(&shared.stand_ins) = map;
        let at = |ip: IpAddr| SocketAddr::new(ip, 443);
        let held = named(&shared, "clinic.example", &SITE, 443);
        let gone: Vec<IpAddr> = (0..40)
            .map(|i| named(&shared, &format!("gone{i}.example"), &[], 443).ip())
            .collect();
        lock(&shared.stand_ins).forget_all_but(|address| IpAddr::V4(address) == held.ip());
        let never: Vec<IpAddr> = (1..=200u8)
            .map(|i| IpAddr::from([198, 19, 7, i]))
            .filter(|ip| !lock(&shared.stand_ins).once_given(*ip))
            .take(100)
            .collect();
        let probe = Some(DIRECT);
        // The first two minutes: more, for what an app holds from before.
        for ip in &never[..STRANGERS_AT_FIRST] {
            assert!(!shared.stand_in_refused(probe, at(*ip)), "{ip}");
            assert!(
                !shared.stand_in_refused(probe, at(*ip)),
                "{ip} again is one"
            );
        }
        assert!(!shared.stand_in_refused(probe, held));
        assert!(shared.stand_in_refused(probe, at(never[STRANGERS_AT_FIRST])));
        assert!(shared.stand_in_refused(probe, held), "one held as well");
        assert!(
            shared.standins_b_status().contains("unknown 65 "),
            "{}",
            shared.standins_b_status()
        );
        assert!(shared.standins_b_status().ends_with("refused-stranger 1\n"));
        assert!(!shared.stand_in_refused(Some(CHAINED), held), "another app");
        for ip in &never {
            assert!(!shared.stand_in_refused(None, at(*ip)), "no named app's");
        }
        assert!(!shared.stand_in_refused(None, held), "nor held against any");
        assert!(
            !shared.stand_in_refused(probe, at(IpAddr::from(SITE))),
            "no stand-in"
        );
        // Then for a while, and no longer.
        clock.pass(600_000);
        assert!(!shared.stand_in_refused(probe, held));
        for ip in &never[..STRANGERS] {
            assert!(!shared.stand_in_refused(probe, at(*ip)), "{ip}");
        }
        for ip in &gone {
            assert!(
                !shared.stand_in_refused(probe, at(*ip)),
                "{ip}, let go since"
            );
        }
        assert!(!shared.stand_in_refused(probe, held));
        assert!(shared.stand_in_refused(probe, at(never[STRANGERS])));
        assert!(shared.stand_in_refused(probe, held));
    }

    /// An app's query for `name` of type `kind`, through Android's resolver.
    fn app_query(name: &str, kind: u16) -> Vec<u8> {
        let mut query = vec![0x77, 0x01, 0x01, 0x00, 0, 1, 0, 0, 0, 0, 0, 0];
        for label in name.split('.') {
            query.push(u8::try_from(label.len()).unwrap_or(0));
            query.extend_from_slice(label.as_bytes());
        }
        query.push(0);
        query.extend_from_slice(&kind.to_be_bytes());
        query.extend_from_slice(&[0, 1]);
        query
    }

    /// A resolver's answer to `query`: one record of `kind` holding `data`, to live 60 s.
    fn upstream(query: &[u8], kind: u16, data: &[u8]) -> Vec<u8> {
        let mut out = query.to_vec();
        out[2] = 0x81;
        out[3] = 0x80;
        out[7] = 1;
        out.extend_from_slice(&[0xc0, 12]);
        out.extend_from_slice(&kind.to_be_bytes());
        out.extend_from_slice(&[0, 1, 0, 0, 0, 60]);
        out.extend_from_slice(&u16::try_from(data.len()).unwrap_or(0).to_be_bytes());
        out.extend_from_slice(data);
        out
    }

    /// "No data" for `query`, with an SOA that keeps it 60 s (RFC 2308).
    fn no_data_kept(query: &[u8]) -> Vec<u8> {
        let mut out = query.to_vec();
        out[2] = 0x81;
        out[3] = 0x80;
        out[9] = 1;
        out.extend_from_slice(&[0xc0, 12, 0, 6, 0, 1, 0, 0, 0, 60, 0, 22, 0, 0]);
        for field in [1u32, 60, 60, 60, 60] {
            out.extend_from_slice(&field.to_be_bytes());
        }
        out
    }

    /// Keeps `answer` as the encrypted ways' answer, which option A's own way then gives from its cache.
    fn keep(shared: &Shared, answer: &[u8]) {
        shared
            .resolver
            .keep_for_tests(answer, shared.clock.since_boot());
    }

    /// The addresses an answer gives, each with its time to live, and its response code.
    fn read(answer: Option<&Vec<u8>>) -> (Vec<(IpAddr, u32)>, u8) {
        let answer = answer.cloned().unwrap_or_default();
        let rcode = answer.get(3).map_or(255, |flags| flags & 0x0f);
        let addresses = crate::dns::response(&answer).map(|read| read.addresses);
        (addresses.unwrap_or_default(), rcode)
    }

    /// Whether `answer` gives one stand-in, to live 0 s.
    fn stands_in(answer: Option<&Vec<u8>>) -> Option<IpAddr> {
        let (addresses, rcode) = read(answer);
        match addresses[..] {
            [(ip, 0)] if rcode == 0 && is_stand_in(ip) => Some(ip),
            _ => None,
        }
    }

    /// The resolver's count of lookups Android names no app for that failed on option A's way.
    fn a_failed(shared: &Shared) -> String {
        let status = shared.resolver.status();
        let line = status
            .lines()
            .find(|line| line.starts_with("unnamed encrypted"))
            .unwrap_or_default()
            .to_owned();
        line.rsplit(' ').next().unwrap_or_default().to_owned()
    }

    const SITE: [u8; 4] = [93, 184, 216, 34];

    /// The gate per lookup (BH8's unit 1): off, a lookup Android names no app for gets A's answer; in `auto` it gets a
    /// stand-in whoever asked in the last minute, a browser's own lookups among them, which turned B off for that minute
    /// until then (the runs of 2026-12-11); but one of no owner at all keeps A's, uncounted. Apps' flows of lookups are
    /// counted, with their UIDs, never a name.
    #[tokio::test(flavor = "current_thread")]
    async fn auto_answers_each_unnamed_lookup_whoever_else_asks() {
        let shared = Arc::new(shared());
        let way = LookupRoute::Encrypted(None);
        let query = app_query("site.example", A);
        keep(&shared, &upstream(&query, A, &SITE));
        let off = answer(&shared, &query, false, (Some(AID_DNS), &way)).await;
        assert_eq!(
            read(off.as_ref()).0,
            [(IpAddr::from(SITE), 60)],
            "A's answer while off"
        );
        shared.standins_b_command("mode auto");
        shared.lookup_asked(Some(AID_DNS));
        let alone = answer(&shared, &query, false, (Some(AID_DNS), &way)).await;
        assert!(
            stands_in(alone.as_ref()).is_some(),
            "Android's resolver alone asking"
        );
        // Chrome's own DNS client, and the Google app's, as on the emulator of 2026-12-11.
        shared.lookup_asked(Some(10_134));
        shared.lookup_asked(Some(10_122));
        shared.lookup_asked(Some(10_134));
        assert!(
            !shared.only_resolver_asks(),
            "an app asked in the last minute"
        );
        // One of no owner at all is A's: the connections after it have none either.
        let nobodys = answer(&shared, &query, false, (None, &way)).await;
        assert_eq!(read(nobodys.as_ref()).0, [(IpAddr::from(SITE), 60)]);
        let beside = answer(&shared, &query, false, (Some(AID_DNS), &way)).await;
        assert_eq!(beside, alone, "the same stand-in, beside apps' own lookups");
        assert!(
            shared
                .standins_b_status()
                .contains("off 1 asked 2 given 2 real 0 ptr 0 named 3 asked-by 10122,10134 "),
            "{}",
            shared.standins_b_status()
        );
    }

    /// B's answers, its fetch on: a stand-in, to live 0 s and marked, only where A's own way gave addresses that are
    /// not all local, an IPv6-only name's included; AAAA gets no data where A gives addresses; A's failure, its local
    /// answer and every always-real name pass as A gives them; HTTPS loses its address hints and keeps the rest; a
    /// stand-in's reverse lookup gets its name.
    #[tokio::test(flavor = "current_thread")]
    async fn b_gives_a_stand_in_only_where_as_way_gave_addresses() {
        let shared = Arc::new(shared());
        shared.standins_b_command("mode auto");
        let way = LookupRoute::Encrypted(None);
        let ask = |query: Vec<u8>| {
            let (shared, way) = (Arc::clone(&shared), way.clone());
            async move { answer(&shared, &query, false, (Some(AID_DNS), &way)).await }
        };
        let site = app_query("site.example", A);
        keep(&shared, &upstream(&site, A, &SITE));
        let given = stands_in(ask(site.clone()).await.as_ref());
        assert!(given.is_some());
        assert!(lock(&shared.stand_ins).is_b(given.unwrap_or(IpAddr::from([0, 0, 0, 0]))));
        assert_eq!(
            stands_in(ask(site.clone()).await.as_ref()),
            given,
            "the same stand-in again"
        );
        let six = app_query("site.example", AAAA);
        keep(
            &shared,
            &upstream(
                &six,
                AAAA,
                &[
                    0x26, 0x06, 0x28, 0, 0x02, 0x20, 0, 1, 0, 0, 0, 0, 0, 0, 0, 1,
                ],
            ),
        );
        assert_eq!(read(ask(six).await.as_ref()), (vec![], 0), "AAAA: no data");
        // Nothing kept and no way set: A's own answer is a server failure, and B passes it, giving no stand-in.
        let failing = ask(app_query("nowhere.example", A)).await;
        assert_eq!(read(failing.as_ref()), (vec![], 2));
        let printer = app_query("printer.example", A);
        keep(&shared, &upstream(&printer, A, &[192, 168, 1, 10]));
        assert_eq!(
            read(ask(printer).await.as_ref()).0,
            [(IpAddr::from([192, 168, 1, 10]), 60)]
        );
        let only_six = app_query("six.example", A);
        keep(&shared, &no_data_kept(&only_six));
        let only_six_aaaa = app_query("six.example", AAAA);
        keep(
            &shared,
            &upstream(
                &only_six_aaaa,
                AAAA,
                &[
                    0x20, 1, 0x48, 0x60, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0x88, 0x88,
                ],
            ),
        );
        assert!(
            stands_in(ask(only_six).await.as_ref()).is_some(),
            "an IPv6-only name"
        );
        for name in ["stun.l.google.com", "vpn.tool.example", "lab.example"] {
            let query = app_query(name, A);
            keep(&shared, &upstream(&query, A, &SITE));
        }
        shared.tool_name_for_tests("vpn.tool.example");
        shared.standins_b_command("real lab.example");
        for name in ["stun.l.google.com", "vpn.tool.example", "lab.example"] {
            let real = ask(app_query(name, A)).await;
            assert_eq!(
                read(real.as_ref()).0,
                [(IpAddr::from(SITE), 60)],
                "{name} is always real"
            );
        }
        // HTTPS: priority 1, the root as target, `alpn` h2 and an IPv4 hint.
        let https = app_query("site.example", TYPE_HTTPS);
        let data = [
            0, 1, 0, 0, 1, 0, 3, 2, b'h', b'2', 0, 4, 0, 4, 93, 184, 216, 34,
        ];
        keep(&shared, &upstream(&https, TYPE_HTTPS, &data));
        let hinted = ask(https).await.unwrap_or_default();
        assert!(hinted.windows(3).any(|w| w == [2, b'h', b'2']), "alpn kept");
        assert!(!hinted.windows(4).any(|w| w == SITE), "the hint removed");
        // A reverse lookup gets "no such name" for a stand-in held and for one never given alike (BH8's review, C1).
        let IpAddr::V4(stand_in) = given.unwrap_or(IpAddr::from([0, 0, 0, 0])) else {
            unreachable!("an IPv4 stand-in")
        };
        let [a, b, c, d] = stand_in.octets();
        for reverse in [format!("{d}.{c}.{b}.{a}"), "0.0.18.198".to_owned()] {
            let query = app_query(&format!("{reverse}.in-addr.arpa"), TYPE_PTR);
            let said = ask(query.clone()).await.unwrap_or_default();
            assert_eq!(said.get(3).map(|f| f & 0x0f), Some(3), "{reverse}");
            assert_eq!(said.len(), query.len(), "the question alone: {reverse}");
        }
        assert!(
            shared.standins_b_status().contains("given 3 real 5 ptr 2"),
            "{}",
            shared.standins_b_status()
        );
    }

    /// The plan's audit, C1: B sends no name anywhere A would not. With its fetch on, a lookup asks exactly A's own way,
    /// whose failure it passes; with it off, the stand-in is given at once and nothing is asked.
    #[tokio::test(flavor = "current_thread")]
    async fn the_fetch_asks_as_way_alone_and_off_asks_nothing() {
        let shared = Arc::new(shared());
        shared.standins_b_command("mode auto");
        let way = LookupRoute::Encrypted(None);
        let query = app_query("nowhere.example", A);
        assert_eq!(a_failed(&shared), "0");
        let a = resolver::answer_of_no_app(&shared, &query, false, (Some(AID_DNS), &way)).await;
        assert_eq!(a_failed(&shared), "1");
        let b = answer(&shared, &query, false, (Some(AID_DNS), &way)).await;
        assert_eq!(b, a, "A's own answer, from A's own way");
        assert_eq!(a_failed(&shared), "2");
        shared.standins_b_command("fetch off");
        assert!(
            stands_in(
                answer(&shared, &query, false, (Some(AID_DNS), &way))
                    .await
                    .as_ref()
            )
            .is_some()
        );
        let six = answer(
            &shared,
            &app_query("nowhere.example", AAAA),
            false,
            (Some(AID_DNS), &way),
        )
        .await;
        assert_eq!(read(six.as_ref()), (vec![], 0));
        assert_eq!(a_failed(&shared), "2", "nothing asked");
    }

    /// The network part's encrypted resolver set, so that a direct app's own lookup is answered from its cache, where
    /// the tests keep their names' answers ([`keep`]); with no way to ask, anything else fails at once.
    pub(in crate::engine) fn resolving(shared: &Shared) {
        let config = resolver::DnsConfig::read(crate::catalogue::tests::shipped(), "");
        shared.resolver.set(Some(Arc::new(config)));
    }

    /// Step 8: `forced-all` alone answers direct apps' own lookups, and Android's resolver's while nothing is routed,
    /// by B's rules, each stand-in marked as given to whose lookup it was: an app's own, a circumvention tool's with its
    /// UID, Android's resolver's. In every other mode such a lookup gets A's own answer, and B counts nothing. With the
    /// fetch off, the stand-in is given at once and nothing is asked.
    #[tokio::test(flavor = "current_thread")]
    async fn forced_all_alone_gives_apps_own_lookups_stand_ins() {
        use super::super::Chain;
        use super::super::unnamed::AID_DNS;
        let shared = Arc::new(shared());
        resolving(&shared);
        *lock(&shared.chain) = Some(Arc::new(Chain {
            proxy: SocketAddr::from(([127, 0, 0, 1], 9)),
            credentials: None,
            tool: TOOL,
            apps: Some(std::iter::once(CHAINED).collect()),
            udp: true,
            log_destinations: false,
        }));
        let own = |query: Vec<u8>, uid: u32| {
            let shared = Arc::clone(&shared);
            async move { answer_own(&shared, &query, false, Some(uid)).await }
        };
        let site = app_query("site.example", A);
        keep(&shared, &upstream(&site, A, &SITE));
        let real = resolver::answer(&shared, &site, false, Some(DIRECT)).await;
        assert_eq!(read(real.as_ref()).0, [(IpAddr::from(SITE), 60)]);
        shared.lookup_asked(Some(AID_DNS));
        for mode in ["off", "auto"] {
            shared.standins_b_command(&format!("mode {mode}"));
            let before = shared.standins_b_status();
            assert_eq!(own(site.clone(), DIRECT).await, real, "{mode}: A's answer");
            assert_eq!(
                shared.standins_b_status(),
                before,
                "{mode}: nothing counted"
            );
        }
        assert_eq!(lock(&shared.stand_ins).len(), 0);
        shared.standins_b_command("mode forced-all");
        let given_to = |answer: Option<Vec<u8>>| {
            let at = stands_in(answer.as_ref());
            assert!(at.is_some(), "a stand-in");
            lock(&shared.stand_ins).given(at.unwrap_or(IpAddr::from([0, 0, 0, 0])))
        };
        let marks = |unnamed, own, tool| Given { unnamed, own, tool };
        let site_at = own(site.clone(), DIRECT).await;
        assert_eq!(given_to(site_at.clone()), marks(false, true, None));
        let site_at = stands_in(site_at.as_ref()).unwrap_or(IpAddr::from([0, 0, 0, 0]));
        let six = app_query("site.example", AAAA);
        keep(
            &shared,
            &upstream(
                &six,
                AAAA,
                &[0x26, 6, 0x28, 0, 2, 0x20, 0, 1, 0, 0, 0, 0, 0, 0, 0, 1],
            ),
        );
        assert_eq!(
            read(own(six, DIRECT).await.as_ref()),
            (vec![], 0),
            "AAAA: no data"
        );
        let tool = app_query("vpn.tool.example", A);
        keep(&shared, &upstream(&tool, A, &[203, 0, 113, 7]));
        assert_eq!(
            given_to(own(tool, TOOL).await),
            marks(false, true, Some(TOOL))
        );
        let resolvers = app_query("os.example", A);
        keep(&shared, &upstream(&resolvers, A, &[203, 0, 113, 8]));
        assert_eq!(
            given_to(own(resolvers, AID_DNS).await),
            marks(true, false, None)
        );
        // A's failure, a local answer and an always-real name pass as A gives them.
        let failing = own(app_query("nowhere.example", A), DIRECT).await;
        assert_eq!(read(failing.as_ref()), (vec![], 2));
        let printer = app_query("printer.example", A);
        keep(&shared, &upstream(&printer, A, &[192, 168, 1, 10]));
        assert_eq!(
            read(own(printer, DIRECT).await.as_ref()).0,
            [(IpAddr::from([192, 168, 1, 10]), 60)]
        );
        let stun = app_query("stun.l.google.com", A);
        keep(&shared, &upstream(&stun, A, &SITE));
        assert_eq!(
            read(own(stun, DIRECT).await.as_ref()).0,
            [(IpAddr::from(SITE), 60)]
        );
        shared.standins_b_command("fetch off");
        let before = shared.resolver.status();
        let unasked = own(app_query("unasked.example", A), DIRECT).await;
        assert_eq!(given_to(unasked), marks(false, true, None));
        assert_eq!(shared.resolver.status(), before, "nothing asked");
        let status = shared.standins_b_status();
        assert!(status.contains(" given 4 real 3 "), "{status}");
        assert!(status.contains(" own 8 "), "{status}");
        assert!(status.contains(" off 0 asked 8 "), "{status}");
        // The mode decides lookups only (the plan's audit, M4): a stand-in an app's own lookup was given is dialled by
        // its name once B is off, on the app's own way, A's answer kept there.
        shared.standins_b_command("mode off");
        let way = udp_way(&shared, Some(DIRECT), SocketAddr::new(site_at, 443), None).await;
        let expected = SocketAddr::new(IpAddr::from(SITE), 443);
        assert!(
            matches!(&way, Some(UdpB::Direct(at, Some(name))) if *at == expected && name == "site.example"),
            "{way:?}"
        );
    }

    /// Step 4's world: a chain that sends [`CHAINED`] through a tool, so that a lookup Android names no app for goes
    /// option A's encrypted way; `site.example` answered there with `address`, kept; and its B stand-in at `port`.
    pub(in crate::engine) fn dialling(
        shared: &Arc<Shared>,
        address: [u8; 4],
        port: u16,
    ) -> SocketAddr {
        use super::super::Chain;
        let chain = Chain {
            proxy: SocketAddr::from(([127, 0, 0, 1], 9)),
            credentials: None,
            tool: TOOL,
            apps: Some(std::iter::once(CHAINED).collect()),
            udp: true,
            log_destinations: false,
        };
        *lock(&shared.chain) = Some(Arc::new(chain));
        named(shared, "site.example", &address, port)
    }

    /// Lets B dial this computer's loopback, where a test's server listens ([`StandInsB::loopback`]).
    pub(in crate::engine) fn reach_loopback(shared: &Shared) {
        shared.standins_b.loopback.store(true, Ordering::Relaxed);
    }

    /// `name` answered on option A's encrypted way with `address`, four bytes for an A record, sixteen for AAAA with
    /// no A record, none for no answer at all, kept; and its B stand-in at `port`.
    pub(in crate::engine) fn named(
        shared: &Shared,
        name: &str,
        address: &[u8],
        port: u16,
    ) -> SocketAddr {
        let a = app_query(name, A);
        match address.len() {
            4 => keep(shared, &upstream(&a, A, address)),
            16 => {
                keep(shared, &no_data_kept(&a));
                keep(shared, &upstream(&app_query(name, AAAA), AAAA, address));
            }
            _ => {}
        }
        let stand_in = lock(&shared.stand_ins)
            .address_b(name)
            .unwrap_or(std::net::Ipv4Addr::UNSPECIFIED);
        SocketAddr::new(IpAddr::V4(stand_in), port)
    }

    pub(in crate::engine) const DIRECT: u32 = 10_123;
    const CHAINED: u32 = 10_124;
    const TOOL: u32 = 10_200;

    /// The provider of Android's Private DNS keeps its stand-in once its flow was dialled (BH8's unit 1): through ADR
    /// 0047's clears and past every new name, since Android looks its name up once and holds the address; an app's own
    /// flow to a stand-in keeps none.
    #[tokio::test(flavor = "current_thread")]
    async fn the_private_dns_providers_stand_in_outlives_the_clears() {
        let shared = Arc::new(shared());
        let site = dialling(&shared, [127, 0, 0, 1], 853);
        let provider = named(&shared, "dns.example", &[127, 0, 0, 1], 853);
        reach_loopback(&shared);
        assert!(!shared.encrypted_dns_to_b(Some(DIRECT), provider));
        for (uid, to) in [(DIRECT, site), (ROOT, provider), (DIRECT, site)] {
            let settled = dial_direct(&shared, Some(uid), (&FlowNumber::default(), to)).await;
            assert!(settled.is_some(), "{uid}: dialled by name");
        }
        lock(&shared.stand_ins).forget_all_but(|_| false);
        let mut map = lock(&shared.stand_ins);
        assert_eq!(map.len(), 1);
        assert_eq!(map.name(provider.ip()).as_deref(), Some("dns.example"));
        assert_eq!(map.name(site.ip()), None);
    }

    /// The plan's audit, M4 and C1: a direct app's connection to a B stand-in is dialled by its name in every mode, `off`
    /// included, to the address option A's own way gave and kept (nothing asked again), and the chained tool's own as
    /// well, and so is its UDP (step 6); a chained app's goes the tool's way; a stand-in of the chain alone, or one the
    /// map does not hold, is not dialled; a tunnelled app's goes into its tunnel (`tunnel_of`).
    #[tokio::test(flavor = "current_thread")]
    async fn a_direct_apps_connection_is_dialled_by_name_in_every_mode() -> io::Result<()> {
        let listener = tokio::net::TcpListener::bind((std::net::Ipv4Addr::LOCALHOST, 0)).await?;
        let port = listener.local_addr()?.port();
        let shared = Arc::new(shared());
        let stand_in = dialling(&shared, [127, 0, 0, 1], port);
        reach_loopback(&shared);
        for mode in ["mode off", "mode auto", "mode forced-all"] {
            shared.standins_b_command(mode);
            let Some((Ok(_stream), false)) =
                dial_direct(&shared, Some(DIRECT), (&FlowNumber::default(), stand_in)).await
            else {
                unreachable!("{mode}: dialled directly")
            };
            let (_accepted, _) = listener.accept().await?;
        }
        let Some((Ok(_stream), false)) =
            dial_direct(&shared, Some(TOOL), (&FlowNumber::default(), stand_in)).await
        else {
            unreachable!("the tool's own: dialled directly")
        };
        assert_eq!(
            a_failed(&shared),
            "0",
            "nothing asked again: A's kept answer"
        );
        assert!(
            dial_direct(&shared, Some(CHAINED), (&FlowNumber::default(), stand_in))
                .await
                .is_none()
        );
        assert!(matches!(
            shared.route(Some(CHAINED), stand_in),
            Route::Tool(_)
        ));
        let udp = udp_way(&shared, Some(DIRECT), stand_in, None).await;
        assert!(
            matches!(&udp, Some(UdpB::Direct(to, Some(name)))
                if *to == SocketAddr::from(([127, 0, 0, 1], port)) && name == "site.example"),
            "UDP to the same address: {udp:?}"
        );
        assert!(
            udp_way(&shared, Some(CHAINED), stand_in, None)
                .await
                .is_none()
        );
        let chained_only = lock(&shared.stand_ins).address("chained.example");
        let unknown = SocketAddr::from(([198, 19, 255, 1], port));
        for other in [SocketAddr::new(IpAddr::V4(chained_only), port), unknown] {
            assert!(
                dial_direct(&shared, Some(DIRECT), (&FlowNumber::default(), other))
                    .await
                    .is_none()
            );
            assert!(matches!(shared.route(Some(DIRECT), other), Route::Refused));
            assert!(udp_way(&shared, Some(DIRECT), other, None).await.is_none());
        }
        assert!(
            shared.standins_b_status().contains("dialled 4 failed 0"),
            "{}",
            shared.standins_b_status()
        );
        // Every app held (ADR 0047, decision 7): nothing is dialled.
        shared.tunnels.set(&super::super::TunnelSetting {
            held: true,
            ..super::super::TunnelSetting::default()
        });
        let Some((Err(error), false)) =
            dial_direct(&shared, Some(DIRECT), (&FlowNumber::default(), stand_in)).await
        else {
            unreachable!("held")
        };
        assert_eq!(error.kind(), io::ErrorKind::ConnectionRefused);
        let udp = udp_way(&shared, Some(DIRECT), stand_in, None).await;
        assert!(matches!(udp, Some(UdpB::Refused(_))), "held: {udp:?}");
        Ok(())
    }

    /// B's stand-ins are no app's own (the review of `names-reverse`, M3): a chained app's connection to one asks the tool
    /// for its name, whichever lookup was given it, and its flow has that name, as on Android 11 and later; one to a
    /// stand-in that another chained app was given asks for nothing and names nothing (ADR 0038, "Who is told a name").
    #[test]
    fn a_chained_apps_connection_to_a_b_stand_in_asks_the_tool_for_its_name() {
        let shared = Arc::new(shared());
        let unnamed = dialling(&shared, SITE, 443);
        let at = |address: std::net::Ipv4Addr| SocketAddr::new(IpAddr::V4(address), 443);
        let own = lock(&shared.stand_ins).address_own("own.example", None);
        let own = at(own.unwrap_or(std::net::Ipv4Addr::UNSPECIFIED));
        for (to, name) in [(unnamed, "site.example"), (own, "own.example")] {
            let target = shared.tool_target(Some(CHAINED), to);
            assert!(target.is_some(), "{name}");
            assert_eq!(target, crate::socks5::Target::name(name, 443));
            assert_eq!(shared.begin(to, Some(CHAINED)).name.as_deref(), Some(name));
        }
        let anothers = at(lock(&shared.stand_ins).address_for("site.example", Some(DIRECT)));
        assert_eq!(shared.tool_target(Some(CHAINED), anothers), None);
        assert_eq!(shared.begin(anothers, Some(CHAINED)).name, None);
    }

    /// The plan's audit, C1: a name whose answer A's way no longer keeps is asked again by A's own rungs, and when they
    /// give nothing the app gets a reset; nothing leaves for it.
    #[tokio::test(flavor = "current_thread")]
    async fn a_name_no_way_answers_gets_a_reset() -> io::Result<()> {
        let shared = Arc::new(shared());
        let _ = dialling(&shared, [127, 0, 0, 1], 9);
        let stand_in = lock(&shared.stand_ins)
            .address_b("gone.example")
            .unwrap_or(std::net::Ipv4Addr::UNSPECIFIED);
        let Some((Err(error), false)) = dial_direct(
            &shared,
            Some(DIRECT),
            (
                &FlowNumber::default(),
                SocketAddr::new(IpAddr::V4(stand_in), 443),
            ),
        )
        .await
        else {
            unreachable!("refused")
        };
        assert_eq!(error.kind(), io::ErrorKind::ConnectionRefused);
        assert_ne!(a_failed(&shared), "0", "asked again by A's rungs");
        assert!(shared.standins_b_status().contains("dialled 0 failed 1"));
        Ok(())
    }

    /// A platform that answers whether an app holds Android 17's local-network grant.
    struct Granting(bool);

    impl super::super::Platform for Granting {
        fn owner(&self, _: u8, _: SocketAddr, _: SocketAddr) -> Option<u32> {
            None
        }

        fn protect(&self, _: std::os::fd::RawFd) -> bool {
            true
        }

        fn log(&self, _: &[u8]) {}

        fn local_allowed(&self, _: u32) -> Option<bool> {
            Some(self.0)
        }
    }

    /// The sockets the engine protected: each connection, dialled anywhere.
    #[derive(Default)]
    struct Dials(std::sync::atomic::AtomicUsize);

    impl super::super::Platform for Dials {
        fn owner(&self, _: u8, _: SocketAddr, _: SocketAddr) -> Option<u32> {
            None
        }

        fn protect(&self, _: std::os::fd::RawFd) -> bool {
            self.0.fetch_add(1, Ordering::SeqCst);
            true
        }

        fn log(&self, _: &[u8]) {}
    }

    /// BH8's review, m9 and m3: what a tunnelled app's connection to a stand-in cannot do in its tunnel is refused, never
    /// tried directly: a name its tunnel's server does not know, one whose addresses blocking or the tunnel's peer
    /// refuse, and one whose app's route changed or was held while the name was asked. No socket of the engine's opens.
    #[tokio::test(flavor = "current_thread")]
    async fn what_a_tunnel_refuses_is_never_dialled_directly() {
        let platform = Arc::new(Dials::default());
        let shared = Arc::new(super::super::tests::shared_with(
            Arc::clone(&platform) as Arc<dyn super::super::Platform>
        ));
        let site = tunnelling(
            &shared,
            ("0.0.0.0/0", false),
            ("site.example", &[SITE]),
            443,
        );
        let mut gone = no_data_kept(&app_query("gone.example", A));
        gone[3] = 0x83;
        super::super::tunnels::tests::keep_in_tunnel(&shared, 1, &gone);
        let gone = named(&shared, "gone.example", &[], 443);
        let through = |to: SocketAddr| {
            let shared = Arc::clone(&shared);
            async move {
                let held = (Err(io::ErrorKind::Other.into()), Some(1), false);
                through_tunnel(&shared, Some(TUNNELLED), (&FlowNumber::default(), to), held).await
            }
        };
        let (_, tunnel, _, to) = through(site).await;
        assert_eq!((tunnel, to), (Some(1), vec![IpAddr::from(SITE)]));
        let refused =
            |(settled, tunnel, _, to): (io::Result<TcpStream>, Option<u32>, bool, Vec<IpAddr>)| {
                settled.is_err_and(|e| e.kind() == io::ErrorKind::ConnectionRefused)
                    && tunnel.is_none()
                    && to.is_empty()
            };
        assert!(refused(through(gone).await));
        // Its app's route is another by now: the tunnel the SYN was held for is not it.
        shared.tunnels.set(&super::super::TunnelSetting::default());
        assert!(refused(through(site).await), "no tunnel of the app's");
        shared.tunnels.set(&super::super::TunnelSetting {
            held: true,
            ..super::super::TunnelSetting::default()
        });
        assert!(refused(through(site).await), "held");
        assert_eq!(platform.0.load(Ordering::SeqCst), 0, "dialled directly");
    }

    /// BH8's review, m9: the app's own blocking reads the CNAME chain of the answer a direct app's connection is dialled
    /// by: a first-party name that leads to a blocked host has no address for an app blocking covers, and one for another.
    #[tokio::test(flavor = "current_thread")]
    async fn a_cloaked_tracker_has_no_address_to_dial() {
        let shared = Arc::new(shared());
        shared.set_blocking(super::super::BlockSetting {
            on: true,
            table: Some(Arc::new(crate::blocking::tests::table(&[(
                "tracker.example",
                "block",
            )]))),
            covered: vec![DIRECT],
            ..super::super::BlockSetting::default()
        });
        let query = app_query("metrics.site.example", A);
        let _ = dialling(&shared, SITE, 443);
        // A CNAME to `x.tracker.example`, whose A record it holds.
        let mut answer = query.clone();
        answer[2] = 0x81;
        answer[3] = 0x80;
        answer[7] = 2;
        let target = b"\x01x\x07tracker\x07example\x00";
        answer.extend_from_slice(&[0xc0, 12, 0, 5, 0, 1, 0, 0, 0, 60, 0]);
        answer.push(u8::try_from(target.len()).unwrap_or(0));
        let at = u8::try_from(answer.len()).unwrap_or(0);
        answer.extend_from_slice(target);
        answer.extend_from_slice(&[0xc0, at, 0, 1, 0, 1, 0, 0, 0, 60, 0, 4]);
        answer.extend_from_slice(&SITE);
        keep(&shared, &answer);
        let to = |uid| resolve_direct(&shared, Some(uid), "metrics.site.example", AWay::Unnamed);
        assert_eq!(to(DIRECT).await, Vec::<IpAddr>::new());
        assert_eq!(to(DIRECT + 1).await, [IpAddr::from(SITE)]);
    }

    /// The plan's audit, M3: Android 17's local-network rule reads the dialled address. A name that resolves to the
    /// phone's own network is refused for an app without the grant, nothing leaving; for one with it, the address is
    /// dialled (here a private address no network of the test's holds, within a short bound).
    #[tokio::test(flavor = "current_thread")]
    async fn the_local_network_rule_reads_the_dialled_address() {
        use super::super::ProxySetting;
        use crate::local::{OnLink, Transport};
        for granted in [false, true] {
            let mut shared = super::super::tests::shared_with(Arc::new(Granting(granted)));
            shared.limits.connect_timeout = std::time::Duration::from_millis(200);
            let shared = Arc::new(shared);
            // An address of the phone's own network that is a public one, as IPv6's are there: no private address of a
            // name is dialled at all (`skipped_as_local`).
            let _ = dialling(&shared, SITE, 631);
            let printer = [0x20, 1, 0xd, 0xb8, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 7];
            let stand_in = named(&shared, "printer.example", &printer, 631);
            let prefix = IpAddr::from([0x20, 1, 0xd, 0xb8, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0]);
            shared.apply_proxies(ProxySetting {
                on_link: OnLink::new([(prefix, 64)], Transport::Wifi),
                local_rule: true,
                ..ProxySetting::default()
            });
            assert!(shared.to_local_network(SocketAddr::from((printer, 631))));
            let Some((Err(error), false)) =
                dial_direct(&shared, Some(DIRECT), (&FlowNumber::default(), stand_in)).await
            else {
                unreachable!("no connection either way")
            };
            let status = shared.standins_b_status();
            if granted {
                assert!(
                    status.contains("failed 1 unknown 0 refused-local 0"),
                    "dialled: {status}"
                );
            } else {
                assert_eq!(error.kind(), io::ErrorKind::ConnectionRefused);
                assert!(
                    status.contains("failed 1 unknown 0 refused-local 1"),
                    "{status}"
                );
            }
            // Android's encrypted DNS is dialled either way: its owner can hold no grant (ADR 0058, decision 1).
            let provider = SocketAddr::new(stand_in.ip(), 853);
            let settled =
                dial_direct(&shared, Some(ROOT), (&FlowNumber::default(), provider)).await;
            assert!(matches!(settled, Some((Err(_), false))));
            let refused = format!("failed 2 unknown 0 refused-local {}", u8::from(!granted));
            let status = shared.standins_b_status();
            assert!(status.contains(&refused), "{status}");
        }
    }

    /// A server on this computer's loopback at `address` that answers nobody: one connection fills its queue, and what
    /// comes after waits in silence. Held while what is given back is.
    fn silent(address: [u8; 4], port: u16) -> io::Result<(socket2::Socket, Vec<socket2::Socket>)> {
        use socket2::{Domain, Socket, Type};
        let server = Socket::new(Domain::IPV4, Type::STREAM, None)?;
        let at = SocketAddr::from((address, port)).into();
        server.bind(&at)?;
        server.listen(0)?;
        let full = (0..2)
            .map(|_| {
                let client = Socket::new(Domain::IPV4, Type::STREAM, None)?;
                client.set_nonblocking(true)?;
                let _ = client.connect(&at);
                Ok(client)
            })
            .collect::<io::Result<Vec<_>>>()?;
        Ok((server, full))
    }

    /// BH8's review, M6: the addresses of a name are dialled one after another, the next a quarter of a second after a
    /// silent one and at once after one that refused, whichever answers first being the connection; one bound holds for
    /// them all. And its m3: each dial reads the app's route again, so that an app sent through the tool while its name's
    /// first address was silent is not dialled to the next.
    #[tokio::test(flavor = "current_thread")]
    async fn a_silent_address_gives_way_to_the_next() -> io::Result<()> {
        let listener = tokio::net::TcpListener::bind((std::net::Ipv4Addr::LOCALHOST, 0)).await?;
        let port = listener.local_addr()?.port();
        let (silent_one, silent_two) = ([127, 0, 0, 2], [127, 0, 0, 3]);
        let _one = silent(silent_one, port)?;
        let _two = silent(silent_two, port)?;
        let here = [127, 0, 0, 1];
        let mut shared = shared();
        shared.limits.connect_timeout = Duration::from_millis(1_500);
        let shared = Arc::new(shared);
        let _ = dialling(&shared, SITE, port);
        reach_loopback(&shared);
        let give = |name: &str, addresses: &[[u8; 4]]| {
            keep(&shared, &answer_of(&app_query(name, A), addresses));
            named(&shared, name, &[], port)
        };
        // Nothing listens on the fourth: it refuses.
        for (name, addresses) in [
            ("second.example", &[silent_one, here][..]),
            ("third.example", &[silent_one, silent_two, here]),
            ("refused.example", &[[127, 0, 0, 4], silent_one, here]),
        ] {
            let to = give(name, addresses);
            let settled = dial_direct(&shared, Some(DIRECT), (&FlowNumber::default(), to)).await;
            let Some((Ok(stream), false)) = settled else {
                unreachable!("{name}: {settled:?}")
            };
            assert_eq!(
                stream.peer_addr()?,
                SocketAddr::from((here, port)),
                "{name}"
            );
            let (_accepted, _) = listener.accept().await?;
        }
        // As many as are dialled, all silent: the last is dialled 1.75 s after the first, past the bound.
        let more: Vec<[u8; 4]> = (4..=9).map(|n| [127, 0, 0, n]).collect();
        let _more = more
            .iter()
            .map(|address| silent(*address, port))
            .collect::<io::Result<Vec<_>>>()?;
        let all = [&[silent_one, silent_two][..], &more].concat();
        let to = give("none.example", &all);
        let began = std::time::Instant::now();
        let settled = dial_direct(&shared, Some(DIRECT), (&FlowNumber::default(), to)).await;
        assert!(
            matches!(&settled, Some((Err(e), false)) if e.kind() == io::ErrorKind::TimedOut),
            "{settled:?}"
        );
        assert!(
            began.elapsed() < shared.limits.connect_timeout + NEXT_ADDRESS * 3,
            "one bound for all: {:?}",
            began.elapsed()
        );
        // Every app held, then this one sent through the tool, while the first address was silent.
        for (name, held) in [("held.example", true), ("moved.example", false)] {
            let to = give(name, &[silent_one, here]);
            let change = async {
                tokio::time::sleep(NEXT_ADDRESS / 5).await;
                shared.tunnels.set(&super::super::TunnelSetting {
                    held,
                    ..super::super::TunnelSetting::default()
                });
                let mut chain = lock(&shared.chain);
                if let Some(now) = chain.as_deref().filter(|_| !held) {
                    *chain = Some(Arc::new(super::super::Chain {
                        apps: None,
                        credentials: None,
                        ..*now
                    }));
                }
            };
            let flow = FlowNumber::default();
            let dial = dial_direct(&shared, Some(DIRECT), (&flow, to));
            let (settled, ()) = tokio::join!(dial, change);
            assert!(
                matches!(&settled, Some((Err(e), false)) if e.kind() == io::ErrorKind::ConnectionRefused),
                "{name}: {settled:?}"
            );
            shared.tunnels.set(&super::super::TunnelSetting::default());
        }
        let quiet = tokio::time::timeout(NEXT_ADDRESS * 2, listener.accept()).await;
        assert!(
            quiet.is_err(),
            "dialled directly though held or routed to the tool"
        );
        Ok(())
    }

    /// BH8's review, M1: a public name that turned local since its lookup, or lists a local address beside its own, is not
    /// followed there: neither TCP nor UDP leaves for this computer's loopback, though a server listens on it, for a
    /// private address or for the IPv6 loopback; the address that is not local is still the one dialled, and Android's own
    /// encrypted DNS keeps the rule.
    #[tokio::test(flavor = "current_thread")]
    async fn a_public_name_that_turns_local_is_not_followed() -> io::Result<()> {
        let listener = tokio::net::TcpListener::bind((std::net::Ipv4Addr::LOCALHOST, 0)).await?;
        let port = listener.local_addr()?.port();
        let shared = Arc::new(shared());
        let _ = dialling(&shared, [127, 0, 0, 1], port);
        let six = [0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1];
        let mut skipped = 0;
        for (name, address) in [
            ("turned.example", &[127, 0, 0, 1][..]),
            ("router.example", &[192, 168, 1, 1]),
            ("any.example", &[0, 0, 0, 0]),
            ("six.example", &six),
        ] {
            let stand_in = named(&shared, name, address, port);
            for uid in [DIRECT, ROOT] {
                let to = if uid == ROOT {
                    SocketAddr::new(stand_in.ip(), DOT)
                } else {
                    stand_in
                };
                let settled = dial_direct(&shared, Some(uid), (&FlowNumber::default(), to)).await;
                assert!(
                    matches!(&settled, Some((Err(e), false)) if e.kind() == io::ErrorKind::ConnectionRefused),
                    "{name}, {uid}: {settled:?}"
                );
                skipped += 1;
            }
            let way = udp_way(&shared, Some(DIRECT), stand_in, None).await;
            assert!(matches!(way, Some(UdpB::Refused(_))), "{name}: {way:?}");
            // IPv6 alone is refused before it is read; a live peer's address meets the check again.
            skipped += u32::from(address.len() == 4);
            let kept = Some(SocketAddr::from(([127, 0, 0, 1], port)));
            let way = udp_way(&shared, Some(DIRECT), stand_in, kept).await;
            assert!(matches!(way, Some(UdpB::Refused(_))), "{name}: {way:?}");
            skipped += 1;
        }
        let status = shared.standins_b_status();
        assert!(
            status.contains(&format!("refused-local {skipped} ")) && status.contains("dialled 0 "),
            "{status}"
        );
        let both = app_query("both.example", A);
        keep(&shared, &answer_of(&both, &[[127, 0, 0, 1], SITE]));
        let stand_in = named(&shared, "both.example", &[], port);
        let way = udp_way(&shared, Some(DIRECT), stand_in, None).await;
        assert!(
            matches!(&way, Some(UdpB::Direct(to, _)) if *to == SocketAddr::from((SITE, port))),
            "{way:?}"
        );
        Ok(())
    }

    /// BH8's review, m1: a name whose A answer is its server's address at home and whose AAAA answer is public keeps both,
    /// as under option A; one with a public A answer, or none, loses its AAAA for the stand-in.
    #[tokio::test(flavor = "current_thread")]
    async fn a_split_name_keeps_its_public_address() {
        let shared = Arc::new(shared());
        shared.standins_b_command("mode auto");
        let way = LookupRoute::Encrypted(None);
        let six = [
            0x20, 1, 0x48, 0x60, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0x88, 0x88,
        ];
        for (name, four, kept) in [
            ("home.example", Some([192, 168, 1, 10]), true),
            ("site.example", Some(SITE), false),
            ("six.example", None, false),
        ] {
            let (a, aaaa) = (app_query(name, A), app_query(name, AAAA));
            match four {
                Some(four) => keep(&shared, &upstream(&a, A, &four)),
                None => keep(&shared, &no_data_kept(&a)),
            }
            keep(&shared, &upstream(&aaaa, AAAA, &six));
            let answer = answer(&shared, &aaaa, false, (Some(AID_DNS), &way)).await;
            let expected = if kept {
                vec![(IpAddr::from(six), 60)]
            } else {
                vec![]
            };
            assert_eq!(read(answer.as_ref()), (expected, 0), "{name}");
        }
    }

    /// The plan's audit, M3: tracker blocking's address ties read the dialled address. A name that resolves to an
    /// address tied to blocked names alone, in a company's own network, is refused for an app blocking covers, before
    /// anything leaves, and counted as blocking counts it.
    #[tokio::test(flavor = "current_thread")]
    async fn an_address_tie_reads_the_dialled_address() {
        let mut shared = shared();
        shared.organisations = crate::organisations::Organisations::open(Box::new(
            crate::organisations::tests::sample(),
        ))
        .ok();
        shared.owners = crate::owners::Owners::bundled();
        let shared = Arc::new(shared);
        shared.set_blocking(super::super::BlockSetting {
            on: true,
            table: Some(Arc::new(crate::blocking::tests::table(&[(
                "graph.facebook.com",
                "block",
            )]))),
            covered: vec![DIRECT],
            ..super::super::BlockSetting::default()
        });
        let meta = [157, 240, 1, 35];
        shared.learn(
            &upstream(&app_query("graph.facebook.com", A), A, &meta),
            None,
        );
        let stand_in = dialling(&shared, meta, 443);
        let Some((Err(error), false)) =
            dial_direct(&shared, Some(DIRECT), (&FlowNumber::default(), stand_in)).await
        else {
            unreachable!("refused by blocking")
        };
        assert!(
            super::super::tcp::Blocked::of(&error).is_some(),
            "blocking's refusal: {error}"
        );
        assert!(shared.standins_b_status().contains("refused-tie 1"));
    }

    /// The plan's audit, M3: the network's own proxy takes the dialled address. With the proxy first (the user's choice),
    /// the connection goes through it by the real address, never by the stand-in, and nothing goes directly.
    #[tokio::test(flavor = "current_thread")]
    async fn the_networks_proxy_takes_the_dialled_address() -> io::Result<()> {
        use super::super::beneath::tests::{Lab, OPENED, Proxy, Reply, engine, set_with};
        let proxy = Proxy::new(Reply::Bytes(OPENED)).await?;
        let (shared, _lab) = engine(Lab::default(), proxy.at);
        set_with(&shared, proxy.at, "", true);
        let stand_in = dialling(&shared, [203, 0, 113, 9], 443);
        let Some((Ok(_stream), true)) =
            dial_direct(&shared, Some(DIRECT), (&FlowNumber::default(), stand_in)).await
        else {
            unreachable!("through the network's proxy")
        };
        assert_eq!(
            proxy.heads(),
            ["CONNECT 203.0.113.9:443 HTTP/1.1\r\nHost: 203.0.113.9:443\r\n\r\n"]
        );
        Ok(())
    }

    const TUNNELLED: u32 = 10_300;

    /// Step 5's world: the tunnel 1 of `allowed`, "local network directly" as `local`, for [`TUNNELLED`], with a core
    /// that keeps what it is given; `name`'s A answer of `addresses`, if any, kept in the tunnel's answers; and its B
    /// stand-in at `port`.
    fn tunnelling(
        shared: &Arc<Shared>,
        (allowed, local): (&str, bool),
        (name, addresses): (&str, &[[u8; 4]]),
        port: u16,
    ) -> SocketAddr {
        use super::super::tunnels::tests::{keep_in_tunnel, kept_tunnel};
        let _ = kept_tunnel(shared, allowed, local);
        if !addresses.is_empty() {
            keep_in_tunnel(shared, 1, &answer_of(&app_query(name, A), addresses));
        }
        let stand_in = lock(&shared.stand_ins)
            .address_b(name)
            .unwrap_or(std::net::Ipv4Addr::UNSPECIFIED);
        SocketAddr::new(IpAddr::V4(stand_in), port)
    }

    /// A resolver's answer to the A query `query`: one record for each of `addresses`, to live 60 s.
    fn answer_of(query: &[u8], addresses: &[[u8; 4]]) -> Vec<u8> {
        let mut out = query.to_vec();
        out[2] = 0x81;
        out[3] = 0x80;
        out[7] = u8::try_from(addresses.len()).unwrap_or(0);
        for address in addresses {
            out.extend_from_slice(&[0xc0, 12, 0, 1, 0, 1, 0, 0, 0, 60, 0, 4]);
            out.extend_from_slice(address);
        }
        out
    }

    /// The plan's point 5 and its audit's M4: a tunnelled app's connection to a B stand-in goes into its tunnel in every
    /// mode, `off` included, to the address the tunnel's own answer gives the name, for TCP and UDP; `Shared::route`
    /// still refuses it, and so does B for a direct app's (dialled by name instead), a stand-in of the chain alone, and
    /// one the map does not hold.
    #[tokio::test(flavor = "current_thread")]
    async fn a_tunnelled_apps_connection_goes_into_its_tunnel_in_every_mode() {
        let shared = Arc::new(shared());
        let stand_in = tunnelling(
            &shared,
            ("0.0.0.0/0", false),
            ("site.example", &[SITE]),
            443,
        );
        for mode in ["mode off", "mode auto", "mode forced-all"] {
            shared.standins_b_command(mode);
            assert_eq!(
                tunnel_of(&shared, Some(TUNNELLED), stand_in),
                Some(1),
                "{mode}"
            );
        }
        assert!(matches!(
            shared.route(Some(TUNNELLED), stand_in),
            Route::Refused
        ));
        assert_eq!(tunnel_of(&shared, Some(DIRECT), stand_in), None);
        let chained_only = lock(&shared.stand_ins).address("chained.example");
        for other in [
            SocketAddr::new(IpAddr::V4(chained_only), 443),
            SocketAddr::from(([198, 19, 255, 1], 443)),
            SocketAddr::from((SITE, 443)),
        ] {
            assert_eq!(tunnel_of(&shared, Some(TUNNELLED), other), None, "{other}");
        }
        for protocol in [TCP, UDP] {
            let to = tunnel_to(&shared, Some(TUNNELLED), 1, stand_in, protocol).await;
            assert!(
                matches!(&to, Tunnelled::Tunnel(ip) if *ip == [IpAddr::from(SITE)]),
                "{protocol}: {to:?}"
            );
        }
        assert!(
            shared
                .standins_b_status()
                .contains("tunnelled 2 v6only 0 collision 0"),
            "{}",
            shared.standins_b_status()
        );
    }

    /// A connection of no owner to a B stand-in goes through the default tunnel by the rules of any other of none. "Local
    /// network directly" sends its datagrams there and its TCP connection never (`Shared::tcp_route`). With "Only Oblivious
    /// `DoH`" its name is asked by the pairs, as its lookup would be, and never in the tunnel, whose provider an app Android
    /// names still asks, as with its own lookups; and nothing is asked while every app is held.
    #[tokio::test(flavor = "current_thread")]
    async fn a_connection_of_no_owner_keeps_the_rules_of_one() {
        let shared = Arc::new(shared());
        let printer = [192, 168, 1, 10];
        let stand_in = tunnelling(
            &shared,
            ("0.0.0.0/0", true),
            ("printer.example", &[printer]),
            631,
        );
        for (uid, protocol, direct) in [
            (None, TCP, false),
            (None, UDP, true),
            (Some(TUNNELLED), TCP, true),
        ] {
            let to = tunnel_to(&shared, uid, 1, stand_in, protocol).await;
            let sent = match to {
                Tunnelled::Direct(ip) => (vec![ip], true),
                Tunnelled::Tunnel(to) => (to, false),
                Tunnelled::Refused(error) => unreachable!("{uid:?} over {protocol}: {error}"),
            };
            assert_eq!(sent, (vec![IpAddr::from(printer)], direct), "{uid:?}");
        }
        let by_pair = [203, 0, 113, 7];
        for only in [false, true] {
            let shared = Arc::new(super::super::tests::shared());
            let setting = format!("only-odoh {}", u8::from(only));
            let config = resolver::DnsConfig::read(crate::catalogue::tests::shipped(), &setting);
            shared.resolver.set(Some(Arc::new(config)));
            let world = ("0.0.0.0/0", false);
            let stand_in = tunnelling(&shared, world, ("site.example", &[SITE]), 443);
            keep(
                &shared,
                &upstream(&app_query("site.example", A), A, &by_pair),
            );
            for (uid, wanted) in [
                (Some(TUNNELLED), SITE),
                (None, if only { by_pair } else { SITE }),
            ] {
                let to = tunnel_to(&shared, uid, 1, stand_in, TCP).await;
                assert!(
                    matches!(&to, Tunnelled::Tunnel(ip) if *ip == [IpAddr::from(wanted)]),
                    "{uid:?}, only {only}: {to:?}"
                );
            }
        }
    }

    /// The plan's audit, M3 and m2 as corrected: the tunnel's answer is checked address by address. An address the
    /// tunnel's peer allows is taken before one it does not; one outside alone is given, for the tunnel to refuse as it
    /// refuses any; a local one goes past the tunnel where "local network directly" is on; a name with IPv6 addresses
    /// alone is refused, and counted; one no answer is had for, or a stand-in the map does not hold, is refused.
    #[tokio::test(flavor = "current_thread")]
    async fn the_tunnels_answer_is_checked_address_by_address() {
        let to = |shared: Arc<Shared>, destination: SocketAddr| async move {
            tunnel_to(&shared, Some(TUNNELLED), 1, destination, TCP).await
        };
        let shared = Arc::new(shared());
        let stand_in = tunnelling(
            &shared,
            ("10.77.0.0/24, 93.184.216.0/24", false),
            ("site.example", &[[10, 1, 2, 3], SITE]),
            443,
        );
        let given = to(Arc::clone(&shared), stand_in).await;
        assert!(
            matches!(&given, Tunnelled::Tunnel(ip) if *ip == [IpAddr::from(SITE)]),
            "{given:?}"
        );
        let shared = Arc::new(super::super::tests::shared());
        let stand_in = tunnelling(
            &shared,
            ("10.0.0.0/8", false),
            ("site.example", &[SITE]),
            443,
        );
        let given = to(Arc::clone(&shared), stand_in).await;
        assert!(
            matches!(&given, Tunnelled::Tunnel(ip) if *ip == [IpAddr::from(SITE)]),
            "{given:?}"
        );
        assert!(
            shared.standins_b_status().contains("tunnelled 0"),
            "outside: not counted"
        );
        let shared = Arc::new(super::super::tests::shared());
        let printer = [192, 168, 1, 10];
        let stand_in = tunnelling(
            &shared,
            ("0.0.0.0/0", true),
            ("printer.example", &[printer]),
            631,
        );
        let given = to(Arc::clone(&shared), stand_in).await;
        assert!(
            matches!(given, Tunnelled::Direct(ip) if ip == IpAddr::from(printer)),
            "{given:?}"
        );
        let shared = Arc::new(super::super::tests::shared());
        let stand_in = tunnelling(&shared, ("0.0.0.0/0", false), ("six.example", &[]), 443);
        let keep = |answer: &[u8]| super::super::tunnels::tests::keep_in_tunnel(&shared, 1, answer);
        keep(&no_data_kept(&app_query("six.example", A)));
        let six = app_query("six.example", AAAA);
        keep(&upstream(
            &six,
            AAAA,
            &[
                0x20, 1, 0x48, 0x60, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0x88, 0x88,
            ],
        ));
        let given = to(Arc::clone(&shared), stand_in).await;
        assert!(matches!(given, Tunnelled::Refused(_)), "{given:?}");
        assert!(
            shared.standins_b_status().contains("v6only 1"),
            "{}",
            shared.standins_b_status()
        );
        // "No such name", kept: refused, counted as failed.
        let shared = Arc::new(super::super::tests::shared());
        let stand_in = tunnelling(&shared, ("0.0.0.0/0", false), ("gone.example", &[]), 443);
        let mut gone = no_data_kept(&app_query("gone.example", A));
        gone[3] = 0x83;
        super::super::tunnels::tests::keep_in_tunnel(&shared, 1, &gone);
        let given = to(Arc::clone(&shared), stand_in).await;
        assert!(matches!(given, Tunnelled::Refused(_)), "{given:?}");
        let unknown = to(
            Arc::clone(&shared),
            SocketAddr::from(([198, 19, 255, 1], 443)),
        )
        .await;
        assert!(matches!(unknown, Tunnelled::Refused(_)), "{unknown:?}");
        assert!(
            shared.standins_b_status().contains("failed 1 unknown 1 "),
            "{}",
            shared.standins_b_status()
        );
    }

    /// The plan's audit, m1 and M3: tracker blocking reads a stand-in's name for a tunnelled app's UDP, as
    /// `blocked_before` reads it for TCP, and the resolved address for both: a name tied to blocked names alone is
    /// refused by blocking's row. Every app held, nothing is asked.
    #[tokio::test(flavor = "current_thread")]
    async fn blocking_reads_the_name_for_udp_and_the_address_for_both() {
        let mut shared = shared();
        shared.organisations = crate::organisations::Organisations::open(Box::new(
            crate::organisations::tests::sample(),
        ))
        .ok();
        shared.owners = crate::owners::Owners::bundled();
        let shared = Arc::new(shared);
        shared.set_blocking(super::super::BlockSetting {
            on: true,
            table: Some(Arc::new(crate::blocking::tests::table(&[(
                "graph.facebook.com",
                "block",
            )]))),
            covered: vec![TUNNELLED],
            ..super::super::BlockSetting::default()
        });
        let meta = [157, 240, 1, 35];
        shared.learn(
            &upstream(&app_query("graph.facebook.com", A), A, &meta),
            None,
        );
        let named = tunnelling(
            &shared,
            ("0.0.0.0/0", false),
            ("graph.facebook.com", &[meta]),
            3_478,
        );
        let Tunnelled::Refused(error) = tunnel_to(&shared, Some(TUNNELLED), 1, named, UDP).await
        else {
            unreachable!("refused by its name")
        };
        assert!(Blocked::of(&error).is_some(), "{error}");
        assert!(shared.standins_b_status().contains("refused-tie 0"));
        super::super::tunnels::tests::keep_in_tunnel(
            &shared,
            1,
            &answer_of(&app_query("other.example", A), &[meta]),
        );
        let tied = lock(&shared.stand_ins)
            .address_b("other.example")
            .unwrap_or(std::net::Ipv4Addr::UNSPECIFIED);
        for protocol in [TCP, UDP] {
            let destination = SocketAddr::new(IpAddr::V4(tied), 443);
            let Tunnelled::Refused(error) =
                tunnel_to(&shared, Some(TUNNELLED), 1, destination, protocol).await
            else {
                unreachable!("refused by the address")
            };
            assert!(Blocked::of(&error).is_some(), "{protocol}: {error}");
        }
        assert!(shared.standins_b_status().contains("refused-tie 2"));
        shared.tunnels.set(&super::super::TunnelSetting {
            held: true,
            ..shared.tunnels.setting()
        });
        let Tunnelled::Refused(error) = tunnel_to(&shared, Some(TUNNELLED), 1, named, TCP).await
        else {
            unreachable!("held")
        };
        assert_eq!(error.kind(), io::ErrorKind::ConnectionRefused);
    }

    /// Step 6: a tunnelled app's datagram whose name's address the tunnel's "local network directly" sends past it goes
    /// directly to that address, under Android 17's local-network rule for the app's own grant; one its tunnel carries
    /// goes into it; a destination that is no stand-in is no B flow.
    #[tokio::test(flavor = "current_thread")]
    async fn udp_past_the_tunnel_goes_directly_under_the_local_rule() {
        use super::super::ProxySetting;
        use crate::local::{OnLink, Transport};
        let printer = [192, 168, 1, 10];
        for granted in [true, false] {
            let platform = Arc::new(Granting(granted));
            let shared = Arc::new(super::super::tests::shared_with(platform));
            let stand_in = tunnelling(
                &shared,
                ("0.0.0.0/0", true),
                ("printer.example", &[printer]),
                631,
            );
            shared.apply_proxies(ProxySetting {
                on_link: OnLink::new([(IpAddr::from([192, 168, 1, 0]), 24)], Transport::Wifi),
                local_rule: true,
                ..ProxySetting::default()
            });
            let way = udp_way(&shared, Some(TUNNELLED), stand_in, None).await;
            let status = shared.standins_b_status();
            if granted {
                assert!(
                    matches!(&way, Some(UdpB::Direct(to, Some(name)))
                        if *to == SocketAddr::from((printer, 631)) && name == "printer.example"),
                    "{way:?}"
                );
                assert!(status.contains("refused-local 0"), "{status}");
            } else {
                assert!(matches!(way, Some(UdpB::Refused(_))), "{way:?}");
                assert!(status.contains("refused-local 1"), "{status}");
            }
        }
        let shared = Arc::new(shared());
        let stand_in = tunnelling(
            &shared,
            ("0.0.0.0/0", false),
            ("site.example", &[SITE]),
            443,
        );
        let way = udp_way(&shared, Some(TUNNELLED), stand_in, None).await;
        assert!(
            matches!(way, Some(UdpB::Tunnel(1, ip)) if ip == IpAddr::from(SITE)),
            "{way:?}"
        );
        let site = SocketAddr::from((SITE, 443));
        assert!(
            udp_way(&shared, Some(TUNNELLED), site, None)
                .await
                .is_none()
        );
    }

    /// Step 6, the plan's audit, M1 and M3: a direct app's UDP to a B stand-in leaves for the IPv4 address option A's
    /// own way gave the name. A name with IPv6 addresses alone is refused and counted, as the mapping's socket keeps
    /// the stand-in's IP version, and so is one no way answers; tracker blocking's address ties read the name's
    /// address. A live peer keeps its address, nothing asked again, and meets the checks once more.
    #[tokio::test(flavor = "current_thread")]
    async fn a_direct_apps_udp_goes_to_as_answer_under_every_check() {
        let mut shared = shared();
        shared.organisations = crate::organisations::Organisations::open(Box::new(
            crate::organisations::tests::sample(),
        ))
        .ok();
        shared.owners = crate::owners::Owners::bundled();
        let shared = Arc::new(shared);
        shared.set_blocking(super::super::BlockSetting {
            on: true,
            table: Some(Arc::new(crate::blocking::tests::table(&[(
                "graph.facebook.com",
                "block",
            )]))),
            covered: vec![DIRECT],
            ..super::super::BlockSetting::default()
        });
        let meta = [157, 240, 1, 35];
        let graph = app_query("graph.facebook.com", A);
        shared.learn(&upstream(&graph, A, &meta), None);
        let site = dialling(&shared, SITE, 443);
        let way = udp_way(&shared, Some(DIRECT), site, None).await;
        assert!(
            matches!(&way, Some(UdpB::Direct(to, Some(_))) if *to == SocketAddr::from((SITE, 443))),
            "{way:?}"
        );
        let six = [
            0x20, 1, 0x48, 0x60, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0x88, 0x88,
        ];
        let six = named(&shared, "six.example", &six, 443);
        let gone = named(&shared, "gone.example", &[], 443);
        let tied = named(&shared, "other.example", &meta, 3_478);
        for (stand_in, what) in [(six, "v6only"), (gone, "failed"), (tied, "tied")] {
            let way = udp_way(&shared, Some(DIRECT), stand_in, None).await;
            let Some(UdpB::Refused(error)) = way else {
                unreachable!("{what}: {way:?}")
            };
            assert_eq!(Blocked::of(&error).is_some(), what == "tied", "{what}");
        }
        let status = shared.standins_b_status();
        assert!(
            status.contains("failed 1 unknown 0 refused-local 0 refused-tie 1")
                && status.contains("v6only 1"),
            "{status}"
        );
        let asked = a_failed(&shared);
        let kept = SocketAddr::from(([203, 0, 113, 9], 443));
        let way = udp_way(&shared, Some(DIRECT), gone, Some(kept)).await;
        assert!(
            matches!(way, Some(UdpB::Direct(to, None)) if to == kept),
            "{way:?}"
        );
        assert_eq!(a_failed(&shared), asked, "nothing asked again");
        let tied = SocketAddr::from((meta, 443));
        let way = udp_way(&shared, Some(DIRECT), site, Some(tied)).await;
        assert!(matches!(way, Some(UdpB::Refused(_))), "{way:?}");
    }

    /// Step 6: the network's own proxy carries no UDP. A direct app's datagrams to a B stand-in leave for the name's
    /// address from the engine's own socket, as main's direct datagrams do whatever that proxy is, and nothing reaches
    /// the proxy.
    #[tokio::test(flavor = "current_thread")]
    async fn the_networks_proxy_carries_no_udp() -> io::Result<()> {
        use super::super::beneath::tests::{Lab, OPENED, Proxy, Reply, engine, set_with};
        let proxy = Proxy::new(Reply::Bytes(OPENED)).await?;
        let (shared, _lab) = engine(Lab::default(), proxy.at);
        set_with(&shared, proxy.at, "", true);
        let stand_in = dialling(&shared, [203, 0, 113, 9], 443);
        let way = udp_way(&shared, Some(DIRECT), stand_in, None).await;
        assert!(
            matches!(way, Some(UdpB::Direct(to, Some(_))) if to == SocketAddr::from(([203, 0, 113, 9], 443))),
            "{way:?}"
        );
        assert_eq!(
            proxy.heads(),
            Vec::<String>::new(),
            "nothing through the proxy"
        );
        Ok(())
    }

    /// The setting a handover carries makes the next engine's state as it was.
    #[test]
    fn the_setting_carries_the_mode_and_the_fetch() {
        let state = StandInsB::default();
        state.set_mode(Mode::Auto);
        state.set_fetch(false);
        let next = StandInsB::new(state.setting());
        assert_eq!(next.mode(), Mode::Auto);
        assert!(!next.fetch());
    }
}
