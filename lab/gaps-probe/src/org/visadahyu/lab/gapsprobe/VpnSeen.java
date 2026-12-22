package org.visadahyu.lab.gapsprobe;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * vpn-seen: what an app with ACCESS_NETWORK_STATE, a normal permission, sees of a VPN. The step names
 * the phase: "none" (no VPN), "inside" (in the network part's tunnel) or "left-out" (excluded from it). One line for
 * the app's own network, one for each network getAllNetworks lists, one for each interface. On a phone the addresses are
 * those of the network it is on: there the interface's name and addresses are printed for a VPN's own interfaces only (TunnelName), without
 * link-local ones, and an address that is not the lab's observer's own is "other"; for a network on any other
 * interface its transports and how many addresses of each family, routes and DNS servers it has; the other interfaces
 * are one line, counted.
 */
final class VpnSeen {
    private VpnSeen() {}

    static void run(Context context, String phase, boolean phone) throws Exception {
        ConnectivityManager connectivity = context.getSystemService(ConnectivityManager.class);
        GapsProbe.out("vpn-seen", phase, "active " + describe(connectivity, connectivity.getActiveNetwork(), phone));
        for (Network network : connectivity.getAllNetworks()) {
            GapsProbe.out("vpn-seen", phase, "network " + describe(connectivity, network, phone));
        }
        int others = 0;
        int v4 = 0;
        int v6 = 0;
        for (NetworkInterface face : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            if (phone && !TunnelName.vpn(face.getName())) {
                others++;
                for (InterfaceAddress address : face.getInterfaceAddresses()) {
                    if (address.getAddress() instanceof Inet4Address) v4++; else v6++;
                }
                continue;
            }
            List<String> addresses = new ArrayList<>();
            for (InterfaceAddress address : face.getInterfaceAddresses()) {
                if (phone && address.getAddress().isLinkLocalAddress()) continue;
                if (phone && !labs(address.getAddress())) addresses.add("other");
                else addresses.add(address.getAddress().getHostAddress() + "/" + address.getNetworkPrefixLength());
            }
            GapsProbe.out("vpn-seen", phase, "interface name=" + face.getName() + " up=" + face.isUp()
                    + " addresses=" + list(addresses));
        }
        if (phone) GapsProbe.out("vpn-seen", phase, "interface other count=" + others + " v4=" + v4 + " v6=" + v6);
    }

    /** An address of the lab's observer (lab/gaps-observer): its tunnel's or its DNS address, never a network's. */
    private static boolean labs(InetAddress address) {
        String text = address.getHostAddress();
        return text.startsWith("10.222.0.") || text.startsWith("fd00:2:fd00:2:fd00:2:fd00:");
    }

    private static String describe(ConnectivityManager connectivity, Network network, boolean phone) {
        if (network == null) return "none";
        NetworkCapabilities caps = connectivity.getNetworkCapabilities(network);
        LinkProperties link = connectivity.getLinkProperties(network);
        List<String> transports = new ArrayList<>();
        if (caps != null) {
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) transports.add("vpn");
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) transports.add("wifi");
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) transports.add("cellular");
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) transports.add("ethernet");
        }
        String line = "transports=" + (caps == null ? "unreadable" : list(transports))
                + " not_vpn=" + (caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN));
        if (link == null) return line + " link=unreadable";
        if (phone && !TunnelName.vpn(link.getInterfaceName())) {
            int v4 = 0;
            for (LinkAddress address : link.getLinkAddresses()) if (address.getAddress() instanceof Inet4Address) v4++;
            return line + " iface=other v4=" + v4 + " v6=" + (link.getLinkAddresses().size() - v4) + " routes=" + link.getRoutes().size()
                    + " dns_servers=" + link.getDnsServers().size();
        }
        List<String> addresses = new ArrayList<>();
        for (LinkAddress address : link.getLinkAddresses()) addresses.add(phone && !labs(address.getAddress()) ? "other" : address.toString());
        List<String> dns = new ArrayList<>();
        for (InetAddress server : link.getDnsServers()) dns.add(phone && !labs(server) ? "other" : server.getHostAddress());
        return line + " iface=" + link.getInterfaceName() + " addresses=" + list(addresses)
                + " routes=" + link.getRoutes().size() + " dns=" + list(dns);
    }

    private static String list(List<String> values) {
        return values.isEmpty() ? "-" : GapsProbe.word(String.join(",", values));
    }
}
