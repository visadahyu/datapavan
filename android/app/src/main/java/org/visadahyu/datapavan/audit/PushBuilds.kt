package org.visadahyu.datapavan.audit

/** A push service that an app can be built for (DESIGN §13.3, BH7). */
enum class PushBuild { GOOGLE, UNIFIED_PUSH, HUAWEI, AMAZON, XIAOMI }

/**
 * Which push services an app is built for, by the components it declares for their messages: the actions and their sources are in
 * docs/spikes/2026-12-bh7-own-connection.md ("What the manifest and Android tell"). Pure, so that the JVM tests hold it;
 * [AppCollector] asks Android once for each, for every app at once. It is all that a declaration says: a library may bring the
 * component into an app that never registers, and an app built for one may keep a connection of its own besides. Honor's, OPPO's
 * and vivo's are not among them, since their actions are known from others' guides alone.
 */
object PushBuilds {
    /**
     * A component that receives [push]'s messages: a service or a receiver for [action]; and, where [guard] is given, one that only
     * who holds that permission may reach, as that service's library declares it, since Android itself and others listen without.
     */
    data class Component(val push: PushBuild, val service: Boolean, val action: String, val guard: String? = null)

    val COMPONENTS = listOf(
        Component(PushBuild.GOOGLE, service = true, "com.google.firebase.MESSAGING_EVENT"),
        Component(PushBuild.GOOGLE, service = false, "com.google.android.c2dm.intent.RECEIVE", "com.google.android.c2dm.permission.SEND"),
        Component(PushBuild.UNIFIED_PUSH, service = false, "org.unifiedpush.android.connector.MESSAGE"),
        Component(PushBuild.UNIFIED_PUSH, service = true, "org.unifiedpush.android.connector.PUSH_EVENT"),
        Component(PushBuild.HUAWEI, service = true, "com.huawei.push.action.MESSAGING_EVENT"),
        Component(PushBuild.AMAZON, service = false, "com.amazon.device.messaging.intent.RECEIVE", "com.amazon.device.messaging.permission.SEND"),
        Component(PushBuild.XIAOMI, service = false, "com.xiaomi.mipush.RECEIVE_MESSAGE"),
    )

    /** What Android found for a component: the package that declares it, and the permission that guards it, if one does. */
    data class Found(val packageName: String, val permission: String?)

    /** By package, the push services it is built for, from what [found] gives for each of [COMPONENTS]. */
    fun of(found: (Component) -> List<Found>): Map<String, Set<PushBuild>> =
        COMPONENTS.flatMap { one -> found(one).filter { one.guard == null || it.permission == one.guard }.map { it.packageName to one.push } }
            .groupBy({ it.first }, { it.second }).mapValues { it.value.toSortedSet() }
}
