//! The hold on what the apps download while the tunnel is set up again (ADR 0044, "What the engine hands to the apps while the
//! tunnel is set up again").
//!
//! The engine hands an app what it downloads by a socket of its own on the tunnel's address, whose segments go out by the
//! tunnel's routes. Android has none for a moment as it sets a tunnel up in the place of another, and what such a socket sends
//! then leaves on the network beneath. So the network part tells the engine before it asks Android for the new tunnel: from then
//! on the relays write nothing to the apps, and once the apps have acknowledged what was on its way there is nothing that a kernel
//! would send, or send again. The relays go on once the routes are there again, which is some milliseconds after the new tunnel is
//! handed over, and in any case after [`super::Limits::hold_longest`].
//!
//! What an app sends is its own kernel's, and is not held. Answers over UDP, a ping's and those through `WireGuard` are written to
//! the tunnel itself, which no route takes elsewhere: they are not held either.

use super::{Loop, Shared, lock, on_pool, spawn_task};
use std::net::{Ipv4Addr, Ipv6Addr, SocketAddr, UdpSocket};
use std::sync::mpsc::SyncSender;
use std::sync::{Arc, Mutex};
use std::time::Duration;
use tokio::sync::watch;

/// How often it is looked whether something is on its way to an app, and for how many looks in a row nothing must be: a kernel may
/// take the app's acknowledgement a moment after the engine wrote it to the tunnel, and send more for it.
const LOOK: Duration = Duration::from_millis(1);
const LOOKS: u32 = 3;
/// How often it is looked whether the new tunnel has its routes.
const ROUTES: Duration = Duration::from_millis(2);

/// By IPv4 and by IPv6, whether the routes toward the apps are there.
pub(super) type Routed = [bool; 2];

/// The network part asks for a hold: the routes that were there, and where it hears whether nothing was on its way in the end.
pub(super) type Asked = (Routed, SyncSender<bool>);

pub(super) struct Hold {
    /// Whether the relays wait, as a number that grows with each hold and each end of one: odd while they do.
    turn: watch::Sender<u64>,
    /// The routes that were there as the hold began.
    routes: Mutex<Routed>,
}

impl Hold {
    pub(super) fn new() -> Self {
        Self {
            turn: watch::Sender::new(0),
            routes: Mutex::default(),
        }
    }

    /// Begins a hold, also in the place of one, and gives its number. The routes that the one before waits for are waited for still:
    /// a second setup may begin while they are away.
    fn begin(&self, routes: Routed) -> u64 {
        let waited = if self.is_on() {
            *lock(&self.routes)
        } else {
            Routed::default()
        };
        *lock(&self.routes) = [routes[0] || waited[0], routes[1] || waited[1]];
        self.turn.send_modify(|now| *now += 1 + *now % 2);
        *self.turn.borrow()
    }

    /// Ends the hold of this number, where it is still on.
    fn end(&self, number: u64) {
        self.turn.send_if_modified(|now| {
            let on = *now == number;
            *now += u64::from(on);
            on
        });
    }

    /// The number of the hold that is on.
    fn number(&self) -> Option<u64> {
        let now = *self.turn.borrow();
        (now % 2 == 1).then_some(now)
    }

    /// Ends the hold that is on, if any.
    pub(super) fn let_go(&self) {
        if let Some(number) = self.number() {
            self.end(number);
        }
    }

    pub(super) fn is_on(&self) -> bool {
        self.number().is_some()
    }

    /// Returns once no hold is on: at once, most often.
    pub(super) async fn passed(&self) {
        if self.is_on() {
            // The sender is this hold's own, so that it cannot be gone.
            let _ = self.turn.subscribe().wait_for(|now| now % 2 == 0).await;
        }
    }
}

impl Shared {
    /// Whether the routes toward the apps are there: a socket of this process's, which Android sends into the tunnel as an app's,
    /// gets the tunnel's address where it is connected toward the engine's peer. Connecting sends nothing. It may wait for Android's
    /// netd, so not on the engine's thread.
    pub(super) fn routed(&self) -> Routed {
        [true, false].map(|v4| {
            let (tun, fake) = self.ends(v4);
            let any = if v4 {
                SocketAddr::from((Ipv4Addr::UNSPECIFIED, 0))
            } else {
                SocketAddr::from((Ipv6Addr::UNSPECIFIED, 0))
            };
            UdpSocket::bind(any)
                .and_then(|socket| {
                    socket.connect((fake, 9))?;
                    socket.local_addr()
                })
                .is_ok_and(|at| at.ip() == tun)
        })
    }
}

impl Loop {
    /// Has the relays wait from now on, and says once nothing is on its way to an app, or that something still is after
    /// [`super::Limits::hold_wait`]. An app that reads nothing keeps nobody waiting: what its kernel has no room for is not sent,
    /// so it is not on its way.
    pub(super) fn hold(&self, (routed, done): Asked) {
        let number = self.shared.hold.begin(routed);
        let (shared, tun, nat) = (
            Arc::clone(&self.shared),
            Arc::clone(&self.tun),
            Arc::clone(&self.nat),
        );
        spawn_task(async move {
            let still = async {
                let mut looks = 0;
                while looks < LOOKS {
                    tokio::time::sleep(LOOK).await;
                    // What the kernel sent and the engine has not read from the tunnel yet is on its way too.
                    let quiet = !tun.has_more() && !lock(&nat).on_its_way();
                    looks = if quiet { looks + 1 } else { 0 };
                }
            };
            let still = tokio::time::timeout(shared.limits.hold_wait, still).await;
            let _ = done.send(still.is_ok());
            tokio::time::sleep(shared.limits.hold_longest).await;
            shared.hold.end(number);
        });
    }

    /// The new tunnel is in place: the relays go on once each route that was there before the hold is there again. Android sets
    /// them on a thread of its own, some milliseconds after it gave the tunnel (ADR 0044).
    pub(super) fn go_on_with_routes(&self) {
        let Some(number) = self.shared.hold.number() else {
            return;
        };
        let shared = Arc::clone(&self.shared);
        spawn_task(async move {
            let before = *lock(&shared.hold.routes);
            while shared.hold.number() == Some(number) {
                let asked = Arc::clone(&shared);
                let now = on_pool(move || asked.routed()).await.unwrap_or(before);
                if before.iter().zip(now).all(|(&was, is)| is || !was) {
                    break;
                }
                tokio::time::sleep(ROUTES).await;
            }
            shared.hold.end(number);
        });
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// A hold ends by its own number alone: neither the time of one before it nor a second word ends the next.
    #[test]
    fn a_hold_ends_by_its_own_number() {
        let hold = Hold::new();
        assert!(!hold.is_on());
        hold.let_go();
        let first = hold.begin([true, false]);
        assert_eq!(hold.number(), Some(first));
        assert_eq!(*lock(&hold.routes), [true, false]);
        let second = hold.begin([false, false]);
        assert_eq!(*lock(&hold.routes), [true, false], "routes away since");
        assert_ne!(first, second);
        hold.end(first);
        assert!(hold.is_on(), "the first one's time ended the second");
        hold.end(second);
        assert!(!hold.is_on());
        hold.end(second);
        assert!(!hold.is_on(), "a hold ended twice is on again");
        let third = hold.begin([false, true]);
        assert_eq!(*lock(&hold.routes), [false, true], "of the hold before");
        hold.let_go();
        assert!(!hold.is_on());
        assert!(third > second);
    }

    /// Who waits goes on as the hold ends, and at once where there is none.
    #[tokio::test(start_paused = true)]
    async fn who_waits_goes_on_as_the_hold_ends() {
        let hold = Arc::new(Hold::new());
        hold.passed().await;
        hold.begin([true, true]);
        let waiting = Arc::clone(&hold);
        let mut waits = tokio::spawn(async move { waiting.passed().await });
        assert!(
            tokio::time::timeout(Duration::from_secs(60), &mut waits)
                .await
                .is_err(),
            "it went on in the hold"
        );
        hold.let_go();
        assert!(
            tokio::time::timeout(Duration::from_secs(1), waits)
                .await
                .is_ok(),
            "it waits on"
        );
    }
}
