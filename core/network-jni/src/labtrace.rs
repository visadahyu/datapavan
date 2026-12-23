//! The JNI entry of the lab's burst trace (`datapavan_net::engine::labtrace`), under this crate's own `lab-trace`
//! feature, which only the A40 real-apps lab's debug build turns on (android/network/build.gradle.kts): the Kotlin
//! object `LabTrace` of the network part's debug source set declares it, and its release twin declares nothing.
//! `verifyApkRelease` (android/app/build.gradle.kts) fails a release APK whose library or code names it. The shapes lab's
//! packet trace (`datapavan_net::engine::packettrace`, F2) is reached by the same function, so that every refusal of the
//! one is the other's too.

use datapavan_net::engine::{labtrace, packettrace};
use jni::EnvUnowned;
use jni::errors::Error;
use jni::objects::{JByteArray, JClass, JIntArray};
use jni::sys::{jint, jlong};

/// The commands, as `LabTrace` gives them.
const STATUS: jint = 0;
const START: jint = 1;
const STOP: jint = 2;
const DRAIN: jint = 3;
/// The same of the packet trace.
const PACKETS_STATUS: jint = 4;
const PACKETS_START: jint = 5;
const PACKETS_STOP: jint = 6;
const PACKETS_DRAIN: jint = 7;
/// What the engine's rule stated of the apps that kept a connection open (BH7's lab).
const KEPT: jint = 8;

/// `LabTrace.nativeLabTrace(command, argument, uids)`: `0` the trace's status, `1` starts it afresh with room for
/// `argument` events (bounded by the trace), `2` stops it, each giving the status after it, 16 bytes
/// (`labtrace::Status::bytes`); `3` drains it, giving the lab's file of the events since the last drain. `4` to `7` ask
/// the same of the packet trace, whose status is 20 bytes (`packettrace::Status::bytes`). Its start is of the apps `uids`
/// alone, which no other command reads, and gives an empty array where it is refused, as without one; its drain gives an
/// empty array where it has no file. `8` gives the lines of `labtrace::kept`. Any other command gives an empty array and does
/// nothing.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeLabTrace(command: Int, argument: Long,
// uids: IntArray): ByteArray` of the object `LabTrace`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_LabTrace_nativeLabTrace<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    command: jint,
    argument: jlong,
    uids: JIntArray<'caller>,
) -> JByteArray<'caller> {
    super::entry(unowned_env, &mut |env| -> Result<_, Error> {
        let mut apps = vec![0; uids.len(env)?];
        uids.get_region(env, 0, &mut apps)?;
        env.byte_array_from_slice(&answer(command, argument, &apps))
    })
}

/// What a command gives, apart from JNI.
fn answer(command: jint, argument: jlong, uids: &[jint]) -> Vec<u8> {
    let capacity = u32::try_from(argument.max(0)).unwrap_or(u32::MAX);
    match command {
        STATUS => labtrace::status().bytes().to_vec(),
        START => labtrace::start(capacity).bytes().to_vec(),
        STOP => labtrace::stop().bytes().to_vec(),
        DRAIN => labtrace::drain(),
        PACKETS_STATUS => packettrace::status().bytes().to_vec(),
        PACKETS_START => {
            // What is no UID is no app's, which refuses the start whole.
            let uid = |&uid| u32::try_from(uid).unwrap_or(labtrace::NO_UID);
            let uids: Vec<u32> = uids.iter().map(uid).collect();
            packettrace::start(&uids, capacity).map_or_else(Vec::new, |s| s.bytes().to_vec())
        }
        PACKETS_STOP => packettrace::stop().bytes().to_vec(),
        PACKETS_DRAIN => packettrace::drain(),
        KEPT => labtrace::kept(),
        _ => Vec::new(),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use datapavan_net::engine::{Addresses, Limits};
    use datapavan_net::{Config, Engine, Platform};
    use std::net::SocketAddr;
    use std::os::fd::{OwnedFd, RawFd};
    use std::sync::Arc;

    struct NoApp;

    impl Platform for NoApp {
        fn owner(&self, _: u8, _: SocketAddr, _: SocketAddr) -> Option<u32> {
            None
        }

        fn protect(&self, _: RawFd) -> bool {
            true
        }

        fn log(&self, _: &[u8]) {}
    }

    /// The commands as `LabTrace` gives them: the status after each, and a drain's file; nothing for another. One test
    /// alone, since the trace is the process's and no other test of this crate starts or stops it; the others' fresh
    /// engines write their epochs' markers into it while it runs, as this test's own engine does, so the file holds
    /// markers, and nothing else.
    #[test]
    fn the_commands_give_the_status_and_the_file() -> std::io::Result<()> {
        let word = |bytes: &[u8], at: usize| {
            u32::from_le_bytes([bytes[at], bytes[at + 1], bytes[at + 2], bytes[at + 3]])
        };
        let answer = |command, argument| super::answer(command, argument, &[]);
        let started = answer(START, 1_000);
        assert_eq!(started.len(), 16);
        assert_eq!((word(&started, 0), word(&started, 8)), (1, 1_000));
        assert_eq!(word(&answer(START, -5), 8), 1, "at least one event");
        assert_eq!(
            word(&answer(START, i64::MAX), 8),
            labtrace::MAX_CAPACITY,
            "at most the trace's bound"
        );
        assert_eq!(word(&answer(STATUS, 0), 0), 1);
        let (end, _tunnel) = std::os::unix::net::UnixDatagram::pair()?;
        end.set_nonblocking(true)?;
        let config = Config {
            limits: Limits::default(),
            mtu: 1500,
            keep_flows: 0,
            addresses: Addresses::COMMON,
        };
        Engine::start(OwnedFd::from(end), config, Arc::new(NoApp), None)?.stop();
        let file = answer(DRAIN, 0);
        assert_eq!(&file[..4], b"DPLT");
        let count = word(&file, 28) as usize;
        assert!(count >= 1, "this test's engine's marker");
        assert_eq!(file.len(), labtrace::HEADER + labtrace::RECORD * count);
        for record in file[labtrace::HEADER..].chunks(labtrace::RECORD) {
            let mut flow = [0; 8];
            flow.copy_from_slice(&record[4..12]);
            assert_eq!(
                (u64::from_le_bytes(flow), word(record, 12)),
                (labtrace::MARKER, labtrace::NO_UID),
                "a fresh start's marker, and nothing else"
            );
        }
        assert_eq!(word(&answer(STOP, 0), 0), 0);
        assert_eq!(answer(8, 0), Vec::<u8>::new());
        assert_eq!(answer(-1, 0), Vec::<u8>::new());
        Ok(())
    }

    /// The packet trace's commands, as the burst trace's above: this test's engine's marker in its file, and markers
    /// alone, since the other tests' engines carry nothing; one file more once it is stopped, then none.
    #[test]
    fn the_packet_traces_commands_give_the_status_and_the_file() -> std::io::Result<()> {
        let word = |bytes: &[u8], at: usize| {
            u32::from_le_bytes([bytes[at], bytes[at + 1], bytes[at + 2], bytes[at + 3]])
        };
        let start = |capacity, uids: &[jint]| super::answer(PACKETS_START, capacity, uids);
        let answer = |command, argument| super::answer(command, argument, &[]);
        for refused in [&[][..], &[-1], &[10_123, -1], &[10_123; 17]] {
            assert_eq!(start(1_000, refused), Vec::<u8>::new(), "{refused:?}");
        }
        assert_eq!(answer(PACKETS_DRAIN, 0), Vec::<u8>::new(), "never started");
        let started = start(i64::MAX, &[10_123]);
        assert_eq!(
            (word(&started, 0), word(&started, 8)),
            (1, packettrace::MAX_CAPACITY)
        );
        assert_eq!(word(&start(1_000, &[10_123, 10_124]), 8), 1_000);
        let (end, _tunnel) = std::os::unix::net::UnixDatagram::pair()?;
        end.set_nonblocking(true)?;
        let config = Config {
            limits: Limits::default(),
            mtu: 1500,
            keep_flows: 0,
            addresses: Addresses::COMMON,
        };
        Engine::start(OwnedFd::from(end), config, Arc::new(NoApp), None)?.stop();
        let status = answer(PACKETS_STATUS, 0);
        assert_eq!((status.len(), word(&status, 0)), (20, 1));
        assert!(word(&status, 4) >= 1 && word(&status, 12) >= 1);
        assert_eq!(word(&status, 16), 0, "no other app's packet");
        let file = answer(PACKETS_DRAIN, 0);
        assert_eq!(&file[..4], b"DPSH");
        let count = word(&file, 28) as usize;
        assert!(count >= 1, "this test's engine's marker");
        assert_eq!(
            file.len(),
            packettrace::HEADER + packettrace::RECORD * count
        );
        for record in file[packettrace::HEADER..].chunks(packettrace::RECORD) {
            assert_eq!(record[32], packettrace::MARKER);
            assert_eq!(record[28..30], packettrace::FRESH_ENGINE.to_le_bytes());
        }
        assert_eq!(word(&answer(PACKETS_STOP, 0), 0), 0);
        assert_eq!(answer(PACKETS_DRAIN, 0)[..4], *b"DPSH");
        assert_eq!(answer(PACKETS_DRAIN, 0), Vec::<u8>::new());
        Ok(())
    }
}
