//! The JNI entry of the lab's burst trace (`datapavan_net::engine::labtrace`), under this crate's own `lab-trace`
//! feature, which only the A40 real-apps lab's debug build turns on (android/network/build.gradle.kts): the Kotlin
//! object `LabTrace` of the network part's debug source set declares it, and its release twin declares nothing.
//! `verifyApkRelease` (android/app/build.gradle.kts) fails a release APK whose library or code names it.

use datapavan_net::engine::labtrace;
use jni::EnvUnowned;
use jni::errors::Error;
use jni::objects::{JByteArray, JClass};
use jni::sys::{jint, jlong};

/// The commands, as `LabTrace` gives them.
const STATUS: jint = 0;
const START: jint = 1;
const STOP: jint = 2;
const DRAIN: jint = 3;

/// `LabTrace.nativeLabTrace(command, argument)`: `0` the trace's status, `1` starts it afresh with room for
/// `argument` events (bounded by the trace), `2` stops it, each giving the status after it, 16 bytes
/// (`labtrace::Status::bytes`); `3` drains it, giving the lab's file of the events since the last drain. Any other
/// command gives an empty array and does nothing.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeLabTrace(command: Int, argument: Long):
// ByteArray` of the object `LabTrace`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_LabTrace_nativeLabTrace<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    command: jint,
    argument: jlong,
) -> JByteArray<'caller> {
    super::entry(unowned_env, &mut |env| -> Result<_, Error> {
        env.byte_array_from_slice(&answer(command, argument))
    })
}

/// What a command gives, apart from JNI.
fn answer(command: jint, argument: jlong) -> Vec<u8> {
    match command {
        STATUS => labtrace::status().bytes().to_vec(),
        START => labtrace::start(u32::try_from(argument.max(0)).unwrap_or(u32::MAX))
            .bytes()
            .to_vec(),
        STOP => labtrace::stop().bytes().to_vec(),
        DRAIN => labtrace::drain(),
        _ => Vec::new(),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// The commands as `LabTrace` gives them: the status after each, and a drain's file; nothing for another. One test
    /// alone, since the trace is the process's and no other test of this crate starts it.
    #[test]
    fn the_commands_give_the_status_and_the_file() {
        let word = |bytes: &[u8], at: usize| {
            u32::from_le_bytes([bytes[at], bytes[at + 1], bytes[at + 2], bytes[at + 3]])
        };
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
        let file = answer(DRAIN, 0);
        assert_eq!((&file[..4], file.len()), (&b"DPLT"[..], labtrace::HEADER));
        assert_eq!(word(&answer(STOP, 0), 0), 0);
        assert_eq!(answer(4, 0), Vec::<u8>::new());
        assert_eq!(answer(-1, 0), Vec::<u8>::new());
    }
}
