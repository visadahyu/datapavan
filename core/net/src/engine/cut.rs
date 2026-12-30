//! Internet per app in the engine (ADR 0067): the apps whose internet the user cut, the one question every path asks, and
//! what a cut app gets in its place.
//!
//! **The decision** ([`Shared::cut`]) takes the app alone, where its way is chosen ([`Shared::app_route`]): before the hold of
//! apps the network part did not name, a chain, a tunnel, a cache or a tracker's row. It knows nothing of tracker blocking,
//! so that it holds with blocking off or paused, and in an app that blocking leaves alone. It reads the setting, the
//! network beneath and the time since the phone started, at each decision: no alarm wakes anything.
//!
//! **What an app gets:** a reset for a connection over TCP, "port unreachable" for a datagram, and for a lookup the empty
//! answer of tracker blocking, kept for no time ([`crate::answers::blocked`]), whatever the name. Never silence, but where
//! each try costs one of the few questions Android 10 answers ([`Tries::pace`]).
//!
//! **While any app has a choice** a connection waits for its app's name before anything is dialled, as while a chain runs
//! ([`Shared::asks_first`]): the handshake of a cut app would else reach its server. While none has, a flow or a byte pays one
//! load of an atomic here, and a relayed connection a look at its waiter each time its task wakes.
//!
//! **What is open** ends when an app is cut and when the network changes to one it is cut on ([`Shared::set_cut`]): a UDP
//! mapping or a flow of lookups at its next datagram, as after a chain set anew; a tunnel's flows there; a relayed
//! connection, idle or not, by a wake-up that all of them wait on. Where the time of an allowance ran out, nothing wakes
//! anything: the next byte or datagram, either way, ends what is open.
//!
//! **It fails closed.** With the network not known, an app cut on one kind of it is refused on every one. A direct socket
//! of such an app is bound to the network it was judged for ([`Shared::cut_network`]), so that Android's change to another
//! in between does not carry it over. What Android names no app for may be a cut app's, and is refused while one is cut, if
//! the setting says so; the lookups of Android's own resolver, which are every app's, go on
//! ([`Shared::lookup_route`] decides them first).
//!
//! **"Only while you use it"** is asked of the phone (decision 3), which answers with a time left: when a flow of such an app
//! opens, before its way is chosen ([`super::upstream::owner`]), and when a byte comes on an open one past that time
//! ([`Shared::stand`]). One question at a time is out for an app, on the pool of threads that may block; whoever comes while one
//! is out waits for the next, since the user may have opened the app in between. What waits: a flow that opens, a relayed
//! connection's bytes either way, and an app's datagram on the direct path; what comes from outside to a mapping, and a packet
//! of a tunnel, is let fall, and its flow stays. While bytes pass, the next one after two thirds of the time asks ahead, so
//! that nothing of an app in use waits.

use super::proxied::app_of;
use super::{Flow, Shared, lock};
use crate::Number;
use crate::local::Transport;
use std::io;
use std::net::SocketAddr;
use std::pin::Pin;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::Duration;
use tokio::sync::Notify;
use tokio::sync::futures::Notified;

/// Cut on Wi-Fi and on every other network but mobile data ([`CutApp::kinds`]).
const WIFI: u8 = 1;
/// Cut on mobile data.
const MOBILE: u8 = 2;
/// Let through by its time in use alone.
const IN_USE: u8 = 4;

/// How long the reset of an app refused again and again waits the second time ([`Tries::pace`]), and at most.
const PACE_FIRST: u64 = 250;
const PACE_LONGEST: u64 = 30_000;
/// How long after the last reset the next one goes at once again.
const PACE_QUIET: u64 = 60_000;

/// How long the phone may take to say whether an app is in use: Android's record can come late, and the network part waits for
/// it up to three seconds (ADR 0067, decision 3 (b)). No answer by then is "no".
const IN_USE_BOUND: Duration = Duration::from_secs(4);
/// The next question about an app begins at the earliest so long after it was said not to be in use.
const IN_USE_AGAIN: u64 = 100;

/// Until Android has named one flow of this engine's, a flow it names no app for is asked about so many times more, so long
/// apart, before the cut refuses it: Android names none until the VPN is connected, some moments after its first packets.
pub(super) const FIRST_NAME_TRIES: u32 = 5;
pub(super) const FIRST_NAME_PAUSE: Duration = Duration::from_millis(100);

/// The connection log has a refused try of an app to one destination once in so long (ADR 0067, decision 7 (b)), and keeps in mind
/// at most so many of them; past that nothing more is written, the counts go on.
const LOGGED_AGAIN: u64 = 600_000;
const LOGGED: usize = 1_024;

/// One app the user cut, on some networks or on all.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct CutApp {
    /// Its UID, which stands for its SDK Runtime's too.
    pub uid: u32,
    /// The sum of 1, cut on Wi-Fi and every other network but mobile data; 2, cut on mobile data; and 4, let through only
    /// while the user uses it.
    pub kinds: u8,
    /// Until when "Allow for an hour" lets it through, in milliseconds since the phone started; 0 for not at all.
    pub until: u64,
}

/// The apps whose internet the user cut, as the network part's Kotlin side sets them, whole each time (ADR 0067), and keeps
/// them for the engines to come, as the chain is.
#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct CutSetting {
    /// The apps with a choice.
    pub apps: Vec<CutApp>,
    /// Whether what Android names no app for is refused while any app is cut: not where the user lets it through, nor once
    /// Android is no longer asked, when no flow has a name (ADR 0066).
    pub unnamed: bool,
    /// Whether the phone loses descriptors with each question about a flow's app (Android 10), so that an app refused
    /// again and again gets its reset later and later.
    pub paced: bool,
    /// What the network beneath is.
    pub transport: Transport,
    /// The handle of the network beneath (`Network.getNetworkHandle`), 0 for none known.
    pub network: i64,
}

impl CutSetting {
    /// Reads the network part's text, one `key value...` a line, at `boot`, the time since the phone started: `unnamed
    /// 0|1`, `paced 0|1`, `network KIND HANDLE` (KIND as [`Transport::from_code`] has it) and `cut UID KINDS LEFT`, LEFT the
    /// milliseconds left of an app's allowance. What cannot be read refuses: KINDS that are no number cut the app
    /// everywhere, and a network that is none is not known.
    #[must_use]
    pub fn read(text: &str, boot: Duration) -> Self {
        let mut setting = Self {
            unnamed: true,
            ..Self::default()
        };
        for line in text.lines() {
            let mut words = line.split_whitespace();
            let key = words.next();
            let mut word = || words.next().unwrap_or_default();
            match key {
                Some("unnamed") => setting.unnamed = word() != "0",
                Some("paced") => setting.paced = word() == "1",
                Some("network") => {
                    setting.transport =
                        Transport::from_code(word().number::<u8>().unwrap_or(0).into());
                    let handle = word().number::<u64>().unwrap_or(0);
                    setting.network = i64::try_from(handle).unwrap_or(0);
                }
                Some("cut") => {
                    let Ok(uid) = word().number() else {
                        continue;
                    };
                    let kinds = word().number().unwrap_or(WIFI | MOBILE);
                    let left = word().number().unwrap_or(0);
                    let app = CutApp {
                        uid,
                        kinds,
                        until: if left == 0 {
                            0
                        } else {
                            millis(boot).saturating_add(left)
                        },
                    };
                    let after = |other: &CutApp| other.uid <= uid;
                    let at = setting.apps.partition_point(after);
                    setting.apps.insert(at, app);
                }
                _ => {}
            }
        }
        setting
    }

    /// The bits of [`CutApp::kinds`] that hold on the network beneath: both while it is not known.
    fn here(&self) -> u8 {
        match self.transport {
            _ if self.network == 0 => WIFI | MOBILE,
            Transport::Unknown => WIFI | MOBILE,
            Transport::Cellular => MOBILE,
            Transport::Wifi | Transport::Ethernet | Transport::Other => WIFI,
        }
    }

    /// What the choice says of `app` at `now`, where the phone last said that it may go on until `used`.
    fn verdict(&self, app: &CutApp, used: u64, now: u64) -> Verdict {
        if now < app.until {
            Verdict::Goes
        } else if app.kinds & self.here() != 0 {
            Verdict::Cut
        } else if app.kinds & IN_USE != 0 && now >= used {
            Verdict::Asks
        } else {
            Verdict::Goes
        }
    }
}

/// What the choice says of an app at a moment.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum Verdict {
    Goes,
    /// Refused by the user's word, on this network.
    Cut,
    /// Let through by its time in use alone, which is over: only the phone knows.
    Asks,
}

/// What an open flow of an app may do with a byte or a packet now ([`Shared::stand`]).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(super) enum Stand {
    Goes,
    /// Not before the phone said whether the app is in use, which it is being asked.
    Waits,
    /// Its app's internet is cut: the flow ends.
    Ends,
}

/// What the phone said of an app that its time in use alone lets through, and the question about it.
#[derive(Clone, Copy, Debug, Default)]
struct Use {
    /// Until when it may go on, in time since the phone started; and from when on a byte that passes asks ahead.
    until: u64,
    ahead: u64,
    /// The number of the last question about it ([`State::questions`]); of the last one answered "not in use", and when.
    asked: u32,
    /// The last one answered with a time.
    granted: u32,
    denied: u32,
    denied_at: u64,
    question: Question,
}

/// Where the question about an app is.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
enum Question {
    #[default]
    None,
    /// To be put, at the earliest [`IN_USE_AGAIN`] after the last "no".
    Due,
    /// Put; and whether somebody came since, who waits for the next one.
    Out(bool),
}

/// What was refused of one app since it was cut, for "Now", in memory only, how late its next reset comes, and what the
/// phone said of its use.
#[derive(Clone, Copy, Debug, Default)]
struct Tries {
    lookups: u64,
    connections: u64,
    /// How long the next reset waits.
    wait: u64,
    /// When the last one went, in time since the phone started.
    last: u64,
    /// Whether it is in use.
    used: Use,
}

impl Tries {
    /// How long the reset of a connection refused `now` waits, on a phone where each try costs one of the questions Android
    /// answers in a boot (ADR 0067, decision 2 (g)): not at all at first, then twice as long each time, to
    /// [`PACE_LONGEST`], until the app was quiet for [`PACE_QUIET`]. The held SYN takes its repeats meanwhile, which ask nothing.
    fn pace(&mut self, now: u64) -> u64 {
        if now.saturating_sub(self.last) >= PACE_QUIET {
            self.wait = 0;
        }
        let wait = self.wait;
        self.wait = (wait * 2).clamp(PACE_FIRST, PACE_LONGEST);
        self.last = self.last.max(now.saturating_add(wait));
        wait
    }
}

/// What the engine holds of the cut: a leaf lock, under which nothing of the engine's is taken but the clock's reading.
#[derive(Default)]
struct State {
    /// The setting, its apps in the order of their UIDs.
    setting: CutSetting,
    /// What was refused of each app, at its place in the setting.
    tries: Vec<Tries>,
    /// And of what has no name.
    unnamed: Tries,
    /// The apps whose question is due, to be put by the engine's loop ([`ask_in_use`]).
    due: Vec<u32>,
    /// How many questions were put, about all apps: a question's number is never given again, so that an answer about an app that left
    /// the setting and came back meanwhile is not taken for the new question's.
    questions: u32,
    /// The refused tries in the connection log, by app and destination, each with when it was written ([`LOGGED_AGAIN`]).
    logged: Vec<((Option<u32>, SocketAddr), u64)>,
}

/// A time in milliseconds, as everything here is reckoned: whole numbers take less of the library than [`Duration`]'s two parts.
fn millis(time: Duration) -> u64 {
    let millis = time.as_secs().saturating_mul(1_000);
    millis.saturating_add(time.subsec_millis().into())
}

impl State {
    /// The place of the app whose code the UID `uid` runs.
    fn place(&self, uid: u32) -> Option<usize> {
        let app = app_of(uid);
        self.setting.apps.binary_search_by(|a| a.uid.cmp(&app)).ok()
    }

    fn verdict(&self, at: usize, now: u64) -> Verdict {
        let used = self.tries[at].used.until;
        self.setting.verdict(&self.setting.apps[at], used, now)
    }

    /// Whether the app `uid` is refused at `now`; what has no name is, while any app is.
    fn cut(&self, uid: Option<u32>, now: u64) -> bool {
        match uid {
            Some(uid) => self
                .place(uid)
                .is_some_and(|at| self.verdict(at, now) != Verdict::Goes),
            None => {
                self.setting.unnamed
                    && (0..self.setting.apps.len()).any(|at| self.verdict(at, now) != Verdict::Goes)
            }
        }
    }

    /// The place of the app `uid`, with the question about it at `question`.
    fn asked(&mut self, uid: u32, question: impl FnOnce(Question) -> bool) -> Option<&mut Use> {
        let at = self.place(uid)?;
        let used = &mut self.tries[at].used;
        question(used.question).then_some(used)
    }
}

/// The cut, as the engine's paths ask it ([`Shared::cut`]).
#[derive(Default)]
pub(super) struct Cuts {
    /// Whether any app has a choice: read before the lock.
    any: AtomicBool,
    /// Whether Android has named a flow of this engine's.
    named: AtomicBool,
    state: Mutex<State>,
    /// Woken when the setting or the network changed: every relayed connection waits on it, and every one being dialled.
    news: Notify,
    /// Wakes the engine's loop when a question about an app's use is due ([`ask_in_use`]).
    pub(super) asks: Notify,
    /// Woken when the phone answered one, and with the news: what waits for an answer looks again.
    said: Notify,
}

impl Shared {
    /// Sets the apps whose internet is cut, with the network beneath, as the network part last said. What is open and cut
    /// by it ends (the module's comment). A setting that says nothing new does nothing, and one with no app in it, after
    /// another such, touches no flow.
    pub(super) fn set_cut(&self, setting: CutSetting) {
        debug_assert!(setting.apps.is_sorted_by_key(|app| app.uid));
        // Who is cut by it and was not before: what they sent may wait in a tunnel with no flow left to tell it by.
        let mut newly = Vec::new();
        {
            let mut state = lock(&self.cuts.state);
            if state.setting == setting {
                return;
            }
            let none = state.setting.apps.is_empty() && setting.apps.is_empty();
            let now = self.cut_now();
            for app in &setting.apps {
                let before = state.place(app.uid).map(|at| state.verdict(at, now));
                if setting.verdict(app, 0, now) == Verdict::Cut && before != Some(Verdict::Cut) {
                    newly.push(Some(app.uid));
                }
            }
            if setting.unnamed && !newly.is_empty() {
                newly.push(None);
            }
            // What was counted goes on while its app stays in the setting.
            let tries = |app: &CutApp| state.place(app.uid).map(|at| state.tries[at]);
            state.tries = setting
                .apps
                .iter()
                .map(|app| tries(app).unwrap_or_default())
                .collect();
            self.cuts
                .any
                .store(!setting.apps.is_empty(), Ordering::Release);
            state.setting = setting;
            if none {
                return;
            }
        }
        // After the setting itself, as after a chain: what reads the new count reads the new setting too.
        self.chains.fetch_add(1, Ordering::Release);
        self.tunnels.end_cut(self, &newly);
        self.cuts.news.notify_waiters();
        self.cuts.said.notify_waiters();
    }

    /// Whether Android is asked again whose a flow is, which it said is `uid`'s: it named nobody, nobody's flow yet, and the flow
    /// would be refused for it.
    pub(super) fn asks_again(&self, uid: Option<u32>) -> bool {
        if uid.is_some() {
            self.cuts.named.store(true, Ordering::Relaxed);
            return false;
        }
        !self.cuts.named.load(Ordering::Relaxed) && self.cut(None)
    }

    /// How long since the phone started, in milliseconds.
    fn cut_now(&self) -> u64 {
        millis(self.clock.since_boot())
    }

    /// The setting now, for the engine that comes next.
    pub(super) fn cut_setting(&self) -> CutSetting {
        lock(&self.cuts.state).setting.clone()
    }

    /// Whether a new connection waits for its app's name before anything is dialled: while any app has a choice, on
    /// whichever network.
    pub(super) fn asks_first(&self) -> bool {
        self.cuts.any.load(Ordering::Acquire)
    }

    /// Whether the app `uid`, or what Android names no app for, is refused now (the module's comment). An app that its time in
    /// use alone lets through is, once that time is over, until the phone is asked again ([`Shared::passes`]).
    pub(super) fn cut(&self, uid: Option<u32>) -> bool {
        self.asks_first() && lock(&self.cuts.state).cut(uid, self.cut_now())
    }

    /// Whether what the app `uid` has open ends at once: it is refused by the user's word, whether in use or not. Where only the phone
    /// can tell, its next byte asks (decision 2 (d)).
    pub(super) fn cut_off(&self, uid: Option<u32>) -> bool {
        if !self.asks_first() {
            return false;
        }
        let now = self.cut_now();
        let state = lock(&self.cuts.state);
        let Some(uid) = uid else {
            return state.cut(None, now);
        };
        let at = state.place(uid);
        at.is_some_and(|at| state.verdict(at, now) == Verdict::Cut)
    }

    /// What an open flow of the app `uid` may do with a byte or a packet now. `awaited`, the flow's own and 0 at first, is the number
    /// of the question it waits for: put after it came, so that no older answer refuses it.
    pub(super) fn stand(&self, uid: Option<u32>, awaited: &mut u32) -> Stand {
        if !self.asks_first() {
            return Stand::Goes;
        }
        let now = self.cut_now();
        let mut held = lock(&self.cuts.state);
        let state = &mut *held;
        let Some(at) = uid.and_then(|uid| state.place(uid)) else {
            // Another app's; or of no name.
            return if state.cut(uid, now) {
                Stand::Ends
            } else {
                Stand::Goes
            };
        };
        let verdict = state.verdict(at, now);
        let app = state.setting.apps[at].uid;
        let used = &mut state.tries[at].used;
        // What it waited for was answered with a time, which is over: it waits anew, and no later "no" about another flow is its own.
        if used.granted >= *awaited {
            *awaited = 0;
        }
        let stand = match verdict {
            Verdict::Cut => return Stand::Ends,
            Verdict::Asks if *awaited != 0 && used.denied >= *awaited => return Stand::Ends,
            Verdict::Asks => {
                if *awaited == 0 {
                    *awaited = state.questions + 1;
                    if used.question == Question::Out(false) {
                        used.question = Question::Out(true);
                    }
                }
                Stand::Waits
            }
            Verdict::Goes => {
                *awaited = 0;
                // Two thirds of its time are over: it passes, and the phone is asked ahead.
                if !(used.ahead..used.until).contains(&now) {
                    return Stand::Goes;
                }
                Stand::Goes
            }
        };
        if used.question == Question::None {
            used.question = Question::Due;
            state.due.push(app);
            self.cuts.asks.notify_one();
        }
        stand
    }

    /// Whether a flow of the app `uid` may open, or a byte of an open one pass, now: at once, but where its time in use is over,
    /// and then once the phone has said whether the app is in use.
    pub(super) async fn passes(&self, uid: Option<u32>) -> bool {
        if !self.asks_first() {
            return true;
        }
        let mut awaited = 0;
        loop {
            // Before the question it follows, so that no answer is missed.
            let said = self.cuts.said.notified();
            match self.stand(uid, &mut awaited) {
                Stand::Goes => return true,
                Stand::Ends => return false,
                Stand::Waits => said.await,
            }
        }
    }

    /// How long the question due about the app `uid` waits still; `None` where none is due.
    fn due_in(&self, uid: u32) -> Option<u64> {
        let now = self.cut_now();
        let mut state = lock(&self.cuts.state);
        let used = state.asked(uid, |question| question == Question::Due)?;
        let from = if used.denied == 0 {
            0
        } else {
            used.denied_at.saturating_add(IN_USE_AGAIN)
        };
        Some(from.saturating_sub(now))
    }

    /// The number of the question about the app `uid`, put now; `None` where none is due.
    fn put(&self, uid: u32) -> Option<u32> {
        let mut state = lock(&self.cuts.state);
        let number = state.questions + 1;
        let used = state.asked(uid, |question| question == Question::Due)?;
        used.asked = number;
        used.question = Question::Out(false);
        state.questions = number;
        Some(number)
    }

    /// Takes the phone's answer to question `number` about the app `uid`: it may go on for `left`, not at all for zero. Whether
    /// the next question is due already.
    fn said(&self, uid: u32, number: u32, left: Duration) -> bool {
        let left = millis(left);
        let now = self.cut_now();
        let due = {
            let mut state = lock(&self.cuts.state);
            let out = |question: Question| matches!(question, Question::Out(_));
            let Some(used) = state.asked(uid, out).filter(|used| used.asked == number) else {
                // Its app has left the setting meanwhile, with what stood of it here.
                return false;
            };
            let more = used.question == Question::Out(true);
            used.question = Question::None;
            if left == 0 {
                (used.until, used.ahead) = (0, 0);
                (used.denied, used.denied_at) = (number, now);
                if more {
                    used.question = Question::Due;
                }
            } else {
                used.granted = number;
                used.until = now.saturating_add(left);
                used.ahead = now.saturating_add(left - left / 3);
            }
            used.question == Question::Due
        };
        self.cuts.said.notify_waiters();
        due
    }

    /// The handle of the network that a direct socket of the app `uid` is bound to, 0 for one that is not bound: the network
    /// beneath as the app is judged by it here, for one that is cut on another kind of network, and for what has no name, which
    /// may be that app's.
    ///
    /// # Errors
    /// "Refused" where the app is cut.
    pub(super) fn cut_network(&self, uid: Option<u32>) -> io::Result<i64> {
        if !self.asks_first() {
            return Ok(0);
        }
        let state = lock(&self.cuts.state);
        if state.cut(uid, self.cut_now()) {
            return Err(io::ErrorKind::ConnectionRefused.into());
        }
        let setting = &state.setting;
        let by_network = |app: &CutApp| app.kinds & (WIFI | MOBILE) != 0;
        let bound = match uid {
            Some(uid) => state
                .place(uid)
                .is_some_and(|at| by_network(&setting.apps[at])),
            None => setting.unnamed && setting.apps.iter().any(by_network),
        };
        Ok(if bound { setting.network } else { 0 })
    }

    /// Counts a try of `uid` that was refused, a `lookup` or a connection.
    pub(super) fn cut_tried(&self, uid: Option<u32>, lookup: bool) {
        self.tried(uid, lookup, false);
    }

    /// [`Shared::cut_tried`], and for a connection whose reset may be `held` how long it waits: not at all but for an app's, on
    /// a phone where questions are few ([`Tries::pace`]).
    fn tried(&self, uid: Option<u32>, lookup: bool, held: bool) -> u64 {
        let now = self.cut_now();
        let mut state = lock(&self.cuts.state);
        let paced = held && state.setting.paced && uid.is_some();
        let tries = match uid.map(|uid| state.place(uid)) {
            None => &mut state.unnamed,
            Some(Some(at)) => &mut state.tries[at],
            Some(None) => return 0,
        };
        if lookup {
            tries.lookups += 1;
        } else {
            tries.connections += 1;
        }
        if paced { tries.pace(now) } else { 0 }
    }

    /// Whether the connection log is to have the refused `flow`: not where the same app tried the same destination in the last
    /// [`LOGGED_AGAIN`].
    pub(super) fn cut_is_news(&self, flow: &Flow) -> bool {
        let now = self.cut_now();
        let logged = &mut lock(&self.cuts.state).logged;
        logged.retain(|(_, at)| now.saturating_sub(*at) < LOGGED_AGAIN);
        let which = (flow.uid, flow.destination);
        let news = logged.len() < LOGGED && logged.iter().all(|(known, _)| *known != which);
        if news {
            logged.push((which, now));
        }
        news
    }

    /// The answer a cut app's lookup gets, whatever its name: "no data", kept for no time, with the lookup counted. `None`
    /// for a message that is no query, which gets nothing of the resolver either.
    pub(super) fn cut_answer(&self, uid: Option<u32>, query: &[u8]) -> Option<Vec<u8>> {
        let question = crate::answers::question(query)?;
        let answer = crate::answers::blocked(query, &question)?;
        self.cut_tried(uid, true);
        Some(answer)
    }

    /// A connection of `uid`, which is cut, meets its refusal, counted, once its reset is due. Whether it is refused: not
    /// where the user let the app through meanwhile.
    pub(super) async fn cut_refuses(&self, uid: Option<u32>) -> bool {
        let news = self.cut_news();
        let wait = self.tried(uid, false, true);
        if wait == 0 {
            return true;
        }
        let _ = tokio::time::timeout(Duration::from_millis(wait), news).await;
        self.cut(uid)
    }

    /// Resolves at the next change of the setting or the network. Made before the question it follows, it misses none.
    pub(super) fn cut_news(&self) -> Notified<'_> {
        self.cuts.news.notified()
    }

    /// Resolves once the app of a connection that was let go, `uid` from then on, is cut.
    pub(super) async fn until_cut(&self, uid: &OnceLock<Option<u32>>) {
        loop {
            let news = self.cut_news();
            if uid.get().is_some_and(|&uid| self.cut_off(uid)) {
                return;
            }
            news.await;
        }
    }

    /// The same for an app that is known already.
    pub(super) async fn until_uid_cut(&self, uid: u32) {
        self.until_cut(&OnceLock::from(Some(uid))).await;
    }

    /// The answer to the lookup `query` of the app `uid`, sought by `answer`; or the empty one at once where the app is cut
    /// meanwhile, and nothing more is asked for it. Boxed, so that each way to an answer is not one more copy of this.
    pub(super) async fn unless_cut(
        &self,
        uid: Option<u32>,
        query: &[u8],
        answer: Pin<Box<dyn Future<Output = Option<Vec<u8>>> + Send + '_>>,
    ) -> Option<Vec<u8>> {
        let whose = OnceLock::from(uid);
        tokio::select! {
            biased;
            () = self.until_cut(&whose) => self.cut_answer(uid, query),
            answer = answer => answer,
        }
    }

    /// What was refused since the app was cut, or since the last clear, by UID, the lookups apart from the connections;
    /// `u32::MAX` for what has no name.
    pub(super) fn cut_tries(&self) -> Vec<(u32, u64, u64)> {
        let state = lock(&self.cuts.state);
        let apps = state.setting.apps.iter().map(|app| app.uid);
        apps.zip(&state.tries)
            .chain([(super::blocks::UNNAMED, &state.unnamed)])
            .filter(|(_, tries)| tries.lookups + tries.connections > 0)
            .map(|(uid, tries)| (uid, tries.lookups, tries.connections))
            .collect()
    }

    /// The phone's answer about the app `uid`, for a test with no loop: the question due is put, and answered `left`. Whether one
    /// was due.
    #[cfg(test)]
    pub(super) fn answered_in_use(&self, uid: u32, left: Duration) -> bool {
        lock(&self.cuts.state).due.clear();
        self.put(uid)
            .inspect(|&number| {
                self.said(uid, number, left);
            })
            .is_some()
    }

    /// Forgets what was counted, with the live view (ADR 0047's profile clears it); how late resets come stays.
    pub(super) fn clear_cut_tries(&self) {
        let mut state = lock(&self.cuts.state);
        let State { tries, unnamed, .. } = &mut *state;
        for tries in tries.iter_mut().chain([unnamed]) {
            (tries.lookups, tries.connections) = (0, 0);
        }
    }
}

/// Puts the questions that are due, each from a task of its own, which waits for the answer off the engine's loop.
pub(super) fn ask_in_use(shared: &Arc<Shared>) {
    let due = std::mem::take(&mut lock(&shared.cuts.state).due);
    for uid in due {
        let shared = Arc::clone(shared);
        super::spawn_task(async move {
            while let Some(wait) = shared.due_in(uid) {
                tokio::time::sleep(Duration::from_millis(wait)).await;
                let Some(number) = shared.put(uid) else {
                    return;
                };
                let platform = Arc::clone(&shared.platform);
                let asked = super::on_pool(move || platform.in_use(uid));
                let answer = tokio::time::timeout(IN_USE_BOUND, asked).await;
                let left = answer.ok().flatten().unwrap_or_default();
                if !shared.said(uid, number, left) {
                    return;
                }
            }
        });
    }
}

#[cfg(test)]
mod tests {
    use super::super::chain::Route;
    use super::super::clock::ManualClock;
    use super::super::resolver::{TcpLookups, connect_lookups};
    use super::super::tests::shared;
    use super::super::unnamed::{AID_DNS, LookupRoute};
    use super::super::{AppRoute, BlockSetting, Chain, TunnelSetting};
    use super::*;
    use crate::packet::{TCP, UDP};
    use std::collections::HashSet;
    use std::sync::Arc;
    use std::sync::atomic::AtomicUsize;
    use std::sync::mpsc;
    use tokio::io::{AsyncReadExt, AsyncWriteExt};

    const APP: u32 = 10_101;
    const OTHER: u32 = 10_102;
    const TOOL: u32 = 10_200;
    const EVERYWHERE: u8 = WIFI | MOBILE;
    /// The handles of two networks.
    const HOME: i64 = 0x64_cafe_d00d;
    const STREET: i64 = 0x65_cafe_d00d;

    fn server() -> SocketAddr {
        SocketAddr::from(([192, 0, 2, 7], 443))
    }

    /// [`APP`] cut by `kinds`, on the network `beneath`.
    fn setting(kinds: u8, beneath: (Transport, i64)) -> CutSetting {
        CutSetting {
            apps: vec![CutApp {
                uid: APP,
                kinds,
                until: 0,
            }],
            unnamed: true,
            paced: false,
            transport: beneath.0,
            network: beneath.1,
        }
    }

    const WIFI_AT_HOME: (Transport, i64) = (Transport::Wifi, HOME);

    /// The engine's state at a clock of its own, an hour after the phone started, with `setting`.
    fn cutting(setting: CutSetting) -> (Shared, Arc<ManualClock>) {
        let clock = ManualClock::at(1_794_873_600_000);
        let mut shared = shared();
        shared.clock = clock.clone();
        shared.set_cut(setting);
        (shared, clock)
    }

    fn lookup(name: &[u8]) -> Vec<u8> {
        let mut query = vec![0x51, 0x52, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0];
        query.extend_from_slice(name);
        query.extend_from_slice(&[0, 1, 0, 1]);
        query
    }

    /// The network part's text, line by line; a line of another key, or of no number where the UID stands, is left out, and
    /// what cannot be read elsewhere refuses.
    #[test]
    fn the_text_is_read_and_what_cannot_be_read_refuses() {
        let boot = Duration::from_secs(100);
        let read = |text: &str| CutSetting::read(text, boot);
        let app = |uid, kinds, until| CutApp { uid, kinds, until };
        assert_eq!(
            read(
                "unnamed 0\npaced 1\nnetwork 3 432902426637\ncut 10101 3 0\ncut 10102 6 90000\nlater 1 2 3"
            ),
            CutSetting {
                apps: vec![app(APP, 3, 0), app(OTHER, 6, 190_000)],
                unnamed: false,
                paced: true,
                transport: Transport::Cellular,
                network: 432_902_426_637,
            }
        );
        let closed = read("network one two\ncut ten 3 0\ncut 10101 all soon\ncut 10102");
        assert_eq!(
            closed.apps,
            [app(APP, EVERYWHERE, 0), app(OTHER, EVERYWHERE, 0)]
        );
        assert!(closed.unnamed, "no line of it");
        assert_eq!((closed.transport, closed.network), (Transport::Unknown, 0));
        assert!(!closed.paced);
        assert_eq!(read("").apps, []);
    }

    /// Decision 4: mobile data where the network is cellular, Wi-Fi for every other; until the network is known, by its kind
    /// and its handle, an app cut on one kind is refused. "Only while you use it" is refused as long as nobody says that the app
    /// is in use. Another app never is.
    #[test]
    fn an_app_is_cut_by_the_network_beneath() {
        use Transport::{Cellular, Ethernet, Other, Unknown, Wifi};
        for (transport, network, wifi, mobile) in [
            (Wifi, HOME, true, false),
            (Ethernet, HOME, true, false),
            (Other, HOME, true, false),
            (Cellular, HOME, false, true),
            (Unknown, HOME, true, true),
            (Wifi, 0, true, true),
            (Cellular, 0, true, true),
        ] {
            for (kinds, cut) in [
                (WIFI, wifi),
                (MOBILE, mobile),
                (EVERYWHERE, true),
                (IN_USE, true),
                (IN_USE | MOBILE, true),
            ] {
                let (shared, _) = cutting(setting(kinds, (transport, network)));
                let which = format!("{transport:?} {network} {kinds}");
                assert_eq!(shared.cut(Some(APP)), cut, "{which}");
                assert!(!shared.cut(Some(OTHER)), "{which}");
                assert!(shared.asks_first(), "{which}");
            }
        }
    }

    /// Decision 5 (a): "Allow for an hour" lets the app through on every network, for as long as the phone's own time says,
    /// a set clock or not; a clock that cannot be read lets nothing through.
    #[test]
    fn an_hours_allowance_ends_on_the_phones_own_time() {
        let mut allowed = setting(EVERYWHERE, WIFI_AT_HOME);
        allowed.apps[0].until = 2 * 3_600_000;
        let (shared, clock) = cutting(allowed);
        assert!(!shared.cut(Some(APP)));
        assert!(!shared.cut(None), "and nothing is cut for what has no name");
        assert!(
            shared.asks_first(),
            "but it is asked for, since the time ends"
        );
        clock.set(0);
        assert!(!shared.cut(Some(APP)));
        clock.pass(3_600_000 - 1);
        assert!(!shared.cut(Some(APP)));
        clock.pass(1);
        assert!(shared.cut(Some(APP)));
        assert!(shared.cut(None));
        clock.fail_boot();
        assert!(shared.cut(Some(APP)));
    }

    /// Decision 2 (a): by the app alone, before every other rule: the hold of an app the network part did not name, the
    /// tool, a tunnel, a stand-in, tracker blocking's allowances. Its log is hidden as its way says, cut or not.
    #[test]
    fn the_cut_comes_before_every_way() {
        let (shared, _) = cutting(CutSetting::default());
        let cut = |uid| {
            (
                matches!(shared.app_route(uid), Route::Cut),
                matches!(shared.route(uid, server()), Route::Cut),
                matches!(shared.tcp_route(uid, server()), Route::Cut),
            )
        };
        let all = (true, true, true);
        let none = (false, false, false);
        let chain = |apps: &[u32]| {
            *lock(&shared.chain) = Some(Arc::new(Chain {
                proxy: SocketAddr::from(([127, 0, 0, 1], 9)),
                credentials: None,
                tool: TOOL,
                apps: Some(apps.iter().copied().collect()),
                udp: true,
                log_destinations: false,
            }));
        };
        // Its way: directly; the tool; a tunnel; not named yet, and named since.
        let ways: [(&str, &dyn Fn()); 5] = [
            ("directly", &|| {}),
            ("the tool", &|| chain(&[APP, OTHER])),
            ("a tunnel", &|| {
                shared.tunnels.set(&TunnelSetting {
                    routes: [(APP, 1), (OTHER, 1)].into_iter().collect(),
                    ..TunnelSetting::default()
                });
            }),
            ("not named", &|| {
                shared.tunnels.set(&TunnelSetting {
                    known: Some(Arc::new(HashSet::from([TOOL]))),
                    ..TunnelSetting::default()
                });
            }),
            ("answered", &|| {
                let now = std::time::Instant::now();
                shared.tunnels.answered(APP, Some(AppRoute::Direct), now);
                shared.tunnels.answered(OTHER, Some(AppRoute::Direct), now);
            }),
        ];
        for (way, set) in ways {
            set();
            shared.set_cut(CutSetting::default());
            let hidden = shared.hides(Some(APP), server());
            assert_eq!(cut(Some(APP)), none, "{way}");
            shared.set_cut(setting(EVERYWHERE, WIFI_AT_HOME));
            assert_eq!(cut(Some(APP)), all, "{way}");
            assert_eq!(cut(Some(OTHER)), none, "{way}: an app beside it");
            assert_eq!(
                shared.hides(Some(APP), server()),
                hidden,
                "{way}: hidden as before"
            );
            assert_eq!(shared.hides_app(Some(APP)), hidden, "{way}");
        }
        // To a stand-in too, which is refused another way.
        let stand_in = SocketAddr::from(([198, 18, 0, 1], 443));
        assert!(matches!(shared.route(Some(APP), stand_in), Route::Cut));
        // Tracker blocking off, paused, with the app allowed: none of its exemptions reaches the cut.
        shared.set_blocking(BlockSetting {
            on: true,
            paused_until: Duration::MAX,
            apps_allowed: vec![(APP, Duration::MAX)],
            ..BlockSetting::default()
        });
        assert_eq!(cut(Some(APP)), all);
    }

    /// Decision 1 (c): what Android runs of the app under its SDK Runtime's UID counts as the app; another user's app of the
    /// same number does not.
    #[test]
    fn an_apps_sdk_runtime_is_cut_with_it() {
        let (shared, _) = cutting(setting(EVERYWHERE, WIFI_AT_HOME));
        assert!(shared.cut(Some(APP + 10_000)));
        assert!(!shared.cut(Some(OTHER + 10_000)));
        assert!(!shared.cut(Some(APP + 100_000)));
        shared.cut_tried(Some(APP + 10_000), false);
        assert_eq!(shared.cut_tries(), [(APP, 0, 1)]);
    }

    /// Decision 2 (e): what has no name is refused while an app is cut here and the setting says so, its lookups too; not on
    /// a network where nothing is cut, nor where the setting lets it through, as once Android is no longer asked. The lookups
    /// that Android's resolver sends for every app, and its encrypted ones, go on.
    #[test]
    fn what_has_no_name_is_refused_while_an_app_is_cut() {
        let (shared, _) = cutting(CutSetting::default());
        let dns = SocketAddr::from((shared.addresses.dns4, 53));
        assert!(matches!(shared.route(None, server()), Route::Direct));
        shared.set_cut(setting(MOBILE, (Transport::Cellular, STREET)));
        assert!(matches!(shared.route(None, server()), Route::Cut));
        assert!(matches!(
            shared.lookups_route(None, UDP, dns),
            LookupRoute::Route(Route::Cut)
        ));
        for (uid, protocol, to) in [
            (AID_DNS, UDP, dns),
            (AID_DNS, TCP, dns),
            (AID_DNS, TCP, SocketAddr::from(([9, 9, 9, 9], 853))),
            (0, TCP, SocketAddr::from(([9, 9, 9, 9], 853))),
        ] {
            let route = shared.lookup_route(Some(uid), protocol, to);
            assert!(
                matches!(route, Some(LookupRoute::Route(Route::Direct))),
                "{uid} {to}"
            );
        }
        shared.set_cut(setting(MOBILE, WIFI_AT_HOME));
        assert!(matches!(shared.route(None, server()), Route::Direct));
        shared.set_cut(CutSetting {
            unnamed: false,
            ..setting(EVERYWHERE, WIFI_AT_HOME)
        });
        assert!(matches!(shared.route(None, server()), Route::Direct));
        assert!(matches!(shared.route(Some(APP), server()), Route::Cut));
    }

    /// Decision 4: a direct socket of an app cut on one kind of network is bound to the network it is judged for, and only
    /// such an app's; one of a cut app is refused.
    #[test]
    fn a_socket_is_bound_where_its_app_is_cut_on_another_network() {
        let bound = |kinds, beneath, uid| {
            let (shared, _) = cutting(setting(kinds, beneath));
            shared.cut_network(uid).map_err(|error| error.kind())
        };
        let on_mobile = (Transport::Cellular, STREET);
        let refused = Err(io::ErrorKind::ConnectionRefused);
        assert_eq!(bound(MOBILE, WIFI_AT_HOME, Some(APP)), Ok(HOME));
        assert_eq!(bound(WIFI, on_mobile, Some(APP)), Ok(STREET));
        assert_eq!(bound(MOBILE, on_mobile, Some(APP)), refused);
        assert_eq!(bound(MOBILE, on_mobile, None), refused);
        assert_eq!(bound(MOBILE, WIFI_AT_HOME, Some(OTHER)), Ok(0));
        assert_eq!(
            bound(MOBILE, WIFI_AT_HOME, None),
            Ok(HOME),
            "it may be the app's"
        );
        assert_eq!(bound(EVERYWHERE, WIFI_AT_HOME, Some(APP)), refused);
        // Neither an app kept to its use alone, here in its hour, nor any while no app has a choice.
        let mut kept = setting(IN_USE, WIFI_AT_HOME);
        kept.apps[0].until = u64::MAX;
        for setting in [kept, CutSetting::default()] {
            let (shared, _) = cutting(setting);
            assert_eq!(shared.cut_network(Some(APP)).ok(), Some(0));
        }
    }

    /// Decision 2 (g): at once the first time, then later and later, to half a minute and no more; at once again after a minute
    /// of quiet since the last reset went. Only for a connection over TCP of an app that Android names, and only where the
    /// setting says that a question costs a descriptor.
    #[test]
    fn resets_come_later_and_later_where_questions_are_few() {
        let mut paced = setting(EVERYWHERE, WIFI_AT_HOME);
        paced.paced = true;
        let (shared, clock) = cutting(paced);
        let mut waits = Vec::new();
        for _ in 0..11 {
            // Neither a datagram refused nor a lookup makes the next reset later.
            shared.cut_tried(Some(APP), false);
            shared.cut_tried(Some(APP), true);
            let wait = shared.tried(Some(APP), false, true);
            waits.push(wait);
            clock.pass(wait);
        }
        assert_eq!(
            waits,
            [
                0, 250, 500, 1_000, 2_000, 4_000, 8_000, 16_000, 30_000, 30_000, 30_000
            ]
        );
        clock.pass(59_999);
        assert_eq!(shared.tried(Some(APP), false, true), 30_000);
        clock.pass(30_000 + 60_000);
        assert_eq!(shared.tried(Some(APP), false, true), 0);
        for _ in 0..3 {
            assert_eq!(shared.tried(None, false, true), 0, "no app's");
        }
        let (shared, _) = cutting(setting(EVERYWHERE, WIFI_AT_HOME));
        for _ in 0..3 {
            assert_eq!(shared.tried(Some(APP), false, true), 0, "another phone");
        }
    }

    /// The held reset goes once its time is over; and where the user lets the app through meanwhile, it does not go at all.
    #[tokio::test(start_paused = true)]
    async fn a_reset_that_waits_is_called_off_by_the_user() {
        let mut paced = setting(EVERYWHERE, WIFI_AT_HOME);
        paced.paced = true;
        let (shared, _) = cutting(paced);
        let shared = Arc::new(shared);
        assert!(shared.cut_refuses(Some(APP)).await, "the first at once");
        let began = tokio::time::Instant::now();
        assert!(shared.cut_refuses(Some(APP)).await);
        assert!(millis(began.elapsed()) >= PACE_FIRST);
        let waiting = Arc::clone(&shared);
        let third = tokio::spawn(async move { waiting.cut_refuses(Some(APP)).await });
        tokio::task::yield_now().await;
        let began = tokio::time::Instant::now();
        shared.set_cut(CutSetting::default());
        assert!(matches!(third.await, Ok(false)), "let through");
        assert!(millis(began.elapsed()) < PACE_FIRST, "at once");
    }

    /// A phone whose user the test plays: each question gets the next answer, in milliseconds, once the test gives it.
    struct User {
        asked: AtomicUsize,
        answers: Mutex<mpsc::Receiver<u64>>,
    }

    impl super::super::Platform for User {
        fn owner(&self, _: u8, _: SocketAddr, _: SocketAddr) -> Option<u32> {
            None
        }
        fn protect(&self, _: std::os::fd::RawFd) -> bool {
            true
        }
        fn log(&self, _: &[u8]) {}
        fn in_use(&self, uid: u32) -> Duration {
            assert_eq!(uid, APP);
            self.asked.fetch_add(1, Ordering::Relaxed);
            let answer = lock(&self.answers).recv();
            answer.map_or(Duration::ZERO, Duration::from_millis)
        }
    }

    /// The engine's state with [`APP`] let through only while it is in use, on that phone, and its loop's part in it.
    fn asking() -> (Arc<Shared>, Arc<ManualClock>, Arc<User>, mpsc::Sender<u64>) {
        let (answer, answers) = mpsc::channel();
        let user = Arc::new(User {
            asked: AtomicUsize::new(0),
            answers: Mutex::new(answers),
        });
        let clock = ManualClock::at(1_794_873_600_000);
        let mut shared = super::super::tests::shared_with(Arc::<User>::clone(&user));
        shared.clock = clock.clone();
        shared.set_cut(setting(IN_USE, WIFI_AT_HOME));
        let shared = Arc::new(shared);
        let asks = Arc::clone(&shared);
        tokio::spawn(async move {
            loop {
                asks.cuts.asks.notified().await;
                ask_in_use(&asks);
            }
        });
        (shared, clock, user, answer)
    }

    impl User {
        fn asked(&self) -> usize {
            self.asked.load(Ordering::Relaxed)
        }

        /// Once `n` questions were put, within five seconds.
        async fn asked_for(&self, n: usize) {
            for _ in 0..500 {
                if self.asked() >= n {
                    break;
                }
                tokio::time::sleep(Duration::from_millis(10)).await;
            }
            assert_eq!(self.asked(), n);
        }
    }

    /// Decision 3 (a): an app in use is asked about as its first flow opens, and goes on for the time the phone gave with no other
    /// question, but one ahead once two thirds of it are over, at which nothing waits. Its SDK Runtime is asked about as the app. What
    /// is open of it does not end as the setting is handed again.
    #[tokio::test]
    async fn an_app_in_use_goes_on_for_its_time_and_is_asked_about_ahead() {
        let (shared, clock, user, answer) = asking();
        assert!(shared.cut(Some(APP)), "nobody said that it is in use");
        assert!(!shared.cut_off(Some(APP)), "only the phone knows");
        assert!(shared.passes(Some(OTHER)).await);
        assert_eq!(user.asked(), 0, "another app is nobody's question");
        let _ = answer.send(30_000);
        assert!(shared.passes(Some(APP + 10_000)).await);
        assert_eq!(user.asked(), 1);
        clock.pass(19_999);
        assert!(shared.passes(Some(APP)).await);
        assert!(!shared.cut(Some(APP)));
        tokio::time::sleep(Duration::from_millis(50)).await;
        assert_eq!(user.asked(), 1, "its time is long enough");
        clock.pass(1);
        let mut awaited = 0;
        for _ in 0..3 {
            assert_eq!(shared.stand(Some(APP), &mut awaited), Stand::Goes);
        }
        user.asked_for(2).await;
        let _ = answer.send(30_000);
        tokio::time::sleep(Duration::from_millis(50)).await;
        clock.pass(19_000);
        assert_eq!(shared.stand(Some(APP), &mut awaited), Stand::Goes);
        assert_eq!(user.asked(), 2, "the new time counts from its answer");
        clock.pass(11_000);
        assert!(shared.cut(Some(APP)), "over");
        assert!(!shared.cut_off(Some(APP)));
    }

    /// Decision 3 (c): who comes while a question is out waits for the next, since the user may have opened the app since it was
    /// put; that one begins without anybody else coming, a moment after the "no", and serves all who wait.
    #[tokio::test]
    async fn no_answer_to_an_older_question_refuses_who_came_later() {
        let (shared, _, user, answer) = asking();
        let comes = || {
            let shared = Arc::clone(&shared);
            tokio::spawn(async move { shared.passes(Some(APP)).await })
        };
        let first = [comes(), comes()];
        user.asked_for(1).await;
        let later = [comes(), comes()];
        tokio::time::sleep(Duration::from_millis(20)).await;
        let _ = answer.send(0);
        let denied = std::time::Instant::now();
        for came in first {
            assert!(matches!(came.await, Ok(false)));
        }
        assert!(later.iter().all(|came| !came.is_finished()));
        // The phone's own time does not go on here: the pause is the whole of it.
        user.asked_for(2).await;
        assert!(millis(denied.elapsed()) >= IN_USE_AGAIN);
        let _ = answer.send(30_000);
        for came in later {
            assert!(matches!(came.await, Ok(true)));
        }
        assert_eq!(user.asked(), 2);
    }

    /// Where the choice changes while the phone is asked, nobody waits for it any more: let through, or refused for good. A phone that
    /// does not answer in time says "no".
    #[tokio::test]
    async fn a_question_is_waited_for_no_longer_than_it_stands() {
        let (shared, _, user, answer) = asking();
        let comes = || {
            let shared = Arc::clone(&shared);
            tokio::spawn(async move { shared.passes(Some(APP)).await })
        };
        let waits = comes();
        user.asked_for(1).await;
        shared.set_cut(CutSetting::default());
        assert!(matches!(waits.await, Ok(true)));
        let _ = answer.send(0);
        shared.set_cut(setting(IN_USE, WIFI_AT_HOME));
        let waits = comes();
        user.asked_for(2).await;
        shared.set_cut(setting(EVERYWHERE, WIFI_AT_HOME));
        assert!(matches!(waits.await, Ok(false)));
        let _ = answer.send(0);
        shared.set_cut(CutSetting::default());
        shared.set_cut(setting(IN_USE, WIFI_AT_HOME));
        let waits = comes();
        user.asked_for(3).await;
        let asked = std::time::Instant::now();
        assert!(matches!(waits.await, Ok(false)), "no answer");
        let took = asked.elapsed();
        assert!(took > IN_USE_BOUND / 2 && took < IN_USE_BOUND * 2);
        let _ = answer.send(0);
    }

    /// A flow that waited once and then said nothing is not ended by a later "no", which another flow of its app got: it asks for itself.
    #[test]
    fn a_later_no_does_not_end_a_flow_that_was_let_through_and_stayed_quiet() {
        let (shared, clock) = cutting(setting(IN_USE, WIFI_AT_HOME));
        let (mut quiet, mut other) = (0, 0);
        assert_eq!(shared.stand(Some(APP), &mut quiet), Stand::Waits);
        assert!(shared.answered_in_use(APP, Duration::from_secs(30)));
        clock.pass(60_000);
        assert_eq!(shared.stand(Some(APP), &mut other), Stand::Waits);
        assert!(shared.answered_in_use(APP, Duration::ZERO));
        assert_eq!(shared.stand(Some(APP), &mut other), Stand::Ends);
        clock.pass(3_600_000);
        assert_eq!(shared.stand(Some(APP), &mut quiet), Stand::Waits);
        assert!(shared.answered_in_use(APP, Duration::ZERO));
        assert_eq!(shared.stand(Some(APP), &mut quiet), Stand::Ends);
    }

    /// An answer about an app that left the setting and came back meanwhile is not the new question's; and a flow that waited since
    /// before goes by the new one's.
    #[test]
    fn an_answer_from_before_the_app_came_back_is_not_taken() {
        let (shared, _) = cutting(setting(IN_USE, WIFI_AT_HOME));
        let (mut before, mut after) = (0, 0);
        assert_eq!(shared.stand(Some(APP), &mut before), Stand::Waits);
        let old = shared.put(APP);
        shared.set_cut(CutSetting::default());
        shared.set_cut(setting(IN_USE, WIFI_AT_HOME));
        assert_eq!(shared.stand(Some(APP), &mut after), Stand::Waits);
        let new = shared.put(APP);
        assert!(old.is_some() && new.is_some() && old != new);
        shared.said(APP, old.unwrap_or_default(), Duration::from_secs(30));
        assert_eq!(shared.stand(Some(APP), &mut after), Stand::Waits);
        shared.said(APP, new.unwrap_or_default(), Duration::ZERO);
        assert_eq!(shared.stand(Some(APP), &mut before), Stand::Ends);
        assert_eq!(shared.stand(Some(APP), &mut after), Stand::Ends);
    }

    /// An open flow past its app's time: it waits while the phone is asked, goes on where the app is in use, and ends where it is
    /// not, by an answer to a question put since it began to wait; a "no" also ends the time given before it.
    #[test]
    fn an_open_flow_stands_by_the_answer_it_waited_for() {
        let (shared, clock) = cutting(setting(IN_USE, WIFI_AT_HOME));
        let (time, no) = (Duration::from_secs(30), Duration::ZERO);
        let (mut one, mut two) = (0, 0);
        assert_eq!(shared.stand(Some(APP), &mut one), Stand::Waits);
        assert_eq!(shared.stand(Some(APP), &mut one), Stand::Waits);
        assert!(shared.answered_in_use(APP, time));
        assert!(!shared.answered_in_use(APP, time), "one question for both");
        assert_eq!(shared.stand(Some(APP), &mut one), Stand::Goes);
        clock.pass(20_000);
        assert_eq!(shared.stand(Some(APP), &mut two), Stand::Goes);
        assert!(shared.answered_in_use(APP, no), "asked ahead");
        assert_eq!(shared.stand(Some(APP), &mut one), Stand::Waits);
        assert!(shared.answered_in_use(APP, no));
        assert_eq!(shared.stand(Some(APP), &mut one), Stand::Ends);
        assert_eq!(
            shared.stand(Some(APP), &mut two),
            Stand::Waits,
            "came after"
        );
        assert!(shared.answered_in_use(APP, time));
        assert_eq!(shared.stand(Some(APP), &mut two), Stand::Goes);
        // On a network it is kept off, its use does not matter.
        shared.set_cut(setting(IN_USE | MOBILE, (Transport::Cellular, STREET)));
        assert!(shared.cut_off(Some(APP)));
        assert_eq!(shared.stand(Some(APP), &mut two), Stand::Ends);
        assert_eq!(shared.stand(None, &mut 0), Stand::Ends, "no name");
    }

    /// While the VPN starts Android names nobody's flow: the first is asked about again before it is refused for want of a name; once one
    /// was named, or while nothing is cut, once.
    #[tokio::test]
    async fn the_first_flow_is_asked_about_again_until_android_names_one() {
        /// Names a flow [`OTHER`]'s from the question `.1` on.
        struct Starting(AtomicUsize, usize);
        impl super::super::Platform for Starting {
            fn owner(&self, _: u8, _: SocketAddr, _: SocketAddr) -> Option<u32> {
                (self.0.fetch_add(1, Ordering::Relaxed) >= self.1).then_some(OTHER)
            }
            fn protect(&self, _: std::os::fd::RawFd) -> bool {
                true
            }
            fn log(&self, _: &[u8]) {}
        }
        let app = SocketAddr::from(([10, 215, 173, 1], 40_000));
        for (cut, from, named, asked) in [
            (EVERYWHERE, 3, Some(OTHER), 4),
            (EVERYWHERE, 99, None, 6),
            (0, 3, None, 1),
        ] {
            let phone = Arc::new(Starting(AtomicUsize::new(0), from));
            let shared = super::super::tests::shared_with(Arc::<Starting>::clone(&phone));
            shared.set_cut(setting(cut, WIFI_AT_HOME));
            let shared = Arc::new(shared);
            let owner = || super::super::upstream::owner(&shared, TCP, app, server());
            assert_eq!(owner().await, named);
            assert_eq!(phone.0.load(Ordering::Relaxed), asked);
            if named.is_some() {
                assert!(!shared.asks_again(None), "one was named");
            }
        }
    }

    /// Decision 4, for what is open already: a mapping on the direct path is of the network its app was judged for, so that a choice made
    /// since asks for another; what has no name is bound as the app it may be of.
    #[test]
    fn what_has_no_name_is_bound_as_the_app_it_may_be_of() {
        let (shared, _) = cutting(setting(MOBILE, WIFI_AT_HOME));
        assert_eq!(shared.cut_network(None).ok(), Some(HOME));
        let mut let_through = setting(MOBILE, WIFI_AT_HOME);
        let_through.unnamed = false;
        shared.set_cut(let_through);
        assert_eq!(shared.cut_network(None).ok(), Some(0));
        shared.set_cut(setting(IN_USE, WIFI_AT_HOME));
        shared.answered_in_use(APP, Duration::ZERO);
        assert!(shared.cut_network(None).is_err(), "refused");
    }

    /// Decision 7 (b): the connection log has a refused try once in ten minutes for each app and destination, and no more than so
    /// many at a time.
    #[test]
    fn a_refused_try_is_logged_once_in_ten_minutes_for_each_destination() {
        let (shared, clock) = cutting(setting(EVERYWHERE, WIFI_AT_HOME));
        let shared = Arc::new(shared);
        let news = |uid, to: SocketAddr| {
            let (_, flow) = super::super::udp::begin_udp(&shared, to, to, uid);
            shared.cut_is_news(&flow)
        };
        let other = SocketAddr::from(([192, 0, 2, 8], 443));
        assert!(news(Some(APP), server()));
        assert!(!news(Some(APP), server()));
        assert!(news(Some(APP), other) && news(None, server()));
        clock.pass(600_000 - 1);
        assert!(!news(Some(APP), server()));
        clock.pass(1);
        assert!(news(Some(APP), server()));
        for port in 1..=1_100 {
            news(Some(OTHER), SocketAddr::from(([192, 0, 2, 9], port)));
        }
        assert_eq!(lock(&shared.cuts.state).logged.len(), LOGGED);
        assert!(!news(Some(APP), other), "no room");
        clock.pass(600_000);
        assert!(news(Some(APP), other));
    }

    /// What was refused is counted for each app, lookups apart from connections, and for what has no name; it goes on over a
    /// setting that keeps the app, goes with an app let through, and is forgotten with the live view.
    #[test]
    fn tries_are_counted_by_app_and_forgotten_with_the_live_view() {
        let (shared, _) = cutting(setting(EVERYWHERE, WIFI_AT_HOME));
        assert_eq!(shared.cut_tries(), []);
        shared.cut_tried(Some(APP), true);
        shared.cut_tried(Some(APP), false);
        shared.cut_tried(Some(APP), false);
        shared.cut_tried(None, false);
        shared.cut_tried(Some(OTHER), false);
        assert_eq!(shared.cut_tries(), [(APP, 1, 2), (u32::MAX, 0, 1)]);
        // Handed again with an app before it, on another network.
        let mut both = setting(EVERYWHERE, (Transport::Cellular, STREET));
        let before = CutApp {
            uid: APP - 1,
            ..both.apps[0]
        };
        both.apps.insert(0, before);
        shared.set_cut(both);
        shared.cut_tried(Some(APP - 1), true);
        assert_eq!(
            shared.cut_tries(),
            [(APP - 1, 1, 0), (APP, 1, 2), (u32::MAX, 0, 1)]
        );
        shared.clear_activity();
        assert_eq!(shared.cut_tries(), []);
        assert!(shared.cut(Some(APP)), "the cut itself stays");
        shared.cut_tried(Some(APP), false);
        shared.set_cut(CutSetting::default());
        shared.set_cut(setting(EVERYWHERE, WIFI_AT_HOME));
        assert_eq!(shared.cut_tries(), [], "let through between");
    }

    /// The flows are decided again, and the relays woken, only by a setting that may end some: not by the same one again,
    /// nor by a change of the network while no app has a choice.
    #[tokio::test(start_paused = true)]
    async fn only_a_change_that_may_cut_wakes_anything() {
        // What each relayed connection holds for it, beside its two buffers of 16 KiB (`tcp::relay`).
        assert!(size_of::<Notified<'_>>() <= 64);
        let (shared, _) = cutting(CutSetting::default());
        let woken = async |next: CutSetting| {
            let news = shared.cut_news();
            let before = shared.chains.load(Ordering::Acquire);
            shared.set_cut(next);
            let woken = tokio::time::timeout(Duration::from_millis(1), news)
                .await
                .is_ok();
            assert_eq!(shared.chains.load(Ordering::Acquire) != before, woken);
            woken
        };
        let none = |transport, network| CutSetting {
            transport,
            network,
            ..CutSetting::default()
        };
        assert!(!woken(none(Transport::Wifi, HOME)).await);
        assert!(!shared.asks_first());
        assert!(!woken(none(Transport::Cellular, STREET)).await);
        assert!(woken(setting(MOBILE, WIFI_AT_HOME)).await);
        assert!(!woken(setting(MOBILE, WIFI_AT_HOME)).await, "the same");
        assert!(woken(setting(MOBILE, (Transport::Cellular, STREET))).await);
        assert_eq!(
            shared.cut_setting(),
            setting(MOBILE, (Transport::Cellular, STREET))
        );
        assert!(
            woken(none(Transport::Cellular, STREET)).await,
            "let through"
        );
        assert!(!shared.asks_first());
    }

    /// A connection being dialled is given up as its app is cut, once it is known whose it is.
    #[tokio::test(start_paused = true)]
    async fn a_dial_is_given_up_as_its_app_is_cut() {
        let (shared, _) = cutting(CutSetting::default());
        let uid = OnceLock::new();
        let moment = Duration::from_millis(1);
        let mut given_up = std::pin::pin!(shared.until_cut(&uid));
        let ended = tokio::time::timeout(moment, &mut given_up).await;
        assert!(ended.is_err());
        shared.set_cut(setting(EVERYWHERE, WIFI_AT_HOME));
        let ended = tokio::time::timeout(moment, &mut given_up).await;
        assert!(ended.is_err(), "nobody's yet");
        shared.set_cut(setting(MOBILE, WIFI_AT_HOME));
        let _ = uid.set(Some(APP));
        let ended = tokio::time::timeout(moment, &mut given_up).await;
        assert!(ended.is_err(), "its app is not cut here");
        shared.set_cut(setting(MOBILE, (Transport::Cellular, STREET)));
        let ended = tokio::time::timeout(moment, &mut given_up).await;
        assert!(ended.is_ok());
    }

    /// Decision 2 (c), over TCP: each lookup of a cut app on a connection to the network part's address gets the empty answer,
    /// kept for no time, whichever way the connection was opened by; what is no query gets nothing.
    #[tokio::test]
    async fn a_cut_apps_lookups_over_tcp_are_answered_empty() -> io::Result<()> {
        let (shared, _) = cutting(setting(EVERYWHERE, WIFI_AT_HOME));
        let shared = Arc::new(shared);
        let at = SocketAddr::from((shared.addresses.dns4, 53));
        let chain = Arc::new(Chain {
            proxy: SocketAddr::from(([127, 0, 0, 1], 9)),
            credentials: None,
            tool: TOOL,
            apps: None,
            udp: true,
            log_destinations: false,
        });
        for route in [
            TcpLookups::Unnamed(at, Some(APP)),
            TcpLookups::Encrypted(Some(APP)),
            TcpLookups::Tool(chain, Some(APP)),
        ] {
            let mut stream = connect_lookups(&shared, route).await?;
            assert!(shared.resolver.serves(&stream), "the engine's own listener");
            let query = lookup(b"\x03www\x07example\x00");
            stream.write_all(&[0, 3, 1, 2, 3]).await?;
            for _ in 0..2 {
                let length = u16::try_from(query.len()).unwrap_or(0).to_be_bytes();
                stream.write_all(&[&length[..], &query].concat()).await?;
                let mut length = [0u8; 2];
                stream.read_exact(&mut length).await?;
                let mut answer = vec![0u8; usize::from(u16::from_be_bytes(length))];
                stream.read_exact(&mut answer).await?;
                let question = crate::answers::question(&query);
                let empty = question.and_then(|q| crate::answers::blocked(&query, &q));
                assert_eq!(Some(answer), empty);
            }
        }
        assert_eq!(shared.cut_tries(), [(APP, 6, 0)]);
        Ok(())
    }
}
