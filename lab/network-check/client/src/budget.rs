// SPDX-License-Identifier: Apache-2.0
//! The caps: a try that could pass one is not begun, and one that would pass more than it may is ended.
//!
//! An app's socket does not tell what the system sends again, nor a packet's headers. So a try is charged for more than
//! its sockets carried, and before it begins the most it could cost is set aside. Where the system's own count is known
//! ([`Path::crossed`](crate::path::Path::crossed)), the larger of the two holds.

use std::sync::{Condvar, Mutex, PoisonError};
use std::time::{Duration, Instant};

use crate::plan::{Ask, Cap, Caps, Tier, What};
use crate::tries::Try;

/// The longest answer to a request that asks for nothing long: a forged page may be one.
pub(crate) const SHORT_ANSWER: u64 = 16_000;
/// IPv6's and UDP's headers, or IPv6's and a piece's.
const DATAGRAM_HEADERS: u64 = 48;
/// A datagram longer than this may cross in pieces of this size, the smallest every IPv6 link carries.
const PIECE: u64 = 1232;
/// A connection's packets that carry nothing, and the first and last ones.
const CONNECTION: u64 = 1200;
/// A server's certificates and the rest of a handshake, at most; QUIC's packets are filled up besides.
const HANDSHAKE: u64 = 8000;
/// See `HANDSHAKE`.
const QUIC_HANDSHAKE: u64 = 12_000;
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

/// The most a try's socket may take and give, and in how many reads: an answer in crumbs costs a packet's headers each.
pub(crate) fn most(what: &What) -> (u64, u64) {
    let stream = |bytes: u64| (bytes, 64 + bytes / 256);
    match what {
        What::Dns { tcp: false, .. } => (3000, 12),
        What::Ping => (200, 2),
        What::Datagram { size, .. } => (2 * u64::from((*size).max(64)), 2),
        What::Dns { .. } | What::Lines { .. } => stream(4000),
        What::Http { .. } => stream(SHORT_ANSWER + 4000),
        What::Doh { .. } => stream(HANDSHAKE + 4000),
        What::Tls { ask, .. } => stream(match ask {
            Ask::Short => HANDSHAKE,
            // The records' own bytes, some twenty for 16 KB or for each word of the server's.
            Ask::Down(bytes) => HANDSHAKE + u64::from(*bytes) + u64::from(*bytes) / 50,
            Ask::Up(bytes) => HANDSHAKE + u64::from(*bytes) + u64::from(*bytes) / 25,
        }),
        What::Quic { bytes, .. } => {
            let bytes = u64::from(bytes.unwrap_or(0));
            stream(QUIC_HANDSHAKE + bytes + bytes / 4)
        }
    }
}

/// The most a try can cost.
pub(crate) fn at_most(what: &What, silence: Duration) -> u64 {
    let unanswered = BOTH_WAYS * repeats(silence);
    let (bytes, reads) = most(what);
    match what {
        What::Dns { tcp: false, .. } | What::Ping => bytes + DATAGRAM_HEADERS * (reads + 1),
        What::Datagram { size, .. } => 2 * datagram((*size).max(64).into()) + DATAGRAM_HEADERS,
        // A link that drops what exceeds its rate has seen twice an upload's bytes, and more.
        What::Tls {
            ask: Ask::Up(_), ..
        } => with_headers(3 * bytes) + unanswered,
        _ => with_headers(bytes) + unanswered,
    }
}

/// What a try is charged once it has ended; `counted`, whether the system's own count is known besides.
pub(crate) fn charge(what: &What, went: &Try, silence: Duration, counted: bool) -> u64 {
    if went.not_run.is_some() {
        return 0;
    }
    let payload = went.sent + went.received;
    let unanswered = if went.how == "done" {
        0
    } else {
        BOTH_WAYS * repeats(silence)
    };
    match what {
        // A server that has not heard that the connection ended goes on for a while, as with TCP.
        What::Quic { .. } => with_headers(payload) + DATAGRAM_HEADERS * went.datagrams + unanswered,
        What::Tls {
            ask: Ask::Up(_), ..
        } if !counted => with_headers(3 * payload) + unanswered,
        _ => match payload.checked_div(went.datagrams) {
            Some(each) => payload + DATAGRAM_HEADERS * went.datagrams * (1 + each / PIECE),
            None => with_headers(payload) + unanswered,
        },
    }
}

#[derive(Debug)]
struct Spent {
    cap: Cap,
    charged: u64,
    /// Set aside for the tries under way.
    aside: u64,
    began: Option<Instant>,
    /// The system's count when it began.
    crossed: Option<u64>,
}

impl Spent {
    const fn new(cap: Cap) -> Self {
        Self {
            cap,
            charged: 0,
            aside: 0,
            began: None,
            crossed: None,
        }
    }

    /// Begins it, if this is its first try, and says when it must end.
    fn until(&mut self, now: Instant, crossed: Option<u64>) -> Instant {
        if self.began.is_none() {
            self.crossed = crossed;
        }
        *self.began.get_or_insert(now) + self.cap.time
    }

    fn bytes(&self, crossed: Option<u64>) -> u64 {
        let counted = crossed
            .zip(self.crossed)
            .map_or(0, |(now, then)| now.saturating_sub(then));
        self.charged
            .max(if self.began.is_some() { counted } else { 0 })
    }
}

#[derive(Debug)]
struct State {
    tiers: [Spent; 5],
    whole: Spent,
}

/// What has been spent of the caps, and set aside. Each call is given the system's own count, where it is known.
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
    pub(crate) fn begin(
        &self,
        tier: Tier,
        bytes: u64,
        crossed: &dyn Fn() -> Option<u64>,
    ) -> Result<Instant, &'static str> {
        let mut state = self.state.lock().unwrap_or_else(PoisonError::into_inner);
        loop {
            let crossed = crossed();
            let State { tiers, whole } = &mut *state;
            let tier = &mut tiers[tier as usize];
            let now = Instant::now();
            let until = tier.until(now, crossed).min(whole.until(now, crossed));
            if now >= until {
                return Err("time");
            }
            let both = [&mut *tier, whole];
            if both
                .iter()
                .any(|spent| spent.bytes(crossed) + bytes > spent.cap.bytes)
            {
                return Err("bytes");
            }
            if both
                .iter()
                .all(|spent| spent.bytes(crossed) + spent.aside + bytes <= spent.cap.bytes)
            {
                for spent in both {
                    spent.aside += bytes;
                }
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
            spent.charged += cost;
        }
        drop(state);
        self.ended.notify_all();
    }

    /// Whether by the system's own count a tier, or all of them, have passed the cap.
    pub(crate) fn over(&self, tier: Tier, crossed: Option<u64>) -> bool {
        let state = self.state.lock().unwrap_or_else(PoisonError::into_inner);
        [&state.tiers[tier as usize], &state.whole]
            .iter()
            .any(|spent| spent.bytes(crossed) >= spent.cap.bytes)
    }

    /// Whether a tier's time will have passed at this instant.
    pub(crate) fn past(&self, tier: Tier, at: Instant) -> bool {
        let state = self.state.lock().unwrap_or_else(PoisonError::into_inner);
        [&state.tiers[tier as usize], &state.whole]
            .iter()
            .any(|spent| {
                spent
                    .began
                    .is_some_and(|began| at >= began + spent.cap.time)
            })
    }

    /// The bytes spent of a tier.
    pub(crate) fn spent(&self, tier: Tier, crossed: Option<u64>) -> u64 {
        let state = self.state.lock().unwrap_or_else(PoisonError::into_inner);
        state.tiers[tier as usize].bytes(crossed)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn caps() -> Caps {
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
        caps
    }

    #[test]
    fn what_could_pass_a_cap_is_not_begun() {
        let budget = Budget::new(&caps());
        let unknown = || None;
        assert!(budget.begin(Tier::Dns, 600, &unknown).is_ok());
        // Another waits for the first one's end, which gives back what it did not need.
        std::thread::scope(|scope| {
            let second = scope.spawn(|| budget.begin(Tier::Dns, 600, &unknown).is_ok());
            std::thread::sleep(Duration::from_millis(20));
            assert!(!second.is_finished());
            budget.end(Tier::Dns, 600, 100);
            assert!(second.join().is_ok_and(|begun| begun));
        });
        budget.end(Tier::Dns, 600, 600);
        assert_eq!(budget.spent(Tier::Dns, None), 700);
        assert_eq!(budget.begin(Tier::Dns, 600, &unknown), Err("bytes"));
        assert_eq!(budget.begin(Tier::Udp, 900, &unknown), Err("bytes"));
        assert_eq!(budget.begin(Tier::Name, 1, &unknown), Err("time"));
        assert!(budget.past(Tier::Name, Instant::now()) && !budget.past(Tier::Dns, Instant::now()));
    }

    #[test]
    fn the_systems_own_count_holds_when_it_is_the_larger() {
        let budget = Budget::new(&caps());
        assert!(budget.begin(Tier::Dns, 100, &|| Some(5000)).is_ok());
        assert!(!budget.over(Tier::Dns, Some(5999)));
        assert!(budget.over(Tier::Dns, Some(6000)));
        budget.end(Tier::Dns, 100, 50);
        assert_eq!(budget.spent(Tier::Dns, Some(5700)), 700);
        assert_eq!(budget.spent(Tier::Dns, Some(5010)), 50);
        assert_eq!(budget.begin(Tier::Dns, 400, &|| Some(5700)), Err("bytes"));
        assert_eq!(
            budget.spent(Tier::Address, Some(9999)),
            0,
            "a tier that never began"
        );
    }

    #[test]
    fn an_unanswered_packet_is_sent_again_a_few_times() {
        assert_eq!(repeats(Duration::from_millis(100)), 1);
        assert_eq!(repeats(Duration::from_millis(1500)), 4);
        assert_eq!(repeats(Duration::from_secs(10)), 7);
    }
}
