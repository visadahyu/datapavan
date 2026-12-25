package org.visadahyu.datapavan.network.outside

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Where the service, the clears and the readings' thread act for what "Now" says went outside the tunnel (BH4), read in the sources: the
 * rules have their own tests, but these run on a phone alone, and an edge told in the wrong place makes a false sum of a right rule.
 * lab/byte-count/product.sh shows it done.
 */
class OutsideWiringTest {
    private val main = File("src/main/java/org/visadahyu/datapavan/network")
    private val service = code("NetworkVpnService.kt")
    private val outside = code("outside/Outside.kt")

    /** A source file without its comments, its own packages' names and the breaks in its lines. */
    private fun code(name: String): String = File(main, name).readLines()
        .filterNot { it.trim().let { line -> line.startsWith("//") || line.startsWith("*") || line.startsWith("/*") } }
        .joinToString("\n") { it.replace("org.visadahyu.datapavan.network.outside.", "") }

    /** The body of the function [name] of [of], from its line to the brace that closes it at the same depth, as one line. */
    private fun body(name: String, of: String): String {
        val start = Regex("(?m)^ *(?:(?:private|override|internal) )*fun ${Regex.escape(name)}\\(").findAll(of).single().range.first
        val depth = of.substring(start).takeWhile { it == ' ' }
        return of.substring(start, of.indexOf("\n$depth}", start)).replace(Regex("\\s+"), " ")
    }

    /** Each of [parts] is there, in this order. */
    private fun String.has(vararg parts: String) = parts.fold(0) { from, part ->
        val at = indexOf(part, from)
        assertTrue("\"$part\" is not there, or not in its place, in: $this", at >= 0)
        at + part.length
    }

    @Test
    fun theServiceTellsEachEdgeInItsPlace() {
        body("start", service).has(
            "if (active) return", "val begun = Outside.starting(this, LeftOut.of(this).apps.isNotEmpty())", "establish(wantedSetup())", "active = true",
            "Outside .started(this, begun, leftOutside, Stretches.began(System.currentTimeMillis(), SystemClock.elapsedRealtime()))",
        )
        body("stop", service).has("if (active) {", "ending = Outside.ending(this)", "Stretches.ended(why, System.currentTimeMillis(), SystemClock.elapsedRealtime())", "close()")
        // What the engine carried until the end is read while it still runs.
        body("close", service).has(
            "if (active) { Outside .ended(this, ending, Counted.parse(Engine.nativeCounted()))", "ending = null", "leftOutside = null", "Engine.nativeStop()",
            "active = false",
        )
        // Every setup again, also with the same list: it lets apps out for a moment that is no part of the stretch before it.
        body("setUpAgain", service).has(
            "val lists = before?.disallowedApps != wanted.disallowedApps", "val begun = Outside.changing(this, another = lists)", "setUpAs(before, wanted)",
            "if (lists && active) Outside.changed(this, begun, leftOutside)",
        )
    }

    /** What is outside is by the list Android took and the numbers its apps had then, and the names are those the user chose. */
    @Test
    fun whatIsLeftOutIsWhatAndroidTook() {
        body("establish", service).has(
            "if (tunnel != null) {", "if (leftOutside == null || setup?.disallowedApps != disallowed) leftOutside = leftOutsideOf(allowed, disallowed)",
            "setup = wanted.copy(allowedApps = allowed, disallowedApps = disallowed)",
        )
        body("leftOutsideOf", service).has("if (allowed.isNotEmpty()) return null", "uids.filterKeys { it in leftOutTaken }", "uids.values.toSet()")
    }

    /** The engine's count goes to nought only together with what is compared with it. */
    @Test
    fun nothingClearsTheEngineBesideTheReadings() {
        val clearing = main.walk().filter { it.extension == "kt" && it.name != "Engine.kt" }
            .flatMap { file -> code(file.relativeTo(main).path).lines().filter { "nativeClearActivity" in it } }.map(String::trim).toList()
        assertEquals("one place, NetworkProcess.forgetLive", listOf("Outside.clear(context, goesOn) { Engine.nativeClearActivity() }"), clearing)
        body("clear", outside).has(
            "val one = clears.clear(engine)", "if (!goesOn) looks.gone()", "if (!used) return clears.done(one)", "it.clear(at, goesOn && !Frozen.on)",
            "clears.done(one)",
        )
        val process = code("NetworkProcess.kt").replace(Regex("\\s+"), " ")
        // A screen-on whose screen-off was missed clears as that would, and the screen is on: the new windows begin with it.
        process.has("if (profile) clearScreen(context, off, on, ons)", "fun clearScreen(context: Context, off: Boolean, on: Boolean, ons: Int)",
            // The amounts of stretches go at the screen-on too, and only once no reading of before can tell one more; so at a wipe.
            "forgetLive(context, goesOn = on) if (off) Stretches.forget() else Stretches.forgetMoved()", "forgetLive(context, goesOn = false) Stretches.forget()")
    }

    @Test
    fun aReadingSaysNothingAcrossAClear() {
        body("read", outside).has(
            "clears.begin() ?: return pump(context, ledger, CLEAR_MS)", "if (Frozen.on) { ledger.drop()", "lastAsked = now()", "counts.read(", "lastAsked = now()",
            "ledger.check {", "val access = reading != null || counts.allowed(context)",
            "clears.since(of) { if (reading == null) ledger.lost(now()) else ledger.read(reading) flow.value = Told(access, ledger.told()) }", "pump(context, ledger)",
        )
        // Published by the clears as they stand once the task is done: one made meanwhile has its own turn next.
        body("post", outside).has("task(here)", "publish(clears.begin(), here)", "pump(app, here)")
        // What the engine carried as the end began, before that moment is taken.
        body("ending", outside).has("if (Frozen.on) return null", "nativeCounted()).sum()", "Ending(now(), carried)")
        body("changing", outside).has("it.interrupted()", "if (another) it.edge(at)")
        val counts = body("read", code("outside/AndroidCounts.kt"))
        counts.has("!hasUsageAccess(context)) return null", "val before = engine()", "val began =", "summary(", "val after = engine()", "!hasUsageAccess(context)) return null")
    }

    /** Only a debug build's dump says it, and its answer is alone. */
    @Test
    fun aReleaseBuildsDumpHasNoneOfIt() {
        val dump = body("dump", service)
        dump.has("if (debuggable && \"outside\" in args.orEmpty()) {", "OutsideDump.lines(", "return }", "ServiceDump.releaseLines(debuggable")
        assertEquals("nowhere else", 1, service.split("OutsideDump").size - 1)
    }
}
