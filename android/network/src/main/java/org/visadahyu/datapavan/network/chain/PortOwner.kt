package org.visadahyu.datapavan.network.chain

/**
 * Who holds the tool's port, as Android names the owner of the network part's own connection to it (W9, the threat
 * model's fixes, C1; its audit's J1): asked of the tool's end, before any byte is written. Just after `connect()` returns
 * the tool's end may still be half-open in the kernel, which the socket lookup (inet_diag) names root's: root's 0 is
 * asked again, [TRIES] times, [PAUSE_MS] apart, then read as no owner, as the engine's own sessions read it
 * (`core/net/src/engine/chain.rs`, `OWNER_TRIES`). Android names an owner only to the VPN's own app, and only for an app
 * inside that VPN: with the VPN up, none means a tool left out of it, a port not on the phone, or the VPN not connected
 * yet, never the tool.
 */
object PortOwner {
    const val TRIES = 5
    const val PAUSE_MS = 20L

    /** The UID the kernel's socket lookup gives a half-open or TIME_WAIT end: root's. No app runs as root. */
    const val ROOT = 0

    /** Android's owner of the port's end by [ask], root's asked again; null when it named none, or root's still. */
    fun settled(ask: () -> Int?, pause: (Long) -> Unit = { Thread.sleep(it) }): Int? {
        var owner = ask()
        var tries = 0
        while (owner == ROOT && tries < TRIES) {
            pause(PAUSE_MS)
            tries++
            owner = ask()
        }
        return owner?.takeIf { it != ROOT }
    }
}
