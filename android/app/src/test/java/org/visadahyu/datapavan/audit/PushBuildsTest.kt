package org.visadahyu.datapavan.audit

import org.junit.Assert.assertEquals
import org.junit.Test

/** Which push services an app is built for, by the components it declares (DESIGN §13.3, BH7). */
class PushBuildsTest {
    private fun found(vararg of: Triple<String, String, String?>): Map<String, Set<PushBuild>> =
        PushBuilds.of { one -> of.filter { it.second == one.action }.map { PushBuilds.Found(it.first, it.third) } }

    private val google = "com.google.firebase.MESSAGING_EVENT"
    private val received = "com.google.android.c2dm.intent.RECEIVE"
    private val guard = "com.google.android.c2dm.permission.SEND"

    @Test
    fun anAppIsBuiltForThePushServicesWhoseComponentsItDeclares() {
        val built = found(
            Triple("a", google, null), Triple("a", received, guard), Triple("b", received, guard), Triple("c", "com.huawei.push.action.MESSAGING_EVENT", null),
            Triple("c", google, null), Triple("d", "org.unifiedpush.android.connector.MESSAGE", null), Triple("e", "org.unifiedpush.android.connector.PUSH_EVENT", null),
            Triple("f", "com.amazon.device.messaging.intent.RECEIVE", "com.amazon.device.messaging.permission.SEND"), Triple("g", "com.xiaomi.mipush.RECEIVE_MESSAGE", null),
        )
        assertEquals(
            mapOf(
                "a" to setOf(PushBuild.GOOGLE), "b" to setOf(PushBuild.GOOGLE), "c" to setOf(PushBuild.GOOGLE, PushBuild.HUAWEI), "d" to setOf(PushBuild.UNIFIED_PUSH),
                "e" to setOf(PushBuild.UNIFIED_PUSH), "f" to setOf(PushBuild.AMAZON), "g" to setOf(PushBuild.XIAOMI),
            ),
            built,
        )
    }

    /** A receiver that anyone may reach is not the push service's library's: Android itself has one for Google's action. */
    @Test
    fun aReceiverWithoutItsGuardIsNoSign() {
        assertEquals(
            emptyMap<String, Any>(),
            found(Triple("android", received, null), Triple("b", received, "com.example.OTHER"), Triple("c", "com.amazon.device.messaging.intent.RECEIVE", null)),
        )
    }

    /** The actions as the lab's fixtures declare them, which its reader found through Android's package manager on Android 10 to 16. */
    @Test
    fun theActionsAreTheLabs() {
        val fixture = java.io.File("../../lab/own-connection/fixture")
        val declared = listOf("push", "pushes").joinToString("") { java.io.File(fixture, "$it/AndroidManifest.xml").readText() }
        for (one in PushBuilds.COMPONENTS) assertEquals(one.action, true, "\"${one.action}\"" in declared)
        assertEquals(PushBuild.entries.toSet(), PushBuilds.COMPONENTS.map { it.push }.toSet())
    }
}
