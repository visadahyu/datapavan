// SPDX-License-Identifier: Apache-2.0
//! What is to be run: the arms, and the numbers that say how often, how far apart and how much.
//!
//! No number here is anyone's choice yet: how many tries, how far apart, and what their ends mean are registered with
//! the rule that reads them, which is not in this crate.

use std::collections::{HashMap, HashSet};
use std::net::SocketAddr;
use std::time::Duration;

use rustls::pki_types::{CertificateDer, ServerName};

use crate::dns::{self, Kind};
use crate::tls::Shares;

/// What a test costs and exposes: each tier has its own caps, and they are run in this order.
#[derive(Clone, Copy, Debug, Eq, Hash, Ord, PartialEq, PartialOrd)]
pub enum Tier {
    /// Questions to resolvers.
    Dns,
    /// Names shown to the project's server.
    Name,
    /// Addresses and ports.
    Address,
    /// UDP and QUIC.
    Udp,
    /// Many bytes.
    Transfer,
}

/// Every tier, in the order they are run.
pub const TIERS: [Tier; 5] = [
    Tier::Dns,
    Tier::Name,
    Tier::Address,
    Tier::Udp,
    Tier::Transfer,
];

/// The most a tier, or the whole check, may take.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct Cap {
    /// Bytes on the network, both ways, headers included.
    pub bytes: u64,
    /// From its first try to its last answer.
    pub time: Duration,
}

/// The caps of every tier and of the whole.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct Caps {
    /// In [`TIERS`]' order.
    pub tiers: [Cap; 5],
    /// Of all of them together.
    pub whole: Cap,
}

const fn cap(kilobytes: u64, seconds: u64) -> Cap {
    Cap {
        bytes: kilobytes * 1000,
        time: Duration::from_secs(seconds),
    }
}

impl Caps {
    /// On a network that is not metered.
    pub const UNMETERED: Self = Self {
        tiers: [
            cap(200, 90),
            cap(1500, 360),
            cap(200, 120),
            cap(150, 120),
            cap(20_000, 240),
        ],
        whole: cap(22_000, 900),
    };
    /// On a metered one.
    pub const METERED: Self = Self {
        tiers: [
            cap(100, 90),
            cap(600, 360),
            cap(100, 120),
            cap(75, 120),
            cap(3000, 240),
        ],
        whole: cap(4000, 900),
    };
}

/// How the client's first TLS message goes out.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum Cut {
    /// As it is.
    Whole,
    /// In two segments, cut inside the name.
    InsideName,
    /// In two segments, cut after the name.
    AfterName,
    /// In one segment and two TLS records, cut inside the name.
    Records,
}

/// The `ClientHello` of an arm.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct Hello {
    /// Its key shares, which decide its size.
    pub shares: Shares,
    /// How it is cut.
    pub cut: Cut,
    /// Whether it offers Encrypted Client Hello, with nothing real in it (GREASE).
    pub ech_grease: bool,
    /// Bytes sent before it that belong to no protocol: none, or 8 to 999. The lab's server throws them away; no other
    /// would.
    pub preface: u16,
}

/// What is asked once a connection stands.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum Ask {
    /// A few bytes.
    Short,
    /// That many bytes from the server.
    Down(u32),
    /// That many bytes to the server, which says one byte for every [`SINK_STEP`] it has.
    Up(u32),
}

/// How often the server answers an upload: once every so many bytes.
pub const SINK_STEP: u32 = 4096;

/// One kind of test.
#[derive(Clone, Debug)]
pub enum What {
    /// A question to a resolver, over UDP; a second answer is waited for.
    Dns {
        /// The name asked for.
        name: String,
        /// The kind of address.
        kind: Kind,
        /// Over TCP instead.
        tcp: bool,
    },
    /// The same over HTTPS (RFC 8484).
    Doh {
        /// The resolver's own name.
        resolver: String,
        /// Its first message.
        hello: Hello,
        /// The authorities its certificate may come from.
        authorities: Vec<CertificateDer<'static>>,
        /// The name asked for.
        name: String,
        /// The kind of address.
        kind: Kind,
    },
    /// A TLS connection that shows this name to the project's server.
    Tls {
        /// The name.
        name: String,
        /// Its first message.
        hello: Hello,
        /// What is asked.
        ask: Ask,
    },
    /// An HTTP request with this Host, in the clear.
    Http {
        /// The Host.
        host: String,
    },
    /// A QUIC connection with this name.
    Quic {
        /// The name.
        name: String,
        /// The bytes asked for; none: a short answer.
        bytes: Option<u32>,
    },
    /// A datagram the server sends back.
    Datagram {
        /// Its size.
        size: u16,
        /// How long the server waits.
        late: Duration,
    },
    /// Three lines of no known protocol, each sent back.
    Lines {
        /// The pause before the last.
        pause: Duration,
    },
    /// An ICMP echo.
    Ping,
}

/// What to try once an arm has failed for the first time: whether a block outlasts the connection that brought it.
#[derive(Clone, Debug)]
pub struct Follow {
    /// The arm to try, which need not run otherwise.
    pub arm: String,
    /// When, from the failed try's end.
    pub delays: Vec<Duration>,
}

/// One arm: the same try, made as many times as the settings say.
#[derive(Clone, Debug)]
pub struct Arm {
    /// The caller's name for it.
    pub label: String,
    /// The tier it is counted in.
    pub tier: Tier,
    /// The server.
    pub remote: SocketAddr,
    /// The test.
    pub what: What,
    /// The arm whose results are shown beside this one's.
    pub control: Option<String>,
    /// What follows its first failure.
    pub follow: Option<Follow>,
    /// Whether it runs only when another arm's failure calls for it.
    pub only_after: bool,
}

impl Arm {
    /// The server and transport a middle box may hold a grudge against.
    pub(crate) fn remote_key(&self) -> (SocketAddr, u8) {
        let transport = match self.what {
            What::Quic { .. } | What::Datagram { .. } | What::Dns { tcp: false, .. } => 17,
            What::Ping => 1,
            _ => 6,
        };
        (self.remote, transport)
    }

    /// The name it shows on the way, if it shows one.
    fn shows(&self) -> Option<&str> {
        match &self.what {
            What::Tls { name, .. }
            | What::Quic { name, .. }
            | What::Http { host: name }
            | What::Doh { resolver: name, .. } => Some(name),
            _ => None,
        }
    }
}

/// How the arms are run. Every number is the caller's.
#[derive(Clone, Debug)]
pub struct Settings {
    /// Decides the arms' order.
    pub seed: u64,
    /// Tries of each arm.
    pub tries: u32,
    /// From the start of a try to the start of the next one to the same server and port.
    pub spacing: Duration,
    /// Tries under way at once.
    pub at_once: usize,
    /// The longest silence a try waits through.
    pub silence: Duration,
    /// The longest a try may take, whatever comes: an answer that never ends would else take its tier's whole time.
    pub longest_try: Duration,
    /// How long a second answer to a question is waited for.
    pub second_answer: Duration,
    /// The most it may take.
    pub caps: Caps,
    /// The key of the project's server ([`crate::tls::key_of`]).
    pub key: Vec<u8>,
    /// Lets arms that show different names use one server and port, and at the same time. Only for a lab that knows
    /// what lies between: otherwise a block one name brings falls on the other.
    pub arms_share_servers: bool,
}

/// Whether a name can be shown and asked for as it is: a DNS name of whole labels, no address, no dot at its end.
fn is_name(name: &str) -> bool {
    dns::question(name, Kind::A).is_some()
        && !name.ends_with('.')
        && name
            .bytes()
            .all(|sign| sign.is_ascii_alphanumeric() || b"-_.".contains(&sign))
        && matches!(ServerName::try_from(name), Ok(ServerName::DnsName(_)))
}

/// Why a plan cannot be run.
///
/// # Errors
/// In words, naming the arm.
pub fn check(arms: &[Arm], settings: &Settings) -> Result<(), String> {
    let labels: HashSet<&str> = arms.iter().map(|arm| arm.label.as_str()).collect();
    if labels.len() != arms.len() {
        return Err("two arms have one label".into());
    }
    if settings.tries == 0 || settings.at_once == 0 {
        return Err("nothing would be tried".into());
    }
    let mut names: HashMap<_, (&str, &str)> = HashMap::new();
    for arm in arms {
        let shown = match &arm.what {
            What::Dns { name, .. } => vec![name],
            What::Doh { resolver, name, .. } => vec![resolver, name],
            _ => Vec::new(),
        };
        if let Some(name) = shown
            .into_iter()
            .map(String::as_str)
            .chain(arm.shows())
            .find(|name| !is_name(name))
        {
            return Err(format!(
                "{}: {name:?} is no name that can be shown as it is",
                arm.label
            ));
        }
        if let What::Tls { hello, .. } | What::Doh { hello, .. } = &arm.what
            && !matches!(hello.preface, 0 | 8..=999)
        {
            return Err(format!(
                "{}: a preface has 8 to 999 bytes, or none",
                arm.label
            ));
        }
        let others = [
            arm.control.as_deref(),
            arm.follow.as_ref().map(|follow| follow.arm.as_str()),
        ];
        if let Some(missing) = others
            .into_iter()
            .flatten()
            .find(|label| !labels.contains(label))
        {
            return Err(format!("{}: there is no arm {missing}", arm.label));
        }
        // An arm that only follows another's failure is there to use the same server.
        if arm.only_after || settings.arms_share_servers {
            continue;
        }
        if let Some(name) = arm.shows() {
            let (first, other) = *names.entry(arm.remote_key()).or_insert((name, &arm.label));
            if first != name {
                return Err(format!(
                    "{} and {other} show different names to one server and port",
                    arm.label
                ));
            }
        }
    }
    Ok(())
}
