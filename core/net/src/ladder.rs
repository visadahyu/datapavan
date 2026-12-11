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
//! up as soon as a higher rung answers: a rung below is used only while every step above is held.
//!
//! **Holds.** A step that timed out, or was refused, or answered with an error, is held for a short back-off,
//! doubling from [`BACKOFF_FIRST`] to [`BACKOFF_MOST`]; one whose connection was reset or whose answer was
//! tampered with (a certificate that does not check) is held [`HOLD_TAMPERED`], as long as a measured censor
//! keeps blocking after it struck (FOCI 2025: up to 360 s). While Android says the network beneath is behind a
//! captive portal, no failure counts; on a network Android merely has not validated, they count as on any other: a
//! network that blocks Android's own connectivity check but carries the internet would otherwise have every lookup
//! wait out the steps a censor drops, never reaching the rungs below that answer (measured on 2026-12-11: 0 of 9
//! lookups answered on an emulator whose network Android never validated, 20 of 20 on one it did). When the network
//! becomes validated, the holds go but a 401's ([`Ladder::network`]): the steps tried in the seconds before Android
//! found a portal may be held for what the portal did. A change of network clears every hold and everything
//! learned: what the network part learns lives in memory only, for the network it is on, and is never keyed by a
//! network's name (a list of networks where encrypted DNS failed would be evidence in a phone search). An attempt
//! planned before such a change and ended after it records nothing: it was asked on the network before, or ran out
//! there what was left of its time ([`Ladder::epoch`]).

use std::time::{Duration, Instant};

/// The first back-off after a timeout, a refusal or an error.
pub const BACKOFF_FIRST: Duration = Duration::from_secs(5);
/// The longest back-off.
pub const BACKOFF_MOST: Duration = Duration::from_secs(60);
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
    /// A 401's: only the key's fetch ([`Ladder::release`]), [`HOLD_KEY`] or a change of network ends it.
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
    /// Android says the network beneath is behind a captive portal: no failure counts.
    portal: bool,
    /// Android says it validated the network beneath.
    validated: bool,
    now: Now,
    /// Raised by each [`Ladder::reset`] and [`Ladder::forget`], and when the network becomes validated.
    epoch: u64,
}

impl Default for Ladder {
    fn default() -> Self {
        Self {
            holds: Vec::new(),
            learned: [None; 5],
            portal: false,
            validated: true,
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

    /// Whether the network's resolver may answer a name of the internet now: outside the strict setting and
    /// "only this resolver" only.
    #[must_use]
    pub fn network_allowed(setup: &Setup) -> bool {
        !setup.strict && setup.choice != Choose::Only
    }

    /// `step` failed by `failure` at `now`: nothing is held while Android says the network is behind a captive portal.
    pub fn failed(&mut self, step: Step, failure: Failure, now: Instant) {
        if self.portal {
            return;
        }
        let before = self.hold(step).map(|h| h.backoff);
        let hold = if failure == Failure::Tampered || failure == Failure::Key {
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

    /// `step` answered: it is no longer held, it is tried first within its rung, and it is the way now.
    pub fn answered(&mut self, step: Step) {
        self.holds.retain(|(s, _)| *s != step);
        self.learned[step.rung() as usize] = Some(step);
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

    /// What Android says of the network beneath: whether it is behind a captive portal (`portal`), while which no
    /// failure counts, and whether Android validated it (`validated`). A network that is not validated and not behind
    /// a portal counts failures as any other: Android's check of the network may be what is blocked there.
    ///
    /// When the network becomes validated, every hold goes but a 401's: behind a portal, the steps tried in the
    /// seconds before Android found it are held for what the portal did (a portal that answers TLS with its own
    /// certificate holds a step [`HOLD_TAMPERED`]), and once the user signed in they would send names to lower rungs
    /// for minutes. A 401's hold stays: it is the target's own answer, inside TLS that Android's roots checked, which
    /// no portal can give, and the key's fetch ends it (ADR 0042, point 5); cleared here, the next lookup through the
    /// pair would only meet the 401 again. What was learned within each rung stays, since only a real answer teaches
    /// it and it never orders one rung before another, and so do the answers kept. An attempt planned before records
    /// nothing as it ends ([`Ladder::epoch`]): its failure may still be the portal's.
    pub fn network(&mut self, portal: bool, validated: bool) {
        if validated && !self.validated {
            self.holds.retain(|(_, h)| h.key);
            self.epoch = self.epoch.wrapping_add(1);
        }
        self.portal = portal;
        self.validated = validated;
    }

    /// Whether Android says the network beneath is behind a captive portal: no failure counts while it is.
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
        self.learned = [None; 5];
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
        let mut last = at;
        for i in 0..10 {
            last = at + Duration::from_secs(i);
            ladder.failed(Step::Pair(0), Failure::Timeout, last);
        }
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

    #[test]
    fn behind_a_captive_portal_no_failure_counts() {
        let mut ladder = Ladder::default();
        let at = Instant::now();
        ladder.network(true, false);
        assert!(ladder.portal() && !ladder.validated());
        ladder.failed(Step::Pair(0), Failure::Tampered, at);
        ladder.failed(Step::Pair(1), Failure::Timeout, at);
        ladder.failed(Step::TargetDoh(0), Failure::Refused, at);
        ladder.failed(Step::TargetDoh(1), Failure::Key, at);
        assert_eq!(
            ladder.plan(&setup(), at),
            Ladder::default().plan(&setup(), at)
        );
        assert_eq!(ladder.held(at), 0);
        // Validated even while Android still says portal (never seen; the portal wins): nothing counts.
        ladder.network(true, true);
        ladder.failed(Step::Pair(0), Failure::Timeout, at);
        assert_eq!(ladder.held(at), 0);
        ladder.network(false, true);
        ladder.failed(Step::Pair(0), Failure::Timeout, at);
        assert_eq!(ladder.held(at), 1);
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
        // Android finds the portal: the holds made before stay, and none comes while it lasts.
        ladder.network(true, false);
        ladder.failed(Step::TargetDoh(1), Failure::Tampered, at);
        assert_eq!(ladder.held(at), 3);
        // Leaving the portal unvalidated, or told the same again, is no edge: the holds stay.
        ladder.network(false, false);
        ladder.network(true, false);
        assert_eq!(ladder.held(at), 3);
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
        // Validation lost (failures still count) and found again: the holds go again.
        ladder.network(false, false);
        ladder.failed(Step::TargetDoh(0), Failure::Timeout, at);
        assert_eq!(ladder.held(at), 3);
        ladder.network(false, true);
        assert_eq!(ladder.held(at), 1);
        assert!(
            !ladder.plan(&setup(), at).contains(&Step::Pair(1)),
            "the 401's hold stays"
        );
        ladder.release(Step::Pair(1));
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
