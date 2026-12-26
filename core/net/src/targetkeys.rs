//! The Oblivious DoH targets' keys, and when one is asked for (ADR 0042, point 5, as amended on 2026-12-23). Pure: the
//! engine hands it the time and what each fetch gave, asks it what to do for a target, and carries the fetches.
//!
//! **A target's key is the one fetched in this run.** Targets make a new key about every day, so the pack's copy is old a
//! day after the pack is made: a pair whose target's key was not fetched has none.
//!
//! **While no pair has a key that works, a key is fetched now, and the names wait for it:** [`WAIT`] at most from the
//! fetch's begin, [`WAIT_AGAIN`] after a fetch that failed. A pair whose wait ended without a key is not asked for that
//! name; what the direct pairs may take together, their waits included, is the resolver's to bound (`PAIRS_TIME`).
//! **While another pair carries the names,** the fetch waits a random time of minutes, so that what it shows a target, the
//! phone's address, comes apart in time from a name (W8's fix round, review S-C2). It is made then by the next lookup that
//! goes by a pair, which does not wait for it: with no lookup nothing is fetched, and no timer runs.
//!
//! **A key is lost by its target's 401,** and only the key that met it: the 401 of a query sealed to a key held before says
//! nothing of the one held now. A key older than [`YOUNG`] is then fetched again at once where no pair is left. One younger
//! counts as a fetch that failed, as does a fetch that brings none: the next is made after 15 s, a minute, 5, 10, 20 and 40
//! minutes, then an hour, or at once after a change that may let it through ([`Keys::again`]). So a target that refuses
//! every key it gives is asked ever less often, and one that refuses each after [`YOUNG`] once in that time at most.
//!
//! **A question that goes through the user's tool alone** (a chained app's) has the key fetched through the tool alone,
//! once in [`TOOL_AGAIN`] where that fails. Such a fetch is apart from the others: it may bring nothing where a direct one
//! would, so no direct app's name waits for it, and what fails there counts for nothing here.
//!
//! **The times are since the phone started, its sleep included** (`CLOCK_BOOTTIME`, [`crate::engine::Clock`]): targets
//! change their keys while the phone sleeps, and a key fetched in the evening is no young one in the morning.
//!
//! Kept in memory only, and handed from one engine to the next in it: on the phone's storage a key would tell when the
//! network part last ran.

use crate::odoh::TargetKey;
use std::time::Duration;

/// How long a name waits for the key of its pair's target, at most, from the fetch's begin.
pub const WAIT: Duration = Duration::from_secs(2);
/// The same after a fetch that failed: names have gone by a way below since.
pub const WAIT_AGAIN: Duration = Duration::from_secs(1);
/// How old a key is at least when a 401 to it is taken for the target's daily change.
pub const YOUNG: Duration = Duration::from_mins(10);
/// How often a target's 401s call for its key at most, while another pair carries the names.
pub const CALLED_EVERY: Duration = Duration::from_hours(4);
/// How long after a fetch through the tool alone that failed the next one is made.
pub const TOOL_AGAIN: Duration = Duration::from_secs(15);
/// The most between a fetch that brought no key and the next one where no way is asked but the pairs ([`Keys::alone`]).
pub const AGAIN_ALONE: Duration = Duration::from_mins(1);
/// How long after a fetch that failed the next one is made, in seconds; the last again and again.
const AGAIN_AFTER: [u64; 7] = [15, 60, 300, 600, 1_200, 2_400, 3_600];

/// What to do for a target's key.
#[derive(Clone, Debug, PartialEq, Eq)]
pub enum Want {
    /// The key is here.
    Key(TargetKey),
    /// Fetch it now, and wait for it so long.
    Fetch(Duration, Mark),
    /// It is being fetched: wait for it so long.
    Wait(Duration),
    /// Fetch it now, and do not wait.
    Aside(Mark),
    /// Neither: not yet time for a fetch, or the wait for the one under way is over.
    No,
}

/// Which table of targets a fetch was made for, and on which network: what [`Keys::got`] and [`Keys::failed`] go by.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub struct Mark {
    table: u64,
    network: u64,
}

/// What a lookup asks a key for.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub struct Need {
    /// The name waits for it: no other pair carries the names, or this one is asked beside one that does not answer.
    pub now: bool,
    /// The question goes through the user's tool alone, and so does the fetch.
    pub tool_only: bool,
}

/// One target's.
#[derive(Clone, Debug, Default)]
struct One {
    key: Option<TargetKey>,
    /// When the key was fetched; unknown, and so taken for old, of a key from the engine before.
    fetched: Option<Duration>,
    /// Since when a fetch is under way, and on which network.
    fetching: Option<(Duration, u64)>,
    /// The same of a fetch through the tool alone.
    by_tool: Option<(Duration, u64)>,
    /// The fetches that failed in a row, and when the next may be made for it.
    failures: usize,
    again: Option<Duration>,
    /// When the next fetch through the tool alone may be made after one that failed.
    tool_again: Option<Duration>,
    /// While another pair carries the names: when the fetch is made aside.
    later: Option<Duration>,
    /// When a 401 last called for the key while another pair carried the names.
    called: Option<Duration>,
    /// The key was lost by a 401.
    refused: bool,
}

impl One {
    fn fails(&mut self, now: Duration) {
        let after = AGAIN_AFTER[self.failures.min(AGAIN_AFTER.len() - 1)];
        self.failures += 1;
        self.again = Some(now.saturating_add(Duration::from_secs(after)));
    }
}

/// The keys of the targets, by their place in the data pack's table.
#[derive(Debug, Default)]
pub struct Keys {
    targets: Vec<(usize, One)>,
    mark: Mark,
    /// Nothing is asked below the pairs ([`Keys::alone`]).
    alone: bool,
}

impl Keys {
    /// Whether nothing is asked below the pairs ("Only Oblivious `DoH`"): names then wait for no way but the key, so a fetch
    /// that brought none, as after a target's outage, is made again within [`AGAIN_ALONE`], not up to an hour later. Only
    /// that: after a key that its target refused, the waits stay as they are. A target that refuses every key on purpose has
    /// a name in its hands each time, beside the phone's address that the next fetch shows it, six times an hour at the most;
    /// with a minute it would be sixty. [`Keys::clear`] leaves this as it is.
    pub fn alone(&mut self, alone: bool) {
        self.alone = alone;
    }

    fn get(&self, target: usize) -> Option<&One> {
        self.targets
            .iter()
            .find(|(t, _)| *t == target)
            .map(|(_, one)| one)
    }

    fn of(&mut self, target: usize) -> &mut One {
        let at = self.targets.iter().position(|(t, _)| *t == target);
        let at = at.unwrap_or_else(|| {
            self.targets.push((target, One::default()));
            self.targets.len() - 1
        });
        &mut self.targets[at].1
    }

    /// Whether the target's key is here.
    #[must_use]
    pub fn has(&self, target: usize) -> bool {
        self.get(target).is_some_and(|one| one.key.is_some())
    }

    /// Whether `key` is the target's held now, and was fetched within [`YOUNG`].
    #[must_use]
    pub fn young(&self, target: usize, key: &TargetKey, now: Duration) -> bool {
        let held = self.get(target).filter(|one| one.key.as_ref() == Some(key));
        held.and_then(|one| one.fetched)
            .is_some_and(|at| now < at.saturating_add(YOUNG))
    }

    /// Whether the target's key was lost by a 401 while another pair carried the names: its fetch waits its minutes also
    /// for a name asked by the pair beside another, or the target would tie that very name to the phone's address by
    /// refusing it (review S-C2).
    #[must_use]
    pub fn put_off(&self, target: usize) -> bool {
        self.get(target)
            .is_some_and(|one| one.refused && one.later.is_some())
    }

    /// What to do for the key of `target` at `now`: at once and with a wait where the lookup `need`s it now; else aside,
    /// once its time has come. A fetch still under way on the network before this one, whose wait is over, is none.
    pub fn want(&mut self, target: usize, need: Need, now: Duration) -> Want {
        let mark = self.mark;
        let one = self.of(target);
        if let Some(key) = &one.key {
            return Want::Key(key.clone());
        }
        let wait = if one.failures == 0 { WAIT } else { WAIT_AGAIN };
        let under_way = one
            .fetching
            .or_else(|| one.by_tool.filter(|_| need.tool_only));
        if let Some((began, network)) = under_way {
            let left = began.saturating_add(wait).saturating_sub(now);
            if need.now && !left.is_zero() {
                return Want::Wait(left);
            }
            if !left.is_zero() || network == mark.network {
                return Want::No;
            }
        }
        let later = one.later.filter(|_| !need.now);
        let tool_again = one.tool_again.filter(|_| need.tool_only);
        let next = one.again.max(later).max(tool_again);
        if next.is_some_and(|at| now < at) {
            return Want::No;
        }
        let slot = if need.tool_only {
            &mut one.by_tool
        } else {
            &mut one.fetching
        };
        *slot = Some((now, mark.network));
        if need.now {
            Want::Fetch(wait, mark)
        } else {
            Want::Aside(mark)
        }
    }

    /// A fetch made at `mark` brought `key`. Whether it is held: not where the table of targets is another now.
    pub fn got(&mut self, target: usize, key: TargetKey, mark: Mark, now: Duration) -> bool {
        if mark.table != self.mark.table {
            return false;
        }
        let one = self.of(target);
        *one = One {
            key: Some(key),
            fetched: Some(now),
            failures: one.failures,
            called: one.called,
            ..One::default()
        };
        true
    }

    /// A fetch made at `mark`, through the tool alone or not, brought none. It counts only on the network it was made on:
    /// after a change the next is made at once.
    pub fn failed(&mut self, target: usize, tool_only: bool, mark: Mark, now: Duration) {
        if mark.table != self.mark.table {
            return;
        }
        let here = mark.network == self.mark.network;
        let most = if self.alone {
            AGAIN_ALONE
        } else {
            Duration::MAX
        };
        let one = self.of(target);
        let slot = if tool_only {
            &mut one.by_tool
        } else {
            &mut one.fetching
        };
        // Another may be under way since, on the network of now.
        if slot.is_some_and(|(_, network)| network == mark.network) {
            *slot = None;
        }
        match (here, tool_only) {
            (false, _) => {}
            (true, true) => one.tool_again = Some(now.saturating_add(TOOL_AGAIN)),
            (true, false) => {
                one.fails(now);
                one.again = one.again.map(|at| at.min(now.saturating_add(most)));
            }
        }
    }

    /// `target` answered to a query sealed to `key` that it holds another. Where that is still the key held it goes, and
    /// the next is fetched by what [`Keys::want`] says; while another pair carries the names (`carried`), `delay` from now,
    /// and at most once in [`CALLED_EVERY`].
    pub fn refused(
        &mut self,
        target: usize,
        key: &TargetKey,
        carried: bool,
        delay: Duration,
        now: Duration,
    ) {
        let young = self.young(target, key, now);
        let one = self.of(target);
        if one.key.as_ref() != Some(key) {
            return;
        }
        one.key = None;
        one.refused = true;
        if young {
            one.fails(now);
        } else {
            one.failures = 0;
            one.again = None;
        }
        one.later = carried.then(|| {
            let bound = one.called.map(|at| at.saturating_add(CALLED_EVERY));
            let at = now.saturating_add(delay).max(bound.unwrap_or(now));
            one.called = Some(at);
            at
        });
    }

    /// The key of `target`, which no name needs yet, is fetched aside `delay` from now, if it is not here, under way or
    /// waiting for its time already.
    pub fn plan(&mut self, target: usize, delay: Duration, now: Duration) {
        let one = self.of(target);
        if one.key.is_none() && one.fetching.is_none() && one.later.is_none() {
            one.later = Some(now.saturating_add(delay));
        }
    }

    /// Something changed that may let a fetch through: another network, a portal's sign-in, a proxy's way or a tool. What
    /// failed is tried again at once; a fetch that waits for its time comes `delay` from now at the latest. The keys and
    /// the fetches under way stay.
    pub fn again(&mut self, delay: Duration, now: Duration) {
        self.mark.network = self.mark.network.wrapping_add(1);
        for (_, one) in &mut self.targets {
            one.failures = 0;
            one.again = None;
            one.tool_again = None;
            one.called = None;
            one.later = one.later.map(|at| at.min(now.saturating_add(delay)));
        }
    }

    /// Another table of targets: every key goes, and what is under way counts for nothing.
    pub fn clear(&mut self) {
        self.targets.clear();
        self.mark.table = self.mark.table.wrapping_add(1);
    }

    /// The keys here, by target, for the engine that takes over.
    #[must_use]
    pub fn held(&self) -> Vec<(usize, TargetKey)> {
        let held = |(t, one): &(usize, One)| one.key.clone().map(|key| (*t, key));
        self.targets.iter().filter_map(held).collect()
    }

    /// A key from the engine before this one.
    pub fn take_over(&mut self, target: usize, key: TargetKey) {
        self.of(target).key = Some(key);
    }

    /// For the status: how long until the key of `target` may be fetched again, where it was lost by a 401 or its fetch
    /// failed; `None` where it is here or was never missed.
    #[must_use]
    pub fn missing(&self, target: usize, now: Duration) -> Option<Duration> {
        let one = self.get(target)?;
        let missed = one.key.is_none() && (one.refused || one.failures > 0);
        missed.then(|| {
            let next = one.again.max(one.later);
            next.map_or(Duration::ZERO, |at| at.saturating_sub(now))
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::odoh::tests::target;

    fn key(n: u8) -> TargetKey {
        TargetKey::parse(&target(&[n; 32]).1).unwrap_or_else(|| unreachable!("a key"))
    }

    /// The phone has run for ten days.
    const START: Duration = Duration::from_hours(240);
    const MINUTES: Duration = Duration::from_mins(5);
    const DAY: Duration = Duration::from_hours(24);
    /// A name that waits for the key, one that does not, and a chained app's.
    const NOW: Need = Need {
        now: true,
        tool_only: false,
    };
    const NOT_NOW: Need = Need {
        now: false,
        tool_only: false,
    };
    const BY_TOOL: Need = Need {
        now: true,
        tool_only: true,
    };

    fn mark(want: &Want) -> Mark {
        match want {
            Want::Fetch(_, mark) | Want::Aside(mark) => *mark,
            other => unreachable!("no fetch: {other:?}"),
        }
    }

    /// The keys with `n` for the target 0, fetched at `at`.
    fn holding(n: u8, at: Duration) -> Keys {
        let mut keys = Keys::default();
        let want = keys.want(0, NOW, at);
        assert!(keys.got(0, key(n), mark(&want), at));
        keys
    }

    /// The times ADR 0042, point 5, gives, and PRIVACY.md with it.
    #[test]
    fn the_times_are_those_the_decision_gives() {
        assert_eq!(WAIT.as_secs(), 2);
        assert_eq!(YOUNG.as_secs(), 10 * 60);
        assert_eq!(CALLED_EVERY.as_secs(), 4 * 3_600);
        assert_eq!(TOOL_AGAIN.as_secs(), 15);
    }

    #[test]
    fn a_key_needed_is_fetched_once_and_waited_for_two_seconds_from_the_fetch() {
        let mut keys = Keys::default();
        let at = START;
        let want = keys.want(0, NOW, at);
        assert_eq!(want, Want::Fetch(WAIT, Mark::default()));
        let soon = at + Duration::from_millis(1_500);
        assert_eq!(
            keys.want(0, NOW, soon),
            Want::Wait(Duration::from_millis(500))
        );
        assert_eq!(
            keys.want(0, NOW, at + WAIT),
            Want::No,
            "one fetch, one wait"
        );
        assert_eq!(keys.missing(0, soon), None, "never missed yet");
        // Late, and still the key.
        assert!(keys.got(0, key(1), mark(&want), at + WAIT));
        assert_eq!(keys.want(0, NOW, at + WAIT), Want::Key(key(1)));
        assert!(keys.has(0) && !keys.has(1));
    }

    #[test]
    fn a_fetch_that_failed_ends_the_wait_and_comes_again_ever_later() {
        let mut keys = Keys::default();
        let mut at = START;
        for (i, after) in AGAIN_AFTER.iter().chain([&3_600, &3_600]).enumerate() {
            let most = Duration::from_secs(if i == 0 { 2 } else { 1 });
            let want = keys.want(0, NOW, at);
            assert_eq!(want, Want::Fetch(most, Mark::default()), "try {i}");
            keys.failed(0, false, mark(&want), at);
            let after = Duration::from_secs(*after);
            assert_eq!(keys.missing(0, at), Some(after));
            // Nor aside, for a name that does not wait: its time is the later of the two.
            for need in [NOW, NOT_NOW, BY_TOOL] {
                assert_eq!(keys.want(0, need, at), Want::No);
                let before = at + after.mul_f32(0.99);
                assert_eq!(keys.want(0, need, before), Want::No, "after try {i}");
            }
            at += after;
        }
    }

    #[test]
    fn a_change_that_may_let_a_fetch_through_makes_the_next_at_once() {
        let mut keys = Keys::default();
        let at = START;
        let first = mark(&keys.want(0, NOW, at));
        keys.failed(0, false, first, at);
        keys.again(MINUTES, at);
        let second = keys.want(0, NOW, at);
        assert_eq!(
            second,
            Want::Fetch(
                WAIT,
                Mark {
                    table: 0,
                    network: 1
                }
            )
        );
        // Under way across a change, it is no second fetch; failed, it counts for nothing on the new network.
        keys.again(MINUTES, at);
        assert_eq!(keys.want(0, NOW, at), Want::Wait(WAIT));
        keys.failed(0, false, mark(&second), at);
        assert!(matches!(keys.want(0, NOW, at), Want::Fetch(..)));
    }

    /// A fetch that hangs on the network before does not keep the new one's names from their key once its wait is over; what
    /// becomes of it then says nothing of the fetch made since.
    #[test]
    fn a_fetch_that_hangs_on_the_network_before_is_made_again_on_this_one() {
        let mut keys = Keys::default();
        let old = mark(&keys.want(0, NOW, START));
        let late = START + WAIT;
        assert_eq!(keys.want(0, NOW, late), Want::No, "the same network");
        keys.again(MINUTES, late);
        let new = keys.want(0, NOW, late);
        assert!(matches!(new, Want::Fetch(..)));
        keys.failed(0, false, old, late);
        assert_eq!(keys.want(0, NOW, late), Want::Wait(WAIT), "still under way");
        assert_eq!(keys.missing(0, late), None);
        keys.failed(0, false, mark(&new), late);
        assert_eq!(keys.missing(0, late), Some(Duration::from_secs(15)));
    }

    /// The daily change with no other pair left: at once. Again within ten minutes, it is a fetch that failed, so a target
    /// that refuses every key it gives is asked ever less often.
    #[test]
    fn a_key_refused_with_no_pair_left_is_fetched_at_once_but_a_young_one_ever_later() {
        let mut keys = holding(1, START);
        let next = START + DAY;
        assert!(keys.young(0, &key(1), START));
        assert!(!keys.young(0, &key(1), next));
        keys.refused(0, &key(1), false, MINUTES, next);
        assert!(!keys.has(0));
        assert_eq!(keys.missing(0, next), Some(Duration::ZERO));
        let mut now = next;
        for after in AGAIN_AFTER {
            let want = keys.want(0, NOW, now);
            assert!(matches!(want, Want::Fetch(..)));
            keys.got(0, key(2), mark(&want), now);
            assert!(keys.young(0, &key(2), now));
            assert!(!keys.young(0, &key(1), now), "held no more");
            keys.refused(0, &key(2), false, MINUTES, now);
            let after = Duration::from_secs(after);
            assert_eq!(keys.missing(0, now), Some(after), "ever later");
            assert_eq!(keys.want(0, NOW, now), Want::No);
            now += after;
        }
        let want = keys.want(0, NOW, now);
        keys.got(0, key(3), mark(&want), now);
        keys.refused(0, &key(3), false, MINUTES, now + YOUNG);
        assert!(
            matches!(keys.want(0, NOW, now + YOUNG), Want::Fetch(..)),
            "it served"
        );
    }

    #[test]
    fn a_401_to_a_key_held_before_says_nothing_of_the_one_held_now() {
        let mut keys = holding(2, START);
        keys.refused(0, &key(1), false, MINUTES, START);
        assert_eq!(keys.want(0, NOW, START), Want::Key(key(2)));
        assert_eq!(keys.missing(0, START), None);
    }

    /// While another pair carries the names the fetch comes minutes later, aside, and by a 401 once in four hours; a name
    /// that needs the key does not wait for that time.
    #[test]
    fn while_another_pair_carries_the_names_the_fetch_waits_its_time() {
        let mut keys = holding(1, START);
        let next = START + DAY;
        assert!(!keys.put_off(0));
        keys.refused(0, &key(1), true, MINUTES, next);
        assert!(keys.put_off(0));
        assert_eq!(keys.want(0, NOT_NOW, next), Want::No);
        assert_eq!(keys.missing(0, next), Some(MINUTES));
        let due = next + MINUTES;
        let want = keys.want(0, NOT_NOW, due);
        assert!(matches!(want, Want::Aside(_)));
        assert_eq!(keys.want(0, NOT_NOW, due), Want::No, "one fetch");
        keys.got(0, key(2), mark(&want), due);
        assert!(!keys.put_off(0));
        // Changed again an hour later: not before four hours after the first.
        let again = due + Duration::from_hours(1);
        keys.refused(0, &key(2), true, MINUTES, again);
        assert_eq!(keys.missing(0, again), Some(Duration::from_hours(3)));
        assert_eq!(keys.want(0, NOT_NOW, again + MINUTES), Want::No);
        assert!(
            matches!(keys.want(0, NOW, again), Want::Fetch(..)),
            "needed now"
        );
        // Refused with no other pair left, nothing puts it off.
        let mut keys = holding(1, START);
        keys.refused(0, &key(1), false, MINUTES, next);
        assert!(!keys.put_off(0));
    }

    #[test]
    fn a_key_no_name_needs_yet_is_planned_once_and_a_new_network_does_not_put_it_off() {
        let at = START;
        let mut keys = holding(1, at);
        keys.plan(1, MINUTES, at);
        keys.plan(1, DAY, at);
        keys.plan(0, MINUTES, at);
        assert_eq!(keys.want(1, NOT_NOW, at), Want::No);
        assert_eq!(keys.missing(1, at), None, "not missed");
        assert!(!keys.put_off(1), "planned, and lost by no 401");
        keys.again(DAY, at);
        let before = at + MINUTES.mul_f32(0.99);
        assert_eq!(keys.want(1, NOT_NOW, before), Want::No);
        assert!(matches!(
            keys.want(1, NOT_NOW, at + MINUTES),
            Want::Aside(_)
        ));
        assert_eq!(
            keys.want(0, NOT_NOW, at),
            Want::Key(key(1)),
            "a new network keeps the keys"
        );
    }

    /// The four hours are of one network: on another the fetch that waits for them comes within its minutes, and the next
    /// 401 begins them anew.
    #[test]
    fn a_new_network_ends_the_four_hours() {
        let mut keys = holding(1, START);
        keys.refused(0, &key(1), true, MINUTES, START + DAY);
        let due = START + DAY + MINUTES;
        let want = keys.want(0, NOT_NOW, due);
        keys.got(0, key(2), mark(&want), due);
        let next = due + Duration::from_hours(1);
        keys.refused(0, &key(2), true, MINUTES, next);
        assert_eq!(keys.missing(0, next), Some(Duration::from_hours(3)));
        keys.again(MINUTES, next);
        assert_eq!(keys.missing(0, next), Some(MINUTES));
        let want = keys.want(0, NOT_NOW, next + MINUTES);
        keys.got(0, key(3), mark(&want), next + MINUTES);
        let next = next + Duration::from_hours(1);
        keys.again(MINUTES, next);
        keys.refused(0, &key(3), true, MINUTES, next);
        assert_eq!(keys.missing(0, next), Some(MINUTES));
    }

    /// A fetch through the tool alone is apart from the others: a direct app's name neither waits for it nor is kept by its
    /// failure, and it comes again after fifteen seconds, or at once after a change.
    #[test]
    fn a_fetch_through_the_tool_alone_keeps_no_other_from_the_key() {
        let mut keys = Keys::default();
        let at = START;
        let by_tool = keys.want(0, BY_TOOL, at);
        assert!(matches!(by_tool, Want::Fetch(..)));
        assert_eq!(keys.want(0, BY_TOOL, at), Want::Wait(WAIT), "one of them");
        let own = keys.want(0, NOW, at + WAIT);
        assert!(matches!(own, Want::Fetch(..)), "its own");
        keys.failed(0, true, mark(&by_tool), at + WAIT);
        assert_eq!(keys.want(0, NOW, at + WAIT), Want::Wait(WAIT));
        // A chained app's question waits for whichever is under way.
        assert_eq!(keys.want(0, BY_TOOL, at + WAIT), Want::Wait(WAIT));

        let mut keys = Keys::default();
        let failed = |keys: &mut Keys, at| {
            let want = keys.want(0, BY_TOOL, at);
            assert!(matches!(want, Want::Fetch(..)));
            keys.failed(0, true, mark(&want), at);
            assert_eq!(keys.want(0, BY_TOOL, at + TOOL_AGAIN / 2), Want::No);
        };
        failed(&mut keys, at);
        assert_eq!(keys.missing(0, at), None, "it counts for nothing here");
        failed(&mut keys, at + TOOL_AGAIN);
        keys.again(MINUTES, at + TOOL_AGAIN);
        failed(&mut keys, at + TOOL_AGAIN);
        assert!(matches!(
            keys.want(0, NOW, at + TOOL_AGAIN),
            Want::Fetch(..)
        ));
    }

    #[test]
    fn another_table_takes_no_key_of_the_one_before_and_an_engine_hands_its_keys_on() {
        let at = START;
        let mut keys = holding(1, at);
        assert_eq!(keys.held(), [(0, key(1))]);
        let old = mark(&keys.want(1, NOW, at));
        keys.clear();
        assert_eq!(keys.held(), []);
        assert!(!keys.got(1, key(2), old, at));
        keys.failed(1, false, old, at);
        assert_eq!(keys.missing(1, at), None);
        // Handed on, a key of unknown age: refused, it is fetched at once.
        keys.take_over(0, key(3));
        assert_eq!(keys.want(0, NOW, at), Want::Key(key(3)));
        assert!(!keys.young(0, &key(3), at));
        keys.refused(0, &key(3), false, MINUTES, at);
        assert!(matches!(keys.want(0, NOW, at), Want::Fetch(..)));
    }

    /// A clock that cannot be read says the longest time there is ([`crate::engine::Clock`]): nothing overflows, and a key
    /// is still fetched.
    #[test]
    fn a_clock_that_cannot_be_read_keeps_no_key_away() {
        let mut keys = Keys::default();
        let want = keys.want(0, NOW, Duration::MAX);
        keys.failed(0, false, mark(&want), Duration::MAX);
        let want = keys.want(0, NOW, Duration::MAX);
        assert!(keys.got(0, key(1), mark(&want), Duration::MAX));
        keys.refused(0, &key(1), true, MINUTES, Duration::MAX);
        keys.plan(1, MINUTES, Duration::MAX);
        keys.again(MINUTES, Duration::MAX);
        assert!(matches!(keys.want(0, NOW, Duration::MAX), Want::Fetch(..)));
    }

    /// With nothing below the pairs a fetch that brought no key is made again within a minute. A target that refuses every
    /// key gets no more of them for it, each beside a name in its hands (the audit's trial D: 6 an hour, 61 with a cap there).
    #[test]
    fn with_nothing_below_only_a_fetch_that_brought_no_key_is_made_again_within_a_minute() {
        let need = Need {
            now: true,
            tool_only: false,
        };
        let fetches = |alone: bool, brings: bool| {
            let mut keys = Keys::default();
            keys.alone(alone);
            keys.clear();
            let mut fetches = 0;
            for n in 0..720 {
                let now = START + Duration::from_secs(5 * n);
                if let Want::Fetch(_, mark) = keys.want(0, need, now) {
                    fetches += 1;
                    if brings {
                        assert!(keys.got(0, key(1), mark, now));
                        keys.refused(0, &key(1), false, Duration::ZERO, now);
                    } else {
                        keys.failed(0, false, mark, now);
                    }
                }
            }
            fetches
        };
        assert_eq!((fetches(false, true), fetches(true, true)), (6, 6));
        assert_eq!((fetches(false, false), fetches(true, false)), (6, 61));
    }
}
