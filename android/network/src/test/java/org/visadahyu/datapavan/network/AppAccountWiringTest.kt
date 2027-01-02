package org.visadahyu.datapavan.network

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Where what "This app does not work" says (ADR 0073; its rule is held by AppAccountTest, what it is read from by TriedPlacesTest) is tied to the service, to the clears and to
 * the page, read in the sources: those run on a phone alone. `scripts/app-account.sh` shows it done.
 */
class AppAccountWiringTest {
    private val sources = File("src/main/java/org/visadahyu/datapavan/network")
    private fun source(name: String) = File(sources, name).readLines().filterNot { it.trim().let { line -> line.startsWith("//") || line.startsWith("*") || line.startsWith("/*") } }

    private fun List<String>.body(start: String): String {
        val from = indexOfFirst { start in it }
        assertTrue("no $start", from >= 0)
        val indent = this[from].takeWhile { it == ' ' }
        return drop(from).let { rest -> rest.take(1 + rest.drop(1).indexOfFirst { it == "$indent}" }) }.joinToString(" ") { it.trim() }
    }

    private fun String.has(vararg parts: String) = parts.fold(0) { from, part ->
        val at = indexOf(part, from)
        assertTrue("\"$part\" is not there, or not in its place, in: $this", at >= 0)
        at + part.length
    }

    private val tried = "org.visadahyu.datapavan.network.activity.TriedPlaces.current"

    /** The records come whatever the log keeps, and every one of them is handed on: nothing stands before it. */
    @Test
    fun theTriesComeWithEveryBatchAndGoWithTheTunnel() {
        val service = source("NetworkVpnService.kt")
        assertEquals(
            "fun logRecords(batch: ByteArray) { ConnectionLog.of(this).write(batch) org.visadahyu.datapavan.network.activity.BaselineStore.of(this).take(batch) $tried.take(batch)",
            service.body("fun logRecords(batch: ByteArray)"),
        )
        // Once the tunnel runs, and not again at a new engine of the same one; after the engine's last batch at the end.
        service.joinToString(" ") { it.trim() }.has("active = true $tried.begin() state.value = true")
        service.body("private fun close()").has("Engine.nativeStop()", "$tried.end()")
        service.body("private fun takeLeftOut()").has("$tried.returned((leftOutTaken - now).mapNotNull(::uidOfApp))", "leftOutTaken = now")
        service.joinToString(" ") { it.trim() }.has("DayMarks.current) { $tried.look() Engine.nativeStates(it) }")
    }

    /** Under "Keep nothing on this phone" at each screen-off and screen-on, and at a wipe; the page's own copy with it. */
    @Test
    fun theTriesAndThePagesCopyGoWithTheLiveView() {
        source("NetworkProcess.kt").body("internal fun forgetLive(").has("Engine.nativeClearActivity()", "$tried.forget()", "forgetsFlow.update")
        val now = source("NowActivity.kt")
        now.body("private fun dropCopy()").has("sending = null, account = null")
        assertTrue("NetworkProcess.forgets.drop(1).collect { history.value = history.value?.copy(account = null) }" in now.joinToString(" ") { it.trim() })
        now.body("private suspend fun refreshLook()").has(
            "val screen = NetworkProcess.screen.value", "val forgets = NetworkProcess.forgets.value", "LockGate.screenCleared(this, screen)", "return", "withContext(worker)",
            "if (cleared(screen) || NetworkProcess.forgets.value != forgets || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return", "account = account",
        )
    }

    /** In no file, no saved state, no log and no dump: what names them is these places, and none of them writes. */
    @Test
    fun theTriesAreReadInOnePlaceAndWrittenNowhere() {
        val named = sources.walk().filter { it.extension == "kt" && "TriedPlaces.current" in it.readText() }.map { it.name }.toList().sorted()
        assertEquals(listOf("AccountReader.kt", "NetworkProcess.kt", "NetworkVpnService.kt"), named)
        val service = source("NetworkVpnService.kt")
        assertEquals("the five ties above and no dump's", 5, service.count { "TriedPlaces" in it })
        assertFalse("account" in source("NowActivity.kt").body("override fun onSaveInstanceState("))
        for (file in listOf("activity/TriedPlaces.kt", "activity/AccountReader.kt", "ui/AppAccount.kt")) {
            for (word in listOf("Log.", "File(", "edit {", "println", "Bundle", "SealedSettings")) assertFalse("$file $word", source(file).any { word in it })
        }
        assertFalse("the rule knows no Android", source("ui/AppAccount.kt").any { it.startsWith("import android") })
    }

    /** It is made as the page opens and at "Look again", and by nothing that runs each second (decision 11). */
    @Test
    fun theAccountStandsStill() {
        val now = source("NowActivity.kt")
        assertEquals(listOf("lifecycleScope.launch { refreshLook() }", "if (open && history.value?.let { it.looks && it.account == null } == true) refreshLook()"), now.map(String::trim).filter { "refreshLook()" in it && "fun " !in it }.sortedDescending())
        assertFalse("account" in now.body("private suspend fun refreshSending()"))
        now.body("private fun look()").has("copy(looks = true)", "refreshLook()")
        // Another day, or the same page read again, leaves it.
        now.body("private fun openHistory(").has("looks = before?.looks == true, account = before?.account")
        val page = source("ui/NotWorking.kt")
        assertEquals("the page's opening and the button", 2, page.count { "onLook()" in it || "onClick = onLook" in it })
        assertEquals("only that it is open is kept", listOf("var open by rememberSaveable(view.app.uid) { mutableStateOf(false) }"), page.map(String::trim).filter { "remember" in it && "import" !in it })
    }

    /** ADR 0073's order, so that the first lines say the most important thing; and the settings with their undo whether what was seen is there or not. */
    @Test
    fun thePageHasItsPartsInTheirOrder() {
        source("ui/NotWorking.kt").body("internal fun NotWorking(").has(
            "val account = view.account val left = found - account?.refused.orEmpty().mapNotNull { it.undo }.toSet()", "R.string.not_working)", "if (account != null) {", "accountLines(account, below = left.isNotEmpty())",
            "if (line.spoken) Modifier.semantics { liveRegion = LiveRegionMode.Polite }", "Cause.INTERNET -> InternetRow(", "Cause.TRACKERS -> if (app != null) AppBlockingLines(", 
            "R.string.saw_again)) } } Settings(context, packages, blocking, app, view, left, actions)", "helps(found, view.way, internet.choice, it.facts)", "R.string.not_working_vpn_off else R.string.not_working_no_setting", "helpWords",
            "R.string.not_working_network",
        )
        source("ui/AccountWords.kt").joinToString(" ") { it.trim() }.has("fun accountLines(", "account.phone", "account.refused", "account.said", "account.cannotTell(below)")
    }

    /** What decides on turning the VPN off is read from what the running tunnel goes by, and what cannot be read counts as in use. */
    @Test
    fun whatTurningTheVpnOffUncoversIsReadWhole() {
        source("activity/AccountReader.kt").body("private fun helps(").has(
            "catch (e: java.io.IOException) { null }", "catch (e: java.security.GeneralSecurityException) { null }", "lockdown = NetworkVpnService.vpnSettings()?.second",
            "uncovers = Frozen.on || offUncovers(", "chained = chain.on && (chain.allApps || chain.apps.isNotEmpty())", "tunnelled = tunnelled",
            "limited = blocking.internet.limits || blocking.internet.unread > 0", "onlyOdoh = names.onlyOdoh || DnsSettings.of(context).onlyOdoh",
        )
    }

    /** What the rule is asked with, each from where the running network part has it. */
    @Test
    fun whatTheRuleIsAskedWithIsReadWhereItStands() {
        val reader = source("activity/AccountReader.kt")
        reader.body("fun read(").has(
            "asks = Owners.asks", "together = app.packages.size > 1", "limits = limited && internet.choice.plain().use == InternetChoice.Use.NEVER && (internet.tries ?: 0) > 0",
            "blocks = refusesNow(blocking, uid, app.packages)", "namesRefused = namesRefused(blocking, uid, app.packages)", "carriers = around.carriers.keys + listOfNotNull(around.pacHandler)",
            "signIn = says?.signIn == true, unconfirmed = says?.unconfirmed, namesOut = names.failingSeconds", "provider = NetworkVpnService.privateDns.value is PrivateDns.Strict",
            "ownHeld = NetworkVpnService.ownHeld", "tunnel = tunnel(way)",
        )
        reader.body("private fun tunnel(").has("TunnelStore.of(context).name(slot)", "TunnelStates.read(Engine.nativeTunnelStates())[slot]")
        reader.body("private fun helps(").has("lockdown = NetworkVpnService.vpnSettings()?.second, ownHeld = NetworkVpnService.ownHeld")
        // Android's word has the time since it was first this one, on this network: set before the word itself.
        val service = source("NetworkVpnService.kt")
        service.body("override fun onAvailable(network: Network)").has("toldValidatedSince = SystemClock.elapsedRealtime()", "tellDnsNetwork(null, null, \"\")")
        service.body("private fun tellDnsNetwork(").has("if (now.validated != before.validated) toldValidatedSince = SystemClock.elapsedRealtime()", "toldDnsNetwork = now")
        service.joinToString(" ") { it.trim() }.has("AndroidSays(told.portal, if (told.validated) null else (SystemClock.elapsedRealtime() - service.toldValidatedSince) / 1_000)")
    }
}
