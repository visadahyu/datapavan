package org.visadahyu.datapavan.network.activity

import java.io.File
import java.net.InetAddress
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.audit.ServiceState
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.log.AppState
import org.visadahyu.datapavan.network.log.LogRecord

/** What "Now" says of connections that apps kept open (DESIGN §13.3, BH7), in the English the user reads. */
class KeptRowsTest {
    private fun at(text: String) = LocalDateTime.parse(text).toInstant(ZoneOffset.UTC).toEpochMilli()
    private val taken = at("2026-12-25T08:10:30")
    private val hour = 3_600
    private val names = mapOf(10_123 to "Messenger", 10_124 to "Mail")

    private fun kept(
        until: String = "2026-12-25T08:09:00", seconds: Int = 2 * hour + 60, connections: Int = 1, rhythm: Int = 30, serversBeat: Boolean = false,
        notification: Boolean = false, appSent: Boolean = true, service: Boolean = false,
    ) = Snapshot.Kept(at(until) - seconds * 1_000L, at(until), seconds, connections, rhythm, serversBeat, 6_720, 5_760, notification, appSent, service)

    private fun place(name: String, bytes: Long, kept: Snapshot.Kept? = null) = Snapshot.Destination(
        6, 0, 0, 0, false, InetAddress.getByAddress(byteArrayOf(192.toByte(), 0, 2, 1)), 443, 0, 0, name, "", "", "", listOf(0, bytes, 0, bytes, 0, bytes), kept = kept,
    )

    private fun app(vararg places: Snapshot.Destination, alone: List<Snapshot.KeptRoute> = emptyList()) = Snapshot.App(
        10_123, AppState.BACKGROUND, isTool = false, throughTool = false, bytes = LongArray(Snapshot.WINDOWS * Snapshot.COLUMNS * 2), destinations = places.toList(), keptAlone = alone,
    )

    private fun snapshot(on: String? = "2026-12-25T07:00:00", keptOff: List<Snapshot.KeptOff> = emptyList(), vararg apps: Snapshot.App) = Snapshot(
        taken, Snapshot.STATES, taken - 2_000, Snapshot.SCREEN_ON, on?.let(::at) ?: 0, at("2026-12-24T23:00:00"), on?.let(::at) ?: 0, apps.toList(), keptOff,
    )

    private val texts = listOf("strings.xml", "strings_untranslated.xml").map { File("src/main/res/values/$it") }.filter(File::isFile).joinToString("") { it.readText() }

    private fun name(id: Int, of: Class<*>) = of.fields.first { it.type == Int::class.javaPrimitiveType && it.getInt(null) == id }.name

    private fun english(say: KeptSay): String {
        val many = say.many
        val words = if (many == null) {
            Regex("<string name=\"${name(say.words, R.string::class.java)}\">(.*?)</string>").find(texts)!!.groupValues[1]
        } else {
            val all = Regex("<plurals name=\"${name(many, R.plurals::class.java)}\">(.*?)</plurals>", RegexOption.DOT_MATCHES_ALL).find(texts)!!.groupValues[1]
            Regex("quantity=\"${if (say.count == 1) "one" else "other"}\">(.*?)</item>").find(all)!!.groupValues[1]
        }
        val with = say.with.map { value ->
            when (value) {
                is KeptValue.Length -> (value.ms / 1_000).let { if (it < 180) "$it seconds" else if (it < 3_600) "${it / 60} min" else "${it / 3_600} h ${it % 3_600 / 60} min" }
                is KeptValue.Time -> LocalDateTime.ofEpochSecond(value.wall / 1_000, 0, ZoneOffset.UTC).toString().replace('T', ' ').let { if (value.day) it else it.drop(11) }
                is KeptValue.Size -> "${value.bytes} B"
                is KeptValue.App -> names.getValue(value.uid)
                is KeptValue.Place -> value.name
                is KeptValue.Tunnel -> "Tunnel ${value.number}"
            }
        }
        val text = words.replace("\\'", "'").replace("\\\"", "\"")
        return String.format(Locale.ROOT, text, *(if (many == null) with.toTypedArray() else arrayOf(say.count)))
    }

    private fun lines(kept: Snapshot.Kept) = KeptRows.lines(kept, taken).map(::english)

    /** A messenger's own beat: how long, until when, the rhythm and the bytes, and nothing of what for. */
    @Test
    fun aBeatOfTheAppsOwnIsToldWithItsTimeAndItsBytes() {
        assertEquals(
            listOf(
                "Kept a connection open for 2 h 1 min while you were not using the app, until 08:09.",
                "A little data passed about every 30 seconds.",
                "In that time: 6720 B sent, 5760 B received.",
            ),
            lines(kept()),
        )
        assertEquals("It used 7 connections for this.", lines(kept(connections = 7))[1])
    }

    /**
     * Where the notification could show, or a service ran that may show none, a player or a call may have been in use: never "while you were
     * not using the app", and one reason for it, never both.
     */
    @Test
    fun anAppThatMayHaveBeenInUseIsNotSaidToBeUnused() {
        val service = "In that time the app ran a foreground service. It is not allowed to show notifications."
        val notification = "Its notification could show in that time."
        for ((kept, reason) in listOf(kept(notification = true) to notification, kept(notification = true, service = true) to notification, kept(service = true) to service)) {
            val said = lines(kept)
            assertEquals("Kept a connection open for 2 h 1 min while the app was not on your screen, until 08:09.", said[0])
            assertEquals(reason, said.last())
            assertEquals(4, said.size)
            assertFalse(said.any { "not using" in it })
        }
        assertEquals(3, lines(kept()).size)
    }

    /** A time of day names the latest such time: one a day ago or more has its day, as where the phone lay with its screen off for days. */
    @Test
    fun aTimeOfAnotherDayIsToldWithItsDay() {
        fun until(at: String) = lines(kept(until = at))[0].substringAfter("until ")
        assertEquals("08:10.", until("2026-12-25T08:10:00"))
        assertEquals("08:11.", until("2026-12-24T08:11:00"))
        assertEquals("2026-12-24 08:10.", until("2026-12-24T08:10:00"))
        val ended = listOf(Snapshot.KeptOff(10_123, "chat.example", Snapshot.KeptRoute(0, 0, kept("2026-12-23T03:00:00"))))
        assertEquals("2026-12-23 03:00.", english(KeptRows.ended(snapshot(keptOff = ended), null)[0].lines[0]).substringAfter("until "))
    }

    /** The server's beat, with and without the app's own data; and no rhythm, where the server began some, never how often. */
    @Test
    fun whoseTheRhythmIsAndThatTheServerBeganSomeAreTold() {
        assertEquals("The server sent a little data about every 45 seconds. The app sent nothing back.", lines(kept(rhythm = 45, serversBeat = true, appSent = false))[1])
        assertEquals("The server sent a little data about every 45 seconds. The app sent data now and then.", lines(kept(rhythm = 45, serversBeat = true))[1])
        assertEquals("A little data passed at uneven times, and the server began some of it.", lines(kept(rhythm = 0))[1])
        // "About": in seconds under three minutes, then the nearest minute.
        assertEquals(
            listOf("179 seconds", "3 min", "4 min", "5 min", "9 min"),
            listOf(179, 180, 240, 270, 560).map { lines(kept(rhythm = it))[1].substringAfter("every ").removeSuffix(".") },
        )
    }

    /** Said where it lasted into the window shown, as the engine counts windows: whole minutes, or from the screen's coming on. */
    @Test
    fun aStatementShowsInTheWindowsItLastedInto() {
        val snapshot = snapshot(on = "2026-12-25T07:30:00")
        fun windows(until: String) = (Snapshot.TEN_MINUTES..Snapshot.SINCE_SCREEN_ON).filter { KeptRows.shown(kept(until), snapshot, it) != null }
        assertEquals(listOf(0, 1, 2), windows("2026-12-25T08:01:00"))
        assertEquals(listOf(1, 2), windows("2026-12-25T08:00:59"))
        assertEquals(listOf(1, 2), windows("2026-12-25T07:30:00"))
        assertEquals(listOf(1), windows("2026-12-25T07:29:59"))
        assertEquals(listOf(1), windows("2026-12-25T07:11:00"))
        assertEquals(emptyList<Int>(), windows("2026-12-25T07:10:59"))
        // The screen's coming on not known: no such window.
        assertNull(KeptRows.shown(kept(), snapshot(on = null), Snapshot.SINCE_SCREEN_ON))
        assertNull(KeptRows.shown(null, snapshot, Snapshot.HOUR))
        val app = app(place("a.example", 9, kept("2026-12-25T07:20:00")))
        assertEquals(listOf(false, true, false), (0..2).map { KeptRows.any(app, snapshot, it) })
        assertTrue(KeptRows.any(app(alone = listOf(Snapshot.KeptRoute(LogRecord.VIA_TOOL, 0, kept()))), snapshot, 0))
    }

    /** Of connections whose destination is not kept, the longest of each route, each said to be that. */
    @Test
    fun aConnectionWithoutItsDestinationIsToldByItsRoute() {
        val snapshot = snapshot()
        val alone = listOf(
            Snapshot.KeptRoute(LogRecord.VIA_TOOL, 0, kept()), Snapshot.KeptRoute(LogRecord.VIA_TUNNEL, 3, kept(seconds = 900)),
            Snapshot.KeptRoute(LogRecord.VIA_TUNNEL, 4, kept(until = "2026-12-25T06:00:00")),
        )
        val said = KeptRows.alone(app(alone = alone), snapshot, Snapshot.HOUR).map(::english)
        assertEquals(8, said.size)
        assertEquals("The longest of its connections through your tool:", said[0])
        assertEquals("The longest of its connections through Tunnel 3:", said[4])
        assertEquals("Kept a connection open for 15 min while you were not using the app, until 08:09.", said[5])
    }

    /** A destination with something said of it is among the first, though its bytes are few; the order stays the bytes'. */
    @Test
    fun aDestinationWithAStatementIsAmongTheFirst() {
        val snapshot = snapshot()
        val places = (9 downTo 1).map { n -> place("$n.example", n * 100L, if (n == 2) kept() else null) }
        fun first(all: List<Snapshot.Destination>, window: Int = Snapshot.HOUR) = KeptRows.first(all, 5, snapshot, window).map { it.name.take(1).toInt() }
        assertEquals(listOf(9, 8, 7, 6, 2), first(places))
        assertEquals(listOf(9, 8, 7, 6, 5), first(places.map { it.copy(kept = null) }))
        assertEquals("not in a window it did not last into", listOf(9, 8, 7, 6, 5), first(places.map { it.copy(kept = kept("2026-12-25T07:20:00")) }, Snapshot.TEN_MINUTES))
        val early = places.map { if (it.kept != null) it.copy(kept = kept("2026-12-25T07:20:00")) else it }
        assertEquals("one said in another window goes behind the others", listOf(9, 8, 7, 6, 5), first(early, Snapshot.TEN_MINUTES))
        assertEquals("never more than the first", listOf(9, 8, 7, 6, 5), first(places.map { it.copy(kept = kept()) }))
        assertEquals(listOf(9, 8), first(places.take(2)))
    }

    /** The night in the morning: what ended while the screen was off, the longest first, by its app and destination or its route. */
    @Test
    fun whatEndedWhileTheScreenWasOffIsToldAfterIt() {
        fun off(uid: Int, to: String, via: Int = 0, tunnel: Long = 0, seconds: Int) = Snapshot.KeptOff(uid, to, Snapshot.KeptRoute(via, tunnel, kept("2026-12-25T03:00:00", seconds)))
        val ended = listOf(
            off(10_124, "imap.example", seconds = 900), off(10_123, "chat.example", seconds = 4 * hour),
            off(10_123, "", LogRecord.VIA_TOOL, seconds = 800), off(10_123, "", LogRecord.VIA_TUNNEL, 3, 700),
        )
        val told = KeptRows.ended(snapshot(keptOff = ended), null)
        assertEquals(listOf("Messenger: chat.example", "Mail: imap.example", "Messenger, through your tool", "Messenger, through Tunnel 3"), told.map { english(it.to) })
        assertEquals("Kept a connection open for 4 h 0 min while you were not using the app, until 03:00.", english(told[0].lines[0]))
        assertEquals(listOf(10_124), KeptRows.ended(snapshot(keptOff = ended)) { it == 10_124 }.map { it.uid })
        // What such a connection can be is said once on the screen: by the rows above, or below where none of them says it.
        val now = snapshot(keptOff = ended)
        assertTrue(KeptRows.meansBelow(emptyList(), now, Snapshot.HOUR))
        assertTrue(KeptRows.meansBelow(listOf(app(place("a.example", 900, null))), now, Snapshot.HOUR))
        assertFalse(KeptRows.meansBelow(listOf(app(place("a.example", 900, null)), app(place("b.example", 900, kept()))), now, Snapshot.HOUR))
        assertTrue("one that says it in another window", KeptRows.meansBelow(listOf(app(place("b.example", 900, kept("2026-12-25T07:20:00")))), now, Snapshot.TEN_MINUTES))
        // Nothing while the screen is still off, or was not since the network part started.
        assertEquals(emptyList<Any>(), KeptRows.ended(snapshot(on = null, keptOff = ended), null))
    }

    /** What is said of an app that is a push service itself; no name is believed without its signature, nor a claim without a doubt. */
    @Test
    fun aPushServiceIsNamedByItsSignatureAndAClaimAsAClaim() {
        val packages = mapOf("google-play-services" to listOf("com.google.android.gms"), "hms-core" to listOf("com.huawei.hwid", "com.huawei.hwid.tv"))
        fun said(name: String, states: Map<String, ServiceState>, distributors: Set<String> = emptySet()) =
            KeptRows.push(listOf(name), PushApps.of(states, packages, distributors))?.let(::english)
        val gms = "com.google.android.gms"
        fun google(state: ServiceState) = said(gms, mapOf("google-play-services" to state))
        assertEquals("Google Play services keeps a connection open for Google's push messages, and hands them to your other apps.", google(ServiceState.GENUINE))
        assertEquals(
            "This app uses the name of Google Play services, but Datapavan cannot confirm that Google made it. microG is one app that uses this name.",
            google(ServiceState.SUBSTITUTE),
        )
        assertNull(google(ServiceState.ABSENT))
        val huawei = said("com.huawei.hwid", mapOf("hms-core" to ServiceState.GENUINE))
        assertEquals("HMS Core keeps a connection open for Huawei's push messages, and hands them to your other apps.", huawei)
        assertNull(said("com.huawei.hwid", mapOf("hms-core" to ServiceState.SUBSTITUTE)))
        assertEquals(
            "This app says that it can be a push service for other apps (UnifiedPush). Datapavan does not know whether any app uses it.",
            said("org.example.push", emptyMap(), setOf("org.example.push")),
        )
        // An app under Google's name that also declares itself a distributor, as microG may, is told by the name it uses.
        val both = PushApps.of(mapOf("google-play-services" to ServiceState.SUBSTITUTE), packages, setOf(gms))
        assertEquals(PushApp.GOOGLE_NAME, both[gms])
        assertNull(KeptRows.push(listOf("org.example.other"), both))
    }

    /** ADR 0025's words, and what this unit never says: that it is still open, that it is the app's "own", how many times the server began. */
    @Test
    fun noWordJudgesOrClaimsMore() {
        val said = Regex("<(?:string|plurals) name=\"((?:cannot_see_)?kept_?[a-z_]*)\">(.*?)</(?:string|plurals)>", RegexOption.DOT_MATCHES_ALL).findAll(texts).toList()
        assertTrue("${said.size} strings", said.size >= 24)
        val never = listOf(
            "suspicious", "unusual", "abnormal", "excessive", "leak", "spy", "secret", "malicious", "threat", "risk", "normal", "expected", "safe",
            "is open", "still open", "its own connection", "ping", "times the server",
        )
        for (string in said) for (word in never) assertFalse("${string.groupValues[1]}: $word", Regex("\\b$word").containsMatchIn(string.groupValues[2].lowercase()))
    }
}
