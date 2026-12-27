package org.visadahyu.datapavan.network.activity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.visadahyu.datapavan.network.log.AppState

class SnapshotTest {
    /**
     * The snapshot the engine itself wrote for this test (`snapshot.hex`, beside this class among the test
     * resources): its Rust test `the_kotlin_sides_snapshot_fixture_is_what_the_engine_writes` fails when the
     * engine writes otherwise, so that the reader here and the writer there cannot drift apart unseen.
     */
    private val fixture: ByteArray by lazy { read("snapshot.hex") }

    /** The same with connections kept open (`snapshot-kept.hex`), by its test `the_kotlin_sides_kept_fixture_is_what_the_engine_writes`. */
    private val kept: ByteArray by lazy { read("snapshot-kept.hex") }

    private fun read(name: String): ByteArray {
        val text = checkNotNull(SnapshotTest::class.java.getResource(name)) { "$name is missing" }.readText()
        val hex = text.lineSequence().filterNot { it.startsWith("#") }.joinToString("") { it.trim() }
        return ByteArray(hex.length / 2) { hex.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
    }

    /** 2026-11-17, 22:10 UTC, the engine's test's start. */
    private val t = 1_794_953_400_000L

    @Test
    fun readsWhatTheEngineWrites() {
        val snapshot = checkNotNull(Snapshot.parse(fixture)) { "the engine's snapshot is not read" }
        assertEquals(t + 4_000, snapshot.taken)
        // The last reading had no usage access; the screen is off, and last came on a second in.
        assertEquals(Snapshot.NO_ACCESS to t + 3_000, snapshot.known to snapshot.toldUntil)
        assertEquals(Snapshot.SCREEN_OFF to t + 1_000, snapshot.screen to snapshot.screenOnSince)
        // The screen was off for a minute before it came on.
        assertEquals(t - 59_000 to t + 1_000, snapshot.offFrom to snapshot.offUntil)
        assertEquals(listOf(null, 10_123, 10_124), snapshot.apps.map { it.uid })

        val noApp = snapshot.apps[0]
        assertEquals(AppState.NO_APP, noApp.now)
        assertEquals(50L to 0L, noApp.up(Snapshot.TEN_MINUTES, AppState.NONE) to noApp.down(Snapshot.TEN_MINUTES, AppState.NONE))
        // Counted three and a half seconds in, after the screen came on.
        assertEquals(50L, noApp.up(Snapshot.SINCE_SCREEN_ON, AppState.NONE))
        // In no state because Android named no app.
        assertEquals(50L, noApp.up(Snapshot.TEN_MINUTES, Snapshot.reasonColumn(AppState.NO_APP)))
        assertEquals(0L, noApp.up(Snapshot.TEN_MINUTES, Snapshot.reasonColumn(AppState.NO_ACCESS)))
        val encrypted = noApp.destinations.single()
        assertEquals(listOf(17, 1, 1, 2), listOf(encrypted.protocol, encrypted.namedBy, encrypted.ech, encrypted.dns))
        assertEquals(true, encrypted.cameIn)
        assertEquals("192.0.2.7" to 853, encrypted.address.hostAddress to encrypted.port)
        assertEquals(listOf("dns.example", "other.example", "sample", ""), listOf(encrypted.name, encrypted.dnsName, encrypted.resolver, encrypted.organisation))
        assertEquals(listOf(50L, 0L, 50L, 0L, 50L, 0L), encrypted.bytes)
        // Version 3: directly, and no app went through a WireGuard tunnel.
        assertEquals(org.visadahyu.datapavan.network.log.LogRecord.VIA_DIRECT to 0L, encrypted.via to encrypted.tunnel)
        assertEquals(listOf(0L, 0L, 0L), snapshot.apps.map { it.throughTunnel })
        // Version 4: no proxy.
        assertNull(encrypted.proxy)

        val app = snapshot.apps[1]
        assertEquals(AppState.BACKGROUND, app.now)
        assertEquals(false to false, app.isTool to app.throughTool)
        // Each second in the state told: in use, with its notification, in the background, and the last not told yet.
        val ten = (0 until Snapshot.COLUMNS).map { app.up(Snapshot.TEN_MINUTES, it) to app.down(Snapshot.TEN_MINUTES, it) }
        assertEquals(listOf(0L to 0L, 100L to 0L, 200L to 0L, 300L to 0L, 400L to 1_000L) + List(5) { 0L to 0L }, ten)
        assertEquals(ten, (0 until Snapshot.COLUMNS).map { app.up(Snapshot.HOUR, it) to app.down(Snapshot.HOUR, it) })
        // Since the screen came on, a second in: not the second in use before it, which was while it was off.
        val since = (0..AppState.NOT_YET).map { app.up(Snapshot.SINCE_SCREEN_ON, it) }
        assertEquals(listOf(0L, 0L, 200L, 300L, 400L), since)
        val off = (0..AppState.NOT_YET).map { app.up(Snapshot.WHILE_OFF, it) }
        assertEquals(listOf(0L, 100L, 0L, 0L, 0L), off)
        val web = app.destinations.single()
        assertEquals(listOf(6, 0, 0, 0), listOf(web.protocol, web.namedBy, web.ech, web.dns))
        assertEquals("198.51.100.9" to 443, web.address.hostAddress to web.port)
        assertEquals("www.example.com" to "", web.name to web.dnsName)
        assertEquals(0L to 0, web.asn to web.network)
        assertEquals(listOf(1_000L, 1_000L, 1_000L, 1_000L, 900L, 1_000L), web.bytes)
        // Version 9: of the thousand, what was sent in the background and with the notification; neither the hundred in use nor the
        // four hundred not told yet. With one destination, the app's own columns.
        for (window in listOf(Snapshot.TEN_MINUTES, Snapshot.HOUR, Snapshot.SINCE_SCREEN_ON)) {
            assertEquals(300L to 200L, web.sentInBackground(window) to web.sentWithNotification(window))
            assertEquals(300L to 200L, app.up(window, AppState.BACKGROUND) to app.up(window, AppState.NOTIFICATION))
        }
        assertEquals("a flow of no app has no state", List(6) { 0L }, encrypted.away)
        assertNull(web.proxy)

        // Version 4: a destination through a SOCKS5 proxy its bytes declared (ADR 0052); version 5: as "Now" shows it
        // with the switch off, its first hop, named by the proxy's DNS name, nothing asked, and shown there only.
        val proxied = snapshot.apps[2].destinations.single()
        assertEquals("proxy.example.net" to 0, proxied.name to proxied.namedBy)
        assertEquals("203.0.113.5" to 1080, proxied.address.hostAddress to proxied.port)
        assertEquals(
            org.visadahyu.datapavan.network.log.LogRecord.Proxy(
                org.visadahyu.datapavan.network.log.LogRecord.PROXY_SOCKS5, password = true,
                proxyName = "proxy.example.net", organisation = "Hetzner Online GmbH", trackers = listOf(49, 312),
                // A snapshot's proxy block is the log's, which says whether it is local (version 7) and which trackers the app gave (9).
                local = false, sureTrackers = listOf(312),
            ),
            proxied.proxy,
        )
        assertEquals(true, proxied.shownOnly)
        assertEquals(listOf(false, false), listOf(encrypted.shownOnly, web.shownOnly))
        // Version 8: no app kept a connection open.
        assertEquals(List(3) { null }, listOf(encrypted, web, proxied).map { it.kept })
        assertEquals(emptyList<Any>(), snapshot.apps.flatMap { it.keptAlone } + snapshot.keptOff)
        // Version 10: nor kept sending.
        assertEquals(List(18) { null }, snapshot.apps.flatMap { it.sending + it.sendingAway })
    }

    /** Version 8 (DESIGN §13.3, BH7): what is said of connections kept open, at each of its three places, as the engine writes it. */
    @Test
    fun readsWhatIsSaidOfConnectionsKeptOpen() {
        val snapshot = checkNotNull(Snapshot.parse(kept)) { "the engine's snapshot is not read" }
        val beat = Snapshot.Kept(
            begun = 1_000, until = 700_000, seconds = 690, connections = 2, rhythm = 30, serversBeat = true, sent = 11, received = 12,
            notification = true, appSent = false, service = true,
        )
        val uneven = beat.copy(rhythm = 0, serversBeat = false, notification = false, appSent = true, service = false)
        val app = snapshot.apps.single()
        assertEquals(beat, app.destinations.single().kept)
        assertEquals(listOf(Snapshot.KeptRoute(2, 3, uneven)), app.keptAlone)
        assertEquals(
            listOf(
                Snapshot.KeptOff(10_124, "a.example", Snapshot.KeptRoute(0, 0, uneven)),
                Snapshot.KeptOff(10_124, "", Snapshot.KeptRoute(1, 0, uneven)),
            ),
            snapshot.keptOff,
        )
        // Version 10: after what the app kept open, the times in which it kept sending, in the first two of the three windows.
        val away = Snapshot.Sending(seconds = 31, packets = 155, bytes = 9_000, background = 20, notification = 11, times = 1)
        assertEquals(
            listOf(Snapshot.Sending(42, 336, 24_000, 0, 0, 2), Snapshot.Sending(600, 4_800, 360_000, 0, 0, 3), null),
            app.sending,
        )
        assertEquals(listOf(away, away, null), app.sendingAway)
        assertEquals("two apps are not the same with another", listOf(false, false), listOf(app.copy(sending = app.sendingAway), app.copy(sendingAway = app.sending)).map { it == app })
        // The last block: its flags, its times, the seconds and the connections, the rhythm, the bytes.
        val last = kept.size - (1 + 8 + 8 + 3 * 4 + 8 + 8)
        val buffer = { bytes: ByteArray -> java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN) }
        val with = { change: (ByteArray) -> Unit -> Snapshot.parse(kept.copyOf().also(change)) }
        assertEquals(true, with { it[last] = 0b11100 }?.keptOff?.get(1)?.route?.kept?.run { notification && appSent && service })
        val apps = with { it[last] = 0b01; buffer(it).putInt(last + 1 + 16 + 8, 60) }?.keptOff?.get(1)?.route?.kept
        assertEquals(60 to false, apps?.rhythm to apps?.serversBeat)
        assertNull("a flag the engine never writes", with { it[last] = 0b101000 })
        assertNull("a rhythm of nothing", with { it[last] = 0b01 })
        assertNull("a rhythm not said", with { buffer(it).putInt(last + 1 + 16 + 8, 60) })
        assertNull("the server's beat with no rhythm", with { it[last] = 0b10 })
        assertNull("ended before it began", with { buffer(it).putLong(last + 1, 700_001) })
        assertNull("ended as it began", with { buffer(it).putLong(last + 1, 700_000) })
        // The byte before the destination's own says 1 or 0, and no other.
        val block = 1 + 8 + 8 + 3 * 4 + 8 + 8
        val ended = kept.size - block - (4 + 5 + 1) - block - (4 + 5 + 1 + "a.example".length) - 2
        val sending = ended - 6 - 4 * 24
        val said = sending - block - 5 - 1 - 4 - block - 1
        assertEquals(1, kept[said].toInt())
        assertNull("said twice", with { it[said] = 2 })
        assertEquals("two apps are not the same with another statement", false, app == app.copy(keptAlone = emptyList()))
        assertNull("for no time", with { buffer(it).putInt(last + 1 + 16, 0) })
        assertNull("on no connection", with { buffer(it).putInt(last + 1 + 16 + 4, 0) })
        assertNull("no such route", with { it[last - 1 - 5] = 4 })
        // What the app kept sending, first of all and then of the times it was not used in: a byte, then seconds, packets, bytes, in the
        // background, with its notification, and how many.
        val told = { at: Int, value: Int -> with { buffer(it).putInt(sending + 1 + 4 * at, value) }?.apps?.single()?.sending?.first() }
        assertEquals(42 to 336L, told(0, 42)?.run { seconds to packets })
        assertEquals("more than an Int holds", 0xffffffffL to 0xfffffffeL, told(1, -1)?.packets?.to(told(2, -2)?.bytes))
        assertEquals("all of it in the background", 42, told(3, 42)?.background)
        assertNull("more in the background than it lasted", told(3, 43))
        assertNull("more with its notification", told(4, 43))
        assertNull("less than nothing", told(3, -1))
        assertNull("no time at all", told(0, 0))
        assertNull("no packet", told(1, 0))
        assertNull("not itself among them", told(5, 0))
        assertNull("said twice", with { it[sending] = 2 })
        val second = sending + 1 + 24
        assertNull("both together more than it lasted", with { buffer(it).putInt(second + 1 + 4 * 3, 21) })
        assertNull("in use throughout, among those not", with { buffer(it).putInt(second + 1 + 4 * 3, 0).putInt(second + 1 + 4 * 4, 0) })
        assertNull("a number beside no tunnel", with { it[last - 1 - 4] = 9 })
        for (length in 0..kept.size) if (length < kept.size) assertNull(Snapshot.parse(kept.copyOf(length)))
        for (at in kept.indices) for (value in listOf(0, 1, 2, 4, 16, 0x7f, 0x80, 0xff)) with { it[at] = value.toByte() }
    }

    /**
     * Version 5: a destination's flags' bit 1 says "shown here only", read on an app's own proxy's first hop kept whole,
     * and (unit D, R10) on a circumvention tool's own connection, with no proxy, at an address that is not one of zeros.
     * On one left out, a plain request, or a destination with no proxy at an address of zeros, which the engine never
     * marks so, and any bit above it, the snapshot is refused.
     */
    @Test
    fun readsAFirstHopShownOnlyAndRefusesTheBitElsewhere() {
        val header = 1 + 8 + 1 + 8 + 1 + 3 * 8 + 4
        val app = 4 + 1 + 1 + Snapshot.WINDOWS * Snapshot.COLUMNS * 2 * 8 + 2
        // The flags byte of the first app's destination, which has no proxy, and of the third app's, a first hop.
        val noProxy = header + app + 4
        val third = header + (0..1).sumOf { app + destinationsOf(it) + AFTER } + app + 4
        val proxied = checkNotNull(Snapshot.parse(fixture)).apps[2].destinations.single()
        // The last destination's proxy: after it whether anything is said of a connection kept open, then the app's end and the snapshot's.
        val kind = fixture.size - 2 - AFTER - 1 - proxyBytes(proxied.proxy)
        val set = { bytes: ByteArray, at: Int, value: Int -> bytes.copyOf().also { it[at] = value.toByte() } }
        assertEquals(0b10, fixture[third].toInt())
        assertEquals(false, Snapshot.parse(set(fixture, third, 0))?.apps?.get(2)?.destinations?.single()?.shownOnly)
        // Unit D: with no proxy, a tool's own place shown here only, at its own address; at one of zeros, refused.
        val own = checkNotNull(Snapshot.parse(set(fixture, noProxy, fixture[noProxy].toInt() or 0b10))) { "a tool's own place" }
        val place = own.apps[0].destinations.single()
        assertEquals(true to null, place.shownOnly to place.proxy)
        assertEquals(false, place.address.isAnyLocalAddress)
        val length = fixture[noProxy + 1].toInt()
        val zeros = set(fixture, noProxy, fixture[noProxy].toInt() or 0b10).also { bytes -> for (i in 0 until length) bytes[noProxy + 2 + i] = 0 }
        assertNull("no proxy at an address of zeros", Snapshot.parse(zeros))
        // The same address of zeros without the bit is read: a place left out, as the log's.
        val unmarked = fixture.copyOf().also { bytes -> for (i in 0 until length) bytes[noProxy + 2 + i] = 0 }
        assertEquals(true, Snapshot.parse(unmarked)?.apps?.get(0)?.destinations?.single()?.address?.isAnyLocalAddress)
        assertNull("left out", Snapshot.parse(set(fixture, kind + 1, fixture[kind + 1].toInt() or 16)))
        val forward = org.visadahyu.datapavan.network.log.LogRecord.PROXY_FORWARD
        assertNull("a plain request", Snapshot.parse(set(fixture, kind, forward)))
        assertEquals(
            forward,
            Snapshot.parse(set(set(fixture, kind, forward), third, 0))?.apps?.get(2)?.destinations?.single()?.proxy?.kind,
        )
        for (bit in 2..7) {
            assertNull("bit $bit", Snapshot.parse(set(fixture, third, 0b10 or (1 shl bit))))
        }
        // Version 6 (the proxy record's unit B, review B-rest 4): a plain request to Android's setting is a first hop
        // shown here only (R7), and the log's "unsure" is never a snapshot's, left out or not.
        val flags = fixture[kind + 1].toInt()
        val toSetting = Snapshot.parse(set(set(fixture, kind, forward), kind + 1, flags or 1))?.apps?.get(2)?.destinations?.single()
        assertEquals(true to true, toSetting?.shownOnly to toSetting?.proxy?.setting)
        val mtproto = org.visadahyu.datapavan.network.log.LogRecord.PROXY_MTPROTO
        val leftOut = set(set(set(fixture, third, 0), kind, mtproto), kind + 1, 0x10)
        assertEquals(true, Snapshot.parse(leftOut)?.apps?.get(2)?.destinations?.single()?.proxy?.leftOut)
        assertNull("unsure", Snapshot.parse(set(leftOut, kind + 1, 0x50)))
    }

    /**
     * A code the engine never writes, for what the last reading knew, the screen or an app's state now, is
     * refused, and the highest of each it writes is read (review b1 of W5's second part, Kotlin, finding 6).
     */
    @Test
    fun refusesACodeTheEngineNeverWrites() {
        // Version, taken (8), known; told until (8), screen; since, off from and until (8 each), the apps' count
        // (4); the first app's UID (4), now.
        val known = 1 + 8
        val screen = known + 1 + 8
        val now = screen + 1 + 3 * 8 + 4 + 4
        val with = { at: Int, value: Int -> Snapshot.parse(fixture.copyOf().also { it[at] = value.toByte() }) }
        assertEquals(Snapshot.LOCKED, with(known, Snapshot.LOCKED)?.known)
        assertNull(with(known, Snapshot.LOCKED + 1))
        assertEquals(Snapshot.SCREEN_UNKNOWN, with(screen, Snapshot.SCREEN_UNKNOWN)?.screen)
        assertNull(with(screen, Snapshot.SCREEN_UNKNOWN + 1))
        assertEquals(AppState.NOT_YET, with(now, AppState.NOT_YET)?.apps?.get(0)?.now)
        assertEquals(AppState.NOT_TOLD, with(now, AppState.NOT_TOLD)?.apps?.get(0)?.now)
        for (code in listOf(AppState.NONE, AppState.NOT_YET + 1, 0x0f, AppState.NO_ACCESS or AppState.IN_USE, 0x60, 0xff)) {
            assertNull("state $code", with(now, code))
        }
    }

    /**
     * Bytes in no state by why that do not add up to the column of no state, and a window while the screen was
     * off that ends before it began, or has an end and no start, are refused (W5's third part).
     */
    @Test
    fun refusesReasonsThatDoNotAddUpAndAWindowBackwards() {
        val buffer = { bytes: ByteArray -> java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN) }
        // The first app's bytes: after the head (1 + 8 + 1 + 8 + 1 + 3 × 8 + 4), its UID, now and flags.
        val firstBytes = 1 + 8 + 1 + 8 + 1 + 3 * 8 + 4 + 4 + 1 + 1
        val noAppWhy = firstBytes + Snapshot.reasonColumn(AppState.NO_APP) * 2 * 8
        assertNull(Snapshot.parse(fixture.copyOf().also { buffer(it).putLong(noAppWhy, 49) }))
        val noAccessWhy = firstBytes + Snapshot.reasonColumn(AppState.NO_ACCESS) * 2 * 8
        assertNull(Snapshot.parse(fixture.copyOf().also { buffer(it).putLong(noAccessWhy, 1) }))
        val offFrom = 1 + 8 + 1 + 8 + 1 + 8
        assertNull(Snapshot.parse(fixture.copyOf().also { buffer(it).putLong(offFrom, t + 1_001) }))
        assertNull(Snapshot.parse(fixture.copyOf().also { buffer(it).putLong(offFrom, 0) }))
        // Still off: an end of 0 with any start.
        val stillOff = Snapshot.parse(fixture.copyOf().also { buffer(it).putLong(offFrom + 8, 0) })
        assertEquals(t - 59_000 to 0L, stillOff?.offFrom to stillOff?.offUntil)
        assertEquals(t + 1_000, Snapshot.parse(fixture.copyOf().also { buffer(it).putLong(offFrom, t + 1_000) })?.offFrom)
    }

    /**
     * Version 9 (ADR 0061): each window's two numbers of what was sent while the app was not used are read in their own places; one
     * that is more than was sent, both together more, or below nought, is refused.
     */
    @Test
    fun readsWhatWasSentAwayAndRefusesMoreThanWasSent() {
        val buffer = { bytes: ByteArray -> java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN) }
        val away = checkNotNull(Snapshot.parse(kept)).apps.single().destinations.single()
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L, 6L) to listOf(1L, 0L, 2L, 1L, 0L, 4L), away.bytes to away.away)
        assertEquals(listOf(1L, 2L, 0L), (0..2).map(away::sentInBackground))
        assertEquals(listOf(0L, 1L, 4L), (0..2).map(away::sentWithNotification))
        // The first app's destination, of no app: 50 bytes sent in each window, none of them in a state.
        val first = 1 + 8 + 1 + 8 + 1 + 3 * 8 + 4
        val at = first + 4 + 1 + 1 + Snapshot.WINDOWS * Snapshot.COLUMNS * 2 * 8 + 2 + destinationsOf(0) - 7 - 6 * 8
        val with = { window: Int, background: Long, notification: Long ->
            val bytes = fixture.copyOf()
            buffer(bytes).putLong(at + window * 16, background).putLong(at + window * 16 + 8, notification)
            Snapshot.parse(bytes)?.apps?.get(0)?.destinations?.single()?.away
        }
        for (window in 0..2) {
            assertEquals(listOf(20L, 30L), with(window, 20, 30)?.subList(window * 2, window * 2 + 2))
            assertEquals(50L, with(window, 50, 0)?.get(window * 2))
            assertNull("more than was sent", with(window, 51, 0))
            assertNull("more than was sent", with(window, 0, 51))
            assertNull("together more than was sent", with(window, 20, 31))
            assertNull("less than nothing", with(window, -1, 0))
            assertNull("less than nothing", with(window, 0, -1))
            assertNull("a sum past its type", with(window, Long.MAX_VALUE, Long.MAX_VALUE))
        }
    }

    /** A snapshot that lists one UID twice is refused (nit 10): the view keys its rows by UID. */
    @Test
    fun refusesAUidListedTwice() {
        val first = 1 + 8 + 1 + 8 + 1 + 3 * 8 + 4
        val second = first + 4 + 1 + 1 + Snapshot.WINDOWS * Snapshot.COLUMNS * 2 * 8 + 2 + destinationsOf(0) + AFTER
        val twice = fixture.copyOf().also { java.nio.ByteBuffer.wrap(it).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(second, -1) }
        assertNull(Snapshot.parse(twice))
        // The same place given another UID reads: it is the second app's UID.
        val other = fixture.copyOf().also { java.nio.ByteBuffer.wrap(it).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(second, 10_125) }
        assertEquals(listOf(null, 10_125, 10_124), Snapshot.parse(other)?.apps?.map { it.uid })
    }

    /**
     * The flags' third bit says a circumvention tool has bytes with no place in the view's windows (unit D, R10: its
     * own connections' places dropped once their window ended), and only for the app it is set on: the view says so from
     * it. The chain's tool (bit 0) and a tool that is not chained, which the bit 0 does not mark, alike.
     */
    @Test
    fun readsTheToolsServersHidden() {
        assertEquals(listOf(false, false, false), checkNotNull(Snapshot.parse(fixture)).apps.map { it.serversHidden })
        val first = 1 + 8 + 1 + 8 + 1 + 3 * 8 + 4
        val second = first + 4 + 1 + 1 + Snapshot.WINDOWS * Snapshot.COLUMNS * 2 * 8 + 2 + destinationsOf(0) + AFTER
        val hidden = fixture.copyOf().also { it[second + 5] = (it[second + 5].toInt() or 0b101).toByte() }
        val app = checkNotNull(Snapshot.parse(hidden)).apps
        assertEquals(listOf(false, true, false), app.map { it.serversHidden })
        assertEquals(true to false, app[1].isTool to app[1].throughTool)
        // A tool that is not chained: the bit alone.
        val unchained = fixture.copyOf().also { it[second + 5] = (it[second + 5].toInt() or 0b100).toByte() }
        val read = checkNotNull(Snapshot.parse(unchained)).apps[1]
        assertEquals(Triple(true, false, false), Triple(read.serversHidden, read.isTool, read.throughTool))
    }

    /**
     * Version 3: a destination's route and an app's tunnel (W7). The first app's one destination goes through tunnel
     * 5, and the second app through tunnel 9 with its destinations not kept; a route the engine never writes, or a
     * number beside no tunnel, is refused.
     */
    @Test
    fun readsEachDestinationsRouteAndAnAppsTunnel() {
        val buffer = { bytes: ByteArray -> java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN) }
        val first = 1 + 8 + 1 + 8 + 1 + 3 * 8 + 4
        // The route's five bytes, then the destination's proxy, none, and nothing said of it (version 8): a byte each.
        val route = first + 4 + 1 + 1 + Snapshot.WINDOWS * Snapshot.COLUMNS * 2 * 8 + 2 + destinationsOf(0) - 7
        val appTunnel = route + 7
        val routed = fixture.copyOf().also {
            it[route] = 2
            buffer(it).putInt(route + 1, 5)
            buffer(it).putInt(fixture.size - 2 - AFTER, 9)
        }
        val snapshot = checkNotNull(Snapshot.parse(routed))
        val destination = snapshot.apps[0].destinations.single()
        assertEquals(org.visadahyu.datapavan.network.log.LogRecord.VIA_TUNNEL to 5L, destination.via to destination.tunnel)
        assertEquals(listOf(0L, 0L, 9L), snapshot.apps.map { it.throughTunnel })
        assertEquals(0, buffer(fixture).getInt(appTunnel))
        for (code in listOf(4, 0x80, 0xff)) {
            assertNull("no such route: $code", Snapshot.parse(fixture.copyOf().also { it[route] = code.toByte() }))
        }
        // Version 7 (the proxy record's unit S2): through the network's own proxy, with no tunnel's number.
        val proxied = checkNotNull(Snapshot.parse(fixture.copyOf().also { it[route] = 3 })).apps[0].destinations.single()
        assertEquals(org.visadahyu.datapavan.network.log.LogRecord.VIA_NETWORK_PROXY to 0L, proxied.via to proxied.tunnel)
        assertNull("the network's proxy beside a number", Snapshot.parse(fixture.copyOf().also { it[route] = 3; buffer(it).putInt(route + 1, 5) }))
        assertNull("a tunnel of no number", Snapshot.parse(fixture.copyOf().also { it[route] = 2 }))
        assertNull("a number beside no tunnel", Snapshot.parse(fixture.copyOf().also { buffer(it).putInt(route + 1, 5) }))
    }

    /** The bytes the first app's destinations take in the fixture. */
    private fun destinationsOf(app: Int): Int {
        val snapshot = checkNotNull(Snapshot.parse(fixture))
        return snapshot.apps[app].destinations.sumOf { d ->
            5 + 1 + d.address.address.size + 2 + 4 + 1 +
                listOf(d.name, d.dnsName, d.resolver, d.organisation).sumOf { 1 + it.toByteArray().size } + 12 * 8 + 5 +
                proxyBytes(d.proxy) + 1
        }
    }

    /** The bytes a destination's proxy takes (version 4): one for none. */
    private fun proxyBytes(proxy: org.visadahyu.datapavan.network.log.LogRecord.Proxy?): Int {
        proxy ?: return 1
        val asked = when {
            proxy.askedPort < 0 -> 0
            proxy.asked.contains(':') -> 1 + 16 + 1 + 2
            proxy.asked.all { it.isDigit() || it == '.' } -> 1 + 4 + 1 + 2
            else -> 1 + 1 + proxy.asked.toByteArray().size + 2
        }
        return 2 + asked + listOf(proxy.proxyName, proxy.organisation, proxy.cover).sumOf { 1 + it.toByteArray().size } +
            1 + 4 * proxy.trackers.size
    }

    /** No snapshot, cut short anywhere or with any byte changed, makes the reader throw: it reads it or refuses it. */
    @Test
    fun noSnapshotCrashesTheReader() {
        for (length in 0..fixture.size) Snapshot.parse(fixture.copyOf(length))
        for (at in fixture.indices) {
            for (value in listOf(0, 1, 2, 4, 16, 0x7f, 0x80, 0xff)) {
                Snapshot.parse(fixture.copyOf().also { it[at] = value.toByte() })
            }
        }
        assertNull(Snapshot.parse(fixture.copyOf(fixture.size - 1)))
        assertNull(Snapshot.parse(fixture + 0))
        assertNull("version 1", Snapshot.parse(fixture.copyOf().also { it[0] = 1 }))
        assertNull("version 2", Snapshot.parse(fixture.copyOf().also { it[0] = 2 }))
        assertNull("version 3", Snapshot.parse(fixture.copyOf().also { it[0] = 3 }))
        assertNull("version 4", Snapshot.parse(fixture.copyOf().also { it[0] = 4 }))
        assertNull("version 5", Snapshot.parse(fixture.copyOf().also { it[0] = 5 }))
        assertNull("version 6", Snapshot.parse(fixture.copyOf().also { it[0] = 6 }))
        assertNull("version 7", Snapshot.parse(fixture.copyOf().also { it[0] = 7 }))
        assertNull("version 8", Snapshot.parse(fixture.copyOf().also { it[0] = 8 }))
        assertNull("version 9", Snapshot.parse(fixture.copyOf().also { it[0] = 9 }))
        assertNull("version 10", Snapshot.parse(fixture.copyOf().also { it[0] = 10 }))
        assertNull(Snapshot.parse(fixture.copyOf().also { it[0] = 12 }))
        assertNull("no engine runs", Snapshot.parse(ByteArray(0)))
    }

    private companion object {
        /**
         * After an app's destinations: its tunnel's number, the count of what is said of its connections kept open (version 8), and for each
         * of three windows two bytes, 0 where it did not keep sending (version 10).
         */
        const val AFTER = 4 + 1 + 6
    }
}
