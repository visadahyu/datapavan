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

use super::proxied::app_of;
use super::{Clock, Shared, lock};
use crate::Number;
use crate::local::Transport;
use std::io;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Mutex, OnceLock};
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
const PACE_FIRST: Duration = Duration::from_millis(250);
const PACE_LONGEST: Duration = Duration::from_secs(30);
/// How long after the last reset the next one goes at once again.
const PACE_QUIET: Duration = Duration::from_mins(1);

/// One app the user cut, on some networks or on all.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct CutApp {
    /// Its UID, which stands for its SDK Runtime's too.
    pub uid: u32,
    /// The sum of 1, cut on Wi-Fi and every other network but mobile data; 2, cut on mobile data; and 4, let through only
    /// while the user uses it.
    pub kinds: u8,
    /// Until when "Allow for an hour" lets it through, in time since the phone started; zero for not at all.
    pub until: Duration,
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
                    setting.apps.push(CutApp {
                        uid,
                        kinds,
                        until: if left == 0 {
                            Duration::ZERO
                        } else {
                            boot.saturating_add(Duration::from_millis(left))
                        },
                    });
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

    /// Whether `app` is refused now.
    fn refuses(&self, app: &CutApp, clock: &dyn Clock) -> bool {
        if !app.until.is_zero() && clock.since_boot() < app.until {
            return false;
        }
        app.kinds & self.here() != 0 || (app.kinds & IN_USE != 0 && !in_use(app.uid))
    }
}

/// Whether the app `uid`, which its time in use alone lets through, is in use now. Nobody says yet (ADR 0067's unit 3 asks
/// the network part): never, so that such an app is refused as a cut one.
fn in_use(_uid: u32) -> bool {
    false
}

/// What was refused of one app since it was cut, for "Now", in memory only, and how late its next reset comes.
#[derive(Clone, Copy, Debug, Default)]
struct Tries {
    lookups: u64,
    connections: u64,
    /// How long the next reset waits.
    wait: Duration,
    /// When the last one went, in time since the phone started.
    last: Duration,
}

impl Tries {
    /// How long the reset of a connection refused `now` waits, on a phone where each try costs one of the questions Android
    /// answers in a boot (ADR 0067, decision 2 (g)): not at all at first, then twice as long each time, to
    /// [`PACE_LONGEST`], until the app was quiet for [`PACE_QUIET`]. The held SYN takes its repeats meanwhile, which ask nothing.
    fn pace(&mut self, now: Duration) -> Duration {
        if now.saturating_sub(self.last) >= PACE_QUIET {
            self.wait = Duration::ZERO;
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
}

impl State {
    /// The place of the app whose code the UID `uid` runs.
    fn place(&self, uid: u32) -> Option<usize> {
        let app = app_of(uid);
        self.setting.apps.binary_search_by(|a| a.uid.cmp(&app)).ok()
    }

    fn cut(&self, uid: Option<u32>, clock: &dyn Clock) -> bool {
        let setting = &self.setting;
        match uid {
            Some(uid) => self
                .place(uid)
                .is_some_and(|at| setting.refuses(&setting.apps[at], clock)),
            None => setting.unnamed && setting.apps.iter().any(|app| setting.refuses(app, clock)),
        }
    }
}

/// The cut, as the engine's paths ask it ([`Shared::cut`]).
#[derive(Default)]
pub(super) struct Cuts {
    /// Whether any app has a choice: read before the lock.
    any: AtomicBool,
    state: Mutex<State>,
    /// Woken when the setting or the network changed: every relayed connection waits on it, and every one being dialled.
    news: Notify,
}

impl Shared {
    /// Sets the apps whose internet is cut, with the network beneath, as the network part last said. What is open and cut
    /// by it ends (the module's comment). A setting that says nothing new does nothing, and one with no app in it, after
    /// another such, touches no flow.
    pub(super) fn set_cut(&self, mut setting: CutSetting) {
        crate::sort_by(&mut setting.apps, |a, b| a.uid.cmp(&b.uid));
        {
            let mut state = lock(&self.cuts.state);
            if state.setting == setting {
                return;
            }
            let none = state.setting.apps.is_empty() && setting.apps.is_empty();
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
        self.tunnels.end_cut(self);
        self.cuts.news.notify_waiters();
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

    /// Whether the app `uid`, or what Android names no app for, is refused now (the module's comment).
    pub(super) fn cut(&self, uid: Option<u32>) -> bool {
        self.asks_first() && lock(&self.cuts.state).cut(uid, &*self.clock)
    }

    /// The handle of the network that a direct socket of the app `uid` is bound to, 0 for one that is not bound: the network
    /// beneath as the app is judged by it here, for one that is cut on another kind of network.
    ///
    /// # Errors
    /// "Refused" where the app is cut.
    pub(super) fn cut_network(&self, uid: Option<u32>) -> io::Result<i64> {
        if !self.asks_first() {
            return Ok(0);
        }
        let state = lock(&self.cuts.state);
        if state.cut(uid, &*self.clock) {
            return Err(io::ErrorKind::ConnectionRefused.into());
        }
        let at = uid.and_then(|uid| state.place(uid));
        Ok(at.map_or(0, |at| {
            if state.setting.apps[at].kinds & (WIFI | MOBILE) == 0 {
                0
            } else {
                state.setting.network
            }
        }))
    }

    /// Counts a try of `uid` that was refused, a `lookup` or a connection.
    pub(super) fn cut_tried(&self, uid: Option<u32>, lookup: bool) {
        self.tried(uid, lookup, false);
    }

    /// [`Shared::cut_tried`], and for a connection whose reset may be `held` how long it waits: not at all but for an app's, on
    /// a phone where questions are few ([`Tries::pace`]).
    fn tried(&self, uid: Option<u32>, lookup: bool, held: bool) -> Duration {
        let now = self.clock.since_boot();
        let mut state = lock(&self.cuts.state);
        let paced = held && state.setting.paced && uid.is_some();
        let tries = match uid.map(|uid| state.place(uid)) {
            None => &mut state.unnamed,
            Some(Some(at)) => &mut state.tries[at],
            Some(None) => return Duration::ZERO,
        };
        if lookup {
            tries.lookups += 1;
        } else {
            tries.connections += 1;
        }
        if paced {
            tries.pace(now)
        } else {
            Duration::ZERO
        }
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
        if wait.is_zero() {
            return true;
        }
        let _ = tokio::time::timeout(wait, news).await;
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
            if uid.get().is_some_and(|&uid| self.cut(uid)) {
                return;
            }
            news.await;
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

    /// Forgets what was counted, with the live view (ADR 0047's profile clears it); how late resets come stays.
    pub(super) fn clear_cut_tries(&self) {
        let mut state = lock(&self.cuts.state);
        let State { tries, unnamed, .. } = &mut *state;
        for tries in tries.iter_mut().chain([unnamed]) {
            (tries.lookups, tries.connections) = (0, 0);
        }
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
    use std::net::SocketAddr;
    use std::sync::Arc;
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
                until: Duration::ZERO,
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
                apps: vec![
                    app(APP, 3, Duration::ZERO),
                    app(OTHER, 6, Duration::from_secs(190))
                ],
                unnamed: false,
                paced: true,
                transport: Transport::Cellular,
                network: 432_902_426_637,
            }
        );
        let closed = read("network one two\ncut ten 3 0\ncut 10101 all soon\ncut 10102");
        assert_eq!(
            closed.apps,
            [
                app(APP, EVERYWHERE, Duration::ZERO),
                app(OTHER, EVERYWHERE, Duration::ZERO)
            ]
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
        allowed.apps[0].until = Duration::from_hours(2);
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
        assert_eq!(bound(MOBILE, WIFI_AT_HOME, None), Ok(0));
        assert_eq!(bound(EVERYWHERE, WIFI_AT_HOME, Some(APP)), refused);
        // Neither an app kept to its use alone, here in its hour, nor any while no app has a choice.
        let mut kept = setting(IN_USE, WIFI_AT_HOME);
        kept.apps[0].until = Duration::MAX;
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
        let ms = |wait: Duration| u64::try_from(wait.as_millis()).unwrap_or(u64::MAX);
        let mut waits = Vec::new();
        for _ in 0..11 {
            // Neither a datagram refused nor a lookup makes the next reset later.
            shared.cut_tried(Some(APP), false);
            shared.cut_tried(Some(APP), true);
            let wait = ms(shared.tried(Some(APP), false, true));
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
        assert_eq!(ms(shared.tried(Some(APP), false, true)), 30_000);
        clock.pass(30_000 + 60_000);
        assert_eq!(ms(shared.tried(Some(APP), false, true)), 0);
        for _ in 0..3 {
            assert_eq!(ms(shared.tried(None, false, true)), 0, "no app's");
        }
        let (shared, _) = cutting(setting(EVERYWHERE, WIFI_AT_HOME));
        for _ in 0..3 {
            assert_eq!(ms(shared.tried(Some(APP), false, true)), 0, "another phone");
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
        assert!(began.elapsed() >= PACE_FIRST);
        let waiting = Arc::clone(&shared);
        let third = tokio::spawn(async move { waiting.cut_refuses(Some(APP)).await });
        tokio::task::yield_now().await;
        let began = tokio::time::Instant::now();
        shared.set_cut(CutSetting::default());
        assert!(matches!(third.await, Ok(false)), "let through");
        assert!(began.elapsed() < PACE_FIRST, "at once");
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
        both.apps.push(CutApp {
            uid: APP - 1,
            ..both.apps[0]
        });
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
