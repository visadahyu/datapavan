// SPDX-License-Identifier: Apache-2.0
//! What a run needs to know of the phone and cannot see from a socket. The caller asks Android and fills it in; `None`
//! is "not known", as on the lab's Linux.

use std::net::Ipv6Addr;

/// The network under test, as Android describes it.
#[derive(Clone, Debug, Default, Eq, PartialEq)]
pub struct Around {
    /// `NET_CAPABILITY_CAPTIVE_PORTAL`: the network waits for a sign-in.
    pub captive_portal: Option<bool>,
    /// `NET_CAPABILITY_VALIDATED`: Android's own probe came through. False says that this probe did not, no more.
    pub validated: Option<bool>,
    /// Another app holds the VPN, so that this app's sockets would test its way, not the network's.
    pub another_vpn: Option<bool>,
    /// `NET_CAPABILITY_NOT_METERED` is missing.
    pub metered: Option<bool>,
    /// `NET_CAPABILITY_NOT_ROAMING` is missing.
    pub roaming: Option<bool>,
    /// `LinkProperties.isPrivateDnsActive`: the system's own questions are encrypted.
    pub private_dns: Option<bool>,
    /// `LinkProperties.getNat64Prefix` (Android 11 and later), and its length.
    pub nat64: Option<(Ipv6Addr, u8)>,
    /// Whether the network gave the phone an IPv4 address (`LinkProperties.getLinkAddresses`).
    pub ipv4: Option<bool>,
    /// The same for IPv6, link-local ones aside.
    pub ipv6: Option<bool>,
}

impl Around {
    /// Why nothing is to be sent, if so. These are the plan's two conditions for running at all, not findings.
    #[must_use]
    pub fn forbids(&self) -> Option<&'static str> {
        if self.captive_portal == Some(true) {
            Some("captive portal")
        } else if self.another_vpn == Some(true) {
            Some("another VPN")
        } else {
            None
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_a_portal_or_another_vpn_forbids_a_run() {
        assert_eq!(Around::default().forbids(), None);
        assert_eq!(
            Around {
                validated: Some(false),
                ..Around::default()
            }
            .forbids(),
            None
        );
        assert_eq!(
            Around {
                captive_portal: Some(true),
                ..Around::default()
            }
            .forbids(),
            Some("captive portal")
        );
        assert_eq!(
            Around {
                another_vpn: Some(true),
                ..Around::default()
            }
            .forbids(),
            Some("another VPN")
        );
    }
}
