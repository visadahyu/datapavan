package org.visadahyu.datapavan.network.activity

import android.content.Context
import org.visadahyu.datapavan.network.Engine
import org.visadahyu.datapavan.network.Frozen
import org.visadahyu.datapavan.network.NetworkVpnService
import org.visadahyu.datapavan.network.PrivateDns
import org.visadahyu.datapavan.network.chain.ChainSettings
import org.visadahyu.datapavan.network.dns.DnsSettings
import org.visadahyu.datapavan.network.dns.DnsStatus
import org.visadahyu.datapavan.network.internet.InternetChoice
import org.visadahyu.datapavan.network.owner.Owners
import org.visadahyu.datapavan.network.proxy.ProxyContext
import org.visadahyu.datapavan.network.tunnel.TunnelStates
import org.visadahyu.datapavan.network.tunnel.TunnelStore
import org.visadahyu.datapavan.network.ui.Account
import org.visadahyu.datapavan.network.ui.AppAccount
import org.visadahyu.datapavan.network.ui.AppWay
import org.visadahyu.datapavan.network.ui.BlockingView
import org.visadahyu.datapavan.network.ui.Cause
import org.visadahyu.datapavan.network.ui.HelpFacts
import org.visadahyu.datapavan.network.ui.PhoneNow
import org.visadahyu.datapavan.network.ui.causes
import org.visadahyu.datapavan.network.ui.namesRefused
import org.visadahyu.datapavan.network.ui.offUncovers
import org.visadahyu.datapavan.network.ui.refusesNow

/**
 * Reads what [AppAccount] tells by, at one look (ADR 0073): the engine's live view, the tries held beside it ([TriedPlaces]), and what the network part knows of the phone,
 * of its settings and of the configuration that the app goes through. All of it from this process, and nothing of it kept. Off the main thread.
 */
internal class AccountReader(private val context: Context) {
    /** Of [app], which goes [way], and is a circumvention tool or not ([tool]), with the settings as just read, [blocking]; null while no tunnel runs. */
    fun read(app: AppNames.Named, tool: Boolean, way: AppWay, blocking: BlockingView): Account? {
        val uid = app.uid ?: return null
        val held = TriedPlaces.current.held() ?: return null
        val snapshot = Snapshot.parse(Engine.nativeActivity()) ?: return null
        val internet = blocking.internet.of(uid, app.packages)
        val limited = Cause.INTERNET in causes(internet, blocking.internet, trackers = false, way, namesHeld = false)
        val names = DnsStatus.parse(Engine.nativeDnsStatus())
        val network = NetworkVpnService.beneath.value
        val says = NetworkVpnService.androidSays()
        val around = ProxyContext.state.value
        val asked = AppAccount.Asked(
            uid, way, snapshot, held, asks = Owners.asks, together = app.packages.size > 1,
            // A lookup that is refused leaves no record, only a count since the live view was cleared last. What was refused by "No internet" is refused still; of a limit that
            // holds only at times the count tells nothing of now, and the records of these minutes do.
            limits = limited && internet.choice.plain().use == InternetChoice.Use.NEVER && (internet.tries ?: 0) > 0,
            blocks = refusesNow(blocking, uid, app.packages), namesRefused = namesRefused(blocking, uid, app.packages),
            carriers = around.carriers.keys + listOfNotNull(around.pacHandler),
            phone = PhoneNow(
                network, signIn = says?.signIn == true, unconfirmed = says?.unconfirmed, namesOut = names.failingSeconds,
                provider = NetworkVpnService.privateDns.value is PrivateDns.Strict, ownHeld = NetworkVpnService.ownHeld, tunnel = tunnel(way),
            ),
        )
        return AppAccount.of(asked, helps(app, tool, network, names, blocking))
    }

    /** The state of the configuration that an app goes through, as the network screen says it; null for an app that goes another way, and where none can be read. */
    private fun tunnel(way: AppWay): TunnelStates.Kind? {
        val slot = (way as? AppWay.Tunnel)?.slot ?: return null
        return TunnelStates.kind(TunnelStates.shown(running = true, TunnelStore.of(context).name(slot), TunnelStates.read(Engine.nativeTunnelStates())[slot]))
    }

    private fun helps(app: AppNames.Named, tool: Boolean, network: Boolean, names: DnsStatus, blocking: BlockingView): HelpFacts {
        val chain = ChainSettings.of(context)
        val chosen = chain.lastTool?.packageName
        val tunnelled = try {
            TunnelStore.of(context).state().routes.isNotEmpty()
        } catch (e: java.io.IOException) {
            null
        } catch (e: java.security.GeneralSecurityException) {
            null
        }
        return HelpFacts(
            network, tool = chain.on && chosen != null, isTool = tool || chosen in app.packages, lockdown = NetworkVpnService.vpnSettings()?.second, ownHeld = NetworkVpnService.ownHeld,
            // After a wipe the running tunnel goes on by what the stores no longer say ([Frozen]).
            uncovers = Frozen.on || offUncovers(
                chained = chain.on && (chain.allApps || chain.apps.isNotEmpty()), tunnelled = tunnelled,
                // A choice that could not be read is one all the same.
                limited = blocking.internet.limits || blocking.internet.unread > 0, onlyOdoh = names.onlyOdoh || DnsSettings.of(context).onlyOdoh,
            ),
        )
    }
}
