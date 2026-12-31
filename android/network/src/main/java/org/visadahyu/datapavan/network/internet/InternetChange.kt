package org.visadahyu.datapavan.network.internet

import android.content.Context
import android.content.Intent
import org.visadahyu.datapavan.network.LeftOut
import org.visadahyu.datapavan.network.NetworkVpnService

/**
 * A change of an app's internet (ADR 0067), kept and handed to the running tunnel. An app left out of the VPN that gets a choice is taken back in
 * (decision 6): the engine never sees an app outside, so a choice for one would say what does not hold.
 */
internal object InternetChange {
    fun change(context: Context, change: (InternetSettings) -> Unit) {
        val settings = InternetSettings.of(context)
        change(settings)
        val leftOut = LeftOut.of(context)
        val back = leftOut.apps.intersect(settings.choices().keys)
        if (back.isNotEmpty()) leftOut.apps = leftOut.apps - back
        if (!NetworkVpnService.running.value) {
            // What is installed from this moment on is new, though the VPN is off (ADR 0070, decision 3 (a)).
            org.visadahyu.datapavan.network.NetworkProcess.later { NewAppsPhone.begin(context.applicationContext) }
            return
        }
        try {
            context.startService(Intent(context, NetworkVpnService::class.java).setAction(NetworkVpnService.ACTION_APPLY_INTERNET).putExtra(NetworkVpnService.EXTRA_TAKES_BACK, back.isNotEmpty()))
        } catch (e: IllegalStateException) {
            // Android refused a start from the background: the running service hands the choices again at its next change.
        }
    }
}
