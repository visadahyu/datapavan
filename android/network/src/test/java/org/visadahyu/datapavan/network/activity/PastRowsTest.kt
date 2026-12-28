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

    /** A string as the user reads it, without the file's escapes. */
    private fun plain(words: String) = words.replace("\\'", "'").replace("\\\"", "\"")

    /** The words of a line, a number of days standing only in plurals. */
    private fun english(say: PastSay): String {
        val words = if (say.number == null) strings.getValue(nameOf(R.string::class.java, say.words)!!) else plurals.getValue(nameOf(R.plurals::class.java, say.words)!!)
        val with = listOfNotNull(say.number?.toString()) + say.sizes.map { "$it B" } + listOfNotNull(say.date?.let { "day $it" })
        return with.foldIndexed(plain(words)) { i, text, value -> text.replace("%${i + 1}\$s", value).replace("%${i + 1}\$d", value) }.also { assertFalse(it, "%" in it) }
    }

    private fun said(of: Compared, retentionDays: Int = 30) = PastRows.says(PastView.Read(of, retentionDays)).map(::english)

    /** What stands behind "How days are compared". */
    private fun how(of: Compared, retentionDays: Int = 30) = PastRows.how(PastView.Read(of, retentionDays)).map(::english)

    private val nothing = Beside(0, 0, most = 0)

    private fun beside(sent: Long, background: Long = 0, notification: Long = 0, inUse: Long = 0, noState: Long = 0, maybe: Long = 0, besides: Long = 0) =
        Beside(sent, background, notification, inUse, noState, maybe, background + noState + maybe, besides)

    /** An app seen on 22 days that count, with the numbers of [places]; marked by the rules themselves. */
    private fun compared(
        vararg places: Pair<Int, Beside>, over: Boolean = false, counted: Int = 22, own: Int = counted, ownKinds: Int = own, counts: Boolean = true, others: Boolean = true,
        leftOut: Boolean = false, unblocked: Boolean = false, blocked: Boolean = false, unnamed: Boolean = false, carries: Boolean = false, updated: Long? = null, out: Boolean = false,
    ): Compared {
        val beside = List(SendMarks.NUMBERS) { place -> places.toMap()[place] ?: nothing }
        val held = if (carries || !counts || own < 7) SendMarks.ALL_HELD else if (ownKinds < 7) SendMarks.KINDS_HELD else 0
        val marks = SendMarks.judge(LongArray(SendMarks.NUMBERS) { beside[it].sent }, LongArray(SendMarks.NUMBERS) { beside[it].most }, held, SendMarks.S1)
        return Compared(100, over, beside, marks, counted, own, ownKinds, counts, others, leftOut, unblocked, blocked, unnamed, carries, updated, out = out)
    }

    private val means = "In the background means: you were not using the app, and it had no running service whose notification could show."
    private val counting = "A day counts when, for six hours or more, Datapavan's VPN ran and could tell which app was in use."
    private val unseen = "What the app sent while the VPN was off, or while the app was outside the VPN, is not in these amounts. Nor is what it sent before Datapavan began to keep such amounts."
    private val unnamed = "What was sent with no app's name is not in this comparison either."
    private val blocked = "On some of these days Datapavan blocked connections of this app."
    private val blockedFirst = "So a first send to a kind of destination is not marked: it may come only from a pause of the blocking."
    private val lag = "Today's amounts can be about 15 minutes behind."
    private val markMeans = "A mark does not mean that the app did something wrong, and a missing mark says nothing about it."
    private val rule = plain(strings.getValue("past_rule"))
    private val limits = plain(strings.getValue("past_limits"))

    /** The page of a quiet app, whole: every amount with its state and its days, the app's own bound, and what a mark is and is not. */
    @Test
    fun aDayWithNoMarkIsSaidInNumbers() {
        assertEquals(
            listOf(
                "Sent in the background today: 9000 B.",
                "On the other days kept, 22 of them long enough to compare, at most 3000000 B in a day.",
                "Sent to analytics trackers in the background today: 9000 B.",
                "On the other days kept, 22 of them long enough to compare, Datapavan saw it send nothing there in the background.",
                "Today is marked when all that the app sends in the background comes to more than 6000000 B. Each kind of destination has an amount of its own.",
                means, markMeans,
            ),
            said(compared(TOTAL to beside(9_000, 3_000_000), ANALYTICS to beside(9_000))),
        )
        assertEquals(listOf(unseen, rule, limits, lag), how(compared(TOTAL to beside(9_000, 3_000_000), ANALYTICS to beside(9_000))))
    }

    /**
     * Behind one tap stands only what every page says (the maintainer, 2026-12-28): no amount, no day, no number, and nothing that stands in sight
     * too. The page opens and closes it by one button, which tells a screen reader which of the two it does; and where no day is read there is none.
     */
    @Test
    fun whatIsTheSameOnEveryPageIsBehindOneTap() {
        val views = listOf(
            PastView.Read(compared(TOTAL to beside(240_000, 9), ANALYTICS to beside(5, maybe = 3), blocked = true, unnamed = true, updated = 97), 30),
            PastView.Read(compared(TOTAL to beside(1), over = true), 7), kept(), kept(learned = 3),
        )
        for (view in views) {
            val how = PastRows.how(view)
            assertTrue(how.isNotEmpty() && how.all { it.sizes.isEmpty() && it.date == null && it.number == null && !it.heading })
            assertEquals(emptySet<Int>(), how.map { it.words }.toSet() intersect PastRows.says(view).map { it.words }.toSet())
        }
        assertEquals(emptyList<PastSay>(), PastRows.how(PastView.READING))
        assertEquals("How days are compared", strings["past_how"])
        val page = File("src/main/java/org/visadahyu/datapavan/network/ui/PastLines.kt").readText()
        assertTrue("if (open) collapse { open = false; true } else expand { open = true; true }" in page && "if (open) for (say in how) PastLine(say)" in page)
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
                "Also sent, with no mark",
                "Sent in the background today: 240000 B.",
                "On the other days kept, 22 of them long enough to compare, at most 300000 B in a day.",
                "Sent in the background today to destinations not on the tracker list, as far as Datapavan could tell: 5 B.",
            ),
            lines.take(7),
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
                "On the other days kept, 22 of them long enough to compare, Datapavan saw it send nothing there in the background.",
                "While its notification could show, it sent up to 5 B there in a day.",
                "While you used it, it sent up to 6 B there in a day.",
                "On these days it also sent up to 7 B there in a day while Datapavan could not tell whether you were using it.",
            ),
            lines.take(10),
        )
        for (say in PastRows.place(compared(TOTAL to beside(1)), TOTAL, true).drop(2)) error("a state with nothing is said: ${english(say)}")
    }

    /**
     * What may have gone to a kind, which no connection itself says, is told on either side by itself, and in the place of "nothing" where that is
     * all there was on the other days (the build's review, major 1); what it means is told once, wherever any of it stands.
     */
    @Test
    fun whatMayHaveGoneToAKindIsToldInThePlaceOfNothing() {
        val sent = "Sent to analytics trackers in the background today: 240000 B."
        val before = "On the other days kept, up to 300000 B in a day may have gone there in the background."
        val meaning = "May have gone means: the connection itself did not say where it went, or Datapavan could not tell whether you were using the app. Such an amount is not marked."
        fun place(beside: Beside, over: Boolean = false) = PastRows.place(compared(TOTAL to beside(240_000, 300_000), ANALYTICS to beside, over = over), ANALYTICS, true).map(::english)
        assertEquals(listOf(sent, before), place(beside(240_000, maybe = 300_000)))
        assertEquals(
            listOf(sent, "Another 70 B may have gone there in the background today.", "On the other days kept, 22 of them long enough to compare, at most 9 B in a day.", before, "While you used it, it sent up to 6 B there in a day."),
            place(beside(240_000, 9, inUse = 6, maybe = 300_000, besides = 70)),
        )
        assertEquals(
            listOf("Sent to analytics trackers in the background on this day: 8 B.", "Another 7 B may have gone there in the background on this day.", "On the days kept before this day, up to 5 B in a day may have gone there in the background."),
            place(beside(8, maybe = 5, besides = 7), over = true),
        )
        val told = { beside: Beside -> said(compared(TOTAL to beside(240_000, 300_000), ANALYTICS to beside)).count { it == meaning } }
        assertEquals(listOf(1, 1, 1, 0), listOf(beside(9, maybe = 5), beside(9, besides = 5), beside(9, maybe = 5, besides = 5), beside(9, 5)).map(told))
    }

    /** The review's minor 2: what was sent today with no state told stands beside what was sent in the background, in all too. */
    @Test
    fun whatHadNoStateOnTheDayIsToldBesideIt() {
        assertEquals("It also sent 50000000 B today while Datapavan could not tell whether you were using it.", said(compared(TOTAL to beside(3_000, 9, besides = 50_000_000)))[1])
        assertEquals("It also sent 50000000 B on this day while Datapavan could not tell whether you were using it.", said(compared(TOTAL to beside(3_000, 9, besides = 50_000_000), over = true))[1])
        assertFalse(said(compared(TOTAL to beside(3_000, 9))).any { "could not tell whether" in it })
    }

    /** The review's minor 1: of an app that is outside the VPN now there is no number of days, no bound and no mark, and the reason. */
    @Test
    fun anAppOutsideTheVpnHasNoNumberOfDays() {
        val lines = said(compared(TOTAL to beside(200_000), ANALYTICS to beside(5, 3), own = 0, out = true))
        assertEquals("On the other days kept, Datapavan saw it send nothing in the background.", lines[1])
        assertEquals("This app is outside the VPN now. So nothing is marked, and Datapavan cannot say on how many days it saw the app.", lines[4])
        assertFalse("$lines", lines.any { "22" in it || it.startsWith("Marked today") || it == counting || "fewer than 7" in it })
        assertFalse(said(compared(TOTAL to beside(200_000))).any { "outside the VPN now" in it })
    }

    /** M5: an earlier day is compared with those before it and said so; what is of today alone is not said of it. */
    @Test
    fun anEarlierDayIsSaidOfThatDay() {
        val lines = said(compared(TOTAL to beside(200_000), ANALYTICS to beside(5, 3), over = true))
        assertEquals(
            listOf(
                "Marked on this day",
                "Sent in the background on this day: 200000 B.",
                "On the days kept before this day, 22 of them long enough to compare, Datapavan saw it send nothing in the background.",
                "Also sent, with no mark",
                "Sent to analytics trackers in the background on this day: 5 B.",
                "On the days kept before this day, 22 of them long enough to compare, at most 3 B in a day.",
                means, markMeans,
            ),
            lines,
        )
        assertEquals(listOf(unseen, rule, limits), how(compared(TOTAL to beside(200_000), ANALYTICS to beside(5, 3), over = true)))
        val short = said(compared(TOTAL to beside(1), ANALYTICS to beside(5), over = true, own = 3))
        assertEquals("On the days kept before this day, Datapavan saw it send nothing in the background.", short[1])
        assertEquals("On the days kept before this day, Datapavan saw it send nothing there in the background.", short[3])
        assertEquals("On the days kept before this day, at most 4 B in a day.", said(compared(TOTAL to beside(1, 4), over = true, own = 3))[1])
        assertTrue(said(compared(TOTAL to beside(1), over = true, counts = false)).containsAll(listOf(counting, "This was not such a day, so nothing is marked on it.")))
        assertFalse((lines + short).any { "today" in it.lowercase() })
    }

    /** Every reason why nothing is marked is said, and the number of days only where it is enough: else it would tell of days on which the app was not seen. */
    @Test
    fun whyNothingIsMarkedIsSaid() {
        val sent = TOTAL to beside(200_000)
        val learning = said(compared(sent, counted = 3))
        assertEquals("On the other days kept, Datapavan saw it send nothing in the background.", learning[1])
        assertEquals(listOf("Datapavan marks a day only after 7 days that count. It has 3 from before this day.", counting), learning.subList(2, 4))
        val held = said(compared(sent, own = 6))
        assertEquals(listOf(counting, "This app was installed, or came back into the VPN, fewer than 7 such days before this day. So nothing is marked."), held.subList(2, 4))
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
        val leftOut = "On some of these days Datapavan did not keep where this app connected. So its kinds of destination are not marked."
        val unblocked = "On some of these days Datapavan blocked trackers in this app that it did not block later. So its kinds of destination are not marked."
        val lines = said(compared(*kinds, ownKinds = 2, leftOut = true))
        assertEquals(
            listOf(
                "Marked today", "Sent in the background today: 200000 B.",
                "On the other days kept, 22 of them long enough to compare, Datapavan saw it send nothing in the background.",
                "Also sent, with no mark",
                "Sent to analytics trackers in the background today: 200000 B.",
                "On the other days kept, Datapavan saw it send nothing there in the background.",
                leftOut, "Today is marked when all that the app sends in the background comes to more than 99999 B. Each kind of destination has an amount of its own.",
            ),
            lines.take(8),
        )
        assertFalse(unblocked in lines)
        val freed = said(compared(*kinds, ownKinds = 2, unblocked = true, blocked = true))
        assertTrue(unblocked in freed && leftOut !in freed)
        assertFalse("that no kind is marked says both", blocked in freed || blockedFirst in freed)
        val total = said(compared(TOTAL to beside(200_000), ANALYTICS to beside(5), own = 2, ownKinds = 2, unblocked = true, blocked = true))
        assertEquals("where nothing at all is compared it is said by itself", 1, total.indexOf(blockedFirst) - total.indexOf(blocked))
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
                "Datapavan marks an earlier day only when it keeps records for 30 days. It marks today when it keeps those, or each app's largest days.", means,
            ),
            week,
        )
        assertEquals(listOf(unseen, limits, lag), how(compared(TOTAL to beside(200_000), counted = 0), retentionDays = 7))
        val tool = said(compared(TOTAL to beside(200_000), carries = true))
        assertEquals("This app carries other apps' traffic, so its days are not marked.", tool[2])
        assertFalse(tool.any { it == markMeans || it.startsWith("Marked") || "22" in it })
        assertFalse(rule in how(compared(TOTAL to beside(200_000), carries = true)))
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
            "Marked today",
            "Sent to analytics trackers in the background today: 240000 B.",
            "On the other days kept, 22 of them long enough to compare, Datapavan saw it send nothing there in the background.",
            "While its notification could show, it sent up to 7 B there in a day.",
        )
        val before = "Marked yesterday. The app's history says what it sent that day."
        assertEquals(analytics, MarkRows.row(Compared.Marked(1, today, null)).map(::english))
        assertEquals(listOf(before), MarkRows.row(Compared.Marked(1, null, yesterday)).map(::english))
        assertEquals(analytics + before, MarkRows.row(Compared.Marked(1, today, yesterday)).map(::english))
        // The review's major 2: a pause of blocking can be the cause, and the row says so too.
        assertEquals(analytics + blocked + before, MarkRows.row(Compared.Marked(1, today.copy(blocked = true), yesterday)).map(::english))
        assertEquals("yesterday's stands in its history", listOf(before), MarkRows.row(Compared.Marked(1, null, yesterday.copy(blocked = true))).map(::english))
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

    /**
     * The review's minor 7: where the other days cannot be opened, "Now" says so, and the notice of marks stays, since none was shown; and what the
     * phone says of an app that is outside the VPN is asked where the app is read (minor 1).
     */
    @Test
    fun nowSaysThatTheOtherDaysAreClosed() {
        assertEquals("Datapavan cannot open the other days now, so no app is marked.", strings["now_marks_closed"])
        fun source(name: String) = File("src/main/java/org/visadahyu/datapavan/network/$name").readText()
        val reader = source("activity/PastReader.kt")
        assertTrue("PastDays.Reading.Closed -> return@withContext Marks(emptyList(), closed = true)" in reader && "BaselineStore.Reading.Closed -> Marks(emptyList(), closed = list() != null)" in reader)
        assertTrue("val out = LeftOut.holds(context, uid, installed.packages)" in reader)
        val now = source("NowActivity.kt")
        assertTrue("marksClosed.value = read.closed" in now && "if (history.value == null && !read.closed) {" in now && "leftOut = LeftOut.holds(this@NowActivity, uid, named.packages)" in now)
        assertTrue("if (view.marksClosed) Text(stringResource(R.string.now_marks_closed)" in source("ui/NowScreen.kt"))
        // Minor 12: the lists' numbers after the lists, or a day counted meanwhile would be kept as one that the newer told.
        assertTrue(now.indexOf("return Engine.nativeTrackers(table)") in 1 until now.indexOf("listsNow = Kinds.lists(") && now.indexOf("listsNow = Kinds.lists(") == now.lastIndexOf("listsNow = Kinds.lists("))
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
            blocked, blockedFirst, "Some connections of those days had no app's name, and could be this app's.", "The app was updated on day 97.",
        )
        assertTrue(said(compared(TOTAL to beside(5), blocked = true, unnamed = true, updated = 97)).containsAll(lines))
        assertFalse(said(compared(TOTAL to beside(5))).any { it in lines })
        assertFalse("with no mark at all, none is missing", said(compared(TOTAL to beside(5), blocked = true), retentionDays = 7).any { it == blockedFirst })
    }

    /** A kind that no connection itself named today has its line all the same where some of what was sent may have gone there. */
    @Test
    fun whatMayHaveGoneToAKindAloneHasItsLine() {
        val lines = said(compared(TOTAL to beside(60_000, 300_000), ANALYTICS to beside(0, 9, besides = 60_000)))
        assertEquals(listOf("Sent to analytics trackers in the background today: 0 B.", "Another 60000 B may have gone there in the background today."), lines.subList(2, 4))
        assertFalse(said(compared(TOTAL to beside(60_000, 300_000), ANALYTICS to beside(0, 9))).any { "analytics" in it })
    }

    /** What stands below a mark and has none is under a heading of its own; with no mark, or nothing else, there is none. */
    @Test
    fun whatIsNotMarkedIsNotUnderTheMarksHeading() {
        val heading = "Also sent, with no mark"
        val headings = { of: Compared -> PastRows.says(PastView.Read(of, 30)).filter { it.heading }.map(::english) }
        assertEquals(listOf("Marked today", heading), headings(compared(TOTAL to beside(240_000, 300_000), ANALYTICS to beside(240_000, 0))))
        assertEquals(listOf("Marked today"), headings(compared(TOTAL to beside(200_000))))
        assertEquals(emptyList<String>(), headings(compared(TOTAL to beside(9_000, 3_000_000), ANALYTICS to beside(9_000))))
        val now = File("src/main/java/org/visadahyu/datapavan/network/ui/NowScreen.kt").readText()
        assertTrue("the row's mark is of today, below the split and what kept sending, which are of the time shown", now.indexOf("let(MarkRows::row)") > maxOf(now.indexOf("NowSplitLines(view"), now.indexOf("SendingLines(SendingRows.now(")))
    }

    /** With no other day kept, nothing is said beside today: "nothing" would be of no day at all. */
    @Test
    fun withNoOtherDayNothingIsSaidBesideIt() {
        val lines = said(compared(TOTAL to beside(5), counted = 0, others = false))
        assertEquals(listOf("Sent in the background today: 5 B.", "Datapavan marks a day only after 7 days that count. It has 0 from before this day."), lines.take(2))
    }

    private val notCompared = "What it sends while you use it, or while its notification could show, is not in this comparison."

    /** An app's today by the baseline, learned from [learned] days that count since day 60, a kind being learned since [kinds]. */
    private fun kept(learned: Int = 22, installed: Long? = null, held: Baseline.Held? = null, kinds: Baseline.Kind = Baseline.Kind(0, 60, 7), sent: Long = 240_000, most: Long = 0, counts: Boolean = true, carries: Boolean = false): PastView {
        fun ten(bytes: Long) = List(SendMarks.NUMBERS) { if (it == TOTAL || it == ANALYTICS) bytes else 0 }
        val of = Baseline(
            Baseline.Stretch(60, learned, if (most == 0L) emptyMap() else mapOf(1 to ten(most))), null, 100, if (counts) 6 else 5, mapOf(1 to ten(sent)),
            List(Baseline.KINDS) { if (it == ANALYTICS - 1) kinds else Baseline.Kind(0, 60, minOf(learned, 7)) }, listOfNotNull(held).associateBy { 1 },
        )
        return PastView.Read(of.compared(Compared.App(1, installed, updated = 97, carries = carries)), 0)
    }

    /** By the baseline, whatever the log keeps: since when, and never on how many days, or in the other states, which it does not know. */
    @Test
    fun theBaselineSaysSinceWhen() {
        assertEquals(
            listOf(
                "Marked today",
                "Sent in the background today: 240000 B.", "From day 60 until yesterday, Datapavan saw it send nothing in the background.",
                "Sent to analytics trackers in the background today: 240000 B.", "From day 60 until yesterday, Datapavan saw it send nothing there in the background.",
                "Today is marked when all that the app sends in the background comes to more than 99999 B. Each kind of destination has an amount of its own.", "The app was updated on day 97.", means, markMeans,
            ),
            PastRows.says(kept()).map(::english),
        )
        assertEquals(listOf(notCompared, unnamed, unseen, rule, limits, lag), PastRows.how(kept()).map(::english))
        val more = PastRows.says(kept(sent = 8_000_000, most = 3_000_000)).map(::english)
        assertEquals("From day 60 until yesterday, at most 3000000 B in a day.", more[2])
        assertEquals("a kind that was learned later", "From day 80 until yesterday, Datapavan saw it send nothing there in the background.", PastRows.says(kept(kinds = Baseline.Kind(0, 80, 7))).map(::english)[4])
        assertFalse(more.any { "kept" in it })
        assertTrue(more.none { it == counting })
        val row = (kept() as PastView.Read).compared
        assertEquals(listOf("Marked today", "Sent in the background today: 240000 B.", "From day 60 until yesterday, Datapavan saw it send nothing in the background."), MarkRows.row(Compared.Marked(1, row, null)).take(3).map(::english))
    }

    /** Why the baseline marks nothing, each reason by its own words, and then no date, which would tell of days that are not compared. */
    @Test
    fun whyTheBaselineMarksNothingIsSaid() {
        fun said(view: PastView) = PastRows.says(view).map(::english)
        val short = "On the days before today, Datapavan saw it send nothing in the background."
        val learning = said(kept(learned = 3))
        assertEquals(listOf(short, "On the days before today, Datapavan saw it send nothing there in the background."), listOf(learning[1], learning[3]))
        assertEquals(listOf("Datapavan marks a day only after 7 days that count. It has 3 from before this day.", counting), learning.subList(4, 6))
        val held = "This app was installed, or came back into the VPN, fewer than 7 such days before this day. So nothing is marked."
        for (view in listOf(kept(installed = 96), kept(held = Baseline.Held(2, 0)))) assertEquals(listOf(short, counting, held), said(view).let { listOf(it[1], it[4], it[5]) })
        assertEquals(listOf(counting, "Today is not such a day yet, so nothing is marked today."), said(kept(counts = false)).subList(4, 6))
        val kinds = said(kept(held = Baseline.Held(0, 3)))
        assertEquals("the total is marked all the same", listOf("Marked today", "From day 60 until yesterday, Datapavan saw it send nothing in the background."), listOf(kinds[0], kinds[2]))
        assertTrue("On some of these days Datapavan blocked trackers in this app, or did not keep where it connected. So its kinds of destination are not marked." in kinds)
        val row = MarkRows.row(Compared.Marked(1, (kept(held = Baseline.Held(0, 3)) as PastView.Read).compared, null)).map(::english)
        assertEquals("on its row in Now too", "On some of these days Datapavan blocked trackers in this app, or did not keep where it connected. So its kinds of destination are not marked.", row.last())
        val relisted = said(kept(kinds = Baseline.Kind(0, 98, 2)))
        assertEquals(listOf(counting, "On day 97 the tracker list changed. The kinds of destination that it changed are marked only after 7 such days."), relisted.subList(6, 8))
        for (all in listOf(learning, kinds, relisted)) assertEquals("$all", 1, all.count { it.startsWith("A day counts") } + if (all == kinds) 1 else 0)
        assertEquals("On the days before today, at most 9 B in a day.", said(kept(learned = 3, most = 9))[1])
        val tool = said(kept(carries = true))
        assertTrue("This app carries other apps' traffic, so its days are not marked." in tool && tool.none { it.startsWith("From ") || it.startsWith("Marked") })
    }

    /**
     * What is said before the baseline is turned on (ADR 0046, decision 4): what is kept, for how long, that no time and no destination is,
     * and what a search of the phone then learns; and that it is off, and drawn nowhere under ADR 0047's profile.
     */
    @Test
    fun whatTheBaselineKeepsIsSaidBeforeItsSwitch() {
        val names = org.visadahyu.datapavan.network.ui.BASELINE_WORDS.map { nameOf(R.string::class.java, it)!! }
        assertEquals(listOf("baseline_what", "baseline_kept", "baseline_not_kept", "baseline_cost", "baseline_today"), names)
        val said = names.joinToString(" ") { strings.getValue(it) }
        for (part in listOf("the most it sent in the background in one day", "for the last ${SendMarks.STRETCH_DAYS} days that count, and for the ${SendMarks.STRETCH_DAYS} before those", "no time of day and no destination", "how many hours of today count, up to six",
            "An app that came back into the VPN is compared again after ${SendMarks.DAYS_HELD} days that count. So are the kinds of destination of an app that had a tracker blocked, or whose destinations were not kept. Datapavan keeps how many of these days are left", "up to 40 numbers for each app", "and what it may have sent, until the day ends", "Whoever can open Datapavan on this phone can then read")) assertTrue(part, part in said)
        val screen = File("src/main/java/org/visadahyu/datapavan/network/ui/NetworkScreen.kt").readText()
        assertTrue("if (!profile) baseline()" in screen)
        assertFalse(org.visadahyu.datapavan.network.ui.BaselineView().on)
        assertTrue("Start again" == strings["baseline_again"] && strings.getValue("baseline_again_what").startsWith("\\\"Start again\\\" deletes all of these numbers"))
    }

    /** What is said where no day is read, each reason by its own words; under the profile whatever was chosen before. */
    @Test
    fun whyNoDayIsReadIsSaid() {
        fun why(profile: Boolean, days: Int, list: Boolean) = PastView.hindrance(profile, days, list)?.let { PastRows.says(it).map(::english).single() }
        assertEquals("While Keep nothing on this phone is on, days are not compared.", why(true, 0, false))
        assertEquals("While Keep nothing on this phone is on, days are not compared.", why(true, 30, true))
        assertEquals(
            "Datapavan keeps nothing of other days, so it cannot compare them. It can keep records for 30 days, or each app's largest days. You choose either under \"Connection log\" on the Network screen.",
            why(false, 0, false),
        )
        assertEquals("Datapavan marks an earlier day only when it keeps records for 30 days. It marks today when it keeps those, or each app's largest days.", why(false, 1, true))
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
        assertTrue(rule, listOf("10 kB or more to a kind of tracker, when none of the days kept before had that much", "a first send of 100 kB or more, in all or to other destinations", "more than twice the most before and at least 1 MB above it").all { it in rule })
        assertTrue("only after ${SendMarks.DAYS_TO_COMPARE} days that count" in plurals.getValue("past_learning") && SendMarks.HOURS_TO_COUNT == 6 && "six hours" in counting)
        assertTrue("fewer than ${SendMarks.DAYS_HELD} such days" in strings.getValue("past_held") && "${SendMarks.LOG_DAYS} days" in strings.getValue("past_needs_30"))
    }

    /** ADR 0025's words, and what these lines never say: that a day is out of the ordinary, or why. */
    @Test
    fun noWordJudgesOrClaimsMore() {
        val said = (strings + plurals).filterKeys { it.startsWith("past_") || it.startsWith("now_marked_") || it == "log_30_compares" || it == "cannot_see_marks" || it.startsWith("baseline_") }
        assertTrue("${said.size} strings", said.size >= 65)
        val never = listOf(
            "suspicious", "unusual", "usual", "abnormal", "excessive", "leak", "leaks", "spy", "spying", "secret", "secretly", "malicious", "threat", "risk", "normal", "expected", "safe",
            "content", "your data", "gave", "shared", "clean", "harmless", "because", "more than usual", "warning", "alert",
        )
        for ((name, text) in said) for (word in never) assertFalse("$name: $word", Regex("\\b$word\\b").containsMatchIn(text.lowercase()))
    }
}
