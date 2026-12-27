package org.visadahyu.datapavan.network.activity

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.activity.Snapshot.Sending
import org.visadahyu.datapavan.network.log.AppState

/** What is said of an app that kept sending, mostly in small packets (ADR 0061, decision 3), in the English the user reads. */
class SendingRowsTest {
    private val texts = listOf("strings.xml", "strings_untranslated.xml").map { File("src/main/res/values/$it") }.filter(File::isFile).joinToString("") { it.readText() }

    private fun name(id: Int, of: Class<*>) = of.fields.first { it.type == Int::class.javaPrimitiveType && it.getInt(null) == id }.name

    private fun english(say: SendingSay): String {
        val many = say.many
        val words = if (many == null) {
            Regex("<string name=\"${name(say.words, R.string::class.java)}\">(.*?)</string>").find(texts)!!.groupValues[1]
        } else {
            val all = Regex("<plurals name=\"${name(many, R.plurals::class.java)}\">(.*?)</plurals>", RegexOption.DOT_MATCHES_ALL).find(texts)!!.groupValues[1]
            Regex("quantity=\"${if (say.times == 1) "one" else "other"}\">(.*?)</item>").find(all)!!.groupValues[1].replace("%1\$d", "${say.times}")
        }
        val with = listOfNotNull(say.seconds?.let { if (it < 180) "$it seconds" else "${it / 60} min" }) + say.numbers.map { "$it" }
        return with.foldIndexed(words) { i, text, value -> text.replace("%${i + 1}\$s", value) }.also { assertFalse(it, "%" in it) }
    }

    /** Eight packets a second and 24 kbit/s, for [seconds]. */
    private fun sending(seconds: Int, background: Int = 0, notification: Int = 0, times: Int = 1) = Sending(seconds, 8L * seconds, 3_000L * seconds, background, notification, times)

    /** What is told of the hour: the longest of all, and the longest of those not in use throughout. */
    private fun app(all: Sending?, away: Sending? = all?.takeIf { it.background + it.notification > 0 }) = Snapshot.App(
        10_123, AppState.BACKGROUND, isTool = false, throughTool = false, bytes = LongArray(Snapshot.WINDOWS * Snapshot.COLUMNS * 2), destinations = emptyList(),
        sending = listOf(null, all, null), sendingAway = listOf(null, away, null),
    )

    private fun now(app: Snapshot.App, tool: Boolean = false, window: Int = Snapshot.HOUR) = SendingRows.now(app, window, tool).map(::english)
    private fun page(app: Snapshot.App, tool: Boolean = false, window: Int = Snapshot.HOUR, lasts: Long? = 3_600) = SendingRows.page(app, window, tool, lasts).map(::english)

    private val kept = "It kept sending for 6 min, mostly in small packets: about 8 a second, 24 kbit/s."
    private val limits = "This tells how the app sent, not what. Calls send this way too, and so do some live connections."

    /** The record's own words: for how long, how fast and how much, then how long of it the app was not used, then what it does not tell. */
    @Test
    fun theStatementIsTheRecordsOwn() {
        assertEquals(listOf(kept, "For 4 min of that time its notification could show.", limits), now(app(sending(370, notification = 250))))
        assertEquals(
            listOf(kept, "For 100 seconds of that time it was in the background.", "For 4 min of that time its notification could show.", limits),
            now(app(sending(370, background = 100, notification = 250))),
        )
        assertEquals(listOf("The last hour", kept, "For 6 min of that time it was in the background.", limits), page(app(sending(370, background = 370))))
        assertTrue("a short one, by its seconds", now(app(sending(31, background = 1))).first().startsWith("It kept sending for 31 seconds, "))
    }

    /** In "Now" only what was sent at least in part while the app was not used; on the app's page always, under the time that it is of. */
    @Test
    fun nowTellsOnlyWhatWasNotInUseThroughout() {
        val inUse = app(sending(370))
        assertEquals(emptyList<String>(), now(inUse))
        assertEquals(listOf("The last hour", kept, limits), page(inUse))
        // One of an hour in use hides none of a minute out of sight.
        val both = app(sending(3_000, times = 2), sending(61, background = 61))
        assertEquals("It kept sending for 61 seconds, mostly in small packets: about 8 a second, 24 kbit/s.", now(both).first())
        assertTrue(page(both)[1].startsWith("It kept sending for 50 min, "))
        for (window in listOf(Snapshot.TEN_MINUTES, Snapshot.SINCE_SCREEN_ON)) assertEquals(emptyList<String>(), now(both, window = window) + page(both, window = window))
        assertEquals(emptyList<String>(), now(app(null)) + page(app(null)))
    }

    /** Each window has a heading of its own on the page, in the words of the choice in "Now". */
    @Test
    fun thePageSaysOfWhichTimeItIs() {
        val app = app(null).copy(sending = List(3) { sending(370) })
        assertEquals(listOf("The last 10 minutes", "The last hour", "Since the screen came on"), (0..2).map { page(app, window = it).first() })
        assertEquals(listOf(true, false, false), SendingRows.page(app, Snapshot.HOUR, false, 3_600).map { it.heading })
    }

    /** The review's minor 10: what went on for longer than the time it stands under began before it, and says so. */
    @Test
    fun whatBeganBeforeTheTimeSaysSo() {
        fun first(seconds: Int, lasts: Long?) = page(app(sending(seconds)), lasts = lasts)[1].substringBefore(", mostly")
        assertEquals("It kept sending for 45 min and began before this time.", page(app(sending(2_700)), lasts = 600)[1].substringBefore(" It sent mostly in small packets: about "))
        assertEquals(List(3) { "It kept sending for 10 min" }, listOf(first(600, 600), first(600, 3_600), first(600, null)))
        assertEquals("the row in Now has no such heading", "It kept sending for 45 min", now(app(sending(2_700, background = 60))).first().substringBefore(", mostly"))
        val of = Snapshot(taken = 100_000, known = Snapshot.STATES, toldUntil = 0, screen = Snapshot.SCREEN_ON, screenOnSince = 70_000, offFrom = 0, offUntil = 0, apps = emptyList(), keptOff = emptyList())
        assertEquals(listOf<Long?>(600, 3_600, 30), listOf(Snapshot.TEN_MINUTES, Snapshot.HOUR, Snapshot.SINCE_SCREEN_ON).map { SendingRows.lasts(of, it) })
        assertEquals("not known since when", null, SendingRows.lasts(of.copy(screenOnSince = 0), Snapshot.SINCE_SCREEN_ON))
    }

    /** How many there were, where more than one; "the longest" of those that the row tells of, where another was in use throughout. */
    @Test
    fun howManyThereWere() {
        val three = sending(370, background = 370, times = 3)
        assertEquals("It kept sending this way 3 times. The longest is the one above.", now(app(three))[2])
        assertEquals("It kept sending this way 3 times. The longest is the one above.", page(app(three))[3])
        val others = app(sending(3_000, times = 5), three)
        assertEquals("It kept sending this way 3 times while you were not using it, for all of the time or part of it. The longest of those is the one above.", now(others)[2])
        assertEquals("It kept sending this way 5 times. The longest is the one above.", page(others)[2])
        assertEquals("It kept sending this way 2 times. The longest is the one above.", now(app(sending(370, background = 370, times = 2)))[2])
        assertFalse(now(app(sending(370, background = 370))).any { "did so" in it })
    }

    /** A circumvention tool sends for others, and that is said of it alone. */
    @Test
    fun aToolSendsForOthersToo() {
        val said = "These numbers include what other apps sent through this tool."
        val app = app(sending(370, background = 370, times = 2))
        for (lines in listOf(now(app, tool = true), page(app, tool = true))) assertEquals(listOf(said, limits), lines.takeLast(2))
        assertFalse(said in now(app) + page(app))
    }

    /** The sentence of limits stands directly below, whatever is said and wherever (the maintainer, 2026-12-23): never alone, and once. */
    @Test
    fun theLimitsStandBelowAlways() {
        for (background in listOf(0, 5)) for (notification in listOf(0, 7)) for (times in 1..2) for (tool in listOf(false, true)) {
            val app = app(sending(370, background, notification, times))
            for (lines in listOf(now(app, tool), page(app, tool))) {
                if (lines.isEmpty()) continue
                assertEquals(limits, lines.last())
                assertEquals(1, lines.count { it == limits })
            }
        }
    }

    /** Numbers to the nearest: 5.4 and 5.5 packets a second, 2,280 and 127,600 bits. */
    @Test
    fun theNumbersAreTheNearest() {
        fun said(packets: Long, bytes: Long) = now(app(Sending(100, packets, bytes, 100, 0, 1))).first().substringAfter("packets: ")
        assertEquals("about 5 a second, 2 kbit/s.", said(540, 28_500))
        assertEquals("about 6 a second, 128 kbit/s.", said(550, 1_595_000))
    }

    /** The row in "Now" draws the split and this under the app's bytes, and below them its marks, which are of today; the page this alone, above its days. */
    @Test
    fun theRowAndThePageDrawThem() {
        fun source(name: String) = File("src/main/java/org/visadahyu/datapavan/network/ui/$name.kt").readText()
        fun inOrder(body: String, vararg parts: String) = parts.map { body.indexOf(it) }.let { at -> assertTrue("$at", at.all { it >= 0 } && at == at.sorted()) }
        inOrder(
            source("NowScreen").substringAfter("private fun AppRow("),
            "R.string.now_bytes_not_yet", "NowSplitLines(view.splits?.get(app.uid)?.getOrNull(window))", "SendingLines(SendingRows.now(app, window, tool), ", "let(MarkRows::row)", "Destinations(",
        )
        inOrder(source("HistoryScreen").substringAfter("internal fun HistoryScreen("), "R.string.history_intro", "SendingLines(view.sending.orEmpty(), ", "LockFacts(view)", "PastLines(it)")
        val now = File("src/main/java/org/visadahyu/datapavan/network/NowActivity.kt").readText()
        assertTrue("SendingRows.page(it, window.intValue, opensAsTool(it, choices.value), snapshot.value?.let { now -> SendingRows.lasts(now, window.intValue) })" in now)
        assertTrue("Split.now(app, now.known, window, group, matches, trackers)" in now)
    }

    /** Never a word for what an upload may carry, nor one that judges (ADR 0025); "calls" on the line of limits alone. */
    @Test
    fun noWordNamesWhatItMayCarry() {
        val said = Regex("<(string|plurals) name=\"((?:cannot_see_)?sending[a-z_]*)\">(.*?)</\\1>", RegexOption.DOT_MATCHES_ALL).findAll(texts).toList()
        assertEquals(9, said.size)
        val never = listOf(
            "voice", "audio", "sound", "video", "speech", "talk", "talking", "microphone", "recording", "stream", "streaming", "like", "call", "steady", "evenly", "rhythm",
            "suspicious", "unusual", "abnormal", "excessive", "leak", "spy", "spying", "secret", "secretly", "malicious", "threat", "risk", "normal", "expected", "safe", "constantly",
        )
        for (string in said) for (word in never) assertFalse("${string.groupValues[2]}: $word", Regex("\\b$word\\b").containsMatchIn(string.groupValues[3].lowercase()))
        assertEquals(listOf("sending_limits"), said.filter { "calls" in it.groupValues[3].lowercase() }.map { it.groupValues[2] })
    }
}
