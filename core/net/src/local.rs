//! Whether an address is on the user's own network (the proxy record's unit B, R4; ADR 0052): one definition for the
//! engine's facts, decided where a proxy is named, so that a record left out for the switch still says so (its address
//! is all zeros there).
//!
//! The rule, from the network beneath's own prefixes, which the network part reads from its `LinkProperties`:
//! 1. link-local (`169.254/16`, `fe80::/10`) is local;
//! 2. an address within one of the network's on-link prefixes is local, global IPv6 included: on Wi-Fi and Ethernet the
//!    routes without a gateway and the link addresses' own prefixes, on a cellular network only the link addresses'
//!    (a data call is point to point, and a modem may report its default route with no gateway), IPv4 from `/24` there,
//!    so that other subscribers are not local; never a prefix of length 0, and none wider than `/16` for IPv4 or `/48`
//!    for IPv6 ([`OnLink::new`] leaves them out);
//! 3. private addresses (`10/8`, `172.16/12`, `192.168/16`, `fc00::/7`) are local on Wi-Fi and Ethernet; on another
//!    network only by rule 2;
//! 4. CGNAT (`100.64/10`) and the deprecated `fec0::/10` (RFC 3879) only by rule 2;
//! 5. with no network told yet, rules 1 and 3, as if on Wi-Fi.
//!
//! An IPv4-mapped IPv6 address is read as its IPv4 address. The unspecified addresses are never local.
//!
//! Android 17's local network ([`android_local`], W9's threat model's fixes, M1) is a set of its own, with no floor.
use std::net::IpAddr;

/// The most on-link prefixes kept of one network.
pub const MAX_PREFIXES: usize = 64;

/// The narrowest an IPv4 on-link prefix may be counted wide: a wider one is left out.
pub const MIN_V4: u8 = 16;

/// The same for IPv6.
pub const MIN_V6: u8 = 48;

/// The same for IPv4 on a cellular network, where a data call's link prefix wider than this would take in other
/// subscribers (review B-engine, minor 5): `/32` and `/30` are the usual ones, and the emulator's radio has a `/24`.
pub const MIN_V4_CELLULAR: u8 = 24;

/// What the network beneath is, as far as rule 3 goes.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub enum Transport {
    /// No network told yet: rule 5.
    #[default]
    Unknown,
    /// Wi-Fi.
    Wifi,
    /// Ethernet.
    Ethernet,
    /// A cellular data call.
    Cellular,
    /// Anything else: Bluetooth, USB, a satellite link.
    Other,
}

impl Transport {
    /// From the network part's code: 0 unknown, 1 Wi-Fi, 2 Ethernet, 3 cellular, anything else other.
    #[must_use]
    pub fn from_code(code: i32) -> Self {
        match code {
            0 => Self::Unknown,
            1 => Self::Wifi,
            2 => Self::Ethernet,
            3 => Self::Cellular,
            _ => Self::Other,
        }
    }

    fn private_is_local(self) -> bool {
        matches!(self, Self::Unknown | Self::Wifi | Self::Ethernet)
    }
}

/// The network beneath's on-link prefixes and its transport, as the network part last told them.
#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct OnLink {
    prefixes: Vec<(IpAddr, u8)>,
    /// Android 17's local prefixes ([`android_local`]), apart from the record's floors ([`OnLink::with_routes`]).
    local: Vec<(IpAddr, u8)>,
    transport: Transport,
}

impl OnLink {
    /// [`OnLink::with_routes`] with every prefix handed as a link address's: the record's rule keeps them within its
    /// floors, Android 17's set by its own rule.
    #[must_use]
    pub fn new(prefixes: impl IntoIterator<Item = (IpAddr, u8)>, transport: Transport) -> Self {
        Self::with_routes(prefixes, [], transport)
    }

    /// The network beneath's prefixes: its link addresses' own (`addresses`) and its directly connected routes
    /// (`routes`: unicast, with no gateway), as the network part reads them from its `LinkProperties`.
    ///
    /// The record's set ([`OnLink::on_link`], rule 2 above) keeps the addresses' prefixes, and the routes on Wi-Fi and
    /// Ethernet only (a data call is point to point, and a modem may report its default route with no gateway), at
    /// most [`MAX_PREFIXES`], none of length 0 and none wider than [`MIN_V4`] ([`MIN_V4_CELLULAR`] on a cellular
    /// network) or [`MIN_V6`].
    ///
    /// Android 17's local set ([`android_local`]; W9, the threat model's fixes, E2 and K J-4) is `android-17.0.0_r1`'s:
    /// the addresses' prefixes and the directly connected routes on every transport, each by `isPrefixLocal`'s rule
    /// ([`prefix_local`]), with no floor, at most [`MAX_PREFIXES`]: a Wi-Fi network of `10.0.0.0/8` is local whole, as
    /// Android 17 takes it, where the record's floor would leave all of it out.
    #[must_use]
    pub fn with_routes(
        addresses: impl IntoIterator<Item = (IpAddr, u8)>,
        routes: impl IntoIterator<Item = (IpAddr, u8)>,
        transport: Transport,
    ) -> Self {
        let canonical = |(address, length): (IpAddr, u8)| (address.to_canonical(), length);
        let addresses: Vec<(IpAddr, u8)> = addresses
            .into_iter()
            .map(canonical)
            .take(4 * MAX_PREFIXES)
            .collect();
        let routes: Vec<(IpAddr, u8)> = routes
            .into_iter()
            .map(canonical)
            .take(4 * MAX_PREFIXES)
            .collect();
        let takes_routes = matches!(transport, Transport::Wifi | Transport::Ethernet);
        let prefixes = addresses
            .iter()
            .chain(routes.iter().filter(|_| takes_routes))
            .copied()
            .filter(|&(address, length)| match address {
                IpAddr::V4(_) if transport == Transport::Cellular => {
                    (MIN_V4_CELLULAR..=32).contains(&length)
                }
                IpAddr::V4(_) => (MIN_V4..=32).contains(&length),
                IpAddr::V6(_) => (MIN_V6..=128).contains(&length),
            })
            .take(MAX_PREFIXES)
            .collect();
        let local = addresses
            .iter()
            .chain(routes.iter())
            .copied()
            .filter(|&(address, length)| prefix_local(address, length))
            .take(MAX_PREFIXES)
            .collect();
        Self {
            prefixes,
            local,
            transport,
        }
    }

    /// The prefixes kept, for the debug dump.
    #[must_use]
    pub fn prefixes(&self) -> &[(IpAddr, u8)] {
        &self.prefixes
    }

    /// Android 17's local prefixes kept ([`OnLink::with_routes`]), for the debug dump.
    #[must_use]
    pub fn local_prefixes(&self) -> &[(IpAddr, u8)] {
        &self.local
    }

    /// The transport told.
    #[must_use]
    pub fn transport(&self) -> Transport {
        self.transport
    }

    /// Whether `address` is within one of the network's on-link prefixes, rule 2 alone: what the network's own proxy
    /// never carries (the proxy record's unit S2), while a private address on another subnet may need it, as Android
    /// would send it there.
    #[must_use]
    pub fn on_link(&self, address: IpAddr) -> bool {
        let address = address.to_canonical();
        self.prefixes.iter().any(|&(p, l)| within(address, p, l))
    }

    /// Whether `address` is within one of Android 17's local prefixes ([`OnLink::with_routes`]).
    fn in_local(&self, address: IpAddr) -> bool {
        let address = address.to_canonical();
        self.local.iter().any(|&(p, l)| within(address, p, l))
    }

    /// Whether `address` is on the user's own network, by the rule above.
    #[must_use]
    pub fn is_local(&self, address: IpAddr) -> bool {
        let address = address.to_canonical();
        if address.is_unspecified() {
            return false;
        }
        let link_local = match address {
            IpAddr::V4(a) => a.is_link_local(),
            IpAddr::V6(a) => a.is_unicast_link_local(),
        };
        if link_local || self.prefixes.iter().any(|&(p, l)| within(address, p, l)) {
            return true;
        }
        let private = match address {
            IpAddr::V4(a) => a.is_private(),
            IpAddr::V6(a) => a.is_unique_local(),
        };
        private && self.transport.private_is_local()
    }
}

/// Whether a flow to `destination` is to Android 17's local network, which an app reaches only while it holds
/// `ACCESS_LOCAL_NETWORK` (W9, the threat model's fixes, M1; ADR 0034, point 5; the audit's J6, read from
/// `android-17.0.0_r1`'s `ConnectivityService`): an address within one of the network beneath's local prefixes
/// ([`OnLink::with_routes`]: its link addresses' and its directly connected routes', IPv4 only within a private, CGNAT
/// or link-local range, IPv6 any, with no floor); IPv6 link-local; every multicast address and IPv4's broadcast. Not the
/// network's own DNS servers ([`dns`]) at port 53, which Android exempts, nor loopback or the unspecified addresses.
/// Another private subnet is not local here, as on Android 17. The network part hands no rule (and the engine asks
/// nothing) below Android 17, where the permission does not resolve, or while Android's setting names a proxy, the
/// network's own or the global one, which Android 17 also skips.
///
/// While no network beneath has been told ([`Transport::Unknown`]: at a start before the network part read it, or after
/// the network was lost), the set is not known, and every private, CGNAT and link-local IPv4 address and every unique
/// local IPv6 address counts as local, so that no flow there leaves for an app without its grant meanwhile (the review's
/// E6): failing closed, for a moment.
#[must_use]
pub fn android_local(on_link: &OnLink, destination: std::net::SocketAddr, dns: &[IpAddr]) -> bool {
    let address = destination.ip().to_canonical();
    if address.is_unspecified() || address.is_loopback() {
        return false;
    }
    if destination.port() == 53 && dns.iter().any(|server| server.to_canonical() == address) {
        return false;
    }
    let unknown = on_link.transport == Transport::Unknown;
    match address {
        IpAddr::V4(a) => {
            a.is_multicast()
                || a.is_broadcast()
                || on_link.in_local(address)
                || (unknown && prefix_local(address, 32))
        }
        IpAddr::V6(a) => {
            a.is_multicast()
                || a.is_unicast_link_local()
                || on_link.in_local(address)
                || (unknown && a.is_unique_local())
        }
    }
}

/// The IPv4 ranges whose prefixes Android 17 counts as local, by `isPrefixLocal`'s rule: private (RFC 1918), CGNAT (RFC
/// 6598) and link-local, each as its first address and its length.
const LOCAL_V4: [([u8; 4], u8); 5] = [
    ([10, 0, 0, 0], 8),
    ([172, 16, 0, 0], 12),
    ([192, 168, 0, 0], 16),
    ([100, 64, 0, 0], 10),
    ([169, 254, 0, 0], 16),
];

/// Whether Android 17 counts the prefix `address`/`length` as local (`android-17.0.0_r1`'s `isPrefixLocal`, as the
/// audit's J6 reads it): an IPv4 prefix only as a whole within one of [`LOCAL_V4`]'s ranges, an IPv6 prefix of any
/// length; never one of length 0 or longer than its family's addresses.
fn prefix_local(address: IpAddr, length: u8) -> bool {
    match address {
        IpAddr::V4(_) => {
            (1..=32).contains(&length)
                && LOCAL_V4.iter().any(|&(range, bits)| {
                    length >= bits && within(address, IpAddr::from(range), bits)
                })
        }
        IpAddr::V6(_) => (1..=128).contains(&length),
    }
}

/// Whether `address` is within `prefix`/`length`, both of one family.
fn within(address: IpAddr, prefix: IpAddr, length: u8) -> bool {
    match (address, prefix) {
        (IpAddr::V4(a), IpAddr::V4(p)) => {
            let mask = u32::MAX.checked_shl(32 - u32::from(length)).unwrap_or(0);
            u32::from(a) & mask == u32::from(p) & mask
        }
        (IpAddr::V6(a), IpAddr::V6(p)) => {
            let mask = u128::MAX.checked_shl(128 - u32::from(length)).unwrap_or(0);
            u128::from(a) & mask == u128::from(p) & mask
        }
        _ => false,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// M1: Android 17's local network, as the audit's J6 reads `android-17.0.0_r1`, on the emulator's Wi-Fi of
    /// 10.0.2.0/24 with its DNS server at 10.0.2.3.
    #[test]
    fn android_17s_local_network_is_its_own_set() {
        let wifi = OnLink::new(
            [
                (IpAddr::from([10, 0, 2, 0]), 24),
                (IpAddr::from([0x2001, 0xdb8, 1, 2, 0, 0, 0, 0]), 64),
            ],
            Transport::Wifi,
        );
        let dns = [IpAddr::from([10, 0, 2, 3])];
        let local = |address: &str, port: u16| {
            android_local(
                &wifi,
                std::net::SocketAddr::new(
                    address
                        .parse()
                        .unwrap_or_else(|_| unreachable!("{address}")),
                    port,
                ),
                &dns,
            )
        };
        for (address, port) in [
            ("10.0.2.2", 80),
            ("10.0.2.255", 9),
            ("10.0.2.3", 853),
            ("224.0.0.251", 5353),
            ("239.255.255.250", 1900),
            ("255.255.255.255", 67),
            ("fe80::1", 9),
            ("ff02::fb", 5353),
            ("2001:db8:1:2::9", 443),
            ("::ffff:10.0.2.2", 80),
        ] {
            assert!(local(address, port), "{address}:{port} is local");
        }
        for (address, port) in [
            ("10.0.2.3", 53),
            ("192.168.77.1", 9),
            // IPv4 link-local off the network's own prefixes: Android 17 sends it (dp-api37-16k, 2026-12-01).
            ("169.254.1.1", 9),
            ("172.16.0.1", 9),
            ("93.184.216.34", 443),
            ("2001:db8:9::1", 443),
            ("127.0.0.1", 9),
            ("0.0.0.0", 9),
        ] {
            assert!(!local(address, port), "{address}:{port} is not local");
        }
        // A public prefix on-link counts for IPv6, never for IPv4; CGNAT on-link does.
        let public = OnLink::new(
            [
                (IpAddr::from([93, 184, 216, 0]), 24),
                (IpAddr::from([100, 64, 7, 0]), 24),
            ],
            Transport::Wifi,
        );
        let at = |address: [u8; 4]| std::net::SocketAddr::from((address, 443));
        assert!(!android_local(&public, at([93, 184, 216, 34]), &[]));
        assert!(android_local(&public, at([100, 64, 7, 9]), &[]));
        // A Wi-Fi network of 10.0.0.0/8 (the review's E2): Android 17 takes its whole prefix, which unit B's floor of
        // /16 for the record's rule must not narrow here; a /12 of 172.16 likewise, and IPv6 wider than /48.
        let wide = OnLink::new(
            [
                (IpAddr::from([10, 1, 2, 3]), 8),
                (IpAddr::from([172, 16, 0, 9]), 12),
                (IpAddr::from([0xfd00, 0, 0, 0, 0, 0, 0, 1]), 40),
            ],
            Transport::Wifi,
        );
        assert!(
            android_local(&wide, at([10, 200, 7, 9]), &[]),
            "a /8 Wi-Fi's host"
        );
        assert!(
            android_local(&wide, at([172, 31, 1, 1]), &[]),
            "a /12 Wi-Fi's host"
        );
        let v6 = std::net::SocketAddr::new(IpAddr::from([0xfd00, 0, 0x99, 0, 0, 0, 0, 1]), 443);
        assert!(android_local(&wide, v6, &[]), "a /40 IPv6 prefix's host");
        assert!(
            !android_local(&wide, at([192, 168, 1, 1]), &[]),
            "another private subnet"
        );
    }

    /// The table both sides hold (`core/net/testdata/local-addresses.tsv`): the address, the prefixes as
    /// `address/length` by commas or `-` for none, the transport, and whether it is local.
    const VECTORS: &str = include_str!("../testdata/local-addresses.tsv");

    fn transport(word: &str) -> Transport {
        match word {
            "unknown" => Transport::Unknown,
            "wifi" => Transport::Wifi,
            "ethernet" => Transport::Ethernet,
            "cellular" => Transport::Cellular,
            "other" => Transport::Other,
            _ => unreachable!("no transport {word}"),
        }
    }

    #[test]
    fn every_vector_of_the_shared_table_holds() {
        let mut rows = 0;
        for line in VECTORS
            .lines()
            .filter(|l| !l.starts_with('#') && !l.trim().is_empty())
        {
            let fields: Vec<&str> = line.split('\t').collect();
            assert_eq!(fields.len(), 4, "{line}");
            let address: IpAddr = fields[0].parse().unwrap_or_else(|_| unreachable!("{line}"));
            let prefixes = fields[1]
                .split(',')
                .filter(|p| *p != "-")
                .map(|p| {
                    let (a, l) = p.split_once('/').unwrap_or_else(|| unreachable!("{line}"));
                    (
                        a.parse().unwrap_or_else(|_| unreachable!("{line}")),
                        l.parse().unwrap_or_else(|_| unreachable!("{line}")),
                    )
                })
                .collect::<Vec<_>>();
            let on_link = OnLink::new(prefixes, transport(fields[2]));
            assert_eq!(on_link.is_local(address), fields[3] == "local", "{line}");
            rows += 1;
        }
        assert!(rows >= 20, "the table has {rows} rows");
    }

    /// K J-4: Android 17's set takes the directly connected routes on every transport, a cellular one's too, which the
    /// record's rule leaves out there; a route's IPv4 prefix counts only as a whole within a local range.
    #[test]
    fn android_17s_set_takes_the_directly_connected_routes() {
        let cellular = OnLink::with_routes(
            [(IpAddr::from([10, 20, 30, 40]), 32)],
            [
                (IpAddr::from([10, 20, 0, 0]), 16),
                (IpAddr::from([11, 0, 0, 0]), 8),
                (IpAddr::from([10, 0, 0, 0]), 7),
            ],
            Transport::Cellular,
        );
        let at = |address: [u8; 4]| std::net::SocketAddr::from((address, 443));
        assert!(
            android_local(&cellular, at([10, 20, 9, 9]), &[]),
            "a host of the cellular network's route"
        );
        assert!(
            !cellular.on_link(IpAddr::from([10, 20, 9, 9])),
            "the record's rule takes no cellular route"
        );
        assert!(
            !android_local(&cellular, at([11, 1, 1, 1]), &[]),
            "a public route is not local"
        );
        assert!(
            !android_local(&cellular, at([10, 99, 1, 1]), &[]),
            "a /7 is not within 10/8 whole"
        );
        let wifi = OnLink::with_routes([], [(IpAddr::from([192, 168, 4, 0]), 22)], Transport::Wifi);
        assert!(
            wifi.on_link(IpAddr::from([192, 168, 6, 1])),
            "on Wi-Fi the record takes the route"
        );
        assert!(android_local(&wifi, at([192, 168, 6, 1]), &[]));
    }

    /// E6: before any network was told, every private, CGNAT and link-local IPv4 address and every unique local IPv6
    /// address is local, so that nothing there leaves for an app without its grant until the set comes; public ones are
    /// not.
    #[test]
    fn with_no_network_told_the_local_ranges_are_local() {
        let none = OnLink::default();
        let at = |address: IpAddr| std::net::SocketAddr::new(address, 80);
        for address in [
            [10, 0, 0, 5],
            [172, 20, 1, 1],
            [192, 168, 1, 1],
            [100, 64, 0, 9],
            [169, 254, 3, 3],
        ] {
            assert!(
                android_local(&none, at(IpAddr::from(address)), &[]),
                "{address:?}"
            );
        }
        assert!(android_local(
            &none,
            at(IpAddr::from([0xfd00, 0, 0, 0, 0, 0, 0, 1])),
            &[]
        ));
        assert!(!android_local(
            &none,
            at(IpAddr::from([93, 184, 216, 34])),
            &[]
        ));
        assert!(!android_local(
            &none,
            at(IpAddr::from([0x2001, 0xdb8, 0, 0, 0, 0, 0, 1])),
            &[]
        ));
        let told = OnLink::new([(IpAddr::from([10, 0, 2, 0]), 24)], Transport::Wifi);
        assert!(
            !android_local(&told, at(IpAddr::from([192, 168, 1, 1])), &[]),
            "once told, the set alone"
        );
    }

    /// Rule 2 alone, for the network's own proxy (S2): a private address on another subnet and link-local are not on
    /// link, an address of the prefix is, an IPv4-mapped one too.
    #[test]
    fn on_link_is_the_prefixes_alone() {
        let on_link = OnLink::new([(IpAddr::from([192, 168, 1, 0]), 24)], Transport::Wifi);
        assert!(on_link.on_link(IpAddr::from([192, 168, 1, 20])));
        assert!(
            on_link.on_link(
                "::ffff:192.168.1.20"
                    .parse()
                    .unwrap_or(IpAddr::from([0, 0, 0, 0]))
            )
        );
        assert!(!on_link.on_link(IpAddr::from([192, 168, 2, 20])));
        assert!(
            on_link.is_local(IpAddr::from([192, 168, 2, 20])),
            "local by rule 3"
        );
        assert!(!on_link.on_link(IpAddr::from([169, 254, 1, 1])));
        assert!(!OnLink::default().on_link(IpAddr::from([192, 168, 1, 20])));
    }

    #[test]
    fn a_prefix_of_length_zero_or_too_wide_is_never_kept() {
        let on_link = OnLink::new(
            [
                ("0.0.0.0".parse().unwrap_or(IpAddr::from([0, 0, 0, 0])), 0),
                ("::".parse().unwrap_or(IpAddr::from([0u16; 8])), 0),
                (IpAddr::from([10, 0, 0, 0]), 8),
                (IpAddr::from([192, 168, 1, 0]), 24),
                (IpAddr::from([192, 168, 1, 0]), 33),
            ],
            Transport::Cellular,
        );
        assert_eq!(on_link.prefixes(), &[(IpAddr::from([192, 168, 1, 0]), 24)]);
        let many = (0..200u8).map(|i| (IpAddr::from([10, 1, i, 0]), 24));
        assert_eq!(
            OnLink::new(many, Transport::Wifi).prefixes().len(),
            MAX_PREFIXES
        );
    }
}
