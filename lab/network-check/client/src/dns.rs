// SPDX-License-Identifier: Apache-2.0
//! DNS messages, as far as the tests need them: one question out, the addresses of its answer in.

use std::hash::{BuildHasher, Hasher, RandomState};
use std::net::{IpAddr, Ipv4Addr, Ipv6Addr};

/// The kind of address a question asks for.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum Kind {
    /// IPv4.
    A,
    /// IPv6.
    Aaaa,
}

impl Kind {
    const fn code(self) -> u16 {
        match self {
            Self::A => 1,
            Self::Aaaa => 28,
        }
    }
}

/// What an answer says.
#[derive(Clone, Debug, Default, Eq, PartialEq)]
pub struct Answer {
    /// The response code; 3 says that the name does not exist.
    pub rcode: u8,
    /// The addresses, in the answer's order.
    pub addresses: Vec<IpAddr>,
}

/// A question for `name`, with an identifier of its own; `None` when the name cannot be asked.
#[must_use]
pub fn question(name: &str, kind: Kind) -> Option<Vec<u8>> {
    let mut message = Vec::with_capacity(name.len() + 18);
    // The hasher's keys are the system's random numbers, new for each message.
    let random = RandomState::new().build_hasher().finish().to_be_bytes();
    message.extend_from_slice(&random[..2]);
    message.extend_from_slice(&[1, 0, 0, 1, 0, 0, 0, 0, 0, 0]);
    for label in name.trim_end_matches('.').split('.') {
        let size = u8::try_from(label.len())
            .ok()
            .filter(|size| (1..64).contains(size))?;
        message.push(size);
        message.extend_from_slice(label.as_bytes());
    }
    message.push(0);
    message.extend_from_slice(&kind.code().to_be_bytes());
    message.extend_from_slice(&[0, 1]);
    (message.len() <= 12 + 255 + 4).then_some(message)
}

/// What a message is to a question.
#[derive(Clone, Debug, Eq, PartialEq)]
pub enum Reply {
    /// Its answer.
    Answer(Answer),
    /// It bears the question's number and cannot be read as an answer to it.
    Garbled,
    /// Something else.
    Another,
}

/// What `message` is to `question`.
#[must_use]
pub fn answer(question: &[u8], message: &[u8]) -> Reply {
    if message.len() < 2 || message.get(..2) != question.get(..2) {
        return Reply::Another;
    }
    read(question, message).map_or(Reply::Garbled, Reply::Answer)
}

fn read(question: &[u8], message: &[u8]) -> Option<Answer> {
    // An answer, with the question it answers: the same name, in letters of any size, type and class.
    if message.get(2)? & 0x80 == 0 || number(message, 4)? != 1 {
        return None;
    }
    let asked = question.get(12..)?;
    let mut at = 12 + asked.len();
    if !message.get(12..at)?.eq_ignore_ascii_case(asked) {
        return None;
    }
    let mut found = Answer {
        rcode: message.get(3)? & 15,
        addresses: Vec::new(),
    };
    for _ in 0..number(message, 6)? {
        at = past_name(message, at)?;
        let (kind, size) = (number(message, at)?, usize::from(number(message, at + 8)?));
        let data = message.get(at + 10..at + 10 + size)?;
        if kind == Kind::A.code() {
            found
                .addresses
                .push(Ipv4Addr::from(<[u8; 4]>::try_from(data).ok()?).into());
        } else if kind == Kind::Aaaa.code() {
            found
                .addresses
                .push(Ipv6Addr::from(<[u8; 16]>::try_from(data).ok()?).into());
        }
        at += 10 + size;
    }
    Some(found)
}

fn number(message: &[u8], at: usize) -> Option<u16> {
    Some(u16::from_be_bytes(
        message.get(at..at + 2)?.try_into().ok()?,
    ))
}

fn past_name(message: &[u8], mut at: usize) -> Option<usize> {
    loop {
        match message.get(at)? {
            0 => return Some(at + 1),
            size if size & 0xC0 == 0xC0 => return Some(at + 2),
            size => at += 1 + usize::from(*size),
        }
    }
}

/// The name whose IPv6 addresses only a network that translates (NAT64) gives (RFC 7050).
pub const NAT64_NAME: &str = "ipv4only.arpa";
const NAT64_KNOWN: [Ipv4Addr; 2] = [Ipv4Addr::new(192, 0, 0, 170), Ipv4Addr::new(192, 0, 0, 171)];

/// The prefix a network writes IPv4 addresses into, from its answer for [`NAT64_NAME`], and its length (RFC 6052).
#[must_use]
pub fn nat64_prefix(addresses: &[IpAddr]) -> Option<(Ipv6Addr, u8)> {
    addresses.iter().find_map(|address| {
        let IpAddr::V6(address) = address else {
            return None;
        };
        let octets = address.octets();
        [96_u8, 64, 56, 48, 40, 32].into_iter().find_map(|length| {
            // The IPv4 address follows the prefix, and passes over the ninth octet, which is zero.
            let from = usize::from(length / 8);
            let inside: Vec<u8> = (from..16)
                .filter(|&place| place != 8 || length == 96)
                .take(4)
                .map(|place| octets[place])
                .collect();
            let inside = Ipv4Addr::from(<[u8; 4]>::try_from(inside).ok()?);
            NAT64_KNOWN.contains(&inside).then(|| {
                let mut prefix = [0; 16];
                prefix[..from].copy_from_slice(&octets[..from]);
                (Ipv6Addr::from(prefix), length)
            })
        })
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn an_answer_is_read_and_another_is_not() {
        let asked = question("a.test", Kind::Aaaa).unwrap_or_default();
        assert_eq!(asked[12..], *b"\x01a\x04test\x00\x00\x1c\x00\x01");
        let mut said = asked.clone();
        said[2] = 0x81;
        said[3] = 0x80;
        said[7] = 2;
        said.extend_from_slice(b"\xc0\x0c\x00\x05\x00\x01\x00\x00\x00\x00\x00\x02\xc0\x0c");
        said.extend_from_slice(b"\xc0\x0c\x00\x1c\x00\x01\x00\x00\x00\x00\x00\x10");
        said.extend_from_slice(&[0x20, 1, 0xd, 0xb8, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 9]);
        let expected = Answer {
            rcode: 0,
            addresses: vec!["2001:db8::9".parse().unwrap_or([0; 16].into())],
        };
        assert_eq!(answer(&asked, &said), Reply::Answer(expected));
        for short in 0..said.len() {
            let expected = if short < 2 {
                Reply::Another
            } else {
                Reply::Garbled
            };
            assert_eq!(answer(&asked, &said[..short]), expected, "{short}");
        }
        let mut other = said.clone();
        other[13] = b'b';
        assert_eq!(answer(&asked, &other), Reply::Garbled, "another name");
        other[13] = b'A';
        assert!(matches!(answer(&asked, &other), Reply::Answer(_)));
        // Whatever is changed in it, reading it ends, and in one of the three.
        let mut order = crate::order::Order::new(1);
        for _ in 0..20_000 {
            let mut changed = said.clone();
            for _ in 0..3 {
                let place = order.place(changed.len());
                changed[place] = order.place(256).to_le_bytes()[0];
            }
            let _ = answer(&asked, &changed);
        }
        said[0] ^= 1;
        assert_eq!(answer(&asked, &said), Reply::Another);
        assert_eq!(answer(&asked, &asked), Reply::Garbled);
        for bad in ["", "a..b", &"x".repeat(64)] {
            assert_eq!(question(bad, Kind::A), None, "{bad}");
        }
    }

    #[test]
    fn a_translating_network_shows_its_prefix() {
        for (address, prefix, length) in [
            ("64:ff9b::c000:aa", "64:ff9b::", 96),
            ("2001:db8:122:344:c0:0:ab00::", "2001:db8:122:344::", 64),
            ("2001:db8:c000:aa::", "2001:db8::", 32),
        ] {
            let address: Ipv6Addr = address.parse().unwrap_or(Ipv6Addr::UNSPECIFIED);
            let prefix: Ipv6Addr = prefix.parse().unwrap_or(Ipv6Addr::LOCALHOST);
            assert_eq!(
                nat64_prefix(&[address.into()]),
                Some((prefix, length)),
                "{address}"
            );
        }
        assert_eq!(
            nat64_prefix(&[Ipv6Addr::LOCALHOST.into(), NAT64_KNOWN[0].into()]),
            None
        );
    }
}
