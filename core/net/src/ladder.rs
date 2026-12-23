//! The order in which the network part tries the encrypted ways for a direct app's name, and what it learns while it
//! does (W8, part 1, ADR 0042, "How it is built", points 6 and 7). Pure: the engine hands it the time and what each
//! attempt gave, and asks it what to try.
//!
//! **The order, by privacy.** The user's own resolver when there is one; Oblivious DoH through the pairs (first,
//! or next after the user's resolver failed: W8's fix round, review R-M1); then, while the user's tool is on,
//! Oblivious DoH through the tool; then DoH directly to the targets' own operators; then the presets that filter
//! nothing; the network's resolver last, and never in the strict setting. With "only this resolver" the user's
//! resolver is the only step, and the network's resolver is never asked either. The network part learns only within a
//! rung (which pair or endpoint answered last on this network, tried first next), never across rungs, and climbs back
//! up as soon as a higher rung answers: a rung below is used only while every step above is held, or on trial.
//!
//! **On trial.** A step whose hold has ended is on trial until it answers: it is asked in its place, before the rungs
//! below, but where a way below is known to answer (its rung has answered since any rung above did, and the step has not
//! failed since), the lookup goes on to that way once the steps on trial have had [`TRIAL`] together and holds them again
//! ([`Ladder::overdue`]). Where none is, but a second rung has failed on this network too, it goes on in the same way to
//! the first way below that has not failed here. What the steps on trial still say counts: a late answer ends the hold
//! ([`Ladder::release`]). Until 2026-12-23 a lookup waited out every step whose hold had ended, on a network that still
//! dropped them 4.5 s three times over, 11.5 s in all, before the way that had answered the lookup before (CI run
//! 51251202579); and until 2026-12-24 the second lookup on such a network could spend all its tries on the steps that the
//! first had held, nine seconds more, and never come to the ways below (CI run 51393811789).
//!
//! **Holds.** A step that timed out, or was refused, or answered with an error, is held for a short back-off,
//! doubling from [`BACKOFF_FIRST`] to [`BACKOFF_MOST`]; one whose connection was reset or whose answer was
//! tampered with (a certificate that does not check) is held [`HOLD_TAMPERED`], as long as a measured censor
//! keeps blocking after it struck (FOCI 2025: up to 360 s). Failures count on every network, whatever Android says of
//! it: a network that blocks Android's own connectivity check but carries the internet would otherwise have every
//! lookup wait out the steps a censor drops, never reaching the rungs below that answer (measured on 2026-12-11: 0 of
//! 9 lookups answered on an emulator whose network Android never validated, 20 of 20 on one it did), and a network
//! can make Android say it is behind a captive portal (an answer to Android's plain-HTTP check, or a capport API that
//! says captive), so a portal cannot be a reason to count nothing either (the fix's review, 2026-12-11). Behind a
//! portal, a reset or a certificate that does not check holds a step as briefly as a timeout, since a portal does that
//! to every connection. When the network becomes validated after a portal, or for the first time, the holds go but a
//! 401's ([`Ladder::network`]): they may be held for what the portal did. A change of network clears every hold and everything
//! learned: what the network part learns lives in memory only, for the network it is on, and is never keyed by a
//! network's name (a list of networks where encrypted DNS failed would be evidence in a phone search). An attempt
//! planned before such a change and ended after it records nothing: it was asked on the network before, or ran out
//! there what was left of its time ([`Ladder::epoch`]).

use std::time::{Duration, Instant};

/// The first back-off after a timeout, a refusal or an error.
pub const BACKOFF_FIRST: Duration = Duration::from_secs(5);
/// The longest back-off.
pub const BACKOFF_MOST: Duration = Duration::from_secs(60);
/// How long the steps on trial have, together, before a lookup goes on to a way below ([`Ladder::overdue`]): well past
/// an ODoH exchange's 250 to 300 ms on a cold connection (ADR 0042, point 4), and as long as a lookup of no app waits
/// before the tool's path (ADR 0058, decision 4).
pub const TRIAL: Duration = Duration::from_secs(1);
/// How long a step whose connection was reset, or whose answer was tampered with, is held.
pub const HOLD_TAMPERED: Duration = Duration::from_secs(360);
/// How long a pair whose target answered 401 is held while its key is fetched again, at most: the fetch, minutes
/// later, releases it ([`Ladder::release`]); a fetch that brings the same key keeps it held (W8's fix round).
pub const HOLD_KEY: Duration = Duration::from_hours(6);

/// One step of the ladder.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum Step {
    /// The user's own resolver.
    Choice,
    /// Oblivious DoH through the pair of this index, directly.
    Pair(usize),
    /// Oblivious DoH through the pair of this index, through the user's tool.
    PairThroughTool(usize),
    /// DoH directly to the operator of the target of this index.
    TargetDoh(usize),
    /// The preset of this index.
    Preset(usize),
}

/// The rungs, highest first.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, PartialOrd, Ord)]
pub enum Rung {
    /// The user's own resolver: a rung of its own, so that an answer of the pairs below never puts them first.
    Chosen,
    /// Oblivious DoH.
    First,
    /// Oblivious DoH through the user's tool.
    ThroughTool,
    /// DoH to the targets' own operators.
    TargetsDoh,
    /// The presets that filter nothing.
    Presets,
}

impl Step {
    /// The rung this step is on.
    #[must_use]
    pub fn rung(self) -> Rung {
        match self {
            Self::Choice => Rung::Chosen,
            Self::Pair(_) => Rung::First,
            Self::PairThroughTool(_) => Rung::ThroughTool,
            Self::TargetDoh(_) => Rung::TargetsDoh,
            Self::Preset(_) => Rung::Presets,
        }
    }
}

/// The user's own resolver in the ladder.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub enum Choose {
    /// None: Oblivious DoH first.
    #[default]
    No,
    /// The user's resolver first, then the rest of the order.
    First,
    /// "Only this resolver": nothing else is asked.
    Only,
}

/// What the ladder is made of now.
#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct Setup {
    /// Whether the user chose a resolver, and whether only it.
    pub choice: Choose,
    /// How many pairs there are.
    pub pairs: usize,
    /// Whether the user's tool is on.
    pub tool: bool,
    /// The targets whose operator's own DoH is a step, in order.
    pub target_doh: Vec<usize>,
    /// The presets that are steps, in order.
    pub presets: Vec<usize>,
    /// The strict setting: never the network's resolver for a name of the internet.
    pub strict: bool,
}

impl Setup {
    /// Every step, in the order of privacy, before what was learned.
    fn steps(&self) -> Vec<Step> {
        let mut steps = Vec::new();
        if self.choice != Choose::No {
            steps.push(Step::Choice);
            if self.choice == Choose::Only {
                return steps;
            }
        }
        steps.extend((0..self.pairs).map(Step::Pair));
        if self.tool {
            steps.extend((0..self.pairs).map(Step::PairThroughTool));
        }
        steps.extend(self.target_doh.iter().copied().map(Step::TargetDoh));
        steps.extend(self.presets.iter().copied().map(Step::Preset));
        steps
    }
}

/// How an attempt failed.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Failure {
    /// No answer in time, or no connection in time (dropped packets).
    Timeout,
    /// The connection was refused, or the server answered with an error or something that is not an answer.
    Refused,
    /// The connection was reset once the TLS hello was out, or the certificate did not check: what a censor
    /// does that blocks by server name, or one that answers in the server's place.
    Tampered,
    /// The target no longer holds the key the query was sealed to (HTTP 401): held [`HOLD_KEY`] while the key is
    /// fetched again, minutes later, apart from the lookup.
    Key,
}

/// What a held step waits for.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
struct Hold {
    until: Instant,
    backoff: Duration,
    /// A 401's: only the key's fetch ([`Ladder::release`]), an answer of the step ([`Ladder::answered`]),
    /// [`HOLD_KEY`] or a change of network ends it; no later failure of the step cuts it short ([`Ladder::failed`]).
    key: bool,
}

/// Which way answered last, for the network screen.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Now {
    /// Nothing asked yet on this network.
    Unknown,
    /// This step answered last.
    Way(Step),
    /// No encrypted way answered: the network's resolver did, outside the strict setting, since then.
    Fallback(Instant),
    /// No encrypted way answered, in the strict setting: the apps get "server failure", since then.
    Failing(Instant),
}

/// The ladder's state on the network the network part is on.
#[derive(Debug)]
pub struct Ladder {
    /// The steps held, each once: a few dozen at most, so a list (the native library's size counts, W8).
    holds: Vec<(Step, Hold)>,
    /// Within each rung, the step that answered last, by the rung's place.
    learned: [Option<Step>; 5],
    /// Whether each rung, by its place, has answered since any rung above it last did: what a rung answered before that
    /// says nothing of it now ([`Ladder::overdue`]).
    carried: [bool; 5],
    /// Android says the network beneath is behind a captive portal: a reset or a certificate that does not check holds
    /// a step as a refusal does.
    portal: bool,
    /// Android says it validated the network beneath.
    validated: bool,
    /// The next validation clears the holds: Android said the network is behind a captive portal since it last
    /// validated it, or has not validated it since the last change of network ([`Ladder::reset`]).
    clears_at_validation: bool,
    now: Now,
    /// Raised by each [`Ladder::reset`] and [`Ladder::forget`], and when the network becomes validated.
    epoch: u64,
}

impl Default for Ladder {
    fn default() -> Self {
        Self {
            holds: Vec::new(),
            learned: [None; 5],
            carried: [false; 5],
            portal: false,
            validated: true,
            clears_at_validation: true,
            now: Now::Unknown,
            epoch: 0,
        }
    }
}

impl Ladder {
    fn hold(&self, step: Step) -> Option<&Hold> {
        self.holds.iter().find(|(s, _)| *s == step).map(|(_, h)| h)
    }

    fn learned(&self, rung: Rung) -> Option<Step> {
        self.learned[rung as usize]
    }

    /// The steps to try now, in order: by rung, the one learned first within each, held ones left out.
    #[must_use]
    pub fn plan(&self, setup: &Setup, now: Instant) -> Vec<Step> {
        let open: Vec<Step> = setup
            .steps()
            .into_iter()
            .filter(|s| self.hold(*s).is_none_or(|h| h.until <= now))
            .collect();
        // The steps come in their rungs' order already: within each rung, the learned step first, the rest in
        // their order.
        let mut steps = Vec::with_capacity(open.len());
        for rung in [
            Rung::Chosen,
            Rung::First,
            Rung::ThroughTool,
            Rung::TargetsDoh,
            Rung::Presets,
        ] {
            let learned = self.learned(rung).filter(|l| open.contains(l));
            steps.extend(learned);
            steps.extend(
                open.iter()
                    .filter(|s| s.rung() == rung && Some(**s) != learned),
            );
        }
        steps
    }

    /// Whether `step` is on trial at `now`: its hold has ended, and it has not answered since.
    #[must_use]
    pub fn on_trial(&self, step: Step, now: Instant) -> bool {
        self.hold(step).is_some_and(|h| h.until <= now)
    }

    /// The steps `asked`, on trial, have not answered this lookup within [`TRIAL`], and `rest` is what is left of its plan:
    /// the place in it of the first way known to answer, for the lookup to go on to, and the steps asked are held again
    /// at `now`, as after a timeout. A way is known to answer where its rung has answered since any rung above it did.
    /// Without such a way, the place of the first one that has not failed on this network (never asked, or its last answer
    /// long ago), where a rung above it, other than that of the steps asked, has failed here too, by more than an old key (a
    /// 401 is an answer): then it is the network that stops them rather than one relay, and a lookup that waited each out
    /// would come to that way after its deadline. Without either nothing is held and nothing changes: the lookup waits on,
    /// since what is below may answer no better, and sees more. So it does where one of the steps asked has no hold any more:
    /// it has answered another lookup since.
    pub fn overdue(&mut self, asked: &[Step], rest: &[Step], now: Instant) -> Option<usize> {
        if asked.iter().any(|s| self.hold(*s).is_none()) {
            return None;
        }
        let known =
            |s: &Step| self.carried[s.rung() as usize] && self.learned(s.rung()) == Some(*s);
        let not_failed = |s: &Step| self.hold(*s).is_none();
        let another_rung_failed = |s: &Step| {
            self.holds.iter().any(|(held, hold)| {
                !hold.key
                    && (held.rung() as usize) < s.rung() as usize
                    && asked.iter().all(|a| a.rung() != held.rung())
            })
        };
        let next = rest.iter().position(known).or_else(|| {
            rest.iter()
                .position(not_failed)
                .filter(|&at| another_rung_failed(&rest[at]))
        })?;
        for &step in asked {
            self.failed(step, Failure::Timeout, now);
        }
        Some(next)
    }

    /// Whether the network's resolver may answer a name of the internet now: outside the strict setting and
    /// "only this resolver" only.
    #[must_use]
    pub fn network_allowed(setup: &Setup) -> bool {
        !setup.strict && setup.choice != Choose::Only
    }

    /// `step` failed by `failure` at `now`. Behind a captive portal, a reset or a certificate that does not check holds
    /// the step as a refusal does, from [`BACKOFF_FIRST`] doubling to [`BACKOFF_MOST`], not [`HOLD_TAMPERED`]: a
    /// portal does that to every connection, and the network is the one that says it is behind one. A 401 holds as
    /// anywhere: it is the target's own answer, inside TLS, which no portal can give. A hold still running stays as it
    /// is, but for a reset or a 401 that holds longer: the failure is of an attempt already on its way when the step was
    /// held, and says nothing new. It neither cuts the hold short (a 401's to a timeout's) nor doubles it: until
    /// 2026-12-23 an app's A and AAAA lookups that failed together held a step 10 s for one outage, and five lookups at
    /// once a minute (CI run 51237755030).
    pub fn failed(&mut self, step: Step, failure: Failure, now: Instant) {
        let failure = if self.portal && failure == Failure::Tampered {
            Failure::Refused
        } else {
            failure
        };
        let running = self.hold(step).filter(|h| h.until > now).map(|h| h.until);
        let before = self.hold(step).map(|h| h.backoff);
        let longer = failure == Failure::Tampered || failure == Failure::Key;
        let hold = if longer {
            Hold {
                until: now
                    + if failure == Failure::Key {
                        HOLD_KEY
                    } else {
                        HOLD_TAMPERED
                    },
                backoff: before.unwrap_or(BACKOFF_FIRST),
                key: failure == Failure::Key,
            }
        } else {
            let backoff = before.map_or(BACKOFF_FIRST, |b| (b * 2).min(BACKOFF_MOST));
            Hold {
                until: now + backoff,
                backoff,
                key: false,
            }
        };
        if running.is_some_and(|until| !longer || until >= hold.until) {
            return;
        }
        self.holds.retain(|(s, _)| *s != step);
        self.holds.push((step, hold));
        if self.learned(step.rung()) == Some(step) {
            self.learned[step.rung() as usize] = None;
        }
    }

    /// `step` is no longer held: its target's key came again.
    pub fn release(&mut self, step: Step) {
        self.holds.retain(|(s, _)| *s != step);
    }

    /// `step` is another now (the user chose another resolver): its hold and what was learned of it go, and it
    /// is no longer the way now. What an attempt planned before learns as it ends goes too ([`Ladder::epoch`]): the
    /// old resolver's late failure would hold the one the user just chose, often because the old one failed.
    pub fn forget(&mut self, step: Step) {
        self.epoch = self.epoch.wrapping_add(1);
        self.release(step);
        if self.learned(step.rung()) == Some(step) {
            self.learned[step.rung() as usize] = None;
        }
        if self.now == Now::Way(step) {
            self.now = Now::Unknown;
        }
    }

    /// `step` answered: it is no longer held, it is tried first within its rung, and it is the way now. What the rungs
    /// below answered before is old from here on.
    pub fn answered(&mut self, step: Step) {
        self.holds.retain(|(s, _)| *s != step);
        let rung = step.rung() as usize;
        self.learned[rung] = Some(step);
        self.carried[rung] = true;
        self.carried[rung + 1..].fill(false);
        self.now = Now::Way(step);
    }

    /// No encrypted way answered, and the network's resolver was asked (outside strict).
    pub fn fell_back(&mut self, now: Instant) {
        if !matches!(self.now, Now::Fallback(_)) {
            self.now = Now::Fallback(now);
        }
    }

    /// No encrypted way answered, in the strict setting.
    pub fn failing(&mut self, now: Instant) {
        if !matches!(self.now, Now::Failing(_)) {
            self.now = Now::Failing(now);
        }
    }

    /// What Android says of the network beneath: whether it is behind a captive portal (`portal`), behind which a reset
    /// or a certificate that does not check holds a step only as long as a refusal ([`Ladder::failed`]), and whether
    /// Android validated it (`validated`). Failures count either way: Android's check of the network may be what is
    /// blocked, and the network itself can make Android say it is behind a portal.
    ///
    /// When the network becomes validated after Android said it was behind a portal, or for the first time since the
    /// last change of network, every hold goes but a 401's: the steps tried in the seconds before Android found the
    /// portal, and while it lasted, are held for what the portal did (before it was found, a portal that answers TLS
    /// with its own certificate holds a step [`HOLD_TAMPERED`]; a portal also comes back on a network Android had
    /// validated, when a session ends), and once the user signed in they would send names to lower rungs for up to
    /// minutes. Validation lost and found again with no portal in between clears nothing: a network that makes Android
    /// check it again (a stall of its traffic) and fails one check would otherwise free, inside a censor's window, the
    /// steps the censor struck (the fix's review, 2026-12-11). A 401's hold stays: it is the target's own
    /// answer, inside TLS that Android's roots checked, which no portal can give, and the key's fetch ends it (ADR 0042,
    /// point 5); cleared here, the next lookup through the pair would only meet the 401 again. What was learned within
    /// each rung stays, since only a real answer teaches it and it never orders one rung before another, and so do the
    /// answers kept. An attempt planned before records nothing as it ends ([`Ladder::epoch`]): its failure may still be
    /// the portal's.
    pub fn network(&mut self, portal: bool, validated: bool) {
        self.clears_at_validation |= portal;
        if validated && !self.validated && self.clears_at_validation {
            self.holds.retain(|(_, h)| h.key);
            self.epoch = self.epoch.wrapping_add(1);
        }
        if validated {
            self.clears_at_validation = portal;
        }
        self.portal = portal;
        self.validated = validated;
    }

    /// Whether Android says the network beneath is behind a captive portal: a reset or a certificate that does not
    /// check holds a step only as long as a refusal while it is.
    #[must_use]
    pub fn portal(&self) -> bool {
        self.portal
    }

    /// Whether Android says it validated the network beneath.
    #[must_use]
    pub fn validated(&self) -> bool {
        self.validated
    }

    /// The network beneath changed, or the ways themselves did: every hold and everything learned goes, and so
    /// does what an attempt planned before learns as it ends ([`Ladder::epoch`]).
    pub fn reset(&mut self) {
        self.holds.clear();
        self.clears_at_validation = true;
        self.learned = [None; 5];
        self.carried = [false; 5];
        self.now = Now::Unknown;
        self.epoch = self.epoch.wrapping_add(1);
    }

    /// Which [`Ladder::reset`] or [`Ladder::forget`] the ladder is at, or which time the network became validated
    /// ([`Ladder::network`]). A lookup reads it with its [`Ladder::plan`], and records what each
    /// attempt gave ([`Ladder::failed`], [`Ladder::answered`]) only while it is the same: a reply that comes after a
    /// change of network is of the network before, or of a query asked again on the new one with what was left of
    /// its time, and says nothing of the ways there (the DoT crash's review, note 5, 2026-11-24).
    #[must_use]
    pub fn epoch(&self) -> u64 {
        self.epoch
    }

    /// Which way answered last.
    #[must_use]
    pub fn now(&self) -> Now {
        self.now
    }

    /// How many steps are held at `now`.
    #[must_use]
    pub fn held(&self, now: Instant) -> usize {
        self.holds.iter().filter(|(_, h)| h.until > now).count()
    }

    /// Every hold at `now`, for the status: its step, whether it is a 401's, and how long it still lasts, none for a step
    /// on trial.
    pub fn holds(&self, now: Instant) -> impl Iterator<Item = (Step, bool, Duration)> {
        self.holds
            .iter()
            .map(move |(s, h)| (*s, h.key, h.until.saturating_duration_since(now)))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn setup() -> Setup {
        Setup {
            choice: Choose::No,
            pairs: 2,
            tool: false,
            target_doh: vec![0, 1],
            presets: vec![3, 5],
            strict: false,
        }
    }

    #[test]
    fn a_reset_a_forgotten_step_or_validation_raises_the_epoch_and_nothing_else_does() {
        let mut ladder = Ladder::default();
        let at = Instant::now();
        let first = ladder.epoch();
        ladder.failed(Step::Pair(0), Failure::Tampered, at);
        ladder.answered(Step::Pair(1));
        ladder.release(Step::Pair(0));
        ladder.fell_back(at);
        ladder.network(false, false);
        ladder.network(true, false);
        ladder.network(false, false);
        assert_eq!(ladder.epoch(), first);
        ladder.reset();
        let second = ladder.epoch();
        assert_ne!(second, first);
        ladder.forget(Step::Choice);
        let third = ladder.epoch();
        assert_ne!(third, second);
        ladder.network(false, true);
        let fourth = ladder.epoch();
        assert_ne!(fourth, third, "the network became validated");
        ladder.network(false, true);
        assert_eq!(ladder.epoch(), fourth, "told again, it changed nothing");
    }

    #[test]
    fn the_order_is_odoh_then_targets_operators_then_presets() {
        let ladder = Ladder::default();
        let at = Instant::now();
        assert_eq!(
            ladder.plan(&setup(), at),
            [
                Step::Pair(0),
                Step::Pair(1),
                Step::TargetDoh(0),
                Step::TargetDoh(1),
                Step::Preset(3),
                Step::Preset(5)
            ]
        );
    }

    /// Review R-M1: after the user's resolver, Oblivious DoH, then the rest; the pairs answering never puts them
    /// before the user's resolver; "only this resolver" asks nothing else, the network's resolver included.
    #[test]
    fn the_users_choice_comes_first_then_odoh_then_the_tool() {
        let mut ladder = Ladder::default();
        let s = Setup {
            choice: Choose::First,
            tool: true,
            ..setup()
        };
        let at = Instant::now();
        assert_eq!(
            ladder.plan(&s, at)[..6],
            [
                Step::Choice,
                Step::Pair(0),
                Step::Pair(1),
                Step::PairThroughTool(0),
                Step::PairThroughTool(1),
                Step::TargetDoh(0)
            ]
        );
        ladder.failed(Step::Choice, Failure::Timeout, at);
        ladder.answered(Step::Pair(1));
        assert_eq!(
            ladder.plan(&s, at + BACKOFF_FIRST)[..2],
            [Step::Choice, Step::Pair(1)]
        );
        let only = Setup {
            choice: Choose::Only,
            ..s.clone()
        };
        assert_eq!(ladder.plan(&only, at + BACKOFF_FIRST), [Step::Choice]);
        assert!(!Ladder::network_allowed(&only));
        assert!(Ladder::network_allowed(&s));
        let without_choice = Setup {
            tool: true,
            ..setup()
        };
        assert_eq!(
            Ladder::default().plan(&without_choice, Instant::now())[..3],
            [Step::Pair(0), Step::Pair(1), Step::PairThroughTool(0)]
        );
    }

    #[test]
    fn a_timeout_backs_off_briefly_and_doubles_to_a_minute() {
        let mut ladder = Ladder::default();
        let at = Instant::now();
        ladder.failed(Step::Pair(0), Failure::Timeout, at);
        assert_eq!(ladder.plan(&setup(), at)[0], Step::Pair(1));
        assert_eq!(
            ladder.plan(&setup(), at + BACKOFF_FIRST)[0],
            Step::Pair(0),
            "back after 5 s"
        );
        // Again each time its hold ends: 10, 20, 40 and 60 s, then 60 s each time.
        let mut last = at + BACKOFF_FIRST;
        for hold in [10, 20, 40, 60, 60, 60] {
            ladder.failed(Step::Pair(0), Failure::Timeout, last);
            let ends = last + Duration::from_secs(hold);
            assert_ne!(
                ladder.plan(&setup(), last + Duration::from_secs(hold - 1))[0],
                Step::Pair(0),
                "held {hold} s"
            );
            assert_eq!(ladder.plan(&setup(), ends)[0], Step::Pair(0));
            last = ends;
        }
        ladder.failed(Step::Pair(0), Failure::Timeout, last);
        assert_ne!(
            ladder.plan(&setup(), last + Duration::from_secs(59))[0],
            Step::Pair(0)
        );
        assert_eq!(
            ladder.plan(&setup(), last + BACKOFF_MOST)[0],
            Step::Pair(0),
            "never past a minute"
        );
    }

    #[test]
    fn a_reset_holds_six_minutes() {
        let mut ladder = Ladder::default();
        let at = Instant::now();
        ladder.failed(Step::Pair(0), Failure::Tampered, at);
        assert_ne!(
            ladder.plan(&setup(), at + Duration::from_secs(359))[0],
            Step::Pair(0)
        );
        assert_eq!(ladder.plan(&setup(), at + HOLD_TAMPERED)[0], Step::Pair(0));
    }

    #[test]
    fn a_key_failure_holds_the_pair_until_released() {
        let mut ladder = Ladder::default();
        let at = Instant::now();
        ladder.failed(Step::Pair(0), Failure::Key, at);
        assert_eq!(
            ladder.plan(&setup(), at)[0],
            Step::Pair(1),
            "the other pair carries the names"
        );
        assert_ne!(
            ladder.plan(&setup(), at + Duration::from_hours(5))[0],
            Step::Pair(0)
        );
        ladder.release(Step::Pair(0));
        assert_eq!(ladder.plan(&setup(), at)[0], Step::Pair(0));
    }

    /// The fix's review, 2026-12-11, finding 1: a network can make Android say it is behind a captive portal, so
    /// failures count behind one too. A reset or a certificate that does not check holds there as a refusal does,
    /// since a portal does that to every connection; a 401 holds as anywhere.
    #[test]
    fn behind_a_captive_portal_failures_count_and_a_reset_holds_as_briefly_as_a_refusal() {
        let mut ladder = Ladder::default();
        let at = Instant::now();
        ladder.network(true, false);
        assert!(ladder.portal() && !ladder.validated());
        ladder.failed(Step::Pair(0), Failure::Tampered, at);
        ladder.failed(Step::Pair(1), Failure::Timeout, at);
        ladder.failed(Step::TargetDoh(0), Failure::Refused, at);
        ladder.failed(Step::TargetDoh(1), Failure::Key, at);
        assert_eq!(ladder.held(at), 4);
        assert_eq!(
            ladder.plan(&setup(), at),
            [Step::Preset(3), Step::Preset(5)],
            "the presets at once"
        );
        let after = at + BACKOFF_FIRST;
        assert_eq!(
            ladder.plan(&setup(), after),
            [
                Step::Pair(0),
                Step::Pair(1),
                Step::TargetDoh(0),
                Step::Preset(3),
                Step::Preset(5)
            ],
            "the reset held 5 s, not six minutes; the 401 holds on"
        );
        // Resets again, each once the hold before has ended, double as refusals do, never past a minute.
        let mut last = after;
        for hold in [10, 20, 40, 60] {
            ladder.failed(Step::Pair(0), Failure::Tampered, last);
            last += Duration::from_secs(hold);
        }
        ladder.failed(Step::Pair(0), Failure::Tampered, last);
        assert_ne!(
            ladder.plan(&setup(), last + Duration::from_secs(59))[0],
            Step::Pair(0)
        );
        assert_eq!(ladder.plan(&setup(), last + BACKOFF_MOST)[0], Step::Pair(0));
        // Validated while Android still says portal (never seen; the portal wins): a reset still holds briefly.
        ladder.network(true, true);
        ladder.failed(Step::Pair(1), Failure::Tampered, last);
        assert_eq!(
            ladder.plan(&setup(), last + BACKOFF_MOST)[..2],
            [Step::Pair(0), Step::Pair(1)]
        );
        // Out of the portal, a reset holds six minutes again.
        ladder.network(false, true);
        ladder.failed(Step::Pair(1), Failure::Tampered, last);
        assert!(
            !ladder
                .plan(&setup(), last + BACKOFF_MOST)
                .contains(&Step::Pair(1))
        );
    }

    /// The fix's review, 2026-12-11, finding 3: a failure of an attempt already on its way when its step was held
    /// never shortens the hold, so a 401's and a reset's stay as they are.
    #[test]
    fn a_later_failure_never_cuts_a_running_hold_short() {
        let mut ladder = Ladder::default();
        let at = Instant::now();
        let soon = at + Duration::from_millis(100);
        ladder.failed(Step::Pair(0), Failure::Key, at);
        ladder.failed(Step::Pair(0), Failure::Timeout, soon);
        ladder.failed(Step::Pair(1), Failure::Tampered, at);
        ladder.failed(Step::Pair(1), Failure::Refused, soon);
        assert_eq!(
            ladder.plan(&setup(), at + Duration::from_secs(359))[0],
            Step::TargetDoh(0)
        );
        assert_eq!(
            ladder.plan(&setup(), at + HOLD_TAMPERED)[0],
            Step::Pair(1),
            "the reset's six minutes, not a refusal's seconds"
        );
        assert!(
            !ladder
                .plan(&setup(), at + Duration::from_hours(5))
                .contains(&Step::Pair(0)),
            "the 401's hold"
        );
        // Still a 401's: the edge to validated after a portal keeps it.
        ladder.network(true, false);
        ladder.network(false, true);
        assert!(!ladder.plan(&setup(), at).contains(&Step::Pair(0)));
        assert!(ladder.plan(&setup(), at).contains(&Step::Pair(1)));
        // A longer hold replaces a running one: a timeout's by a reset's.
        ladder.failed(Step::TargetDoh(0), Failure::Timeout, at);
        ladder.failed(Step::TargetDoh(0), Failure::Tampered, soon);
        assert!(
            !ladder
                .plan(&setup(), at + BACKOFF_MOST)
                .contains(&Step::TargetDoh(0))
        );
    }

    /// CI run 51237755030: one outage met by several lookups at once is one failure. The failures of attempts already on
    /// their way when the step was held leave its hold as it is, neither shorter nor doubled.
    #[test]
    fn lookups_that_fail_together_hold_a_step_as_one_failure() {
        let mut ladder = Ladder::default();
        let at = Instant::now();
        for (i, failure) in [Failure::Refused, Failure::Refused, Failure::Timeout]
            .into_iter()
            .enumerate()
        {
            let soon = at + Duration::from_millis(40) * u32::try_from(i).unwrap_or(0);
            ladder.failed(Step::Pair(0), failure, soon);
        }
        assert_eq!(
            ladder.plan(&setup(), at + BACKOFF_FIRST)[0],
            Step::Pair(0),
            "5 s, not 10 or 20"
        );
        // A failure once the hold has ended is new, and doubles it.
        let again = at + BACKOFF_FIRST;
        ladder.failed(Step::Pair(0), Failure::Refused, again);
        assert_ne!(
            ladder.plan(&setup(), again + Duration::from_secs(9))[0],
            Step::Pair(0)
        );
        assert_eq!(
            ladder.plan(&setup(), again + Duration::from_secs(10))[0],
            Step::Pair(0)
        );
    }

    /// CI run 51251202579: a step is on trial from its hold's end until it answers. Overdue, the lookup goes on to the
    /// first way known to answer, over steps on trial or never asked, and the steps asked are held again, doubled.
    #[test]
    fn steps_on_trial_give_way_to_a_way_known_to_answer_and_are_held_again() {
        let mut ladder = Ladder::default();
        let at = Instant::now();
        assert!(!ladder.on_trial(Step::Pair(0), at), "never held");
        for step in [Step::Pair(0), Step::Pair(1), Step::TargetDoh(0)] {
            ladder.failed(step, Failure::Timeout, at);
            assert!(!ladder.on_trial(step, at), "held");
        }
        ladder.answered(Step::Preset(5));
        let after = at + BACKOFF_FIRST;
        let plan = ladder.plan(&setup(), after);
        assert_eq!(
            plan,
            [
                Step::Pair(0),
                Step::Pair(1),
                Step::TargetDoh(0),
                Step::TargetDoh(1),
                Step::Preset(5),
                Step::Preset(3)
            ],
            "asked in their place"
        );
        assert!(ladder.on_trial(Step::Pair(0), after));
        assert!(!ladder.on_trial(Step::TargetDoh(1), after), "never held");
        assert_eq!(ladder.overdue(&plan[..2], &plan[2..], after), Some(2));
        assert_eq!(ladder.held(after), 2, "those asked, not those passed over");
        assert!(ladder.on_trial(Step::TargetDoh(0), after));
        assert!(
            !ladder
                .plan(&setup(), after + Duration::from_secs(9))
                .contains(&Step::Pair(0)),
            "doubled"
        );
        // A late answer ends the hold: the pair comes first again, no longer on trial.
        ladder.release(Step::Pair(0));
        assert!(!ladder.on_trial(Step::Pair(0), after));
        assert_eq!(ladder.plan(&setup(), after)[0], Step::Pair(0));
    }

    /// A step without a hold has answered another lookup since this one asked it: the lookup waits on for it, and nothing
    /// is held.
    #[test]
    fn a_step_that_answered_another_lookup_is_not_held_again() {
        let mut ladder = Ladder::default();
        let at = Instant::now();
        for step in [Step::Pair(0), Step::Pair(1)] {
            ladder.failed(step, Failure::Timeout, at);
        }
        ladder.answered(Step::Preset(5));
        let after = at + BACKOFF_FIRST;
        let plan = ladder.plan(&setup(), after);
        ladder.release(Step::Pair(1));
        assert_eq!(ladder.overdue(&plan[..2], &plan[2..], after), None);
        assert_eq!(ladder.held(after), 0);
        // With each of them still on trial, the lookup goes on.
        ladder.failed(Step::Pair(1), Failure::Timeout, at);
        assert_eq!(ladder.overdue(&plan[..2], &plan[2..], after), Some(2));
        assert_eq!(ladder.held(after), 2);
    }

    /// A way below that answered before the pairs last did is not known to answer now: it counts again once it has.
    #[test]
    fn a_way_below_is_known_only_by_what_it_answered_since_the_way_above() {
        let mut ladder = Ladder::default();
        let at = Instant::now();
        ladder.answered(Step::Preset(5));
        ladder.answered(Step::Pair(0));
        ladder.failed(Step::Pair(0), Failure::Timeout, at);
        ladder.failed(Step::Pair(1), Failure::Timeout, at);
        let after = at + BACKOFF_FIRST;
        let plan = ladder.plan(&setup(), after);
        assert_eq!(plan[4], Step::Preset(5), "still tried first in its rung");
        assert_eq!(ladder.overdue(&plan[..2], &plan[2..], after), None);
        ladder.answered(Step::Preset(5));
        assert_eq!(ladder.overdue(&plan[..2], &plan[2..], after), Some(2));
        // An answer lower down leaves a rung above it as it was; a change of network forgets both.
        ladder.answered(Step::TargetDoh(1));
        ladder.answered(Step::Preset(3));
        assert_eq!(ladder.overdue(&plan[..2], &plan[2..], after), Some(1));
        ladder.reset();
        ladder.failed(Step::Pair(0), Failure::Timeout, at);
        assert_eq!(ladder.overdue(&plan[..1], &plan[2..], after), None);
    }

    /// CI run 51393811789: nothing has answered on this network yet, and two rungs have failed. The lookup goes on to the
    /// first way that has not failed, over the steps on trial, and the steps asked are held again. One known to answer comes
    /// first.
    #[test]
    fn steps_on_trial_give_way_to_one_that_has_not_failed_where_two_rungs_have() {
        let dropped = [
            Step::Pair(0),
            Step::Pair(1),
            Step::TargetDoh(0),
            Step::TargetDoh(1),
        ];
        let mut ladder = Ladder::default();
        let at = Instant::now();
        for step in dropped {
            ladder.failed(step, Failure::Timeout, at);
        }
        let after = at + BACKOFF_FIRST;
        let plan = ladder.plan(&setup(), after);
        assert_eq!(plan[..4], dropped);
        assert_eq!(ladder.overdue(&plan[..2], &plan[2..], after), Some(2));
        assert_eq!(ladder.held(after), 2, "those asked, not those passed over");
        // A rung that failed counts while it is held too: its steps are then not in the plan.
        let mut ladder = Ladder::default();
        ladder.failed(Step::Pair(0), Failure::Timeout, at);
        ladder.failed(Step::TargetDoh(0), Failure::Tampered, at);
        ladder.failed(Step::TargetDoh(1), Failure::Tampered, at);
        let presets = [Step::Preset(3), Step::Preset(5)];
        assert_eq!(ladder.overdue(&[Step::Pair(0)], &presets, after), Some(0));
        ladder.failed(Step::Preset(3), Failure::Timeout, at);
        let later = after + BACKOFF_MOST;
        assert_eq!(ladder.overdue(&[Step::Pair(0)], &presets, later), Some(1));
        ladder.answered(Step::Preset(3));
        let later = later + BACKOFF_MOST;
        let below = [Step::Preset(5), Step::Preset(3)];
        assert_eq!(
            ladder.overdue(&[Step::Pair(0)], &below, later),
            Some(1),
            "known"
        );
        // Blocked from an evening on: a preset that answered long ago, before the pairs last did, has not failed either.
        let mut ladder = Ladder::default();
        ladder.answered(Step::Preset(3));
        ladder.answered(Step::Pair(0));
        for step in dropped {
            ladder.failed(step, Failure::Timeout, at);
        }
        assert_eq!(ladder.overdue(&dropped[..2], &plan[2..], after), Some(2));
    }

    /// One rung's failure may be its relay's alone: the way below it, never asked, sees more, and does not get the name
    /// before the pair has had its time. A failure below the way never asked says nothing for it, nor does a 401 above it.
    #[test]
    fn steps_on_trial_are_waited_for_where_theirs_is_the_only_rung_above_that_failed() {
        let mut ladder = Ladder::default();
        let at = Instant::now();
        ladder.failed(Step::Pair(0), Failure::Timeout, at);
        ladder.failed(Step::Pair(1), Failure::Timeout, at);
        let after = at + BACKOFF_FIRST;
        let plan = ladder.plan(&setup(), after);
        assert_eq!(plan[2], Step::TargetDoh(0), "never asked");
        assert_eq!(ladder.overdue(&plan[..2], &plan[2..], after), None);
        ladder.failed(Step::Preset(3), Failure::Timeout, at);
        assert_eq!(ladder.overdue(&plan[..2], &plan[2..], after), None);
        ladder.failed(Step::TargetDoh(0), Failure::Timeout, at);
        assert_eq!(
            ladder.overdue(&plan[..2], &[Step::TargetDoh(1)], after),
            None,
            "its own rung's"
        );
        assert_eq!(ladder.held(after), 0);
        let mut ladder = Ladder::default();
        ladder.failed(Step::Pair(0), Failure::Key, at);
        ladder.failed(Step::TargetDoh(0), Failure::Timeout, at);
        let presets = [Step::Preset(3), Step::Preset(5)];
        let asked = [Step::TargetDoh(0)];
        assert_eq!(ladder.overdue(&asked, &presets, after), None);
        ladder.failed(Step::Pair(1), Failure::Refused, at);
        assert_eq!(ladder.overdue(&asked, &presets, after), Some(0));
    }

    /// With no way below known to answer, as after an outage of everything, nothing is held and the lookup waits on.
    #[test]
    fn steps_on_trial_are_waited_for_where_no_way_below_is_known_to_answer() {
        let mut ladder = Ladder::default();
        let at = Instant::now();
        ladder.answered(Step::Preset(5));
        ladder.failed(Step::Preset(5), Failure::Timeout, at);
        ladder.failed(Step::Pair(0), Failure::Timeout, at);
        let after = at + BACKOFF_FIRST;
        let plan = ladder.plan(&setup(), after);
        assert_eq!(ladder.overdue(&plan[..1], &plan[1..], after), None);
        assert_eq!(ladder.held(after), 0);
        assert!(ladder.on_trial(Step::Pair(0), after), "still on trial");
    }

    /// 2026-12-11: on a network Android never validated, a censor that dropped ODoH had every lookup wait out the
    /// dropped steps, since none was held, and never reach the presets that answered.
    #[test]
    fn on_a_network_not_validated_and_not_behind_a_portal_failures_count() {
        let mut ladder = Ladder::default();
        let at = Instant::now();
        ladder.network(false, false);
        assert!(!ladder.portal() && !ladder.validated());
        for step in [
            Step::Pair(0),
            Step::Pair(1),
            Step::TargetDoh(0),
            Step::TargetDoh(1),
        ] {
            ladder.failed(step, Failure::Timeout, at);
        }
        assert_eq!(ladder.held(at), 4);
        assert_eq!(
            ladder.plan(&setup(), at),
            [Step::Preset(3), Step::Preset(5)],
            "the presets at once"
        );
        ladder.failed(Step::Pair(0), Failure::Tampered, at);
        assert_ne!(
            ladder.plan(&setup(), at + BACKOFF_MOST)[0],
            Step::Pair(0),
            "a reset holds six minutes there too"
        );
    }

    #[test]
    fn the_holds_go_when_the_network_becomes_validated() {
        let mut ladder = Ladder::default();
        let at = Instant::now();
        // A new network, not validated yet: the first lookups meet a portal before Android finds it.
        ladder.network(false, false);
        ladder.failed(Step::Pair(0), Failure::Tampered, at);
        ladder.failed(Step::TargetDoh(0), Failure::Timeout, at);
        ladder.failed(Step::Pair(1), Failure::Key, at);
        ladder.answered(Step::Preset(5));
        let epoch = ladder.epoch();
        // Android finds the portal: the holds made before stay, and failures behind it count.
        ladder.network(true, false);
        ladder.failed(Step::TargetDoh(1), Failure::Tampered, at);
        assert_eq!(ladder.held(at), 4);
        // Leaving the portal unvalidated, or told the same again, is no edge: the holds stay.
        ladder.network(false, false);
        ladder.network(true, false);
        assert_eq!(ladder.held(at), 4);
        assert_eq!(ladder.epoch(), epoch);
        // Signed in: Android validates the network. Every hold goes but the 401's, what was learned within a rung
        // stays, and so does the way now; what was planned before records nothing.
        ladder.network(false, true);
        assert_eq!(ladder.held(at), 1);
        assert_eq!(
            ladder.plan(&setup(), at),
            [
                Step::Pair(0),
                Step::TargetDoh(0),
                Step::TargetDoh(1),
                Step::Preset(5),
                Step::Preset(3)
            ]
        );
        assert_eq!(ladder.now(), Now::Way(Step::Preset(5)));
        assert_ne!(ladder.epoch(), epoch);
        // Other changes of the network's capabilities, validated throughout, clear nothing.
        ladder.failed(Step::Pair(0), Failure::Timeout, at);
        ladder.network(false, true);
        assert_eq!(ladder.held(at), 2);
        // Validation lost (failures still count) and found again with no portal in between: the holds stay, those
        // made while validated too (the fix's review, finding 2: a censor's holds are not freed by a failed check).
        ladder.network(false, false);
        ladder.failed(Step::TargetDoh(0), Failure::Timeout, at);
        assert_eq!(ladder.held(at), 3);
        let epoch = ladder.epoch();
        ladder.network(false, true);
        assert_eq!(ladder.held(at), 3);
        assert_eq!(ladder.epoch(), epoch);
        // A portal comes back on the network Android had validated (a session ended): after the sign-in, the holds
        // go again, those made while it was validated too, but the 401's.
        ladder.failed(Step::TargetDoh(1), Failure::Tampered, at);
        ladder.network(true, false);
        ladder.network(false, true);
        assert_eq!(ladder.held(at), 1);
        assert!(
            !ladder.plan(&setup(), at).contains(&Step::Pair(1)),
            "the 401's hold stays"
        );
        assert_ne!(ladder.epoch(), epoch);
        ladder.release(Step::Pair(1));
        assert_eq!(ladder.held(at), 0);
        // A change of network, then its first validation with no portal: the holds made before it go.
        ladder.network(false, false);
        ladder.reset();
        ladder.failed(Step::Pair(0), Failure::Tampered, at);
        ladder.network(false, true);
        assert_eq!(ladder.held(at), 0);
    }

    /// A ladder new with its engine has seen no validation of the network yet: the first clears the holds made before.
    #[test]
    fn a_new_ladders_first_validation_clears_the_holds() {
        let mut ladder = Ladder::default();
        let at = Instant::now();
        ladder.network(false, false);
        ladder.failed(Step::Pair(0), Failure::Tampered, at);
        ladder.network(false, true);
        assert_eq!(ladder.held(at), 0);
    }

    #[test]
    fn it_learns_within_a_rung_and_never_across() {
        let mut ladder = Ladder::default();
        let at = Instant::now();
        ladder.answered(Step::Pair(1));
        assert_eq!(
            ladder.plan(&setup(), at)[..2],
            [Step::Pair(1), Step::Pair(0)]
        );
        // A preset that answered stays below the pairs.
        ladder.answered(Step::Preset(5));
        let plan = ladder.plan(&setup(), at);
        assert_eq!(plan[0], Step::Pair(1));
        assert_eq!(plan[4..], [Step::Preset(5), Step::Preset(3)]);
        // A failure forgets what was learned.
        ladder.failed(Step::Pair(1), Failure::Timeout, at);
        assert_eq!(
            ladder.plan(&setup(), at + BACKOFF_FIRST)[..2],
            [Step::Pair(0), Step::Pair(1)]
        );
    }

    #[test]
    fn it_climbs_back_as_soon_as_a_hold_ends() {
        let mut ladder = Ladder::default();
        let at = Instant::now();
        for step in [
            Step::Pair(0),
            Step::Pair(1),
            Step::TargetDoh(0),
            Step::TargetDoh(1),
        ] {
            ladder.failed(step, Failure::Timeout, at);
        }
        ladder.answered(Step::Preset(3));
        assert_eq!(ladder.plan(&setup(), at)[0], Step::Preset(3));
        assert_eq!(
            ladder.plan(&setup(), at + BACKOFF_FIRST)[0],
            Step::Pair(0),
            "the highest first again"
        );
    }

    #[test]
    fn a_change_of_network_clears_holds_and_learning() {
        let mut ladder = Ladder::default();
        let at = Instant::now();
        ladder.failed(Step::Pair(0), Failure::Tampered, at);
        ladder.answered(Step::Pair(1));
        ladder.fell_back(at);
        ladder.reset();
        assert_eq!(
            ladder.plan(&setup(), at)[..2],
            [Step::Pair(0), Step::Pair(1)]
        );
        assert_eq!(ladder.now(), Now::Unknown);
    }

    #[test]
    fn strict_never_allows_the_network_and_says_failing() {
        let strict = Setup {
            strict: true,
            ..setup()
        };
        assert!(!Ladder::network_allowed(&strict));
        assert!(Ladder::network_allowed(&setup()));
        let mut ladder = Ladder::default();
        let at = Instant::now();
        ladder.failing(at);
        ladder.failing(at + Duration::from_secs(3));
        assert_eq!(ladder.now(), Now::Failing(at), "since the first");
        ladder.answered(Step::Pair(0));
        assert_eq!(ladder.now(), Now::Way(Step::Pair(0)));
    }

    #[test]
    fn the_fallback_lasts_until_a_way_answers() {
        let mut ladder = Ladder::default();
        let at = Instant::now();
        ladder.fell_back(at);
        ladder.fell_back(at + Duration::from_secs(9));
        assert_eq!(ladder.now(), Now::Fallback(at));
        ladder.answered(Step::Preset(3));
        assert_eq!(ladder.now(), Now::Way(Step::Preset(3)));
    }
}
