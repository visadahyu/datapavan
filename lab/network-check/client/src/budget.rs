// SPDX-License-Identifier: Apache-2.0
//! The caps: a try that could pass one is not begun.
//!
//! An app does not see what the system sends again, nor a packet's headers. So a try is charged for more than its
//! sockets carried, and before it begins the most it could cost is set aside.

use std::sync::{Condvar, Mutex, PoisonError};
use std::time::{Duration, Instant};

use crate::plan::{Ask, Cap, Caps, Tier, What};
use crate::tries::Try;

/// IPv6's and UDP's headers, or IPv6's and a piece's.
const DATAGRAM_HEADERS: u64 = 48;
/// A datagram longer than this may cross in pieces of this size, the smallest every IPv6 link carries.
const PIECE: u64 = 1232;
/// A connection's packets that carry nothing, and the first and last ones.
const CONNECTION: u64 = 1200;
/// A server's certificates and the rest of a handshake, at most.
const HANDSHAKE: u64 = 8000;
/// A full packet each way.
const BOTH_WAYS: u64 = 3000;

/// How many times a packet nobody answers is sent again in this silence: TCP and QUIC begin after 0.2 s or more and
/// double it.
fn repeats(silence: Duration) -> u64 {
    let steps = u64::try_from(silence.as_millis() / 200).unwrap_or(u64::MAX);
    u64::from(steps.bit_width()) + 1
}

fn with_headers(payload: u64) -> u64 {
    payload + payload / 8 + CONNECTION
}

fn datagram(size: u64) -> u64 {
    size + DATAGRAM_HEADERS * (1 + size / PIECE)
}

/// The most a try can cost.
pub(crate) fn at_most(what: &What, silence: Duration) -> u64 {
    let unanswered = BOTH_WAYS * repeats(silence);
    match what {
        What::Dns { tcp: false, .. } => 3000,
        What::Ping => 200,
        What::Datagram { size, .. } => 2 * datagram(u64::from(*size)),
        What::Dns { .. } | What::Lines { .. } | What::Http { .. } => {
            with_headers(4000) + unanswered
        }
        What::Doh { .. } => with_headers(HANDSHAKE) + unanswered,
        What::Tls { ask, .. } => {
            let bytes = match ask {
                Ask::Short => 0,
                Ask::Down(bytes) | Ask::Up(bytes) => u64::from(*bytes),
            };
            with_headers(HANDSHAKE + bytes) + unanswered
        }
        What::Quic { bytes, .. } => {
            with_headers(HANDSHAKE + u64::from(bytes.unwrap_or(0))) + unanswered
        }
    }
}

/// What a try is charged once it has ended.
pub(crate) fn charge(what: &What, went: &Try, silence: Duration) -> u64 {
    let payload = went.sent + went.received;
    let unanswered = if went.how == "done" {
        0
    } else {
        BOTH_WAYS * repeats(silence)
    };
    match what {
        // A server that has not heard that the connection ended goes on for a while, as with TCP.
        What::Quic { .. } => with_headers(payload) + DATAGRAM_HEADERS * went.datagrams + unanswered,
        _ => match payload.checked_div(went.datagrams) {
            Some(each) => payload + DATAGRAM_HEADERS * went.datagrams * (1 + each / PIECE),
            None => with_headers(payload) + unanswered,
        },
    }
}

#[derive(Debug)]
struct Spent {
    cap: Cap,
    bytes: u64,
    /// Set aside for the tries under way.
    aside: u64,
    began: Option<Instant>,
}

impl Spent {
    const fn new(cap: Cap) -> Self {
        Self {
            cap,
            bytes: 0,
            aside: 0,
            began: None,
        }
    }

    fn until(&mut self, now: Instant) -> Instant {
        *self.began.get_or_insert(now) + self.cap.time
    }
}

#[derive(Debug)]
struct State {
    tiers: [Spent; 5],
    whole: Spent,
}

/// What has been spent of the caps, and set aside.
#[derive(Debug)]
pub(crate) struct Budget {
    state: Mutex<State>,
    ended: Condvar,
}

impl Budget {
    pub(crate) fn new(caps: &Caps) -> Self {
        let state = State {
            tiers: caps.tiers.map(Spent::new),
            whole: Spent::new(caps.whole),
        };
        Self {
            state: Mutex::new(state),
            ended: Condvar::new(),
        }
    }

    /// Sets `bytes` aside for a try that may take until the instant given back; or says which cap forbids it. When only
    /// what other tries have aside stands in the way, it waits for them.
    pub(crate) fn begin(&self, tier: Tier, bytes: u64) -> Result<Instant, &'static str> {
        let mut state = self.state.lock().unwrap_or_else(PoisonError::into_inner);
        loop {
            let State { tiers, whole } = &mut *state;
            let tier = &mut tiers[tier as usize];
            let now = Instant::now();
            let until = tier.until(now).min(whole.until(now));
            if now >= until {
                return Err("time");
            }
            if tier.bytes + bytes > tier.cap.bytes || whole.bytes + bytes > whole.cap.bytes {
                return Err("bytes");
            }
            if tier.bytes + tier.aside + bytes <= tier.cap.bytes
                && whole.bytes + whole.aside + bytes <= whole.cap.bytes
            {
                tier.aside += bytes;
                whole.aside += bytes;
                return Ok(until);
            }
            let wait = until.saturating_duration_since(now);
            state = self
                .ended
                .wait_timeout(state, wait)
                .unwrap_or_else(PoisonError::into_inner)
                .0;
        }
    }

    /// Gives back what was set aside and charges what the try cost.
    pub(crate) fn end(&self, tier: Tier, aside: u64, cost: u64) {
        let mut state = self.state.lock().unwrap_or_else(PoisonError::into_inner);
        let State { tiers, whole } = &mut *state;
        for spent in [&mut tiers[tier as usize], whole] {
            spent.aside -= aside;
            spent.bytes += cost;
        }
        drop(state);
        self.ended.notify_all();
    }

    /// The bytes charged to a tier.
    pub(crate) fn spent(&self, tier: Tier) -> u64 {
        self.state
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .tiers[tier as usize]
            .bytes
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn what_could_pass_a_cap_is_not_begun() {
        let mut caps = Caps::METERED;
        caps.tiers[0] = Cap {
            bytes: 1000,
            time: Duration::from_mins(1),
        };
        caps.tiers[1] = Cap {
            bytes: 9000,
            time: Duration::ZERO,
        };
        caps.whole.bytes = 1500;
        let budget = Budget::new(&caps);
        assert!(budget.begin(Tier::Dns, 600).is_ok());
        // Another waits for the first one's end, which gives back what it did not need.
        std::thread::scope(|scope| {
            let second = scope.spawn(|| budget.begin(Tier::Dns, 600).is_ok());
            std::thread::sleep(Duration::from_millis(20));
            assert!(!second.is_finished());
            budget.end(Tier::Dns, 600, 100);
            assert!(second.join().is_ok_and(|begun| begun));
        });
        budget.end(Tier::Dns, 600, 600);
        assert_eq!(budget.spent(Tier::Dns), 700);
        assert_eq!(budget.begin(Tier::Dns, 600), Err("bytes"));
        assert_eq!(budget.begin(Tier::Udp, 900), Err("bytes"));
        assert_eq!(budget.begin(Tier::Name, 1), Err("time"));
    }

    #[test]
    fn an_unanswered_packet_is_sent_again_a_few_times() {
        assert_eq!(repeats(Duration::from_millis(100)), 1);
        assert_eq!(repeats(Duration::from_millis(1500)), 4);
        assert_eq!(repeats(Duration::from_secs(10)), 7);
    }
}
