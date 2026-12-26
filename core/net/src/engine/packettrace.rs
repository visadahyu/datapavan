//! The shapes lab's packet trace, beside the burst trace ([`super::labtrace`]) and under the same `lab-trace` feature,
//! which only the lab's debug build has (android/network/build.gradle.kts refuses it for a release build). Each packet
//! the engine counts on a logged flow of the apps a start names becomes one record: when, on which flow, of which app, its
//! payload's and its whole bytes, its direction and protocol. From these the lab makes, on a computer, the packets per
//! second ADR 0061 (decision 1) will have the engine count. No address, name, port or payload is kept. The sizes of
//! packets that carry speech can tell what was said, so a trace never leaves the lab.
//!
//! **Whose.** The lab's apps alone. A start names them by their UIDs, [`MAX_UIDS`] at most, and is refused without one: on
//! a phone that holds other apps, a record of each packet would say which they are and what they do. A packet of an app not
//! named, or of none Android named, leaves no record; the status tells how many there were, as one number.
//!
//! **Where it is read.** `FlowBytes::packet` (`logbook.rs`), the one place each packet is counted, whatever its path:
//! UDP's, directly or through the user's tool, a tunnel's, and TCP's as it crosses the tunnel. `FlowBytes::up` and
//! `FlowBytes::down` call it, and a count that holds no IP bytes, as of a relay's read, is no packet. So a trace holds
//! what the engine counted IP bytes of, each count once, and its IP bytes add up to the engine's own. TCP's payload is
//! counted by the relay, read by read, so the length of each packet's own comes from its header, as [`Segment`] gives it
//! for the count made while it lives; an ICMP error is known by [`IcmpError`]. A stopped trace costs an atomic load at each
//! count, and at a direct TCP packet's the reading of its header besides.
//!
//! **What one packet is.** What the engine counts at once, which is not always one IP packet of the tunnel. A datagram
//! that crossed it in fragments, or that a tunnel's peer sent so, is put together before it is counted: it is one record,
//! of its whole length, without the later fragments' own headers.
//!
//! **What it holds of time.** The wall clock is the reading the count itself was made by (`Shared::log_now`), which the
//! engine's seconds go by; beside it the time since the phone started ([`Clock::since_boot`], sleep included), less the
//! trace's start. Both are of the count, not of the packet's arrival: a UDP datagram is counted once sent, so one that
//! waited, while its flow opened or while Android was asked again whose its socket is, has the time it left at; and a
//! TCP connection's first SYN is counted once its server accepted. Only the datagrams tracker blocking held have the
//! held bit, as in the burst trace.
//!
//! **Not in it,** since no `FlowBytes` counts them: lookups to the tunnel's own DNS address, which the log counts by app,
//! and the flows of lookups that carry Android's resolver; ICMP echoes; flows that never opened; a SYN sent again while
//! its server has not answered, which goes no further; a datagram that did not leave on the direct path or through the
//! tool, as for a full socket; and what the engine answers an app itself: its resets, its "unreachable" and "too big",
//! and the packets they refuse. An ICMP error about a UDP flow's datagram is in it, with no payload, where it came on the
//! direct path; one that came through a `WireGuard` tunnel is not. **In it though lost:** what an app sends into a
//! `WireGuard` tunnel, counted as it is handed over, whether the tunnel then sent, kept or dropped it.
//!
//! **Bounds.** The buffer is the file: its header's room, then a record of [`RECORD`] bytes a packet, allocated when the
//! trace starts, 9 MiB at [`DEFAULT_CAPACITY`] and 36 at [`MAX_CAPACITY`]. A drain makes the next buffer and hands the
//! last one on, of which Java makes a copy, so for a moment three times that may be held. Once full, packets are dropped
//! and counted. A count never waits for another thread: it tries the buffer's lock [`TRIES`] times, which a start, a stop,
//! a status and a drain hold for a few instructions, and else its packet is dropped and counted too. That can happen
//! while a drain's thread is off the processor. A session whose trace dropped any packet is void for the lab, so a session
//! is best drained once, after its stop.
//!
//! **Markers.** An engine that starts afresh, whose flow ids start again, and a wall clock set back by a second or more
//! as the engine saw it, which begins its seconds anew (`Shared::clock_set_back`), each write one. An engine handed over
//! to has no reading of the one before it, so a clock set back between the two leaves none: a reader finds it by the two
//! clocks of the records.
//!
//! The format is version 1 of the shapes lab's offline tools, `lab/shapes/tracefile.py`: a header of [`HEADER`] bytes, then
//! records of [`RECORD`], little-endian. `testdata/packet-trace.bin` is one such file, which this writer makes byte for byte
//! and that reader reads (`lab/shapes/test_engine_packets.py`). `lab/shapes/` comes to this tree by a branch of its own.

use super::labtrace::{self, NO_UID};
use super::{Clock, Flow, SystemClock};
use crate::packet::{ICMP, ICMPV6, Packet};
use std::cell::Cell;
use std::marker::PhantomData;
use std::sync::atomic::{AtomicBool, AtomicU32, Ordering};
use std::sync::{Mutex, MutexGuard, PoisonError, TryLockError};
use std::time::Duration;

/// The buffer's capacity in records when `lab-packets start` names none: 43 minutes of a two-way stream of 50 packets a
/// second each way.
pub const DEFAULT_CAPACITY: u32 = 262_144;

/// The most records a buffer may hold: 36 MiB.
pub const MAX_CAPACITY: u32 = 1_048_576;

/// The most apps a trace may be of: the lab's own, each named at its start.
pub const MAX_UIDS: usize = 16;

/// The bytes of a file's header.
pub const HEADER: usize = 40;

/// The bytes of a record.
pub const RECORD: usize = 36;

/// A record's bits: received by the app, else sent; held by the blocking gate; a marker.
pub const DOWN: u8 = 1;
/// See [`DOWN`].
pub const HELD: u8 = 2;
/// See [`DOWN`].
pub const MARKER: u8 = 4;

/// A marker's kind: an engine started afresh.
pub const FRESH_ENGINE: u16 = 1;
/// A marker's kind: the engine saw the wall clock set back.
pub const SET_BACK: u16 = 2;

const MAGIC: [u8; 4] = *b"DPSH";
const VERSION: u16 = 1;
/// The header's flag: the trace went on after this file.
const WENT_ON: u16 = 2;

/// How many times a count tries the buffer's lock before its packet is dropped: a few microseconds at most.
const TRIES: u32 = 100;

/// One record, but for its time, which the trace writes from its own start.
#[derive(Clone, Copy, Debug)]
struct Record {
    wall_ms: u64,
    flow: u64,
    uid: u32,
    payload: u16,
    wire: u16,
    bits: u8,
    protocol: u8,
}

impl Record {
    /// A marker of this `kind`, at `wall_ms`.
    fn marker(kind: u16, wall_ms: u64) -> Self {
        Self {
            wall_ms,
            flow: 0,
            uid: NO_UID,
            payload: kind,
            wire: 0,
            bits: MARKER,
            protocol: 0,
        }
    }

    /// Its bytes in the file, `us` microseconds after the trace's start.
    fn bytes(self, us: u64) -> [u8; RECORD] {
        let mut out = [0; RECORD];
        out[..8].copy_from_slice(&us.to_le_bytes());
        out[8..16].copy_from_slice(&self.wall_ms.to_le_bytes());
        out[16..24].copy_from_slice(&self.flow.to_le_bytes());
        out[24..28].copy_from_slice(&self.uid.to_le_bytes());
        out[28..30].copy_from_slice(&self.payload.to_le_bytes());
        out[30..32].copy_from_slice(&self.wire.to_le_bytes());
        out[32] = self.bits;
        out[33] = self.protocol;
        out
    }
}

#[derive(Debug)]
struct State {
    /// The file being written: its header's room, then its records.
    file: Vec<u8>,
    capacity: u32,
    /// Records dropped for a full buffer since the last file.
    dropped: u32,
    /// The number of the file being written.
    number: u32,
    /// The fresh engine starts since the trace started.
    epoch: u32,
    /// The trace's start: on the wall clock, in milliseconds since 1970, and since the phone started, in microseconds.
    wall_ms: u64,
    boot_us: u64,
    /// Whether the trace's last file was taken, or it never started: there is nothing to drain.
    over: bool,
}

impl State {
    const fn new() -> Self {
        Self {
            file: Vec::new(),
            capacity: 0,
            dropped: 0,
            number: 0,
            epoch: 0,
            wall_ms: 0,
            boot_us: 0,
            over: true,
        }
    }

    /// The records it holds.
    fn count(&self) -> u32 {
        let records = self.file.len().saturating_sub(HEADER) / RECORD;
        u32::try_from(records).unwrap_or(u32::MAX)
    }

    /// Writes `record`, made `at` since the phone started, or, the buffer full, counts it as dropped.
    fn push(&mut self, at: Duration, record: Record) {
        if record.bits == MARKER && record.payload == FRESH_ENGINE {
            self.epoch = self.epoch.saturating_add(1);
        }
        if self.count() >= self.capacity {
            self.dropped = self.dropped.saturating_add(1);
            return;
        }
        let us = micros(at).saturating_sub(self.boot_us);
        self.file.extend_from_slice(&record.bytes(us));
    }
}

/// The trace's state, as `lab-packets status` prints it.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Status {
    /// Whether it runs.
    pub on: bool,
    /// The records it holds, not drained yet.
    pub fill: u32,
    /// The most it holds; 0 before its first start.
    pub capacity: u32,
    /// The fresh engine starts since it started.
    pub epoch: u32,
    /// The packets counted since it started that are not of its apps, of which it holds nothing: how many, not whose.
    pub others: u32,
}

impl Status {
    /// Its 20 bytes for the network part's Kotlin side: on (0 or 1), fill, capacity, epoch and others, each a `u32`,
    /// little-endian.
    #[must_use]
    pub fn bytes(self) -> [u8; 20] {
        let mut out = [0; 20];
        for (at, value) in [
            u32::from(self.on),
            self.fill,
            self.capacity,
            self.epoch,
            self.others,
        ]
        .into_iter()
        .enumerate()
        {
            out[at * 4..at * 4 + 4].copy_from_slice(&value.to_le_bytes());
        }
        out
    }
}

/// A trace: the process's own is [`TRACE`]; the tests make their own.
#[derive(Debug)]
struct Trace {
    on: AtomicBool,
    /// The apps it is of, [`NO_UID`] past the last: written by a start that holds the buffer, and read by a count before
    /// it takes the buffer and again once it holds it.
    uids: [AtomicU32; MAX_UIDS],
    state: Mutex<State>,
    /// Records dropped since the last file because another thread held the buffer.
    missed: AtomicU32,
    /// The packets since its start that are not of its apps.
    others: AtomicU32,
}

/// The process's trace: an engine that hands over to the next keeps it, so that one trace covers both.
#[cfg(not(test))]
static TRACE: Trace = Trace::new();

#[cfg(test)]
thread_local! {
    /// In this crate's own tests each thread has a trace, not the process: the tests run beside each other, and the
    /// engines of one would write into another's.
    static TRACE: Trace = const { Trace::new() };
}

/// What `f` makes of the process's trace.
#[inline]
fn trace<T>(f: impl FnOnce(&Trace) -> T) -> T {
    #[cfg(not(test))]
    {
        f(&TRACE)
    }
    #[cfg(test)]
    {
        TRACE.with(f)
    }
}

/// An empty file with room for `capacity` records.
fn room(capacity: u32) -> Vec<u8> {
    let mut file = Vec::with_capacity(HEADER + RECORD * capacity as usize);
    file.resize(HEADER, 0);
    file
}

impl Trace {
    const fn new() -> Self {
        Self {
            on: AtomicBool::new(false),
            uids: [const { AtomicU32::new(NO_UID) }; MAX_UIDS],
            state: Mutex::new(State::new()),
            missed: AtomicU32::new(0),
            others: AtomicU32::new(0),
        }
    }

    /// Whether it is of the app `uid`; never of [`NO_UID`], as of a flow Android named no app for.
    fn is_of(&self, uid: u32) -> bool {
        uid != NO_UID && self.uids.iter().any(|of| of.load(Ordering::Relaxed) == uid)
    }

    /// The buffer, for the threads that may wait for it: never a count's.
    fn lock(&self) -> MutexGuard<'_, State> {
        self.state.lock().unwrap_or_else(PoisonError::into_inner)
    }

    /// The buffer, for a count, which never waits: none when another thread holds it through [`TRIES`] tries.
    fn try_lock(&self) -> Option<MutexGuard<'_, State>> {
        for _ in 0..TRIES {
            match self.state.try_lock() {
                Ok(state) => return Some(state),
                Err(TryLockError::Poisoned(state)) => return Some(state.into_inner()),
                Err(TryLockError::WouldBlock) => std::hint::spin_loop(),
            }
        }
        None
    }

    /// Starts the trace afresh, of the apps `uids`, with room for `capacity` records, from 1 to [`MAX_CAPACITY`], its
    /// start `wall_ms` on the wall clock and `boot` since the phone started: what it held is dropped, and its files are
    /// numbered from 0. Refused, with none started and one that runs left as it is, where `uids` names no app, more than
    /// [`MAX_UIDS`], or one that is none ([`NO_UID`]).
    fn start(&self, uids: &[u32], capacity: u32, wall_ms: u64, boot: Duration) -> Option<Status> {
        if uids.is_empty() || uids.len() > MAX_UIDS || uids.contains(&NO_UID) {
            return None;
        }
        let capacity = capacity.clamp(1, MAX_CAPACITY);
        let next = State {
            file: room(capacity),
            capacity,
            wall_ms,
            boot_us: micros(boot),
            over: false,
            ..State::new()
        };
        self.on.store(false, Ordering::Relaxed);
        let before = {
            let mut state = self.lock();
            let before = std::mem::replace(&mut *state, next);
            let named = uids.iter().copied().chain(std::iter::repeat(NO_UID));
            for (of, uid) in self.uids.iter().zip(named) {
                of.store(uid, Ordering::Relaxed);
            }
            self.missed.store(0, Ordering::Relaxed);
            self.others.store(0, Ordering::Relaxed);
            // After the apps' UIDs, for a count that reads them before it holds the buffer ([`count`]).
            self.on.store(true, Ordering::Release);
            before
        };
        drop(before);
        Some(self.status())
    }

    /// Stops the trace: it writes nothing more, and keeps what it holds for its last file.
    fn stop(&self) -> Status {
        // Before the lock, so that a count that finds it held sees the trace stopped, and is none dropped.
        self.on.store(false, Ordering::Relaxed);
        self.status()
    }

    fn status(&self) -> Status {
        let state = self.lock();
        Status {
            on: self.on.load(Ordering::Relaxed),
            fill: state.count(),
            capacity: state.capacity,
            epoch: state.epoch,
            others: self.others.load(Ordering::Relaxed),
        }
    }

    /// The next file: what the trace holds, its header saying how many records were dropped since the file before and
    /// whether the trace goes on. A stopped trace gives its last file once, then nothing, as one that never started. The
    /// buffer is swapped for an empty one made before its lock is taken.
    fn drain(&self) -> Vec<u8> {
        let mut fresh = Vec::new();
        let (mut file, header) = loop {
            let mut state = self.lock();
            if state.over {
                return Vec::new();
            }
            let on = self.on.load(Ordering::Relaxed);
            // The room the next file needs, looked at under the lock: a count must never make the buffer grow.
            if on && fresh.capacity() < HEADER + RECORD * state.capacity as usize {
                let capacity = state.capacity;
                drop(state);
                fresh = room(capacity);
                continue;
            }
            let missed = self.missed.swap(0, Ordering::Relaxed);
            let header = Header {
                went_on: on,
                wall_ms: state.wall_ms,
                boot_us: state.boot_us,
                dropped: std::mem::take(&mut state.dropped).saturating_add(missed),
                records: state.count(),
                number: state.number,
            };
            state.number = state.number.saturating_add(1);
            state.over = !on;
            break (std::mem::replace(&mut state.file, fresh), header);
        };
        file[..HEADER].copy_from_slice(&header.bytes());
        file
    }

    /// Writes `record`, a marker or a packet of the trace's apps, made `at` since the phone started, or counts it as
    /// dropped. It never waits: see [`Trace::try_lock`].
    fn add(&self, at: Duration, record: Record) {
        let Some(mut state) = self.try_lock() else {
            // Held by a stop or a start, the trace is over, not short of a packet.
            if self.on.load(Ordering::Relaxed) {
                self.missed.fetch_add(1, Ordering::Relaxed);
            }
            return;
        };
        // The app again, now that no start can come between: one that came since `note` looked may be of other apps.
        if self.on.load(Ordering::Relaxed) && (record.bits == MARKER || self.is_of(record.uid)) {
            state.push(at, record);
        }
    }

    /// A packet from the hook ([`count`]). One that is not of the trace's apps, or of none Android named, only adds to
    /// their number, before anything of it is read or written. Its payload is what the count says the app sent or
    /// received, but for a TCP packet's, which its header says ([`Segment`]).
    #[cold]
    #[inline(never)]
    fn note(
        &self,
        at: Duration,
        (wall_ms, down): (u64, bool),
        of: Of,
        (app, wire): (usize, usize),
    ) {
        let uid = of.uid.unwrap_or(NO_UID);
        if !self.is_of(uid) {
            if self.on.load(Ordering::Relaxed) {
                let more = |others: u32| others.checked_add(1);
                let _ = self
                    .others
                    .try_update(Ordering::Relaxed, Ordering::Relaxed, more);
            }
            return;
        }
        let payload = SEGMENT.get().unwrap_or(app);
        self.add(
            at,
            Record {
                wall_ms,
                flow: of.flow,
                uid,
                payload: short(payload),
                wire: short(wire),
                bits: if down { DOWN } else { 0 } | if labtrace::held() { HELD } else { 0 },
                protocol: if ERROR.get() {
                    of.kind.errors
                } else {
                    of.kind.protocol
                },
            },
        );
    }
}

/// What a file's header says.
struct Header {
    went_on: bool,
    wall_ms: u64,
    boot_us: u64,
    dropped: u32,
    records: u32,
    number: u32,
}

impl Header {
    fn bytes(&self) -> [u8; HEADER] {
        let mut out = [0; HEADER];
        out[..4].copy_from_slice(&MAGIC);
        out[4..6].copy_from_slice(&VERSION.to_le_bytes());
        out[6..8].copy_from_slice(&(if self.went_on { WENT_ON } else { 0 }).to_le_bytes());
        out[8..16].copy_from_slice(&self.wall_ms.to_le_bytes());
        out[16..24].copy_from_slice(&self.boot_us.to_le_bytes());
        out[24..28].copy_from_slice(&self.dropped.to_le_bytes());
        out[28..32].copy_from_slice(&self.records.to_le_bytes());
        out[32..36].copy_from_slice(&self.number.to_le_bytes());
        out
    }
}

/// Microseconds in `at`, saturating: a clock that could not be read gives the longest time there is.
fn micros(at: Duration) -> u64 {
    u64::try_from(at.as_micros()).unwrap_or(u64::MAX)
}

/// `bytes` in a record's 16 bits. Only an IPv6 packet of more than 65,495 bytes after its header has more than they
/// hold, as a datagram in fragments may be once put together: it is written as 65,535.
fn short(bytes: usize) -> u16 {
    u16::try_from(bytes).unwrap_or(u16::MAX)
}

/// What the packets of a flow are, kept with its bytes: its protocol, and that of the ICMP errors about it.
#[derive(Clone, Copy, Debug, Default)]
pub(super) struct Kind {
    protocol: u8,
    errors: u8,
}

impl Kind {
    pub(super) fn of(flow: &Flow) -> Self {
        Self {
            protocol: flow.protocol,
            errors: if flow.destination.is_ipv4() {
                ICMP
            } else {
                ICMPV6
            },
        }
    }
}

/// Whose a packet is: its flow, its app, and what the flow's packets are.
#[derive(Clone, Copy, Debug)]
pub(super) struct Of {
    pub(super) flow: u64,
    pub(super) uid: Option<u32>,
    pub(super) kind: Kind,
}

thread_local! {
    /// The payload's bytes of the TCP packet counted now on this thread ([`Segment`]).
    static SEGMENT: Cell<Option<usize>> = const { Cell::new(None) };
    /// Whether the packet counted now on this thread is an ICMP error about its flow ([`IcmpError`]).
    static ERROR: Cell<bool> = const { Cell::new(false) };
}

/// While it lives, the count made on this thread is of this TCP packet at the tunnel, whose IP bytes the count holds and
/// whose payload the relay counts apart. It is made just before the count and dropped after it, with no wait between, as
/// the burst trace's guards are, and is not `Send` either.
#[must_use]
pub(super) struct Segment(PhantomData<*const ()>);

impl Segment {
    pub(super) fn of(packet: &[u8], parsed: &Packet) -> Self {
        SEGMENT.set(Some(super::tunnels::tcp_payload(packet, parsed)));
        Self(PhantomData)
    }
}

impl Drop for Segment {
    fn drop(&mut self) {
        SEGMENT.set(None);
    }
}

/// While it lives, the count made on this thread is of an ICMP error about the flow, not of a packet of its protocol
/// (`FlowBytes::down_error`): made and dropped as [`Segment`] is, and not `Send` either.
#[must_use]
pub(super) struct IcmpError(PhantomData<*const ()>);

impl IcmpError {
    pub(super) fn now() -> Self {
        ERROR.set(true);
        Self(PhantomData)
    }
}

impl Drop for IcmpError {
    fn drop(&mut self) {
        ERROR.set(false);
    }
}

/// The hook of `FlowBytes::packet`: a packet of `of`, `app` bytes of the app's in `wire` IP bytes, counted when the
/// engine read `wall_ms` on the wall clock. Nothing unless the trace runs.
#[inline]
pub(super) fn count(clock: &dyn Clock, read: (u64, bool), of: Of, bytes: (usize, usize)) {
    trace(|trace| {
        if trace.on.load(Ordering::Acquire) {
            trace.note(clock.since_boot(), read, of, bytes);
        }
    });
}

/// An engine starts afresh (`Engine::start_with` with nothing handed over): its flow ids start again.
pub(super) fn fresh_start(clock: &dyn Clock) {
    mark(clock, FRESH_ENGINE, clock.wall_ms());
}

/// The engine saw the wall clock set back by a second or more, to `wall_ms` (`Shared::log_now`): its seconds begin anew.
pub(super) fn set_back(clock: &dyn Clock, wall_ms: u64) {
    mark(clock, SET_BACK, wall_ms);
}

fn mark(clock: &dyn Clock, kind: u16, wall_ms: u64) {
    trace(|trace| {
        if trace.on.load(Ordering::Relaxed) {
            trace.add(clock.since_boot(), Record::marker(kind, wall_ms));
        }
    });
}

/// `lab-packets start`: the process's trace started afresh now, by the clocks the engine reads, of the apps `uids` alone,
/// with room for `capacity` records. The status after it; none where it is refused, as `uids` holds no app, more than
/// [`MAX_UIDS`], or one that is none.
#[must_use]
pub fn start(uids: &[u32], capacity: u32) -> Option<Status> {
    let (wall_ms, boot) = (SystemClock.wall_ms(), SystemClock.since_boot());
    trace(|trace| trace.start(uids, capacity, wall_ms, boot))
}

/// `lab-packets stop`.
pub fn stop() -> Status {
    trace(Trace::stop)
}

/// `lab-packets status`.
pub fn status() -> Status {
    trace(Trace::status)
}

/// `lab-packets drain`: the trace's next file; empty where there is none, as after a stopped trace's last.
pub fn drain() -> Vec<u8> {
    trace(Trace::drain)
}

#[cfg(test)]
pub(super) mod tests {
    use super::super::activity::tests::{T, UID, flow, open, telling_at};
    use super::super::labtrace::Held;
    use super::super::tests::a_loop;
    use super::super::{Shared, lock};
    use super::*;
    use crate::packet::{self, TCP, UDP};
    use etherparse::{PacketBuilder, TcpOptionElement};
    use std::io;
    use std::net::{Ipv4Addr, SocketAddr};
    use std::sync::{Arc, mpsc};
    use tokio::net::TcpListener;

    /// The file both sides hold: this writer makes it byte for byte, and `lab/shapes/test_engine_packets.py` reads it,
    /// each naming its hash.
    const KNOWN: &[u8] = include_bytes!("../../testdata/packet-trace.bin");
    const KNOWN_SHA256: &str = "d7b7c0dfbb24f125efab637571926ac38c5672c52f8332fca28236880953fa70";

    /// A record as a file holds it.
    #[derive(Clone, Copy, Debug, PartialEq, Eq)]
    pub(in super::super) struct Row {
        pub(in super::super) us: u64,
        pub(in super::super) wall_ms: u64,
        pub(in super::super) flow: u64,
        pub(in super::super) uid: u32,
        pub(in super::super) payload: u16,
        pub(in super::super) wire: u16,
        pub(in super::super) bits: u8,
        pub(in super::super) protocol: u8,
    }

    impl Row {
        /// What a packet is, without when: its bits, protocol, payload and IP bytes.
        pub(in super::super) fn what(self) -> (u8, u8, u16, u16) {
            (self.bits, self.protocol, self.payload, self.wire)
        }
    }

    fn u16_in(bytes: &[u8], at: usize) -> u16 {
        u16::from_le_bytes([bytes[at], bytes[at + 1]])
    }

    fn u32_in(bytes: &[u8], at: usize) -> u32 {
        u32::from(u16_in(bytes, at)) | u32::from(u16_in(bytes, at + 2)) << 16
    }

    fn u64_in(bytes: &[u8], at: usize) -> u64 {
        u64::from(u32_in(bytes, at)) | u64::from(u32_in(bytes, at + 4)) << 32
    }

    /// A file's records, once its header is found to be of this format and to count them.
    pub(in super::super) fn rows(file: &[u8]) -> Vec<Row> {
        assert_eq!(&file[..6], b"DPSH\x01\0");
        assert_eq!(file.len(), HEADER + RECORD * u32_in(file, 28) as usize);
        assert_eq!(&file[36..40], [0; 4]);
        file[HEADER..]
            .as_chunks::<RECORD>()
            .0
            .iter()
            .map(|r| {
                assert_eq!(&r[34..], [0; 2]);
                Row {
                    us: u64_in(r, 0),
                    wall_ms: u64_in(r, 8),
                    flow: u64_in(r, 16),
                    uid: u32_in(r, 24),
                    payload: u16_in(r, 28),
                    wire: u16_in(r, 30),
                    bits: r[32],
                    protocol: r[33],
                }
            })
            .collect()
    }

    /// What a file's header says of itself: its flags, the records dropped, their count and its number.
    fn header(file: &[u8]) -> (u16, u32, u32, u32) {
        (
            u16_in(file, 6),
            u32_in(file, 24),
            u32_in(file, 28),
            u32_in(file, 32),
        )
    }

    /// This thread's trace started, of the apps `uids`, with room for plenty, by the clock of `shared`.
    pub(in super::super) fn begin(shared: &Shared, uids: &[u32]) {
        let (wall_ms, boot) = (shared.clock.wall_ms(), shared.clock.since_boot());
        let started = trace(|trace| trace.start(uids, 4_096, wall_ms, boot));
        assert!(started.is_some_and(|status| status.on));
    }

    /// The trace ended: its records, with none dropped.
    pub(in super::super) fn end() -> Vec<Row> {
        stop();
        let file = drain();
        assert_eq!(header(&file).1, 0, "records dropped");
        rows(&file)
    }

    const WALL: u64 = 1_794_873_600_000;
    const BOOT: Duration = Duration::from_secs(3_600);

    fn started(capacity: u32) -> Trace {
        let trace = Trace::new();
        start_again(&trace, capacity);
        trace
    }

    /// `trace` started, of the app [`UID`].
    fn start_again(trace: &Trace, capacity: u32) {
        assert!(trace.start(&[UID], capacity, WALL, BOOT).is_some());
    }

    fn of(flow: u64, uid: Option<u32>, protocol: u8) -> Of {
        let kind = Kind {
            protocol,
            errors: ICMP,
        };
        Of { flow, uid, kind }
    }

    /// A packet of the flow `flow`, `ms` after the trace's start.
    fn one(trace: &Trace, flow: u64, ms: u64) {
        let at = BOOT + Duration::from_millis(ms);
        trace.note(at, (WALL + ms, false), of(flow, Some(UID), UDP), (100, 128));
    }

    /// The file `testdata/packet-trace.bin`, whose content the shapes lab's own writer made (`tracefile.py`), byte for byte.
    #[test]
    fn the_known_file_comes_out_byte_for_byte() {
        use sha2::Digest;
        use std::fmt::Write;
        let mut hash = String::new();
        for byte in sha2::Sha256::digest(KNOWN) {
            let _ = write!(hash, "{byte:02x}");
        }
        assert_eq!(hash, KNOWN_SHA256);

        let trace = Trace::new();
        let apps = [10_123, 10_124, 10_125, 10_126];
        assert!(trace.start(&apps, 10, WALL, BOOT).is_some());
        let at = |us: u64| BOOT + Duration::from_micros(us);
        let first = of(1, Some(10_123), UDP);
        let second = of(2, Some(10_124), TCP);
        trace.add(at(0), Record::marker(FRESH_ENGINE, WALL));
        trace.note(at(1_250), (WALL + 1, false), first, (160, 188));
        trace.note(at(21_300), (WALL + 21, true), first, (172, 200));
        // A held packet of no app, which the format has and this trace never holds.
        let nobodys = Record {
            wall_ms: WALL + 40,
            flow: 0x0102_0304_0506_0708,
            uid: NO_UID,
            payload: 1_200,
            wire: 1_248,
            bits: HELD,
            protocol: UDP,
        };
        trace.lock().push(at(40_000), nobodys);
        trace.note(at(41_000), (WALL + 41, false), second, (0, 52));
        trace.note(at(41_007), (WALL + 41, true), second, (1_448, 1_500));
        {
            let _error = IcmpError::now();
            trace.note(at(60_000), (WALL + 60, true), first, (0, 56));
        }
        let third = of(3, Some(10_125), UDP);
        trace.note(at(2_000_000), (WALL + 2_000, false), third, (0, 28));
        trace.add(at(3_000_000), Record::marker(SET_BACK, WALL - 1_000));
        let fourth = of(4, Some(10_126), UDP);
        let largest = (65_495, 65_535);
        trace.note(at(3_000_001), (WALL - 1_000, true), fourth, largest);
        // Three more than it holds.
        for _ in 0..3 {
            trace.note(at(3_000_002), (WALL, true), fourth, largest);
        }
        trace.stop();
        assert_eq!(trace.drain(), KNOWN);
    }

    /// The files of one start are numbered from 0, each but the last saying the trace went on; each counts the records
    /// dropped since the one before; after the last there is none, nor before a first start; and the next start begins at
    /// 0 again, by its own clocks.
    #[test]
    fn the_files_of_a_start_are_numbered_to_the_last() {
        let trace = Trace::new();
        assert_eq!(trace.drain(), Vec::<u8>::new(), "never started");
        start_again(&trace, 2);
        one(&trace, 1, 1);
        let file = trace.drain();
        assert_eq!(header(&file), (WENT_ON, 0, 1, 0));
        assert_eq!((u64_in(&file, 8), u64_in(&file, 16)), (WALL, 3_600_000_000));
        assert_eq!(header(&trace.drain()), (WENT_ON, 0, 0, 1));
        for flow in 2..=6 {
            one(&trace, flow, flow);
        }
        let file = trace.drain();
        assert_eq!(header(&file), (WENT_ON, 3, 2, 2));
        assert_eq!(
            rows(&file).iter().map(|r| r.flow).collect::<Vec<_>>(),
            [2, 3]
        );
        one(&trace, 7, 7);
        trace.stop();
        let file = trace.drain();
        assert_eq!(header(&file), (0, 0, 1, 3), "the last");
        assert_eq!((rows(&file)[0].flow, rows(&file)[0].us), (7, 7_000));
        assert_eq!(trace.drain(), Vec::<u8>::new(), "after the last");
        trace.start(&[UID], 2, WALL + 5, BOOT + Duration::from_micros(5));
        let file = trace.drain();
        assert_eq!(header(&file), (WENT_ON, 0, 0, 0));
        assert_eq!(
            (u64_in(&file, 8), u64_in(&file, 16)),
            (WALL + 5, 3_600_000_005)
        );
    }

    /// A full buffer drops what comes, counts it, markers too, and never grows, in the buffer a drain left as in the
    /// first; a fresh start's epoch moves on all the same.
    #[test]
    fn a_full_buffer_drops_and_counts_and_never_grows() {
        let trace = started(3);
        for _ in 0..2 {
            let room = trace.lock().file.capacity();
            assert!(room >= HEADER + 3 * RECORD);
            for flow in 1..=5 {
                one(&trace, flow, flow);
            }
            trace.add(BOOT, Record::marker(FRESH_ENGINE, WALL));
            trace.add(BOOT, Record::marker(SET_BACK, WALL));
            assert_eq!(trace.status().fill, 3);
            assert_eq!(trace.lock().file.capacity(), room);
            let file = trace.drain();
            assert_eq!((header(&file).1, header(&file).2), (4, 3));
        }
        assert_eq!(trace.status().epoch, 2);
    }

    /// A count that finds the buffer held by another thread does not wait for it: it returns, its packet dropped and
    /// counted in the next file; none is counted once the trace was stopped.
    #[test]
    fn a_count_never_waits_for_the_buffer() {
        let trace = Arc::new(started(8));
        one(&trace, 1, 1);
        let (done, returned) = mpsc::channel();
        let held = trace.lock();
        for stopped in [false, true] {
            trace.on.store(!stopped, Ordering::Relaxed);
            let (trace, done) = (Arc::clone(&trace), done.clone());
            std::thread::spawn(move || {
                one(&trace, 2, 2);
                let _ = done.send(());
            });
            let back = returned.recv_timeout(Duration::from_secs(20));
            assert!(back.is_ok(), "the count waited for the buffer");
        }
        drop(held);
        trace.on.store(true, Ordering::Relaxed);
        one(&trace, 3, 3);
        let file = trace.drain();
        assert_eq!(header(&file), (WENT_ON, 1, 2, 0));
        assert_eq!(
            rows(&file).iter().map(|r| r.flow).collect::<Vec<_>>(),
            [1, 3]
        );
        assert_eq!(header(&trace.drain()).1, 0, "counted once");
        // A start forgets what the trace before it dropped.
        trace.missed.store(7, Ordering::Relaxed);
        start_again(&trace, 8);
        assert_eq!(header(&trace.drain()).1, 0);
    }

    /// Drained again and again while an engine counts, a trace holds each packet once, in order, or counts it as
    /// dropped: nothing is lost without a word, nothing doubled.
    #[test]
    fn drains_lose_nothing_uncounted() {
        const PACKETS: u64 = 50_000;
        let trace = Arc::new(started(1_000));
        let counting = {
            let trace = Arc::clone(&trace);
            std::thread::spawn(move || {
                for flow in 1..=PACKETS {
                    one(&trace, flow, flow);
                }
                trace.stop();
            })
        };
        let (mut last, mut held, mut dropped, mut files) = (0, 0, 0, 0);
        loop {
            let file = trace.drain();
            let (flags, missing, count, number) = header(&file);
            assert_eq!(number, files);
            files += 1;
            dropped += u64::from(missing);
            held += u64::from(count);
            for row in rows(&file) {
                assert!(row.flow > last, "{} after {last}", row.flow);
                last = row.flow;
            }
            if flags == 0 {
                break;
            }
        }
        assert!(counting.join().is_ok());
        assert_eq!(held + dropped, PACKETS);
    }

    /// Start sets the capacity within its bounds and clears, stop keeps what is held and counts nothing more, and the
    /// status says so.
    #[test]
    fn start_stop_and_status() {
        let trace = Trace::new();
        let status = |on, fill, capacity, epoch, others| Status {
            on,
            fill,
            capacity,
            epoch,
            others,
        };
        let start = |capacity| trace.start(&[UID], capacity, WALL, BOOT);
        assert_eq!(trace.status(), status(false, 0, 0, 0, 0));
        one(&trace, 1, 1);
        assert_eq!(trace.status(), status(false, 0, 0, 0, 0), "not started");
        assert_eq!(start(0).map(|s| s.capacity), Some(1));
        assert_eq!(start(u32::MAX).map(|s| s.capacity), Some(MAX_CAPACITY));
        assert_eq!(start(16), Some(status(true, 0, 16, 0, 0)));
        one(&trace, 1, 1);
        trace.add(BOOT, Record::marker(FRESH_ENGINE, WALL));
        trace.add(BOOT, Record::marker(SET_BACK, WALL));
        trace.note(BOOT, (WALL, false), of(1, None, UDP), (1, 29));
        assert_eq!(trace.stop(), status(false, 3, 16, 1, 1));
        one(&trace, 1, 1);
        trace.add(BOOT, Record::marker(FRESH_ENGINE, WALL));
        assert_eq!(trace.status(), status(false, 3, 16, 1, 1), "stopped");
        assert_eq!(start(16), Some(status(true, 0, 16, 0, 0)));
        assert_eq!(
            status(true, 2, 0x0102_0304, 5, 0xffff_ffff).bytes(),
            [
                1, 0, 0, 0, 2, 0, 0, 0, 4, 3, 2, 1, 5, 0, 0, 0, 0xff, 0xff, 0xff, 0xff
            ]
        );
    }

    /// A start that names no app is refused, as one that names more than there is room for or what is no app's UID: none
    /// starts, and one that runs goes on, of its own apps.
    #[test]
    fn a_start_without_an_app_is_refused() {
        let many: Vec<u32> = (0..17).map(|n| UID + n).collect();
        let refused: [&[u32]; 4] = [&[], &many, &[NO_UID], &[UID, NO_UID]];
        let trace = Trace::new();
        for uids in refused {
            assert_eq!(trace.start(uids, 8, WALL, BOOT), None, "{uids:?}");
            one(&trace, 1, 1);
            assert!(!trace.status().on);
            assert_eq!(trace.drain(), Vec::<u8>::new());
        }
        start_again(&trace, 8);
        one(&trace, 1, 1);
        for uids in refused {
            assert_eq!(trace.start(uids, 8, WALL, BOOT), None, "{uids:?}");
        }
        one(&trace, 2, 2);
        assert_eq!(rows(&trace.drain()).len(), 2);
        // As many as there is room for, the first and the last alike.
        assert!(trace.start(&many[..16], 8, WALL, BOOT).is_some());
        for uid in [UID, UID + 15, UID + 16] {
            trace.note(BOOT, (WALL, false), of(1, Some(uid), UDP), (1, 29));
        }
        let held: Vec<_> = rows(&trace.drain()).iter().map(|r| r.uid).collect();
        assert_eq!((held, trace.status().others), (vec![UID, UID + 15], 1));
    }

    /// A packet of an app the start did not name, or of none, leaves nothing in the file, whatever it is: not its UID, its
    /// size, nor a drop where the buffer is full or held; the status counts it, and forgets the number at the next start.
    /// Nor does one of an app only the start before named, though its count began before this start.
    #[test]
    fn a_packet_of_another_app_leaves_no_record() {
        let trace = Trace::new();
        assert!(trace.start(&[UID, UID + 3], 2, WALL, BOOT).is_some());
        let others = [Some(UID + 1), None, Some(NO_UID), Some(0), Some(1_000)];
        let theirs = |trace: &Trace| {
            for uid in others {
                for (down, protocol) in [(false, UDP), (true, TCP)] {
                    trace.note(BOOT, (WALL, down), of(9, uid, protocol), (300, 340));
                }
            }
        };
        one(&trace, 1, 1);
        theirs(&trace);
        {
            let _held = trace.lock();
            theirs(&trace);
        }
        one(&trace, 2, 2);
        theirs(&trace);
        assert_eq!((trace.status().fill, trace.status().others), (2, 30));
        let file = trace.drain();
        assert_eq!(header(&file), (WENT_ON, 0, 2, 0));
        assert!(rows(&file).iter().all(|r| r.uid == UID && r.flow != 9));

        assert!(trace.start(&[UID + 1], 2, WALL, BOOT).is_some());
        assert_eq!(trace.status().others, 0);
        // The counts of packets of the apps before, already past the hook's own look.
        for uid in [UID, UID + 3] {
            let late = Record {
                wall_ms: WALL,
                flow: 9,
                uid,
                payload: 1,
                wire: 29,
                bits: 0,
                protocol: UDP,
            };
            trace.add(BOOT, late);
        }
        assert_eq!(trace.status().fill, 0);
        trace.others.store(u32::MAX, Ordering::Relaxed);
        one(&trace, 1, 1);
        assert_eq!(trace.status().others, u32::MAX, "no wrap");
    }

    /// Stopping turns the trace off before it waits for the buffer: a count that finds the buffer held meanwhile sees it
    /// over, and drops none.
    #[test]
    fn a_stop_is_seen_before_it_has_the_buffer() {
        let trace = Arc::new(started(8));
        let held = trace.lock();
        let stopping = {
            let trace = Arc::clone(&trace);
            std::thread::spawn(move || trace.stop())
        };
        let until = std::time::Instant::now() + Duration::from_secs(20);
        while trace.on.load(Ordering::Relaxed) && std::time::Instant::now() < until {
            std::thread::sleep(Duration::from_millis(1));
        }
        assert!(!trace.on.load(Ordering::Relaxed), "it waits, still on");
        one(&trace, 1, 1);
        drop(held);
        assert!(stopping.join().is_ok_and(|status| !status.on));
        assert_eq!(header(&trace.drain()), (0, 0, 0, 0));
    }

    /// Sizes that 16 bits do not hold saturate, the payload never above its packet; a time before the start is the
    /// start's, and one the clock could not give is the longest there is.
    #[test]
    fn sizes_and_times_saturate() {
        let trace = started(4);
        let udp = of(1, Some(UID), UDP);
        trace.note(BOOT, (0, false), udp, (65_527, 65_575));
        trace.note(BOOT, (0, false), udp, (usize::MAX, usize::MAX));
        trace.note(Duration::from_secs(1), (0, false), udp, (1, 29));
        trace.note(Duration::MAX, (0, false), udp, (1, 29));
        let rows = rows(&trace.drain());
        assert_eq!(rows[0].what(), (0, UDP, 65_527, 65_535));
        assert_eq!(rows[1].what(), (0, UDP, 65_535, 65_535));
        assert_eq!(rows[2].us, 0);
        assert_eq!(rows[3].us, u64::MAX - 3_600_000_000);
    }

    /// The hook as `FlowBytes` calls it: each count with IP bytes is one packet, stamped with the wall clock's reading the
    /// count was made by and the time since the trace's start; one without, as of a relay's read, is none; a TCP packet's
    /// payload is its guard's, and only while it lives; held bytes have their bit; an ICMP error counted as one is one, in
    /// both IP versions, and a datagram without payload is none, whatever its size. The trace's IP bytes are the engine's
    /// own counts, and other apps' flows are not in it.
    #[test]
    fn each_count_with_ip_bytes_is_one_packet() {
        let (shared, clock, _platform) = telling_at(T);
        let mut datagrams = flow(2, Some(UID));
        datagrams.protocol = UDP;
        let mut datagrams6 = flow(3, Some(UID + 1));
        datagrams6.protocol = UDP;
        datagrams6.destination = SocketAddr::from(([0x2001, 0xdb8, 0, 0, 0, 0, 0, 9], 443));
        let tcp = open(&shared, 1);
        tcp.up(&shared, 500, 540);
        begin(&shared, &[UID, UID + 1]);
        let nobodys = shared.record(flow(4, None));
        let anothers = shared.record(flow(5, Some(UID + 2)));
        for other in [nobodys, anothers].into_iter().flatten() {
            other.up(&shared, 100, 140);
            other.down(&shared, 0, 52);
        }
        let (Some(udp), Some(udp6)) = (shared.record(datagrams), shared.record(datagrams6)) else {
            unreachable!("open flows are live")
        };
        clock.set(T + 7);
        // The relay's reads, then a packet it was in, whose bytes the guard gives.
        tcp.up(&shared, 5_000, 0);
        tcp.down(&shared, 5_000, 0);
        let mut segment = Vec::new();
        let _ = PacketBuilder::ipv4([10, 1, 10, 1], [198, 51, 100, 9], 64)
            .tcp(40_000, 443, 1, 65_535)
            .write(&mut segment, &[7; 333]);
        let Ok(parsed) = packet::parse(&segment) else {
            unreachable!("a segment")
        };
        {
            let _segment = Segment::of(&segment, &parsed);
            tcp.up(&shared, 0, segment.len());
        }
        tcp.down(&shared, 0, 52);
        clock.pass(1_500);
        udp.up(&shared, 160, 188);
        {
            let _held = Held::now();
            udp.up(&shared, 161, 189);
        }
        // Empty datagrams: an app's, one the engine made, one as a tunnel's peer may send it, with an IP option.
        udp.up(&shared, 0, 32);
        udp.down(&shared, 0, 28);
        udp.down(&shared, 0, 32);
        udp.down_error(&shared, 56);
        udp6.down(&shared, 0, 48);
        udp6.down_error(&shared, 96);
        udp6.down(&shared, 0, 56);
        // A datagram that made no packet for the app.
        udp6.down(&shared, 70_000, 0);
        let rows = end();
        assert_eq!(status().others, 4);
        tcp.up(&shared, 1, 41);
        assert_eq!(
            rows.iter().map(|r| r.what()).collect::<Vec<_>>(),
            [
                (0, TCP, 333, 373),
                (DOWN, TCP, 0, 52),
                (0, UDP, 160, 188),
                (HELD, UDP, 161, 189),
                (0, UDP, 0, 32),
                (DOWN, UDP, 0, 28),
                (DOWN, UDP, 0, 32),
                (DOWN, ICMP, 0, 56),
                (DOWN, UDP, 0, 48),
                (DOWN, ICMPV6, 0, 96),
                (DOWN, UDP, 0, 56),
            ]
        );
        assert_eq!(
            rows.iter().map(|r| (r.flow, r.uid)).collect::<Vec<_>>(),
            [[(1, UID); 2].as_slice(), &[(2, UID); 6], &[(3, UID + 1); 3]].concat()
        );
        assert_eq!((rows[1].wall_ms, rows[1].us), (T + 7, 0));
        assert_eq!((rows[2].wall_ms, rows[2].us), (T + 1_507, 1_500_000));
        let wire = |flow, down| -> u64 {
            let of = rows
                .iter()
                .filter(|r| r.flow == flow && r.bits & DOWN == down);
            of.map(|r| u64::from(r.wire)).sum()
        };
        assert_eq!(udp.now()[2..], [wire(2, 0), wire(2, DOWN)]);
        assert_eq!(tcp.now()[2..], [540 + wire(1, 0) + 41, wire(1, DOWN)]);
    }

    /// A clock set back by a second writes its marker before the count that saw it, at that count's reading, and one set
    /// back by less writes none; whatever read the log's clock, not only a packet. As the engine's seconds, which it keeps
    /// only where the platform tells states.
    #[test]
    fn a_clock_set_back_writes_its_marker_where_the_engines_seconds_begin_anew() {
        let (shared, clock, _platform) = telling_at(T);
        let bytes = open(&shared, 1);
        begin(&shared, &[UID]);
        let count_at = |wall: u64| {
            clock.set(wall);
            bytes.up(&shared, 1, 41);
        };
        count_at(T + 9_000);
        count_at(T + 8_001);
        count_at(T + 7_001);
        clock.set(T + 6_000);
        shared.log_now();
        count_at(T + 6_500);
        let rows = end();
        let marker = |wall| (wall, MARKER, SET_BACK, 0, NO_UID);
        let packet = |wall| (wall, 0, 1, 1, UID);
        assert_eq!(
            rows.iter()
                .map(|r| (r.wall_ms, r.bits, r.payload, r.flow, r.uid))
                .collect::<Vec<_>>(),
            [
                packet(T + 9_000),
                packet(T + 8_001),
                marker(T + 7_001),
                packet(T + 7_001),
                marker(T + 6_000),
                packet(T + 6_500),
            ]
        );
        assert_eq!((rows[2].wire, rows[2].protocol), (0, 0));

        let mut untold = super::super::tests::shared();
        untold.clock = clock.clone();
        let bytes = open(&untold, 1);
        begin(&untold, &[UID]);
        bytes.up(&untold, 1, 41);
        clock.set(T);
        bytes.up(&untold, 1, 41);
        assert_eq!(end().len(), 2, "no seconds to begin anew");
    }

    /// A clock that moves on by a second at each reading.
    struct Ticking(std::sync::atomic::AtomicU64);

    impl Clock for Ticking {
        fn wall_ms(&self) -> u64 {
            self.0.fetch_add(1_000, Ordering::Relaxed)
        }

        fn since_boot(&self) -> Duration {
            BOOT
        }
    }

    /// A packet's wall clock is the one reading its count was made by, not another made for the trace: with a clock that
    /// moves at each reading, the record falls in the second the engine counted its bytes in.
    #[test]
    fn a_packet_has_the_reading_its_count_was_made_by() {
        let (mut shared, _, _platform) = telling_at(T);
        shared.clock = Arc::new(Ticking(T.into()));
        let bytes = open(&shared, 1);
        begin(&shared, &[UID]);
        let mut counted = Vec::new();
        for down in [false, true, false, true] {
            if down {
                bytes.down(&shared, 10, 50);
            } else {
                bytes.up(&shared, 10, 50);
            }
            counted.push(shared.last_reading.load(Ordering::Relaxed));
        }
        let held: Vec<_> = end().iter().map(|r| r.wall_ms).collect();
        assert_eq!(held, counted);
        let seconds: Vec<_> = lock(&bytes.marks)
            .iter()
            .map(super::super::activity::Mark::second)
            .collect();
        let theirs: Vec<_> = held.iter().map(|wall| wall / 1_000).collect();
        assert_eq!(seconds, theirs);
        assert!(theirs.is_sorted_by(|a, b| a < b));
    }

    /// The guards cannot be held across a wait in a spawned task, as the burst trace's (`labtrace::tests`).
    #[test]
    fn the_guards_are_not_send() {
        trait AmbiguousIfSend<A> {
            fn some_item() {}
        }
        impl<T: ?Sized> AmbiguousIfSend<()> for T {}
        impl<T: ?Sized + Send> AmbiguousIfSend<u8> for T {}
        let _ = <Segment as AmbiguousIfSend<_>>::some_item;
        let _ = <IcmpError as AmbiguousIfSend<_>>::some_item;
    }

    /// A TCP packet for the test below: from `from` to `to`, with `flags` and `payload`, and a header of 32 bytes, as a
    /// phone's with timestamps, or a SYN's of 24.
    fn segment(
        (from, to): (SocketAddr, SocketAddr),
        flags: u8,
        payload: &[u8],
    ) -> io::Result<Vec<u8>> {
        let (SocketAddr::V4(from), SocketAddr::V4(to)) = (from, to) else {
            return Err(io::ErrorKind::InvalidInput.into());
        };
        let options = if flags & packet::SYN != 0 {
            [TcpOptionElement::MaximumSegmentSize(1_460)]
        } else {
            [TcpOptionElement::Timestamp(1, 2)]
        };
        let mut builder = PacketBuilder::ipv4(from.ip().octets(), to.ip().octets(), 64)
            .tcp(from.port(), to.port(), 7_000, 65_535)
            .options(&options)
            .map_err(|_| io::ErrorKind::InvalidInput)?;
        if flags & packet::ACK != 0 {
            builder = builder.ack(9_000);
        }
        if flags & packet::SYN != 0 {
            builder = builder.syn();
        }
        if flags & packet::FIN != 0 {
            builder = builder.fin();
        }
        if flags & packet::RST != 0 {
            builder = builder.rst();
        }
        let mut bytes = Vec::new();
        builder
            .write(&mut bytes, payload)
            .map_err(|_| io::ErrorKind::InvalidData)?;
        Ok(bytes)
    }

    /// Android as the test below plays it: every flow is one app's.
    struct OneApp;

    impl super::super::Platform for OneApp {
        fn owner(&self, _: u8, _: SocketAddr, _: SocketAddr) -> Option<u32> {
            Some(UID)
        }

        fn protect(&self, _: std::os::fd::RawFd) -> bool {
            true
        }

        fn log(&self, _: &[u8]) {}
    }

    /// A direct TCP connection's packets at the tunnel, through the engine's loop, with Android's stack played by the
    /// test: each is one record with its own payload and IP bytes, both ways: the SYN, counted when its server accepted,
    /// one sent again meanwhile not at all; the SYN-ACK, data, the same data sent again, bare acknowledgements, the FINs
    /// and the resets. The relay's own counts of the same bytes add none.
    #[tokio::test(flavor = "current_thread")]
    async fn each_tcp_packet_at_the_tunnel_is_one_record() -> io::Result<()> {
        const UP: u8 = 0;
        let (mut state, tunnel, _moving) = a_loop(4_000)?;
        let Some(shared) = Arc::get_mut(&mut state.shared) else {
            unreachable!("the loop's alone")
        };
        shared.platform = Arc::new(OneApp);
        let server = TcpListener::bind((Ipv4Addr::LOCALHOST, 0)).await?;
        let at = state.shared.addresses;
        let app = SocketAddr::from((at.tun4, 40_000));
        let to = server.local_addr()?;
        let through = async |mut bytes: Vec<u8>| -> io::Result<()> {
            let parsed = packet::parse(&bytes).map_err(|_| io::ErrorKind::InvalidData)?;
            state.tcp(&mut bytes, &parsed).await;
            Ok(())
        };
        // What the loop wrote to the tunnel: its ends.
        let written = async || -> io::Result<(SocketAddr, SocketAddr)> {
            let mut buffer = vec![0u8; 2_048];
            let n =
                tokio::time::timeout(Duration::from_secs(5), tunnel.recv(&mut buffer)).await??;
            let parsed = packet::parse(&buffer[..n]).map_err(|_| io::ErrorKind::InvalidData)?;
            Ok((parsed.source, parsed.destination))
        };
        begin(&state.shared, &[UID]);
        let mut expected = Vec::new();
        let short = |n: usize| u16::try_from(n).unwrap_or(0);

        // One that carries data, as TCP Fast Open's does.
        let syn = segment((app, to), packet::SYN, b"early")?;
        expected.push((UP, TCP, 5, short(syn.len())));
        through(syn.clone()).await?;
        through(syn).await?;
        let (fake, listener) = written().await?;
        assert_eq!(listener, SocketAddr::from((at.tun4, 4_000)));
        let segments = lock(&state.shared.wire).get(&fake.port()).cloned();
        let Some(bytes) = segments.and_then(|segments| segments.bytes) else {
            return Err(io::Error::other("no flow at the tunnel"));
        };

        let ack = packet::ACK;
        for (bits, flags, payload) in [
            (DOWN, packet::SYN | ack, 0),
            (UP, ack, 0),
            (UP, ack, 517),
            (UP, ack, 517),
            (DOWN, ack, 0),
            (DOWN, ack, 1_400),
            (DOWN, ack, 1_400),
            (UP, ack, 0),
            (UP, ack | packet::FIN, 3),
            (DOWN, ack | packet::FIN, 0),
            (UP, packet::RST, 0),
            (DOWN, packet::RST, 0),
        ] {
            let ends = if bits == UP {
                (app, to)
            } else {
                (listener, fake)
            };
            let packet = segment(ends, flags, &vec![0x5a; payload])?;
            expected.push((bits, TCP, short(payload), short(packet.len())));
            through(packet).await?;
            let ends = if bits == UP {
                (fake, listener)
            } else {
                (to, app)
            };
            assert_eq!(written().await?, ends);
            // The relay counts what it reads of it.
            if bits == UP {
                bytes.up(&state.shared, payload, 0);
            } else {
                bytes.down(&state.shared, payload, 0);
            }
        }
        let rows = end();
        assert_eq!(rows.iter().map(|r| r.what()).collect::<Vec<_>>(), expected);
        let wire = |bits| -> u64 {
            let of = expected.iter().filter(|e| e.0 == bits);
            of.map(|e| u64::from(e.3)).sum()
        };
        assert_eq!(bytes.now()[2..], [wire(UP), wire(DOWN)]);
        Ok(())
    }
}
