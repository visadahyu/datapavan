//! What the tunnel carried for each app, as Android's kernel may have counted it (BH4, DESIGN §13.3): for what the
//! network part says of traffic outside its tunnel, which is Android's own count less this one. In memory only.
//!
//! **Two counts of one packet that an app sent.** Android counts what an app hands over in one large piece before the
//! kernel cuts it, and as if it were cut at 1,500 bytes with 52 bytes of headers a piece, 72 for IPv6 (netd's `netd.c`,
//! `update_*_stats`, which says so itself). The tunnel sees the real packets and not the pieces. So each packet adds
//! the *most* that Android can have counted of it to its app's count, which is taken off what Android says of the app, and
//! the *least* to what was *placed*, which is taken off what Android counted on the tunnel's interface: what is left of
//! that is what the interface dropped, or what was read and given to no flow. Either way what is said to have gone
//! outside is smaller, never larger. The two are the lab's own (`lab/byte-count/check.py`, `counted`), by packet.
//!
//! **Placed, not read.** The engine reads packets it then gives to no app: a datagram that finds its socket full or is too
//! long to send, a SYN sent again. The kernel counted them for their app, and Android shares out what the network part sent
//! on by those counts. Counted here as if they had been carried, they would be missing from no app and taken off nowhere.
//!
//! **By packet, for each app at once.** The flows of an app share its count, so that nothing is added up as a flow ends and
//! a packet counted after that end is in both counts alike. The next engine goes on with the same count
//! ([`super::Handover`]); a clear of the live view sets it to nought where it stands.

use super::lock;
use std::collections::HashMap;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex};

/// The packet Android cuts a large piece at, as it counts it.
const CUT: u64 = 1_500;

/// One app's bytes, in IP packets: received, and the most that Android can have counted of what it sent.
#[derive(Debug, Default)]
pub(super) struct AppCount {
    down: AtomicU64,
    up: AtomicU64,
}

/// What a packet is, for its two counts: which headers Android adds to a large piece of it.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub(super) struct Kind {
    pub(super) v6: bool,
    pub(super) tcp: bool,
}

impl Kind {
    /// The headers Android counts for each piece, whatever the protocol: IP's, TCP's and its time stamps.
    fn headers(self) -> u64 {
        if self.v6 { 72 } else { 52 }
    }

    /// `payload` with those headers for each piece, rounded up or down.
    fn cut(self, payload: u64, up: bool) -> u64 {
        let piece = CUT - self.headers();
        let whole = payload * CUT;
        if up {
            whole.div_ceil(piece)
        } else {
            whole / piece
        }
    }

    /// The most that Android can have counted for a packet of `length` bytes with `payload` in it.
    ///
    /// - TCP whose headers are those Android adds, or more, as with time stamps: never more than its length, however
    ///   the kernel cut the piece. With fewer, as where the other end of a `WireGuard` tunnel takes none, a piece of two
    ///   packets can count as three.
    /// - A datagram: 1,553 bytes are counted for a payload of 1,473, and 1,573 for 1,453 of IPv6.
    fn most(self, payload: u64, length: u64) -> u64 {
        if payload == 0 {
            return length;
        }
        let missing = self
            .headers()
            .saturating_sub(length.saturating_sub(payload));
        let cut = if !self.tcp {
            (payload * if self.v6 { 1_083 } else { 1_055 }).div_ceil(1_000)
        } else if missing > 0 {
            self.cut(payload, true) + self.headers() / 2
        } else {
            0
        };
        length.max(cut)
    }

    /// The least that Android can have counted for it. One with no payload is counted as it is; so is one that was no part
    /// of a larger piece; of a piece, each packet's share is its payload's, less the headers Android takes for its own,
    /// which two packets at least share.
    fn least(self, payload: u64, length: u64) -> u64 {
        if payload == 0 {
            return length;
        }
        let missing = self
            .headers()
            .saturating_sub(length.saturating_sub(payload));
        length.min(self.cut(payload.saturating_sub(missing.div_ceil(2)), false))
    }
}

/// Every app's count, and what was placed of all that the tunnel read.
#[derive(Debug, Default)]
pub(super) struct Counted {
    apps: Mutex<HashMap<Option<u32>, Arc<AppCount>>>,
    placed: AtomicU64,
}

/// A [`Counted`] as it stands ([`super::Engine::counted`]).
#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct CountedNow {
    /// The least that Android can have counted on the tunnel's interface of what the engine read there and gave to a flow.
    pub placed: u64,
    /// By app, `None` for traffic Android named no app for: received, and the most counted of what was sent.
    pub apps: Vec<(Option<u32>, u64, u64)>,
}

impl Counted {
    /// The count that the flows of the app `uid` share.
    pub(super) fn of(&self, uid: Option<u32>) -> Arc<AppCount> {
        Arc::clone(lock(&self.apps).entry(uid).or_default())
    }

    /// A packet the app sent, read from the tunnel and given to a flow of its own: `length` bytes, `payload` in them.
    pub(super) fn sent(&self, app: &AppCount, kind: Kind, (payload, length): (usize, usize)) {
        let (payload, length) = (payload as u64, length as u64);
        app.up
            .fetch_add(kind.most(payload, length), Ordering::Relaxed);
        self.placed
            .fetch_add(kind.least(payload, length), Ordering::Relaxed);
    }

    /// A packet of the engine's own listener's, read from the tunnel, whose sender Android counts as the network part.
    pub(super) fn from_listener(&self, kind: Kind, (payload, length): (usize, usize)) {
        self.placed
            .fetch_add(kind.least(payload as u64, length as u64), Ordering::Relaxed);
    }

    /// Bytes written to an app for no flow of its own, as a ping's answer: nobody's.
    pub(super) fn answered_nobody(&self, length: usize) {
        self.of(None).received(length);
    }

    /// Sets every count to nought, and forgets the apps with no flow open.
    pub(super) fn clear(&self) {
        let mut apps = lock(&self.apps);
        apps.retain(|_, app| {
            app.down.store(0, Ordering::Relaxed);
            app.up.store(0, Ordering::Relaxed);
            Arc::strong_count(app) > 1
        });
        self.placed.store(0, Ordering::Relaxed);
    }

    pub(super) fn now(&self) -> CountedNow {
        let mut apps: Vec<_> = lock(&self.apps)
            .iter()
            .map(|(&uid, app)| {
                (
                    uid,
                    app.down.load(Ordering::Relaxed),
                    app.up.load(Ordering::Relaxed),
                )
            })
            .collect();
        apps.sort_unstable();
        CountedNow {
            placed: self.placed.load(Ordering::Relaxed),
            apps,
        }
    }
}

impl AppCount {
    /// A packet of `length` bytes that the tunnel gave the app.
    pub(super) fn received(&self, length: usize) {
        self.down.fetch_add(length as u64, Ordering::Relaxed);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const V4: Kind = Kind {
        v6: false,
        tcp: true,
    };
    const V6: Kind = Kind {
        v6: true,
        tcp: true,
    };
    const DATAGRAM: Kind = Kind {
        v6: false,
        tcp: false,
    };
    const DATAGRAM_V6: Kind = Kind {
        v6: true,
        tcp: false,
    };

    /// What Android counts of one piece of `length` bytes, as netd's `update_*_stats` does.
    fn android(kind: Kind, length: u64) -> u64 {
        if length <= CUT {
            return length;
        }
        let payload = length - kind.headers();
        payload + kind.headers() * payload.div_ceil(CUT - kind.headers())
    }

    #[test]
    fn a_packet_without_payload_counts_as_it_is() {
        for kind in [V4, V6, DATAGRAM, DATAGRAM_V6] {
            for length in [28, 40, 52, 72, 1_500] {
                assert_eq!(kind.most(0, length), length);
                assert_eq!(kind.least(0, length), length);
            }
        }
    }

    /// Every piece an app can hand over, of one to 44 packets of one size, with the headers a packet can have: what Android
    /// counts of the piece lies between its packets' least and most.
    #[test]
    fn androids_count_of_any_piece_lies_between_the_least_and_the_most() {
        for (kind, headers) in [
            (V4, vec![40, 52, 64]),
            (V6, vec![60, 72, 84]),
            (DATAGRAM, vec![28]),
            (DATAGRAM_V6, vec![48]),
        ] {
            for header in headers {
                for payload in 1..=(CUT - header) {
                    for packets in 1..=44u64 {
                        if header + payload * packets > 65_535 {
                            break;
                        }
                        let counted = android(kind, header + payload * packets);
                        let length = header + payload;
                        let most = kind.most(payload, length) * packets;
                        let least = kind.least(payload, length) * packets;
                        assert!(
                            least <= counted && counted <= most,
                            "{kind:?}: {packets} packets of {payload} with {header}: {least} <= {counted} <= {most}"
                        );
                    }
                }
            }
        }
    }

    /// A datagram larger than the tunnel's packets comes in fragments and is counted whole, by Android too.
    #[test]
    fn a_datagram_in_fragments_lies_between_them_too() {
        for (kind, header) in [(DATAGRAM, 28), (DATAGRAM_V6, 48)] {
            for payload in 1_400..=65_000 {
                let (counted, length) = (android(kind, header + payload), header + payload);
                assert!(kind.least(payload, length) <= counted);
                assert!(counted <= kind.most(payload, length), "{payload}");
            }
        }
    }

    #[test]
    fn the_flows_of_an_app_share_its_count_and_a_late_packet_is_in_both() {
        let counted = Counted::default();
        let (one, two) = (counted.of(Some(10_001)), counted.of(Some(10_001)));
        counted.sent(&one, V4, (0, 52));
        drop(one);
        // The second flow's, after the first ended.
        counted.sent(&two, V4, (1_448, 1_500));
        two.received(100);
        counted.from_listener(V4, (0, 40));
        counted.answered_nobody(84);
        let now = counted.now();
        assert_eq!(now.placed, 52 + 1_500 + 40);
        assert_eq!(now.apps, vec![(None, 84, 0), (Some(10_001), 100, 1_552)]);
    }

    #[test]
    fn a_clear_sets_all_to_nought_and_an_open_flow_counts_on() {
        let counted = Counted::default();
        let open = counted.of(Some(10_001));
        counted.sent(&open, V4, (0, 52));
        counted.of(Some(10_002)).received(9);
        counted.clear();
        assert_eq!(
            counted.now(),
            CountedNow {
                placed: 0,
                apps: vec![(Some(10_001), 0, 0)]
            }
        );
        open.received(7);
        assert_eq!(counted.now().apps, vec![(Some(10_001), 7, 0)]);
    }
}
