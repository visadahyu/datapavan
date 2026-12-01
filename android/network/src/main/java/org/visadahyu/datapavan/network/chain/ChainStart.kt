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

    /** The UID handed as a held chain's tool when there is none: no app's. */
    const val NO_TOOL = Int.MAX_VALUE

    /**
     * The tool's UID a held chain is handed with ([Handed.HELD]): the remembered tool's ([remembered], its UID by
     * [uidOf]), so that while a search has not confirmed it yet its own connections and lookups go directly, as on every
     * start before C1, and are not held on the held way for up to two minutes (the review's E4); none ([NO_TOOL]) with no
     * tool remembered or one not installed. The held proxy carries no credentials and nothing answers on its port, and
     * the engine's own check of each session's owner refuses any session there, so no chained app's flow goes anywhere.
     */
    fun heldTool(remembered: String?, uidOf: (String) -> Int?): Int = remembered?.let(uidOf) ?: NO_TOOL

    /**
     * The tool a search found, if it may be used: while the network part's VPN is up ([vpnUp]), only one whose owner
     * Android named ([FoundTool.ownerConfirmed] true); an owner it could not name counts as not found. Without the VPN,
     * Android names no owner, and the tool found is remembered unconfirmed, for the next start to confirm.
     */
    fun usable(found: FoundTool?, vpnUp: Boolean): FoundTool? = found?.takeIf { !vpnUp || it.ownerConfirmed == true }

    /**
     * Whether the network screen may leave [packageName] out of the VPN: while the chain is on, never the chain's tool
     * ([chainTool]), nor any tool of the table installed here that the chain can go through ([installedTools]): under ADR
     * 0047's profile the chain's tool is not known until a search finds it, and a search never finds one left out (K J-3).
     */
    fun mayLeaveOut(packageName: String, chainOn: Boolean, chainTool: String?, installedTools: Collection<String> = emptyList()): Boolean =
        !(chainOn && (packageName == chainTool || packageName in installedTools))

    /**
     * The tool left out of the VPN that holds the chain, by its package, for the chain section's line to take it back in:
     * while the chain is on, the chain's tool ([chainTool]) where it is known and left out; where it is not known, as under
     * ADR 0047's profile before a search found it, the first of the table's installed tools ([installedTools], in the
     * table's order) that is left out ([leftOut]), since a search never finds a tool outside the VPN (K J-3).
     */
    fun toolLeftOut(chainOn: Boolean, chainTool: String?, installedTools: List<String>, leftOut: Set<String>): String? = when {
        !chainOn -> null
        chainTool != null -> chainTool.takeIf { it in leftOut }
        else -> installedTools.firstOrNull { it in leftOut }
    }
}
