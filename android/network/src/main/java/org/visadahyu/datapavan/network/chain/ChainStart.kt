package org.visadahyu.datapavan.network.chain

/**
 * What the network part hands the engine for the chain, and which search it trusts (W9, the threat model's fixes, C1; its
 * audit's J2 and J3), as pure functions the JVM tests hold. The engine itself asks Android who owns the tool's port before
 * each SOCKS5 session and refuses any other owner; these rules keep the network part from handing it, or showing, a tool
 * that no search confirmed.
 */
object ChainStart {
    /** What [handed] says the chain is in the engine. */
    enum class Handed {
        /** No chain: every app its own way. */
        OFF,

        /** The chosen apps held, on a port nothing answers on: none goes directly, none through anything. */
        HELD,

        /** The remembered tool's proxy, its UID and password. */
        TOOL,
    }

    /**
     * The chain for a tunnel whose chain is [on], with a tool [remembered] or not: held while no search in this run has
     * confirmed the tool's owner ([confirmed]), so that at a start the remembered port is not used before Android named
     * the tool behind it, and held while the tool is left out of the VPN ([toolLeftOut]), since Android names the owner of
     * no app outside it and every session would be refused: the network screen says to take the tool back in.
     */
    fun handed(on: Boolean, remembered: Boolean, confirmed: Boolean, toolLeftOut: Boolean): Handed = when {
        !on -> Handed.OFF
        !remembered || toolLeftOut || !confirmed -> Handed.HELD
        else -> Handed.TOOL
    }

    /**
     * The tool a search found, if it may be used: while the network part's VPN is up ([vpnUp]), only one whose owner
     * Android named ([FoundTool.ownerConfirmed] true); an owner it could not name counts as not found. Without the VPN,
     * Android names no owner, and the tool found is remembered unconfirmed, for the next start to confirm.
     */
    fun usable(found: FoundTool?, vpnUp: Boolean): FoundTool? = found?.takeIf { !vpnUp || it.ownerConfirmed == true }

    /** Whether the network screen may leave [packageName] out of the VPN: never the chain's tool while the chain is on. */
    fun mayLeaveOut(packageName: String, chainOn: Boolean, chainTool: String?): Boolean = !(chainOn && packageName == chainTool)
}
