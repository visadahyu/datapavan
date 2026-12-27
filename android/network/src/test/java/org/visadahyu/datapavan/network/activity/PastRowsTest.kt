package org.visadahyu.datapavan.network.activity

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.activity.Compared.Beside
import org.visadahyu.datapavan.network.activity.SendMarks.ANALYTICS
import org.visadahyu.datapavan.network.activity.SendMarks.OFF_LIST
import org.visadahyu.datapavan.network.activity.SendMarks.TOTAL
import org.visadahyu.datapavan.network.log.ConnectionLog

/** What an app's history says of its days compared (ADR 0061, decision 4), in the English the user reads. */
class PastRowsTest {
    private val texts = listOf("strings.xml", "strings_untranslated.xml").map { File("src/main/res/values/$it") }.filter(File::isFile).joinToString("") { it.readText() }
    private val strings = Regex("<string name=\"([a-z0-9_]+)\">(.*?)</string>").findAll(texts).associate { it.groupValues[1] to it.groupValues[2] }
    private val plurals = Regex("<plurals name=\"([a-z0-9_]+)\">.*?<item quantity=\"other\">(.*?)</item>", RegexOption.DOT_MATCHES_ALL).findAll(texts).associate { it.groupValues[1] to it.groupValues[2] }

    private fun nameOf(of: Class<*>, id: Int): String? = of.fields.firstOrNull { it.type == Int::class.javaPrimitiveType && it.getInt(null) == id }?.name

    /** The words of a line, a number of days standing only in plurals. */
    private fun english(say: PastSay): String {
        val words = if (say.number == null) strings.getValue(nameOf(R.string::class.java, say.words)!!) else plurals.getValue(nameOf(R.plurals::class.java, say.words)!!)
        val with = listOfNotNull(say.number?.toString()) + say.sizes.map { "$it B" } + listOfNotNull(say.date?.let { "day $it" })
        return with.foldIndexed(words.replace("\\'", "'")) { i, text, value -> text.replace("%${i + 1}\$s", value).replace("%${i + 1}\$d", value) }.also { assertFalse(it, "%" in it) }
    }

    private fun said(of: Compared, retentionDays: Int = 30) = PastRows.says(PastView.Read(of, retentionDays)).map(::english)

    private val nothing = Beside(0, 0, 0, 0, 0, 0, 0)

    private fun beside(sent: Long, background: Long = 0, notification: Long = 0, inUse: Long = 0, noState: Long = 0, maybe: Long = 0) =
        Beside(sent, background, notification, inUse, noState, maybe, background + noState + maybe)

    /** An app seen on 22 days that count, with the numbers of [places]; marked by the rules themselves. */
    private fun compared(
        vararg places: Pair<Int, Beside>, over: Boolean = false, counted: Int = 22, own: Int = counted, ownKinds: Int = own, counts: Boolean = true, others: Boolean = true,
        leftOut: Boolean = false, unblocked: Boolean = false, blocked: Boolean = false, unnamed: Boolean = false, carries: Boolean = false, updated: Long? = null,
    ): Compared {
        val beside = List(SendMarks.NUMBERS) { place -> places.toMap()[place] ?: nothing }
        val held = if (carries || !counts || own < 7) SendMarks.ALL_HELD else if (ownKinds < 7) SendMarks.KINDS_HELD else 0
        val marks = SendMarks.judge(LongArray(SendMarks.NUMBERS) { beside[it].sent }, LongArray(SendMarks.NUMBERS) { beside[it].most }, held, SendMarks.S1)
        return Compared(100, over, beside, marks, counted, own, ownKinds, counts, others, leftOut, unblocked, blocked, unnamed, carries, updated)
    }

    private val means = "In the background means: you were not using the app, and it had no running service whose notification could show."
    private val counting = "A day counts when Datapavan's VPN ran for six hours or more and could tell which app was in use."
    private val lag = "What an open connection sends is added at least every 15 minutes."
    private val rule = strings.getValue("past_rule")
    private val limits = strings.getValue("past_limits")

    /** The page of a quiet app, whole: every amount with its state and its days, the app's own bound, and what a mark is and is not. */
    @Test
    fun aDayWithNoMarkIsSaidInNumbers() {
        assertEquals(
            listOf(
                "Sent in the background today: 9000 B.",
                "On the other days kept, 22 of them long enough to compare, at most 3000000 B in a day.",
                "Sent to analytics trackers in the background today: 9000 B.",
                "On the other days kept, 22 of them long enough to compare, Datapavan saw it send them nothing in the background.",
                "Marked today above 6000000 B.",
                means, rule, limits, lag,
            ),
            said(compared(TOTAL to beside(9_000, 3_000_000), ANALYTICS to beside(9_000))),
        )
    }

    /** A marked number stands first, under its heading, and is not said again; the others follow. */
    @Test
    fun whatIsMarkedStandsFirst() {
        val lines = said(compared(TOTAL to beside(240_000, 300_000), ANALYTICS to beside(240_000, 9_000), OFF_LIST to beside(5, 300_000)))
        assertEquals(
            listOf(
                "Marked today",
                "Sent to analytics trackers in the background today: 240000 B.",
                "On the other days kept, 22 of them long enough to compare, at most 9000 B in a day.",
                "Sent in the background today: 240000 B.",
                "On the other days kept, 22 of them long enough to compare, at most 300000 B in a day.",
                "Sent in the background today to places not on the tracker list, or whose name the connection itself did not say: 5 B.",
            ),
            lines.take(6),
        )
        assertEquals(1, lines.count { "analytics" in it })
        assertEquals(listOf(true), PastRows.says(PastView.Read(compared(TOTAL to beside(200_000)), 30)).filter { it.heading }.map { english(it) == "Marked today" })
    }

    /**
     * "Nothing" is said of the background alone, and never without what went in the other states, wherever there was any: in all and to
     * one kind.
     */
    @Test
    fun nothingIsNeverSaidWithoutTheOtherStates() {
        val lines = said(compared(TOTAL to beside(240_000, 0, 500_000_000, 3_000_000, 70), ANALYTICS to beside(8, 0, 5, 6, 7)))
        assertEquals(
            listOf(
                "Sent in the background today: 240000 B.",
                "On the other days kept, 22 of them long enough to compare, Datapavan saw it send nothing in the background.",
                "While its notification could show, it sent up to 500000000 B in a day.",
                "While you used it, it sent up to 3000000 B in a day.",
                "On these days it also sent up to 70 B in a day while Datapavan could not tell whether you were using it.",
                "Sent to analytics trackers in the background today: 8 B.",
                "On the other days kept, 22 of them long enough to compare, Datapavan saw it send them nothing in the background.",
                "While its notification could show, it sent them up to 5 B in a day.",
                "While you used it, it sent them up to 6 B in a day.",
                "On these days it also sent them up to 7 B in a day while Datapavan could not tell whether you were using it.",
            ),
            lines.take(10),
        )
        for (say in PastRows.place(compared(TOTAL to beside(1)), TOTAL, true).drop(2)) error("a state with nothing is said: ${english(say)}")
    }

    /** Where the records of some of the days do not say whether the app sent to a kind, "nothing" is not said of it without that. */
    @Test
    fun whatMayHaveGoneToAKindIsSaidBesideNothing() {
        assertEquals(
            listOf(
                "Sent to analytics trackers in the background today: 240000 B.",
                "On the other days kept, 22 of them long enough to compare, Datapavan saw it send them nothing in the background.",
                "On some of these days, up to 300000 B in a day went through a proxy of the app's own and could have gone to them. Datapavan did not note it then.",
            ),
            PastRows.place(compared(TOTAL to beside(240_000, 300_000), ANALYTICS to beside(240_000, maybe = 300_000)), ANALYTICS, true).map(::english),
        )
    }

    /** M5: an earlier day is compared with those before it and said so; what is of today alone is not said of it. */
    @Test
    fun anEarlierDayIsSaidOfThatDay() {
        val lines = said(compared(TOTAL to beside(200_000), ANALYTICS to beside(5, 3), over = true))
        assertEquals(
            listOf(
                "Marked on this day",
                "Sent in the background on this day: 200000 B.",
                "On the days kept before it, 22 of them long enough to compare, Datapavan saw it send nothing in the background.",
                "Sent to analytics trackers in the background on this day: 5 B.",
                "On the days kept before it, 22 of them long enough to compare, at most 3 B in a day.",
                means, rule, limits,
            ),
            lines,
        )
        val short = said(compared(TOTAL to beside(1), ANALYTICS to beside(5), over = true, own = 3))
        assertEquals("On the days kept before it, Datapavan saw it send nothing in the background.", short[1])
        assertEquals("On the days kept before it, Datapavan saw it send them nothing in the background.", short[3])
        assertEquals("On the days kept before it, at most 4 B in a day.", said(compared(TOTAL to beside(1, 4), over = true, own = 3))[1])
        assertTrue(said(compared(TOTAL to beside(1), over = true, counts = false)).containsAll(listOf(counting, "This was not such a day, so nothing is marked on it.")))
        assertFalse((lines + short).any { "today" in it.lowercase() && it != rule })
    }

    /** Every reason why nothing is marked is said, and the number of days only where it is enough: else it would tell of days on which the app was not seen. */
    @Test
    fun whyNothingIsMarkedIsSaid() {
        val sent = TOTAL to beside(200_000)
        val learning = said(compared(sent, counted = 3))
        assertEquals("On the other days kept, Datapavan saw it send nothing in the background.", learning[1])
        assertEquals(listOf("Datapavan compares after 7 days that count: 3 so far.", counting), learning.subList(2, 4))
        val held = said(compared(sent, own = 6))
        assertEquals(listOf(counting, "This app was installed, or came back into the VPN, fewer than 7 such days ago. Nothing is marked yet."), held.subList(2, 4))
        assertFalse(held.any { "22" in it })
        val early = said(compared(sent, counts = false))
        assertEquals(listOf(counting, "Today is not such a day yet, so nothing is marked today."), early.subList(2, 4))
        val both = said(compared(sent, counts = false, own = 2))
        assertEquals(1, both.count { it == counting })
        assertTrue(both.any { "fewer than 7" in it } && both.any { "Today is not such a day" in it })
        for (none in listOf(learning, held, early, both)) assertFalse("$none", none.any { it.startsWith("Marked today") })
        assertFalse("nothing held", said(compared(sent)).any { it == counting || "yet" in it })
    }

    /** The kinds held alone, by either cause: their numbers stand without the number of days, and the total is compared all the same. */
    @Test
    fun theKindsAreHeldByThemselves() {
        val kinds = arrayOf(TOTAL to beside(200_000), ANALYTICS to beside(200_000))
        val leftOut = "On some of these days Datapavan did not keep where this app connected, so kinds of destination are not compared yet."
        val unblocked = "On some of these days Datapavan blocked trackers in this app, so kinds of destination are not compared yet."
        val lines = said(compared(*kinds, ownKinds = 2, leftOut = true))
        assertEquals(
            listOf(
                "Marked today", "Sent in the background today: 200000 B.",
                "On the other days kept, 22 of them long enough to compare, Datapavan saw it send nothing in the background.",
                "Sent to analytics trackers in the background today: 200000 B.",
                "On the other days kept, Datapavan saw it send them nothing in the background.",
                leftOut, "Marked today above 99999 B.",
            ),
            lines.take(7),
        )
        assertFalse(unblocked in lines)
        val freed = said(compared(*kinds, ownKinds = 2, unblocked = true, blocked = true))
        assertTrue(unblocked in freed && leftOut !in freed && "On some of these days Datapavan blocked connections of this app." in freed)
        // Where nothing at all is compared, it is not said of the kinds alone.
        assertFalse(said(compared(*kinds, own = 2, ownKinds = 2, leftOut = true, unblocked = true)).any { it == leftOut || it == unblocked })
    }

    /** A log of seven days, and an app that carries others' traffic, have their numbers with no mark, no bound and no rule, and the reason. */
    @Test
    fun aShorterLogAndTheUsersToolAreNotMarked() {
        val week = said(compared(TOTAL to beside(200_000), counted = 0), retentionDays = 7)
        assertEquals(
            listOf(
                "Sent in the background today: 200000 B.", "On the other days kept, Datapavan saw it send nothing in the background.",
                "Datapavan marks days only when it keeps records for 30 days.", means, limits, lag,
            ),
            week,
        )
        val tool = said(compared(TOTAL to beside(200_000), carries = true))
        assertEquals("This app carries other apps' traffic, so its days are not marked.", tool[2])
        assertFalse(tool.any { it == rule || it.startsWith("Marked") || "22" in it })
        // Whatever was counted while the log kept more.
        assertFalse(said(compared(TOTAL to beside(200_000)), retentionDays = 7).any { it.startsWith("Marked") || "22" in it })
    }

    /**
     * On an app's row in "Now": the sentences of what is marked today, those of its history, and none of what is not; and that it was
     * marked yesterday, which would else be told nowhere on a row that sends anything today (the build's audit, M5).
     */
    @Test
    fun aRowSaysWhatIsMarked() {
        val today = compared(TOTAL to beside(240_000, 300_000), ANALYTICS to beside(240_000, 0, notification = 7))
        val yesterday = compared(TOTAL to beside(200_000), over = true)
        val analytics = listOf(
            "Sent to analytics trackers in the background today: 240000 B.",
            "On the other days kept, 22 of them long enough to compare, Datapavan saw it send them nothing in the background.",
            "While its notification could show, it sent them up to 7 B in a day.",
        )
        val before = "Marked yesterday. The app's history says what it sent that day."
        assertEquals(analytics, MarkRows.row(Compared.Marked(1, today, null)).map(::english))
        assertEquals(listOf(before), MarkRows.row(Compared.Marked(1, null, yesterday)).map(::english))
        assertEquals(analytics + before, MarkRows.row(Compared.Marked(1, today, yesterday)).map(::english))
    }

    /** Below the rows: the marked apps that have none, by name alone, in the order of the alphabet and never by what they sent; each opens at the day of its mark. */
    @Test
    fun theMarkedWithNoRowAreNamed() {
        val (small, large) = compared(TOTAL to beside(200_000)) to compared(TOTAL to beside(900_000_000))
        val marked = listOf(Compared.Marked(4, large, null), Compared.Marked(2, null, small), Compared.Marked(3, small, large), Compared.Marked(1, large, null), Compared.Marked(5, null, small))
        val names = mapOf(1 to "Weather", 2 to "chat", 3 to "Browser", 4 to "Zebra", 5 to "chat")
        val quiet = MarkRows.quiet(marked, setOf(null, 4, 9)) { names.getValue(it) }
        assertEquals(listOf(MarkRows.Quiet(3, "Browser", 0), MarkRows.Quiet(2, "chat", 1), MarkRows.Quiet(5, "chat", 1), MarkRows.Quiet(1, "Weather", 0)), quiet)
        assertEquals(emptyList<MarkRows.Quiet>(), MarkRows.quiet(marked, (1..5).toSet()) { names.getValue(it) })
    }

    /** What 30 days give is said at both choices of the log's days, and with it, in the same string, what they cost (m11). */
    @Test
    fun whatThirtyDaysGiveAndCostStandsAtTheChoice() {
        val said = strings.getValue("log_30_compares").split(". ")
        assertEquals(2, said.size)
        assertTrue(said[0], "can also mark a day" in said[0])
        assertTrue(said[1], "can then read 30 days of where each app connected" in said[1])
        val screens = listOf("ui/NetworkScreen.kt", "setup/SetupScreens.kt").map { File("src/main/java/org/visadahyu/datapavan/network/$it").readText() }
        for (screen in screens) assertEquals(1, Regex("R\\.string\\.log_30_compares").findAll(screen).count())
        assertEquals(30, ConnectionLog.KEPT_TO_COMPARE)
        assertTrue(ConnectionLog.KEPT_TO_COMPARE in ConnectionLog.RETENTION_CHOICES)
    }

    /** What stands beside the numbers where it holds, and only there. */
    @Test
    fun whatHoldsBesideTheNumbersIsSaid() {
        val lines = listOf(
            "On some of these days Datapavan blocked connections of this app.", "Some connections of those days had no app's name, and could be this app's.", "The app was updated on day 97.",
        )
        assertTrue(said(compared(TOTAL to beside(5), blocked = true, unnamed = true, updated = 97)).containsAll(lines))
        assertFalse(said(compared(TOTAL to beside(5))).any { it in lines })
    }

    /** With no other day kept, nothing is said beside today: "nothing" would be of no day at all. */
    @Test
    fun withNoOtherDayNothingIsSaidBesideIt() {
        val lines = said(compared(TOTAL to beside(5), counted = 0, others = false))
        assertEquals(listOf("Sent in the background today: 5 B.", "Datapavan compares after 7 days that count: 0 so far."), lines.take(2))
    }

    /** What is said where no day is read, each reason by its own words; under the profile whatever was chosen before. */
    @Test
    fun whyNoDayIsReadIsSaid() {
        fun why(profile: Boolean, days: Int, list: Boolean) = PastView.hindrance(profile, days, list)?.let { PastRows.says(it).map(::english).single() }
        assertEquals("With Keep nothing on this phone on, days are not compared.", why(true, 0, false))
        assertEquals("With Keep nothing on this phone on, days are not compared.", why(true, 30, true))
        assertEquals("Datapavan keeps no records, so it cannot compare days.", why(false, 0, false))
        assertEquals("Datapavan marks days only when it keeps records for 30 days.", why(false, 1, true))
        assertEquals("The tracker list could not be read.", why(false, 30, false))
        assertNull(why(false, 7, true))
        assertNull(why(false, 30, true))
        assertEquals("Reading the other days.", PastRows.says(PastView.READING).map(::english).single())
    }

    /** Every number has words of its own, today and on an earlier day. */
    @Test
    fun everyKindHasItsWords() {
        for (over in listOf(false, true)) {
            val words = (0 until SendMarks.NUMBERS).map { place -> english(PastRows.place(compared(place to beside(1), over = over), place, true).first()) }
            assertEquals(SendMarks.NUMBERS, words.toSet().size)
            val named = listOf("in the background", "analytics", "advertising", "profiling", "identification", "location", "crash reporting", "leaves open", "own company", "not on the tracker list")
            for ((place, name) in named.withIndex()) assertTrue("$place: ${words[place]}", name in words[place] && (if (over) "on this day" else "today") in words[place])
        }
    }

    /** The amounts that the page names are the rules' own. */
    @Test
    fun theRuleNamesTheRulesAmounts() {
        assertEquals(10_000L, SendMarks.S1.firstTracker)
        assertEquals(100_000L, SendMarks.S1.firstLeast)
        assertEquals(1_000_000L, SendMarks.S1.aboveLeast)
        assertTrue(rule, listOf("reaches 10 KB to a tracker when no other day kept did", "a first send of 100 KB or more elsewhere", "more than twice its most and at least 1 MB above it").all { it in rule })
        assertTrue("${SendMarks.DAYS_TO_COMPARE} days that count" in plurals.getValue("past_learning") && SendMarks.HOURS_TO_COUNT == 6 && "six hours" in counting)
        assertTrue("fewer than ${SendMarks.DAYS_HELD} such days" in strings.getValue("past_held") && "${SendMarks.LOG_DAYS} days" in strings.getValue("past_needs_30"))
    }

    /** ADR 0025's words, and what these lines never say: that a day is out of the ordinary, or why. */
    @Test
    fun noWordJudgesOrClaimsMore() {
        val said = (strings + plurals).filterKeys { it.startsWith("past_") || it.startsWith("now_marked_") || it == "log_30_compares" || it == "cannot_see_marks" }
        assertTrue("${said.size} strings", said.size >= 65)
        val never = listOf(
            "suspicious", "unusual", "usual", "abnormal", "excessive", "leak", "leaks", "spy", "spying", "secret", "secretly", "malicious", "threat", "risk", "normal", "expected", "safe",
            "content", "your data", "gave", "shared", "clean", "harmless", "because", "more than usual", "warning", "alert",
        )
        for ((name, text) in said) for (word in never) assertFalse("$name: $word", Regex("\\b$word\\b").containsMatchIn(text.lowercase()))
    }
}
