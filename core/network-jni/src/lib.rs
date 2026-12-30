//! Thin JNI bridge between Datapavan Advanced's network part and [`datapavan_net`], as `datapavan-jni` is for the audit
//! app: `org.visadahyu.datapavan.network.Engine` starts and stops the engine, and the engine calls back
//! into `NetworkVpnService` for `getConnectionOwnerUid` and `protect`, to hand over the log's records, and
//! to ask for a reading of the apps' states. Every export converts its
//! arguments, calls the engine and converts the result; all logic is in the engine, which holds no
//! unsafe code (ADR 0006).

use std::fmt::Write as _;
use std::fs::File;
use std::io;
use std::net::{IpAddr, SocketAddr};
use std::os::fd::{AsRawFd, BorrowedFd, FromRawFd, OwnedFd, RawFd};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, MutexGuard, PoisonError};
use std::time::Duration;

use datapavan_engine::datapack;
use datapavan_net::Number;
use datapavan_net::blocking::{Grade, Table};
use datapavan_net::catalogue::Catalogue;
use datapavan_net::engine::{Configured, MAX_TUNNELS, TunnelState};
use datapavan_net::ladder::Failure;
use datapavan_net::messengers::{Family, Messengers};
use datapavan_net::organisations::{FilePart, Organisations};
use datapavan_net::proxies::{Asked, Kind};
use datapavan_net::socks5::Credentials;
use datapavan_net::trackers::NetworkSignatures;
use datapavan_net::wireguard::Config as WgConfig;
use datapavan_net::{
    Addresses, AppRoute, BlockSetting, Chain, ChainSetting, Config, CutSetting, DnsConfig, DnsUse,
    Ech, Engine, Exchange, Exchanges, Flow, Handover, Limits, NamedBy, NetworkKind, Outcome, Pause,
    Platform, ProxySetting, Reply, TunnelSetting,
};
use jni::errors::{Error, ThrowRuntimeExAndDefault};
use jni::objects::{JByteArray, JClass, JIntArray, JLongArray, JObject, JString};
use jni::sys::{jboolean, jint, jlong};
use jni::{Env, EnvUnowned, JValue, JavaVM, jni_sig, jni_str};
use zeroize::Zeroize;

#[cfg(feature = "lab-trace")]
mod labtrace;
#[cfg(feature = "standins-b")]
mod standinsb;

/// The one entry of every JNI function that returns a `T` (the cold paths' second pass, ADR 0053): the jni crate's
/// `with_env`, which attaches the thread's environment and catches a panic where one unwinds (debug builds; a release
/// build aborts), and the error policy `ThrowRuntimeExAndDefault`, which throws an `Err` to Java as a
/// `RuntimeException` whose message starts "Rust error:" and returns `T::default()`, as each function did itself.
/// Generic over the return type alone, so that this code is made once per type, not once per function (41 of them,
/// seven types): each function's body is a closure behind one indirect call.
#[inline(never)]
fn entry<'caller, T: Default + 'caller>(
    mut unowned_env: EnvUnowned<'caller>,
    body: &mut dyn FnMut(&mut Env<'caller>) -> Result<T, Error>,
) -> T {
    unowned_env
        .with_env(|env| body(env))
        .resolve::<ThrowRuntimeExAndDefault>()
}

/// The running engine, if any.
///
/// Never held while the engine's thread is joined (take the engine out, then stop it), and never held
/// across a call into Kotlin that could call back into this file: `ownerUid`, `protectSocket`,
/// `logRecords` and `statesWanted`, reached from the engine, must not call a native method of `Engine`
/// while they run (`statesWanted` only hands a reading to the tracker's own thread, which calls
/// `nativeStates` later, holding nothing of the engine's; it is also reached from `nativeStates` itself,
/// under this lock, when a reading left seconds waiting, and returns at once there too).
/// Three exceptions are kept on purpose, all waits for the engine's thread under the lock:
/// `nativeFlushLog` holds it while that thread flushes the log and hands the records to `logRecords`,
/// at most ten seconds (finding 4: the flush is made between the engine's counts);
/// `nativeSwapTunnel` while it takes the new tunnel, so that the engine stays in place and a chain set
/// meanwhile reaches it after; and `nativeHold` before that, a tenth of a second as a rule and three at most. That thread never takes this lock, and the Kotlin code it reaches, the
/// three callbacks above, from tokio's blocking threads or from the engine's own thread as its loop ends
/// (`logRecords`), never calls a native method of `Engine`.
static ENGINE: Mutex<Option<Engine>> = Mutex::new(None);

fn engine() -> MutexGuard<'static, Option<Engine>> {
    ENGINE.lock().unwrap_or_else(PoisonError::into_inner)
}

/// The chain the network part last set, with whether answers go uncached, kept whether or not an engine ran then
/// (ADR 0044, unit 12, fourth check, minor 1). While `nativeStart` swaps engines, none is in [`ENGINE`]:
/// a `nativeChain` that lands then, as from `refreshChain`'s thread, is kept here, and the next engine
/// starts with it, rather than with the older chain the engine before handed over. `nativeStop` clears
/// it, so that no run of the tunnel starts with the chain of one before. Lock order: this, then
/// [`ENGINE`]; neither is held while an engine's thread is joined.
static SET: Mutex<Option<ChainSetting>> = Mutex::new(None);

fn setting() -> MutexGuard<'static, Option<ChainSetting>> {
    SET.lock().unwrap_or_else(PoisonError::into_inner)
}

/// The exchanges of the engine that runs, which wait for the network part's Kotlin side (W8, part 1): `nativeExchanged`
/// hands each reply here, never under [`ENGINE`], so that a reply never waits for the engine's lock. Set when an
/// engine starts, cleared when it stops; a reply for an engine that is gone finds no ticket and goes nowhere.
static EXCHANGES: Mutex<Option<Arc<Exchanges>>> = Mutex::new(None);

fn exchanges() -> MutexGuard<'static, Option<Arc<Exchanges>>> {
    EXCHANGES.lock().unwrap_or_else(PoisonError::into_inner)
}

/// The user's pause of "Only Oblivious DoH" (`datapavan_net::Pause`), one for the engines of a run: kept here so that it can
/// be ended in the moment of a swap too, when no engine is in place and the next one takes it over. Cleared when the tunnel
/// stops, which ends it.
static ONLY_ODOH_PAUSE: Mutex<Option<Arc<Pause>>> = Mutex::new(None);

fn only_odoh_pause() -> MutexGuard<'static, Option<Arc<Pause>>> {
    ONLY_ODOH_PAUSE
        .lock()
        .unwrap_or_else(PoisonError::into_inner)
}

/// Pauses "Only Oblivious DoH" (`on`) in the engine that runs, or ends its pause, whether one runs or is only to come. Whether
/// it is paused now. [`SET`] is held as [`set_dns`] holds it, so that neither meets a setting half handed over.
fn pause_only_odoh(on: bool) -> bool {
    let _set = setting();
    if let Some(running) = engine().as_ref() {
        return running.pause_only_odoh(on);
    }
    if !on && let Some(pause) = only_odoh_pause().as_ref() {
        pause.end();
    }
    false
}

/// What Android last said of the network beneath, for the encrypted resolver: behind a captive portal, validated, and
/// its search domains; handed to each engine as it starts.
static DNS_NETWORK: Mutex<Option<(bool, bool, String)>> = Mutex::new(None);

fn dns_network() -> MutexGuard<'static, Option<(bool, bool, String)>> {
    DNS_NETWORK.lock().unwrap_or_else(PoisonError::into_inner)
}

/// The setting kept for the engines to come, made with nothing set where none is kept yet: one function for each
/// setting's keeping, so that its code is there once.
#[inline(never)]
fn kept(set: &mut Option<ChainSetting>) -> &mut ChainSetting {
    set.get_or_insert_with(|| ChainSetting {
        chain: None,
        uncached_answers: false,
        tunnels: TunnelSetting::default(),
        dns: None,
        proxies: ProxySetting::default(),
        blocking: BlockSetting::default(),
        beneath: None,
        cut: CutSetting::default(),
    })
}

/// Keeps the encrypted resolver's setting for the engines to come, beside the chain, and sets it on the one that
/// runs, if any (W8, part 1).
fn set_dns(config: Option<Arc<DnsConfig>>) {
    let mut set = setting();
    let kept = kept(&mut set);
    kept.dns.clone_from(&config);
    if let Some(running) = engine().as_ref() {
        running.dns(config);
    }
}

/// Keeps `chain` for the engines to come and sets it on the one that runs, if any: whether a chain is
/// on now, false while no engine runs.
fn set_chain(chain: Option<Chain>) -> bool {
    let mut set = setting();
    let on = chain.is_some();
    let tunnels = set.as_ref().map(|s| s.tunnels.clone()).unwrap_or_default();
    let dns = set.as_ref().and_then(|s| s.dns.clone());
    let proxies = set.as_ref().map(|s| s.proxies.clone()).unwrap_or_default();
    let blocking = set.as_ref().map(|s| s.blocking.clone()).unwrap_or_default();
    let beneath = set.as_ref().and_then(|s| s.beneath.clone());
    let cut = set.as_ref().map(|s| s.cut.clone()).unwrap_or_default();
    *set = Some(ChainSetting {
        chain: chain.clone(),
        uncached_answers: on,
        tunnels,
        dns,
        proxies,
        blocking,
        beneath,
        cut,
    });
    match engine().as_ref() {
        Some(running) => {
            running.chain(chain);
            on
        }
        None => false,
    }
}

/// Changes the `WireGuard` tunnels' setting (W7) for the engines to come, kept beside the chain, and sets it on
/// the one that runs, if any.
fn set_tunnels(change: impl FnOnce(&mut TunnelSetting)) {
    let mut set = setting();
    let kept = kept(&mut set);
    change(&mut kept.tunnels);
    if let Some(running) = engine().as_ref() {
        running.tunnels(&kept.tunnels);
    }
}

/// Sets the messengers' apps and Android's proxy setting (W8, part 2a) for the engines to come, kept beside the
/// chain, and on the one that runs, if any, with the trackers' table last handed over (`nativeTrackers`), for the
/// marks a proxied flow keeps.
fn set_proxies(change: impl FnOnce(&mut ProxySetting)) {
    let trackers = TRACKERS
        .lock()
        .unwrap_or_else(PoisonError::into_inner)
        .clone();
    let mut set = setting();
    let kept = kept(&mut set);
    change(&mut kept.proxies);
    kept.proxies.trackers = trackers;
    if let Some(running) = engine().as_ref() {
        running.proxies(kept.proxies.clone());
    }
}

/// The graded table of tracker blocking the network part's Kotlin side last handed over (`Engine.nativeBlockingTable`),
/// read from the data pack the audit verifies; none before (W8, part 3a; ADR 0053).
static BLOCKING_TABLE: Mutex<Option<Arc<Table>>> = Mutex::new(None);

/// Keeps blocking's setting for the engines to come, beside the chain, and sets it on the one that runs.
fn set_blocking(blocking: BlockSetting) {
    let mut set = setting();
    let kept = kept(&mut set);
    kept.blocking = blocking;
    if let Some(running) = engine().as_ref() {
        running.blocking(kept.blocking.clone());
    }
}

/// Keeps the apps whose internet is cut (ADR 0067) for the engines to come, beside the chain, and sets them on the one
/// that runs.
fn set_cut(cut: CutSetting) {
    let mut set = setting();
    let kept = kept(&mut set);
    kept.cut = cut;
    if let Some(running) = engine().as_ref() {
        running.cut(kept.cut.clone());
    }
}

/// Keeps the network beneath's own proxy (the proxy record's unit S2) for the engines to come, beside the chain, with
/// what was learned of it where it is the same proxy ([`datapavan_net::Beneath::kept`]), and sets it on the one that
/// runs.
fn set_beneath(next: Option<datapavan_net::Beneath>) {
    let mut set = setting();
    let kept = kept(&mut set);
    kept.beneath = next.map(|next| next.kept(kept.beneath.as_ref()));
    if let Some(running) = engine().as_ref() {
        running.beneath(kept.beneath.clone());
    }
}

/// Blocking's setting as `nativeBlocking` reads it from `text`, one `key value...` a line, against `table`, at
/// `boot`, the time since the phone started: `on 0|1`, `tool-dns 0|1`, `paused MS` (the pause's milliseconds
/// left), `covered UID...`, `graded UID HOST block|keep` (a row's grade decided for one app: its code, or an
/// exception), `allowed UID MS|-` (an app allowed for the milliseconds left, or until blocked again) and `entry
/// UID HOST` (a row allowed in one app). A host the table does not hold, a UID that is no number and a line it
/// does not know are left out.
fn blocking_setting(
    text: &str,
    table: Option<&Arc<Table>>,
    boot: std::time::Duration,
) -> BlockSetting {
    let mut setting = BlockSetting {
        table: table.cloned(),
        ..BlockSetting::default()
    };
    let until = |ms: &str| {
        ms.number::<u64>()
            .ok()
            .map(|ms| boot.saturating_add(std::time::Duration::from_millis(ms)))
    };
    let row = |host: &str| table.and_then(|t| t.index_of(host));
    for line in text.lines() {
        let words: Vec<&str> = line.split_whitespace().collect();
        match words[..] {
            ["on", on] => setting.on = on == "1",
            ["tool-dns", on] => setting.tool_dns = on == "1",
            ["paused", ms] => setting.paused_until = until(ms).unwrap_or_default(),
            ["covered", ref uids @ ..] => {
                setting
                    .covered
                    .extend(uids.iter().filter_map(|u| u.number::<u32>().ok()));
            }
            ["graded", uid, host, grade] => {
                let grade = match grade {
                    "block" => Grade::Block,
                    "keep" => Grade::Keep,
                    _ => continue,
                };
                if let (Ok(uid), Some(entry)) = (uid.number(), row(host)) {
                    setting.graded.push((uid, entry, grade));
                }
            }
            ["allowed", uid, ms] => {
                let until = if ms == "-" {
                    Some(std::time::Duration::MAX)
                } else {
                    until(ms)
                };
                if let (Ok(uid), Some(until)) = (uid.number(), until) {
                    setting.apps_allowed.push((uid, until));
                }
            }
            ["entry", uid, host] => {
                if let (Ok(uid), Some(entry)) = (uid.number(), row(host)) {
                    setting.entries_allowed.push((uid, entry));
                }
            }
            _ => {}
        }
    }
    setting
}

/// A tunnel's state as `nativeTunnelStates` writes it: `id handshake received error not-answering plain-dns
/// connected flows configured resolutions`, the times in milliseconds ago and `-` for none; `configured` 0 for a
/// tunnel apps are routed to whose configuration is not set, whose apps wait. No key, no address, no endpoint.
fn state_line(state: &TunnelState) -> String {
    let ms = |d: Option<std::time::Duration>| {
        d.map_or_else(|| "-".to_owned(), |d| d.as_millis().to_string())
    };
    format!(
        "{} {} {} {} {} {} {} {} {} {}",
        state.id,
        ms(state.handshake),
        ms(state.received),
        state.error.unwrap_or("-"),
        u8::from(state.not_answering),
        u8::from(state.plain_dns),
        u8::from(state.connected),
        state.flows,
        u8::from(state.configured),
        state.resolutions,
    )
}

/// Reads `routeOfApp`'s answer: `direct`, `tool` or `tunnel N`; anything else, an empty answer among them, is
/// none, and the flow that asked is refused.
fn app_route(answer: &str) -> Option<AppRoute> {
    let mut words = answer.split_whitespace();
    let route = match (words.next()?, words.next()) {
        ("direct", None) => AppRoute::Direct,
        ("tool", None) => AppRoute::Tool,
        ("tunnel", Some(id)) => AppRoute::Tunnel(id.number().ok().filter(|&id: &u32| id != 0)?),
        _ => return None,
    };
    words.next().is_none().then_some(route)
}

/// An answer the engine keeps as `nativeAppAnswers` writes it: the UID, then `direct`, `tool`, `tunnel:N` or
/// `refused`.
fn answer_line((uid, route): &(u32, Option<AppRoute>)) -> String {
    let route = match route {
        Some(AppRoute::Direct) => "direct".to_owned(),
        Some(AppRoute::Tool) => "tool".to_owned(),
        Some(AppRoute::Tunnel(id)) => format!("tunnel:{id}"),
        None => "refused".to_owned(),
    };
    format!("{uid} {route}")
}

/// What `nativeTunnelParse` says of a configuration: `refused WHY`, or `ok` and then its description, a line
/// each ([`WgConfig::describe`]): what the configuration does, never a key, and last a line for each app it
/// names, `only PACKAGE` (`IncludedApplications`) or `except PACKAGE` (`ExcludedApplications`), for the import's
/// confirmation (W7, part 2).
fn parse_answer(text: &[u8]) -> String {
    match WgConfig::parse(text) {
        Err(refusal) => format!("refused {refusal}"),
        Ok(config) => format!("ok\n{}", config.describe()),
    }
}

/// Puts `configured` in place of the configuration of its number, or after the others: false, with nothing
/// changed, when it is a new one and the engine's bound is reached (W7, part 2), which the screens hold the
/// import to.
fn place_tunnel(tunnels: &mut TunnelSetting, configured: Configured) -> bool {
    let count = tunnels.tunnels.len();
    match tunnels.tunnels.iter_mut().find(|t| t.id == configured.id) {
        Some(place) => *place = configured,
        None if count >= MAX_TUNNELS => return false,
        None => tunnels.tunnels.push(configured),
    }
    true
}

/// Puts the tunnels `ids` first, in that order, the others after them as they were: the first is the default
/// tunnel (W7, part 2), kept as the user's default also while its configuration is not set, so that flows of no
/// app and pings wait for it rather than go through another (fix round, security review m4). Each keeps its core
/// and its session, since its configuration is the same.
fn order_tunnels(tunnels: &mut TunnelSetting, ids: &[u32]) {
    tunnels.default = ids.first().copied().filter(|&id| id != 0);
    let mut ordered: Vec<Configured> = Vec::with_capacity(tunnels.tunnels.len());
    for id in ids {
        if let Some(at) = tunnels.tunnels.iter().position(|t| t.id == *id) {
            ordered.push(tunnels.tunnels.remove(at));
        }
    }
    ordered.append(&mut tunnels.tunnels);
    tunnels.tunnels = ordered;
}

/// Reads `resolveEndpoint`'s answer: `encrypted` or `plain`, then addresses; addresses that do not read are
/// left out.
fn resolution(answer: &str) -> Option<datapavan_net::Resolution> {
    let mut words = answer.split_whitespace();
    let encrypted = match words.next()? {
        "encrypted" => true,
        "plain" => false,
        _ => return None,
    };
    Some(datapavan_net::Resolution {
        addresses: words.filter_map(|w| w.parse().ok()).collect(),
        encrypted,
    })
}

/// Keeps whether answers go uncached, where a chain was set to keep it with, and sets it on the engine
/// that runs. With no chain set yet, only the running engine has it, and hands it over.
fn set_uncached(on: bool) {
    let mut set = setting();
    if let Some(set) = set.as_mut() {
        set.uncached_answers = on;
    }
    if let Some(running) = engine().as_ref() {
        running.uncache_answers(on);
    }
}

/// Starts the next engine with `start`, given what the engine before handed over, if one ran, and the
/// chain the network part last set: [`SET`] is held from reading it until the new engine is in [`ENGINE`], so that
/// a chain set meanwhile waits, and then reaches the new engine. Whether it started.
fn start_next(
    handover: Option<Handover>,
    start: impl FnOnce((Option<Handover>, Option<ChainSetting>)) -> io::Result<Engine>,
) -> bool {
    let set = setting();
    let Ok(started) = start((handover, set.clone())) else {
        return false;
    };
    // A clear of the live view asked while no engine ran, as between `hand_over` and here in `nativeStart`, is the new
    // engine's, which inherited the live view and the counters it was meant for (W9, part 3, the audit's major 3).
    if CLEAR_PENDING.swap(false, Ordering::Relaxed) {
        started.clear_activity();
    }
    *exchanges() = Some(started.exchanges());
    *only_odoh_pause() = Some(started.only_odoh_pause());
    if let Some((portal, validated, domains)) = dns_network().as_ref() {
        started.dns_network(*portal, *validated, domains);
    }
    *engine() = Some(started);
    drop(set);
    true
}

/// Whether a clear of the live view waits for the next engine ([`clear_running`]); read and written under [`SET`].
static CLEAR_PENDING: AtomicBool = AtomicBool::new(false);

/// Clears the live view of the engine that runs (`Engine::clear_activity`, for ADR 0047's profile); with none in
/// [`ENGINE`], as in the moment of a swap, of the next one to start, which [`start_next`] clears before its first
/// packet. [`SET`] is held as `nativeProxies` holds it, so that a swap's start waits for this or this for it.
fn clear_running() {
    let _set = setting();
    match engine().as_ref() {
        Some(running) => running.clear_activity(),
        None => CLEAR_PENDING.store(true, Ordering::Relaxed),
    }
}

/// Hands the engine that runs `fd`, the tunnel set up again with the same addresses on the same VPN
/// network, which it goes on with, keeping its flows (ADR 0044, unit 12b): whether it took it. With no engine running, or one
/// that could not take it, `fd` is closed and the answer is false.
fn swap_tunnel(fd: OwnedFd) -> bool {
    set_non_blocking(&fd);
    engine()
        .as_ref()
        .is_some_and(|running| running.swap_tunnel(fd).is_ok())
}

/// Has the engine that runs hand the apps nothing more of what they download, before the tunnel is set up again, and waits until
/// they have what was on its way ([`Engine::hold`]): whether nothing was in the end, false too where no engine runs.
fn hold() -> bool {
    engine().as_ref().is_some_and(Engine::hold)
}

/// Ends what [`hold`] began, if anything.
fn let_go() {
    if let Some(running) = engine().as_ref() {
        running.let_go();
    }
}

/// Stops the engine that runs, if any, and forgets the chain set: the tunnel is off.
fn stop_running() {
    // Taken out first: the lock is not held while the engine's thread is joined.
    let previous = engine().take();
    if let Some(mut running) = previous {
        running.stop();
    }
    *exchanges() = None;
    *only_odoh_pause() = None;
    let mut set = setting();
    *set = None;
    // The next run starts with nothing to clear.
    CLEAR_PENDING.store(false, Ordering::Relaxed);
    drop(set);
}

/// Answers the engine's questions through `NetworkVpnService`.
struct Service {
    vm: JavaVM,
    service: jni::refs::Global<JObject<'static>>,
}

fn octets(ip: IpAddr) -> Vec<u8> {
    match ip {
        IpAddr::V4(a) => a.octets().to_vec(),
        IpAddr::V6(a) => a.octets().to_vec(),
    }
}

impl Service {
    /// Runs `body` with this thread attached to the VM: one copy of the `jni` crate's attach code for every call to
    /// Kotlin, where each call made its own (the cold paths' third pass, ADR 0053). A body hands its answer back
    /// through what it captures.
    #[inline(never)]
    fn attached(
        &self,
        body: &mut dyn FnMut(&mut Env<'_>) -> Result<(), Error>,
    ) -> Result<(), Error> {
        self.vm.attach_current_thread(|env| body(env))
    }

    /// Kotlin's `protectSocket(fd, network)`: keeps `fd` out of the tunnel, and for a `network` other than 0 binds it
    /// to the network beneath whose handle that is, only while it is the network beneath (the proxy record's unit S2).
    /// One call for both, so that the JNI's code for it is there once.
    #[inline(never)]
    fn protect_socket(&self, fd: RawFd, network: i64) -> bool {
        let mut protected = false;
        let done = self.attached(&mut |env| {
            protected = env
                .call_method(
                    &self.service,
                    jni_str!("protectSocket"),
                    jni_sig!("(IJ)Z"),
                    &[JValue::Int(fd), JValue::Long(network)],
                )?
                .z()?;
            Ok(())
        });
        done.is_ok() && protected
    }
}

impl Platform for Service {
    fn owner(&self, protocol: u8, local: SocketAddr, remote: SocketAddr) -> Option<u32> {
        // Set only by the call: a lost check of the outcome below leaves no UID, never root's 0 (the plan's audit, M1).
        let mut uid = None;
        self.attached(&mut |env| {
            let local_ip = env.byte_array_from_slice(&octets(local.ip()))?;
            let remote_ip = env.byte_array_from_slice(&octets(remote.ip()))?;
            uid = Some(
                env.call_method(
                    &self.service,
                    jni_str!("ownerUid"),
                    jni_sig!("(I[BI[BI)I"),
                    &[
                        JValue::Int(i32::from(protocol)),
                        JValue::Object(&local_ip),
                        JValue::Int(i32::from(local.port())),
                        JValue::Object(&remote_ip),
                        JValue::Int(i32::from(remote.port())),
                    ],
                )?
                .i()?,
            );
            Ok(())
        })
        .ok()?;
        u32::try_from(uid?).ok()
    }

    fn protect(&self, fd: RawFd) -> bool {
        self.protect_socket(fd, 0)
    }

    /// Kotlin's `protectOn` (the proxy record's unit S2): protects `fd` and binds it to the network beneath through a
    /// duplicate, only while that network's handle is `network`.
    fn protect_on(&self, fd: RawFd, network: i64) -> bool {
        self.protect_socket(fd, network)
    }

    fn log(&self, batch: &[u8]) {
        let _ = self.attached(&mut |env| {
            let records = env.byte_array_from_slice(batch)?;
            env.call_method(
                &self.service,
                jni_str!("logRecords"),
                jni_sig!("([B)V"),
                &[JValue::Object(&records)],
            )?;
            Ok(())
        });
    }

    /// The network part's Kotlin side tells the apps' states (ADR 0046, decision 1).
    fn tells_states(&self) -> bool {
        true
    }

    /// `NetworkVpnService.routeOfApp(uid)`: where an app the network part did not name at its last hand-over goes, from
    /// its packages and the network part's store ([`app_route`]); none where Kotlin cannot say.
    fn route_of_app(&self, uid: u32) -> Option<AppRoute> {
        let uid = i32::try_from(uid).ok()?;
        let mut text = None;
        self.attached(&mut |env| {
            let answer = env
                .call_method(
                    &self.service,
                    jni_str!("routeOfApp"),
                    jni_sig!("(I)Ljava/lang/String;"),
                    &[JValue::Int(uid)],
                )?
                .l()?;
            if answer.as_raw().is_null() {
                return Ok(());
            }
            let answer = JString::cast_local(env, answer)?;
            text = Some(answer.try_to_string(env)?);
            Ok(())
        })
        .ok()?;
        app_route(&text?)
    }

    /// `NetworkVpnService.resolveEndpoint(name)`: a `WireGuard` endpoint's name asked of Android's own resolver
    /// on the network beneath the tunnel, which uses the user's Private DNS where it is on. Its answer is
    /// `encrypted` or `plain`, then the addresses, by spaces; null where Kotlin has no network to ask.
    fn resolve(&self, name: &str) -> Option<datapavan_net::Resolution> {
        let mut text = None;
        self.attached(&mut |env| {
            let name = JString::from_str(env, name)?;
            let answer = env
                .call_method(
                    &self.service,
                    jni_str!("resolveEndpoint"),
                    jni_sig!("(Ljava/lang/String;)Ljava/lang/String;"),
                    &[JValue::Object(&name)],
                )?
                .l()?;
            if answer.as_raw().is_null() {
                return Ok(());
            }
            let answer = JString::cast_local(env, answer)?;
            text = Some(answer.try_to_string(env)?);
            Ok(())
        })
        .ok()?;
        resolution(&text?)
    }

    /// `NetworkVpnService.exchange(...)`, which hands the exchange to its own executor and returns at once; the
    /// reply comes by `nativeExchanged` (W8, part 1). Called on the engine's thread.
    fn exchange(&self, ticket: u64, request: &Exchange) -> bool {
        let Ok(ticket) = i64::try_from(ticket) else {
            return false;
        };
        let join = |items: Vec<String>| items.join(",");
        let addresses = join(request.addresses.iter().map(ToString::to_string).collect());
        let pins = join(request.pins.clone());
        let (proxy, user, password) = request.through.as_ref().map_or_else(
            || (String::new(), Vec::new(), Vec::new()),
            |t| {
                (
                    t.proxy.to_string(),
                    t.credentials
                        .as_ref()
                        .map_or_else(Vec::new, |c| c.user().to_vec()),
                    t.credentials
                        .as_ref()
                        .map_or_else(Vec::new, |c| c.password().to_vec()),
                )
            },
        );
        // The tool's UID, whom Android must name as the proxy port's owner before Kotlin writes to it (W9, the threat
        // model's fixes, C1); empty with no tool.
        let tool = request
            .through
            .as_ref()
            .map_or_else(String::new, |t| t.tool.to_string());
        // One string for the six texts (none holds a line break: the URL's path, the host and the pins are of
        // plain characters, W8's fix round), so that the bridge converts one: the native library's size counts.
        let texts = format!(
            "{}\n{}\n{addresses}\n{pins}\n{proxy}\n{tool}",
            request.url, request.host
        );
        let mut taken = false;
        let done = self.attached(&mut |env| {
            let texts = JString::from_str(env, &texts)?;
            let user = env.byte_array_from_slice(&user)?;
            let password = env.byte_array_from_slice(&password)?;
            let body = env.byte_array_from_slice(&request.body)?;
            taken = env
                .call_method(
                    &self.service,
                    jni_str!("exchange"),
                    jni_sig!("(JILjava/lang/String;[B[B[B)Z"),
                    &[
                        JValue::Long(ticket),
                        JValue::Int(carry(request)),
                        JValue::Object(&texts),
                        JValue::Object(&user),
                        JValue::Object(&password),
                        JValue::Object(&body),
                    ],
                )?
                .z()?;
            Ok(())
        });
        done.is_ok() && taken
    }

    /// `NetworkVpnService.dnsChanged()`, which posts a look at the resolver's state to its main thread and returns
    /// at once.
    fn dns_changed(&self) {
        let _ = self.attached(&mut |env| {
            env.call_method(&self.service, jni_str!("dnsChanged"), jni_sig!("()V"), &[])?;
            Ok(())
        });
    }

    /// `NetworkVpnService.statesWanted`, which hands a reading to its tracker's own thread when its rules
    /// allow one, and returns at once.
    fn wants_states(&self) {
        let _ = self.attached(&mut |env| {
            env.call_method(
                &self.service,
                jni_str!("statesWanted"),
                jni_sig!("()V"),
                &[],
            )?;
            Ok(())
        });
    }

    /// `NetworkVpnService.localAllowed(uid)`: 1 where the app holds `ACCESS_LOCAL_NETWORK` itself, 0 where it does not,
    /// -1 where the network part cannot tell (W9, the threat model's fixes, M1). Called off the event loop.
    fn local_allowed(&self, uid: u32) -> Option<bool> {
        let uid = i32::try_from(uid).ok()?;
        let mut answer = -1;
        self.attached(&mut |env| {
            answer = env
                .call_method(
                    &self.service,
                    jni_str!("localAllowed"),
                    jni_sig!("(I)I"),
                    &[JValue::Int(uid)],
                )?
                .i()?;
            Ok(())
        })
        .ok()?;
        match answer {
            1 => Some(true),
            0 => Some(false),
            _ => None,
        }
    }

    /// `NetworkVpnService.inUseLeft(uid)`: how many milliseconds the app may go on, whose internet the user allowed only while
    /// they use it (ADR 0067, decision 3); a failed call, and what is no time, is 0. Called off the event loop.
    fn in_use(&self, uid: u32) -> Duration {
        let Ok(uid) = i32::try_from(uid) else {
            return Duration::ZERO;
        };
        let mut left = 0;
        let done = self.attached(&mut |env| {
            left = env
                .call_method(
                    &self.service,
                    jni_str!("inUseLeft"),
                    jni_sig!("(I)J"),
                    &[JValue::Int(uid)],
                )?
                .j()?;
            Ok(())
        });
        match u64::try_from(left) {
            Ok(left) if done.is_ok() => Duration::from_millis(left),
            _ => Duration::ZERO,
        }
    }

    /// `NetworkVpnService.toolRefused(stranger)`, which posts a search for the tool to its main thread, at most one at a
    /// time and a few seconds apart, notes for the chain section whether another app held the port (E9), and returns at
    /// once (W9, the threat model's fixes, C1).
    fn tool_refused(&self, stranger: bool) {
        let _ = self.attached(&mut |env| {
            env.call_method(
                &self.service,
                jni_str!("toolRefused"),
                jni_sig!("(Z)V"),
                &[JValue::Bool(stranger)],
            )?;
            Ok(())
        });
    }
}

/// Makes sure the tunnel's descriptor does not block: the engine reads until "would block", so a
/// blocking descriptor would hang its only thread once the tunnel is idle.
fn set_non_blocking(fd: &OwnedFd) {
    let raw = fd.as_raw_fd();
    // SAFETY: `raw` is a valid descriptor owned by `fd` for the whole call; F_GETFL and F_SETFL only
    // read and set its status flags.
    unsafe {
        let flags = libc::fcntl(raw, libc::F_GETFL);
        if flags >= 0 {
            libc::fcntl(raw, libc::F_SETFL, flags | libc::O_NONBLOCK);
        }
    }
}

/// `Engine.nativeStart(service, fd, mtu, keepFlows, tableFd, tableStart, tableLength)`: takes ownership
/// of the tunnel's descriptor `fd` and starts the engine, stopping one that runs. One that runs is a
/// tunnel set up again with other addresses, or one `nativeSwapTunnel` could not hand over (ADR 0044,
/// the proposal for decision 5, and unit 12b): it hands the new engine its chain, the
/// network's resolver, its stand-ins, names and counters ([`Engine::hand_over`]) before the new
/// engine reads its first packet, so that no chained app's packet goes directly meanwhile. `keepFlows` is how
/// many of the latest flows to keep for debug builds; release builds pass 0. `tableFd`, if not -1, is a
/// descriptor of the IP-to-organisation table (ADR 0036), which the engine takes over too; the table
/// is its `tableLength` bytes from `tableStart`, an asset inside the APK.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeStart(service: Any,
// fd: Int, mtu: Int, keepFlows: Int, tableFd: Int, tableStart: Long, tableLength: Long): Boolean`,
// unique in this library.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeStart<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    service: JObject<'caller>,
    fd: jint,
    mtu: jint,
    keep_flows: jint,
    table_fd: jint,
    table_start: jlong,
    table_length: jlong,
    spare_addresses: jboolean,
) -> jboolean {
    entry(unowned_env, &mut |env| -> Result<jboolean, Error> {
        // Taken out first: the lock is not held while the engine's thread is joined.
        let previous = engine().take();
        let handover = previous.map(Engine::hand_over);
        if fd < 0 {
            return Ok(false);
        }
        // SAFETY: Kotlin passes the result of `ParcelFileDescriptor.detachFd()`, which hands the only
        // owning reference to the descriptor to native code; nothing else closes it.
        let fd = unsafe { OwnedFd::from_raw_fd(fd) };
        set_non_blocking(&fd);
        let platform: Arc<dyn Platform> = Arc::new(Service {
            vm: env.get_java_vm()?,
            service: env.new_global_ref(&service)?,
        });
        let config = Config {
            limits: Limits::for_this_process(),
            mtu: u16::try_from(mtu).unwrap_or(1500),
            keep_flows: usize::try_from(keep_flows).unwrap_or(0),
            // The common addresses, unless the network beneath uses them itself (ADR 0041).
            addresses: if spare_addresses {
                Addresses::SPARE
            } else {
                Addresses::COMMON
            },
        };
        let organisations = (table_fd >= 0).then(|| {
            // SAFETY: as for `fd`: Kotlin hands over a duplicate it detached, owned by nothing else.
            let file = File::from(unsafe { OwnedFd::from_raw_fd(table_fd) });
            let part = FilePart::new(
                file,
                u64::try_from(table_start).unwrap_or(0),
                u64::try_from(table_length).unwrap_or(0),
            );
            Organisations::open(Box::new(part)).ok()
        });
        Ok(start_next(handover, |carried| {
            Engine::start_with(fd, config, platform, organisations.flatten(), carried)
        }))
    })
}

/// `Engine.nativeSwapTunnel(fd)`: takes ownership of the descriptor `fd` of the tunnel set up again with
/// the same addresses on the same VPN network, as `nativeStart` does, and hands it to the engine that
/// runs, which goes on with
/// it in place of the old tunnel and keeps its flows: its NAT, connections, mappings, ping sockets,
/// chain, names, stand-ins and counters (ADR 0044, unit 12b). The engine handles what is still queued
/// on the old tunnel before this returns, and closes it a second later (`Limits::old_tunnel_kept`).
/// Returns whether the engine took it; false, with `fd` closed, when no engine runs or it could not take
/// it, and then `nativeStart` starts one on another descriptor of the new tunnel.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeSwapTunnel(fd: Int):
// Boolean`, unique in this library.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeSwapTunnel<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    fd: jint,
) -> jboolean {
    entry(unowned_env, &mut |_env| -> Result<jboolean, Error> {
        if fd < 0 {
            return Ok(false);
        }
        // SAFETY: Kotlin passes the result of `ParcelFileDescriptor.detachFd()` on a duplicate it
        // made for the call, which hands the only owning reference to native code; nothing else
        // closes it.
        let fd = unsafe { OwnedFd::from_raw_fd(fd) };
        Ok(swap_tunnel(fd))
    })
}

/// `Engine.nativeHold()`: before the tunnel is set up again, has the engine hand the apps nothing more of what they download, and
/// returns once they have what was on its way (ADR 0044): whether nothing was in the end.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeHold(): Boolean`, unique in this library.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeHold<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) -> jboolean {
    entry(unowned_env, &mut |_env| -> Result<jboolean, Error> {
        Ok(hold())
    })
}

/// `Engine.nativeLetGo()`: ends what `nativeHold` began.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeLetGo()`, unique in this library.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeLetGo<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) {
    entry(unowned_env, &mut |_env| -> Result<(), Error> {
        let_go();
        Ok(())
    });
}

/// `Engine.nativeStop()`: stops the engine and closes the tunnel's descriptor.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeStop()`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeStop<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) {
    entry(unowned_env, &mut |_env| -> Result<(), Error> {
        stop_running();
        Ok(())
    });
}

/// `Engine.nativeNetworkChanged(dns, moved)`: the network beneath the tunnel or its DNS server
/// changed; `dns` is its DNS server's address, or empty when it has none, and `moved` says whether the
/// network itself is another one.
// SAFETY: exported under the JNI name of the Kotlin method
// `external fun nativeNetworkChanged(dns: String, moved: Boolean)`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeNetworkChanged<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    dns: JString<'caller>,
    moved: jboolean,
) {
    entry(unowned_env, &mut |env| -> Result<(), Error> {
        let dns: Option<IpAddr> = dns.try_to_string(env).ok().and_then(|s| s.parse().ok());
        if let Some(running) = engine().as_ref() {
            running.network_changed(dns, moved);
        }
        Ok(())
    });
}

/// `Engine.nativeRouteMtu(fd)`: the MTU the kernel keeps for the route of the connected socket `fd`
/// (`IP_MTU`), or -1 when it says nothing. Kotlin makes the socket, binds it to the network beneath,
/// connects it, and closes it after this returns; it reads the first hop's MTU so, since
/// `android.system.Os` offers no `getsockoptInt` to apps (ADR 0044, the proposal for decision 5).
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeRouteMtu(fd: Int): Int`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeRouteMtu<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    fd: jint,
) -> jint {
    entry(unowned_env, &mut |_env| -> Result<jint, Error> {
        if fd < 0 {
            return Ok(-1);
        }
        // SAFETY: Kotlin holds `fd` open for the whole call and closes it only after this returns;
        // the borrow ends with the call, and nothing here closes or keeps it.
        let socket = unsafe { BorrowedFd::borrow_raw(fd) };
        Ok(datapavan_net::engine::route_mtu(&socket)
            .and_then(|mtu| jint::try_from(mtu).ok())
            .unwrap_or(-1))
    })
}

/// `Engine.nativeOwnFilter(fd, v4, network)`: whether Android's filter for the apps inside a VPN holds the network part itself
/// (`datapavan_net::own_filter`): 1 where it does, 0 where not, -1 where that cannot be told. Kotlin makes the UDP socket `fd`,
/// binds it to the network beneath, whose interface is `network`, and closes it after this returns, half a second later at the
/// most. No engine needs to run.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeOwnFilter(fd: Int, v4: Boolean, network: Int): Int`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeOwnFilter<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    fd: jint,
    v4: jboolean,
    network: jint,
) -> jint {
    entry(unowned_env, &mut |_env| -> Result<jint, Error> {
        if fd < 0 {
            return Ok(-1);
        }
        // SAFETY: Kotlin holds `fd` open for the whole call and closes it only after this returns;
        // the borrow ends with the call, and nothing here closes or keeps it.
        let socket = unsafe { BorrowedFd::borrow_raw(fd) };
        let network = u32::try_from(network).unwrap_or(0);
        Ok(datapavan_net::own_filter::holds(&socket, v4, network).map_or(-1, jint::from))
    })
}

/// `mallopt`'s purge of bionic's allocator (bionic's `<malloc.h>`): the free pages it holds go back to the
/// system. `M_PURGE` from Android 9 (jemalloc on Android 10, Scudo from 11), `M_PURGE_ALL` from Android 14,
/// which takes the free pages of every thread's cache too.
#[cfg(target_os = "android")]
const M_PURGE: libc::c_int = -101;
#[cfg(target_os = "android")]
const M_PURGE_ALL: libc::c_int = -104;

#[cfg(target_os = "android")]
unsafe extern "C" {
    /// Bionic's `int mallopt(int param, int value)`: 1 where it took `param`, 0 where it did not.
    fn mallopt(param: libc::c_int, value: libc::c_int) -> libc::c_int;
}

/// Gives the native allocator's free pages back to the system: 2 where `M_PURGE_ALL` did, 1 where `M_PURGE`
/// did, 0 where neither did, as off Android, where there is no bionic.
fn purge_allocator() -> jint {
    #[cfg(target_os = "android")]
    {
        // SAFETY: mallopt takes two integers and touches no memory of the caller's; a parameter the
        // allocator does not take returns 0 and does nothing.
        if unsafe { mallopt(M_PURGE_ALL, 0) } == 1 {
            return 2;
        }
        // SAFETY: as above.
        if unsafe { mallopt(M_PURGE, 0) } == 1 {
            return 1;
        }
    }
    0
}

/// `Engine.nativePurgeMemory()`: gives the native allocator's free pages back to the system, once the
/// network part's screens have closed (the maintainer's decision of 2026-12-19, docs/network-memory.md);
/// says how, as [`purge_allocator`]. Never on a path that carries traffic: it holds no lock of the engine.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativePurgeMemory(): Int`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativePurgeMemory<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) -> jint {
    entry(unowned_env, &mut |_env| -> Result<jint, Error> {
        Ok(purge_allocator())
    })
}

/// `Engine.nativeOrganisations()`: the release month of the organisation table the running engine
/// reads, such as `2026-11`, or empty when it has none or no engine runs.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeOrganisations(): String`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeOrganisations<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) -> JString<'caller> {
    entry(unowned_env, &mut |env| -> Result<_, Error> {
        let month = engine()
            .as_ref()
            .and_then(Engine::organisations)
            .unwrap_or_default();
        JString::from_str(env, month)
    })
}

/// `Engine.nativeFlushLog()`: hands the connection log every waiting record now (debug builds' test).
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeFlushLog()`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeFlushLog<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) {
    entry(unowned_env, &mut |_env| -> Result<_, Error> {
        if let Some(engine) = engine().as_ref() {
            engine.flush_log();
        }
        Ok(())
    });
}

/// `Engine.nativeChain(proxy, port, user, password, toolUid, apps, udp, logDestinations)`: turns chaining
/// on (W6). `proxy` and `port` are the address of the tool's SOCKS5 proxy, `user` and `password` its
/// credentials or null, `toolUid` the tool's UID, `apps` the UIDs of the chained apps or null for every
/// app but the tool, `udp` whether the tool carries UDP, `logDestinations` whether chained flows'
/// destinations go to the log. An empty `proxy` turns chaining off. Returns whether a chain is on.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeChain(proxy: String,
// port: Int, user: ByteArray?, password: ByteArray?, toolUid: Int, apps: IntArray?, udp: Boolean,
// logDestinations: Boolean): Boolean`.
#[unsafe(no_mangle)]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeChain<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    proxy: JString<'caller>,
    port: jint,
    user: JByteArray<'caller>,
    password: JByteArray<'caller>,
    tool_uid: jint,
    apps: JIntArray<'caller>,
    udp: jboolean,
    log_destinations: jboolean,
) -> jboolean {
    entry(unowned_env, &mut |env| -> Result<jboolean, Error> {
        let address: Option<IpAddr> = proxy.try_to_string(env).ok().and_then(|s| s.parse().ok());
        let chain = match (address, u16::try_from(port), u32::try_from(tool_uid)) {
            (Some(ip), Ok(port), Ok(tool)) => {
                // A null array is no credentials; convert_byte_array refuses it.
                let credentials = match (
                    env.convert_byte_array(&user).ok(),
                    env.convert_byte_array(&password).ok(),
                ) {
                    (Some(user), Some(password)) => Credentials::new(&user, &password),
                    _ => None,
                };
                let apps = if apps.as_raw().is_null() {
                    None
                } else {
                    let mut uids = vec![0; apps.len(env)?];
                    apps.get_region(env, 0, &mut uids)?;
                    Some(chained_uids(&uids))
                };
                Some(Chain {
                    proxy: SocketAddr::new(ip, port),
                    credentials,
                    tool,
                    apps,
                    udp,
                    log_destinations,
                })
            }
            _ => None,
        };
        Ok(set_chain(chain))
    })
}

/// `Engine.nativeTunnelSet(id, text, localNetwork)`: adds the `WireGuard` configuration `text`, in `wg-quick`'s
/// form, as the tunnel `id` (not 0), or puts it in place of the one of that number (W7, ADR 0035), with "Local
/// network directly" as `localNetwork` says. The text is handed over unwrapped (part 2 keeps it wrapped in the
/// Keystore) and zeroed here once parsed. Returns "" when it is set, else why it is refused, as
/// `datapavan_net::wireguard::Refusal`'s `Display` writes it: a code, a line, a key, never a value.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeTunnelSet(id: Int, text:
// ByteArray, localNetwork: Boolean): String`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeTunnelSet<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    id: jint,
    text: JByteArray<'caller>,
    local_network: jboolean,
) -> JString<'caller> {
    entry(unowned_env, &mut |env| -> Result<_, Error> {
        let mut bytes = env.convert_byte_array(&text)?;
        let parsed = WgConfig::parse(&bytes);
        bytes.zeroize();
        let answer = match (u32::try_from(id).ok().filter(|&id| id != 0), parsed) {
            (None, _) => "bad-id".to_owned(),
            (Some(_), Err(refusal)) => refusal.to_string(),
            (Some(id), Ok(config)) => {
                let configured = Configured {
                    id,
                    config: Arc::new(config),
                    local_network,
                };
                let mut answer = String::new();
                set_tunnels(|tunnels| {
                    if !place_tunnel(tunnels, configured) {
                        "too-many".clone_into(&mut answer);
                    }
                });
                answer
            }
        };
        JString::from_str(env, answer)
    })
}

/// `Engine.nativeTunnelParse(text)`: reads the `WireGuard` configuration `text` without setting it, for the
/// import: `refused WHY`, or `ok` with the apps `WireGuard`'s app exported with it ([`parse_answer`]), which
/// the import offers as the choice of apps for the user to confirm (the maintainer's answer 2). The copy here
/// is zeroed once read.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeTunnelParse(text: ByteArray):
// String`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeTunnelParse<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    text: JByteArray<'caller>,
) -> JString<'caller> {
    entry(unowned_env, &mut |env| -> Result<_, Error> {
        let mut bytes = env.convert_byte_array(&text)?;
        let answer = parse_answer(&bytes);
        bytes.zeroize();
        JString::from_str(env, answer)
    })
}

/// `Engine.nativeTunnelOrder(ids)`: puts the tunnels `ids` first, in that order, the first the default tunnel
/// (W7, part 2): flows of no app and ICMP echo go through it while any app goes through a tunnel. The others stay
/// after them as they were; each keeps its core and its session.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeTunnelOrder(ids: IntArray)`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeTunnelOrder<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    ids: JIntArray<'caller>,
) {
    entry(unowned_env, &mut |env| -> Result<_, Error> {
        let mut values = vec![0; ids.len(env)?];
        ids.get_region(env, 0, &mut values)?;
        let ids: Vec<u32> = values
            .into_iter()
            .filter_map(|id| u32::try_from(id).ok())
            .collect();
        set_tunnels(|tunnels| order_tunnels(tunnels, &ids));
        Ok(())
    });
}

/// `Engine.nativeTunnelRemove(id)`: removes the configuration of the tunnel `id` (W7). The apps routed to it
/// wait, their flows refused and never sent directly, until `nativeTunnelRoutes` sends them elsewhere.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeTunnelRemove(id: Int)`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeTunnelRemove<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    id: jint,
) {
    entry(unowned_env, &mut |_env| -> Result<_, Error> {
        if let Ok(id) = u32::try_from(id) {
            // The routes to it stay: its apps wait, never going directly, until the network part routes them
            // elsewhere or sets its configuration again (fix round, both reviews' first finding).
            set_tunnels(|tunnels| tunnels.tunnels.retain(|t| t.id != id));
        }
        Ok(())
    });
}

/// `Engine.nativeTunnelRoutes(uids, tunnels, logDestinations)`: the apps sent through a tunnel, each UID in
/// `uids` through the tunnel at the same place in `tunnels`, every other app its other way; and whether
/// their destinations are kept ("Log where these apps connect", as for chained apps). Replaces every route.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeTunnelRoutes(uids: IntArray,
// tunnels: IntArray, logDestinations: Boolean)`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeTunnelRoutes<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    uids: JIntArray<'caller>,
    tunnels: JIntArray<'caller>,
    log_destinations: jboolean,
) {
    entry(unowned_env, &mut |env| -> Result<_, Error> {
        let read = |array: &JIntArray<'_>, env: &mut jni::Env<'_>| -> Result<Vec<i32>, Error> {
            let mut values = vec![0; array.len(env)?];
            array.get_region(env, 0, &mut values)?;
            Ok(values)
        };
        let (uids, ids) = (read(&uids, env)?, read(&tunnels, env)?);
        // The engine's maker of maps, its keys out of line (the cold paths' second pass, ADR 0053).
        let mut routes = datapavan_net::map();
        routes.extend(
            uids.into_iter()
                .zip(ids)
                .filter_map(|(uid, id)| Some((u32::try_from(uid).ok()?, u32::try_from(id).ok()?)))
                .filter(|(_, id)| *id != 0),
        );
        set_tunnels(|tunnels| {
            tunnels.routes = routes;
            tunnels.log_destinations = log_destinations;
        });
        Ok(())
    });
}

/// `Engine.nativeKnownApps(uids, held)`: every installed app's UID, while the network part routes any app, or null when
/// it routes none (`TunnelSetting::known`): a flow of a UID outside it waits for the network part to say where it goes,
/// and goes nowhere until then; and whether the network part holds every app (`TunnelSetting::held`), which holds the
/// lookups Android names no app for too (ADR 0058, decision 1). Kept for the engines to come, as the routes are.
// SAFETY: exported under the JNI name of the Kotlin method
// `external fun nativeKnownApps(uids: IntArray?, held: Boolean)`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeKnownApps<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    uids: JIntArray<'caller>,
    held: jboolean,
) {
    entry(unowned_env, &mut |env| -> Result<_, Error> {
        let known = if uids.as_raw().is_null() {
            None
        } else {
            let mut values = vec![0; uids.len(env)?];
            uids.get_region(env, 0, &mut values)?;
            let mut known = datapavan_net::set();
            known.extend(values.into_iter().filter_map(|uid| u32::try_from(uid).ok()));
            Some(Arc::new(known))
        };
        set_tunnels(|tunnels| {
            tunnels.known = known;
            tunnels.held = held;
        });
        Ok(())
    });
}

/// `Engine.nativeAppAnswers()`: the engine's answers for the apps the network part did not name, one per line as
/// [`answer_line`] writes it; empty when no engine runs. For the debug builds' dump.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeAppAnswers(): String`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeAppAnswers<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) -> JString<'caller> {
    entry(unowned_env, &mut |env| -> Result<_, Error> {
        let answers = engine().as_ref().map_or_else(Vec::new, Engine::app_answers);
        let lines: Vec<String> = answers.iter().map(answer_line).collect();
        JString::from_str(env, lines.join("\n"))
    })
}

/// `Engine.nativeTunnelStates()`: each tunnel's state, one per line as [`state_line`] writes it, in the order
/// set; empty when no engine runs.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeTunnelStates(): String`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeTunnelStates<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) -> JString<'caller> {
    entry(unowned_env, &mut |env| -> Result<_, Error> {
        let states = engine()
            .as_ref()
            .map_or_else(Vec::new, Engine::tunnel_states);
        let lines: Vec<String> = states.iter().map(state_line).collect();
        JString::from_str(env, lines.join("\n"))
    })
}

/// How an exchange travels, as the network part's Kotlin side reads it (`Exchanger.exchange`): [`Exchange::carry`]'s number,
/// and `Exchanger.OWN` more for the engine's own question.
fn carry(request: &Exchange) -> i32 {
    request.carry as i32 + if request.own { 10 } else { 0 }
}

/// A reply as the network part's Kotlin side gives it: `outcome` 200 or 0 with the answer's bytes, another HTTP status,
/// or -1 (no answer in time), -2 (reset once the TLS hello was out, or a certificate that does not check), -3 (refused,
/// closed, or anything else).
fn reply(outcome: i32, body: Option<Vec<u8>>) -> Reply {
    match (outcome, body) {
        (0 | 200, Some(body)) => Reply::Answer(body),
        (100..=599, _) => Reply::Status(u16::try_from(outcome).unwrap_or(500)),
        (-1, _) => Reply::Failed(Failure::Timeout),
        (-2, _) => Reply::Failed(Failure::Tampered),
        _ => Reply::Failed(Failure::Refused),
    }
}

/// `Engine.nativeExchanged(ticket, outcome, body)`: the reply to the engine's exchange `ticket` ([`reply`]), from
/// the network part's Kotlin side's own threads. Returns whether a lookup still waited for it.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeExchanged(ticket: Long, outcome: Int,
// body: ByteArray?): Boolean`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeExchanged<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    ticket: jlong,
    outcome: jint,
    body: JByteArray<'caller>,
) -> jboolean {
    entry(unowned_env, &mut |env| -> Result<jboolean, Error> {
        let body = if body.as_raw().is_null() {
            None
        } else {
            Some(env.convert_byte_array(&body)?)
        };
        let waiting = exchanges().clone();
        let Ok(ticket) = u64::try_from(ticket) else {
            return Ok(false);
        };
        Ok(waiting.is_some_and(|w| w.complete(ticket, reply(outcome, body))))
    })
}

/// `Engine.nativeDns(relays, targets, pairs, presets, setting)`: the encrypted resolver for direct apps' names
/// (W8, part 1) from the data pack's `odoh/relays.tsv`, `odoh/targets.tsv`, `odoh/pairs.tsv` and
/// `dns-presets/presets.tsv` and the user's setting (`DnsConfig::read`), kept for the engines to come and set on
/// the one that runs. Returns how many relays, targets, pairs allowed and presets were read.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeDns(relays: String, targets: String,
// pairs: String, presets: String, setting: String): IntArray`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeDns<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    relays: JString<'caller>,
    targets: JString<'caller>,
    pairs: JString<'caller>,
    presets: JString<'caller>,
    choice: JString<'caller>,
) -> JIntArray<'caller> {
    entry(unowned_env, &mut |env| -> Result<_, Error> {
        let catalogue = Catalogue::parse(
            &relays.try_to_string(env)?,
            &targets.try_to_string(env)?,
            &pairs.try_to_string(env)?,
            &presets.try_to_string(env)?,
        );
        let config = DnsConfig::read(catalogue, &choice.try_to_string(env)?);
        let int = |n: usize| jint::try_from(n).unwrap_or(jint::MAX);
        let counts = [
            int(config.catalogue.relays.len()),
            int(config.catalogue.targets.len()),
            int(config.pairs.len()),
            int(config.catalogue.presets.len()),
        ];
        set_dns(Some(Arc::new(config)));
        int_array(env, &counts)
    })
}

/// `Engine.nativeDnsNetwork(portal, validated, domains)`: what Android says of the network beneath, kept for the
/// engines to come: whether it is behind a captive portal (a reset holds a way only as long as a refusal while it is),
/// whether it is validated (when it becomes so after a portal, or first on a network, the holds go) and its search
/// domains, by spaces (local names).
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeDnsNetwork(portal: Boolean, validated:
// Boolean, domains: String)`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeDnsNetwork<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    portal: jboolean,
    validated: jboolean,
    domains: JString<'caller>,
) {
    entry(unowned_env, &mut |env| -> Result<(), Error> {
        let domains = domains.try_to_string(env)?;
        *dns_network() = Some((portal, validated, domains.clone()));
        if let Some(running) = engine().as_ref() {
            running.dns_network(portal, validated, &domains);
        }
        Ok(())
    });
}

/// `Engine.nativePauseOnlyOdoh(on)`: the user pauses "Only Oblivious DoH", where it is on, or ends the pause
/// ([`pause_only_odoh`]). Returns whether it is paused now.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativePauseOnlyOdoh(on: Boolean): Boolean`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativePauseOnlyOdoh<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    on: jboolean,
) -> jboolean {
    entry(unowned_env, &mut |_env| -> Result<_, Error> {
        Ok(pause_only_odoh(on))
    })
}

/// `Engine.nativeAskRelay()`: the running engine asks a pair of Oblivious `DoH` its own question where names are out
/// ([`Engine::ask_relay`]); nothing when none runs.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeAskRelay()`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeAskRelay<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) {
    entry(unowned_env, &mut |_env| -> Result<_, Error> {
        if let Some(running) = engine().as_ref() {
            running.ask_relay();
        }
        Ok(())
    });
}

/// `Engine.nativeDnsStatus()`: the encrypted resolver's state ([`Engine::dns_status`]); `way off` when no engine
/// runs. It names no lookup.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeDnsStatus(): String`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeDnsStatus<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) -> JString<'caller> {
    entry(unowned_env, &mut |env| -> Result<_, Error> {
        let status = engine()
            .as_ref()
            .map_or_else(|| "way off\n".to_owned(), Engine::dns_status);
        JString::from_str(env, status)
    })
}

/// `Engine.nativeDnsTimesClear()`: forgets the durations the running engine's resolver kept
/// ([`Engine::dns_times_clear`]), for debug builds' speed budget check; nothing when none runs.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeDnsTimesClear()`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeDnsTimesClear<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) {
    entry(unowned_env, &mut |_env| -> Result<_, Error> {
        if let Some(running) = engine().as_ref() {
            running.dns_times_clear();
        }
        Ok(())
    });
}

/// `Engine.nativeDnsWaysChanged()`: a way through the resolver's proxy opened where there was none
/// ([`Engine::dns_ways_changed`]); nothing when no engine runs.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeDnsWaysChanged()`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeDnsWaysChanged<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) {
    entry(unowned_env, &mut |_env| -> Result<_, Error> {
        if let Some(running) = engine().as_ref() {
            running.dns_ways_changed();
        }
        Ok(())
    });
}

/// The ways of the datasets for the network screen ([`catalogue_lines`]).
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeDnsCatalogue(relays: String,
// targets: String, pairs: String, presets: String): String`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeDnsCatalogue<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    relays: JString<'caller>,
    targets: JString<'caller>,
    pairs: JString<'caller>,
    presets: JString<'caller>,
) -> JString<'caller> {
    entry(unowned_env, &mut |env| -> Result<_, Error> {
        let catalogue = Catalogue::parse(
            &relays.try_to_string(env)?,
            &targets.try_to_string(env)?,
            &pairs.try_to_string(env)?,
            &presets.try_to_string(env)?,
        );
        JString::from_str(env, catalogue_lines(&catalogue))
    })
}

/// The ways of `catalogue` that the engine read, as the network screen reads them, one per line, fields by tabs: `relay
/// ID`, `target ID`, `pair RELAY TARGET` for each default pair, `allowed RELAY TARGET` for each pair the rule allows,
/// `preset ID PROTOCOL`. The words of each come from the tables, which the screen reads itself (W8's fix round: the
/// native library's size counts).
fn catalogue_lines(catalogue: &Catalogue) -> String {
    let mut lines = Vec::new();
    for r in &catalogue.relays {
        lines.push(format!("relay\t{}", r.id));
    }
    for t in &catalogue.targets {
        lines.push(format!("target\t{}", t.id));
    }
    for &(r, t) in &catalogue.pairs {
        lines.push(format!(
            "pair\t{}\t{}",
            catalogue.relays[r].id, catalogue.targets[t].id
        ));
    }
    for r in &catalogue.relays {
        for t in &catalogue.targets {
            if !t.filters && r.behind.clash(&t.behind).is_none() {
                lines.push(format!("allowed\t{}\t{}", r.id, t.id));
            }
        }
    }
    for p in &catalogue.presets {
        let protocol = match p.endpoint.protocol {
            datapavan_net::catalogue::Protocol::Doh => "doh",
            datapavan_net::catalogue::Protocol::Dot => "dot",
        };
        // The card's words come from the table itself, which the network part's Kotlin side reads (W8's fix round,
        // review R-M2): only the presets that read here, and how each is reached.
        lines.push(format!("preset\t{}\t{protocol}", p.id));
    }
    lines.join("\n")
}

/// `Engine.nativeUncacheAnswers(on)`: whether the answers of the network part's own DNS address reach the apps
/// with a time to live of 0, so that Android's resolver keeps none of them.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeUncacheAnswers(on: Boolean)`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeUncacheAnswers<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    on: jboolean,
) {
    entry(unowned_env, &mut |_env| -> Result<_, Error> {
        set_uncached(on);
        Ok(())
    });
}

/// `Engine.nativeCounters()`: the running engine's counters, all `datapavan_net::engine::COUNTERS` of
/// them in the order of `datapavan_net::engine::Counters::snapshot`, or an empty array when none runs.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeCounters(): LongArray`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeCounters<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) -> JLongArray<'caller> {
    entry(unowned_env, &mut |env| -> Result<_, Error> {
        let values: Vec<i64> = engine().as_ref().map_or_else(Vec::new, |e| {
            e.counters()
                .iter()
                .map(|&v| i64::try_from(v).unwrap_or(i64::MAX))
                .collect()
        });
        let array = JLongArray::new(env, values.len())?;
        array.set_region(env, 0, &values)?;
        Ok(array)
    })
}

/// `Engine.nativeCounted()`: what the tunnel carried for each app, as Android may have counted it
/// (`datapavan_net::engine::CountedNow`, BH4): what was placed of all the tunnel read, then for each app its UID, -1 for
/// traffic Android named no app for, the bytes received and the most counted of those sent. An empty array when no
/// engine runs.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeCounted(): LongArray`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeCounted<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) -> JLongArray<'caller> {
    entry(unowned_env, &mut |env| -> Result<_, Error> {
        let values = engine()
            .as_ref()
            .map_or_else(Vec::new, |e| counted_values(&e.counted()));
        let array = JLongArray::new(env, values.len())?;
        array.set_region(env, 0, &values)?;
        Ok(array)
    })
}

/// The count as [`Java_org_visadahyu_datapavan_network_Engine_nativeCounted`] gives it.
fn counted_values(counted: &datapavan_net::engine::CountedNow) -> Vec<i64> {
    let number = |n: u64| i64::try_from(n).unwrap_or(i64::MAX);
    let mut values = Vec::with_capacity(1 + 3 * counted.apps.len());
    values.push(number(counted.placed));
    for &(uid, down, up) in &counted.apps {
        values.extend([uid.map_or(-1, i64::from), number(down), number(up)]);
    }
    values
}

/// `Engine.nativeStates(message)`: a reading of the apps' states (`datapavan_net::states`, ADR 0046,
/// decision 1) for the running engine, which places every second it covers. Whether an engine took it:
/// false when none runs or the message is not one of its version.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeStates(message:
// ByteArray): Boolean`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeStates<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    message: JByteArray<'caller>,
) -> jboolean {
    entry(unowned_env, &mut |env| -> Result<jboolean, Error> {
        let message = env.convert_byte_array(&message)?;
        Ok(engine()
            .as_ref()
            .is_some_and(|running| running.states(&message)))
    })
}

/// `Engine.nativeActivity()`: what the live view "Now" draws (`datapavan_net::snapshot`), from the
/// running engine's memory, or an empty array when none runs.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeActivity(): ByteArray`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeActivity<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) -> JByteArray<'caller> {
    entry(unowned_env, &mut |env| -> Result<_, Error> {
        let snapshot = engine().as_ref().map_or_else(Vec::new, Engine::activity);
        env.byte_array_from_slice(&snapshot)
    })
}

/// The network signatures of the trackers table the network part's Kotlin side last handed over, read from the data
/// pack the audit verifies (`Engine.nativeTrackers`), for "Now" and each app's history; none before.
static TRACKERS: Mutex<Option<Arc<NetworkSignatures>>> = Mutex::new(None);

/// `Engine.nativeReadDataPack(pack, keys)`: checks a data pack's signature against the trusted keys
/// (`signify` public key lines separated by `\n`), then reads its header, as the audit's bridge does
/// (`datapack::read_signed`), so that the network part reads the pack the audit verifies, not a copy of its own.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeReadDataPack(pack: ByteArray,
// keys: String): IntArray`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeReadDataPack<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    pack: JByteArray<'caller>,
    keys: JString<'caller>,
) -> JIntArray<'caller> {
    entry(unowned_env, &mut |env| -> Result<_, Error> {
        let bytes = env.convert_byte_array(&pack)?;
        let keys = keys.try_to_string(env)?;
        int_array(env, &datapack::read_signed(&bytes, &keys))
    })
}

/// `Engine.nativeReadDataPayload(payload)`: reads the header of the APK's own data payload
/// (`datapack::read_payload`).
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeReadDataPayload(payload:
// ByteArray): IntArray`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeReadDataPayload<
    'caller,
>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    payload: JByteArray<'caller>,
) -> JIntArray<'caller> {
    entry(unowned_env, &mut |env| -> Result<_, Error> {
        let bytes = env.convert_byte_array(&payload)?;
        int_array(env, &datapack::read_payload(&bytes))
    })
}

/// `Engine.nativeTrackers(table)`: reads the network signatures of `trackers.tsv` and keeps them for
/// `nativeTrackersOf`, in place of any before. Returns how many trackers have one, how many alternatives
/// were read and how many refused as outside the subset (`datapavan_net::trackers`); empty for a table
/// that is not one, which keeps none.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeTrackers(table: ByteArray):
// IntArray`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeTrackers<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    table: JByteArray<'caller>,
) -> JIntArray<'caller> {
    entry(unowned_env, &mut |env| -> Result<_, Error> {
        let bytes = env.convert_byte_array(&table)?;
        let read = std::str::from_utf8(&bytes)
            .ok()
            .and_then(|text| NetworkSignatures::parse(text).ok());
        let counts = read.as_ref().map_or_else(Vec::new, |read| {
            let int = |n: usize| jint::try_from(n).unwrap_or(jint::MAX);
            vec![
                int(read.trackers().len()),
                int(read.alternatives()),
                int(read.refused().len()),
            ]
        });
        *TRACKERS.lock().unwrap_or_else(PoisonError::into_inner) = read.map(Arc::new);
        // The engines' proxied flows mark their trackers by the same table (ADR 0052).
        set_proxies(|_| {});
        int_array(env, &counts)
    })
}

/// `Engine.nativeBlockingTable(table)`: reads tracker blocking's graded table, `blocking/hosts.tsv` of the data pack
/// with any debug build's row for the lab's names (W8, part 3a; ADR 0053), and keeps it for `nativeBlocking`, in
/// place of any before. Returns how many rows it holds and how many are graded block, keep and code; empty for a
/// table that is not one, which keeps none, so that nothing is blocked by half a table.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeBlockingTable(table: ByteArray):
// IntArray`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeBlockingTable<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    table: JByteArray<'caller>,
) -> JIntArray<'caller> {
    entry(unowned_env, &mut |env| -> Result<_, Error> {
        let bytes = env.convert_byte_array(&table)?;
        let read = std::str::from_utf8(&bytes)
            .ok()
            .and_then(|text| Table::parse(text).ok());
        let counts = read.as_ref().map_or_else(Vec::new, |read| {
            let int = |n: usize| jint::try_from(n).unwrap_or(jint::MAX);
            let of = |grade: Grade| read.entries().iter().filter(|e| e.grade == grade).count();
            vec![
                int(read.entries().len()),
                int(of(Grade::Block)),
                int(of(Grade::Keep)),
                int(of(Grade::Code)),
            ]
        });
        *BLOCKING_TABLE
            .lock()
            .unwrap_or_else(PoisonError::into_inner) = read.map(Arc::new);
        int_array(env, &counts)
    })
}

/// `Engine.nativeBlocking(setting)`: sets tracker blocking, whole, as [`blocking_setting`] reads `setting`, on the
/// table `nativeBlockingTable` last read, and keeps it for the engines to come. Times are turned into deadlines on
/// the time since the phone started, here, so that an engine started later keeps the same ones.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeBlocking(setting: String)`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeBlocking<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    setting: JString<'caller>,
) {
    entry(unowned_env, &mut |env| -> Result<_, Error> {
        let text = setting.try_to_string(env)?;
        let table = BLOCKING_TABLE
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .clone();
        let boot = datapavan_net::engine::Clock::since_boot(&datapavan_net::engine::SystemClock);
        set_blocking(blocking_setting(&text, table.as_ref(), boot));
        Ok(())
    });
}

/// `Engine.nativeBeneathProxy(network, proxies, exclusions, ipv4, ipv6, always)`: the network beneath's own proxy (the
/// proxy record's unit S2), handed whenever the network part settles it and at each start: the network's handle, the
/// proxy's socket addresses, one `address port` a line, its exclusion list as Android gives it, comma-separated,
/// whether the network has IPv4 and whether it has IPv6 (S2's review, major 1: an IPv4 destination on a network without
/// IPv4 never goes through the proxy), and the user's choice "Send apps through this proxy". No line that parses gives
/// none, but the switch's hold with the user's choice (S2's review, m2: `Beneath::holds`). Kept for the engines to
/// come, as the chain is.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeBeneathProxy(network: Long, proxies:
// String, exclusions: String, ipv4: Boolean, ipv6: Boolean, always: Boolean)`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeBeneathProxy<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    network: jlong,
    proxies: JString<'caller>,
    exclusions: JString<'caller>,
    ipv4: jboolean,
    ipv6: jboolean,
    always: jboolean,
) {
    entry(unowned_env, &mut |env| -> Result<_, Error> {
        let proxies: Vec<SocketAddr> = proxies
            .try_to_string(env)?
            .lines()
            .filter_map(|line| {
                let (address, port) = line.trim().rsplit_once(' ')?;
                Some(SocketAddr::new(address.parse().ok()?, port.number().ok()?))
            })
            .collect();
        let exclusions = exclusions.try_to_string(env)?;
        set_beneath(datapavan_net::Beneath::new(
            network,
            &proxies,
            &exclusions,
            (ipv4, ipv6),
            always,
        ));
        Ok(())
    });
}

/// `Engine.nativeBeneathState()`: what the running engine learned of the network's own proxy (S2), for the debug
/// dump's `beneath-proxy` line and "Now": one digit, 1 where the proxy comes first, plus 2 where names come first
/// through it, plus 4 where it asked for a password (`407`); empty while none is set or no engine runs. A string, so
/// that it shares the entry the other strings take: as an `Int` it took 768 bytes more of the `x86_64` library.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeBeneathState(): String`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeBeneathState<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) -> JString<'caller> {
    entry(unowned_env, &mut |env| -> Result<_, Error> {
        let state = engine().as_ref().and_then(Engine::beneath_state);
        let mut digit = [0; 4];
        let text = state.map_or("", |state| {
            let bits = u8::from(state.proxy_first)
                | u8::from(state.names_first) << 1
                | u8::from(state.password) << 2;
            char::from(b'0' + bits).encode_utf8(&mut digit)
        });
        JString::from_str(env, text)
    })
}

/// `Engine.nativeBlocked()`: what tracker blocking counted in memory in the engine that runs, one line per app and
/// row: `uid<TAB>host<TAB>lookups<TAB>connections<TAB>since`, `since` in milliseconds since 1970; empty when no
/// engine runs. For "Now", inside the app only (ADR 0046's rule: nothing of it reaches a notification).
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeBlocked(): String`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeBlocked<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) -> JString<'caller> {
    entry(unowned_env, &mut |env| -> Result<_, Error> {
        let tallies = engine().as_ref().map_or_else(Vec::new, Engine::blocked);
        let lines: Vec<String> = tallies
            .iter()
            .map(|(uid, host, t)| {
                format!(
                    "{uid}\t{host}\t{}\t{}\t{}",
                    t.lookups, t.connections, t.since_ms
                )
            })
            .collect();
        JString::from_str(env, lines.join("\n"))
    })
}

/// `Engine.nativeInternet(setting)`: the apps whose internet the user cut, with the network beneath, whole, as
/// [`CutSetting::read`] reads `setting` (ADR 0067), kept for the engines to come. The time left of an allowance is turned
/// into a deadline on the time since the phone started, here, as `nativeBlocking`'s.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeInternet(setting: String)`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeInternet<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    setting: JString<'caller>,
) {
    entry(unowned_env, &mut |env| -> Result<_, Error> {
        let text = setting.try_to_string(env)?;
        let boot = datapavan_net::engine::Clock::since_boot(&datapavan_net::engine::SystemClock);
        set_cut(CutSetting::read(&text, boot));
        Ok(())
    });
}

/// `Engine.nativeInternetTries()`: what the engine that runs refused of each app whose internet is cut, one line per app,
/// `uid<TAB>lookups<TAB>connections`, the UID 4294967295 for what Android names no app for; empty when no engine runs. For
/// "Now", as `nativeBlocked`'s.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeInternetTries(): String`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeInternetTries<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) -> JString<'caller> {
    entry(unowned_env, &mut |env| -> Result<_, Error> {
        let mut lines = String::new();
        for (uid, lookups, connections) in
            engine().as_ref().map_or_else(Vec::new, Engine::cut_tries)
        {
            let _ = writeln!(lines, "{uid}\t{lookups}\t{connections}");
        }
        JString::from_str(env, lines)
    })
}

/// `Engine.nativeTrackersOf(hosts)`: for each line `host\tport` (a name, or an address as text), each
/// alternative of a network signature that matches it, as `id␟name␟website␟alternative` (the fields
/// separated by U+001F), separated by tabs, one line each, empty for none or before any table was handed
/// over.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeTrackersOf(hosts: String):
// String`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeTrackersOf<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    hosts: JString<'caller>,
) -> JString<'caller> {
    entry(unowned_env, &mut |env| -> Result<_, Error> {
        let hosts = hosts.try_to_string(env)?;
        let table = TRACKERS
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .clone();
        let lines: Vec<String> = hosts
            .lines()
            .map(|line| {
                let (host, port) = line.split_once('\t').unwrap_or((line, ""));
                let port = port.number().unwrap_or(0);
                table.as_ref().map_or_else(String::new, |table| {
                    let found: Vec<String> = table
                        .matches(host, port)
                        .into_iter()
                        .filter_map(|(i, alternative)| {
                            let tracker = table.trackers().get(i)?;
                            Some(format!(
                                "{}\u{1f}{}\u{1f}{}\u{1f}{alternative}",
                                tracker.id, tracker.name, tracker.website
                            ))
                        })
                        .collect();
                    found.join("\t")
                })
            })
            .collect();
        JString::from_str(env, lines.join("\n"))
    })
}

fn int_array<'local>(
    env: &mut jni::Env<'local>,
    values: &[jint],
) -> Result<JIntArray<'local>, Error> {
    let array = JIntArray::new(env, values.len())?;
    array.set_region(env, 0, values)?;
    Ok(array)
}

/// `Engine.nativeClearActivity()`: forgets everything the live view holds, with the counters of the kinds of app
/// behaviour, in the running engine (`datapavan_net::Engine::clear_activity`, for ADR 0047's profile); in the moment
/// of a swap, in the next engine as it starts; else nothing, since none runs ([`clear_running`]).
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeClearActivity()`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeClearActivity<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) {
    entry(unowned_env, &mut |_env| -> Result<_, Error> {
        clear_running();
        Ok(())
    });
}

/// How many of `flows` went each way, by app: `uid route count` lines, the route `direct`, `tool`,
/// `tunnel:N` or `network-proxy` (the proxy record's unit S2), the UID `-` for flows of no app, in order. No
/// destination.
fn flow_routes(flows: &[Flow]) -> String {
    let mut counts = std::collections::BTreeMap::<(Option<u32>, String), usize>::new();
    for flow in flows {
        let route = match flow.via {
            datapavan_net::Via::Direct => "direct".to_owned(),
            datapavan_net::Via::Tool => "tool".to_owned(),
            datapavan_net::Via::Tunnel(t) => format!("tunnel:{t}"),
            datapavan_net::Via::NetworkProxy => "network-proxy".to_owned(),
        };
        *counts.entry((flow.uid, route)).or_default() += 1;
    }
    counts
        .into_iter()
        .map(|((uid, route), n)| {
            let uid = uid.map_or_else(|| "-".to_owned(), |u| u.to_string());
            format!("{uid} {route} {n}")
        })
        .collect::<Vec<_>>()
        .join("\n")
}

/// `Engine.nativeFlowRoutes()`: how many of the flows kept went each way, by app ([`flow_routes`]), for
/// W7's emulator check (scripts/verify-wireguard.sh). Empty when the engine keeps none, as in release builds.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeFlowRoutes(): String`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeFlowRoutes<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) -> JString<'caller> {
    entry(unowned_env, &mut |env| -> Result<_, Error> {
        let flows = engine().as_ref().map_or_else(Vec::new, Engine::flows);
        JString::from_str(env, flow_routes(&flows))
    })
}

/// `Engine.nativeProxies(families, uids, android, strictDns, onLink, transport, logged, tools, pacHandler,
/// loggedTools)`: the
/// messengers' apps, each UID of `uids` of the family at the same place in `families` (0 Telegram, 1 `WhatsApp`, 2
/// Signal), the proxies Android's setting names, one `host port` a line in `android` (W8, part 2a; ADR 0052), whether
/// Private DNS is strict on the network part's network, and the network beneath's on-link prefixes, one `address
/// length` a line in `onLink` for a link address's and `address length route` for a directly connected route
/// ([`on_link_of`]), with its transport (0 unknown, 1 Wi-Fi, 2 Ethernet, 3 cellular, 4 other), for the
/// "local" fact (the proxy record's unit B); and (unit C) the apps whose own proxies the user chose to log, the tools,
/// and Android's PAC handler's UID, or -1 for none; and (unit D) the tools whose own connections the user chose to log;
/// and (W9, the threat model's fixes, M1) whether Android 17's local-network rule holds, with the network beneath's DNS
/// servers, one address a line. Kept for the engines to come, as the chain is.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeProxies(families: IntArray, uids:
// IntArray, android: String, strictDns: Boolean, onLink: String, transport: Int, logged: IntArray, tools: IntArray,
// pacHandler: Int, loggedTools: IntArray, localRule: Boolean, localDns: String)`.
#[unsafe(no_mangle)]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeProxies<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    families: JIntArray<'caller>,
    uids: JIntArray<'caller>,
    android: JString<'caller>,
    strict_dns: jboolean,
    on_link: JString<'caller>,
    transport: jint,
    logged: JIntArray<'caller>,
    tools: JIntArray<'caller>,
    pac_handler: jint,
    logged_tools: JIntArray<'caller>,
    local_rule: jboolean,
    local_dns: JString<'caller>,
) {
    entry(unowned_env, &mut |env| -> Result<_, Error> {
        let read = |array: &JIntArray<'_>, env: &mut jni::Env<'_>| -> Result<Vec<i32>, Error> {
            let mut values = vec![0; array.len(env)?];
            array.get_region(env, 0, &mut values)?;
            Ok(values)
        };
        let (families, uids) = (read(&families, env)?, read(&uids, env)?);
        let (logged, tools) = (read(&logged, env)?, read(&tools, env)?);
        let logged_tools = read(&logged_tools, env)?;
        let android = android.try_to_string(env)?;
        let on_link = on_link.try_to_string(env)?;
        let local_dns = local_dns.try_to_string(env)?;
        let read = ProxySetting {
            local_rule,
            local_dns: local_dns
                .lines()
                .filter_map(|line| line.trim().parse().ok())
                .take(8)
                .collect(),
            strict_dns,
            on_link: on_link_of(&on_link, transport),
            logged: uids_of(&logged, 512, true),
            tools: uids_of(&tools, 256, false),
            pac_handler: u32::try_from(pac_handler).ok(),
            logged_tools: uids_of(&logged_tools, 64, true),
            ..proxy_setting(&families, &uids, &android)
        };
        set_proxies(|proxies| *proxies = read);
        Ok(())
    });
}

/// The setting of `nativeProxies`: codes and UIDs that do not fit, and lines that do not parse, are left out.
fn proxy_setting(families: &[i32], uids: &[i32], android: &str) -> ProxySetting {
    let messengers = families
        .iter()
        .zip(uids)
        .filter_map(|(&family, &uid)| {
            let family = match family {
                0 => Family::Telegram,
                1 => Family::WhatsApp,
                2 => Family::Signal,
                _ => return None,
            };
            Some((family, u32::try_from(uid).ok()?))
        })
        .collect();
    let android = android
        .lines()
        .filter_map(|line| {
            let (host, port) = line.trim().rsplit_once(' ')?;
            let port = port.number::<u16>().ok().filter(|&p| p != 0)?;
            let host = host.trim().trim_start_matches('[').trim_end_matches(']');
            (!host.is_empty() && !host.contains(char::is_whitespace))
                .then(|| (host.to_ascii_lowercase(), port))
        })
        .collect();
    ProxySetting {
        messengers,
        android,
        trackers: None,
        strict_dns: false,
        on_link: datapavan_net::local::OnLink::default(),
        logged: Vec::new(),
        tools: Vec::new(),
        pac_handler: None,
        logged_tools: Vec::new(),
        local_rule: false,
        local_dns: Vec::new(),
    }
}

/// The UIDs of `nativeChain`'s apps. Kotlin's -1 sends flows of no named app through the tool and its -2 nowhere (ADR 0066,
/// decision 5), as `u32::MAX` and `u32::MAX - 1` ([`Chain::apps`]); no other below 0 is one.
fn chained_uids(values: &[i32]) -> std::collections::HashSet<u32> {
    let mut chosen = datapavan_net::set();
    chosen.extend(
        values
            .iter()
            .filter(|&&uid| uid >= -2)
            .map(|uid| uid.cast_unsigned()),
    );
    chosen
}

/// The UIDs of `nativeProxies`' chosen apps, tools or chosen tools (the proxy record's units C and D): those that do
/// not fit a UID are left out, and for the chosen apps and chosen tools all but application UIDs too (10,000 to 19,999
/// in each user's range), before at most `most` are kept, so that no other UID takes a chosen app's place.
fn uids_of(values: &[i32], most: usize, applications: bool) -> Vec<u32> {
    values
        .iter()
        .filter_map(|&uid| u32::try_from(uid).ok())
        .filter(|uid| !applications || (10_000..20_000).contains(&(uid % 100_000)))
        .take(most)
        .collect()
}

/// The network beneath's prefixes of `nativeProxies`, one `address length` a line for a link address's own prefix and
/// `address length route` for a directly connected route (W9, the threat model's fixes, K J-4): lines that do not parse,
/// or carry another mark, are left out, and [`datapavan_net::local::OnLink::with_routes`] keeps at most its bound of
/// each set, by each set's rule.
fn on_link_of(lines: &str, transport: jint) -> datapavan_net::local::OnLink {
    let parsed: Vec<(std::net::IpAddr, u8, bool)> = lines
        .lines()
        .take(4 * datapavan_net::local::MAX_PREFIXES)
        .filter_map(|line| {
            let mut words = line.split_whitespace();
            let address = words.next()?.parse().ok()?;
            let length = words.next()?.number().ok()?;
            let route = match words.next() {
                None => false,
                Some("route") => true,
                Some(_) => return None,
            };
            words.next().is_none().then_some((address, length, route))
        })
        .collect();
    let of = |routes: bool| {
        parsed
            .iter()
            .filter(move |&&(_, _, route)| route == routes)
            .map(|&(address, length, _)| (address, length))
    };
    datapavan_net::local::OnLink::with_routes(
        of(false),
        of(true),
        datapavan_net::local::Transport::from_code(transport),
    )
}

/// `Engine.nativeMessengerClients()`: the messengers' client packages the engine's table holds, one `family
/// package` a line (`telegram`, `whatsapp` or `signal`), for the network part to find their UIDs.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeMessengerClients(): String`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeMessengerClients<
    'caller,
>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) -> JString<'caller> {
    entry(unowned_env, &mut |env| -> Result<_, Error> {
        let table = Messengers::bundled();
        let lines: Vec<String> = table
            .clients()
            .map(|(family, package)| format!("{} {package}", family.code()))
            .collect();
        JString::from_str(env, lines.join("\n"))
    })
}

/// `Engine.nativeProxyOnLink()`: the network beneath's on-link prefixes and transport the engines were last handed,
/// as `TRANSPORT ADDRESS/LENGTH...` (`unknown`, `wifi`, `ethernet`, `cellular` or `other`), for debug builds and the
/// emulator check of the "local" fact (the proxy record's unit B).
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeProxyOnLink(): String`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeProxyOnLink<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) -> JString<'caller> {
    entry(unowned_env, &mut |env| -> Result<_, Error> {
        let line = setting().as_ref().map_or_else(String::new, |kept| {
            let on_link = &kept.proxies.on_link;
            let transport = match on_link.transport() {
                datapavan_net::local::Transport::Unknown => "unknown",
                datapavan_net::local::Transport::Wifi => "wifi",
                datapavan_net::local::Transport::Ethernet => "ethernet",
                datapavan_net::local::Transport::Cellular => "cellular",
                datapavan_net::local::Transport::Other => "other",
            };
            let prefixes: Vec<String> = on_link
                .prefixes()
                .iter()
                .map(|(address, length)| format!("{address}/{length}"))
                .collect();
            format!("{transport} {}", prefixes.join(" "))
        });
        JString::from_str(env, line.trim_end())
    })
}

/// `Engine.nativeFlowProxies()`: the kept flows that went through a proxy, one per line as [`proxy_line`]
/// writes it, for debug builds and the emulator check. Empty when the engine keeps none.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeFlowProxies(): String`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeFlowProxies<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) -> JString<'caller> {
    entry(unowned_env, &mut |env| -> Result<_, Error> {
        let flows = engine().as_ref().map_or_else(Vec::new, Engine::flows);
        let lines: Vec<String> = flows.iter().filter_map(proxy_line).collect();
        JString::from_str(env, lines.join("\n"))
    })
}

/// A kept flow through a proxy, as `protocol app destination uid kind how flags asked proxy-name cover name`:
/// `kind` `socks5`, `socks4`, `connect`, `forward`, `mtproto`, `whatsapp` or `signal`; `how` `read` or `inferred`;
/// `flags` of `s` (Android's setting), `p` (a password crossed unencrypted), `o` (outside the maker's network) and
/// `l` (its flow's own address and names left out, as "Log where these apps connect" said) and `n` (its address is on
/// the user's own network, the proxy record's unit B), `-` for none; `asked` the destination asked for as `host:port`, `[address]:port` or `-`; the proxy's own name and
/// the cover its hello sent, `-` for none; and last the flow's name, which may hold spaces. No credential is kept,
/// so none can be written.
fn proxy_line(f: &Flow) -> Option<String> {
    let proxy = f.proxy.as_ref()?;
    let kind = match proxy.kind {
        Kind::Socks5 => "socks5",
        Kind::Socks4 => "socks4",
        Kind::Connect => "connect",
        Kind::Forward => "forward",
        Kind::MtProto => "mtproto",
        Kind::WhatsApp => "whatsapp",
        Kind::Signal => "signal",
    };
    let how = if proxy.kind.declared() {
        "read"
    } else {
        "inferred"
    };
    let mut flags = String::new();
    for (on, flag) in [
        (proxy.setting, 's'),
        (proxy.password, 'p'),
        (proxy.outside_maker, 'o'),
        (proxy.left_out, 'l'),
        (proxy.local, 'n'),
    ] {
        if on {
            flags.push(flag);
        }
    }
    if flags.is_empty() {
        flags.push('-');
    }
    let asked = match &proxy.asked {
        Some((Asked::Name(name), port)) => format!("{name}:{port}"),
        Some((Asked::Address(address), port)) => SocketAddr::new(*address, *port).to_string(),
        None => "-".to_owned(),
    };
    let protocol = if f.protocol == datapavan_net::packet::TCP {
        "tcp"
    } else {
        "udp"
    };
    let uid = f.uid.map_or_else(|| "-".to_owned(), |u| u.to_string());
    Some(format!(
        "{protocol} {} {} {uid} {kind} {how} {flags} {asked} {} {} {}",
        f.app,
        f.destination,
        proxy.proxy_name.as_deref().unwrap_or("-"),
        proxy.cover.as_deref().unwrap_or("-"),
        f.name.as_deref().unwrap_or("-"),
    ))
}

/// `Engine.nativeFlows()`: the flows the engine kept, one per line as [`flow_line`] writes it, for debug
/// builds and the end-to-end test. Empty when the engine keeps none, as in release builds.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeFlows(): String`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_Engine_nativeFlows<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
) -> JString<'caller> {
    entry(unowned_env, &mut |env| -> Result<_, Error> {
        let flows = engine().as_ref().map_or_else(Vec::new, Engine::flows);
        let lines: Vec<String> = flows.iter().map(flow_line).collect();
        JString::from_str(env, lines.join("\n"))
    })
}

/// A flow kept, as `protocol app destination uid outcome named-by ech dns network dns-name name` (`-` for
/// none; `dns` is `plain` or `encrypted`, with `:resolver` when it is a known one; `network` is
/// `as<number>:own`, `:hosting` or `:unlisted`; `dns-name` is the name a DNS answer gave the address,
/// where the connection's own, which names the flow, differs from it (finding 20 of the independent
/// review of 2026-11-09); the name may hold spaces, and comes last).
fn flow_line(f: &Flow) -> String {
    let protocol = if f.protocol == datapavan_net::packet::TCP {
        "tcp"
    } else {
        "udp"
    };
    let uid = f.uid.map_or_else(|| "-".to_owned(), |u| u.to_string());
    let outcome = match f.outcome {
        Outcome::Opened => "opened",
        Outcome::Refused => "refused",
        Outcome::Unreachable => "unreachable",
        Outcome::Failed => "failed",
        Outcome::Blocked => "blocked",
        Outcome::Cut => "cut",
    };
    let name = f.name.as_deref().unwrap_or("-");
    // A DNS name holds no space.
    let dns_name = f.dns_name.as_deref().unwrap_or("-");
    let named_by = match f.named_by {
        NamedBy::Dns => "dns",
        NamedBy::Tls => "tls",
        NamedBy::Quic => "quic",
        NamedBy::Organisation => "org",
        NamedBy::Proxy => "proxy",
        NamedBy::Unknown => "-",
    };
    let ech = match f.ech {
        Ech::Absent => "-",
        Ech::Offered => "ech",
        Ech::Hidden => "hidden",
    };
    let dns = match (f.dns, f.resolver.as_deref()) {
        (DnsUse::None, _) => "-".to_owned(),
        (DnsUse::Plain, None) => "plain".to_owned(),
        (DnsUse::Plain, Some(r)) => format!("plain:{r}"),
        (DnsUse::Encrypted, None) => "encrypted".to_owned(),
        (DnsUse::Encrypted, Some(r)) => format!("encrypted:{r}"),
    };
    let network = f.network.map_or_else(
        || "-".to_owned(),
        |n| {
            let kind = match n.kind {
                NetworkKind::Own => "own",
                NetworkKind::Hosting => "hosting",
                NetworkKind::Unlisted => "unlisted",
            };
            format!("as{}:{kind}", n.asn)
        },
    );
    format!(
        "{protocol} {} {} {uid} {outcome} {named_by} {ech} {dns} {network} {dns_name} {name}",
        f.app, f.destination
    )
}

#[cfg(test)]
mod tests {
    use super::*;
    use datapavan_net::engine::resolver::Carry;
    use datapavan_net::engine::{COUNTERS, PROXIES_DECLARED};
    use std::collections::HashSet;
    use std::io::Read;
    use std::os::unix::net::{UnixDatagram, UnixStream};
    use std::time::{Duration, Instant};

    /// The process's engine and chain ([`ENGINE`], [`SET`]): each test that uses them holds this, so
    /// that tests running side by side do not change them under each other.
    static PROCESS: Mutex<()> = Mutex::new(());

    fn process() -> MutexGuard<'static, ()> {
        PROCESS.lock().unwrap_or_else(PoisonError::into_inner)
    }

    /// Off Android there is no bionic to purge, and the purge claims nothing; on Android its answer is
    /// `mallopt`'s own, which only a phone or an emulator can give.
    #[cfg(not(target_os = "android"))]
    #[test]
    fn the_purge_claims_nothing_off_android() {
        assert_eq!(purge_allocator(), 0);
    }

    /// The order that `Counted.parse` in Kotlin reads (outside/Reading.kt, whose test has the same numbers); nobody's traffic is -1.
    #[test]
    fn the_count_of_what_the_tunnel_carried_is_told_in_its_order() {
        let counted = datapavan_net::engine::CountedNow {
            placed: 900,
            apps: vec![(None, 5, 6), (Some(10_001), 7, u64::MAX)],
        };
        assert_eq!(
            counted_values(&counted),
            [900, -1, 5, 6, 10_001, 7, i64::MAX]
        );
        assert_eq!(
            counted_values(&datapavan_net::engine::CountedNow::default()),
            [0]
        );
    }

    /// ADR 0066: Kotlin's marks for flows of no named app reach the engine as the UIDs it reads them by, and blocking's as
    /// the text says it, unsigned; another number below 0 is no app's.
    #[test]
    fn the_marks_for_unnamed_flows_reach_the_engine() {
        assert_eq!(
            chained_uids(&[-3, i32::MIN, -2, -1, 0, 10_300]),
            HashSet::from([u32::MAX - 1, u32::MAX, 0, 10_300])
        );
        assert_eq!(chained_uids(&[]), HashSet::new());
        let set = blocking_setting(
            "on 1\ncovered 10300 4294967295 -1",
            None,
            std::time::Duration::ZERO,
        );
        assert_eq!(set.covered, [10_300, u32::MAX]);
    }

    /// K J-4: a line marked `route` is one of the network's directly connected routes: Android 17's set takes it on a
    /// cellular network too, where the record's rule does not; an unmarked line is a link address's own prefix.
    #[test]
    fn a_route_line_reaches_android_17s_set_on_every_transport() {
        let cellular = on_link_of("10.20.30.40 32\n10.20.0.0 16 route\n", 3);
        let host = SocketAddr::from(([10, 20, 9, 9], 443));
        assert!(datapavan_net::local::android_local(&cellular, host, &[]));
        assert!(
            !cellular.on_link(host.ip()),
            "the record takes no cellular route"
        );
        let wifi = on_link_of("192.168.4.0 22 route\n", 1);
        assert!(wifi.on_link(std::net::IpAddr::from([192, 168, 6, 1])));
        assert!(
            on_link_of("10.0.0.0 8 gateway\n", 1)
                .local_prefixes()
                .is_empty(),
            "an unknown mark"
        );
    }

    struct NoPlatform;

    impl Platform for NoPlatform {
        fn owner(&self, _: u8, _: SocketAddr, _: SocketAddr) -> Option<u32> {
            None
        }

        fn protect(&self, _: RawFd) -> bool {
            true
        }

        fn log(&self, _: &[u8]) {}
    }

    /// The dump's flows show the DNS answer's name beside the connection's own where the two differ, and
    /// `-` where they do not, so that a run can read both; the name, which may hold spaces, stays last.
    #[test]
    fn a_reply_reads_as_kotlin_gives_it() {
        assert_eq!(reply(200, Some(vec![1])), Reply::Answer(vec![1]));
        assert_eq!(reply(0, Some(vec![2])), Reply::Answer(vec![2]));
        assert_eq!(reply(401, None), Reply::Status(401));
        assert_eq!(
            reply(200, None),
            Reply::Status(200),
            "no body: not an answer"
        );
        assert_eq!(reply(-1, None), Reply::Failed(Failure::Timeout));
        assert_eq!(reply(-2, None), Reply::Failed(Failure::Tampered));
        assert_eq!(reply(-3, None), Reply::Failed(Failure::Refused));
        let mut request = Exchange {
            carry: Carry::Dot,
            url: String::new(),
            host: String::new(),
            addresses: Vec::new(),
            pins: Vec::new(),
            through: None,
            body: Vec::new(),
            own: false,
        };
        assert_eq!(carry(&request), 3);
        request.own = true;
        assert_eq!(carry(&request), 13, "`Exchanger.OWN` more");
        assert_eq!(reply(-99, Some(vec![])), Reply::Failed(Failure::Refused));
    }

    #[test]
    fn the_catalogue_lines_name_the_shipped_ways_and_only_allowed_pairs() {
        let catalogue = Catalogue::parse(
            include_str!("../../../data/odoh/relays.tsv"),
            include_str!("../../../data/odoh/targets.tsv"),
            include_str!("../../../data/odoh/pairs.tsv"),
            include_str!("../../../data/dns-presets/presets.tsv"),
        );
        let lines = catalogue_lines(&catalogue);
        assert!(lines.lines().any(|l| l == "pair\tnuma\tcloudflare"));
        assert!(lines.lines().any(|l| l == "allowed\tnuma\tcloudflare"));
        assert!(
            !lines.lines().any(|l| l == "allowed\tnuma\tdnscry-pt-fra01"),
            "both in Germany"
        );
        assert!(
            !lines
                .lines()
                .any(|l| l == "allowed\tcrypto-sx-fastly\tcrypto-sx"),
            "one person"
        );
        assert_eq!(
            lines.lines().filter(|l| l.starts_with("preset\t")).count(),
            12
        );
        assert!(lines.lines().all(|l| !l.is_empty()));
    }

    #[test]
    fn a_flow_line_shows_both_names_where_they_differ() {
        let flow = Flow {
            id: 1,
            protocol: datapavan_net::packet::TCP,
            app: SocketAddr::from(([10, 1, 10, 1], 40_000)),
            destination: SocketAddr::from(([93, 184, 216, 34], 443)),
            uid: Some(2_000),
            outcome: Outcome::Opened,
            name: Some("other.example".into()),
            named_by: NamedBy::Tls,
            dns_name: Some("www.example.com".into()),
            came_in: false,
            ech: Ech::Offered,
            dns: DnsUse::None,
            resolver: None,
            network: None,
            via: datapavan_net::Via::Direct,
            proxy: None,
            blocked: None,
        };
        assert_eq!(
            flow_line(&flow),
            "tcp 10.1.10.1:40000 93.184.216.34:443 2000 opened tls ech - - www.example.com other.example"
        );
        let organisation = Flow {
            name: Some("Google LLC".into()),
            named_by: NamedBy::Organisation,
            dns_name: None,
            ech: Ech::Absent,
            network: Some(datapavan_net::Network {
                asn: 15_169,
                kind: NetworkKind::Hosting,
            }),
            ..flow
        };
        assert_eq!(
            flow_line(&organisation),
            "tcp 10.1.10.1:40000 93.184.216.34:443 2000 opened org - - as15169:hosting - Google LLC"
        );
        // W7's check counts the ways flows went, by app, with no destination.
        let tunnelled = Flow {
            via: datapavan_net::Via::Tunnel(3),
            ..organisation.clone()
        };
        let unowned = Flow {
            uid: None,
            via: datapavan_net::Via::Tool,
            ..organisation.clone()
        };
        let proxied = Flow {
            via: datapavan_net::Via::NetworkProxy,
            ..organisation.clone()
        };
        let routes = flow_routes(&[organisation, tunnelled.clone(), tunnelled, unowned, proxied]);
        assert_eq!(
            routes,
            "- tool 1\n2000 direct 1\n2000 network-proxy 1\n2000 tunnel:3 2"
        );
        assert!(!routes.contains("93.184"));
    }

    fn a_chain(port: u16) -> Chain {
        Chain {
            proxy: SocketAddr::from(([127, 0, 0, 1], port)),
            credentials: None,
            tool: 10_200,
            apps: Some(HashSet::from([10_300])),
            udp: true,
            log_destinations: false,
        }
    }

    /// An engine on one end of a datagram pair, with what it is given: the chain set, which the test
    /// notes in `seen`.
    fn started(
        seen: &mut Vec<Option<ChainSetting>>,
        given: (Option<Handover>, Option<ChainSetting>),
    ) -> io::Result<Engine> {
        started_on(UnixDatagram::pair()?.0, seen, given)
    }

    /// The same on `end`, for a test that holds the other one.
    fn started_on(
        end: UnixDatagram,
        seen: &mut Vec<Option<ChainSetting>>,
        (handover, setting): (Option<Handover>, Option<ChainSetting>),
    ) -> io::Result<Engine> {
        seen.push(setting.clone());
        end.set_nonblocking(true)?;
        let config = Config {
            limits: Limits::default(),
            mtu: 1500,
            keep_flows: 0,
            addresses: Addresses::COMMON,
        };
        Engine::start_with(
            OwnedFd::from(end),
            config,
            Arc::new(NoPlatform),
            None,
            (handover, setting),
        )
    }

    /// The port of the proxy of the chain the last engine started with.
    fn port_of(seen: &[Option<ChainSetting>]) -> Option<u16> {
        seen.last()?
            .as_ref()?
            .chain
            .as_ref()
            .map(|chain| chain.proxy.port())
    }

    /// Fourth check of unit 12, minor 1: a chain set while no engine runs, as between `hand_over` and
    /// `start_with` in `nativeStart`, is kept, and the next engine starts with it; one set on a running
    /// engine is the next one's too; and the tunnel's stop forgets it, so that the next run starts with
    /// none, unless a chain is set before its first engine, as the network part now sets it at a start (unit 12b).
    #[test]
    fn a_chain_set_while_no_engine_runs_is_the_next_engines() {
        let _process = process();
        stop_running();
        let mut seen = Vec::new();
        assert!(start_next(None, |given| started(&mut seen, given)));
        assert_eq!(port_of(&seen), None, "a first start with nothing set");
        assert!(
            set_chain(Some(a_chain(10_808))),
            "set on the running engine"
        );

        // As nativeStart does: the engine taken out and handed over, and a chain lands meanwhile.
        let handover = engine().take().map(Engine::hand_over);
        assert!(!set_chain(Some(a_chain(10_809))), "no engine runs");
        assert!(start_next(handover, |given| started(&mut seen, given)));
        assert_eq!(port_of(&seen), Some(10_809));
        let uncached = seen
            .last()
            .and_then(Option::as_ref)
            .is_some_and(|set| set.uncached_answers);
        assert!(uncached, "answers uncached with the chain");

        // A swap with nothing set meanwhile: the chain last set, on the engine that ran.
        let handover = engine().take().map(Engine::hand_over);
        assert!(start_next(handover, |given| started(&mut seen, given)));
        assert_eq!(port_of(&seen), Some(10_809));

        stop_running();
        assert!(start_next(None, |given| started(&mut seen, given)));
        assert_eq!(port_of(&seen), None, "a chain of the run before");

        // Unit 12b: a first start with the chain set before it, as `NetworkVpnService.start` sets it now.
        stop_running();
        assert!(!set_chain(Some(a_chain(10_807))), "no engine runs yet");
        assert!(start_next(None, |given| started(&mut seen, given)));
        assert_eq!(
            port_of(&seen),
            Some(10_807),
            "the chain set before the first start"
        );
        stop_running();
    }

    /// W9, part 3 (the audit's major 3): a clear of the live view asked in the moment of a swap, the engine before
    /// taken out and handed over and the next one not yet in place, waits for the next engine, which `start_next`
    /// clears before it takes its place (the engine's own test holds that a clear forgets what a hand-over carried);
    /// one asked while an engine runs clears it at once and leaves nothing waiting; and the tunnel's stop forgets a
    /// clear that waited, so that no later run's live view is cleared by it.
    #[test]
    fn a_clear_during_a_swap_is_the_next_engines() {
        let _process = process();
        stop_running();
        let mut seen = Vec::new();
        assert!(start_next(None, |given| started(&mut seen, given)));
        clear_running();
        assert!(
            !CLEAR_PENDING.load(Ordering::Relaxed),
            "the running engine cleared at once"
        );

        // The engine before carries counts of every kind, so that the clear's own work shows on the next engine, not
        // only the flag's (W9 parts 3 and 3b's review, the engine's minor 2).
        let handover = engine()
            .take()
            .map(Engine::hand_over)
            .map(|handover| handover.with_counters([7; COUNTERS]));
        clear_running();
        assert!(
            CLEAR_PENDING.load(Ordering::Relaxed),
            "no engine runs: the next one's"
        );
        let mut cleared_before_its_place = None;
        assert!(start_next(handover, |given| {
            let next = started(&mut seen, given);
            cleared_before_its_place = Some(CLEAR_PENDING.load(Ordering::Relaxed));
            next
        }));
        assert_eq!(
            cleared_before_its_place,
            Some(true),
            "pending while the next one starts"
        );
        assert!(
            !CLEAR_PENDING.load(Ordering::Relaxed),
            "taken by the next engine"
        );
        let counters = engine().as_ref().map(Engine::counters);
        assert!(
            counters.is_some_and(|counters| counters[PROXIES_DECLARED..]
                .iter()
                .all(|&count| count == 0)),
            "the kinds' counters carried over the clear: {counters:?}"
        );
        assert!(
            counters.is_some_and(|counters| counters[..PROXIES_DECLARED]
                .iter()
                .all(|&count| count >= 7)),
            "the clear took counters that go on"
        );

        // A clear asked while the tunnel is off, then a stop: nothing waits for the next run.
        stop_running();
        clear_running();
        stop_running();
        assert!(!CLEAR_PENDING.load(Ordering::Relaxed));
    }

    /// The user's pause of "Only Oblivious DoH" goes to the engine that takes over, and is ended at their word also while none
    /// is in place; the tunnel's stop ends it, and so does turning the switch off. Without the switch there is none.
    #[test]
    fn a_pause_of_only_odoh_crosses_a_swap_and_can_be_ended_in_it() {
        let _process = process();
        stop_running();
        let mut seen = Vec::new();
        let sets = |on: &str| {
            let catalogue = Catalogue::parse("", "", "", "");
            set_dns(Some(Arc::new(DnsConfig::read(catalogue, on))));
        };
        let switch = || {
            let status = engine().as_ref().map(Engine::dns_status);
            let status = status.unwrap_or_default();
            let line = status.lines().find_map(|l| l.strip_prefix("only-odoh "));
            line.map(|l| l.split(' ').next().unwrap_or_default().to_owned())
        };
        let mut swap = |between: &dyn Fn()| {
            let handover = engine().take().map(Engine::hand_over);
            between();
            assert!(start_next(handover, |given| started(&mut seen, given)));
        };
        sets("only-odoh 1");
        swap(&|| {});
        assert_eq!(switch().as_deref(), Some("on"));
        assert!(pause_only_odoh(true));
        assert_eq!(switch().as_deref(), Some("paused"));
        // As each set-up of the tunnel does before the next engine.
        swap(&|| sets("only-odoh 1"));
        assert_eq!(switch().as_deref(), Some("paused"));
        swap(&|| assert!(!pause_only_odoh(false)));
        assert_eq!(switch().as_deref(), Some("on"));
        assert!(pause_only_odoh(true) && !pause_only_odoh(false));
        assert_eq!(switch().as_deref(), Some("on"));
        assert!(pause_only_odoh(true));
        // Turned off and on while none is in place, and turned off while one is.
        swap(&|| sets("only-odoh 0"));
        assert_eq!(switch().as_deref(), Some("off"));
        assert!(!pause_only_odoh(true));
        sets("only-odoh 1");
        assert_eq!(switch().as_deref(), Some("on"));
        assert!(pause_only_odoh(true));
        stop_running();
        assert!(!pause_only_odoh(true), "none runs");
        sets("only-odoh 1");
        swap(&|| {});
        assert_eq!(switch().as_deref(), Some("on"));
        stop_running();
    }

    /// The proxy record's unit S2: the network's own proxy set while no engine runs is the next engine's, kept beside a
    /// chain set after it; the same proxy handed again keeps what was learned of it, and none clears it on the engine
    /// that runs, whose state then reads as none.
    #[test]
    fn the_networks_proxy_is_the_next_engines_and_kept_while_the_same() {
        let _process = process();
        stop_running();
        let proxy = || {
            datapavan_net::Beneath::new(
                7,
                &[SocketAddr::from(([192, 0, 2, 8], 3128))],
                "",
                (true, false),
                false,
            )
        };
        let held = || setting().as_ref().and_then(|set| set.beneath.clone());
        set_beneath(proxy());
        let first = held().unwrap_or_else(|| unreachable!("kept while no engine runs"));
        assert!(!set_chain(Some(a_chain(10_808))), "no engine runs");
        let mut seen = Vec::new();
        assert!(start_next(None, |given| started(&mut seen, given)));
        let given = seen
            .last()
            .and_then(Option::as_ref)
            .and_then(|set| set.beneath.clone());
        assert!(
            given.is_some_and(|given| Arc::ptr_eq(&given, &first)),
            "the next engine's, after a chain"
        );
        set_beneath(proxy());
        assert!(
            held().is_some_and(|again| Arc::ptr_eq(&again, &first)),
            "the same proxy"
        );
        let state = engine().as_ref().and_then(Engine::beneath_state);
        assert_eq!(state.map(|state| state.proxy_first), Some(false));
        set_beneath(None);
        assert!(held().is_none());
        assert_eq!(engine().as_ref().and_then(Engine::beneath_state), None);
        stop_running();
    }

    /// ADR 0067, decision 2 (f): the apps whose internet is cut, handed before the tunnel is set up, are the next engine's, kept
    /// beside a chain set after them; a setting handed since reaches the engine that runs; stopping the tunnel forgets it.
    #[test]
    fn a_cut_set_while_no_engine_runs_is_the_next_engines() -> io::Result<()> {
        let _process = process();
        stop_running();
        let read = |text: &str| CutSetting::read(text, std::time::Duration::ZERO);
        let first = read("unnamed 1\nnetwork 1 7\ncut 10300 2 0");
        set_cut(first.clone());
        assert!(!set_chain(Some(a_chain(10_808))), "no engine runs");
        let mut seen = Vec::new();
        let (end, app) = UnixDatagram::pair()?;
        assert!(start_next(None, |given| started_on(end, &mut seen, given)));
        let given = seen.last().and_then(Option::as_ref).map(|s| s.cut.clone());
        assert_eq!(given, Some(first));
        // Nobody's datagram, on mobile data, where the app of the setting handed now is cut.
        set_cut(read("unnamed 1\nnetwork 3 8\ncut 10300 2 0"));
        let from = SocketAddr::from((Addresses::COMMON.tun4, 40_000));
        let to = SocketAddr::from(([127, 0, 0, 1], 9));
        let datagram = datapavan_net::packet::udp(from, to, b"whose").unwrap_or_default();
        app.send(&datagram)?;
        app.set_read_timeout(Some(Duration::from_secs(10)))?;
        let refused = app.recv(&mut [0u8; 256])?;
        assert!(refused > 0);
        let tries = engine().as_ref().map(Engine::cut_tries);
        assert_eq!(tries, Some(vec![(u32::MAX, 0, 1)]));
        let next = read("unnamed 0\nnetwork 3 8\ncut 10301 2 0");
        set_cut(next.clone());
        let ran = engine().take().map(Engine::hand_over);
        assert!(start_next(ran, |(handover, _)| started(
            &mut seen,
            (handover, None)
        )));
        let kept = setting().as_ref().map(|set| set.cut.clone());
        assert_eq!(kept, Some(next));
        stop_running();
        assert!(setting().is_none());
        Ok(())
    }

    /// W7: tunnels set while no engine runs are the next engine's from its first packet, kept beside a chain set
    /// after them; routes and removal reach the engine that runs, and its states name no key.
    #[test]
    fn tunnels_set_while_no_engine_runs_are_the_next_engines() {
        let _process = process();
        stop_running();
        let text = "[Interface]\nPrivateKey = yAnz5TF+lXXJte14tji3zlMNq+hd2rYUIgJBgB3fBmk=\nAddress = 10.77.0.2/32\n\
                    DNS = 10.77.0.1\n[Peer]\nPublicKey = xTIBA5rboUvnH4htodjb6e697QjLERt1NAB4mZqp8Dg=\n\
                    AllowedIPs = 0.0.0.0/0\nEndpoint = 192.0.2.1:51820\n";
        let Ok(config) = WgConfig::parse(text.as_bytes()) else {
            unreachable!("refused")
        };
        let config = Arc::new(config);
        set_tunnels(|tunnels| {
            tunnels.tunnels.push(Configured {
                id: 4,
                config: Arc::clone(&config),
                local_network: false,
            });
            tunnels.routes.insert(10_300, 4);
        });
        set_chain(Some(a_chain(10_808)));
        let mut seen = Vec::new();
        assert!(start_next(None, |given| started(&mut seen, given)));
        let kept = seen.last().and_then(Option::as_ref).map(|s| {
            (
                s.tunnels.tunnels.len(),
                s.tunnels.routes.get(&10_300).copied(),
                s.chain.is_some(),
            )
        });
        assert_eq!(
            kept,
            Some((1, Some(4), true)),
            "the tunnel and the chain, both"
        );
        let states = engine()
            .as_ref()
            .map(Engine::tunnel_states)
            .unwrap_or_default();
        assert_eq!(states.iter().map(|s| s.id).collect::<Vec<_>>(), [4]);
        let line = state_line(&states[0]);
        assert_eq!(line, "4 - - - 0 0 0 0 1 0");
        assert!(!line.contains("192.0.2.1") && !line.contains("yAnz"));
        // `nativeTunnelRemove`: the configuration goes, the route stays, and the tunnel is shown as one
        // whose apps wait for it.
        set_tunnels(|tunnels| tunnels.tunnels.retain(|t| t.id != 4));
        let states = engine()
            .as_ref()
            .map(Engine::tunnel_states)
            .unwrap_or_default();
        assert_eq!(
            states.iter().map(state_line).collect::<Vec<_>>(),
            ["4 - - - 0 0 0 0 0 0"],
            "routed, not configured"
        );
        set_tunnels(|tunnels| tunnels.routes.retain(|_, t| *t != 4));
        let states = engine()
            .as_ref()
            .map(Engine::tunnel_states)
            .unwrap_or_default();
        assert!(states.is_empty(), "removed from the engine that runs");
        stop_running();
        assert!(setting().is_none(), "nothing of the run kept for the next");
    }

    /// The network part's answer for an app it did not name reads as a route, and anything else as none, which refuses.
    #[test]
    fn an_answer_for_an_unnamed_app_reads_strictly() {
        assert_eq!(app_route("direct"), Some(AppRoute::Direct));
        assert_eq!(app_route("tool"), Some(AppRoute::Tool));
        assert_eq!(app_route("tunnel 3"), Some(AppRoute::Tunnel(3)));
        for refused in [
            "",
            "tunnel",
            "tunnel 0",
            "tunnel x",
            "tunnel 3 4",
            "directly",
            "direct now",
        ] {
            assert_eq!(app_route(refused), None, "{refused:?}");
        }
        assert_eq!(
            answer_line(&(10_400, Some(AppRoute::Tunnel(1)))),
            "10400 tunnel:1"
        );
        assert_eq!(answer_line(&(10_401, None)), "10401 refused");
    }

    /// W7, part 2: a new order puts the default first and keeps the rest as they were; a configuration past the
    /// engine's bound is refused with `too-many`, while one in place of a set one is not.
    #[test]
    fn tunnels_are_ordered_and_held_to_the_engines_bound() {
        let _process = process();
        stop_running();
        let text = "[Interface]\nPrivateKey = yAnz5TF+lXXJte14tji3zlMNq+hd2rYUIgJBgB3fBmk=\nAddress = 10.77.0.2/32\n\
                    DNS = 10.77.0.1\n[Peer]\nPublicKey = xTIBA5rboUvnH4htodjb6e697QjLERt1NAB4mZqp8Dg=\n\
                    AllowedIPs = 0.0.0.0/0\nEndpoint = 192.0.2.1:51820\n";
        let Ok(config) = WgConfig::parse(text.as_bytes()) else {
            unreachable!("refused")
        };
        let config = Arc::new(config);
        let ids =
            |tunnels: &TunnelSetting| tunnels.tunnels.iter().map(|t| t.id).collect::<Vec<_>>();
        let mut tunnels = TunnelSetting::default();
        for id in [3, 1, 2, 5] {
            tunnels.tunnels.push(Configured {
                id,
                config: Arc::clone(&config),
                local_network: false,
            });
        }
        order_tunnels(&mut tunnels, &[2]);
        assert_eq!(
            ids(&tunnels),
            [2, 3, 1, 5],
            "the default first, the others kept in order"
        );
        assert_eq!(tunnels.default, Some(2));
        order_tunnels(&mut tunnels, &[5, 9, 1]);
        assert_eq!(ids(&tunnels), [5, 1, 2, 3], "an id not set is passed over");
        order_tunnels(&mut tunnels, &[9, 5]);
        assert_eq!(
            tunnels.default,
            Some(9),
            "but the user's default is kept, set or not"
        );
        assert_eq!(ids(&tunnels), [5, 1, 2, 3]);
        order_tunnels(&mut tunnels, &[]);
        assert_eq!(ids(&tunnels), [5, 1, 2, 3]);
        assert_eq!(tunnels.default, None);
        let one = |id| Configured {
            id,
            config: Arc::clone(&config),
            local_network: true,
        };
        for id in 6..=u32::try_from(MAX_TUNNELS + 5).unwrap_or(13) {
            let room = tunnels.tunnels.len() < MAX_TUNNELS;
            assert_eq!(place_tunnel(&mut tunnels, one(id)), room, "tunnel {id}");
        }
        assert_eq!(tunnels.tunnels.len(), MAX_TUNNELS);
        assert!(
            place_tunnel(&mut tunnels, one(1)),
            "in place of one set, past the bound"
        );
        assert!(tunnels.tunnels.iter().any(|t| t.id == 1 && t.local_network));
        stop_running();
    }

    /// W7 fix round: the import's reading names the apps a configuration came with, and its refusals; the
    /// resolver's answer reads both ways, and nothing else.
    #[test]
    fn a_configurations_apps_and_the_resolvers_answer_read() {
        let text = "[Interface]\nPrivateKey = yAnz5TF+lXXJte14tji3zlMNq+hd2rYUIgJBgB3fBmk=\nAddress = 10.77.0.2/32\n\
                    DNS = 10.77.0.1\nListenPort = 51820\nFwMark = 0x1234\nIncludedApplications = org.example.one, org.example.two\n\
                    [Peer]\nPublicKey = xTIBA5rboUvnH4htodjb6e697QjLERt1NAB4mZqp8Dg=\nAllowedIPs = 0.0.0.0/0\n\
                    Endpoint = 192.0.2.1:51820\n";
        let described = "endpoint 192.0.2.1 51820\naddress 10.77.0.2/32\ndns 10.77.0.1\nallowed 0.0.0.0/0\n\
                         everything 1\npreshared 0\nmtu 1280";
        assert_eq!(
            parse_answer(text.as_bytes()),
            format!("ok\n{described}\nonly org.example.one\nonly org.example.two")
        );
        let except = text.replace("IncludedApplications", "ExcludedApplications");
        assert_eq!(
            parse_answer(except.as_bytes()),
            format!("ok\n{described}\nexcept org.example.one\nexcept org.example.two")
        );
        let plain = text.replace(
            "IncludedApplications = org.example.one, org.example.two\n",
            "",
        );
        assert_eq!(parse_answer(plain.as_bytes()), format!("ok\n{described}"));
        assert!(
            !parse_answer(text.as_bytes()).contains("yAnz"),
            "no key in the description"
        );
        let both = text.replace(
            "ListenPort = 51820\n",
            "ExcludedApplications = org.example.three\n",
        );
        let answer = parse_answer(both.as_bytes());
        assert!(answer.starts_with("refused "), "{answer}");
        assert!(!answer.contains("yAnz"), "no key in a refusal");

        let read = resolution("encrypted 192.0.2.7 2001:db8::7 nonsense");
        assert_eq!(
            read.map(|r| (r.encrypted, r.addresses.len())),
            Some((true, 2))
        );
        assert_eq!(resolution("plain").map(|r| r.encrypted), Some(false));
        assert!(resolution("maybe 192.0.2.7").is_none());
        assert!(resolution("").is_none());
    }

    /// Unit 12b: a tunnel swapped in while no engine runs is refused, and its descriptor closed, so that
    /// nothing holds the new tunnel open behind Kotlin, which starts an engine on its own descriptor of
    /// it instead. With an engine running, one it cannot take, here `/dev/null`, which epoll refuses, is
    /// refused too, once the engine has said so, and the old tunnel stays; a tunnel it can take, it
    /// takes and keeps open, and closes the old one, but not at once (`Limits::old_tunnel_kept`).
    #[test]
    fn a_tunnel_is_swapped_in_only_where_an_engine_takes_it() -> io::Result<()> {
        let _process = process();
        stop_running();
        let (given, peer) = UnixStream::pair()?;
        peer.set_nonblocking(true)?;
        assert!(!swap_tunnel(OwnedFd::from(given)), "no engine runs");
        let read = (&peer).read(&mut [0u8; 1]).map_err(|e| e.kind());
        assert_eq!(read, Ok(0), "the descriptor given is still open");
        assert!(!hold(), "no engine runs");
        let_go();

        let (old, old_peer) = UnixDatagram::pair()?;
        old.set_nonblocking(true)?;
        let kept = Duration::from_millis(500);
        let config = Config {
            limits: Limits {
                old_tunnel_kept: kept,
                ..Limits::default()
            },
            mtu: 1500,
            keep_flows: 0,
            addresses: Addresses::COMMON,
        };
        assert!(start_next(None, |carried| Engine::start_with(
            OwnedFd::from(old),
            config,
            Arc::new(NoPlatform),
            None,
            carried,
        )));
        assert!(hold(), "something is on its way, and no app is there");
        let_go();
        let null = OwnedFd::from(std::fs::File::open("/dev/null")?);
        assert!(!swap_tunnel(null), "the engine took /dev/null");
        assert_eq!(old_peer.send(b"still")?, 5, "the old tunnel is closed");
        let (new, new_peer) = UnixDatagram::pair()?;
        old_peer.set_nonblocking(true)?;
        let asked = Instant::now();
        assert!(swap_tunnel(OwnedFd::from(new)), "the engine took it");
        let sent = old_peer.send(b"after").map_err(|e| e.kind());
        // On a computer so busy that the time is over by now, this says nothing.
        if asked.elapsed() < kept {
            assert_eq!(sent, Ok(5), "the old tunnel went at once");
        }
        while old_peer.send(b"later").map_err(|e| e.kind()) != Err(io::ErrorKind::ConnectionRefused)
        {
            assert!(
                asked.elapsed() < kept + Duration::from_secs(10),
                "the old tunnel is still open"
            );
            std::thread::sleep(Duration::from_millis(50));
        }
        assert_eq!(new_peer.send(b"after")?, 5, "the new tunnel is closed");
        stop_running();
        Ok(())
    }

    /// What the network part hands for the proxies: codes and UIDs that do not fit, and lines that do not parse, are
    /// left out.
    #[test]
    fn the_proxy_setting_keeps_only_what_parses() {
        let setting = proxy_setting(
            &[0, 1, 2, 3, 0],
            &[10_001, 10_002, 10_003, 10_004, -1],
            "203.0.113.5 3128\nProxy.Example.NET 8080\n[2001:db8::1] 80\nno-port\nbad 0\nspace d 1\n",
        );
        assert_eq!(
            setting.messengers,
            vec![
                (Family::Telegram, 10_001),
                (Family::WhatsApp, 10_002),
                (Family::Signal, 10_003)
            ]
        );
        assert_eq!(
            setting.android,
            vec![
                ("203.0.113.5".to_owned(), 3128),
                ("proxy.example.net".to_owned(), 8080),
                ("2001:db8::1".to_owned(), 80),
            ]
        );
        // The chosen apps: application UIDs only, the cut after the filter (unit C, P14); the tools as they fit.
        let mut many: Vec<i32> = (0..600).collect();
        many.extend([10_123, -1, 20_123, 1_010_123]);
        assert_eq!(uids_of(&many, 512, true), vec![10_123, 1_010_123]);
        assert_eq!(
            uids_of(&[10_123, -1, 1_000], 256, false),
            vec![10_123, 1_000]
        );
        let apps: Vec<i32> = (10_000..10_600).collect();
        assert_eq!(uids_of(&apps, 512, true).len(), 512);
    }

    /// A kept flow's proxy, as the dump prints it: no credential, since none is kept.
    #[test]
    fn a_proxy_line_says_the_kind_how_and_what_was_asked() {
        let flow = Flow {
            id: 1,
            protocol: datapavan_net::packet::TCP,
            app: SocketAddr::from(([10, 1, 10, 1], 40_000)),
            destination: SocketAddr::from(([10, 0, 2, 2], 1080)),
            uid: Some(10_123),
            outcome: Outcome::Opened,
            name: Some("inner.example".into()),
            named_by: NamedBy::Tls,
            dns_name: None,
            came_in: false,
            ech: Ech::Absent,
            dns: DnsUse::None,
            resolver: None,
            network: None,
            via: datapavan_net::Via::Direct,
            proxy: Some(Box::new(datapavan_net::Proxied {
                kind: Kind::Socks5,
                setting: false,
                password: true,
                outside_maker: false,
                asked: Some((Asked::Name("inner.example".into()), 443)),
                proxy_name: None,
                organisation: None,
                cover: None,
                left_out: false,
                trackers: Vec::new(),
                local: false,
                unsure: false,
            })),
            blocked: None,
        };
        assert_eq!(
            proxy_line(&flow).as_deref(),
            Some(
                "tcp 10.1.10.1:40000 10.0.2.2:1080 10123 socks5 read p inner.example:443 - - inner.example"
            )
        );
        assert_eq!(
            proxy_line(&Flow {
                proxy: None,
                blocked: None,
                ..flow
            }),
            None
        );
        assert!(Messengers::bundled().clients().count() >= 7);
    }
}
