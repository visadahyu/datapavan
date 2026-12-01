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
    transport: Transport,
}

impl OnLink {
    /// The prefixes kept of `prefixes`, at most [`MAX_PREFIXES`]: each of a length its family allows, none of length 0
    /// and none wider than [`MIN_V4`] or [`MIN_V6`]. On a cellular network the network part hands only its link
    /// addresses' own prefixes (rule 2).
    #[must_use]
    pub fn new(prefixes: impl IntoIterator<Item = (IpAddr, u8)>, transport: Transport) -> Self {
        let prefixes = prefixes
            .into_iter()
            .map(|(address, length)| (address.to_canonical(), length))
            .filter(|&(address, length)| match address {
                IpAddr::V4(_) if transport == Transport::Cellular => {
                    (MIN_V4_CELLULAR..=32).contains(&length)
                }
                IpAddr::V4(_) => (MIN_V4..=32).contains(&length),
                IpAddr::V6(_) => (MIN_V6..=128).contains(&length),
            })
            .take(MAX_PREFIXES)
            .collect();
        Self {
            prefixes,
            transport,
        }
    }

    /// The prefixes kept, for the debug dump.
    #[must_use]
    pub fn prefixes(&self) -> &[(IpAddr, u8)] {
        &self.prefixes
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
/// `android-17.0.0_r1`'s `ConnectivityService`): an address within one of the network beneath's on-link prefixes
/// ([`OnLink::on_link`]), IPv4 only within a private, CGNAT or link-local range, IPv6 any; IPv6 link-local;
/// every multicast address and IPv4's broadcast. Not the network's own DNS servers ([`dns`]) at port 53, which Android
/// exempts, nor loopback or the unspecified addresses. Another private subnet is not local here, as on Android 17. The
/// network part hands no rule (and the engine asks nothing) below Android 17, where the permission does not resolve,
/// or while Android's setting names a proxy, the network's own or the global one, which Android 17 also skips.
#[must_use]
pub fn android_local(on_link: &OnLink, destination: std::net::SocketAddr, dns: &[IpAddr]) -> bool {
    let address = destination.ip().to_canonical();
    if address.is_unspecified() || address.is_loopback() {
        return false;
    }
    if destination.port() == 53 && dns.iter().any(|server| server.to_canonical() == address) {
        return false;
    }
    match address {
        IpAddr::V4(a) => {
            let cgnat = u32::from(a) & 0xffc0_0000 == 0x6440_0000;
            a.is_multicast()
                || a.is_broadcast()
                || (on_link.on_link(address) && (a.is_private() || cgnat || a.is_link_local()))
        }
        IpAddr::V6(a) => a.is_multicast() || a.is_unicast_link_local() || on_link.on_link(address),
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
