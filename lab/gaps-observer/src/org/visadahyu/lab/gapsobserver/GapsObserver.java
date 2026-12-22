package org.visadahyu.lab.gapsobserver;

import android.app.Activity;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.util.Log;

/**
 * Started by lab/run.sh with the extras "routes" (lab or all) and "apps" (lab or every): starts the reference
 * observer's VPN, which the run has allowed without the consent dialog (appops ACTIVATE_VPN, on its own emulator),
 * and closes. If Android still asks
 * for consent, it says so and starts nothing: the run accepts no dialog for anyone.
 *
 * Since M2 (ADR 0048's one-vpn) the extra "action" chooses what it does; without it, it starts, as before:
 * <ul>
 *   <li>"start": the same as no action;</li>
 *   <li>"prepare": calls VpnService.prepare, logs its result, and starts nothing;</li>
 *   <li>"establish": starts the VPN service whatever prepare would say, so that establish's own answer is logged;</li>
 *   <li>"stop": has the VPN service close the tunnel's descriptor and stop;</li>
 *   <li>"self-read": logs, for each VPN network getAllNetworks lists, getOwnerUid() (Android 11 and later) and the
 *       transport info's toString(), as this app reads them about itself;</li>
 *   <li>"mode" (M4, ADR 0048's lockdown): stores the mode named by the extras "routes" (lab or all) and "apps" (lab or
 *       every), which the VPN service takes whenever it is started without them, as Android starts an always-on VPN
 *       app; it starts nothing. The stored mode stays lab and lab until a run stores another, so that M1's and M2's
 *       steps, which never store one, see the observer as before.</li>
 * </ul>
 * Since M6 (the lab's phone) the start also takes "apps" as "peer" (the probe's peer alone), and hands on the extras "phone"
 * and "lifetime_s", the tunnel's fixed end (ObserverService). On a phone it starts nothing while any VPN is up.
 * Each of these logs "vpn pkg=&lt;package&gt; ..." lines (ObserverService.say), prepare's result included.
 */
public final class GapsObserver extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        String action = getIntent().getStringExtra("action");
        if ((action == null || action.equals("start")) && ObserverService.phone(getIntent()) && vpnUp()) {
            // prepare() takes the slot from the VPN that is up: on a phone that VPN is its owner's, and stays (M6).
            ObserverService.say(this, "action=start refused vpn=up");
        } else if (action == null || action.equals("start")) {
            Intent consent = VpnService.prepare(this);
            ObserverService.say(this, "action=start prepare=" + (consent == null ? "granted" : "consent-needed"));
            if (consent != null) {
                Log.i(ObserverService.TAG, "observer consent needed");
            } else {
                startService(service());
            }
        } else if (action.equals("prepare")) {
            ObserverService.say(this, "action=prepare prepare=" + (VpnService.prepare(this) == null ? "granted" : "consent-needed"));
        } else if (action.equals("establish")) {
            ObserverService.say(this, "action=establish");
            startService(service());
        } else if (action.equals("stop")) {
            ObserverService.say(this, "action=stop");
            startService(new Intent(this, ObserverService.class).putExtra("stop", true));
        } else if (action.equals("self-read")) {
            selfRead();
        } else if (action.equals("mode")) {
            String routes = "all".equals(getIntent().getStringExtra("routes")) ? "all" : "lab";
            String apps = "every".equals(getIntent().getStringExtra("apps")) ? "every" : "lab";
            boolean stored = ObserverService.storeMode(this, routes, apps);
            ObserverService.say(this, "action=mode routes=" + routes + " apps=" + apps + " stored=" + stored);
        } else {
            ObserverService.say(this, "action=" + ObserverService.word(action) + " unknown");
        }
        finish();
    }

    private Intent service() {
        Intent service = new Intent(this, ObserverService.class)
                .putExtra("routes", "all".equals(getIntent().getStringExtra("routes")) ? "all" : "lab")
                .putExtra("apps", ObserverService.takes(getIntent().getStringExtra("apps")));
        if (getIntent().getBooleanExtra("phone", false)) service.putExtra("phone", true);
        if (getIntent().hasExtra("lifetime_s")) service.putExtra("lifetime_s", getIntent().getIntExtra("lifetime_s", ObserverService.PHONE_LIFETIME_S));
        return service;
    }

    /** Whether any VPN network is there now, the last look before prepare(). */
    private boolean vpnUp() {
        ConnectivityManager connectivity = getSystemService(ConnectivityManager.class);
        for (Network network : connectivity.getAllNetworks()) {
            NetworkCapabilities caps = connectivity.getNetworkCapabilities(network);
            if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return true;
        }
        return false;
    }

    /** The control of M2's part 2: what Android tells this app about its own VPN network. */
    private void selfRead() {
        ConnectivityManager connectivity = getSystemService(ConnectivityManager.class);
        int vpns = 0;
        for (Network network : connectivity.getAllNetworks()) {
            NetworkCapabilities caps = connectivity.getNetworkCapabilities(network);
            if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue;
            vpns++;
            String owner;
            if (Build.VERSION.SDK_INT >= 30) {
                try {
                    owner = Integer.toString(caps.getOwnerUid());
                } catch (RuntimeException e) {
                    owner = "error:" + e.getClass().getSimpleName();
                }
            } else {
                owner = "unavailable-api" + Build.VERSION.SDK_INT;
            }
            ObserverService.say(this, "self-read network=" + network + " my_uid=" + Process.myUid() + " owner_uid=" + owner
                    + " transport_info=" + ObserverService.word(String.valueOf(caps.getTransportInfo())));
        }
        ObserverService.say(this, "self-read vpn_networks=" + vpns);
    }
}
