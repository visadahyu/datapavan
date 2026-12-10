//! Option B of ADR 0058's point 9, a prototype for the lab alone (the strategy repository's
//! `research/2026-11-w9/b-prototype-plan-2026-12-10.md`): stand-in addresses for the lookups Android names no app for,
//! and each connection to one dialled by name on its own app's way, so that routing, blocking and naming are exact per
//! app on Android 10. Every line of it is under the `standins-b` feature, which only the lab's debug build turns on
//! (-Pdatapavan.standInsB=true); a release build refuses the feature, and the engine built without it is main's.
//!
//! B is off by default there too: the debug dump's `standins-b` commands set its mode ([`Engine::standins_b`]), and the
//! handover carries the setting to the next engine.

use super::{Engine, Shared, lock};
use crate::standins::CAPACITY;
use std::fmt::Write as _;
use std::sync::atomic::{AtomicBool, AtomicU8, AtomicU64, Ordering};

/// When the engine answers lookups with stand-ins. The mode decides lookups only: a connection to a stand-in the map
/// holds with B's mark is dialled whatever the mode is now (the plan's audit, M4).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(super) enum Mode {
    /// Never: every lookup is answered as option A answers it. The default.
    Off,
    /// While lookups to the network part's DNS address came from Android's resolver alone in the last minute
    /// ([`Shared::only_resolver_asks`]): read from the UIDs seen, never from the API level.
    Auto,
    /// For every lookup Android names no app for while an app is routed, whatever the minute says: the experiments.
    Forced,
    /// As `Forced`, and for direct apps' own lookups too: experiment 5 on a phone of Android 11 or later only.
    ForcedAll,
}

impl Mode {
    const ALL: [Self; 4] = [Self::Off, Self::Auto, Self::Forced, Self::ForcedAll];

    /// The mode's word in the dump's commands and status.
    fn word(self) -> &'static str {
        match self {
            Self::Off => "off",
            Self::Auto => "auto",
            Self::Forced => "forced",
            Self::ForcedAll => "forced-all",
        }
    }

    fn of(word: &str) -> Option<Self> {
        Self::ALL.into_iter().find(|mode| mode.word() == word)
    }

    fn of_byte(byte: u8) -> Self {
        Self::ALL
            .into_iter()
            .find(|mode| *mode as u8 == byte)
            .unwrap_or(Self::Off)
    }
}

/// B's switch as it is set, handed over to the next engine with the rest of the engine's state.
#[derive(Clone, Copy, Debug)]
pub(super) struct Setting {
    mode: Mode,
    /// Whether a lookup's real answer is fetched, on option A's own way, before its stand-in is given: the design.
    /// Off is a measurement of experiment 4 alone, under which the stand-in is given at once.
    fetch: bool,
}

impl Default for Setting {
    fn default() -> Self {
        Self {
            mode: Mode::Off,
            fetch: true,
        }
    }
}

/// What B counts, for the dump's status line: counts only, never a name.
#[derive(Debug, Default)]
struct Counts {
    /// Lookups the map took no name for, being full of names used within the floor (`crate::standins::FLOOR`), on
    /// either path: B's and ADR 0038's.
    full: AtomicU64,
}

/// B's state in the running engine.
#[derive(Debug)]
pub(super) struct StandInsB {
    mode: AtomicU8,
    fetch: AtomicBool,
    counts: Counts,
}

impl Default for StandInsB {
    fn default() -> Self {
        Self::new(Setting::default())
    }
}

impl StandInsB {
    pub(super) fn new(setting: Setting) -> Self {
        Self {
            mode: AtomicU8::new(setting.mode as u8),
            fetch: AtomicBool::new(setting.fetch),
            counts: Counts::default(),
        }
    }

    /// The setting now, for the handover.
    pub(super) fn setting(&self) -> Setting {
        Setting {
            mode: self.mode(),
            fetch: self.fetch(),
        }
    }

    pub(super) fn mode(&self) -> Mode {
        Mode::of_byte(self.mode.load(Ordering::Relaxed))
    }

    pub(super) fn fetch(&self) -> bool {
        self.fetch.load(Ordering::Relaxed)
    }

    fn set_mode(&self, mode: Mode) {
        self.mode.store(mode as u8, Ordering::Relaxed);
    }

    fn set_fetch(&self, fetch: bool) {
        self.fetch.store(fetch, Ordering::Relaxed);
    }

    /// The map took no name, being full of names used within the floor.
    pub(super) fn count_full(&self) {
        self.counts.full.fetch_add(1, Ordering::Relaxed);
    }
}

/// The names `fill` puts in the map for experiment 11: under `.invalid` (RFC 6761), which no resolver answers, each of
/// 25 characters, about the length of a site's name.
fn filled(i: usize) -> String {
    format!("b{i:05}.fill-names.invalid")
}

impl Shared {
    /// B's status for the dump: one line, counts only, never a name. `held` is every name the map holds, `b` those
    /// with B's mark.
    pub(super) fn standins_b_status(&self) -> String {
        let b = &self.standins_b;
        let (held, marked) = {
            let map = lock(&self.stand_ins);
            (map.len(), map.b_len())
        };
        let n = |counter: &AtomicU64| counter.load(Ordering::Relaxed);
        let mut out = String::new();
        let _ = writeln!(
            out,
            "standins-b mode {} fetch {} held {held} b {marked} full {}",
            b.mode().word(),
            if b.fetch() { "on" } else { "off" },
            n(&b.counts.full),
        );
        out
    }
}

impl Shared {
    /// The lab's `standins-b` command `command`, as the debug dump gives it after its word, and the status after it:
    /// `mode off|auto|forced|forced-all`, `fetch on|off`, `fill N` (N names of experiment 11 put in the map with B's
    /// mark, 1 to its capacity, until the floor stops it), `clear` (every name let go), or `status` (or nothing). Any
    /// other command is answered `standins-b unknown`, and changes nothing.
    fn standins_b_command(&self, command: &str) -> String {
        let words: Vec<&str> = command.split_whitespace().collect();
        match words.as_slice() {
            [] | ["status"] => {}
            ["mode", word] => match Mode::of(word) {
                Some(mode) => self.standins_b.set_mode(mode),
                None => return "standins-b unknown\n".to_owned(),
            },
            ["fetch", "on"] => self.standins_b.set_fetch(true),
            ["fetch", "off"] => self.standins_b.set_fetch(false),
            ["fill", n] => match n.parse::<usize>() {
                Ok(n) if (1..=CAPACITY).contains(&n) => {
                    let mut map = lock(&self.stand_ins);
                    for i in 0..n {
                        if map.address_b(&filled(i), true).is_none() {
                            self.standins_b.count_full();
                            break;
                        }
                    }
                }
                _ => return "standins-b unknown\n".to_owned(),
            },
            ["clear"] => lock(&self.stand_ins).forget_all_but(|_| false),
            _ => return "standins-b unknown\n".to_owned(),
        }
        self.standins_b_status()
    }
}

impl Engine {
    /// The lab's `standins-b` command `command`, and B's status after it ([`Shared::standins_b_command`]).
    #[must_use]
    pub fn standins_b(&self, command: &str) -> String {
        self.shared.standins_b_command(command)
    }
}

#[cfg(test)]
mod tests {
    use super::super::tests::shared;
    use super::*;

    #[test]
    fn the_modes_words_go_both_ways() {
        for mode in Mode::ALL {
            assert_eq!(Mode::of(mode.word()), Some(mode));
            assert_eq!(Mode::of_byte(mode as u8), mode);
        }
        assert_eq!(Mode::of("on"), None);
        assert_eq!(Mode::of_byte(200), Mode::Off, "an unknown byte is off");
    }

    /// B is off by default, its fetch on, and its status names no name.
    #[test]
    fn b_is_off_by_default() {
        let shared = shared();
        assert_eq!(shared.standins_b.mode(), Mode::Off);
        assert!(shared.standins_b.fetch());
        assert_eq!(
            shared.standins_b_status(),
            "standins-b mode off fetch on held 0 b 0 full 0\n"
        );
    }

    /// The commands set the mode and the fetch, and answer with the status; any other changes nothing.
    #[test]
    fn the_commands_set_the_mode_and_the_fetch() {
        let shared = shared();
        assert_eq!(
            shared.standins_b_command("mode forced"),
            "standins-b mode forced fetch on held 0 b 0 full 0\n"
        );
        assert_eq!(
            shared.standins_b_command(" fetch  off "),
            "standins-b mode forced fetch off held 0 b 0 full 0\n"
        );
        assert_eq!(
            shared.standins_b_command("mode forced-all"),
            "standins-b mode forced-all fetch off held 0 b 0 full 0\n"
        );
        for unknown in [
            "mode on",
            "fetch",
            "fetch maybe",
            "mode",
            "clear everything",
        ] {
            assert_eq!(shared.standins_b_command(unknown), "standins-b unknown\n");
        }
        assert_eq!(shared.standins_b.mode(), Mode::ForcedAll);
        assert_eq!(
            shared.standins_b_command(""),
            "standins-b mode forced-all fetch off held 0 b 0 full 0\n"
        );
    }

    /// The engine's command reaches its state, and a handover carries B's setting to the next engine.
    #[test]
    fn a_handover_carries_bs_setting() -> std::io::Result<()> {
        use super::super::tests::NoPlatform;
        use super::super::{Addresses, Config, Limits};
        use std::os::fd::OwnedFd;
        use std::sync::Arc;
        let config = || Config {
            limits: Limits::default(),
            mtu: 1500,
            keep_flows: 0,
            addresses: Addresses::COMMON,
        };
        let (end, _app) = std::os::unix::net::UnixDatagram::pair()?;
        end.set_nonblocking(true)?;
        let engine = Engine::start(OwnedFd::from(end), config(), Arc::new(NoPlatform), None)?;
        assert_eq!(
            engine.standins_b("mode auto"),
            "standins-b mode auto fetch on held 0 b 0 full 0\n"
        );
        assert_eq!(
            engine.standins_b("fetch off"),
            "standins-b mode auto fetch off held 0 b 0 full 0\n"
        );
        assert_eq!(
            engine.standins_b("fill 3"),
            "standins-b mode auto fetch off held 3 b 3 full 0\n"
        );
        let handover = engine.hand_over();
        let (end, _next_app) = std::os::unix::net::UnixDatagram::pair()?;
        end.set_nonblocking(true)?;
        let mut next = Engine::start_with(
            OwnedFd::from(end),
            config(),
            Arc::new(NoPlatform),
            None,
            (Some(handover), None),
        )?;
        assert_eq!(
            next.standins_b(""),
            "standins-b mode auto fetch off held 3 b 3 full 0\n",
            "the map, with its marks, crosses too"
        );
        next.stop();
        Ok(())
    }

    /// `fill` puts names of experiment 11 in the map with B's mark, and stops at the floor; `clear` lets every name go.
    #[test]
    fn fill_stops_at_the_floor_and_clear_empties_the_map() {
        use crate::standins::{BootClock, StandIns};
        let shared = shared();
        assert_eq!(
            shared.standins_b_command("fill 5"),
            "standins-b mode off fetch on held 5 b 5 full 0\n"
        );
        assert_eq!(
            shared.standins_b_command("clear"),
            "standins-b mode off fetch on held 0 b 0 full 0\n"
        );
        for refused in ["fill 0", "fill 16385", "fill x", "fill -1", "clear now"] {
            assert_eq!(shared.standins_b_command(refused), "standins-b unknown\n");
        }
        // A map of three names on a clock that stands still: every name is younger than the floor.
        let mut map = StandIns::with_capacity(3);
        map.set_clock(BootClock::new(|| std::time::Duration::from_secs(5)));
        *lock(&shared.stand_ins) = map;
        assert_eq!(
            shared.standins_b_command("fill 5"),
            "standins-b mode off fetch on held 3 b 3 full 1\n"
        );
    }

    /// The floor holds on ADR 0038's path too (the plan's audit, m15): a chained app's lookup of a new name, when the map
    /// is full of young names, is told the server failed, and counted; a name the map holds is answered as before.
    #[tokio::test(flavor = "current_thread")]
    async fn a_chained_apps_lookup_meets_the_floor() {
        use super::super::Chain;
        use crate::standins::{BootClock, StandIns};
        use std::net::SocketAddr;
        use std::sync::Arc;
        let shared = Arc::new(shared());
        let mut map = StandIns::with_capacity(1);
        map.set_clock(BootClock::new(|| std::time::Duration::from_secs(5)));
        *lock(&shared.stand_ins) = map;
        let chain = Arc::new(Chain {
            proxy: SocketAddr::from(([127, 0, 0, 1], 9)),
            credentials: None,
            tool: 10_200,
            apps: None,
            udp: true,
            log_destinations: false,
        });
        let query = |name: &[u8]| {
            let mut q = vec![0x12, 0x34, 0x01, 0x00, 0, 1, 0, 0, 0, 0, 0, 0];
            q.extend_from_slice(name);
            q.extend_from_slice(&[0, 1, 0, 1]);
            q
        };
        let held = query(b"\x04held\x07example\x00");
        let first = super::super::lookups::answer(&shared, &chain, &held, Some(10_123)).await;
        assert_eq!(
            first.as_ref().and_then(|a| a.get(3)).map(|f| f & 0x0f),
            Some(0)
        );
        let again = super::super::lookups::answer(&shared, &chain, &held, Some(10_123)).await;
        assert_eq!(again, first, "the name held keeps its stand-in");
        let new = query(b"\x03new\x07example\x00");
        let refused = super::super::lookups::answer(&shared, &chain, &new, Some(10_123)).await;
        assert_eq!(
            refused.as_ref().and_then(|a| a.get(3)).map(|f| f & 0x0f),
            Some(2),
            "a server failure"
        );
        assert!(shared.standins_b_status().ends_with("held 1 b 0 full 1\n"));
    }

    /// The setting a handover carries makes the next engine's state as it was.
    #[test]
    fn the_setting_carries_the_mode_and_the_fetch() {
        let state = StandInsB::default();
        state.set_mode(Mode::Forced);
        state.set_fetch(false);
        let next = StandInsB::new(state.setting());
        assert_eq!(next.mode(), Mode::Forced);
        assert!(!next.fetch());
    }
}
