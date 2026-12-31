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
//! ([`Ladder::heard`]). Until 2026-12-23 a lookup waited out every step whose hold had ended, on a network that still
//! dropped them 4.5 s three times over, 11.5 s in all, before the way that had answered the lookup before (CI run
//! 51251202579); and until 2026-12-24 the second lookup on such a network could spend all its tries on the steps that the
//! first had held, nine seconds more, and never come to the ways below (CI run 51393811789).
//!
//! **What a failure says.** A connection refused or reset, or a certificate that does not check, speaks of the way, and holds
//! it. A name that has no answer in time, or gets an error for one, may be the name's own doing: the servers of a dead
//! tracker's name answer nobody. So for a step of the network beneath the engine asks a question of its own there, which any
//! resolver answers (`ask_own` in `engine/resolver.rs`), and the step is held only where that one has no answer either.
//! Whatever a step answers, a name or that question, frees it ([`Ladder::heard`]). Until 2026-12-25 each such name held the
//! ways it had been asked by, whatever they answered to others, and every app's names went by the ways below meanwhile.
//!
//! **Holds.** A step that timed out, or was refused, or answered with an error, is held for a short back-off, doubling
//! from [`BACKOFF_FIRST`] to [`BACKOFF_MOST`]; one whose connection was reset or whose answer was tampered with (a
//! certificate that does not check) is held [`HOLD_TAMPERED`], as long as a measured censor keeps blocking after it
//! struck (FOCI 2025: up to 360 s); through the user's tool only as after a refusal. Failures count on every network,
//! whatever Android says of it: a network that blocks Android's own connectivity check but carries the internet would
//! otherwise have every lookup wait out the steps a censor drops, never reaching the rungs below that answer (measured
//! on 2026-12-11: 0 of 9 lookups answered on an emulator whose network Android never validated, 20 of 20 on one it
//! did), and a network can make Android say it is behind a captive portal (an answer to Android's plain-HTTP check, or
//! a capport API that says captive), so a portal cannot be a reason to count nothing either (the fix's review,
//! 2026-12-11). Behind a portal, a reset or a certificate that does not check holds a step as briefly as a timeout,
//! since a portal does that to every connection. When the network becomes validated after a portal, or for the first
//! time, the holds go ([`Ladder::network`]): they may be held for what the portal did. A change of network clears every
//! hold and everything learned: what the network part learns lives in memory only, for the network it is on, and is
//! never keyed by a network's name (a list of networks where encrypted DNS failed would be evidence in a phone search).
//! An attempt planned before such a change and ended after it records nothing: it was asked on the network before, or
//! ran out there what was left of its time ([`Ladder::epoch`]).
//!
//! **Its times** are since the phone started, its sleep included (`CLOCK_BOOTTIME`, [`crate::engine::Clock`]), as the
//! targets' keys' are: a hold made at midnight is over in the morning. Until 2026-12-26 they stood still in a sleep, so that
//! a relay that had failed for a moment before it was still held for up to a minute after it.

use std::time::Duration;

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
/// How many domains' names in a row have no answer, though a way answers the engine's own question, before that way is
/// taken for one that answers no name ([`Ladder::missed`]).
pub const MISSES: usize = 3;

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
    #[must_use]
    pub fn steps(&self) -> Vec<Step> {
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
    /// The connection was refused.
    Refused,
    /// The server answered with an error, or with something that is not an answer. Held as a refusal, where it holds.
    Answerless,
    /// The connection was reset once the TLS hello was out, or the certificate did not check: what a censor
    /// does that blocks by server name, or one that answers in the server's place.
    Tampered,
    /// The pair's target's key is missing, or was refused (HTTP 401). It holds nothing: [`crate::targetkeys`] says when the pair
    /// may be asked again, and it says nothing of the way there.
    Key,
    /// The setting in force does not let the step be asked any more: nothing was asked, and nothing is held.
    Closed,
}

/// What a held step waits for.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
struct Hold {
    until: Duration,
    /// How long it is in all, for the status.
    whole: Duration,
    backoff: Duration,
}

/// Which way answered last, for the network screen.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Now {
    /// Nothing asked yet on this network.
    Unknown,
    /// This step answered last.
    Way(Step),
    /// No encrypted way answered: the network's resolver did, outside the strict setting, since then.
    Fallback(Duration),
    /// No encrypted way is left that answers, in the strict setting: the apps get "server failure", since then.
    Failing(Duration),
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
    /// The rung that answered last ([`Ladder::overdue_for_the_tool`]).
    last: Option<Rung>,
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
    /// When each step last answered anything ([`Ladder::heard`]).
    heard: Vec<(Step, Duration)>,
    /// The domains whose names had no answer since a name last had one, as the caller's keyed hashes, [`MISSES`] at most
    /// ([`Ladder::missed`]).
    missed: Vec<u64>,
    /// Whether anything is asked below the pairs ([`Ladder::alone`]).
    below: Below,
}

/// What is asked below the pairs.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
enum Below {
    /// The ways whose operator sees address and name.
    #[default]
    Ways,
    /// Nothing.
    Nothing,
}

impl Default for Ladder {
    fn default() -> Self {
        Self {
            holds: Vec::new(),
            learned: [None; 5],
            carried: [false; 5],
            last: None,
            portal: false,
            validated: true,
            clears_at_validation: true,
            now: Now::Unknown,
            epoch: 0,
            heard: Vec::new(),
            missed: Vec::new(),
            below: Below::default(),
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
    pub fn plan(&self, setup: &Setup, now: Duration) -> Vec<Step> {
        let open: Vec<Step> = setup
            .steps()
            .into_iter()
            .filter(|s| self.open(*s, now))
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

    /// Whether `step` may be asked at `now`: nothing holds it, or it is on trial.
    #[must_use]
    pub fn open(&self, step: Step, now: Duration) -> bool {
        self.hold(step).is_none_or(|h| h.until <= now)
    }

    /// Whether `step` is on trial at `now`: its hold has ended, and it has not answered since.
    #[must_use]
    pub fn on_trial(&self, step: Step, now: Duration) -> bool {
        self.hold(step).is_some_and(|h| h.until <= now)
    }

    /// The steps `asked`, on trial, have not answered this lookup within [`TRIAL`], and `rest` is what is left of its plan:
    /// the place in it of the first way known to answer, for the lookup to go on to, and the steps asked are held again
    /// at `now`, as after a timeout. A way is known to answer where its rung has answered since any rung above it did.
    /// Without such a way, the place of the first one that has not failed on this network (never asked, or its last answer
    /// long ago), where a rung above it, other than that of the steps asked, has failed here too (a missing key is no
    /// failure of a way, and holds nothing): then it is the network that stops them rather than one relay, and a lookup that
    /// waited each out would come to that way after its deadline. Without either nothing is held and nothing changes: the
    /// lookup waits on, since what is below may answer no better, and sees more. So it does where one of the steps asked has
    /// no hold any more: it has answered another lookup since.
    ///
    /// On its way down to a way known to answer the lookup stops at a pair, directly or through the tool, that has no hold:
    /// Oblivious DoH not asked yet, as once the tool is turned on, comes before a way whose operator sees address and name
    /// both.
    pub fn overdue(&mut self, asked: &[Step], rest: &[Step], now: Duration) -> Option<usize> {
        self.gone_on(asked, rest, now, false)
    }

    /// [`Ladder::overdue`] for a lookup of the tool's own server, which the pairs through the tool cannot carry. What those
    /// answered makes the ways below them old, but says of the direct pairs what an answer below would: where they, or a way
    /// below, answered since the direct pairs last did, the lookup goes on to the first way that has not failed. It would
    /// otherwise wait the pairs out, and outside strict go to the network's resolver in plain before that way was asked.
    pub fn overdue_for_the_tool(
        &mut self,
        asked: &[Step],
        rest: &[Step],
        now: Duration,
    ) -> Option<usize> {
        let below = self.last.is_some_and(|rung| rung > Rung::First);
        self.gone_on(asked, rest, now, below)
    }

    /// [`Ladder::overdue`], where `needed` says that the first way that has not failed is to be asked whatever failed above.
    fn gone_on(
        &mut self,
        asked: &[Step],
        rest: &[Step],
        now: Duration,
        needed: bool,
    ) -> Option<usize> {
        if asked.iter().any(|s| self.unheld(*s)) {
            return None;
        }
        let known =
            |s: &Step| self.carried[s.rung() as usize] && self.learned(s.rung()) == Some(*s);
        let not_failed = |s: &Step| self.unheld(*s);
        let another_rung_failed = |s: &Step| {
            self.holds.iter().any(|(held, _)| {
                (held.rung() as usize) < s.rung() as usize
                    && asked.iter().all(|a| a.rung() != held.rung())
            })
        };
        let next = rest.iter().position(known).or_else(|| {
            rest.iter()
                .position(not_failed)
                .filter(|&at| needed || another_rung_failed(&rest[at]))
        })?;
        for &step in asked {
            self.failed(step, Failure::Timeout, now);
        }
        let pair = rest[..next]
            .iter()
            .position(|s| matches!(s, Step::Pair(_) | Step::PairThroughTool(_)) && self.unheld(*s));
        Some(pair.unwrap_or(next))
    }

    /// Whether the network's resolver may answer a name of the internet now: outside the strict setting and
    /// "only this resolver" only.
    #[must_use]
    pub fn network_allowed(setup: &Setup) -> bool {
        !setup.strict && setup.choice != Choose::Only
    }

    /// `step` failed by `failure` at `now`. Behind a captive portal, a reset or a certificate that does not check holds
    /// the step as a refusal does, from [`BACKOFF_FIRST`] doubling to [`BACKOFF_MOST`], not [`HOLD_TAMPERED`]: a
    /// portal does that to every connection, and the network is the one that says it is behind one. So does a pair through
    /// the user's tool: the network beneath cannot reach into the tool's own connection, and a tool that has lost its server
    /// closes what it had taken, which would keep the pairs out for minutes after the tool is back. A missing key holds
    /// nothing ([`Failure::Key`]). With nothing below the pairs ([`Ladder::alone`]) a reset holds from [`BACKOFF_FIRST`] too,
    /// but doubles up to [`HOLD_TAMPERED`]. A hold still running stays as it is, but for a reset that holds longer: the failure is
    /// of an attempt already on its way when the step was held, and says nothing new. It neither cuts the hold short (a
    /// reset's to a timeout's) nor doubles it: until 2026-12-23 an app's A and AAAA lookups that failed together held a
    /// step 10 s for one outage, and five lookups at once a minute (CI run 51237755030).
    pub fn failed(&mut self, step: Step, failure: Failure, now: Duration) {
        let failure = match failure {
            Failure::Key | Failure::Closed => return,
            Failure::Answerless => Failure::Refused,
            Failure::Tampered if self.portal || step.rung() == Rung::ThroughTool => {
                Failure::Refused
            }
            other => other,
        };
        let running = self.hold(step).filter(|h| h.until > now).map(|h| h.until);
        let before = self.hold(step).map(|h| h.backoff);
        let longer = failure == Failure::Tampered && self.below == Below::Ways;
        let hold = if longer {
            Hold {
                until: now.saturating_add(HOLD_TAMPERED),
                whole: HOLD_TAMPERED,
                backoff: before.unwrap_or(BACKOFF_FIRST),
            }
        } else {
            let most = if failure == Failure::Tampered {
                HOLD_TAMPERED
            } else {
                BACKOFF_MOST
            };
            let backoff = before.map_or(BACKOFF_FIRST, |b| (b * 2).min(most));
            Hold {
                until: now.saturating_add(backoff),
                whole: backoff,
                backoff,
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

    /// `step` answered at `now`, a name or the engine's own question: it is no longer held. It may have done so after its
    /// lookup went on, or to another one. Names are no longer said to have no answer, unless several in a row had none though
    /// that question had ([`Ladder::missed`]).
    pub fn heard(&mut self, step: Step, now: Duration) {
        if matches!(self.now, Now::Failing(_)) && !self.answers_no_name() {
            self.now = Now::Unknown;
        }
        self.release(step);
        self.heard.retain(|(s, _)| *s != step);
        self.heard.push((step, now));
    }

    /// Whether `step` answered anything after `since`.
    #[must_use]
    pub fn heard_since(&self, step: Step, since: Duration) -> bool {
        self.heard.iter().any(|(s, at)| *s == step && *at > since)
    }

    /// Whether `step` has answered anything on this network.
    #[must_use]
    pub fn has_answered(&self, step: Step) -> bool {
        self.heard.iter().any(|(s, _)| *s == step)
    }

    /// A name of `domain` (a keyed hash of it: the ladder holds no name) had no answer though a way is left that answers.
    /// Whether that says no longer that the name is dead, but that the way answers no name: [`MISSES`] different domains in a
    /// row had none, with no name answered between them. One page's dead names, however often it asks them, are of one domain.
    pub fn missed(&mut self, domain: u64) -> bool {
        if self.missed.len() < MISSES && !self.missed.contains(&domain) {
            self.missed.push(domain);
        }
        self.answers_no_name()
    }

    /// Whether the last names of [`MISSES`] domains had no answer though a way was left ([`Ladder::missed`]): then that names
    /// have none is not taken back by the engine's own question ([`Ladder::heard`]).
    #[must_use]
    pub fn answers_no_name(&self) -> bool {
        self.missed.len() >= MISSES
    }

    /// Forgets which domains' names had no answer.
    pub fn forget_missed(&mut self) {
        self.missed.clear();
    }

    /// `step` is no longer held.
    fn release(&mut self, step: Step) {
        self.holds.retain(|(s, _)| *s != step);
    }

    /// The user chose another resolver, or none: the old one's hold and what was learned of it go ([`Ladder::forget`]). Where one is
    /// chosen (`one`), the way that a name took last is not said any more either: beside a choice it says that the resolver chosen
    /// does not answer, and this one was not asked yet.
    pub fn chosen_anew(&mut self, one: bool) {
        self.forget(Step::Choice);
        if one && matches!(self.now, Now::Way(_)) {
            self.now = Now::Unknown;
        }
    }

    /// `step` is another now (the user chose another resolver): its hold and what was learned of it go, and it
    /// is no longer the way now. What an attempt planned before learns as it ends goes too ([`Ladder::epoch`]): the
    /// old resolver's late failure would hold the one the user just chose, often because the old one failed.
    pub fn forget(&mut self, step: Step) {
        self.epoch = self.epoch.wrapping_add(1);
        self.missed.clear();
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
        self.last = Some(step.rung());
        self.missed.clear();
        self.now = Now::Way(step);
    }

    /// The user's tool is another now: what holds the pairs through it, and what was learned of them, is of the one before.
    /// The epoch stays, so that the direct ways asked meanwhile are held once they fail: at a start on a network that drops
    /// the relays the tool is confirmed while they are under way. An attempt through the tool before that fails after this
    /// holds its pair for [`BACKOFF_FIRST`] at most.
    pub fn forget_tool(&mut self) {
        let rung = Rung::ThroughTool;
        self.holds.retain(|(s, _)| s.rung() != rung);
        self.learned[rung as usize] = None;
        self.carried[rung as usize] = false;
    }

    /// No encrypted way answered, and the network's resolver was asked (outside strict).
    pub fn fell_back(&mut self, now: Duration) {
        if !matches!(self.now, Now::Fallback(_)) {
            self.now = Now::Fallback(now);
        }
    }

    /// No encrypted way answered, in the strict setting, and none is left that would: one name without an answer does not
    /// say so (`unanswered` in `engine/resolver.rs`).
    pub fn failing(&mut self, now: Duration) {
        if !matches!(self.now, Now::Failing(_)) {
            self.now = Now::Failing(now);
        }
    }

    /// How names go is asked anew: other ways may be asked now. That a pair answered last stays said.
    pub fn unsay(&mut self) {
        self.missed.clear();
        if !matches!(self.now, Now::Way(Step::Pair(_) | Step::PairThroughTool(_))) {
            self.now = Now::Unknown;
        }
    }

    /// What Android says of the network beneath: whether it is behind a captive portal (`portal`), behind which a reset
    /// or a certificate that does not check holds a step only as long as a refusal ([`Ladder::failed`]), and whether
    /// Android validated it (`validated`). Failures count either way: Android's check of the network may be what is
    /// blocked, and the network itself can make Android say it is behind a portal.
    ///
    /// When the network becomes validated after Android said it was behind a portal, or for the first time since the
    /// last change of network, every hold goes: the steps tried in the seconds before Android found the
    /// portal, and while it lasted, are held for what the portal did (before it was found, a portal that answers TLS
    /// with its own certificate holds a step [`HOLD_TAMPERED`]; a portal also comes back on a network Android had
    /// validated, when a session ends), and once the user signed in they would send names to lower rungs for up to
    /// minutes. Validation lost and found again with no portal in between clears nothing: a network that makes Android
    /// check it again (a stall of its traffic) and fails one check would otherwise free, inside a censor's window, the
    /// steps the censor struck (the fix's review, 2026-12-11). What was learned within
    /// each rung stays, since only a real answer teaches it and it never orders one rung before another, and so do the
    /// answers kept. An attempt planned before records nothing as it ends ([`Ladder::epoch`]): its failure may still be
    /// the portal's. Whether the holds went: what a portal kept from coming may come now.
    pub fn network(&mut self, portal: bool, validated: bool) -> bool {
        self.clears_at_validation |= portal;
        let clears = validated && !self.validated && self.clears_at_validation;
        if clears {
            self.holds.clear();
            self.epoch = self.epoch.wrapping_add(1);
        }
        if validated {
            self.clears_at_validation = portal;
        }
        self.portal = portal;
        self.validated = validated;
        clears
    }

    /// Whether nothing is asked below the pairs ("Only Oblivious `DoH`"). One reset by accident would then leave every app
    /// without names for the six minutes that a censor goes on blocking, where with a way below nobody noticed: it holds a
    /// step for [`BACKOFF_FIRST`] instead, and each one after it twice as long, up to those six minutes, so that a network
    /// that resets the relays is not asked again and again within them. [`Ladder::reset`] leaves this as it is.
    pub fn alone(&mut self, alone: bool) {
        self.below = if alone { Below::Nothing } else { Below::Ways };
    }

    /// Whether nothing holds `step`, nor is it on trial.
    #[must_use]
    pub fn unheld(&self, step: Step) -> bool {
        self.hold(step).is_none()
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
        self.last = None;
        self.now = Now::Unknown;
        self.heard.clear();
        self.missed.clear();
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
    pub fn held(&self, now: Duration) -> usize {
        self.holds.iter().filter(|(_, h)| h.until > now).count()
    }

    /// Every hold at `now`, for the status: its step, how long it still lasts, none for a step on trial, and how long it is in all,
    /// which tells a reset's from a refusal's that grew.
    pub fn holds(&self, now: Duration) -> impl Iterator<Item = (Step, Duration, Duration)> {
        let left = move |h: &Hold| h.until.saturating_sub(now);
        self.holds.iter().map(move |(s, h)| (*s, left(h), h.whole))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// The phone has run for ten days.
    const START: Duration = Duration::from_hours(240);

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
        let at = START;
        let first = ladder.epoch();
        ladder.failed(Step::Pair(0), Failure::Tampered, at);
        ladder.answered(Step::Pair(1));
        ladder.heard(Step::Pair(0), at);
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

    /// What a step answered says when, until the network changes, and frees it; an answer that is none holds as a refusal.
    #[test]
    fn an_answer_frees_a_step_and_is_remembered_on_this_network() {
        let mut ladder = Ladder::default();
        let at = START;
        let later = at + Duration::from_secs(1);
        assert!(!ladder.heard_since(Step::Pair(0), at), "nothing yet");
        ladder.failed(Step::Pair(0), Failure::Answerless, at);
        assert!(!ladder.open(Step::Pair(0), at + BACKOFF_FIRST / 2));
        assert!(ladder.open(Step::Pair(0), at + BACKOFF_FIRST), "on trial");
        assert!(ladder.open(Step::Pair(1), at), "never held");
        ladder.heard(Step::Pair(0), later);
        assert!(ladder.unheld(Step::Pair(0)));
        assert!(ladder.heard_since(Step::Pair(0), at));
        assert!(
            !ladder.heard_since(Step::Pair(0), later),
            "nothing after it"
        );
        assert!(!ladder.heard_since(Step::Pair(1), at), "of that step alone");
        ladder.reset();
        assert!(
            !ladder.heard_since(Step::Pair(0), at),
            "of the network before"
        );
    }

    #[test]
    fn the_order_is_odoh_then_targets_operators_then_presets() {
        let ladder = Ladder::default();
        let at = START;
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
        let at = START;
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
            Ladder::default().plan(&without_choice, START)[..3],
            [Step::Pair(0), Step::Pair(1), Step::PairThroughTool(0)]
        );
    }

    #[test]
    fn a_timeout_backs_off_briefly_and_doubles_to_a_minute() {
        let mut ladder = Ladder::default();
        let at = START;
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
        let at = START;
        ladder.failed(Step::Pair(0), Failure::Tampered, at);
        assert_ne!(
            ladder.plan(&setup(), at + Duration::from_secs(359))[0],
            Step::Pair(0)
        );
        assert_eq!(ladder.plan(&setup(), at + HOLD_TAMPERED)[0], Step::Pair(0));
    }

    /// With nothing below the pairs one reset costs five seconds, and those that go on the six minutes in the end.
    #[test]
    fn with_nothing_below_a_reset_holds_from_five_seconds_to_six_minutes() {
        let mut ladder = Ladder::default();
        ladder.alone(true);
        ladder.reset();
        let (pair, mut last) = (Step::Pair(0), START);
        for hold in [5, 10, 20, 40, 80, 160, 320, 360, 360] {
            ladder.failed(pair, Failure::Tampered, last);
            // Of an attempt under way when it was held: nothing new.
            ladder.failed(pair, Failure::Tampered, last + Duration::from_secs(1));
            let ends = last + Duration::from_secs(hold);
            let before = last + Duration::from_secs(hold - 1);
            assert!(!ladder.open(pair, before), "{hold}");
            assert!(ladder.open(pair, ends), "{hold}");
            last = ends;
        }
        // A timeout after them holds a minute at most, as everywhere, and so does a reset behind a portal.
        ladder.failed(pair, Failure::Timeout, last);
        assert!(ladder.open(pair, last + BACKOFF_MOST));
        ladder.failed(pair, Failure::Tampered, last + BACKOFF_MOST);
        last += BACKOFF_MOST * 3;
        ladder.network(true, false);
        ladder.failed(pair, Failure::Tampered, last);
        assert!(ladder.open(pair, last + BACKOFF_MOST));
        // With the ways below again, six minutes at once.
        ladder.alone(false);
        ladder.reset();
        ladder.network(false, false);
        ladder.failed(pair, Failure::Tampered, last);
        assert!(!ladder.open(pair, last + Duration::from_secs(359)));
    }

    /// A step that the setting no longer lets be asked was not asked: nothing is held, and a hold there is stays.
    #[test]
    fn a_step_closed_by_the_setting_holds_nothing() {
        let mut ladder = Ladder::default();
        ladder.failed(Step::TargetDoh(0), Failure::Closed, START);
        assert!(ladder.unheld(Step::TargetDoh(0)));
    }

    /// Through the tool a reset, or a certificate that does not check, holds as a refusal: a tool that has lost its server
    /// closes what it took, and is back sooner than a censor lets go.
    #[test]
    fn through_the_tool_a_reset_holds_as_briefly_as_a_refusal() {
        let (mut ladder, at) = (Ladder::default(), START);
        let (pair, by_tool) = (Step::Pair(0), Step::PairThroughTool(0));
        ladder.failed(pair, Failure::Tampered, at);
        ladder.failed(by_tool, Failure::Tampered, at);
        let left = |ladder: &Ladder| {
            let of = |step| {
                ladder
                    .holds(at)
                    .find(|(s, ..)| *s == step)
                    .map(|(_, d, _)| d)
            };
            (of(pair), of(by_tool))
        };
        assert_eq!(left(&ladder), (Some(HOLD_TAMPERED), Some(BACKOFF_FIRST)));
        ladder.failed(by_tool, Failure::Tampered, at + BACKOFF_FIRST);
        assert_eq!(left(&ladder).1, Some(BACKOFF_FIRST * 3));
    }

    /// A pair without its target's key is skipped by its own answer, at once: nothing of it holds the way to its relay.
    #[test]
    fn a_missing_key_holds_nothing() {
        let mut ladder = Ladder::default();
        let at = START;
        ladder.answered(Step::Pair(0));
        ladder.failed(Step::Pair(0), Failure::Key, at);
        assert_eq!(ladder.held(at), 0);
        assert!(ladder.unheld(Step::Pair(0)));
        assert_eq!(ladder.plan(&setup(), at)[0], Step::Pair(0));
        ladder.failed(Step::Pair(0), Failure::Timeout, at);
        ladder.failed(Step::Pair(0), Failure::Key, at + BACKOFF_FIRST);
        assert!(ladder.on_trial(Step::Pair(0), at + BACKOFF_FIRST));
        assert!(!ladder.unheld(Step::Pair(0)));
    }

    /// The fix's review, 2026-12-11, finding 1: a network can make Android say it is behind a captive portal, so
    /// failures count behind one too. A reset or a certificate that does not check holds there as a refusal does,
    /// since a portal does that to every connection.
    #[test]
    fn behind_a_captive_portal_failures_count_and_a_reset_holds_as_briefly_as_a_refusal() {
        let mut ladder = Ladder::default();
        let at = START;
        ladder.network(true, false);
        assert!(ladder.portal() && !ladder.validated());
        ladder.failed(Step::Pair(0), Failure::Tampered, at);
        ladder.failed(Step::Pair(1), Failure::Timeout, at);
        ladder.failed(Step::TargetDoh(0), Failure::Refused, at);
        ladder.failed(Step::TargetDoh(1), Failure::Refused, at);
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
                Step::TargetDoh(1),
                Step::Preset(3),
                Step::Preset(5)
            ],
            "the reset held 5 s, not six minutes"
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
    /// never shortens the hold, so a reset's stays as it is.
    #[test]
    fn a_later_failure_never_cuts_a_running_hold_short() {
        let mut ladder = Ladder::default();
        let at = START;
        let soon = at + Duration::from_millis(100);
        ladder.failed(Step::Pair(0), Failure::Tampered, at);
        ladder.failed(Step::Pair(0), Failure::Refused, soon);
        assert_eq!(
            ladder.plan(&setup(), at + Duration::from_secs(359))[0],
            Step::Pair(1)
        );
        assert_eq!(
            ladder.plan(&setup(), at + HOLD_TAMPERED)[0],
            Step::Pair(0),
            "the reset's six minutes, not a refusal's seconds"
        );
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
        let at = START;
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
        let at = START;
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
        ladder.heard(Step::Pair(0), at);
        assert!(!ladder.on_trial(Step::Pair(0), after));
        assert_eq!(ladder.plan(&setup(), after)[0], Step::Pair(0));
    }

    /// The tool turned on while the pairs were held: the pairs through it, never asked, come before the way known below;
    /// held, or on trial themselves, they do not. Without a way known below the lookup waits, tool or no tool.
    #[test]
    fn a_trial_stops_at_a_pair_through_the_tool_that_has_no_hold() {
        let mut ladder = Ladder::default();
        let at = START;
        let s = Setup {
            tool: true,
            ..setup()
        };
        for step in [Step::Pair(0), Step::Pair(1)] {
            ladder.failed(step, Failure::Timeout, at);
        }
        let after = at + BACKOFF_FIRST;
        let plan = ladder.plan(&s, after);
        assert_eq!(plan[2], Step::PairThroughTool(0));
        assert_eq!(ladder.overdue(&plan[..2], &plan[2..], after), None);
        ladder.answered(Step::TargetDoh(1));
        assert_eq!(ladder.overdue(&plan[..2], &plan[2..], after), Some(0));
        ladder.failed(Step::PairThroughTool(0), Failure::Timeout, after);
        assert_eq!(ladder.overdue(&plan[..2], &plan[2..], after), Some(1));
        // Both on trial: over them, and over the first target's own DoH, to the one known to answer.
        ladder.failed(Step::PairThroughTool(1), Failure::Timeout, at);
        assert_eq!(plan[5], Step::TargetDoh(1));
        assert_eq!(ladder.overdue(&plan[..2], &plan[2..], after), Some(3));
    }

    /// The same for a direct pair: the user's own resolver on trial, and a preset known to answer from when the pairs were
    /// held. A pair whose hold went since is asked before it.
    #[test]
    fn a_trial_stops_at_a_direct_pair_that_has_no_hold() {
        let mut ladder = Ladder::default();
        let at = START;
        let s = Setup {
            choice: Choose::First,
            ..setup()
        };
        for step in [Step::Choice, Step::Pair(0), Step::Pair(1)] {
            ladder.failed(step, Failure::Timeout, at);
        }
        ladder.answered(Step::Preset(3));
        ladder.heard(Step::Pair(1), at);
        let after = at + BACKOFF_FIRST;
        let plan = ladder.plan(&s, after);
        assert_eq!(plan[..3], [Step::Choice, Step::Pair(0), Step::Pair(1)]);
        assert_eq!(ladder.overdue(&plan[..1], &plan[1..], after), Some(1));
    }

    /// Another tool: what held the pairs through the one before goes, and what was learned of them; the direct ways' holds
    /// stay, and so does the epoch, for the direct ways that are under way.
    #[test]
    fn another_tool_frees_the_pairs_through_it_alone() {
        let mut ladder = Ladder::default();
        let at = START;
        let s = Setup {
            tool: true,
            ..setup()
        };
        ladder.answered(Step::PairThroughTool(1));
        for step in [Step::Pair(0), Step::Pair(1), Step::PairThroughTool(0)] {
            ladder.failed(step, Failure::Timeout, at);
        }
        assert_eq!(ladder.plan(&s, at)[0], Step::PairThroughTool(1));
        let epoch = ladder.epoch();
        ladder.forget_tool();
        assert_eq!(ladder.epoch(), epoch);
        assert_eq!(
            ladder.plan(&s, at)[..3],
            [
                Step::PairThroughTool(0),
                Step::PairThroughTool(1),
                Step::TargetDoh(0)
            ]
        );
        // The new tool is not known to answer.
        ladder.failed(Step::PairThroughTool(0), Failure::Timeout, at);
        let after = at + BACKOFF_FIRST;
        let rest = [Step::PairThroughTool(1), Step::TargetDoh(0)];
        assert_eq!(ladder.overdue(&[Step::Pair(0)], &rest, after), None);
    }

    /// A step without a hold has answered another lookup since this one asked it: the lookup waits on for it, and nothing
    /// is held.
    #[test]
    fn a_step_that_answered_another_lookup_is_not_held_again() {
        let mut ladder = Ladder::default();
        let at = START;
        for step in [Step::Pair(0), Step::Pair(1)] {
            ladder.failed(step, Failure::Timeout, at);
        }
        ladder.answered(Step::Preset(5));
        let after = at + BACKOFF_FIRST;
        let plan = ladder.plan(&setup(), after);
        ladder.heard(Step::Pair(1), at);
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
        let at = START;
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
        let at = START;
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
        let at = START;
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

    /// A lookup of the tool's own server has no pair through the tool below the direct ones. Where such a pair answered since
    /// they did, the direct ones on trial are not waited out, whatever became of the tool; where they answered last they are.
    #[test]
    fn for_the_tools_own_server_what_the_tool_answered_ends_a_trial() {
        let mut ladder = Ladder::default();
        let at = START;
        let fail = |ladder: &mut Ladder| {
            ladder.failed(Step::Pair(0), Failure::Timeout, at);
            ladder.failed(Step::Pair(1), Failure::Timeout, at);
        };
        fail(&mut ladder);
        let after = at + BACKOFF_FIRST;
        let plan = ladder.plan(&setup(), after);
        let (asked, rest) = plan.split_at(2);
        assert_eq!(ladder.overdue_for_the_tool(asked, rest, after), None);
        ladder.answered(Step::PairThroughTool(0));
        ladder.forget_tool();
        assert_eq!(ladder.overdue(asked, rest, after), None, "an app's");
        assert_eq!(ladder.held(after), 0);
        assert_eq!(ladder.overdue_for_the_tool(asked, rest, after), Some(0));
        assert_eq!(ladder.held(after), 2);
        ladder.answered(Step::Pair(0));
        fail(&mut ladder);
        ladder.heard(Step::Pair(1), at);
        let asked = [Step::Pair(0)];
        assert_eq!(ladder.overdue_for_the_tool(&asked, rest, after), None);
        ladder.answered(Step::PairThroughTool(0));
        ladder.reset();
        fail(&mut ladder);
        assert_eq!(ladder.overdue_for_the_tool(&asked, rest, after), None);
    }

    /// With no way below known to answer, as after an outage of everything, nothing is held and the lookup waits on.
    #[test]
    fn steps_on_trial_are_waited_for_where_no_way_below_is_known_to_answer() {
        let mut ladder = Ladder::default();
        let at = START;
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
        let at = START;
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
        let at = START;
        // A new network, not validated yet: the first lookups meet a portal before Android finds it.
        ladder.network(false, false);
        ladder.failed(Step::Pair(0), Failure::Tampered, at);
        ladder.failed(Step::TargetDoh(0), Failure::Timeout, at);
        ladder.failed(Step::Pair(1), Failure::Refused, at);
        ladder.answered(Step::Preset(5));
        let epoch = ladder.epoch();
        // Android finds the portal: the holds made before stay, and failures behind it count.
        assert!(!ladder.network(true, false));
        ladder.failed(Step::TargetDoh(1), Failure::Tampered, at);
        assert_eq!(ladder.held(at), 4);
        // Leaving the portal unvalidated, or told the same again, is no edge: the holds stay.
        ladder.network(false, false);
        ladder.network(true, false);
        assert_eq!(ladder.held(at), 4);
        assert_eq!(ladder.epoch(), epoch);
        // Signed in: Android validates the network. Every hold goes, what was learned within a rung stays, and so does the
        // way now; what was planned before records nothing.
        assert!(ladder.network(false, true), "it says that they went");
        assert_eq!(ladder.held(at), 0);
        assert_eq!(
            ladder.plan(&setup(), at),
            [
                Step::Pair(0),
                Step::Pair(1),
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
        assert!(!ladder.network(false, true));
        assert_eq!(ladder.held(at), 1);
        // Validation lost (failures still count) and found again with no portal in between: the holds stay, those
        // made while validated too (the fix's review, finding 2: a censor's holds are not freed by a failed check).
        ladder.network(false, false);
        ladder.failed(Step::TargetDoh(0), Failure::Timeout, at);
        assert_eq!(ladder.held(at), 2);
        let epoch = ladder.epoch();
        assert!(!ladder.network(false, true));
        assert_eq!(ladder.held(at), 2);
        assert_eq!(ladder.epoch(), epoch);
        // A portal comes back on the network Android had validated (a session ended): after the sign-in, the holds
        // go again, those made while it was validated too.
        ladder.failed(Step::TargetDoh(1), Failure::Tampered, at);
        ladder.network(true, false);
        ladder.network(false, true);
        assert_eq!(ladder.held(at), 0);
        assert_ne!(ladder.epoch(), epoch);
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
        let at = START;
        ladder.network(false, false);
        ladder.failed(Step::Pair(0), Failure::Tampered, at);
        ladder.network(false, true);
        assert_eq!(ladder.held(at), 0);
    }

    #[test]
    fn it_learns_within_a_rung_and_never_across() {
        let mut ladder = Ladder::default();
        let at = START;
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
        let at = START;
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
        let at = START;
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
        let at = START;
        ladder.failing(at);
        ladder.failing(at + Duration::from_secs(3));
        assert_eq!(ladder.now(), Now::Failing(at), "since the first");
        ladder.answered(Step::Pair(0));
        assert_eq!(ladder.now(), Now::Way(Step::Pair(0)));
    }

    /// Names have no answer until a way answers anything: a name, or the engine's own question.
    #[test]
    fn failing_ends_with_any_answer_of_a_way() {
        let mut ladder = Ladder::default();
        ladder.failing(START);
        ladder.heard(Step::Pair(0), START);
        assert_eq!(ladder.now(), Now::Unknown);
        assert!(ladder.has_answered(Step::Pair(0)) && !ladder.has_answered(Step::Pair(1)));
        // What it says of the way now it says alone: another state stays.
        ladder.fell_back(START);
        ladder.heard(Step::Pair(0), START);
        assert_eq!(ladder.now(), Now::Fallback(START));
    }

    /// Another way may be asked now: that names had no answer is no longer said, nor counted.
    #[test]
    fn what_was_said_without_a_way_is_unsaid_once_one_may_be_asked() {
        let mut ladder = Ladder::default();
        assert!(!ladder.missed(1) && !ladder.missed(2));
        ladder.failing(START);
        ladder.unsay();
        assert_eq!(ladder.now(), Now::Unknown);
        assert!(!ladder.missed(3));
        ladder.answered(Step::Pair(0));
        ladder.unsay();
        assert_eq!(ladder.now(), Now::Way(Step::Pair(0)));
        ladder.answered(Step::TargetDoh(0));
        ladder.unsay();
        assert_eq!(ladder.now(), Now::Unknown, "of the pause before");
    }

    /// A way that answers the engine's own question and no name: told after names of three domains in a row, and then until
    /// a name has an answer.
    #[test]
    fn names_of_three_domains_in_a_row_without_an_answer_say_that_the_way_answers_none() {
        let mut ladder = Ladder::default();
        for _ in 0..5 {
            assert!(!ladder.missed(1), "one page's, however often");
        }
        assert!(!ladder.missed(2));
        ladder.answered(Step::Pair(0));
        assert!(!ladder.missed(3), "counted from the last name answered");
        assert!(!ladder.missed(4));
        assert!(ladder.missed(5));
        assert!(ladder.missed(5), "and from then on");
        ladder.failing(START);
        ladder.heard(Step::Pair(0), START);
        assert_eq!(ladder.now(), Now::Failing(START), "its own question's");
        ladder.answered(Step::Pair(0));
        assert_eq!(ladder.now(), Now::Way(Step::Pair(0)));
        for forget in [Ladder::reset, Ladder::forget_missed] {
            assert!(!ladder.missed(6) && !ladder.missed(7));
            forget(&mut ladder);
            assert!(!ladder.missed(8));
            ladder.reset();
        }
        assert!(!ladder.missed(6) && !ladder.missed(7));
        ladder.forget(Step::Choice);
        assert!(!ladder.missed(8), "another resolver");
    }

    /// The phone sleeps through a hold: it is over once the phone wakes.
    #[test]
    fn a_hold_ends_in_a_sleep() {
        let mut ladder = Ladder::default();
        ladder.failed(Step::Pair(0), Failure::Tampered, START);
        let morning = START + Duration::from_hours(8);
        assert!(ladder.on_trial(Step::Pair(0), morning));
        // A clock that cannot be read says the longest time there is: nothing overflows, and nothing is held.
        ladder.failed(Step::Pair(1), Failure::Tampered, Duration::MAX);
        assert!(ladder.open(Step::Pair(1), Duration::MAX));
    }

    #[test]
    fn the_fallback_lasts_until_a_way_answers() {
        let mut ladder = Ladder::default();
        let at = START;
        ladder.fell_back(at);
        ladder.fell_back(at + Duration::from_secs(9));
        assert_eq!(ladder.now(), Now::Fallback(at));
        ladder.answered(Step::Preset(3));
        assert_eq!(ladder.now(), Now::Way(Step::Preset(3)));
    }
}
