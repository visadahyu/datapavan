package org.visadahyu.lab.gapsprobe;

/**
 * The names Android gives a VPN's interface: "tun" and a number (its VPN code's "tun%d"), exactly. A phone's kernel may list
 * others that begin so, such as "tunl0", the IP-in-IP module's own, which is there with no VPN at all (M6). It has nothing of
 * Android's, so that lab/gaps-tools tests it.
 */
public final class TunnelName {
    private TunnelName() {}

    public static boolean vpn(String name) {
        return name != null && name.matches("tun[0-9]+");
    }
}
