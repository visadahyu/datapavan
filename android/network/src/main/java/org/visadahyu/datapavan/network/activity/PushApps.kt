package org.visadahyu.datapavan.network.activity

import android.content.Context
import android.content.Intent
import org.visadahyu.datapavan.audit.ServiceNeeds
import org.visadahyu.datapavan.audit.ServiceState

/** What an app is to other apps' push messages, as far as the phone shows it (DESIGN §13.3, BH7). */
internal enum class PushApp {
    /** Google Play services, signed as Google signs it: the push service that most apps are built for. */
    GOOGLE,

    /** An app under its name that Datapavan cannot confirm to be Google's, as microG is. Anyone can take the name on a phone without it. */
    GOOGLE_NAME,

    /** Huawei's HMS Core, signed as Huawei signs it. */
    HUAWEI,

    /** It declares that it can be a push service for other apps (UnifiedPush), which any app can. */
    UNIFIED_PUSH,
}

/** Which apps are push services, by package: pure, so that the JVM tests hold it; [read] asks the phone. */
internal object PushApps {
    /** The action by which an app asks a UnifiedPush distributor for messages (unifiedpush.org, AND_3). */
    const val DISTRIBUTOR = "org.unifiedpush.android.distributor.REGISTER"

    private const val GOOGLE = "google-play-services"
    private const val HUAWEI = "hms-core"

    /** From the state of each service of [ServiceNeeds], the [packages] of each, and the apps that declare [distributors]. */
    fun of(states: Map<String, ServiceState>, packages: Map<String, List<String>>, distributors: Set<String>): Map<String, PushApp> {
        fun named(service: String, push: PushApp?) = push?.let { packages[service].orEmpty().associateWith { push } }.orEmpty()
        val google = when (states[GOOGLE]) {
            ServiceState.GENUINE -> PushApp.GOOGLE
            ServiceState.SUBSTITUTE -> PushApp.GOOGLE_NAME
            else -> null
        }
        // Of an app under Huawei's name with another signature nothing is said: no app is known to stand in for it.
        val huawei = PushApp.HUAWEI.takeIf { states[HUAWEI] == ServiceState.GENUINE }
        return distributors.associateWith { PushApp.UNIFIED_PUSH } + named(HUAWEI, huawei) + named(GOOGLE, google)
    }

    /** The push services on this phone, by [needs], the services' names and certificates in the data pack. */
    fun read(context: Context, needs: ServiceNeeds): Map<String, PushApp> {
        val distributors = context.packageManager.queryBroadcastReceivers(Intent(DISTRIBUTOR), 0)
            .mapNotNull { it.activityInfo?.packageName }.toSet()
        return of(needs.read(context), needs.services.mapValues { it.value.packages }, distributors)
    }
}
