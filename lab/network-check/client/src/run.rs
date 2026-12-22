// SPDX-License-Identifier: Apache-2.0
//! Runs a plan: tier by tier, each arm tried so many times, in an order the seed gives, under the caps.

use std::collections::{HashMap, HashSet};
use std::net::SocketAddr;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Condvar, Mutex, MutexGuard, PoisonError};
use std::time::{Duration, Instant};

use crate::budget::{self, Budget};
use crate::order::Order;
use crate::path::Path;
use crate::plan::{Arm, Follow, Settings, TIERS, check};
use crate::tries::{self, Try};

/// The longest a waiting run goes without looking whether it was stopped.
const LOOK: Duration = Duration::from_millis(50);

/// What a run took.
#[derive(Clone, Debug, Default, Eq, PartialEq)]
pub struct Spent {
    /// Bytes charged to each tier, in [`TIERS`]' order: never less than crossed the network, unless it lost many.
    pub bytes: [u64; 5],
    /// How long each tier took.
    pub time: [Duration; 5],
}

/// Runs the arms. Each try is given to `said` as it ends, from the thread that made it.
///
/// `stop` ends the run early: what is under way is finished, the rest is given as not run.
///
/// # Errors
/// When [`check`] refuses the plan; nothing is sent then.
pub fn run(
    arms: &[Arm],
    settings: &Settings,
    path: &dyn Path,
    stop: &AtomicBool,
    said: &(dyn Fn(Try) + Sync),
) -> Result<Spent, String> {
    check(arms, settings)?;
    let mut order = Order::new(settings.seed);
    let budget = Budget::new(&settings.caps);
    let running = Running {
        arms,
        settings,
        path,
        stop,
        said,
        budget,
        began: Instant::now(),
    };
    let mut spent = Spent::default();
    for tier in TIERS {
        let mut turns = Vec::new();
        for round in 0..settings.tries {
            // Each round holds every arm once, so that what changes while the check runs falls on all of them.
            let mut arms: Vec<&Arm> = arms
                .iter()
                .filter(|arm| arm.tier == tier && !arm.only_after)
                .collect();
            order.shuffle(&mut arms);
            turns.extend(arms.into_iter().map(|arm| Turn { arm, round }));
        }
        let began = Instant::now();
        running.tier(turns);
        spent.time[tier as usize] = began.elapsed();
        spent.bytes[tier as usize] = running.budget.spent(tier);
    }
    Ok(spent)
}

#[derive(Clone, Copy)]
struct Turn<'a> {
    arm: &'a Arm,
    round: u32,
}

/// What the threads of one tier share.
#[derive(Default)]
struct Shared<'a> {
    waiting: Vec<Turn<'a>>,
    /// Servers in use, and when each may be used again.
    busy: HashSet<(SocketAddr, u8)>,
    free: HashMap<(SocketAddr, u8), Instant>,
    /// Arms whose first failure was followed up.
    followed: HashSet<&'a str>,
}

struct Running<'a> {
    arms: &'a [Arm],
    settings: &'a Settings,
    path: &'a dyn Path,
    stop: &'a AtomicBool,
    said: &'a (dyn Fn(Try) + Sync),
    budget: Budget,
    began: Instant,
}

fn hold<'m, 'a>(shared: &'m Mutex<Shared<'a>>) -> MutexGuard<'m, Shared<'a>> {
    shared.lock().unwrap_or_else(PoisonError::into_inner)
}

impl<'a> Running<'a> {
    fn tier(&self, turns: Vec<Turn<'a>>) {
        let threads = self.settings.at_once.min(turns.len());
        let shared = Mutex::new(Shared {
            waiting: turns,
            ..Shared::default()
        });
        let changed = Condvar::new();
        std::thread::scope(|scope| {
            for _ in 0..threads {
                scope.spawn(|| {
                    while let Some(turn) = self.next(&shared, &changed) {
                        self.take(turn, &shared);
                        hold(&shared).busy.remove(&turn.arm.remote_key());
                        changed.notify_all();
                    }
                });
            }
        });
    }

    /// The first turn whose server is free, once it is time; none when all are taken.
    fn next(&self, shared: &Mutex<Shared<'a>>, changed: &Condvar) -> Option<Turn<'a>> {
        let mut now_shared = hold(shared);
        loop {
            if now_shared.waiting.is_empty() {
                return None;
            }
            let now = Instant::now();
            let ready = now_shared.waiting.iter().position(|turn| {
                let key = turn.arm.remote_key();
                let anyway = self.settings.arms_share_servers;
                (anyway || !now_shared.busy.contains(&key))
                    && now_shared.free.get(&key).is_none_or(|free| *free <= now)
            });
            if let Some(place) = ready {
                let turn = now_shared.waiting.remove(place);
                let key = turn.arm.remote_key();
                now_shared.busy.insert(key);
                now_shared.free.insert(key, now + self.settings.spacing);
                return Some(turn);
            }
            now_shared = changed
                .wait_timeout(now_shared, LOOK)
                .unwrap_or_else(PoisonError::into_inner)
                .0;
        }
    }

    /// One try, and what its arm's first failure calls for, before anything else uses the server.
    fn take(&self, turn: Turn<'a>, shared: &Mutex<Shared<'a>>) {
        let went = self.once(turn.arm, turn.round, None);
        let failed = went.not_run.is_none() && went.how != "done";
        (self.said)(went);
        let Some(Follow { arm, delays }) = &turn.arm.follow else {
            return;
        };
        if !failed || !hold(shared).followed.insert(&turn.arm.label) {
            return;
        }
        let ended = Instant::now();
        let Some(following) = self.arms.iter().find(|other| other.label == *arm) else {
            return;
        };
        for (round, delay) in (0..).zip(delays) {
            while let Some(left) = (ended + *delay).checked_duration_since(Instant::now()) {
                if left.is_zero() || self.stop.load(Ordering::Relaxed) {
                    break;
                }
                std::thread::sleep(left.min(LOOK));
            }
            (self.said)(self.once(following, round, Some(&turn.arm.label)));
        }
        // The spacing counts from the last of them.
        hold(shared).free.insert(
            turn.arm.remote_key(),
            Instant::now() + self.settings.spacing,
        );
    }

    fn once(&self, arm: &Arm, round: u32, after: Option<&str>) -> Try {
        let at = self.began.elapsed();
        let aside = budget::at_most(&arm.what, self.settings.silence);
        let until = if self.stop.load(Ordering::Relaxed) {
            Err("stopped")
        } else {
            self.budget.begin(arm.tier, aside)
        };
        let mut went = match until {
            Ok(until) => {
                let went = tries::run(arm, self.settings, self.path, until);
                self.budget.end(
                    arm.tier,
                    aside,
                    budget::charge(&arm.what, &went, self.settings.silence),
                );
                went
            }
            Err(why) => Try {
                label: arm.label.clone(),
                how: "not run".into(),
                not_run: Some(why),
                ..Try::default()
            },
        };
        went.at = at;
        went.round = round;
        went.after = after.map(str::to_owned);
        went
    }
}

/// An arm's tries together, as they are shown: how many, how they ended, when. No word of what it means.
#[derive(Clone, Debug, Default, Eq, PartialEq)]
pub struct Summary {
    /// The arm.
    pub label: String,
    /// The tries that were run, and those of them that got their answer.
    pub tries: usize,
    /// See `tries`.
    pub done: usize,
    /// The others by stage and end, in the order they first came.
    pub ended: Vec<(String, usize)>,
    /// Tries a cap or the user's stop kept from running.
    pub not_run: usize,
    /// When the first and the last one began.
    pub first: Option<Duration>,
    /// See `first`.
    pub last: Option<Duration>,
}

/// The arm's tries, those after another's failure apart (`after`).
#[must_use]
pub fn summary(label: &str, after: Option<&str>, tries: &[Try]) -> Summary {
    let mut found = Summary {
        label: label.into(),
        ..Summary::default()
    };
    for went in tries
        .iter()
        .filter(|went| went.label == label && went.after.as_deref() == after)
    {
        if went.not_run.is_some() {
            found.not_run += 1;
            continue;
        }
        found.tries += 1;
        found.first = Some(found.first.map_or(went.at, |first| first.min(went.at)));
        found.last = Some(found.last.map_or(went.at, |last| last.max(went.at)));
        if went.how == "done" {
            found.done += 1;
            continue;
        }
        let how = format!("{} {}", went.stage, went.how);
        match found.ended.iter_mut().find(|(other, _)| *other == how) {
            Some((_, count)) => *count += 1,
            None => found.ended.push((how, 1)),
        }
    }
    found
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::path::Direct;
    use crate::plan::{Caps, Tier, What};
    use socket2::Socket;

    struct Refuses;

    impl Path for Refuses {
        fn prepare(&self, _: &Socket) -> std::io::Result<()> {
            Err(std::io::Error::other("not kept to the network"))
        }
    }

    fn settings() -> Settings {
        Settings {
            seed: 1,
            tries: 3,
            spacing: Duration::ZERO,
            at_once: 2,
            silence: Duration::from_millis(200),
            second_answer: Duration::ZERO,
            caps: Caps::METERED,
            key: Vec::new(),
            arms_share_servers: false,
        }
    }

    fn arm(label: &str, port: u16) -> Arm {
        Arm {
            label: label.into(),
            tier: Tier::Udp,
            remote: ([127, 0, 0, 1], port).into(),
            what: What::Datagram {
                size: 100,
                late: Duration::ZERO,
            },
            control: None,
            follow: None,
            only_after: false,
        }
    }

    fn tries(arms: &[Arm], path: &dyn Path, stopped: bool) -> (Vec<Try>, Spent) {
        let said = Mutex::new(Vec::new());
        let spent = run(
            arms,
            &settings(),
            path,
            &AtomicBool::new(stopped),
            &|went| {
                said.lock()
                    .unwrap_or_else(PoisonError::into_inner)
                    .push(went);
            },
        );
        (
            said.into_inner().unwrap_or_default(),
            spent.unwrap_or_default(),
        )
    }

    #[test]
    fn a_stopped_run_and_a_socket_that_is_not_kept_send_nothing() {
        let listener = std::net::UdpSocket::bind("127.0.0.1:0");
        let port = listener
            .as_ref()
            .ok()
            .and_then(|socket| socket.local_addr().ok())
            .map_or(0, |at| at.port());
        let arms = [arm("a", port)];
        let (went, spent) = tries(&arms, &Direct, true);
        assert_eq!(
            went.iter().map(|went| went.not_run).collect::<Vec<_>>(),
            [Some("stopped"); 3]
        );
        assert_eq!(spent.bytes, [0; 5]);
        let (went, _) = tries(&arms, &Refuses, false);
        assert!(
            went.iter()
                .all(|went| went.how == "not kept to the network" && went.sent == 0)
        );
        let heard = listener.and_then(|socket| {
            socket.set_nonblocking(true)?;
            socket.recv(&mut [0; 9])
        });
        assert!(heard.is_err(), "a datagram was sent");
    }

    #[test]
    fn a_summary_counts_ends_and_says_no_more() {
        let went = |how: &str, stage, at, after: Option<&str>| Try {
            label: "a".into(),
            how: how.into(),
            stage,
            at: Duration::from_secs(at),
            after: after.map(str::to_owned),
            not_run: (how == "not run").then_some("bytes"),
            ..Try::default()
        };
        let all = [
            went("reset", "handshake", 3, None),
            went("done", "answer", 1, None),
            went("reset", "handshake", 5, None),
            went("not run", "", 9, None),
            went("timeout", "connect", 7, Some("b")),
        ];
        let found = summary("a", None, &all);
        assert_eq!((found.tries, found.done, found.not_run), (3, 1, 1));
        assert_eq!(found.ended, [("handshake reset".to_owned(), 2)]);
        assert_eq!(
            (found.first, found.last),
            (Some(Duration::from_secs(1)), Some(Duration::from_secs(5)))
        );
        assert_eq!(
            summary("a", Some("b"), &all).ended,
            [("connect timeout".to_owned(), 1)]
        );
    }
}
