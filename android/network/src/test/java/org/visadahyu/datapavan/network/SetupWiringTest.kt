package org.visadahyu.datapavan.network

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When the service sets the tunnel up again, read in its source: the rules ([TunnelRoutes], [QuietMoment]) have tests of their own,
 * but the service runs on a phone alone. `lab/handover` shows it done.
 */
class SetupWiringTest {
    private val service = File("src/main/java/org/visadahyu/datapavan/network/NetworkVpnService.kt").readLines()
        .filterNot { it.trim().let { line -> line.startsWith("//") || line.startsWith("*") || line.startsWith("/*") } }.joinToString("\n")

    private fun body(name: String): String {
        val start = service.indexOf("    private fun $name(")
        assertTrue("no $name", start >= 0)
        return service.substring(start, service.indexOf("\n    }", start)).replace(Regex("\\s+"), " ")
    }

    private fun String.has(vararg parts: String) = parts.fold(0) { from, part ->
        val at = indexOf(part, from)
        assertTrue("\"$part\" is not there, or not in its place, in: $this", at >= 0)
        at + part.length
    }

    /** Only the user's own "now" does not wait: every app has a connection to lose. */
    @Test
    fun aChangedListWaitsForTheQuietMomentThatWasAsked() {
        val change = body("changeLeftOut")
        change.has(
            "val now = asked == LeftOutTurn.NOW leftOutTurn = if (differs && !now) asked else LeftOutTurn.NONE", "leftOutAsked = System.currentTimeMillis()",
            "QuietMoment(since = SystemClock.elapsedRealtime())", "lookForQuiet(it)", "publishLeftOut()", "wholeRoutesLater()",
        )
        assertFalse("goesThroughAnother" in change)
        body("leftOutChangedAgain").has("if (leftOutTurn == LeftOutTurn.QUIET || !ownersWait()) quiet = null", "wholeRoutesLater()")
        body("mostForTheList").has("LeftOutTurn.most(takesBack = (leftOutTaken - LeftOut.of(this).apps).isNotEmpty(), routed = routed, spare = spareMs)")
        body("publishLeftOut").has("mostForTheList(routed = goesThroughAnother() != null)", "by = most?.let { leftOutAsked + it }")
    }

    @Test
    fun routesInHalvesWaitForTheQuietMomentAndHaveAnEnd() {
        body("wholeRoutesLater").has(
            "when (routesDue(routed = goesThroughAnother() != null))", "QuietMoment.Due.NOW -> {", "val listWaits = leftOutTurn == LeftOutTurn.QUIET",
            "setUpAgain(forRoutes = !listWaits)", "if (quiet == null && !atTheList()) QuietMoment(since = wholeSince ?:", "lookForQuiet(it, forRoutes = true)", "lookAtHalves()",
        )
        body("routesDue").has(
            "setup?.wholeRoutes == false && mayBeWhole()", "TunnelRoutes.most(routed, spareMs)",
            "wholeSince = if (may) wholeSince ?: TunnelRoutes.waitsFrom(wholeMay, now, most) else null",
        )
        body("lookAtHalves").has(
            "main.removeCallbacksAndMessages(halvesLook)", "if (wholeIn > 0) {", "wholeMay = now + wholeIn",
            "main.postDelayed(::wholeRoutesLater, halvesLook, wholeIn)", "TunnelRoutes.nextLook(wholeIn, wholeSince?.let { now - it } ?: 0, most)")
        // On a phone that sleeps the looks would stand still: Android holds it awake for as long as the alarm's broadcast lasts.
        assertTrue("PendingIntent.getBroadcast(this, 0, Intent(this, LookAtHalves::class.java)" in service)
        assertTrue(Regex("goAsync\\(\\)\\s+service\\.wholeRoutesLater\\(\\)\\s+mainThread\\.postDelayed\\(pending::finish, AWAKE_MS\\)") in service)
        assertTrue("AWAKE_MS = (QuietMoment.SECONDS + 3) * 1_000L" in service)
    }

    @Test
    fun aLookSparesWhomItIsToAndEnds() {
        body("lookForQuiet").has(
            "if (forRoutes && setup?.wholeRoutes != false && !ownersWait()) { quiet = null",
            "val through = goesThroughAnother()", "val most = if (forRoutes) null else mostForTheList(routed = through != null)",
            "maxOf(QuietMoment.due(waited, most), routesDue(routed = through != null) ?: QuietMoment.Due.QUIET)",
            "QuietMoment.spares(through, everyApp = waited < spareMs, leaving)", "snapshot != null && moment.next(QuietMoment.moved(snapshot, spares))",
            "val now = isQuiet || due == QuietMoment.Due.NOW || (due == QuietMoment.Due.SOON && moment.isStill)",
            "lookForQuiet(moment, forRoutes, moment.again(waited, bounded = forRoutes || most != null))", "setUpAgain(forRoutes = forRoutes)",
        )
    }

    /** Before each tunnel in the place of another, and let go of wherever the running engine does not take the new one (ADR 0044). */
    @Test
    fun theDownloadsAreHeldBeforeAndroidIsAsked() {
        body("establish").has("ownersAreSetUp(disallowed)", "if (setup != null) holdDownloads()", "builder.establish()")
        body("holdDownloads").has("Engine.nativeHold()")
        body("setUpAs").has("var kept = false try { kept = setUpInPlace(before, wanted) } finally { if (!kept) Engine.nativeLetGo()")
        body("setUpInPlace").has("establish(wanted)", "val kept = sameNetwork && swapTunnel(established)", "startEngine(established)", "return kept")
    }

    /** Android's own fault: asked after a start and once a network comes, twice before a word, and forgotten with the tunnel. */
    @Test
    fun theFilterThatHoldsAdvancedIsAskedForAndSaid() {
        body("start").has("active = true", "lookAtHalves()", "askOwnFilterLater()")
        body("askOwnFilterLater").has("val stands = Notices.shown(this, Notices.Kind.CUT_OFF)", "if (!OwnFilter.asks(", "stands)) return", "for (at in OwnFilter.AT_MS) main.postDelayed(::askOwnFilter, ownFilterLook, at)")
        body("askOwnFilter").has("ownFilterWaits = network == null", "measuring.execute {", "ownFilterOn(network)", "ownFilterSays(said)")
        assertTrue("if (ownFilterWaits) main.postDelayed(::askOwnFilter, ownFilterLook, OwnFilter.AGAIN_MS)" in service)
        body("ownFilterSays").has(
            "val again = ownFilterHeld", "val shown = OwnFilter.notice(said, again, ownFilterTold, silent = TunnelState.leavesNoTrace)", "shown?.let",
            "Notices.Kind.CUT_OFF, it)", "ownFilterTold = OwnFilter.told(ownFilterTold, shown, reaches = Notices.reach(this))",
            "if (ownFilterHeld && !again) main.postDelayed(::askOwnFilter",
        )
        body("ownFilterOn").has("for (v4 in listOf(true, false))", "network.bindSocket(socket)", "Engine.nativeOwnFilter(it.fd, v4, beneath)")
        body("close").has("removeCallbacksAndMessages(ownFilterLook)", "ownFilterHeld = false", "ownFilterTold = false", "Notices.Kind.CUT_OFF, false)")
    }
}
