//! Lookups Android names no app for (ADR 0058, decision A, accepted by the maintainer on 2026-12-09).
//!
//! The network part routes, blocks and names a lookup by the app that owns its socket, but Android's resolver does not
//! always say: on Android 10 every app's lookup to the network part's DNS address is owned by its own UID, 1051
//! (`AID_DNS`), and on every version Android's own encrypted DNS (Private DNS, DNS over TLS on port 853) is owned by it
//! or by root. Such flows are decided here, before the rule for apps the network part did not name
//! ([`super::tunnels::Tunnels::newcomer`]), and never refused for having no package (decision 1):
//! - Android's encrypted DNS goes directly (decision 2): it is encrypted to the provider the user chose; its DNS over
//!   TLS, and from Android 13 its DNS over HTTPS (TCP, or QUIC on UDP, to port 443), which the coordinator added on
//!   2026-12-09;
//! - a lookup, while any app goes through a tunnel, is answered by the engine through the default tunnel, by its
//!   configuration's DNS server (decision 3), local names and the network's own by the network's resolver (decision 6);
//!   while that tunnel does not answer, or no configuration is set, as below;
//! - while the chain sends any app through the tool, it goes by the network part's encrypted ways directly, Oblivious
//!   DoH through the tool among them for a time, then also by the tool's path, and last, outside strict, to the network's
//!   resolver in plain for a name the tool's own flows connected to in this run alone (decision 4, its rungs in
//!   [`super::resolver::answer_of_no_app`]);
//! - else as before (decision 5);
//! - with "Only Oblivious `DoH`" (since 2026-12-26) no lookup of no app goes through a tunnel: whose it is nobody can say, and
//!   the tunnel's provider sees the phone's address. Every one goes by the pairs, as where the tunnel does not answer, and so
//!   does a lookup whose owner Android does not name at all, as each on Android 10 once the network part no longer asks (ADR
//!   0066), which goes through the default tunnel otherwise (ADR 0035, question 7).
//!
//! While every app is held (ADR 0047, decision 7, and the configurations' state that cannot be opened), they are held
//! too. The engine counts which UIDs asked the network part's DNS address in the last minute, for the screen's line on
//! a phone whose resolver names no app (decision 8).

use super::chain::{Carried, Chain, Route};
use super::{Shared, lock};
use crate::packet::{TCP, UDP};
use crate::standins::is_stand_in;
use std::collections::{HashSet, VecDeque};
use std::hash::BuildHasher;
use std::net::SocketAddr;
use std::sync::Arc;
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{Duration, Instant};

/// Android's resolver's own UID (`AID_DNS`).
pub(super) const AID_DNS: u32 = 1051;

/// Root's UID, which owns Android's DNS over TLS on some versions.
pub(super) const ROOT: u32 = 0;

/// DNS over TLS's port (RFC 7858).
pub(super) const DOT: u16 = 853;

/// DNS over HTTPS's port (RFC 8484), over TCP or QUIC.
pub(super) const DOH: u16 = 443;

/// How long a lookup from a UID counts for the screen's line (decision 8).
pub(super) const ASKERS_WINDOW: Duration = Duration::from_mins(1);

/// How many names the tool's own flows connected to are kept: a tool reaches a few servers, and more are let go oldest
/// first.
const TOOL_NAMES: usize = 64;

/// How many names that named another app's flow are kept, as keyed hashes, so that none of them is ever learned as the
/// tool's: a day's browsing, the oldest let go first.
const OTHER_NAMES: usize = 4_096;

/// Where a lookup Android names no app for goes.
#[derive(Clone, Debug)]
pub(super) enum LookupRoute {
    /// By a route of the other flows: directly (decisions 2 and 5), or nowhere while every app is held. An app's own
    /// lookups go by their app's route, a tunnel's among them.
    Route(Route),
    /// Answered by the engine through the default tunnel of this number, by its configuration's DNS server, while it
    /// answers (decision 3); local names and the network's own by the network's resolver (decision 6).
    Tunnel(u32),
    /// By the network part's encrypted ways directly, with the pairs through the tool for a time where one is on, then also
    /// by this tool's path (decision 4).
    Encrypted(Option<Arc<Chain>>),
}

impl LookupRoute {
    /// Whether a flow that went `self`'s way may go on now that the way is `now`: the same kind, through the same
    /// tunnel, or the same tool reached the same way.
    pub(super) fn same_as(&self, now: &Self) -> bool {
        match (self, now) {
            (Self::Tunnel(one), Self::Tunnel(other)) => one == other,
            (Self::Encrypted(None), Self::Encrypted(None)) => true,
            (Self::Encrypted(Some(one)), Self::Encrypted(Some(other))) => one.same_tool(other),
            _ => false,
        }
    }
}

/// When lookups to the network part's DNS address last came from Android's resolver's UID and from any other app's, in
/// milliseconds since the phone started, 0 for never (decision 8).
#[derive(Default)]
pub(super) struct Askers {
    resolver: AtomicU64,
    apps: AtomicU64,
}

/// The names the tool's own flows connected to directly in this run, for decision 4's third rung (the maintainer's word
/// of 2026-12-09, «بله، فقط نام ابزار»: the tool's own server names alone), and the names that named any other flow, which
/// are never the tool's. A name is the tool's only where nothing else can have chosen it (the review of 2026-12-09,
/// critical 1; [`Shared::tool_flow_named`]). In memory only, never logged nor written, and let go when the chain goes
/// off or its tool's UID changes, when ADR 0047's profile clears what the network part holds, and with the engine.
pub(super) struct ToolNames {
    names: VecDeque<String>,
    /// The names that named a flow of another UID, as keyed hashes, the oldest first.
    others: HashSet<u64>,
    order: VecDeque<u64>,
    hasher: std::hash::RandomState,
}

impl Default for ToolNames {
    fn default() -> Self {
        Self {
            names: VecDeque::new(),
            others: HashSet::with_hasher(crate::keys()),
            order: VecDeque::new(),
            hasher: crate::keys(),
        }
    }
}

/// A host name as names compare: in lower case, without a trailing dot.
fn compared(name: &str) -> String {
    name.trim_end_matches('.').to_ascii_lowercase()
}

impl ToolNames {
    /// Notes `name` as the tool's, the newest, unless it named another flow.
    fn note(&mut self, name: &str) {
        let name = compared(name);
        if name.is_empty() || self.others.contains(&self.hasher.hash_one(&name)) {
            return;
        }
        self.names.retain(|kept| *kept != name);
        if self.names.len() == TOOL_NAMES {
            self.names.pop_front();
        }
        self.names.push_back(name);
    }

    /// Notes that `name` named a flow of another UID than the tool's: never the tool's from now on, and no longer if it
    /// was.
    fn named_another(&mut self, name: &str) {
        let name = compared(name);
        let hash = self.hasher.hash_one(&name);
        self.names.retain(|kept| *kept != name);
        if !self.others.insert(hash) {
            return;
        }
        self.order.push_back(hash);
        if self.order.len() > OTHER_NAMES
            && let Some(oldest) = self.order.pop_front()
        {
            self.others.remove(&oldest);
        }
    }

    fn holds(&self, name: &str) -> bool {
        let name = name.trim_end_matches('.');
        self.names
            .iter()
            .any(|kept| kept.eq_ignore_ascii_case(name))
    }

    pub(super) fn clear(&mut self) {
        self.names.clear();
        self.others.clear();
        self.order.clear();
    }

    #[cfg(test)]
    pub(super) fn len(&self) -> usize {
        self.names.len()
    }
}

impl Shared {
    /// Whether a flow of `uid` over `protocol` to `destination` is one of decision 1's, by its shape alone: a lookup of
    /// Android's resolver's UID to the network part's DNS address on port 53, over UDP or TCP; or its encrypted DNS to an
    /// address that is not the network part's: DNS over TLS (TCP to port 853), of that UID or root's, and DNS over HTTPS
    /// (TCP, or QUIC on UDP, to port 443), of that UID alone (Android 13 and later, for some providers; the
    /// coordinator, 2026-12-09). The network part's own addresses stay refused at these ports (ADR 0038's W8 part 1,
    /// point 9).
    pub(super) fn is_unnamed(
        &self,
        uid: Option<u32>,
        protocol: u8,
        destination: SocketAddr,
    ) -> bool {
        // Neither the network part's own address nor a stand-in, which only the tool reaches (ADR 0038).
        let elsewhere = || {
            !super::tunnels::own_address(self, destination.ip()) && !is_stand_in(destination.ip())
        };
        match (uid, protocol, destination.port()) {
            (Some(AID_DNS), _, port) if self.is_tunnel_dns(destination.ip()) => {
                port == 53 && (protocol == UDP || protocol == TCP)
            }
            (Some(AID_DNS), TCP, DOT | DOH)
            | (Some(AID_DNS), UDP, DOH)
            | (Some(ROOT), TCP, DOT) => elsewhere(),
            _ => false,
        }
    }

    /// The way of a UDP mapping of Android's resolver's own UID, whose `peers` are the destinations it reached: directly
    /// while each of them is its DNS over HTTPS on QUIC as decision 1 (b) names it (decision 2), else nowhere, as the
    /// rule for apps the network part was not told of has it. A mapping asks it again when the chain or the tunnels are
    /// set anew, as an app's mapping asks its app's route.
    pub(super) fn resolver_mapping_route(
        &self,
        mut peers: impl Iterator<Item = SocketAddr>,
    ) -> Route {
        if !self.tunnels.holds_every_app()
            && peers.all(|peer| {
                matches!(
                    self.lookup_route(Some(AID_DNS), UDP, peer),
                    Some(LookupRoute::Route(Route::Direct))
                )
            })
        {
            Route::Direct
        } else {
            Route::Refused
        }
    }

    /// Where a flow of decision 1 goes, decided before the rule for apps the network part did not name, or with "Only
    /// Oblivious `DoH`" one of no owner to the network part's DNS address ([`Shared::ownerless_route`]); `None` for any other
    /// flow, which goes by [`Shared::route`].
    pub(super) fn lookup_route(
        &self,
        uid: Option<u32>,
        protocol: u8,
        destination: SocketAddr,
    ) -> Option<LookupRoute> {
        if !self.is_unnamed(uid, protocol, destination) {
            return self.ownerless_route(uid, protocol, destination);
        }
        // While every app is held, these are held too (decision 1; ADR 0047, decision 7).
        if self.tunnels.holds_every_app() {
            return Some(LookupRoute::Route(Route::Refused));
        }
        // Android's encrypted DNS, to the provider the user chose (decision 2).
        if !self.is_tunnel_dns(destination.ip()) {
            return Some(LookupRoute::Route(Route::Direct));
        }
        let tool = self.chains_any_app().then(|| self.chain()).flatten();
        // Through the default tunnel while it answers (decision 3, as ADR 0035's question 7 sends a flow of no app).
        if let Some(t) = self.tunnels.route_of(None) {
            if self.tunnels.answering(t) && !self.resolver.only_odoh() {
                return Some(LookupRoute::Tunnel(t));
            }
            return Some(LookupRoute::Encrypted(tool));
        }
        if tool.is_some() {
            return Some(LookupRoute::Encrypted(tool));
        }
        // Nothing routed: the direct way, as before (decision 5).
        Some(LookupRoute::Route(Route::Direct))
    }

    /// Where a flow to the network part's DNS address that Android names no owner for goes with "Only Oblivious `DoH`", where
    /// the default tunnel would take it ([`Shared::app_route`]): a lookup by the pairs, as Android's resolver's; anything else,
    /// DNS over TLS and QUIC among it, nowhere, so that Android's resolver asks on port 53. `None` where no tunnel would take it:
    /// it then goes as every flow of no owner, directly, through the tool once every flow is one (ADR 0066, decision 5), or
    /// nowhere.
    fn ownerless_route(
        &self,
        uid: Option<u32>,
        protocol: u8,
        destination: SocketAddr,
    ) -> Option<LookupRoute> {
        let taken = uid.is_none()
            && self.is_tunnel_dns(destination.ip())
            && self.resolver.only_odoh()
            && matches!(self.app_route(None), Route::Tunnel(_));
        if !taken {
            return None;
        }
        let lookup = destination.port() == 53 && matches!(protocol, UDP | TCP);
        if !lookup || self.tunnels.holds_every_app() {
            return Some(LookupRoute::Route(Route::Refused));
        }
        let tool = self.chains_any_app().then(|| self.chain()).flatten();
        Some(LookupRoute::Encrypted(tool))
    }

    /// Where a flow of lookups to the network part's DNS address goes: decision 1's way for Android's resolver's, else
    /// its app's route.
    pub(super) fn lookups_route(
        &self,
        uid: Option<u32>,
        protocol: u8,
        destination: SocketAddr,
    ) -> LookupRoute {
        self.lookup_route(uid, protocol, destination)
            .unwrap_or_else(|| LookupRoute::Route(self.route(uid, destination)))
    }

    /// A flow of lookups of `uid` to the network part's DNS address opened: noted by whose it is (decision 8). A lookup
    /// Android names no app for counts as the resolver's; one it names, as an app's; one it cannot name, as neither.
    pub(super) fn lookup_asked(&self, uid: Option<u32>) {
        let at = |counter: &AtomicU64| {
            let now = u64::try_from(self.clock.since_boot().as_millis()).unwrap_or(u64::MAX);
            counter.store(now.max(1), Ordering::Relaxed);
        };
        match uid {
            Some(AID_DNS) => at(&self.askers.resolver),
            Some(_) => at(&self.askers.apps),
            None => {}
        }
        // Option B's prototype counts apps' own lookups, which stay option A's, and keeps their UIDs
        // (engine/standins_b.rs).
        #[cfg(feature = "standins-b")]
        if let Some(uid) = uid.filter(|&uid| uid != AID_DNS) {
            self.standins_b.note_asker(uid);
        }
    }

    /// Whether in the last minute lookups to the network part's DNS address came from Android's resolver's UID alone, as
    /// on a phone whose resolver names no app (decision 8).
    pub(super) fn only_resolver_asks(&self) -> bool {
        let now = self.clock.since_boot();
        let within = |counter: &AtomicU64| {
            let at = counter.load(Ordering::Relaxed);
            at != 0 && now.saturating_sub(Duration::from_millis(at)) < ASKERS_WINDOW
        };
        within(&self.askers.resolver) && !within(&self.askers.apps)
    }

    /// A flow of `uid` to `destination` begins, named `name` by DNS, while a chain is on: the chained tool's own flow may
    /// teach the name to decision 4's third rung ([`Shared::tool_named`]); any other flow's name is never the tool's.
    /// Without a chain it costs one look at the chain.
    pub(super) fn tool_flow_named(&self, uid: Option<u32>, destination: SocketAddr, name: &str) {
        let Some(tool) = self.chain().map(|chain| chain.tool) else {
            return;
        };
        if uid == Some(tool) {
            self.tool_named(tool, destination, name);
        } else {
            lock(&self.tool_names).named_another(name);
        }
    }

    /// Option B's prototype (`engine/standins_b.rs`, step 7): a flow of `uid` begins to a stand-in the map holds with B's
    /// mark for `name`, while a chain is on. Any app's flow but the chained tool's names it, so that it is never the
    /// tool's from then on, as [`Shared::tool_flow_named`] does for a flow named by DNS. The tool's own teaches nothing
    /// here: only where B dials it, once option A's way gave the name an address ([`Shared::tool_dialled_b`]).
    #[cfg(feature = "standins-b")]
    pub(super) fn b_flow_named(&self, uid: Option<u32>, name: &str) {
        let Some(tool) = self.chain().map(|chain| chain.tool) else {
            return;
        };
        if uid != Some(tool) {
            lock(&self.tool_names).named_another(name);
        }
    }

    /// Option B's prototype (`engine/standins_b.rs`, step 7): the app `uid`'s TCP or UDP flow to `destination`, a stand-in
    /// the map holds with B's mark for `name`, goes directly, and option A's way gave the name addresses for it. The
    /// chained tool's own then teaches the name to decision 4's third rung as its flow to those addresses would under A
    /// ([`Shared::tool_named`]), so that A's plain rule holds under B; a flow to a stand-in otherwise returns before the
    /// names are read ([`Shared::begin`]). Not where A's way gave nothing (B's `fetch off` gives a stand-in before any
    /// answer): A's tool would have had no address to connect to, and a name learned so would go in plain where A never
    /// sends it.
    #[cfg(feature = "standins-b")]
    pub(super) fn tool_dialled_b(&self, uid: Option<u32>, destination: SocketAddr, name: &str) {
        if let Some(tool) = self.chain().map(|chain| chain.tool)
            && uid == Some(tool)
        {
            self.tool_named(tool, destination, name);
        }
    }

    /// The tool's flow to `destination` named `name` teaches it, only where nothing else can have chosen it (the review
    /// of 2026-12-09, critical 1):
    /// - the flow goes directly, and is not one the tool opened for a chained app's request, by the address or the name
    ///   the chain asked it for in the last ten seconds ([`Carried`], R10): a tool's direct rules (a country's sites, the
    ///   local network) carry chained apps' flows from its own UID;
    /// - the name is the only one Android's resolver's answers still give the address, none given before it still held,
    ///   so that an address shared by many names (a CDN in front of the tool's server) or one another app's zone points
    ///   at teaches nothing, and the answer went to the tool's own lookup; or, on a phone whose resolver names no app
    ///   (Android 10: every lookup its own UID's), to the resolver's;
    /// - it never named another UID's flow in this run.
    ///
    /// A tool that connects by an address it never looked up teaches nothing, and on Android 10 an app that points a
    /// zone of its own at the tool's server address, which no other name holds, could still have its name learned: it
    /// then goes in plain only when the encrypted ways and the tool give no answer, outside strict. Out of line: only the
    /// tool's flows reach it.
    #[cold]
    #[inline(never)]
    fn tool_named(&self, tool: u32, destination: SocketAddr, name: &str) {
        if !matches!(self.app_route(Some(tool)), Route::Direct) {
            return;
        }
        let since_boot = self.clock.since_boot();
        let carried = {
            let carried = lock(&self.carried);
            carried.holds(
                Carried::key(Some(destination.ip()), "", destination.port()),
                since_boot,
            ) || carried.holds(Carried::key(None, name, destination.port()), since_boot)
        };
        if carried {
            return;
        }
        // Option B's prototype (engine/standins_b.rs, steps 7 and 8): a stand-in the map holds with B's mark stands for
        // one name alone, so no address shared by many names can name it, and it teaches where the answers below would:
        // given to the tool's own lookup (`forced-all`, where the phone's resolver names apps), or to one Android names no
        // app for, on a phone whose resolver names none. One given only to another app's own lookup, whose zone may point
        // at the tool's server, teaches nothing, as that app's answer teaches nothing under A.
        #[cfg(feature = "standins-b")]
        if is_stand_in(destination.ip()) {
            let given = lock(&self.stand_ins).given(destination.ip());
            if given.tool == Some(tool) || (given.unnamed && self.only_resolver_asks()) {
                lock(&self.tool_names).note(name);
            }
            return;
        }
        let only_resolver = self.only_resolver_asks();
        let now = Instant::now();
        let sole = {
            let names = lock(&self.names);
            names
                .sole(destination.ip(), tool, now)
                .or_else(|| {
                    only_resolver
                        .then(|| names.sole(destination.ip(), AID_DNS, now))
                        .flatten()
                })
                .map(compared)
        };
        if sole == Some(compared(name)) {
            lock(&self.tool_names).note(name);
        }
    }

    /// The chained tool's flows open now, named by DNS, teach their names as their beginnings would have, when the chain
    /// is set with a new tool (the review's minor 7): its server connection made before the chain was set.
    pub(super) fn seed_tool_names(&self, tool: u32) {
        let named: Vec<(SocketAddr, String)> = lock(&self.live)
            .values()
            .filter(|live| live.flow.uid == Some(tool) && live.flow.named_by == super::NamedBy::Dns)
            .filter_map(|live| {
                live.flow
                    .name
                    .clone()
                    .map(|name| (live.flow.destination, name))
            })
            .collect();
        for (destination, name) in named {
            self.tool_named(tool, destination, &name);
        }
    }

    /// Whether a lookup of `uid` is noted for [`crate::names::Names::sole`], which the tool's names are learned by:
    /// Android's resolver's, and a circumvention tool's, the chained one or one handed, so that a tool chained later
    /// learns from its lookups before it.
    pub(super) fn notes_asker(&self, uid: u32) -> bool {
        uid == AID_DNS || self.is_tool(Some(uid))
    }

    /// Whether the tool's own flows connected to `name` in this run.
    pub(super) fn tool_connected_to(&self, name: &str) -> bool {
        lock(&self.tool_names).holds(name)
    }

    /// The lines decision 8 and the checks read, after the resolver's (`Engine::dns_status`): `unnamed-only 0|1`.
    pub(super) fn unnamed_status(&self) -> String {
        format!("unnamed-only {}\n", u8::from(self.only_resolver_asks()))
    }
}

#[cfg(test)]
impl Shared {
    /// The tests' way to a name of the tool's.
    pub(super) fn tool_name_for_tests(&self, name: &str) {
        lock(&self.tool_names).note(name);
    }
}

#[cfg(test)]
mod tests {
    use super::super::chain::Route;
    use super::super::tests::shared;
    use super::super::tunnels::tests::configured;
    use super::super::{Chain, TunnelSetting};
    use super::*;
    use crate::engine::clock::ManualClock;
    use std::collections::HashSet;
    use std::net::IpAddr;

    const APP: u32 = 10_123;
    const OTHER: u32 = 10_124;
    const TOOL: u32 = 10_200;

    fn dns(shared: &Shared, port: u16) -> SocketAddr {
        SocketAddr::new(IpAddr::V4(shared.addresses.dns4), port)
    }

    fn provider() -> SocketAddr {
        SocketAddr::from(([9, 9, 9, 9], DOT))
    }

    fn chain(apps: Option<&[u32]>) -> Chain {
        Chain {
            proxy: SocketAddr::from(([127, 0, 0, 1], 9)),
            credentials: None,
            tool: TOOL,
            apps: apps.map(|apps| apps.iter().copied().collect()),
            udp: true,
            log_destinations: false,
        }
    }

    /// The network part's hand-over while it routes some app: every installed app named, as Kotlin hands them.
    fn known() -> Arc<HashSet<u32>> {
        Arc::new([APP, OTHER, TOOL, 1_000].into_iter().collect())
    }

    fn tunnelled(shared: &Shared, held: bool) {
        shared.tunnels.set(&TunnelSetting {
            tunnels: vec![configured(1, "0.0.0.0/0, ::/0", false)],
            routes: [(APP, 1)].into_iter().collect(),
            known: Some(known()),
            held,
            ..TunnelSetting::default()
        });
    }

    fn is_encrypted(route: Option<LookupRoute>, tool: bool) -> bool {
        matches!(route, Some(LookupRoute::Encrypted(chain)) if chain.is_some() == tool)
    }

    fn is_route(route: Option<LookupRoute>, wanted: &str) -> bool {
        matches!(
            (route, wanted),
            (Some(LookupRoute::Route(Route::Direct)), "direct")
                | (Some(LookupRoute::Route(Route::Refused)), "refused")
                | (Some(LookupRoute::Tunnel(1)), "tunnel")
        )
    }

    /// Decision 1: only Android's resolver's lookups to the network part's DNS address on port 53, over UDP or TCP, and
    /// its DNS over TLS, or root's, to port 853 elsewhere; an app's own UID keeps its route.
    #[test]
    fn only_the_resolvers_flows_are_decided_here() {
        let shared = shared();
        assert!(shared.is_unnamed(Some(AID_DNS), UDP, dns(&shared, 53)));
        assert!(shared.is_unnamed(Some(AID_DNS), TCP, dns(&shared, 53)));
        assert!(
            !shared.is_unnamed(Some(AID_DNS), UDP, dns(&shared, 853)),
            "DNS over QUIC"
        );
        assert!(
            !shared.is_unnamed(Some(AID_DNS), TCP, dns(&shared, 853)),
            "port 853 of the network part's own address"
        );
        assert!(
            !shared.is_unnamed(Some(ROOT), UDP, dns(&shared, 53)),
            "root's lookup to the DNS address"
        );
        assert!(shared.is_unnamed(Some(AID_DNS), TCP, provider()));
        assert!(shared.is_unnamed(Some(ROOT), TCP, provider()));
        assert!(!shared.is_unnamed(Some(AID_DNS), UDP, provider()));
        assert!(
            !shared.is_unnamed(Some(APP), TCP, provider()),
            "an app's own DNS over TLS"
        );
        assert!(
            !shared.is_unnamed(Some(APP), UDP, dns(&shared, 53)),
            "an app's own lookup"
        );
        assert!(
            !shared.is_unnamed(None, UDP, dns(&shared, 53)),
            "a lookup of no owner"
        );
        let tun = SocketAddr::new(IpAddr::V4(shared.addresses.tun4), DOT);
        assert!(!shared.is_unnamed(Some(AID_DNS), TCP, tun));
        // Android's DNS over HTTPS (Android 13 and later): TCP, or QUIC on UDP, to port 443, of the resolver's UID alone.
        let doh = SocketAddr::from(([8, 8, 8, 8], DOH));
        assert!(shared.is_unnamed(Some(AID_DNS), TCP, doh));
        assert!(shared.is_unnamed(Some(AID_DNS), UDP, doh));
        assert!(
            !shared.is_unnamed(Some(AID_DNS), UDP, provider()),
            "UDP to 853"
        );
        assert!(!shared.is_unnamed(Some(ROOT), TCP, doh), "root's 443");
        assert!(!shared.is_unnamed(Some(ROOT), UDP, doh));
        assert!(!shared.is_unnamed(Some(APP), UDP, doh), "an app's own QUIC");
        assert!(!shared.is_unnamed(Some(AID_DNS), TCP, SocketAddr::from(([8, 8, 8, 8], 80))));
        assert!(
            !shared.is_unnamed(Some(AID_DNS), TCP, dns(&shared, DOH)),
            "443 of the network part's DNS address"
        );
        assert!(!shared.is_unnamed(Some(AID_DNS), UDP, dns(&shared, DOH)));
        let tun = SocketAddr::new(IpAddr::V4(shared.addresses.tun4), DOH);
        assert!(!shared.is_unnamed(Some(AID_DNS), UDP, tun));
        // Minor 5: never to a stand-in, which only the tool reaches.
        let stand_in = SocketAddr::from(([198, 18, 0, 7], DOT));
        assert!(!shared.is_unnamed(Some(AID_DNS), TCP, stand_in));
        assert!(!shared.is_unnamed(Some(ROOT), TCP, stand_in));
        assert!(!shared.is_unnamed(Some(AID_DNS), UDP, SocketAddr::from(([198, 18, 0, 7], DOH))));
    }

    /// Decision 2, as the coordinator extended it on 2026-12-09: Android's DNS over HTTPS, TCP or QUIC to port 443, goes
    /// directly while apps are routed, a tunnel's or the tool's, also with a chain of every app; the rule for apps the
    /// network part was not told of would refuse it; it is held while every app is held, and so is its UDP mapping.
    #[test]
    fn androids_dns_over_https_goes_directly_while_apps_are_routed() {
        let shared = shared();
        let doh = SocketAddr::from(([8, 8, 8, 8], DOH));
        tunnelled(&shared, false);
        for protocol in [TCP, UDP] {
            assert!(is_route(
                shared.lookup_route(Some(AID_DNS), protocol, doh),
                "direct"
            ));
        }
        assert!(
            matches!(shared.route(Some(AID_DNS), doh), Route::Refused),
            "the rule for apps not told of"
        );
        assert!(matches!(
            shared.resolver_mapping_route([doh].into_iter()),
            Route::Direct
        ));
        // Minor 6: a mapping of the resolver's to anything else is refused, as the rule for apps not told of has it.
        let other = SocketAddr::from(([8, 8, 8, 8], 5_353));
        assert!(matches!(
            shared.resolver_mapping_route([doh, other].into_iter()),
            Route::Refused
        ));
        *lock(&shared.chain) = Some(Arc::new(chain(None)));
        for protocol in [TCP, UDP] {
            assert!(
                is_route(shared.lookup_route(Some(AID_DNS), protocol, doh), "direct"),
                "a chain of every app"
            );
        }
        assert!(
            shared.lookup_route(Some(ROOT), UDP, doh).is_none(),
            "root's QUIC is no flow of these"
        );
        tunnelled(&shared, true);
        for protocol in [TCP, UDP] {
            assert!(is_route(
                shared.lookup_route(Some(AID_DNS), protocol, doh),
                "refused"
            ));
        }
        assert!(matches!(
            shared.resolver_mapping_route([doh].into_iter()),
            Route::Refused
        ));
    }

    /// Decisions 1 and 3: with the network part's known apps set, a lookup of the resolver goes through the default tunnel
    /// before the rule for apps it was not told of, which refuses it; while that tunnel does not answer, or its
    /// configuration is not set, by decision 4's way; an app's own UID keeps its route; and while every app is held, it is
    /// held.
    #[test]
    fn a_lookup_goes_through_the_default_tunnel_while_a_tunnel_carries_an_app() {
        let shared = shared();
        tunnelled(&shared, false);
        assert!(
            matches!(shared.app_route(Some(AID_DNS)), Route::Refused),
            "the rule for apps not told of"
        );
        assert!(is_route(
            shared.lookup_route(Some(AID_DNS), UDP, dns(&shared, 53)),
            "tunnel"
        ));
        assert!(is_route(
            shared.lookup_route(Some(AID_DNS), TCP, dns(&shared, 53)),
            "tunnel"
        ));
        assert!(matches!(
            shared.lookups_route(Some(APP), UDP, dns(&shared, 53)),
            LookupRoute::Route(Route::Tunnel(1))
        ));
        assert!(matches!(
            shared.lookups_route(Some(OTHER), UDP, dns(&shared, 53)),
            LookupRoute::Route(Route::Direct)
        ));
        // Android's DNS over TLS goes directly, while apps are routed (decision 2).
        assert!(is_route(
            shared.lookup_route(Some(AID_DNS), TCP, provider()),
            "direct"
        ));
        assert!(is_route(
            shared.lookup_route(Some(ROOT), TCP, provider()),
            "direct"
        ));
        assert!(
            matches!(shared.route(Some(ROOT), provider()), Route::Refused),
            "the rule refuses root otherwise"
        );
        // The default tunnel's server does not answer: two handshakes went unanswered.
        shared.tunnels.unanswered_for_tests(1, 2);
        assert!(is_encrypted(
            shared.lookup_route(Some(AID_DNS), UDP, dns(&shared, 53)),
            false
        ));
        shared.tunnels.unanswered_for_tests(1, 0);
        assert!(is_route(
            shared.lookup_route(Some(AID_DNS), UDP, dns(&shared, 53)),
            "tunnel"
        ));
        // No configuration set for the route: decision 4's way, through the tool when a chain carries apps.
        shared.tunnels.set(&TunnelSetting {
            routes: [(APP, 1)].into_iter().collect(),
            known: Some(known()),
            ..TunnelSetting::default()
        });
        assert!(is_encrypted(
            shared.lookup_route(Some(AID_DNS), UDP, dns(&shared, 53)),
            false
        ));
        *lock(&shared.chain) = Some(Arc::new(chain(Some(&[OTHER]))));
        assert!(is_encrypted(
            shared.lookup_route(Some(AID_DNS), UDP, dns(&shared, 53)),
            true
        ));
        // Every app held: held too, Android's DNS over TLS included.
        tunnelled(&shared, true);
        assert!(is_route(
            shared.lookup_route(Some(AID_DNS), UDP, dns(&shared, 53)),
            "refused"
        ));
        assert!(is_route(
            shared.lookup_route(Some(AID_DNS), TCP, provider()),
            "refused"
        ));
    }

    /// Decision 4: while the chain carries an app, a lookup of the resolver goes by the encrypted ways and the tool, with
    /// a chain of every app too, and never as the chain's own (stand-ins); decision 5: with no app routed, as before,
    /// also with the network part's known apps set for a chain of no app.
    #[test]
    fn a_lookup_goes_the_encrypted_way_while_the_chain_carries_an_app() {
        let shared = shared();
        shared.tunnels.set(&TunnelSetting {
            known: Some(known()),
            ..TunnelSetting::default()
        });
        assert!(is_route(
            shared.lookup_route(Some(AID_DNS), UDP, dns(&shared, 53)),
            "direct"
        ));
        *lock(&shared.chain) = Some(Arc::new(chain(Some(&[]))));
        assert!(
            is_route(
                shared.lookup_route(Some(AID_DNS), UDP, dns(&shared, 53)),
                "direct"
            ),
            "a chain of no app"
        );
        *lock(&shared.chain) = Some(Arc::new(chain(Some(&[APP]))));
        assert!(is_encrypted(
            shared.lookup_route(Some(AID_DNS), UDP, dns(&shared, 53)),
            true
        ));
        assert!(matches!(
            shared.lookups_route(Some(APP), UDP, dns(&shared, 53)),
            LookupRoute::Route(Route::Tool(_))
        ));
        *lock(&shared.chain) = Some(Arc::new(chain(None)));
        assert!(matches!(
            shared.route(Some(AID_DNS), dns(&shared, 53)),
            Route::Refused | Route::Tool(_)
        ));
        assert!(
            is_encrypted(
                shared.lookup_route(Some(AID_DNS), UDP, dns(&shared, 53)),
                true
            ),
            "a chain of every app"
        );
        assert!(is_encrypted(
            shared.lookup_route(Some(AID_DNS), TCP, dns(&shared, 53)),
            true
        ));
        assert!(is_route(
            shared.lookup_route(Some(AID_DNS), TCP, provider()),
            "direct"
        ));
        // Nothing routed, nothing known: as before.
        *lock(&shared.chain) = None;
        shared.tunnels.set(&TunnelSetting::default());
        assert!(is_route(
            shared.lookup_route(Some(AID_DNS), UDP, dns(&shared, 53)),
            "direct"
        ));
        assert!(matches!(
            shared.route(Some(AID_DNS), dns(&shared, 53)),
            Route::Direct
        ));
    }

    /// "Only Oblivious `DoH`" while a tunnel carries an app: a lookup of Android's resolver, and one of no owner at all, over
    /// UDP and TCP, goes by the pairs, whether the tunnel answers or not, with the tool beside it where one carries apps;
    /// `DNS` over `TLS` of no owner to the network part's own address nowhere. An app's own lookups, and every other flow of no
    /// owner, go on as without it; so does all where no tunnel would take them, and nothing goes while every app is held.
    #[test]
    fn with_only_odoh_no_lookup_of_no_app_goes_through_a_tunnel() {
        let shared = shared();
        tunnelled(&shared, false);
        let only = |on: bool| {
            let catalogue = crate::catalogue::tests::shipped();
            let setting = format!("only-odoh {}", u8::from(on));
            let config = super::super::DnsConfig::read(catalogue, &setting);
            shared.set_dns(Some(Arc::new(config)));
        };
        let lookup = |uid: Option<u32>, protocol: u8, port: u16| {
            shared.lookups_route(uid, protocol, dns(&shared, port))
        };
        let through = |route: LookupRoute| {
            matches!(
                route,
                LookupRoute::Tunnel(1) | LookupRoute::Route(Route::Tunnel(1))
            )
        };
        let refused = |route: LookupRoute| matches!(route, LookupRoute::Route(Route::Refused));
        let nobodys = [None, Some(AID_DNS)];
        only(false);
        for uid in nobodys {
            assert!(through(lookup(uid, UDP, 53)) && through(lookup(uid, TCP, 53)));
        }
        assert!(through(lookup(None, TCP, DOT)));
        only(true);
        for tool in [false, true] {
            *lock(&shared.chain) = tool.then(|| Arc::new(chain(Some(&[OTHER]))));
            for (uid, protocol) in nobodys.into_iter().flat_map(|u| [(u, UDP), (u, TCP)]) {
                assert!(is_encrypted(Some(lookup(uid, protocol, 53)), tool));
                // As a connection's way is asked, which reads no route but this first.
                let route = shared.lookup_route(uid, protocol, dns(&shared, 53));
                assert!(is_encrypted(route, tool));
            }
            assert!(refused(lookup(None, TCP, DOT)) && refused(lookup(None, UDP, DOT)));
            assert!(through(lookup(Some(APP), UDP, 53)), "the app's own");
            let server = SocketAddr::from(([192, 0, 2, 7], 443));
            assert!(matches!(
                shared.lookups_route(None, TCP, server),
                LookupRoute::Route(Route::Tunnel(1))
            ));
        }
        // After ADR 0066's stop, a tool and a configuration both in use: nowhere, as before.
        *lock(&shared.chain) = Some(Arc::new(chain(Some(&[
            OTHER,
            super::super::blocks::UNNAMED,
        ]))));
        assert!(refused(lookup(None, UDP, 53)));
        // With the tool alone every flow of no owner goes through it, the tool left out of the tunnel (decision 5 there).
        shared.tunnels.set(&TunnelSetting::default());
        assert!(matches!(
            lookup(None, UDP, 53),
            LookupRoute::Route(Route::Tool(_))
        ));
        *lock(&shared.chain) = None;
        assert!(matches!(
            lookup(None, UDP, 53),
            LookupRoute::Route(Route::Direct)
        ));
        tunnelled(&shared, true);
        for uid in nobodys {
            assert!(refused(lookup(uid, UDP, 53)) && refused(lookup(uid, TCP, 53)));
        }
    }

    /// Decision 8: the resolver's lookups alone in the last minute say so; an app's lookup in it, or none, does not.
    #[test]
    fn the_screen_knows_when_only_the_resolver_asked_in_the_last_minute() {
        let clock = ManualClock::at(1_794_873_600_000);
        let mut shared = shared();
        shared.clock = clock.clone();
        assert!(!shared.only_resolver_asks(), "no lookup yet");
        shared.lookup_asked(Some(AID_DNS));
        assert!(shared.only_resolver_asks());
        shared.lookup_asked(None);
        assert!(
            shared.only_resolver_asks(),
            "a lookup of no owner names no app"
        );
        shared.lookup_asked(Some(APP));
        assert!(!shared.only_resolver_asks());
        clock.pass(61_000);
        assert!(!shared.only_resolver_asks(), "nothing in the last minute");
        shared.lookup_asked(Some(AID_DNS));
        assert!(
            shared.only_resolver_asks(),
            "the app's lookup is past the minute"
        );
        assert_eq!(shared.unnamed_status(), "unnamed-only 1\n");
    }

    /// An answer of Android's resolver giving `name` the address `at`, as the engine passes it to the lookup of `asker`:
    /// learned for every app's flows, and its asker noted where it is the tool or the resolver itself.
    fn answered(shared: &Shared, asker: u32, name: &str, at: [u8; 4]) {
        let mut answer = vec![0, 0, 0x81, 0x80, 0, 1, 0, 1, 0, 0, 0, 0];
        for label in name.split('.') {
            answer.push(u8::try_from(label.len()).unwrap_or(0));
            answer.extend_from_slice(label.as_bytes());
        }
        answer.push(0);
        answer.extend_from_slice(&[0, 1, 0, 1, 0xc0, 12, 0, 1, 0, 1, 0, 0, 0, 60, 0, 4]);
        answer.extend_from_slice(&at);
        shared.learn(&answer, None);
        shared.passed(Some(asker), &answer);
    }

    /// A flow of `uid` to `at`, port 443, begins, named by DNS as the engine names it.
    fn connects(shared: &Shared, uid: u32, at: [u8; 4]) {
        let destination = SocketAddr::from((at, 443));
        let begun = shared.begin(destination, Some(uid));
        assert_eq!(
            begun.named_by,
            super::super::NamedBy::Dns,
            "a flow named by DNS"
        );
    }

    /// Decision 4's third rung learns the chained tool's own server name from its direct flow to the address its own
    /// lookup was given (the review of 2026-12-09, critical 1): never without a chain, nor a tunnelled tool's; within a
    /// bound.
    #[test]
    fn the_tool_teaches_its_own_server_name() {
        let shared = shared();
        answered(&shared, TOOL, "vpn.tool.example", [192, 0, 2, 10]);
        connects(&shared, TOOL, [192, 0, 2, 10]);
        assert!(!shared.tool_connected_to("vpn.tool.example"), "no chain");
        *lock(&shared.chain) = Some(Arc::new(chain(Some(&[APP]))));
        answered(&shared, TOOL, "vpn.tool.example", [192, 0, 2, 10]);
        connects(&shared, TOOL, [192, 0, 2, 10]);
        assert!(shared.tool_connected_to("vpn.tool.example"));
        assert!(shared.tool_connected_to("VPN.tool.example."));
        for n in 0..TOOL_NAMES {
            shared.tool_name_for_tests(&format!("n{n}.example"));
        }
        assert!(
            !shared.tool_connected_to("vpn.tool.example"),
            "the oldest let go past the bound"
        );
        assert_eq!(lock(&shared.tool_names).len(), TOOL_NAMES);
        lock(&shared.tool_names).clear();
        // On Android 10 the tool's lookup is the resolver's own: it teaches there, where the resolver alone asks.
        shared.lookup_asked(Some(AID_DNS));
        answered(&shared, AID_DNS, "ten.tool.example", [192, 0, 2, 11]);
        connects(&shared, TOOL, [192, 0, 2, 11]);
        assert!(shared.tool_connected_to("ten.tool.example"));
        // Where apps' lookups carry their own UIDs, the resolver's answer teaches nothing.
        shared.lookup_asked(Some(APP));
        answered(&shared, AID_DNS, "eleven.tool.example", [192, 0, 2, 12]);
        connects(&shared, TOOL, [192, 0, 2, 12]);
        assert!(!shared.tool_connected_to("eleven.tool.example"));
        // A tool sent through a tunnel does not go directly: its names teach nothing.
        shared.tunnels.set(&TunnelSetting {
            tunnels: vec![configured(1, "0.0.0.0/0", false)],
            routes: [(TOOL, 1)].into_iter().collect(),
            ..TunnelSetting::default()
        });
        answered(&shared, TOOL, "tunnelled.example", [192, 0, 2, 13]);
        connects(&shared, TOOL, [192, 0, 2, 13]);
        assert!(!shared.tool_connected_to("tunnelled.example"));
    }

    /// Critical 1 (a): an address shared by many names, a CDN in front of the tool's server, teaches none of them, though
    /// the tool's own lookup gave it last.
    #[test]
    fn a_shared_address_teaches_nothing() {
        let shared = shared();
        *lock(&shared.chain) = Some(Arc::new(chain(Some(&[APP]))));
        answered(&shared, OTHER, "site.example", [192, 0, 2, 20]);
        answered(&shared, TOOL, "front.tool.example", [192, 0, 2, 20]);
        connects(&shared, TOOL, [192, 0, 2, 20]);
        assert!(!shared.tool_connected_to("front.tool.example"));
        assert!(!shared.tool_connected_to("site.example"));
    }

    /// Critical 1 (b): a flow the tool opens directly for a chained app, by its own routing rules (a country's sites, the
    /// local network), teaches nothing: tied to what the chain asked the tool for, or named by the chained app's own
    /// flow first; and a name learned before goes once another app's flow is named by it. On Android 10, where the
    /// chained app's lookup is the resolver's, as the tool's own.
    #[test]
    fn a_direct_flow_the_tool_makes_for_a_chained_app_teaches_nothing() {
        let shared = shared();
        *lock(&shared.chain) = Some(Arc::new(chain(Some(&[APP]))));
        shared.lookup_asked(Some(AID_DNS));
        // The chained app's connection asks the tool for the address, which the tool reaches directly.
        answered(&shared, AID_DNS, "local-site.example", [192, 0, 2, 30]);
        assert!(
            shared
                .tool_target(Some(APP), SocketAddr::from(([192, 0, 2, 30], 443)))
                .is_some()
        );
        connects(&shared, TOOL, [192, 0, 2, 30]);
        assert!(
            !shared.tool_connected_to("local-site.example"),
            "tied to what the chain asked"
        );
        // The chained app's own flow named first, the chain's request older than its window.
        answered(&shared, AID_DNS, "other-site.example", [192, 0, 2, 31]);
        connects(&shared, APP, [192, 0, 2, 31]);
        connects(&shared, TOOL, [192, 0, 2, 31]);
        assert!(
            !shared.tool_connected_to("other-site.example"),
            "it named a chained app's flow"
        );
        // Learned, then another app's flow is named by it: no longer the tool's.
        answered(&shared, AID_DNS, "later.example", [192, 0, 2, 32]);
        connects(&shared, TOOL, [192, 0, 2, 32]);
        assert!(shared.tool_connected_to("later.example"));
        connects(&shared, OTHER, [192, 0, 2, 32]);
        assert!(
            !shared.tool_connected_to("later.example"),
            "dropped once another app's flow is named by it"
        );
        connects(&shared, TOOL, [192, 0, 2, 32]);
        assert!(
            !shared.tool_connected_to("later.example"),
            "never learned again"
        );
    }

    /// Critical 1 (c): a name another app chose for the tool's server address, a zone of its own pointed at it, teaches
    /// nothing: the tool's own name is still held for the address, or, where lookups carry their apps' UIDs, the answer
    /// went to that app, not to the tool.
    #[test]
    fn a_name_another_app_chose_for_the_tools_address_teaches_nothing() {
        let shared = shared();
        *lock(&shared.chain) = Some(Arc::new(chain(Some(&[APP]))));
        answered(&shared, TOOL, "vpn.tool.example", [192, 0, 2, 40]);
        answered(&shared, OTHER, "chosen.example", [192, 0, 2, 40]);
        connects(&shared, TOOL, [192, 0, 2, 40]);
        assert!(
            !shared.tool_connected_to("chosen.example"),
            "the tool's own name still held"
        );
        assert!(
            !shared.tool_connected_to("vpn.tool.example"),
            "nor the tool's, while another is the address's last"
        );
        // The tool connects by an address it never looked up: the other app's name alone teaches nothing either.
        answered(&shared, OTHER, "alone.example", [192, 0, 2, 41]);
        connects(&shared, TOOL, [192, 0, 2, 41]);
        assert!(!shared.tool_connected_to("alone.example"));
    }

    /// A platform for an engine of the tests' own, which runs no thread: every flow its own app's.
    struct Quiet;

    impl super::super::Platform for Quiet {
        fn owner(&self, _: u8, _: SocketAddr, _: SocketAddr) -> Option<u32> {
            None
        }
        fn protect(&self, _: std::os::fd::RawFd) -> bool {
            true
        }
        fn log(&self, _: &[u8]) {}
    }

    /// The names the tool's own flows connected to are this run's alone: kept in memory, let go when the chain goes off
    /// or its tool's UID changes, not when the same tool is reached another way, when ADR 0047's profile clears what the
    /// network part holds, and never handed to the next engine, which starts with none (nothing of them is written
    /// anywhere: the hand-over has no place for them).
    #[test]
    fn the_tools_names_go_with_the_chain_the_profiles_clear_and_the_engine() -> std::io::Result<()>
    {
        use super::super::{Addresses, Config, Engine, Limits};
        let engine = Engine {
            shared: Arc::new(super::super::tests::shared_with(Arc::new(Quiet))),
            stop: tokio::sync::watch::channel(false).0,
            network: tokio::sync::watch::channel(0).0,
            setups: tokio::sync::mpsc::unbounded_channel().0,
            thread: None,
        };
        let learned = |engine: &Engine| {
            answered(&engine.shared, TOOL, "vpn.tool.example", [192, 0, 2, 50]);
            connects(&engine.shared, TOOL, [192, 0, 2, 50]);
            engine.shared.tool_connected_to("vpn.tool.example")
        };
        // The tool's connection open before the chain is set teaches its name once the chain is (minor 7): a tool the
        // network part handed as one has its lookups noted before.
        engine.proxies(super::super::ProxySetting {
            tools: vec![TOOL],
            ..super::super::ProxySetting::default()
        });
        answered(&engine.shared, TOOL, "vpn.tool.example", [192, 0, 2, 50]);
        let open = super::super::Flow {
            destination: SocketAddr::from(([192, 0, 2, 50], 443)),
            name: Some("vpn.tool.example".to_owned()),
            named_by: super::super::NamedBy::Dns,
            ..super::super::activity::tests::flow(1, Some(TOOL))
        };
        assert!(
            engine.shared.record(open).is_some(),
            "the tool's flow is live"
        );
        engine.chain(Some(chain(Some(&[APP]))));
        assert!(
            engine.shared.tool_connected_to("vpn.tool.example"),
            "seeded from the tool's open flow"
        );
        assert!(learned(&engine));
        engine.chain(Some(chain(Some(&[APP, OTHER]))));
        assert!(
            engine.shared.tool_connected_to("vpn.tool.example"),
            "the same tool chained again keeps them"
        );
        // The held chain's port gives way to the tool's, or its password changes: the same tool's UID keeps them.
        engine.chain(Some(Chain {
            proxy: SocketAddr::from(([127, 0, 0, 1], 10_808)),
            credentials: None,
            ..chain(Some(&[APP]))
        }));
        assert!(
            engine.shared.tool_connected_to("vpn.tool.example"),
            "another port, the same tool"
        );
        engine.chain(Some(Chain {
            tool: TOOL + 1,
            ..chain(Some(&[APP]))
        }));
        assert!(
            !engine.shared.tool_connected_to("vpn.tool.example"),
            "another tool"
        );
        engine.chain(Some(chain(Some(&[APP]))));
        assert!(learned(&engine));
        engine.chain(None);
        assert!(
            !engine.shared.tool_connected_to("vpn.tool.example"),
            "the chain off"
        );
        engine.chain(Some(chain(Some(&[APP]))));
        assert!(learned(&engine));
        engine.shared.forget_names();
        assert!(
            !engine.shared.tool_connected_to("vpn.tool.example"),
            "the profile's clear"
        );
        assert!(learned(&engine));
        let handover = engine.hand_over();
        let (engine_end, _app) = std::os::unix::net::UnixDatagram::pair()?;
        engine_end.set_nonblocking(true)?;
        let config = Config {
            mtu: 1_500,
            keep_flows: 0,
            addresses: Addresses::COMMON,
            limits: Limits::default(),
        };
        let mut next = Engine::start_with(
            std::os::fd::OwnedFd::from(engine_end),
            config,
            Arc::new(Quiet),
            None,
            (Some(handover), None),
        )?;
        assert!(
            next.shared.chain().is_some(),
            "the chain crossed the hand-over"
        );
        assert!(
            !next.shared.tool_connected_to("vpn.tool.example"),
            "the names did not"
        );
        next.stop();
        Ok(())
    }

    /// Option B's prototype, step 7: the tool's connection to a B stand-in, open before the chain is set, teaches its name
    /// once the chain is, as its beginning would have (minor 7), where only Android's resolver asks; one to a stand-in of
    /// the chain alone teaches nothing.
    #[cfg(feature = "standins-b")]
    #[test]
    fn the_tools_open_flow_to_a_b_stand_in_teaches_once_the_chain_is_set() {
        let engine = super::super::Engine {
            shared: Arc::new(super::super::tests::shared_with(Arc::new(Quiet))),
            stop: tokio::sync::watch::channel(false).0,
            network: tokio::sync::watch::channel(0).0,
            setups: tokio::sync::mpsc::unbounded_channel().0,
            thread: None,
        };
        engine.shared.lookup_asked(Some(AID_DNS));
        for (n, name, b) in [(1, "vpn.tool.example", true), (2, "chained.example", false)] {
            let at = {
                let mut map = lock(&engine.shared.stand_ins);
                let chains = map.address(name);
                b.then(|| map.address_b(name)).flatten().unwrap_or(chains)
            };
            let open = super::super::Flow {
                destination: SocketAddr::from((at, 443)),
                name: Some(name.to_owned()),
                named_by: super::super::NamedBy::Dns,
                ..super::super::activity::tests::flow(n, Some(TOOL))
            };
            assert!(engine.shared.record(open).is_some(), "{name}: live");
        }
        engine.chain(Some(chain(Some(&[APP]))));
        assert!(engine.shared.tool_connected_to("vpn.tool.example"));
        assert!(!engine.shared.tool_connected_to("chained.example"));
    }
}
