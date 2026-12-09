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
//! - a lookup, while any app goes through a tunnel, goes through the default tunnel to its configuration's DNS server
//!   (decision 3), and while that tunnel does not answer, or no configuration is set, as below;
//! - while the chain sends any app through the tool, it goes by the network part's encrypted ways directly, then also
//!   through the tool, and last, outside strict, to the network's resolver in plain for a name the tool's own flows
//!   connected to in this run alone (decision 4, its rungs in [`super::resolver::answer_unnamed`]);
//! - else as before (decision 5).
//!
//! While every app is held (ADR 0047, decision 7, and the configurations' state that cannot be opened), they are held
//! too. The engine counts which UIDs asked the network part's DNS address in the last minute, for the screen's line on
//! a phone whose resolver names no app (decision 8).

use super::chain::{Chain, Route};
use super::{Shared, lock};
use crate::packet::{TCP, UDP};
use std::collections::VecDeque;
use std::net::SocketAddr;
use std::sync::Arc;
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::Duration;

/// Android's resolver's own UID (`AID_DNS`).
pub(super) const AID_DNS: u32 = 1051;

/// Root's UID, which owns Android's DNS over TLS on some versions.
const ROOT: u32 = 0;

/// DNS over TLS's port (RFC 7858).
const DOT: u16 = 853;

/// DNS over HTTPS's port (RFC 8484), over TCP or QUIC.
const DOH: u16 = 443;

/// How long a lookup from a UID counts for the screen's line (decision 8).
pub(super) const ASKERS_WINDOW: Duration = Duration::from_mins(1);

/// How many names the tool's own flows connected to are kept: a tool reaches a few servers, and more are let go oldest
/// first.
const TOOL_NAMES: usize = 64;

/// Where a lookup Android names no app for goes.
#[derive(Clone, Debug)]
pub(super) enum LookupRoute {
    /// By a route of the other flows: directly (decisions 2 and 5), through the default tunnel (decision 3), or
    /// nowhere while every app is held.
    Route(Route),
    /// By the network part's encrypted ways directly, then also through this tool's path, if one (decision 4).
    Encrypted(Option<Arc<Chain>>),
}

impl LookupRoute {
    /// Whether a flow that went `self`'s way may go on now that the way is `now`: the same kind, through the same tool
    /// reached the same way.
    pub(super) fn same_as(&self, now: &Self) -> bool {
        match (self, now) {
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

/// The names the tool's own flows connected to directly in this run, learned from the DNS answers that named their
/// addresses (decision 4's third rung, the maintainer's word of 2026-12-09, «بله، فقط نام ابزار»): in memory only, never
/// logged nor written, and let go when the chain goes off or its tool changes, when ADR 0047's profile clears what the
/// network part holds, and with the engine.
#[derive(Default)]
pub(super) struct ToolNames(VecDeque<String>);

impl ToolNames {
    /// Notes `name`, the newest.
    fn note(&mut self, name: &str) {
        let name = name.trim_end_matches('.').to_ascii_lowercase();
        if name.is_empty() {
            return;
        }
        self.0.retain(|kept| *kept != name);
        if self.0.len() == TOOL_NAMES {
            self.0.pop_front();
        }
        self.0.push_back(name);
    }

    fn holds(&self, name: &str) -> bool {
        let name = name.trim_end_matches('.');
        self.0.iter().any(|kept| kept.eq_ignore_ascii_case(name))
    }

    pub(super) fn clear(&mut self) {
        self.0.clear();
    }

    #[cfg(test)]
    pub(super) fn len(&self) -> usize {
        self.0.len()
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
        let elsewhere = || !super::tunnels::own_address(self, destination.ip());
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

    /// The way of a UDP mapping of Android's resolver's own UID, which only its DNS over HTTPS on QUIC opens (decision
    /// 2): directly, or nowhere while every app is held. A mapping asks it again when the chain or the tunnels are set
    /// anew, as an app's mapping asks its app's route.
    pub(super) fn resolver_mapping_route(&self) -> Route {
        if self.tunnels.holds_every_app() {
            Route::Refused
        } else {
            Route::Direct
        }
    }

    /// Where a flow of decision 1 goes, decided before the rule for apps the network part did not name; `None` for any
    /// other flow, which goes by [`Shared::route`].
    pub(super) fn lookup_route(
        &self,
        uid: Option<u32>,
        protocol: u8,
        destination: SocketAddr,
    ) -> Option<LookupRoute> {
        if !self.is_unnamed(uid, protocol, destination) {
            return None;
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
            if self.tunnels.answering(t) {
                return Some(LookupRoute::Route(Route::Tunnel(t)));
            }
            return Some(LookupRoute::Encrypted(tool));
        }
        if tool.is_some() {
            return Some(LookupRoute::Encrypted(tool));
        }
        // Nothing routed: the direct way, as before (decision 5).
        Some(LookupRoute::Route(Route::Direct))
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

    /// A flow of the app `uid` begins, named `name` by DNS: the chained tool's own flow that goes directly notes the name
    /// for decision 4's third rung. Every other app's costs one look at the chain.
    pub(super) fn tool_flow_named(&self, uid: u32, name: &str) {
        if self.chain().is_some_and(|chain| chain.tool == uid) {
            self.tool_named(uid, name);
        }
    }

    /// The tool's flow named `name`, if it goes directly. Out of line: only the tool's flows reach it.
    #[cold]
    #[inline(never)]
    fn tool_named(&self, uid: u32, name: &str) {
        if matches!(self.app_route(Some(uid)), Route::Direct) {
            lock(&self.tool_names).note(name);
        }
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
                | (Some(LookupRoute::Route(Route::Tunnel(1))), "tunnel")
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
        assert!(matches!(shared.resolver_mapping_route(), Route::Direct));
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
        assert!(matches!(shared.resolver_mapping_route(), Route::Refused));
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

    /// Decision 4's third rung learns only the chained tool's own names, from its flows that go directly; another app's
    /// and a tunnelled tool's teach nothing, and the names go with the chain and with the profile's clear.
    #[test]
    fn only_the_tools_direct_flows_teach_names_within_a_bound() {
        let shared = shared();
        shared.tool_flow_named(TOOL, "server.example.");
        assert!(!shared.tool_connected_to("server.example"), "no chain");
        *lock(&shared.chain) = Some(Arc::new(chain(Some(&[APP]))));
        shared.tool_flow_named(APP, "app.example");
        shared.tool_flow_named(TOOL, "Server.Example.");
        assert!(shared.tool_connected_to("server.example"));
        assert!(shared.tool_connected_to("SERVER.example."));
        assert!(
            !shared.tool_connected_to("app.example"),
            "a chained app's name"
        );
        for n in 0..TOOL_NAMES {
            shared.tool_flow_named(TOOL, &format!("n{n}.example"));
        }
        assert!(
            !shared.tool_connected_to("server.example"),
            "the oldest let go past the bound"
        );
        assert_eq!(lock(&shared.tool_names).len(), TOOL_NAMES);
        lock(&shared.tool_names).clear();
        // A tool sent through a tunnel does not go directly: its names teach nothing.
        shared.tunnels.set(&TunnelSetting {
            tunnels: vec![configured(1, "0.0.0.0/0", false)],
            routes: [(TOOL, 1)].into_iter().collect(),
            ..TunnelSetting::default()
        });
        shared.tool_flow_named(TOOL, "tunnelled.example");
        assert!(!shared.tool_connected_to("tunnelled.example"));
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
    /// or its tool changes, when ADR 0047's profile clears what the network part holds, and never handed to the next
    /// engine, which starts with none (nothing of them is written anywhere: the hand-over has no place for them).
    #[test]
    fn the_tools_names_go_with_the_chain_the_profiles_clear_and_the_engine() -> std::io::Result<()>
    {
        use super::super::{Addresses, Config, Engine, Limits};
        let engine = Engine {
            shared: Arc::new(super::super::tests::shared_with(Arc::new(Quiet))),
            stop: tokio::sync::watch::channel(false).0,
            network: tokio::sync::watch::channel(0).0,
            swaps: tokio::sync::mpsc::unbounded_channel().0,
            thread: None,
        };
        let learned = |engine: &Engine| {
            engine.shared.tool_flow_named(TOOL, "vpn.tool.example");
            engine.shared.tool_connected_to("vpn.tool.example")
        };
        engine.chain(Some(chain(Some(&[APP]))));
        assert!(learned(&engine));
        engine.chain(Some(chain(Some(&[APP, OTHER]))));
        assert!(
            engine.shared.tool_connected_to("vpn.tool.example"),
            "the same tool chained again keeps them"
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
}
