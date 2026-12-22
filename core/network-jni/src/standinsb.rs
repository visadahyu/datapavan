//! The JNI entry of option B's prototype switch (`datapavan_net`'s `standins-b` feature, `engine/standins_b.rs`),
//! under this crate's own `standins-b` feature, which only the lab's debug build turns on (android/network/build.gradle.kts,
//! -Pdatapavan.standInsB=true): the Kotlin object `StandInsB` of the network part's debug source set declares it, and
//! its release twin declares nothing. `verifyApkRelease` (android/app/build.gradle.kts) fails a release APK whose
//! library or code names it.

use jni::EnvUnowned;
use jni::errors::Error;
use jni::objects::{JClass, JString};

/// `StandInsB.nativeStandInsB(command)`: the running engine's answer to the lab's `standins-b` command `command`, the
/// words after the dump's own (`Engine::standins_b`); `standins-b no-engine` while none runs, when the command does
/// nothing.
// SAFETY: exported under the JNI name of the Kotlin method `external fun nativeStandInsB(command: String): String` of
// the object `StandInsB`.
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_visadahyu_datapavan_network_StandInsB_nativeStandInsB<'caller>(
    unowned_env: EnvUnowned<'caller>,
    _class: JClass<'caller>,
    command: JString<'caller>,
) -> JString<'caller> {
    super::entry(unowned_env, &mut |env| -> Result<_, Error> {
        let command = command.try_to_string(env).unwrap_or_default();
        JString::from_str(env, answer(&command))
    })
}

/// What a command gives, apart from JNI.
fn answer(command: &str) -> String {
    answer_of(super::engine().as_ref(), command)
}

/// What `command` gives the running `engine`, if one runs.
fn answer_of(engine: Option<&datapavan_net::Engine>, command: &str) -> String {
    engine.map_or_else(
        || "standins-b no-engine\n".to_owned(),
        |engine| engine.standins_b(command),
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    /// With no engine running, a command does nothing and says so. The commands' own effects are the engine's tests
    /// (`engine/standins_b.rs`).
    #[test]
    fn with_no_engine_a_command_says_so() {
        assert_eq!(answer_of(None, "mode forced"), "standins-b no-engine\n");
    }
}
