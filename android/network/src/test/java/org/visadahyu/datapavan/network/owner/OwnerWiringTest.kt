package org.visadahyu.datapavan.network.owner

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Where the network part acts by what [Owners] says (ADR 0066), read in the sources: the rules themselves have their own
 * tests, but the service runs on a phone alone, and a rule that nothing calls holds nothing (the review's major 8). Each test
 * names what a place must do; `scripts/verify-owner-stages.sh` shows it done.
 */
class OwnerWiringTest {
    private val main = File("src/main/java/org/visadahyu/datapavan/network")
    private val service = code("NetworkVpnService.kt")

    /** A source file without its comments and with every run of white space as one space. */
    private fun code(name: String): String = File(main, name).readLines()
        .filterNot { it.trim().let { line -> line.startsWith("//") || line.startsWith("*") || line.startsWith("/*") } }
        .joinToString("\n") { it.replace("org.visadahyu.datapavan.network.", "").replace("owner.Owners", "Owners").replace("owner.OwnerStages", "OwnerStages") }

    /** The body of the service's function [name], from its line to the brace that closes it at the same depth. */
    private fun body(name: String, of: String = service): String {
        val start = Regex("(?m)^ *(?:(?:private|override|internal) )*fun ${Regex.escape(name)}\\(").findAll(of).single().range.first
        val depth = of.substring(start).takeWhile { it == ' ' }
        val end = of.indexOf("\n$depth}", start)
        return of.substring(start, end).replace(Regex("\\s+"), " ")
    }

    private fun String.has(vararg parts: String) = parts.fold(0) { from, part ->
        val at = indexOf(part, from)
        assertTrue("\"$part\" is not there, or not in its place, in: $this", at >= 0)
        at + part.length
    }

    /** Every chain the engine is handed says what flows without a name do, and [Owners] is told what was said. */
    @Test
    fun everyChainSaysWhatFlowsWithoutANameDo() {
        val chain = body("applyChain")
        chain.has(
            "ownersRules()",
            "if (held) {", "Engine.nativeChain(HELD_PROXY", "owners.handed = OwnerStages.Unnamed.NOWHERE", "return",
            "val held = ownersChained(if (settings.allApps) null else", "tool, held, udp = false",
            "Engine.nativeChain(\"\", 0", "owners.handed = OwnerStages.Unnamed.AS_BEFORE", "return",
            "val apps = ownersChained(if (settings.allApps) null else", "Engine.nativeChain( remembered.host", "apps, udp =",
        )
        assertEquals("a chain handed that the test does not know", 4, chain.split("Engine.nativeChain(").size - 1)
        assertEquals("and nowhere else, but the debug dump's", listOf("applyChain", "debugChain"), handing())
        body("ownersChained").has("val unnamed = owners.unnamed", "owners.handed = unnamed", "return OwnerStages.chained(chosen, unnamed, ::installedUids)")
    }

    /** The functions of the service that hand the engine a chain. */
    private fun handing(): List<String> {
        val found = mutableListOf<String>()
        var name = ""
        for (line in service.lines()) {
            Regex("^    (?:(?:private|override|internal) )*fun (\\w+)\\(").find(line)?.let { name = it.groupValues[1] }
            if ("Engine.nativeChain(" in line && name !in found) found += name
        }
        return found
    }

    /** The rules are the user's own, by which every answer goes: each from where the engine's own is. */
    @Test
    fun theRulesAreReadAsTheEngineIsHanded() {
        body("ownersRules").has(
            "tool = chain.on && (chain.allApps || chain.apps.isNotEmpty())", "tunnel = routedByTunnel", "BlockingSettings.of(this).on",
            "lockdown = vpnSettings()?.second ?: (TunnelState.known(this).second == true)", "udp = tool != null && chain.carriesUdp(tool)",
            "addresses.dns4", "addresses.dns6", "port = tool?.let { InetSocketAddress(InetAddress.getByName(it.host), it.port) }",
            "packageManager.getApplicationInfo(name, 0).uid", "toolPackage = tool?.packageName",
        )
        body("applyTunnels").has("handRoutes(state)")
        body("handRoutes").has("routedByTunnel = handed.isNotEmpty()", "ownersRules()", "Engine.nativeTunnelRoutes( handed")
    }

    /** The tunnel leaves out who [Owners] says, and says by UID whom it left out. */
    @Test
    fun theTunnelLeavesTheToolOut() {
        body("wantedSetup").has(
            "leavesWanted = if (held) NO_OWNER else owners.leaves",
            "OwnerStages.leftOut(held, leftOutTaken, owners.setting.toolPackage.takeIf { leavesWanted != NO_OWNER })",
        )
        body("establish").has("TunnelSetup.added(wanted.disallowedApps)", "builder.addDisallowedApplication(app)", "ownersAreSetUp(disallowed)")
        body("ownersAreSetUp").has(
            "owners.setUp(asked = leavesWanted, out = if (tool in disallowed && tool !in leftOutTaken) leavesWanted else NO_OWNER)",
        )
        // One that changes nothing says so too, or the turn would ask for it again each minute.
        body("setUpAgain").has("TunnelSetup.changesNothing(before, wanted, forRoutes)", "ownersAreSetUp(wanted.disallowedApps)", "return")
        body("ownersTurn").has(
            "if (!active || held) return", "ownersRules()", "OwnerStages.turn(", "leaves = { owners.leaves }", "asked = { owners.asked }",
            "unnamed = { owners.unnamed }", "handed = { owners.handed }", "hand = ::ownersHand", "setUp = ::ownersSetUp",
            "main.postDelayed(::ownersTurn, ownersLook, OWNERS_LOOK_MS)",
        )
        // The tool goes out at a quiet moment while Android is still asked, and all else at once; the user's own list waits on.
        body("ownersSetUp").has(
            "val waits = ownersWait()", "if (waits && quiet == null)",
            "lookForQuiet(it, forRoutes = true)", "if (!waits) setUpAgain(forRoutes = true)",
        )
        body("ownersWait").has("OwnerStages.waits(owners.leaves, owners.stage) && goesThroughAnother() != null")
        body("lookForQuiet").has("setUpAgain(forRoutes = forRoutes)", "ownersTurn()")
        // The routes first: an app moved from the tool to a configuration never goes directly in between.
        body("ownersHand").has("applyTunnels()", "applyChain()")
    }

    /** After each change that may move it, the turn is taken: a stage's, the chain's, a route's, the tool's, its UID's, a hold's end. */
    @Test
    fun theTurnIsTakenAfterEveryChange() {
        body("ownersChanged").has("if (owners.near && !owners.letThrough) applyInternet()", "ownersTurn()", "if (owners.near && !owners.covered) blocking.apply(full = false)", "owners.news()?.let", "OwnerWords.notice(this, it)")
        val commands = body("onStartCommand")
        commands.has("ACTION_APPLY_CHAIN -> if (active) applyRoutes().also { ownersTurn() }")
        commands.has("ACTION_APPLY_TUNNELS -> if (active) applyTunnels().also { ownersTurn() }")
        commands.has("ACTION_APPLY_BLOCKING -> if (active) {", "ownersRules()", "blocking.apply(full = full)")
        commands.has("ACTION_APPLY_LEFT_OUT -> if (active) changeLeftOut(")
        body("changeLeftOut").has("if (now) {", "setUpAgain()", "ownersTurn()")
        body("refreshChain").has("applyRoutes() else if (first) applyChain()", "ownersTurn()")
        body("followPackages").has("applyRoutes()", "ownersTurn()")
        body("releaseHold").has("applyRoutes()", "setUpAgain()", "ownersTurn()")
        body("followSettings").has("handRoutes = {", "applyRoutes()", "setUpAgain()", "ownersTurn()")
        body("toolRefused").has("Owners.portRefused()")
    }

    /** The count begins before the first question and ends with the tunnel, whose notice goes with it. */
    @Test
    fun theCountBeginsAndEndsWithTheTunnel() {
        body("start").has(
            "TunnelState.slotTaken(this)", "val alwaysOn = !HeldStart.byUser(intent?.action) && TunnelState.known(this).first == true",
            "TunnelState.heldReturn = holding && returning",
            "Owners.changed = { main.post(::ownersChanged) }", "Owners.begin(this, taken, alwaysOn)", "applyChain()", "applyTunnels()", "establish(wantedSetup())",
            "active = true", "ownersTurn()",
        )
        body("close").has("Frozen.thaw()", "Engine.nativeStop()", "Notices.show(this, Notices.Kind.OWNERS, false)", "Owners.ended()")
        // The wipe: before the store is emptied, so that nothing writes the count back.
        code("NetworkProcess.kt").has("Frozen.freeze(context)", "Owners.wiped()", "sealed.wipe()")
    }

    /** Every handover covers flows without a name, whatever the stage, and [Owners] is told once the engine has it. */
    @Test
    fun blockingAndTheSearchGoByIt() {
        val handover = code("blocking/BlockingHandover.kt")
        body("hand", handover).has("covered = Coverage.handed(read.covered)", "Engine.nativeBlocking(text)", "Owners.covered = true")
        assertEquals("a handover the test does not know", 1, handover.split("Engine.nativeBlocking(").size - 1)
        assertTrue("by no stage", "Owners.near" !in handover)
        code("chain/Tools.kt").has("private fun ownerOf(", "Owners.uid(connectivity, OsConstants.IPPROTO_TCP, local, remote, search = true)")
        body("ownerUid").has("Owners.uid(")
    }

    /** Nothing of the count is written while a tunnel runs on after a wipe or came back after one, nor on a phone that loses nothing. */
    @Test
    fun theCountLeavesNoTraceAfterAWipe() {
        val owners = java.io.File("src/main/java/org/visadahyu/datapavan/network/owner/Owners.kt").readText()
        assertTrue("settings.state == SealedSettings.State.OPEN && !TunnelState.leavesNoTrace" in owners)
        assertTrue("if (!TunnelState.leavesNoTrace && found.kept)" in owners)
        assertTrue("if (leak != null && !losing) return" in owners)
        val state = java.io.File("src/main/java/org/visadahyu/datapavan/network/TunnelState.kt").readText()
        assertTrue("internal val leavesNoTrace: Boolean get() = Frozen.on || heldReturn" in state)
    }
}
