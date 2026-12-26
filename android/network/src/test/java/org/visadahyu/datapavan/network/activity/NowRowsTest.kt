package org.visadahyu.datapavan.network.activity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.log.AppState

class NowRowsTest {
    /** An app with bytes up and down in the window of ten minutes, by column, and its no-state bytes by why. */
    private fun app(uid: Int?, vararg columns: Pair<Int, Pair<Long, Long>>, window: Int = Snapshot.TEN_MINUTES): Snapshot.App {
        val bytes = LongArray(Snapshot.WINDOWS * Snapshot.COLUMNS * 2)
        for ((column, ways) in columns) {
            bytes[(window * Snapshot.COLUMNS + column) * 2] += ways.first
            bytes[(window * Snapshot.COLUMNS + column) * 2 + 1] += ways.second
            // A why's bytes are in the column of no state too.
            if (column > AppState.NOT_YET) {
                bytes[(window * Snapshot.COLUMNS + AppState.NONE) * 2] += ways.first
                bytes[(window * Snapshot.COLUMNS + AppState.NONE) * 2 + 1] += ways.second
            }
        }
        return Snapshot.App(uid, AppState.BACKGROUND, isTool = false, throughTool = false, bytes = bytes, destinations = emptyList())
    }

    private val ten = Snapshot.TEN_MINUTES
    private fun label(uid: Int?) = mapOf(1 to "Mail", 2 to "Maps", 3 to "Music", 4 to "Notes", 5 to "chat", 11 to "Same", 12 to "Same").getOrDefault(uid, "")

    /**
     * An app is grouped by the bytes it SENT above the floor (the maintainer, 2026-11-19): in the background as
     * soon as it sent there, whatever else it did; received bytes decide no group.
     */
    @Test
    fun anAppIsGroupedByWhatItSentInEachState() {
        assertEquals(0L, NowRows.SENT_FLOOR)
        val messenger = app(1, AppState.IN_USE to (2_000_000L to 0L), AppState.BACKGROUND to (500L to 0L))
        assertEquals(NowRows.BACKGROUND, NowRows.group(messenger, ten))
        // Received in the background only: not "in the background"; it sent with its notification.
        val receivedOnly = app(1, AppState.BACKGROUND to (0L to 10L), AppState.NOTIFICATION to (99L to 0L))
        assertEquals(NowRows.NOTIFICATION, NowRows.group(receivedOnly, ten))
        assertEquals(NowRows.NOTIFICATION, NowRows.group(app(1, AppState.NOTIFICATION to (1L to 0L), AppState.IN_USE to (9L to 0L)), ten))
        assertEquals(NowRows.IN_USE, NowRows.group(app(1, AppState.IN_USE to (1L to 0L), AppState.BACKGROUND to (0L to 50L)), ten))
        assertEquals(NowRows.NO_STATE, NowRows.group(app(1, Snapshot.reasonColumn(AppState.NO_ACCESS) to (5L to 0L)), ten))
        assertEquals(NowRows.NO_STATE, NowRows.group(app(1, AppState.NOT_YET to (5L to 0L)), ten))
        // Sent nothing: after the groups, however much it received, and in whatever state.
        assertEquals(NowRows.RECEIVED, NowRows.group(app(1, AppState.BACKGROUND to (0L to 5_000L)), ten))
        assertEquals(NowRows.RECEIVED, NowRows.group(app(1, AppState.IN_USE to (0L to 1L)), ten))
        // Another window's bytes do not count in this one.
        assertEquals(NowRows.RECEIVED, NowRows.group(app(1, AppState.BACKGROUND to (5L to 0L), window = Snapshot.HOUR), ten))
    }

    /**
     * Rows: in the background, then with the notification, then in use, then no state, then apps that sent
     * nothing; within a group by bytes sent in its state, most first, then received, then by name without
     * regard to case and by UID; apps that sent nothing by bytes received; an app with no traffic is no row.
     */
    @Test
    fun rowsAreSortedByGroupThenBytesSentInItsState() {
        val apps = listOf(
            app(1, AppState.IN_USE to (9_000L to 0L)),
            app(2, AppState.BACKGROUND to (10L to 0L), AppState.IN_USE to (5_000_000L to 0L)),
            app(3, AppState.BACKGROUND to (20L to 0L)),
            app(4, AppState.NOTIFICATION to (100L to 0L)),
            app(5, AppState.BACKGROUND to (20L to 7L)),
            app(6, AppState.NOT_YET to (1L to 0L)),
            app(7, AppState.BACKGROUND to (0L to 0L)),
            app(8, AppState.BACKGROUND to (0L to 900L)),
            app(9, AppState.IN_USE to (0L to 9_000L)),
            app(null, AppState.NOT_YET to (2L to 0L)),
        )
        val order = NowRows.sorted(apps, ten, ::label).map { it.uid }
        assertEquals(listOf(5, 3, 2, 4, 1, null, 6, 9, 8), order)
        // Equal bytes sent: by bytes received, most first, before the name.
        val received = listOf(app(1, AppState.BACKGROUND to (20L to 0L)), app(4, AppState.BACKGROUND to (20L to 9L)))
        assertEquals(listOf(4, 1), NowRows.sorted(received, ten, ::label).map { it.uid })
        // Equal bytes: by name without regard to case ("chat" before "Mail"), then by UID, smallest first.
        val tied = listOf(app(1, AppState.IN_USE to (1L to 1L)), app(5, AppState.IN_USE to (1L to 1L)), app(9, AppState.IN_USE to (1L to 1L)))
        assertEquals(listOf(9, 5, 1), NowRows.sorted(tied, ten, ::label).map { it.uid })
        val sameName = listOf(app(12, AppState.IN_USE to (1L to 1L)), app(11, AppState.IN_USE to (1L to 1L)))
        assertEquals(listOf(11, 12), NowRows.sorted(sameName, ten, ::label).map { it.uid })
        // No state: by the bytes in no state and not told yet together.
        val none = listOf(
            app(1, AppState.NOT_YET to (5L to 0L)),
            app(2, Snapshot.reasonColumn(AppState.LATE) to (3L to 0L), AppState.NOT_YET to (3L to 0L)),
        )
        assertEquals(listOf(2, 1), NowRows.sorted(none, ten, ::label).map { it.uid })
    }

    /**
     * Without usage access every byte has no state: every app is still a row (review c1 of W5's third part,
     * screens, m5: a test that counted only the states left "Now" empty then).
     */
    @Test
    fun appsWithNoStateAreRows() {
        val noAccess = listOf(
            app(1, Snapshot.reasonColumn(AppState.NO_ACCESS) to (5L to 0L)),
            app(2, Snapshot.reasonColumn(AppState.NO_ACCESS) to (0L to 7L)),
        )
        assertEquals(listOf(1, 2), NowRows.sorted(noAccess, ten, ::label).map { it.uid })
        assertTrue(NowRows.hasTraffic(noAccess[1], ten))
    }

    /** Rows keep their order while the view is open: new apps come at the end, gone ones stay; a sort asked for sorts anew. */
    @Test
    fun rowsKeepTheirOrderUntilTheUserSorts() {
        val order = NowRows.Order()
        val first = listOf(app(1, AppState.BACKGROUND to (10L to 0L)), app(2, AppState.IN_USE to (10L to 0L)))
        assertEquals(listOf(1, 2), order.of(first, ten, ::label))
        // App 2 now sends more in the background, app 3 comes, app 1 leaves the window.
        val later = listOf(
            app(1),
            app(2, AppState.BACKGROUND to (99L to 0L)),
            app(3, AppState.BACKGROUND to (500L to 0L)),
        )
        assertEquals(listOf(1, 2, 3), order.of(later, ten, ::label))
        order.sort()
        assertEquals(listOf(3, 2), order.of(later, ten, ::label))
    }

    /**
     * The order outlives the activity: saved and restored, as across a rotation, it keeps its keys, the app
     * with no UID among them, and adds new apps at the end; one never sorted sorts at its first reading
     * (review c1 of W5's third part, screens, M2).
     */
    @Test
    fun theOrderIsKeptAcrossARotation() {
        val order = NowRows.Order()
        val apps = listOf(app(2, AppState.BACKGROUND to (10L to 0L)), app(null, AppState.IN_USE to (5L to 0L)))
        assertEquals(listOf(2, null), order.of(apps, ten, ::label))
        val saved = NowRows.Order.save(order)
        val again = NowRows.Order()
        NowRows.Order.restore(again, saved)
        val later = apps + app(3, AppState.BACKGROUND to (900L to 0L))
        assertEquals(listOf(2, null, 3), again.of(later, ten, ::label))
        assertEquals(null, NowRows.Order.save(NowRows.Order()))
        val fresh = NowRows.Order()
        NowRows.Order.restore(fresh, null)
        assertEquals(listOf(3, 2, null), fresh.of(later, ten, ::label))
    }

    /**
     * The line of the window while the screen was off: the apps that sent above the floor in the background
     * then, and how much, the user's tool not counted (review c1, screens, m2); none before the window ended.
     */
    @Test
    fun theOffLineCountsTheAppsThatSentButNotTheTool() {
        fun off(uid: Int, sent: Long, received: Long = 0, tool: Boolean = false) =
            app(uid, AppState.BACKGROUND to (sent to received), window = Snapshot.WHILE_OFF).copy(isTool = tool)
        val apps = listOf(off(1, 100), off(2, 0, 500), off(3, 40), off(4, 1_000, tool = true))
        val snapshot = Snapshot(0, Snapshot.STATES, 0, Snapshot.SCREEN_ON, 50, 10, 50, apps)
        assertEquals(NowRows.Senders(2, 140), NowRows.offLine(snapshot, asks = true))
        assertEquals(null, NowRows.offLine(snapshot.copy(offUntil = 0), asks = true))
        assertEquals(null, NowRows.offLine(snapshot.copy(offFrom = 0), asks = true))
        assertEquals(NowRows.Senders(0, 0), NowRows.offLine(snapshot.copy(apps = listOf(off(2, 0, 500))), asks = true))
    }

    /**
     * What flows Android named no app for sent is no app's, in no state, and counts apart, each window's by itself; received
     * bytes do not count.
     */
    @Test
    fun whatWasSentUnderNoAppsNameCountsApart() {
        val noApp = Snapshot.reasonColumn(AppState.NO_APP)
        val unnamed = app(null, noApp to (700L to 9_000L), window = Snapshot.WHILE_OFF)
        app(null, noApp to (30L to 1L)).bytes.forEachIndexed { at, bytes -> unnamed.bytes[at] += bytes }
        val snapshot = Snapshot(0, Snapshot.STATES, 0, Snapshot.SCREEN_ON, 50, 10, 50, listOf(unnamed))
        assertEquals(NowRows.Senders(apps = 0, bytes = 0, unnamed = 700), NowRows.offLine(snapshot, asks = true))
        assertEquals(NowRows.Senders(apps = 0, bytes = 0, unnamed = 30), NowRows.senders(snapshot, ten, asks = true))
        assertEquals(NowRows.Senders(apps = 0, bytes = 0), NowRows.senders(snapshot, Snapshot.HOUR, asks = true))
        val received = app(null, noApp to (0L to 5L))
        assertEquals(NowRows.Senders(apps = 0, bytes = 0), NowRows.senders(snapshot.copy(apps = listOf(received)), ten, asks = true))
        val mail = app(1, AppState.BACKGROUND to (8L to 0L))
        assertEquals(NowRows.Senders(apps = 1, bytes = 8, unnamed = 30), NowRows.senders(snapshot.copy(apps = listOf(unnamed, mail)), ten, asks = true))
    }

    /**
     * Where Android gave no states, now or while an app sent in the window, no line counts its apps, whatever else was sent
     * (ADR 0046, check 6); the tool's bytes ask for none, nor does what an app only received.
     */
    @Test
    fun nothingIsSaidWhereTheStatesAreNotKnown() {
        val unnamed = app(null, Snapshot.reasonColumn(AppState.NO_APP) to (700L to 0L), window = Snapshot.WHILE_OFF)
        val known = Snapshot(0, Snapshot.STATES, 0, Snapshot.SCREEN_ON, 50, 10, 50, listOf(unnamed))
        for (without in listOf(Snapshot.NOTHING_YET, Snapshot.NO_ACCESS, Snapshot.LOCKED)) {
            assertEquals(null, NowRows.offLine(known.copy(known = without), asks = true))
            assertEquals(null, NowRows.senders(known.copy(known = without), ten, asks = true))
        }
        for (why in listOf(AppState.NO_ACCESS, AppState.LOCKED)) {
            val untold = app(1, Snapshot.reasonColumn(why) to (50L to 0L), window = Snapshot.WHILE_OFF)
            val mail = app(2, AppState.BACKGROUND to (8L to 0L), window = Snapshot.WHILE_OFF)
            assertEquals(null, NowRows.offLine(known.copy(apps = listOf(unnamed, untold)), asks = true))
            assertEquals(null, NowRows.offLine(known.copy(apps = listOf(mail, untold)), asks = true))
            assertEquals("another window", NowRows.Senders(0, 0), NowRows.senders(known.copy(apps = listOf(unnamed, untold)), ten, asks = true))
            assertEquals(NowRows.Senders(0, 0, unnamed = 700), NowRows.offLine(known.copy(apps = listOf(unnamed, untold.copy(isTool = true))), asks = true))
            val received = app(1, Snapshot.reasonColumn(why) to (0L to 50L), window = Snapshot.WHILE_OFF)
            assertEquals(NowRows.Senders(0, 0, unnamed = 700), NowRows.offLine(known.copy(apps = listOf(unnamed, received)), asks = true))
        }
    }

    /** What an app sent while its notification could show, or in a state not told, is no background app's, and is kept apart. */
    @Test
    fun whatAnAppSentUnderItsNotificationIsNotCountedAsNone() {
        val music = app(1, AppState.NOTIFICATION to (90L to 0L))
        val late = app(2, AppState.NONE to (7L to 0L))
        val waits = app(3, AppState.NOT_YET to (2L to 0L))
        val game = app(4, AppState.IN_USE to (1_000L to 0L))
        val tool = app(5, AppState.NOTIFICATION to (500L to 0L)).copy(isTool = true)
        fun of(vararg apps: Snapshot.App) = NowRows.senders(Snapshot(0, Snapshot.STATES, 0, Snapshot.SCREEN_ON, 50, 10, 50, apps.toList()), ten, asks = true)
        assertEquals(NowRows.Senders(0, 0, others = 99), of(music, late, waits, game, tool))
        for (one in listOf(music, late, waits)) assertEquals(NowRows.Says.NOT_SEEN, of(one, game)?.says)
        assertEquals(NowRows.Says.NONE, of(game, tool)?.says)
    }

    /** That no app sent is said only where nothing above the floor was sent but by an app in use. */
    @Test
    fun thatNoAppSentIsNotSaidOverWhatWasNotCounted() {
        val floor = NowRows.SENT_FLOOR
        val more = floor + 1
        assertEquals(NowRows.Says.NONE, NowRows.Senders(0, 0, unnamed = floor, others = floor).says)
        assertEquals(NowRows.Says.NOT_SEEN, NowRows.Senders(0, 0, others = more).says)
        assertEquals(NowRows.Says.UNNAMED, NowRows.Senders(0, 0, unnamed = more, others = more).says)
        assertEquals(NowRows.Says.UNASKED, NowRows.Senders(0, 0, unnamed = more, others = more, asks = false).says)
        assertEquals(NowRows.Says.NONE, NowRows.Senders(0, 0, asks = false).says)
        // Beside an app left out of the VPN, whose traffic goes unseen, only that none was seen to; what was seen is said as ever.
        assertEquals(NowRows.Says.NOT_SEEN, NowRows.Senders(0, 0, outside = true).says)
        assertEquals(NowRows.Says.UNNAMED, NowRows.Senders(0, 0, unnamed = more, outside = true).says)
        assertEquals(NowRows.Says.APPS, NowRows.Senders(1, 10, outside = true).says)
        assertEquals(NowRows.Says.APPS, NowRows.Senders(1, 10, unnamed = more, others = more, asks = false).says)
        // Beside the apps that sent, and there alone, what was sent with no app's name is said too, above the floor.
        for (asks in listOf(true, false)) assertEquals(more, NowRows.Senders(1, 10, unnamed = more, asks = asks).also)
        assertEquals(0, NowRows.Senders(1, 10, unnamed = floor, others = more).also)
        assertEquals("said already", 0, NowRows.Senders(0, 0, unnamed = more).also)
    }

    /** An app taken back into the VPN was outside for the part of a window before that: nothing is said of every app until the window is past it. */
    @Test
    fun anAppTakenBackCountsAsOutsideUntilTheWindowIsPastIt() {
        val now = 1_800_000_000_000L
        fun back(minutes: Long) = NowRows.outsideUntil(NowRows.outsideUntil(0, leavesOut = true, now = 5), leavesOut = false, now = now - minutes * 60_000)
        val shown = Snapshot(now, Snapshot.STATES, now, Snapshot.SCREEN_ON, now - 3 * 60_000, now - 30 * 60_000, now - 3 * 60_000, emptyList())
        for ((window, minutes) in listOf(Snapshot.TEN_MINUTES to 10L, Snapshot.HOUR to 60L, Snapshot.SINCE_SCREEN_ON to 3L, Snapshot.WHILE_OFF to 30L)) {
            assertTrue("outside now", NowRows.outside(shown, window, NowRows.OUTSIDE))
            assertFalse("never", NowRows.outside(shown, window, 0))
            assertTrue("$window: back in it", NowRows.outside(shown, window, back(minutes - 1)))
            assertFalse("$window: back before it", NowRows.outside(shown, window, back(minutes)))
        }
        assertEquals(NowRows.Says.NOT_SEEN, NowRows.senders(shown, ten, asks = true, outsideUntil = back(9))?.says)
        assertEquals(NowRows.Says.NONE, NowRows.senders(shown, ten, asks = true, outsideUntil = back(10))?.says)
        assertEquals(NowRows.Says.NOT_SEEN, NowRows.offLine(shown, asks = true, outsideUntil = back(10))?.says)
        // Since when none is outside stays as it was, however often it is noted; and one left out anew is outside again.
        assertEquals(back(9), NowRows.outsideUntil(back(9), leavesOut = false, now = now))
        assertEquals(NowRows.OUTSIDE, NowRows.outsideUntil(back(9), leavesOut = true, now = now))
        assertEquals("none was ever", 0, NowRows.outsideUntil(0, leavesOut = false, now = now))
        // As the tunnel starts, with none left out: every app was outside until that moment, which is told as the moment before it.
        val started = NowRows.outsideUntil(now - 4 * 60_000, leavesOut = false, now = now - 4 * 60_000)
        assertEquals("four minutes after the start", NowRows.Says.NOT_SEEN, NowRows.senders(shown, ten, asks = true, outsideUntil = started)?.says)
        assertEquals("the screen came on after it", NowRows.Says.NONE, NowRows.senders(shown, Snapshot.SINCE_SCREEN_ON, asks = true, outsideUntil = started)?.says)
    }

    /** Why bytes have no state: each why with its bytes, most first, none for the whys with none. */
    @Test
    fun reasonsSayWhyBytesHaveNoState() {
        val app = app(
            1,
            Snapshot.reasonColumn(AppState.NO_ACCESS) to (10L to 0L),
            Snapshot.reasonColumn(AppState.LATE) to (100L to 5L),
            AppState.BACKGROUND to (7L to 0L),
        )
        assertEquals(
            listOf(NowRows.Reason(AppState.LATE, 100L, 5L), NowRows.Reason(AppState.NO_ACCESS, 10L, 0L)),
            NowRows.reasons(app, ten),
        )
        assertEquals(emptyList<NowRows.Reason>(), NowRows.reasons(app, Snapshot.HOUR))
        assertEquals(listOf(AppState.NO_ACCESS, AppState.LOCKED, AppState.LATE, AppState.NO_APP, AppState.NOT_TOLD), Snapshot.REASONS)
        assertEquals((5..9).toList(), Snapshot.REASONS.map(Snapshot::reasonColumn))
    }

    /** A destination: its name, or its address where it has none, and the DNS name beside it where it differs. */
    @Test
    fun aDestinationIsNamedAsW3NamesIt() {
        assertEquals("a.example" to "b.example", NowRows.destination("a.example", "b.example", "192.0.2.1"))
        assertEquals("a.example" to "", NowRows.destination("a.example", "a.example", "192.0.2.1"))
        assertEquals("a.example" to "", NowRows.destination("a.example", "", "192.0.2.1"))
        assertEquals("192.0.2.1" to "", NowRows.destination("", "", "192.0.2.1"))
        assertEquals(
            listOf(
                NowRows.NamedBy.DNS, NowRows.NamedBy.TLS, NowRows.NamedBy.QUIC, NowRows.NamedBy.ORGANISATION, NowRows.NamedBy.UNKNOWN,
                NowRows.NamedBy.PROXY, NowRows.NamedBy.UNKNOWN,
            ),
            (0..6).map(NowRows::namedBy),
        )
    }
}
