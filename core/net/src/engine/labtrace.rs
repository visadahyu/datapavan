//! The A40 real-apps lab's burst trace: the `lab-trace` feature, which only the lab's debug build has
//! (android/network/build.gradle.kts refuses it for a release build). Every count of an app's bytes on a logged flow
//! becomes one event of its time, flow, app, direction and bytes, which the network part's debug dump drains to a file
//! for the lab's offline reading of bursts, and of bytes that arrive on one flow and leave on another. No address,
//! name, port or payload is kept: the lab joins each event to its flow's record in the log by the flow's id.
//!
//! **Where it is read.** [`count`] is called first in `FlowBytes::up` and `FlowBytes::down` (`logbook.rs`), the one
//! place every logged flow's bytes pass, TCP's, UDP's and the tunnels' alike, for the app's bytes only, never for a
//! count of the tunnel's packets alone. A stopped trace costs one relaxed atomic load there. A running one reads the
//! time since the phone started ([`Clock::since_boot`], sleep included) and takes one lock, which only a drain
//! contends: every count is made on the engine's thread. Not traced, since no `FlowBytes` counts them: lookups to the
//! tunnel's own DNS address, the flows of lookups that carry Android's resolver, ICMP echoes, flows that never opened.
//!
//! **Times.** A count is stamped where it is counted: TCP's bytes up once written upstream, UDP's datagrams as they
//! are counted, a tunnel's packets in `Later::run`. TCP's bytes down are stamped at their read from upstream, before
//! the write to the app, which a slow app can make wait ([`stamp`], [`At`]); so the events are in the order counted,
//! and a TCP down event can follow a later one of another flow, or land in the drain after the one its time falls in:
//! readers join a session's files, then sort by time. Bytes the blocking gate held, up to `blocks::HOLD`, are stamped
//! at their release and carry the held bit ([`Held`]); a TCP hello read whole is released with the read that
//! completed it, which shares its event and bit, while UDP marks only the datagrams it held. No other wait has the
//! bit: a UDP datagram that waits while its flow opens, or while Android is asked again whose its socket is, and a
//! tunnelled flow's packets that wait the same way, are stamped at their send, after the wait.
//!
//! **Merging and bounds.** A count merges into the newest event only, when it is of the same flow, direction and
//! held bit and comes less than [`MERGE_US`] after that event's first count: an event's end is then within a
//! millisecond of its time, and a stream of counts never chains into one long event. The buffer holds at most its
//! capacity of events, 24 bytes each (6 MiB at [`DEFAULT_CAPACITY`]), allocated when the trace starts; once it is
//! full, new events are dropped and counted, and nothing waits. What is counted is the counts dropped, not events:
//! counts that would have merged into one event are a drop each, so the count bounds the events lost from above. A
//! drain swaps the buffer under the lock and encodes outside it.
//!
//! **Epochs.** Flow ids start again when an engine starts afresh, though not when one hands over to the next: each
//! fresh start while the trace runs moves the epoch on and writes its marker, an event of flow [`MARKER`]. A marker
//! that finds the buffer full is dropped and counted, the epoch moved on all the same; a drain's header has no epoch,
//! so a reader whose markers fall short takes it from the status ([`Status::epoch`]).
//!
//! A drain's file is the lab's format (`scripts/real-apps/FORMAT.md`, section 1): a header of [`HEADER`] bytes, then
//! records of [`RECORD`] bytes, little-endian.

use super::{Clock, SystemClock};
use std::cell::Cell;
use std::marker::PhantomData;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Mutex, MutexGuard, PoisonError};
use std::time::{Duration, SystemTime, UNIX_EPOCH};

/// The buffer's capacity in events when `lab-trace start` names none.
pub const DEFAULT_CAPACITY: u32 = 262_144;

/// The most events a buffer may hold: 24 MiB.
pub const MAX_CAPACITY: u32 = 1_048_576;

/// A count merges into the newest event when it comes less than this many microseconds after the event's first.
pub const MERGE_US: u64 = 1_000;

/// The flow id of an epoch's marker; no flow has it, since ids count from 1.
pub const MARKER: u64 = u64::MAX;

/// The UID of an event whose flow has no app, and of a marker.
pub const NO_UID: u32 = u32::MAX;

/// The bytes of a drain's header.
pub const HEADER: usize = 32;

/// The bytes of a drain's record.
pub const RECORD: usize = 20;

const MAGIC: [u8; 4] = *b"DPLT";
const VERSION: u16 = 1;
/// The header's flag: the trace was still on after the drain.
const STILL_ON: u16 = 1;
/// An event's bits: received by the app, else sent; held by the blocking gate; and the bytes, saturating.
const DOWN: u32 = 1 << 31;
const HELD: u32 = 1 << 30;
const BYTES: u32 = HELD - 1;

/// One event: milliseconds since the trace started, the flow, the app, and the bits ([`DOWN`], [`HELD`], [`BYTES`]).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
struct Event {
    ms: u32,
    uid: u32,
    bits: u32,
    flow: u64,
}

#[derive(Debug)]
struct State {
    events: Vec<Event>,
    capacity: u32,
    /// Events dropped since the last drain.
    dropped: u32,
    epoch: u32,
    /// The trace's start: on the wall clock, in milliseconds since 1970, and since the phone started, in microseconds.
    wall_ms: u64,
    boot_us: u64,
    /// When the newest event's first count came, in microseconds since the phone started.
    newest_us: u64,
    /// Whether the newest event takes no more counts: a marker, an event before a count dropped, or none.
    sealed: bool,
}

impl State {
    const fn new() -> Self {
        Self {
            events: Vec::new(),
            capacity: 0,
            dropped: 0,
            epoch: 0,
            wall_ms: 0,
            boot_us: 0,
            newest_us: 0,
            sealed: true,
        }
    }
}

/// A trace: the process's own is [`TRACE`]; the tests make their own.
#[derive(Debug)]
pub struct Trace {
    on: AtomicBool,
    state: Mutex<State>,
}

/// The process's trace: an engine that hands over to the next keeps it, so that one trace covers both.
pub static TRACE: Trace = Trace::new();

/// The trace's state, as `lab-trace status` prints it.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Status {
    /// Whether it runs.
    pub on: bool,
    /// The events it holds, not drained yet.
    pub fill: u32,
    /// The most it holds; 0 before its first start.
    pub capacity: u32,
    /// The fresh engine starts since it started.
    pub epoch: u32,
}

impl Status {
    /// Its 16 bytes for the network part's Kotlin side: on (0 or 1), fill, capacity and epoch, each a `u32`,
    /// little-endian.
    #[must_use]
    pub fn bytes(self) -> [u8; 16] {
        let mut out = [0; 16];
        for (at, value) in [u32::from(self.on), self.fill, self.capacity, self.epoch]
            .into_iter()
            .enumerate()
        {
            out[at * 4..at * 4 + 4].copy_from_slice(&value.to_le_bytes());
        }
        out
    }
}

impl Default for Trace {
    fn default() -> Self {
        Self::new()
    }
}

impl Trace {
    /// A trace that has never run.
    #[must_use]
    pub const fn new() -> Self {
        Self {
            on: AtomicBool::new(false),
            state: Mutex::new(State::new()),
        }
    }

    fn lock(&self) -> MutexGuard<'_, State> {
        self.state.lock().unwrap_or_else(PoisonError::into_inner)
    }

    /// Starts the trace afresh with room for `capacity` events, from 1 to [`MAX_CAPACITY`], its start `wall_ms` on
    /// the wall clock and `boot` since the phone started: what it held is dropped, and the epoch is 0.
    pub fn start(&self, capacity: u32, wall_ms: u64, boot: Duration) -> Status {
        let capacity = capacity.clamp(1, MAX_CAPACITY);
        let events = Vec::with_capacity(capacity as usize);
        let before = {
            let mut state = self.lock();
            let before = std::mem::replace(
                &mut *state,
                State {
                    events,
                    capacity,
                    wall_ms,
                    boot_us: micros(boot),
                    ..State::new()
                },
            );
            self.on.store(true, Ordering::Relaxed);
            before
        };
        drop(before);
        self.status()
    }

    /// Stops the trace: it counts nothing more, and keeps what it holds for a drain.
    pub fn stop(&self) -> Status {
        {
            let _state = self.lock();
            self.on.store(false, Ordering::Relaxed);
        }
        self.status()
    }

    /// Whether it runs, what it holds and its epoch.
    pub fn status(&self) -> Status {
        let state = self.lock();
        Status {
            on: self.on.load(Ordering::Relaxed),
            fill: u32::try_from(state.events.len()).unwrap_or(u32::MAX),
            capacity: state.capacity,
            epoch: state.epoch,
        }
    }

    /// The events since the last drain, as the lab's file: its header, with the events dropped since the last drain,
    /// then one record each. The buffer is swapped for an empty one under the lock, allocated before it is taken, and
    /// the events are encoded after it is let go.
    pub fn drain(&self) -> Vec<u8> {
        let wanted = {
            let state = self.lock();
            if self.on.load(Ordering::Relaxed) {
                state.capacity as usize
            } else {
                0
            }
        };
        let mut fresh = Vec::with_capacity(wanted);
        let (events, header) = {
            let mut state = self.lock();
            let on = self.on.load(Ordering::Relaxed);
            // Started meanwhile: a count must never make the buffer grow.
            let needed = if on { state.capacity as usize } else { 0 };
            if fresh.capacity() < needed {
                fresh.reserve_exact(needed);
            }
            let events = std::mem::replace(&mut state.events, fresh);
            state.sealed = true;
            let header = Header {
                still_on: on,
                wall_ms: state.wall_ms,
                boot_ms: state.boot_us / 1000,
                dropped: std::mem::take(&mut state.dropped),
            };
            (events, header)
        };
        encode(&header, &events)
    }

    /// A count of `bytes` of the app's, from the hook ([`count`]), with the stamp taken before where there is one.
    #[cold]
    #[inline(never)]
    fn note(&self, clock: &dyn Clock, flow: u64, uid: Option<u32>, down: bool, bytes: usize) {
        let at = AT.get().unwrap_or_else(|| clock.since_boot());
        let mut flags = if down { DOWN } else { 0 };
        if HELD_NOW.get() {
            flags |= HELD;
        }
        self.add(micros(at), flow, uid.unwrap_or(NO_UID), flags, bytes);
    }

    /// Adds a count at `us` microseconds since the phone started: into the newest event where it merges, else as an
    /// event of its own, else, the buffer full, as one dropped.
    fn add(&self, us: u64, flow: u64, uid: u32, flags: u32, bytes: usize) {
        let bytes = u32::try_from(bytes).map_or(BYTES, |bytes| bytes.min(BYTES));
        let mut state = self.lock();
        if !self.on.load(Ordering::Relaxed) {
            return;
        }
        let state = &mut *state;
        if !state.sealed
            && us >= state.newest_us
            && us - state.newest_us < MERGE_US
            && let Some(newest) = state.events.last_mut()
            && newest.flow == flow
            && newest.uid == uid
            && newest.bits & !BYTES == flags
        {
            newest.bits = flags | (newest.bits & BYTES).saturating_add(bytes).min(BYTES);
            return;
        }
        if state.events.len() >= state.capacity as usize {
            state.dropped = state.dropped.saturating_add(1);
            state.sealed = true;
            return;
        }
        state.events.push(Event {
            ms: since(state.boot_us, us),
            uid,
            bits: flags | bytes,
            flow,
        });
        state.newest_us = us;
        state.sealed = false;
    }

    /// An engine started afresh `at` since the phone started: the epoch moves on, and its marker is written, or
    /// counted as dropped when the buffer is full. Nothing merges into a marker.
    fn fresh_start(&self, at: Duration) {
        let mut state = self.lock();
        if !self.on.load(Ordering::Relaxed) {
            return;
        }
        state.epoch = state.epoch.saturating_add(1);
        state.sealed = true;
        if state.events.len() >= state.capacity as usize {
            state.dropped = state.dropped.saturating_add(1);
            return;
        }
        let marker = Event {
            ms: since(state.boot_us, micros(at)),
            uid: NO_UID,
            bits: state.epoch.min(BYTES),
            flow: MARKER,
        };
        state.events.push(marker);
    }
}

/// What a drain's header says besides the count of its records.
struct Header {
    still_on: bool,
    wall_ms: u64,
    boot_ms: u64,
    dropped: u32,
}

fn encode(header: &Header, events: &[Event]) -> Vec<u8> {
    let mut out = Vec::with_capacity(HEADER + RECORD * events.len());
    out.extend_from_slice(&MAGIC);
    out.extend_from_slice(&VERSION.to_le_bytes());
    out.extend_from_slice(&(if header.still_on { STILL_ON } else { 0 }).to_le_bytes());
    out.extend_from_slice(&header.wall_ms.to_le_bytes());
    out.extend_from_slice(&header.boot_ms.to_le_bytes());
    out.extend_from_slice(&header.dropped.to_le_bytes());
    out.extend_from_slice(
        &u32::try_from(events.len())
            .unwrap_or(u32::MAX)
            .to_le_bytes(),
    );
    for event in events {
        out.extend_from_slice(&event.ms.to_le_bytes());
        out.extend_from_slice(&event.flow.to_le_bytes());
        out.extend_from_slice(&event.uid.to_le_bytes());
        out.extend_from_slice(&event.bits.to_le_bytes());
    }
    out
}

/// Microseconds in `at`, saturating: a clock that could not be read gives the longest time there is.
fn micros(at: Duration) -> u64 {
    u64::try_from(at.as_micros()).unwrap_or(u64::MAX)
}

/// Whole milliseconds from `start` to `us`, both in microseconds since the phone started, saturating at both ends.
fn since(start: u64, us: u64) -> u32 {
    u32::try_from(us.saturating_sub(start) / 1000).unwrap_or(u32::MAX)
}

thread_local! {
    /// The stamp of the counts made now on this thread, taken before them ([`At`]).
    static AT: Cell<Option<Duration>> = const { Cell::new(None) };
    /// Whether the counts made now on this thread are of bytes the blocking gate held ([`Held`]).
    static HELD_NOW: Cell<bool> = const { Cell::new(false) };
}

/// Whether the counts made now on this thread are of bytes the blocking gate held: the packet trace's too
/// ([`super::packettrace`]).
pub(super) fn held() -> bool {
    HELD_NOW.get()
}

/// The hook of `FlowBytes::up` (`down` false) and `FlowBytes::down` (`down` true): `bytes` of the app's on the flow
/// `flow` of the app `uid`. Nothing unless the trace runs, and nothing for no bytes, as a count of the tunnel's
/// packets alone.
#[inline]
pub(super) fn count(clock: &dyn Clock, flow: u64, uid: Option<u32>, down: bool, bytes: usize) {
    if TRACE.on.load(Ordering::Relaxed) && bytes > 0 {
        TRACE.note(clock, flow, uid, down, bytes);
    }
}

/// An engine starts afresh (`Engine::start_with` with nothing handed over): its flow ids start again.
pub(super) fn fresh_start(clock: &dyn Clock) {
    if TRACE.on.load(Ordering::Relaxed) {
        TRACE.fresh_start(clock.since_boot());
    }
}

/// The stamp of a TCP read from upstream, for its count once the app has the bytes ([`At`]): the time since the phone
/// started while the trace runs, none while it does not.
#[inline]
pub(super) fn stamp(clock: &dyn Clock) -> Option<Duration> {
    TRACE.on.load(Ordering::Relaxed).then(|| clock.since_boot())
}

/// While it lives, the counts made on this thread are stamped with the time it was given, where it was given one. It
/// is made just before a count and dropped after it, with no wait between: the engine's other tasks run on its
/// thread only at a wait, so no count of theirs comes between. It is not `Send`, so that a wait under it does not
/// compile: the relay is spawned with `tokio::spawn`, which takes only a `Send` future.
#[must_use]
pub(super) struct At {
    /// Whether it set a stamp, and the stamp it put back when dropped.
    set: bool,
    before: Option<Duration>,
    /// Not `Send`.
    thread: PhantomData<*const ()>,
}

impl At {
    /// Counts stamped `at` from now on, until dropped; nothing changes for none, as while the trace is stopped.
    pub(super) fn set(at: Option<Duration>) -> Self {
        match at {
            Some(at) => Self {
                set: true,
                before: AT.replace(Some(at)),
                thread: PhantomData,
            },
            None => Self {
                set: false,
                before: None,
                thread: PhantomData,
            },
        }
    }
}

impl Drop for At {
    fn drop(&mut self) {
        if self.set {
            AT.set(self.before);
        }
    }
}

/// While it lives, the counts made on this thread are of bytes the blocking gate held and released, as [`At`] is
/// made and dropped around a count; nor is it `Send`.
#[must_use]
pub(super) struct Held(Option<bool>, PhantomData<*const ()>);

impl Held {
    /// The counts until dropped are of held bytes.
    pub(super) fn now() -> Self {
        Self::when(true)
    }

    /// The counts until dropped are of held bytes where `held`; nothing changes otherwise.
    pub(super) fn when(held: bool) -> Self {
        Self(held.then(|| HELD_NOW.replace(true)), PhantomData)
    }
}

impl Drop for Held {
    fn drop(&mut self) {
        if let Some(before) = self.0 {
            HELD_NOW.set(before);
        }
    }
}

/// The wall clock now, `CLOCK_REALTIME`, in milliseconds since 1970; 0 before.
fn wall_now() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map_or(0, |d| u64::try_from(d.as_millis()).unwrap_or(u64::MAX))
}

/// `lab-trace start`: the process's trace started afresh now, by the phone's clocks, with room for `capacity` events.
pub fn start(capacity: u32) -> Status {
    TRACE.start(capacity, wall_now(), SystemClock.since_boot())
}

/// `lab-trace stop`.
pub fn stop() -> Status {
    TRACE.stop()
}

/// `lab-trace status`.
pub fn status() -> Status {
    TRACE.status()
}

/// What the product's own rule stated of the apps that kept a connection open (`standing`), a line for each reading of it, for
/// lab/own-connection/check.py, and of those that kept sending (`sending`), lines of another word beside them: written by the engine itself, since a question over the dump would lift Android's freezer.
static KEPT: Mutex<String> = Mutex::new(String::new());

/// The most bytes of it: some days of the lab's apps. Past it nothing more is written, and the check finds no last reading.
const KEPT_MOST: usize = 1 << 20;

/// One reading's lines.
pub(super) fn keeps(lines: &str) {
    let mut kept = KEPT.lock().unwrap_or_else(PoisonError::into_inner);
    if kept.len() + lines.len() <= KEPT_MOST {
        kept.push_str(lines);
    }
}

/// `lab-kept`: every line since the process started.
pub fn kept() -> Vec<u8> {
    KEPT.lock()
        .unwrap_or_else(PoisonError::into_inner)
        .as_bytes()
        .to_vec()
}

/// `lab-trace drain`: the file of the events since the last drain.
pub fn drain() -> Vec<u8> {
    TRACE.drain()
}

#[cfg(test)]
mod tests {
    use super::super::Shared;
    use super::super::activity::tests::UID;
    use super::super::logbook::FlowBytes;
    use super::*;
    use std::io;
    use std::sync::Arc;
    use tokio::io::{AsyncReadExt, AsyncWriteExt};
    use tokio::net::{TcpListener, TcpStream};

    /// The tests that run the process's trace ([`TRACE`]), one at a time: each starts it and stops it.
    static PROCESS: tokio::sync::Mutex<()> = tokio::sync::Mutex::const_new(());

    /// The trace's start in the tests: an hour after the phone started.
    const BOOT: Duration = Duration::from_secs(3_600);
    const START_US: u64 = 3_600_000_000;

    fn started(capacity: u32) -> Trace {
        let trace = Trace::new();
        trace.start(capacity, 1_794_873_600_000, BOOT);
        trace
    }

    /// The records of a drain, as (ms, flow, uid, bits), after its header is checked.
    fn records(file: &[u8]) -> Vec<(u32, u64, u32, u32)> {
        assert_eq!(&file[..4], b"DPLT");
        let count = u32::from_le_bytes([file[28], file[29], file[30], file[31]]) as usize;
        assert_eq!(file.len(), HEADER + RECORD * count);
        file[HEADER..]
            .as_chunks::<RECORD>()
            .0
            .iter()
            .map(|r| {
                let u32_at =
                    |at: usize| u32::from_le_bytes([r[at], r[at + 1], r[at + 2], r[at + 3]]);
                let mut flow = [0; 8];
                flow.copy_from_slice(&r[4..12]);
                (u32_at(0), u64::from_le_bytes(flow), u32_at(12), u32_at(16))
            })
            .collect()
    }

    fn dropped(file: &[u8]) -> u32 {
        u32::from_le_bytes([file[24], file[25], file[26], file[27]])
    }

    /// A count merges into the newest event within 1,000 µs of that event's first count, never after, and a stream
    /// of counts closer than that does not chain into one event (audit A3).
    #[test]
    fn merges_within_a_millisecond_of_the_first_count_and_never_chains() {
        let trace = started(64);
        trace.add(START_US, 7, 10_001, 0, 100);
        trace.add(START_US + 500, 7, 10_001, 0, 10);
        trace.add(START_US + 999, 7, 10_001, 0, 1);
        trace.add(START_US + 1_000, 7, 10_001, 0, 2);
        // Every 900 µs: each call is within a millisecond of the one before, not of the event's first.
        for at in 1..=4 {
            trace.add(START_US + 1_000 + at * 900, 7, 10_001, 0, 3);
        }
        assert_eq!(
            records(&trace.drain()),
            vec![
                (0, 7, 10_001, 111),
                (1, 7, 10_001, 5),
                (2, 7, 10_001, 6),
                (4, 7, 10_001, 3),
            ]
        );
        // Another flow, the other direction or the held bit between two counts: no merge.
        trace.add(START_US + 10_000, 7, 10_001, 0, 1);
        trace.add(START_US + 10_100, 8, 10_001, 0, 1);
        trace.add(START_US + 10_200, 7, 10_001, 0, 1);
        trace.add(START_US + 10_300, 7, 10_001, DOWN, 1);
        trace.add(START_US + 10_400, 7, 10_001, DOWN | HELD, 1);
        trace.add(START_US + 10_500, 7, 10_001, DOWN | HELD, 1);
        assert_eq!(
            records(&trace.drain()),
            vec![
                (10, 7, 10_001, 1),
                (10, 8, 10_001, 1),
                (10, 7, 10_001, 1),
                (10, 7, 10_001, DOWN | 1),
                (10, 7, 10_001, DOWN | HELD | 2),
            ]
        );
        // A drain ends the newest event: nothing merges across it.
        trace.add(START_US + 20_000, 7, 10_001, 0, 1);
        let _ = trace.drain();
        trace.add(START_US + 20_100, 7, 10_001, 0, 1);
        assert_eq!(records(&trace.drain()), vec![(20, 7, 10_001, 1)]);
        // A count stamped before the event's first count is not after it: no merge.
        trace.add(START_US + 30_500, 7, 10_001, DOWN, 1);
        trace.add(START_US + 30_400, 7, 10_001, DOWN, 1);
        assert_eq!(
            records(&trace.drain()),
            vec![(30, 7, 10_001, DOWN | 1), (30, 7, 10_001, DOWN | 1)]
        );
    }

    /// The bytes saturate at 30 bits, alone and merged.
    #[test]
    fn the_bytes_saturate() {
        let trace = started(4);
        trace.add(START_US, 1, 1, 0, usize::MAX);
        trace.add(START_US + 2_000, 2, 1, DOWN, (1 << 30) - 2);
        trace.add(START_US + 2_001, 2, 1, DOWN, 5);
        assert_eq!(
            records(&trace.drain()),
            vec![(0, 1, 1, BYTES), (2, 2, 1, DOWN | BYTES)]
        );
    }

    /// The buffer holds its capacity: beyond it events are dropped and counted until the next drain, which gives the
    /// count and starts it again, and nothing merges into the event before a drop.
    #[test]
    fn the_buffer_is_bounded_and_counts_what_it_drops() {
        let trace = started(3);
        for flow in 1..=5 {
            trace.add(START_US + flow * 2_000, flow, 1, 0, 10);
        }
        trace.add(START_US + 6_100, 3, 1, 0, 10);
        assert_eq!(trace.status().fill, 3);
        let file = trace.drain();
        assert_eq!((records(&file).len(), dropped(&file)), (3, 3));
        assert_eq!(records(&file)[2], (6, 3, 1, 10));
        let file = trace.drain();
        assert_eq!((records(&file).len(), dropped(&file)), (0, 0));
        // The buffer swapped in at a drain holds the capacity too.
        for flow in 1..=4 {
            trace.add(START_US + 100_000 + flow * 2_000, flow, 1, 0, 1);
        }
        let file = trace.drain();
        assert_eq!((records(&file).len(), dropped(&file)), (3, 1));
    }

    /// A drain's file, byte for byte, as `scripts/real-apps/FORMAT.md` writes it: a 32-byte header, then 20-byte
    /// records, little-endian; the flag says whether the trace was still on.
    #[test]
    fn a_drain_writes_the_labs_format_exactly() {
        let trace = started(8);
        trace.add(START_US + 1_500, 0x0102_0304_0506_0708, 10_123, 0, 0x1234);
        trace.add(START_US + 70_250, 9, NO_UID, DOWN | HELD, 1);
        let mut expected = Vec::new();
        expected.extend_from_slice(b"DPLT");
        expected.extend_from_slice(&[1, 0, 1, 0]);
        expected.extend_from_slice(&1_794_873_600_000_u64.to_le_bytes());
        expected.extend_from_slice(&3_600_000_u64.to_le_bytes());
        expected.extend_from_slice(&[0, 0, 0, 0, 2, 0, 0, 0]);
        expected.extend_from_slice(&[1, 0, 0, 0]);
        expected.extend_from_slice(&[8, 7, 6, 5, 4, 3, 2, 1]);
        expected.extend_from_slice(&[0x8b, 0x27, 0, 0]);
        expected.extend_from_slice(&[0x34, 0x12, 0, 0]);
        expected.extend_from_slice(&[70, 0, 0, 0]);
        expected.extend_from_slice(&[9, 0, 0, 0, 0, 0, 0, 0]);
        expected.extend_from_slice(&[0xff; 4]);
        expected.extend_from_slice(&[1, 0, 0, 0xc0]);
        assert_eq!(trace.drain(), expected);
        trace.stop();
        let mut empty = expected[..HEADER].to_vec();
        empty[6] = 0;
        empty[28] = 0;
        assert_eq!(trace.drain(), empty);
    }

    /// Start clears and sets the capacity within its bounds, stop keeps the events for a drain and counts nothing
    /// more, and the status says so; a drain before any start is an empty file.
    #[test]
    fn start_stop_and_status() {
        let trace = Trace::new();
        let off = Status {
            on: false,
            fill: 0,
            capacity: 0,
            epoch: 0,
        };
        assert_eq!(trace.status(), off);
        assert_eq!(records(&trace.drain()), vec![]);
        trace.add(START_US, 1, 1, 0, 1);
        assert_eq!(trace.status(), off, "nothing counted before a start");
        assert_eq!(trace.start(0, 0, BOOT).capacity, 1);
        assert_eq!(trace.start(u32::MAX, 0, BOOT).capacity, MAX_CAPACITY);
        let on = trace.start(DEFAULT_CAPACITY, 0, BOOT);
        assert_eq!(
            on,
            Status {
                on: true,
                fill: 0,
                capacity: DEFAULT_CAPACITY,
                epoch: 0
            }
        );
        trace.add(START_US, 1, 1, 0, 1);
        trace.fresh_start(BOOT);
        let stopped = trace.stop();
        assert_eq!((stopped.on, stopped.fill, stopped.epoch), (false, 2, 1));
        trace.add(START_US + 5_000, 2, 1, 0, 1);
        trace.fresh_start(BOOT);
        assert_eq!(trace.status(), stopped, "nothing counted after a stop");
        assert_eq!(records(&trace.drain()).len(), 2);
        trace.add(START_US, 1, 1, 0, 1);
        let again = trace.start(16, 0, BOOT);
        assert_eq!((again.fill, again.epoch), (0, 0), "a start clears");
        assert_eq!(
            Status {
                on: true,
                fill: 2,
                capacity: 0x0102_0304,
                epoch: 0xffff_ffff
            }
            .bytes(),
            [1, 0, 0, 0, 2, 0, 0, 0, 4, 3, 2, 1, 0xff, 0xff, 0xff, 0xff]
        );
    }

    /// Each fresh start writes its epoch's marker, into which nothing merges; a full buffer counts it as dropped,
    /// and the epoch moves on all the same.
    #[test]
    fn a_fresh_start_writes_its_epochs_marker() {
        let trace = started(4);
        trace.add(START_US + 1_000, 5, 1, 0, 1);
        trace.fresh_start(BOOT + Duration::from_micros(1_200));
        trace.add(START_US + 1_300, 5, 1, 0, 1);
        trace.fresh_start(BOOT + Duration::from_millis(9));
        assert_eq!(
            records(&trace.drain()),
            vec![
                (1, 5, 1, 1),
                (1, MARKER, NO_UID, 1),
                (1, 5, 1, 1),
                (9, MARKER, NO_UID, 2)
            ]
        );
        for flow in 0..4 {
            trace.add(START_US + 20_000 + flow * 2_000, flow, 1, 0, 1);
        }
        trace.fresh_start(BOOT + Duration::from_millis(40));
        let file = trace.drain();
        assert_eq!((records(&file).len(), dropped(&file)), (4, 1));
        assert_eq!(trace.status().epoch, 3);
    }

    /// The hook as `FlowBytes` calls it, on the process's trace: the app's bytes only, never a count of the tunnel's
    /// packets alone; the flow's id and app; held bytes with their bit, and a TCP read's stamp in place of the count's
    /// time. Other tests' flows may count meanwhile: only this test's flow is read.
    #[test]
    fn the_hook_in_flow_bytes_counts_the_apps_bytes() {
        const FLOW: u64 = 0xDA7A_0000_0000_0001;
        let _process = PROCESS.blocking_lock();
        let shared = super::super::tests::shared();
        let bytes = super::super::activity::tests::open(&shared, FLOW);
        let uid = super::super::activity::tests::UID;
        assert!(!TRACE.status().on);
        bytes.up(&shared, 100, 140);
        let begun = start(MAX_CAPACITY);
        assert!(begun.on);
        bytes.up(&shared, 0, 52);
        bytes.up(&shared, 100, 140);
        bytes.down(&shared, 50, 90);
        {
            let _held = Held::now();
            bytes.up(&shared, 10, 0);
        }
        let read = stamp(&SystemClock);
        std::thread::sleep(Duration::from_millis(30));
        {
            let _at = At::set(read);
            bytes.down(&shared, 7, 0);
        }
        bytes.down(&shared, 1, 0);
        // A flow opened and counted inside the trace: its events add up to what it counted (audit K-2).
        let inside = super::super::activity::tests::open(&shared, FLOW + 1);
        for n in [1_200, 0, 1_500, 3] {
            inside.up(&shared, n, n + 40);
            inside.down(&shared, n / 3, n + 52);
        }
        stop();
        bytes.up(&shared, 100, 140);
        inside.up(&shared, 9, 49);
        let file = drain();
        let mut sums = [0_u64; 2];
        for r in records(&file).iter().filter(|r| r.1 == FLOW + 1) {
            sums[usize::from(r.3 & DOWN != 0)] += u64::from(r.3 & BYTES);
        }
        let counted = inside.now();
        assert_eq!(sums, [counted[0] - 9, counted[1]]);
        let ours: Vec<_> = records(&file).into_iter().filter(|r| r.1 == FLOW).collect();
        let shape: Vec<_> = ours.iter().map(|r| (r.2, r.3)).collect();
        assert_eq!(
            shape,
            vec![
                (uid, 100),
                (uid, DOWN + 50),
                (uid, HELD + 10),
                (uid, DOWN | 7),
                (uid, DOWN | 1)
            ]
        );
        assert!(
            ours[4].0 >= ours[3].0 + 30,
            "the stamp is the read's: {ours:?}"
        );
        assert_eq!(&file[6..8], &[0, 0], "stopped");
    }

    /// The guards cannot be held across a wait in a spawned task (review m2): neither is `Send`. Checked as it
    /// compiles: were either `Send`, both impls would apply, and the trait's parameter could not be inferred.
    #[test]
    fn the_guards_are_not_send() {
        trait AmbiguousIfSend<A> {
            fn some_item() {}
        }
        impl<T: ?Sized> AmbiguousIfSend<()> for T {}
        impl<T: ?Sized + Send> AmbiguousIfSend<u8> for T {}
        let _ = <At as AmbiguousIfSend<_>>::some_item;
        let _ = <Held as AmbiguousIfSend<_>>::some_item;
    }

    /// A TCP connection the relay carries for the tests of its hooks: the app's end, the server's, the flow's bytes,
    /// and the relay's task.
    struct Relayed {
        app: TcpStream,
        server: TcpStream,
        bytes: Arc<FlowBytes>,
        _task: tokio::task::JoinHandle<Option<usize>>,
    }

    /// A connection of the flow `id` of the app [`UID`], relayed as `tcp::accept` relays it, between two pairs of
    /// loopback sockets.
    async fn relayed(shared: &Arc<Shared>, id: u64) -> io::Result<Relayed> {
        let pair = || async {
            let listener = TcpListener::bind((std::net::Ipv4Addr::LOCALHOST, 0)).await?;
            let near = TcpStream::connect(listener.local_addr()?).await?;
            let (far, _) = listener.accept().await?;
            io::Result::Ok((near, far))
        };
        let (app, app_end) = pair().await?;
        let (upstream, server) = pair().await?;
        let destination = server.local_addr()?;
        let bytes = super::super::activity::tests::open(shared, id);
        let upstream = super::super::tcp::Upstream {
            stream: upstream,
            opened: super::super::Opened {
                id,
                port: destination.port(),
                destination,
                sniffs: false,
                dns: super::super::DnsUse::None,
                uid: Some(UID),
                dns_held_until: Duration::ZERO,
            },
            bytes: Some(Arc::clone(&bytes)),
        };
        let task = super::super::tcp::spawn_relay(app_end, upstream, shared);
        Ok(Relayed {
            app,
            server,
            bytes,
            _task: task,
        })
    }

    /// Reads `n` bytes, within five seconds.
    async fn read_n(stream: &mut TcpStream, n: usize) -> io::Result<Vec<u8>> {
        let mut got = vec![0; n];
        tokio::time::timeout(Duration::from_secs(5), stream.read_exact(&mut got)).await??;
        Ok(got)
    }

    /// The events of `flow` in a drain, as (uid, bits).
    fn of_flow(file: &[u8], flow: u64) -> Vec<(u32, u32)> {
        records(file)
            .into_iter()
            .filter(|r| r.1 == flow)
            .map(|r| (r.2, r.3))
            .collect()
    }

    /// The TCP relay's bytes that the blocking gate held carry the held bit at each of the gate's releases (review
    /// m8): a hello read whole, whose event holds the read that completed it too; a hold that ran out
    /// (`blocks::HOLD`); and an app that closed its side while held. Bytes after a release do not.
    #[tokio::test(flavor = "current_thread")]
    async fn the_tcp_relays_held_bytes_carry_the_held_bit() -> io::Result<()> {
        const FLOW: u64 = 0xDA7A_0000_0000_0010;
        let _process = PROCESS.lock().await;
        let shared = Arc::new(super::super::tests::shared());
        shared.set_blocking(super::super::BlockSetting {
            on: true,
            table: Some(Arc::new(crate::blocking::tests::table(&[(
                "tracker.example",
                "block",
            )]))),
            covered: vec![UID],
            ..super::super::BlockSetting::default()
        });
        let hello = crate::tls::tests::hello("allowed.example", 16 * 1024);
        let (first, second) = hello.split_at(hello.len() / 2);
        assert!(start(MAX_CAPACITY).on);
        // Held until the hello is whole, then released with the read that completed it.
        let mut whole = relayed(&shared, FLOW).await?;
        whole.app.write_all(first).await?;
        tokio::time::sleep(Duration::from_millis(50)).await;
        whole.app.write_all(second).await?;
        assert_eq!(read_n(&mut whole.server, hello.len()).await?, hello);
        whole.app.write_all(b"after").await?;
        assert_eq!(read_n(&mut whole.server, 5).await?, b"after");
        // Held until the hold ran out.
        let mut ran_out = relayed(&shared, FLOW + 1).await?;
        ran_out.app.write_all(first).await?;
        assert_eq!(read_n(&mut ran_out.server, first.len()).await?, first);
        // Held when the app closed its side.
        let mut closed = relayed(&shared, FLOW + 2).await?;
        closed.app.write_all(first).await?;
        tokio::time::sleep(Duration::from_millis(50)).await;
        closed.app.shutdown().await?;
        assert_eq!(read_n(&mut closed.server, first.len()).await?, first);
        stop();
        let file = drain();
        assert_eq!(dropped(&file), 0);
        let length = |b: &[u8]| u32::try_from(b.len()).unwrap_or(u32::MAX);
        assert_eq!(
            of_flow(&file, FLOW),
            vec![(UID, HELD | length(&hello)), (UID, 5)]
        );
        assert_eq!(of_flow(&file, FLOW + 1), vec![(UID, HELD | length(first))]);
        assert_eq!(of_flow(&file, FLOW + 2), vec![(UID, HELD | length(first))]);
        Ok(())
    }

    /// A TCP read from upstream is stamped at its read, and counted once the app has the bytes (review m8): with
    /// the app's window full and the app paused, the read the relay made before the pause is counted after it,
    /// with a time before it. Without the stamp, the events before the pause would add up to what was counted
    /// before it, no more.
    #[tokio::test(flavor = "current_thread")]
    async fn a_tcp_read_keeps_its_time_while_the_app_is_slow() -> io::Result<()> {
        const FLOW: u64 = 0xDA7A_0000_0000_0020;
        const TOTAL: usize = 32 << 20;
        let _process = PROCESS.lock().await;
        let shared = Arc::new(super::super::tests::shared());
        assert!(start(MAX_CAPACITY).on);
        let Relayed {
            mut app,
            mut server,
            bytes,
            ..
        } = relayed(&shared, FLOW).await?;
        // A small window: the relay's writes to the app wait after a few megabytes at most.
        nix::sys::socket::setsockopt(&app, nix::sys::socket::sockopt::RcvBuf, &65_536)?;
        let _sending = tokio::spawn(async move {
            let chunk = vec![0x5a_u8; 1 << 20];
            for _ in 0..TOTAL >> 20 {
                if server.write_all(&chunk).await.is_err() {
                    break;
                }
            }
            server
        });
        tokio::time::sleep(Duration::from_millis(200)).await;
        let paused = SystemClock.since_boot();
        let before = bytes.now()[1];
        let mut buffer = vec![0; 1 << 16];
        let mut read = 0;
        while read < TOTAL {
            let n = tokio::time::timeout(Duration::from_secs(10), app.read(&mut buffer)).await??;
            assert!(n > 0, "the relay closed after {read} bytes");
            read += n;
        }
        stop();
        let file = drain();
        assert_eq!(dropped(&file), 0);
        let paused_ms = since(TRACE.lock().boot_us, micros(paused));
        let down: Vec<_> = records(&file)
            .into_iter()
            .filter(|r| r.1 == FLOW && r.3 & DOWN != 0)
            .map(|r| (r.0, u64::from(r.3 & BYTES)))
            .collect();
        let total = u64::try_from(TOTAL).unwrap_or(u64::MAX);
        assert_eq!(
            down.iter().map(|d| d.1).sum::<u64>(),
            total,
            "counted whole"
        );
        assert_eq!(bytes.now()[1], total);
        assert!(before < total, "the app's window held the relay");
        let stamped_before: u64 = down.iter().filter(|d| d.0 < paused_ms).map(|d| d.1).sum();
        assert!(
            stamped_before > before,
            "{stamped_before} bytes stamped before the pause, {before} counted before it"
        );
        Ok(())
    }

    /// The table a debug build's `blocking-force` makes of the fixture, which the network part's Kotlin test checks it
    /// makes byte for byte (`LabForceTest`), reads in the engine as in Kotlin: the `keep` and the `code` row forced
    /// to `block`, the other rows as they were (audit B1).
    #[test]
    fn the_forced_table_reads_in_the_engine() {
        use crate::blocking::{Grade, Table};
        let table = Table::parse(include_str!("../../testdata/lab-force/table.tsv"));
        let forced = Table::parse(include_str!("../../testdata/lab-force/forced.tsv"));
        let (Ok(table), Ok(forced)) = (table, forced) else {
            unreachable!("both tables read")
        };
        let blocks = |t: &Table| {
            t.entries()
                .iter()
                .filter(|e| e.grade == Grade::Block)
                .count()
        };
        assert_eq!(blocks(&forced), blocks(&table) + 2);
        let grades = |t: &Table| {
            t.entries()
                .iter()
                .map(|e| (e.host.clone(), e.grade))
                .collect::<Vec<_>>()
        };
        let (before, after) = (grades(&table), grades(&forced));
        assert_eq!(before.len(), after.len());
        for ((host, was), (same, now)) in before.iter().zip(&after) {
            assert_eq!(host, same);
            let expected = if host == "config.lab.example" || host == "graph.lab.example" {
                Grade::Block
            } else {
                *was
            };
            assert_eq!(*now, expected, "{host}");
        }
        assert!(before.iter().any(|(_, g)| *g == Grade::Keep));
        assert!(before.iter().any(|(_, g)| *g == Grade::Code));
    }
}
