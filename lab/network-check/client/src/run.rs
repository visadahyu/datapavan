// SPDX-License-Identifier: Apache-2.0
//! Runs a plan: tier by tier, each arm tried so many times, in an order the seed gives, under the caps.

use std::collections::{HashMap, HashSet};
use std::net::SocketAddr;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Condvar, Mutex, MutexGuard, PoisonError};
use std::time::{Duration, Instant};

use crate::around::Around;
use crate::budget::{self, Budget};
use crate::order::Order;
use crate::path::Path;
use crate::plan::{Arm, Follow, Settings, TIERS, Tier, check};
use crate::tries::{self, Bounds, Try};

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
/// When [`check`] refuses the plan, or `around` forbids a run ([`Around::forbids`]); nothing is sent then.
pub fn run(
    arms: &[Arm],
    settings: &Settings,
    around: &Around,
    path: &dyn Path,
    stop: &AtomicBool,
    said: &(dyn Fn(Try) + Sync),
) -> Result<Spent, String> {
    check(arms, settings)?;
    if let Some(why) = around.forbids() {
        return Err(why.into());
    }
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
        running.tier(tier, turns);
        spent.time[tier as usize] = began.elapsed();
        spent.bytes[tier as usize] = running.budget.spent(tier, path.crossed());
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

type Server = (SocketAddr, u8);

impl Shared<'_> {
    fn is_free(&self, server: Server, now: Instant, settings: &Settings) -> bool {
        (settings.arms_share_servers || !self.busy.contains(&server))
            && self.free.get(&server).is_none_or(|free| *free <= now)
    }

    fn take(&mut self, server: Server, now: Instant, settings: &Settings) {
        self.busy.insert(server);
        self.free.insert(server, now + settings.spacing);
    }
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
    fn tier(&self, tier: Tier, turns: Vec<Turn<'a>>) {
        let threads = self.settings.at_once.min(turns.len());
        let shared = Mutex::new(Shared {
            waiting: turns,
            ..Shared::default()
        });
        let changed = Condvar::new();
        std::thread::scope(|scope| {
            for _ in 0..threads {
                scope.spawn(|| {
                    while let Some(turn) = self.next(tier, &shared, &changed) {
                        self.take(turn, &shared);
                        hold(&shared).busy.remove(&turn.arm.remote_key());
                        changed.notify_all();
                    }
                });
            }
        });
    }

    /// The first turn whose server is free, once it is time; none when all are taken.
    fn next(&self, tier: Tier, shared: &Mutex<Shared<'a>>, changed: &Condvar) -> Option<Turn<'a>> {
        let mut now_shared = hold(shared);
        loop {
            if now_shared.waiting.is_empty() {
                return None;
            }
            let now = Instant::now();
            // Once nothing more will be run, nothing is waited for: the rest are given as not run at once.
            let over = self.stop.load(Ordering::Relaxed) || self.budget.past(tier, now);
            let ready = now_shared.waiting.iter().position(|turn| {
                over || now_shared.is_free(turn.arm.remote_key(), now, self.settings)
            });
            if let Some(place) = ready {
                let turn = now_shared.waiting.remove(place);
                now_shared.take(turn.arm.remote_key(), now, self.settings);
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
        let own = turn.arm.remote_key();
        let went = self.once(turn.arm, turn.round, None, shared);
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
            // One that would begin after the tier's time is over is given as not run now, not then.
            let at = ended + *delay;
            while !self.budget.past(turn.arm.tier, at)
                && !self.stop.load(Ordering::Relaxed)
                && let Some(left) = at
                    .checked_duration_since(Instant::now())
                    .filter(|left| !left.is_zero())
            {
                std::thread::sleep(left.min(LOOK));
            }
            let other = following.remote_key();
            if other != own {
                // Another server: its turn is waited for as anyone's.
                loop {
                    let now = Instant::now();
                    let mut now_shared = hold(shared);
                    if now_shared.is_free(other, now, self.settings)
                        || self.stop.load(Ordering::Relaxed)
                        || self.budget.past(turn.arm.tier, now)
                    {
                        now_shared.take(other, now, self.settings);
                        break;
                    }
                    drop(now_shared);
                    std::thread::sleep(LOOK);
                }
            }
            (self.said)(self.once(
                following,
                round,
                Some((&turn.arm.label, turn.arm.tier, at)),
                shared,
            ));
            if other != own {
                hold(shared).busy.remove(&other);
            }
        }
        // The spacing counts from the last of them.
        hold(shared)
            .free
            .insert(own, Instant::now() + self.settings.spacing);
    }

    /// One try. A follow-up (`after`: the arm that failed, its tier and the time meant) is held to the failed arm's
    /// tier, by whose clock it was planned.
    fn once(
        &self,
        arm: &Arm,
        round: u32,
        after: Option<(&str, Tier, Instant)>,
        shared: &Mutex<Shared<'a>>,
    ) -> Try {
        let silence = self.settings.silence;
        let aside = budget::at_most(&arm.what, silence);
        let tier = after.map_or(arm.tier, |(_, tier, _)| tier);
        let crossed = || self.path.crossed();
        let until = if self.stop.load(Ordering::Relaxed) {
            Err("stopped")
        } else if after.is_some_and(|(_, tier, at)| self.budget.past(tier, at)) {
            Err("time")
        } else {
            self.budget.begin(tier, aside, &crossed)
        };
        // It begins now, not before the wait for what others had set aside; and so does the server's spacing.
        let (at, now) = (self.began.elapsed(), Instant::now());
        let mut went = match until {
            Ok(until) => {
                hold(shared)
                    .free
                    .insert(arm.remote_key(), now + self.settings.spacing);
                let (bytes, reads) = budget::most(&arm.what);
                let over = || self.budget.over(tier, self.path.crossed());
                let until = until.min(now + self.settings.longest_try);
                let went = tries::run(
                    arm,
                    self.settings,
                    self.path,
                    Bounds {
                        until,
                        bytes,
                        reads,
                        over: &over,
                    },
                );
                let counted = self.path.crossed().is_some();
                self.budget.end(
                    tier,
                    aside,
                    budget::charge(&arm.what, &went, silence, counted),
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
        went.after = after.map(|(label, ..)| label.to_owned());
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
    use crate::plan::{Caps, What};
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
            spacing: Duration::from_secs(9),
            at_once: 2,
            silence: Duration::from_millis(200),
            longest_try: Duration::from_secs(1),
            second_answer: Duration::ZERO,
            caps: Caps::METERED,
            key: Vec::new(),
            arms_share_servers: false,
        }
    }

    fn arms(port: u16) -> [Arm; 1] {
        [Arm {
            label: "a".into(),
            tier: Tier::Udp,
            remote: ([127, 0, 0, 1], port).into(),
            what: What::Datagram {
                size: 100,
                late: Duration::ZERO,
            },
            control: None,
            follow: Some(Follow {
                arm: "a".into(),
                delays: vec![Duration::ZERO],
            }),
            only_after: false,
        }]
    }

    fn tries(port: u16, settings: &Settings, path: &dyn Path, stopped: bool) -> (Vec<Try>, Spent) {
        let said = Mutex::new(Vec::new());
        let spent = run(
            &arms(port),
            settings,
            &Around::default(),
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
    fn what_ends_on_the_phone_is_not_run_and_costs_nothing() {
        let listener = std::net::UdpSocket::bind("127.0.0.1:0");
        let port = listener
            .as_ref()
            .ok()
            .and_then(|socket| socket.local_addr().ok())
            .map_or(0, |at| at.port());
        let began = Instant::now();
        let (went, spent) = tries(port, &settings(), &Direct, true);
        assert_eq!(
            went.iter().map(|went| went.not_run).collect::<Vec<_>>(),
            [Some("stopped"); 3]
        );
        assert_eq!(spent.bytes, [0; 5]);
        assert!(
            began.elapsed() < Duration::from_secs(1),
            "a stopped run waits for no spacing"
        );
        let once = Settings {
            tries: 1,
            ..settings()
        };
        // No failure of the network's: nothing follows it, and nothing is charged.
        let (went, spent) = tries(port, &once, &Refuses, false);
        assert_eq!(
            went.iter()
                .map(|went| (went.not_run, went.how.as_str()))
                .collect::<Vec<_>>(),
            [(Some("socket"), "not run")]
        );
        assert_eq!(spent.bytes, [0; 5]);
        let heard = listener.and_then(|socket| {
            socket.set_nonblocking(true)?;
            socket.recv(&mut [0; 9])
        });
        assert!(heard.is_err(), "a datagram was sent");
    }

    #[test]
    fn a_portal_forbids_the_library_too() {
        let around = Around {
            captive_portal: Some(true),
            ..Around::default()
        };
        let said = |went: Try| assert_eq!(went.label, "", "a try was made");
        let end = run(
            &arms(9),
            &settings(),
            &around,
            &Direct,
            &AtomicBool::new(false),
            &said,
        );
        assert_eq!(end, Err("captive portal".into()));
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
