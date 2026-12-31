package org.visadahyu.datapavan.network.ui

import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.network.activity.Say
import org.visadahyu.datapavan.network.activity.SensorUses
import org.visadahyu.datapavan.network.activity.Told
import org.visadahyu.datapavan.network.log.SensorRecord
import org.visadahyu.datapavan.network.sensors.Basis
import org.visadahyu.datapavan.network.sensors.Candidate
import org.visadahyu.datapavan.network.sensors.Edge
import org.visadahyu.datapavan.network.sensors.HeldUse
import org.visadahyu.datapavan.network.sensors.Inferred
import org.visadahyu.datapavan.network.sensors.Reason
import org.visadahyu.datapavan.network.sensors.Recorded
import org.visadahyu.datapavan.network.sensors.ScreenOffLine
import org.visadahyu.datapavan.network.sensors.ScreenOffUse
import org.visadahyu.datapavan.network.sensors.SeenBeside
import org.visadahyu.datapavan.network.sensors.SeenUse
import org.visadahyu.datapavan.network.sensors.SensorKind
import org.visadahyu.datapavan.network.sensors.SensorSnapshot
import org.visadahyu.datapavan.network.sensors.SensorUse.Silence
import org.visadahyu.datapavan.network.summary.EventsNotice
import org.visadahyu.datapavan.network.summary.SensorLine

/**
 * The section in "Now" and the pages "Microphone" and "Cameras" as they read, in English, from what the log gives: every row of
 * the design's cases by its sentence, the order of the page, and what stands nowhere.
 */
class SensorPageTest {
    private val hour = 3_600_000L
    private val minute = 60_000L
    private val now = at("2026-12-23T09:30:00")

    private fun at(text: String) = LocalDateTime.parse(text).toInstant(ZoneOffset.UTC).toEpochMilli()
    private fun day(text: String) = LocalDate.parse(text).toEpochDay()

    private val recorder = "com.example.recorder"
    private val helper = "com.example.helper"
    private val google = "com.google.android.googlequicksearchbox"
    private val keys = "com.example.keys"
    private val phone = SensorUses.Phone(
        mapOf(
            recorder to SensorUses.OnPhone("Recorder", 10_201, withPhone = false),
            helper to SensorUses.OnPhone("Screen Helper", 10_202, withPhone = false),
            google to SensorUses.OnPhone("Google", 10_100, withPhone = true),
            keys to SensorUses.OnPhone("Keys", 10_110, withPhone = true),
        ),
        mapOf("0" to SensorUses.Facing.BACK, "1" to SensorUses.Facing.FRONT), now, ZoneOffset.UTC,
    )

    private fun events(vararg apps: Candidate, more: Int = 0) = Inferred(Basis.EVENTS, apps.toList(), more)
    private fun app(name: String, vararg why: Reason, granted: Boolean = true) = Candidate(name, why.toSet(), granted)

    private fun side(text: String, by: Edge = Edge.SENSOR, on: Boolean = true, locked: Boolean = false) = at(text).let { SeenUse.Side(it, it, by, on, locked) }

    private fun use(
        start: SeenUse.Side?, end: SeenUse.Side?, inferred: Inferred = events(app(recorder, Reason.IN_USE)), number: Long = 1, camera: String? = null, source: Int = 1,
        running: Boolean = false, pieces: Int? = 1, during: SeenUse.During = SeenUse.During.NO, silence: Silence = Silence.NEVER, silencedMs: Long? = 0,
    ) = SeenUse(
        number, if (camera == null) SensorKind.MICROPHONE else SensorKind.CAMERA, source.takeIf { camera == null }, camera, start, end, running, pieces, during,
        silence.takeIf { camera == null }, silencedMs.takeIf { camera == null }, inferred,
    )

    private fun log(
        vararg uses: SeenUse, beside: List<SeenBeside> = emptyList(), held: Long = 20 * hour, inUse: SensorSnapshot.InUse = SensorSnapshot.InUse.NO,
        off: ScreenOffUse? = null, dropped: Map<SensorKind, Int> = emptyMap(), sees: Boolean = true,
    ) = SensorSnapshot(now, now - held, held, inUse, SensorSnapshot.InUse.NO, uses.toList(), beside, dropped, off, null, sees, sees, exact = off != null)

    private fun view(log: SensorSnapshot?, sdk: Int = 34, profile: Boolean = false, running: Boolean = true) = SensorsView(log, running, phone, profile, sdk)

    private val texts = listOf("src", "../shared/src").flatMap { src -> listOf("strings.xml", "strings_untranslated.xml").map { File("$src/main/res/values/$it") } }
        .filter(File::isFile).joinToString("") { it.readText() }

    private fun clean(text: String) = text.replace("\\'", "'").replace("\\\"", "\"")

    private fun name(id: Int, vararg of: Class<*>) = of.firstNotNullOf { all -> all.fields.find { it.type == Int::class.javaPrimitiveType && it.getInt(null) == id } }.name

    /** [told] as the screen says it: the words from the resources, times by a clock of 24 hours. */
    private fun english(told: Told): String = when (told) {
        is Say -> {
            val with = told.with.map<Told, Any> { if (it is Told.Number) it.of else english(it) }.toTypedArray()
            val many = told.many
            val words = if (many == null) {
                Regex("<string name=\"${name(told.words, R.string::class.java, org.visadahyu.datapavan.shared.R.string::class.java)}\">(.*?)</string>").find(texts)!!.groupValues[1]
            } else {
                val all = Regex("<plurals name=\"${name(many, R.plurals::class.java)}\">(.*?)</plurals>", RegexOption.DOT_MATCHES_ALL).find(texts)!!.groupValues[1]
                Regex("quantity=\"${if (with.first() == 1) "one" else "other"}\">(.*?)</item>").find(all)!!.groupValues[1]
            }
            String.format(Locale.ROOT, clean(words), *with)
        }
        is Told.Time -> LocalDateTime.ofEpochSecond(told.wall / 1000, 0, ZoneOffset.UTC).toLocalTime().toString().take(5)
        is Told.Date -> LocalDate.ofEpochDay(told.day).toString()
        is Told.Length -> (told.ms / minute).let { if (it >= 60) "${it / 60} h ${it % 60} min" else if (it >= 1) "$it min" else "less than a minute" }
        is Told.App -> phone.apps[told.packageName]?.label ?: told.packageName
        is Told.Package -> told.name
        is Told.Number -> told.of.toString()
    }

    private fun english(app: SensorUses.Listed): List<String> = (app.lines + SensorUses.name(app.app, phone)).map(::english)

    private fun english(apps: SensorUses.Apps): List<String> = apps.before.map(::english) + listOfNotNull(apps.asOf).map(::english) + apps.active.flatMap { english(it) } +
        apps.between.map(::english) + apps.anyTime.flatMap { english(it) } + apps.after.map(::english)

    private fun english(part: Part): List<String> = when (part) {
        is Part.Title -> listOf(english(part.say))
        is Part.Heading -> listOf(english(part.say))
        is Part.Line -> listOf(english(part.say))
        is Part.Button -> listOf("[" + english(part.say) + "]")
        is Part.Aloud -> listOf("(" + english(part.say) + ")")
        is Part.Use -> listOf(english(part.card.heading)) + part.card.lines.map(::english) + part.card.record?.let { of -> of.lines.map(::english) + of.apps.flatMap { english(it) } + of.after.map(::english) }.orEmpty() +
            english(part.card.apps)
        is Part.NoTimes -> part.uses.lines.map(::english) + english(part.uses.apps)
    }

    private val microphone = SensorsAsked(SensorKind.MICROPHONE)
    private val cameras = SensorsAsked(SensorKind.CAMERA)

    private fun page(view: SensorsView, asked: SensorsAsked = microphone, open: Boolean = false) = sensorPage(view, asked, open)
    private fun read(view: SensorsView, asked: SensorsAsked = microphone, open: Boolean = false) = page(view, asked, open).flatMap { english(it) }

    /** One use's card, whole, as it reads. */
    private fun card(use: SeenUse) = page(view(log(use)), if (use.camera == null) microphone else cameras).filterIsInstance<Part.Use>().single().let(::english)

    // Section 3: a card.

    @Test
    fun aCardAsTheDesignHasIt() {
        val use = use(
            side("2026-12-22T23:50:00", on = false, locked = true), side("2026-12-23T00:20:00", on = false, locked = true),
            events(app(recorder, Reason.SERVICE_OF_SENSOR), app(google, Reason.ASSISTANT), app(helper, Reason.ACCESSIBILITY)),
        )
        assertEquals(
            listOf(
                "Yesterday, 23:50 to today, 00:20 (30 min)",
                "The screen was off when it began and when it ended.",
                "Datapavan cannot tell which app it was. This app was active then. It may also be one that is not listed.",
                "As it began:",
                "Its screen was not open. It ran a service that may use the microphone.", "It was installed later.", "Recorder · $recorder",
                "It can also be one of these. They can use the microphone at any time. That does not show that one of them did it, nor that none did.",
                "It was the phone's assistant.", "It came with the phone.", "Google · $google",
                "Its accessibility service was on.", "It was installed later.", "Screen Helper · $helper",
            ),
            card(use),
        )
    }

    /** What decides the two groups: whether anything an app did then names it, not what else does. */
    @Test
    fun anAppIsInTheFirstGroupForAnythingItDidThen() {
        val did = listOf(Reason.IN_USE, Reason.SERVICE_OF_SENSOR, Reason.SERVICE, Reason.JUST_LEFT)
        for (one in did) for (other in Reason.entries) assertFalse("$one, $other", SensorUses.atAnyTime(app(helper, one, other)))
        for (one in Reason.AT_ANY_TIME) for (other in Reason.AT_ANY_TIME) assertTrue("$one, $other", SensorUses.atAnyTime(app(helper, one, other)))
        assertFalse("of a day kept: one that was active, for which no reason is kept", SensorUses.atAnyTime(app(recorder)))
        val both = page(view(log(use(side("2026-12-23T08:00:00"), side("2026-12-23T08:10:00"), events(app(helper, Reason.IN_USE, Reason.ACCESSIBILITY), app(google, Reason.ASSISTANT))))))
            .filterIsInstance<Part.Use>().single().card.apps
        assertEquals(listOf(helper) to listOf(google), both.active.map { it.app } to both.anyTime.map { it.app })
        assertEquals(listOf("It was on the screen.", "Its accessibility service was on.", "It was installed later."), both.active.single().lines.map(::english))
    }

    /** Several active then, in the log's order; those that can at any time in the order of their names, which ranks nothing. */
    @Test
    fun severalAppsAreNeverSaidToBeInAnOrder() {
        val lines = card(
            use(
                side("2026-12-23T08:00:00"), side("2026-12-23T08:10:00"),
                events(app(keys, Reason.IN_USE, Reason.SERVICE_OF_SENSOR), app(recorder, Reason.SERVICE), app("com.example.gone", Reason.JUST_LEFT, granted = false), app(helper, Reason.ACCESSIBILITY), app(google, Reason.ASSISTANT), more = 3),
            ),
        )
        assertEquals(
            listOf(
                "Today, 08:00 to 08:10 (10 min)", "The screen was on when it began.",
                "Datapavan cannot tell which app it was. It may be one of these, which were active then, or one that is not listed.", "As it began:",
                "It ran a service that may use the microphone.", "It was on the screen.", "It came with the phone.", "Keys · $keys",
                "Its screen was not open. It ran a service that is not marked for this use.", "It was installed later.", "Recorder · $recorder",
                "It had left the screen less than two minutes before.", "It did not have the microphone permission when Datapavan looked.", "com.example.gone",
                "It can also be one of these. They can use the microphone at any time. That does not show that one of them did it, nor that none did.",
                "It was the phone's assistant.", "It came with the phone.", "Google · $google",
                "Its accessibility service was on.", "It was installed later.", "Screen Helper · $helper",
                "3 more apps are not listed.",
            ),
            lines,
        )
        val one = card(use(side("2026-12-23T08:00:00"), side("2026-12-23T08:10:00"), events(app(recorder, Reason.IN_USE), more = 3)))
        assertTrue("one listed of several is not the one", "Datapavan cannot tell which app it was. It may be one of these, which were active then, or one that is not listed." in one)
        assertTrue("no order is claimed anywhere", lines.none { "likely" in it || "first" in it || "robably" in it })
    }

    /** Section 5: what stands where the apps are not told, are none, or are only those that can at any time; never "no app". */
    @Test
    fun eachCaseOfTheAppsHasItsSentence() {
        fun said(inferred: Inferred) = card(use(side("2026-12-23T08:00:00"), side("2026-12-23T08:10:00"), inferred)).drop(2)
        val none = "Datapavan saw no app active then that may have done it. It can be Android itself, or an app that Datapavan cannot see."
        assertEquals(listOf(none), said(events()))
        assertEquals(
            listOf(
                none, "These can use the microphone at any time. That does not show that one of them did it, nor that none did.",
                "It was the phone's assistant.", "It came with the phone.", "Google · $google",
            ),
            said(events(app(google, Reason.ASSISTANT))),
        )
        assertEquals(
            "Apps were active then, but none had the microphone permission when Datapavan looked. It can be Android itself, or an app that Datapavan cannot see.",
            said(events(app(recorder, Reason.IN_USE, granted = false), app(google, Reason.ASSISTANT))).first(),
        )
        assertEquals(listOf("The apps that may have done it show here in a moment."), said(Inferred(Basis.NOT_YET)))
        assertEquals(listOf("Datapavan had no usage access, so it cannot tell which apps may have done it."), said(Inferred(Basis.NO_ACCESS)))
        assertEquals(listOf("The phone was not unlocked yet after it started, so Android did not say which apps were active."), said(Inferred(Basis.LOCKED)))
        for (basis in listOf(Basis.REFUSED, Basis.NOT_TOLD)) assertEquals(listOf("Datapavan did not learn which apps were active then."), said(Inferred(basis)))
    }

    /** An app's name stands on one line with its package, and is one line itself: a hostile app's could else write lines of the page, or another's package. */
    @Test
    fun anAppsNameCannotWriteLinesOfThePage() {
        val hostile = SensorUses.OnPhone.of("Google\ncom.google.android.googlequicksearchbox\u2029It came with the phone.\n\n" + "x".repeat(500), 10_300, withPhone = false)
        assertTrue("${hostile.label}", hostile.label!!.none { it == '\n' || it == '\u2028' || it == '\u2029' } && hostile.label.length <= 80)
        assertNull("a blank one is none", SensorUses.OnPhone.of(" \n\u200B", 10_300, withPhone = false).label)
        val with = SensorUses.Phone(mapOf(recorder to hostile), emptyMap(), now, ZoneOffset.UTC)
        assertEquals(Say(R.string.sensor_app_named, Told.App(recorder), Told.Package(recorder)), SensorUses.name(recorder, with))
        assertEquals("one that is gone, or has no name", Told.Package(helper), SensorUses.name(helper, with))
    }

    /** A front camera that began with the phone locked: face unlock may be all it was. No other camera says so. */
    @Test
    fun aFrontCameraAtTheLockScreenNamesAndroid() {
        val words = "It can also be Android itself. On some phones, face unlock uses the front camera each time you wake the phone."
        for ((camera, locked, said) in listOf(Triple("1", true, true), Triple("1", false, false), Triple("0", true, false))) {
            for (inferred in listOf(events(app(recorder, Reason.JUST_LEFT)), Inferred(Basis.NO_ACCESS))) {
                assertEquals("$camera, $locked", said, words in card(use(side("2026-12-23T08:00:00", locked = locked), side("2026-12-23T08:00:02"), inferred, camera = camera)))
            }
        }
        assertEquals("The front camera", card(use(side("2026-12-23T08:00:00"), null, camera = "1", running = true))[1])
        assertEquals("A back camera", card(use(side("2026-12-23T08:00:00"), null, camera = "0", running = true))[1])
        assertEquals("Another camera", card(use(side("2026-12-23T08:00:00"), null, camera = "7", running = true))[1])
    }

    /** Each heading: a time never without its day, and a running use with no length that counts. */
    @Test
    fun theHeadingsSayWhen() {
        fun heading(use: SeenUse) = page(view(log(use))).filterIsInstance<Part.Use>().single().card.let { listOfNotNull(it.day?.let(::english), english(it.heading)) }
        fun day(use: SeenUse) = page(view(log(use))).filterIsInstance<Part.Heading>().first().let(::english).single()
        val (evening, morning) = side("2026-12-22T22:05:00") to side("2026-12-23T08:12:00")
        assertEquals(listOf("Yesterday, 22:05 to 22:20 (15 min)"), heading(use(evening, side("2026-12-22T22:20:00"))))
        assertEquals("Yesterday", day(use(evening, side("2026-12-22T22:20:00"))))
        assertEquals("over midnight it stands with the day it ended in", "Today", day(use(evening, morning)))
        assertEquals(listOf("2026-12-20, 10:00 to yesterday, 22:20 (60 h 20 min)"), heading(use(side("2026-12-20T10:00:00"), side("2026-12-22T22:20:00"))))
        assertEquals(listOf("Today", "Since yesterday, 22:05, still in use"), heading(use(evening, null, running = true)))
        assertEquals(listOf("Today", "Since 08:12, still in use"), heading(use(morning, null, running = true)))
        val already = side("2026-12-22T22:05:00", by = Edge.LOG)
        assertEquals(listOf("Yesterday", "In use already at 22:05, until 22:20"), heading(use(already, side("2026-12-22T22:20:00"))))
        assertEquals(listOf("Today", "In use already at yesterday, 22:05, and still in use"), heading(use(already, null, running = true)))
        assertEquals(listOf("Today", "Until 08:12. It began during a phone call or close to one."), heading(use(null, morning)))
        assertEquals(listOf("Yesterday", "From 22:05. It ended during a phone call or close to one."), heading(use(evening, null)))
        assertEquals(listOf("Today", "In use now. It began during a phone call or close to one."), heading(use(null, null, running = true)))
    }

    /** The screen, the lock, the silence, the pieces, the call and the source, each by its sentence. */
    @Test
    fun theLinesOfAUse() {
        val end = side("2026-12-23T08:10:00")
        fun screen(on: Boolean, locked: Boolean, end: SeenUse.Side?) = card(use(side("2026-12-23T08:00:00", on = on, locked = locked), end, running = end == null))[1]
        assertEquals("The screen was on when it began.", screen(on = true, locked = false, end))
        assertEquals("The screen was on and the phone was locked when it began.", screen(on = true, locked = true, null))
        assertEquals("The screen was off when it began.", screen(on = false, locked = true, end))
        assertEquals("The screen was off when it began.", screen(on = false, locked = true, null))
        assertEquals("The screen was on when it began and off when it ended.", screen(on = true, locked = false, end.copy(interactive = false)))
        fun line(use: SeenUse) = card(use)[2]
        val start = side("2026-12-23T08:00:00")
        assertEquals("Android gave the app silence all that time, so this recording has no sound, unless it has some from a phone call.", line(use(start, end, silence = Silence.THROUGHOUT, silencedMs = 10 * minute)))
        assertTrue("the same words on a day kept, which cannot tell more", line(use(start, end, silence = Silence.THROUGHOUT)) in kept(keptView(listOf(session("2026-12-22T10:00:00", "2026-12-22T10:20:00", silence = Silence.THROUGHOUT)))))
        assertEquals("Android gave the app silence for 3 min of that time, unless a phone call changed that.", line(use(start, end, silence = Silence.PARTLY, silencedMs = 3 * minute)))
        assertEquals("while it runs the number would count", "Android gave the app silence for part of that time.", line(use(start, null, running = true, silence = Silence.PARTLY, silencedMs = 3 * minute)))
        assertEquals("nor where the log does not say how long", "Android gave the app silence for part of that time.", line(use(start, end, silence = Silence.PARTLY, silencedMs = null)))
        assertEquals("This was during a phone call.", line(use(start, end, during = SeenUse.During.THROUGHOUT)))
        assertEquals("Part of this was during a phone call.", line(use(start, end, during = SeenUse.During.PARTLY)))
        assertEquals("This may have been during a phone call.", line(use(start, end, during = SeenUse.During.MAYBE)))
        assertEquals("480 recordings, one after another. Datapavan shows them as one use.", line(use(start, end, pieces = 480)))
        assertEquals("In use 2 times, one after another. Datapavan shows them as one use.", card(use(start, end, camera = "0", pieces = 2))[3])
        assertEquals("The app asked for sound as for a call. Any app can ask for that.", line(use(start, end, source = 7)))
        assertEquals("The app asked for sound as for turning speech into text. Any app can ask for that.", line(use(start, end, source = 6)))
    }

    /**
     * What an app did is said of the moment it is of: of a use in several pieces the lists of all of them are one, so an app that came on
     * the screen at the last of them is not said to have been there as the first began.
     */
    @Test
    fun whatAnAppDidIsSaidOfItsMoment() {
        val end = side("2026-12-23T08:10:00")
        val start = side("2026-12-22T23:00:00", on = false, locked = true)
        assertTrue("As it began:" in card(use(start, end)))
        card(use(start, end, pieces = 43)).let { assertTrue("$it", "As it began:" !in it && "As it began, or later in it:" in it) }
        val day = kept(keptView(listOf(session("2026-12-22T10:00:00", "2026-12-22T10:20:00"))))
        assertTrue("a day kept does not know how many they were", "As it began:" !in day && "As it began, or later in it:" in day)
    }

    /** Of a use in several pieces that lost an edge no number is told, and still that its apps are of all of them. */
    @Test
    fun aUseThatLostAnEdgeDoesNotSayOfHowManyPiecesItIs() {
        val lines = card(use(side("2026-12-22T23:00:00"), null, pieces = null, silence = Silence.PARTLY, silencedMs = null))
        assertTrue("$lines", lines.none { "one after another" in it } && "As it began, or later in it:" in lines && "Android gave the app silence for part of that time." in lines)
    }

    /** In use already as the log began or was cleared: nothing is said of how it began, which Datapavan did not see. */
    @Test
    fun ofAUseThatRanAlreadyNothingIsSaidOfItsBeginning() {
        val seen = side("2026-12-23T08:00:00", by = Edge.LOG, locked = true)
        val end = side("2026-12-23T08:10:00", on = false)
        val day = keptView(listOf(session("2026-12-22T10:00:00", "2026-12-22T10:20:00", start = Edge.LOG)))
        for (lines in listOf(card(use(seen, end)), card(use(seen, null, running = true)), card(use(seen, end, camera = "0")), kept(day))) {
            assertTrue("$lines", lines.none { "it began" in it || "As it began" in it })
            assertTrue("$lines", "As Datapavan first saw it, or later in it:" in lines)
        }
    }

    /** What an app did as a use began in a call is forgotten with that beginning, and is not said to have been nothing. */
    @Test
    fun aUseWithNoBeginningDoesNotSayThatNoAppWasActive() {
        val use = use(null, side("2026-12-23T08:10:00"), events(app(helper, Reason.ACCESSIBILITY), app(google, Reason.ASSISTANT)))
        for (lines in listOf(card(use), card(use.copy(end = null, running = true)))) {
            assertTrue("$lines", lines.none { "saw no app active" in it })
            assertTrue("One of these may have been active then too. Datapavan does not keep that." in lines)
            assertTrue("It can also be Android itself, or an app that Datapavan cannot see." in lines)
        }
        assertTrue("no app at all is known still", card(use(null, side("2026-12-23T08:10:00"), events())).any { "saw no app active then" in it })
    }

    /** An accessibility service that was turned off since, or an app that is gone, is not said to be on: each line is of the time of the use. */
    @Test
    fun whatThePhoneWasSetToIsSaidOfThatTime() {
        val lines = card(use(side("2026-12-22T23:00:00"), side("2026-12-22T23:10:00"), events(app(helper, Reason.ACCESSIBILITY), app(google, Reason.ASSISTANT), app(keys, Reason.KEYBOARD))))
        for (said in listOf("Its accessibility service was on.", "It was the phone's assistant.", "It was the keyboard, which may type by voice.")) assertTrue("$said $lines", said in lines)
        assertTrue(lines.none { it.startsWith("It is the ") || "service is on" in it })
    }

    /** One of the second group without the permission cannot use the sensor at any time, as most screen readers and password managers. */
    @Test
    fun oneThatHadNoPermissionIsNotSaidToBeAbleTo() {
        val only = "Of these, only an app with the permission can use it."
        fun lines(granted: Boolean) = card(use(side("2026-12-23T08:00:00"), side("2026-12-23T08:10:00"), events(app(google, Reason.ASSISTANT), app(helper, Reason.ACCESSIBILITY, granted = granted))))
        assertTrue(only !in lines(granted = true))
        lines(granted = false).let { all ->
            val at = all.indexOf(only)
            assertTrue("$all", at > 0 && all[at - 1].startsWith("These can use the microphone at any time.") && "It did not have the microphone permission when Datapavan looked." in all)
        }
    }

    /** The line of the screen-off time where the microphone was in use in calls alone, or kept silent alone: it says which time it is of. */
    @Test
    fun theLineOfTheScreenOffTimeAlwaysSaysWhichTimeItIsOf() {
        fun lines(off: ScreenOffUse) = sensorRows(view(log(off = off)), null).lines.map(::english)
        assertEquals(
            listOf("The screen was off for 20 min.", "During phone calls in that time: the microphone for 18 min."),
            lines(ScreenOffUse(0, 20 * minute, callMicrophoneMs = 18 * minute)),
        )
        assertEquals(
            listOf("The screen was off for 20 min.", "An app had the microphone open for 5 min in that time, but Android gave it silence."),
            lines(ScreenOffUse(0, 20 * minute, silencedMs = 5 * minute)),
        )
        assertEquals("nothing was in use", emptyList<String>(), lines(ScreenOffUse(0, 20 * minute)))
        assertEquals(
            "a call with a picture is not twice as long",
            listOf("The screen was off for 20 min.", "During phone calls in that time: the microphone for 18 min.", "During phone calls in that time: a camera for 17 min."),
            lines(ScreenOffUse(0, 20 * minute, callMicrophoneMs = 18 * minute, callCameraMs = 17 * minute)),
        )
    }

    /**
     * A time with the screen off that began over an hour ago is told as outside the app, by steps, with Android's silence in a sentence of its own;
     * what the log still has of it to the minute, a call's apart, stands nowhere.
     */
    @Test
    fun anOlderTimeWithTheScreenOffIsToldAsOutsideTheApp() {
        // Not the summary's words, which send the reader to "Now".
        val calls = "A use that a phone call touched is not in this time, or only hours later. For one hour after the call, the pages \"Microphone\" and \"Cameras\" can show it."
        fun lines(line: ScreenOffLine?, exact: Boolean = false) =
            sensorRows(view(log(off = ScreenOffUse(0, 20 * minute, callMicrophoneMs = 18 * minute)).copy(line = line, exact = exact)), null).lines.map(::english)
        assertEquals(
            listOf("Before you last unlocked the phone, its screen was off for 8 h 5 min. In that time the microphone was in use for up to 8 h.", calls),
            lines(ScreenOffLine(0, 485, microphone = 480)),
        )
        assertEquals(
            listOf(
                "Before you last unlocked the phone, its screen was off for 8 h 5 min. In that time a camera was in use for up to 5 min.",
                "An app had the microphone open for up to 1 h in that time, but Android gave it silence. Silence that a phone call brought is not counted.", calls,
            ),
            lines(ScreenOffLine(0, 485, camera = 5, silent = 60)),
        )
        assertEquals(
            "a notice can come with this alone",
            listOf("The screen was off for 8 h 5 min.", "An app had the microphone open for up to 15 min in that time, but Android gave it silence. Silence that a phone call brought is not counted.", calls),
            lines(ScreenOffLine(0, 485, silent = 15)),
        )
        assertEquals("nothing in place of nothing", emptyList<String>(), lines(ScreenOffLine(0, 485)))
        assertEquals("no unlock yet", emptyList<String>(), lines(null))
        assertEquals("within the hour", listOf("The screen was off for 20 min.", "During phone calls in that time: the microphone for 18 min."), lines(ScreenOffLine(0, 20), exact = true))
    }

    /** The line outside the app, as it reads: always how long the screen was off, hours by themselves where they are whole, and the call in constant words. */
    @Test
    fun theLineOutsideTheAppAsItReads() {
        fun read(minutes: Int, microphone: Int = 0, camera: Int = 0) = SensorLine.of(ScreenOffLine(0, minutes, microphone, camera))?.let(::english)
        assertEquals("Before you last unlocked the phone, its screen was off for 8 h 5 min. In that time the microphone was in use for up to 8 h.", read(485, microphone = 480))
        assertEquals("Before you last unlocked the phone, its screen was off for 3 min. In that time a camera was in use for up to 3 min.", read(3, camera = 3))
        assertEquals("Before you last unlocked the phone, its screen was off for 2 h. In that time the microphone was in use for up to 1 h and a camera for up to 30 min.", read(120, 60, 30))
        assertNull(read(120))
        assertEquals("A use that began or ended in a phone call, or close to one, is not counted here, or only hours later. For one hour after a call, \"Now\" can show it.", english(SensorLine.calls))
    }

    /** The notice's number alone; and in "Now" how many of the uses are new since the last look, with the way to the notice where it is off. */
    @Test
    fun theNumberAsItReads() {
        assertEquals(
            listOf("1 event to look at. Tap to see it.", "2 events to look at. Tap to see them.", "99 events to look at. Tap to see them.", "More than 99 events to look at. Tap to see them."),
            listOf(1, 2, 99, 100).map { english(EventsNotice.words(it)) },
        )
        fun lines(events: Int, seen: Int, offers: Boolean = false) = sensorRows(view(log().copy(events = events)).copy(seen = seen, offersNotice = offers), null).lines.map(::english)
        assertEquals(listOf("1 new use while the screen was off, since you last looked here."), lines(events = 4, seen = 3))
        assertEquals(listOf("3 new uses while the screen was off, since you last looked here."), lines(events = 3, seen = 0))
        assertEquals(emptyList<String>(), lines(events = 3, seen = 3))
        assertEquals(listOf("A quiet notification can tell you of new uses. You can turn it on in the set-up checklist."), lines(events = 3, seen = 3, offers = true))
        assertEquals("for one app there is no number", emptyList<Say>(), sensorRows(view(log().copy(events = 3)), setOf(recorder)).lines)
    }

    /** Before the first reading nothing is said of the VPN: it is not known yet, and each return to the screen begins so. */
    @Test
    fun beforeTheFirstReadingNothingIsSaidOfTheVpn() {
        val off = "Datapavan sees their use only while its VPN is on."
        val held = SensorsHeld(SensorActions()).also { it.open(microphone) }
        assertTrue(off !in read(held.view))
        assertEquals(emptyList<Say>(), sensorRows(held.view, null).lines)
        held.took(held.clears, null, null, phone, profile = false)
        assertTrue(off in read(held.view))
    }

    /** "Keep nothing on this phone": the page does not say that it holds a day. */
    @Test
    fun underTheProfileThePageHoldsNoDay() {
        val holds = "This page holds 24 hours."
        val calls = "A use that a phone call touched keeps its times for one hour after the call."
        read(view(log())).let { assertEquals(it.indexOf(holds) + 1, it.indexOf(calls)) }
        read(view(log(), profile = true)).let { assertTrue(holds !in it && calls in it) }
    }

    // Section 6: the top of the page.

    /** The safety words first, whole and open, above every button; then Android's list, what the page can tell, "What you can do", the uses. */
    @Test
    fun theSafetyWordsStandAboveEveryButton() {
        val full = log(use(side("2026-12-23T08:00:00"), side("2026-12-23T08:10:00")), beside = listOf(SeenBeside(SensorKind.MICROPHONE, events(app(recorder)))))
        val records = SensorsAsked(SensorKind.MICROPHONE, day = 0)
        for (kind in SensorKind.entries) for (sdk in 29..37) for (profile in listOf(false, true)) for ((view, asked) in listOf(
            view(null, sdk, profile, running = false) to SensorsAsked(kind), view(full, sdk, profile) to SensorsAsked(kind),
            view(full, sdk, profile) to SensorsAsked(kind, only = setOf(recorder)), view(full, sdk, profile).copy(days = listOf(20_000, 19_999)) to records.copy(kind = kind),
        )) {
            val parts = page(view, asked)
            assertEquals(
                listOf(
                    if (kind == SensorKind.MICROPHONE) "Microphone" else "Cameras",
                    "Start here if someone else may have put an app on this phone. They may see what you do on it, and that you changed something. " +
                        "Change nothing yet. Taking an app or its access away can warn that person. It can also delete proof. First talk to a service " +
                        "that supports people facing abuse, or to someone you trust, from a phone or computer that this person cannot reach.",
                    "Someone can also know what you do without any app on this phone, such as with a password of yours. This page cannot show that.",
                ),
                parts.take(3).flatMap { english(it) },
            )
            assertEquals("no button above them", 3, parts.indexOfFirst { it is Part.Button })
            val presses = parts.filterIsInstance<Part.Button>().map { it.press }
            assertEquals(listOf(Press.BACK, Press.PRIVACY, Press.WHAT_TO_DO), presses.take(3))
            // Opened from the page of the last seven days, it leads back there and not to "Now".
            assertEquals(listOf(R.string.history_back, org.visadahyu.datapavan.shared.R.string.say_wrong_back), listOf(false, true).map(::backWords))
            assertEquals(backWords(true), sensorPage(view, asked, open = false, back = backWords(true)).filterIsInstance<Part.Button>().first().say.words)
            val android = parts.indexOfFirst { it is Part.Button && it.press == Press.PRIVACY }
            val list = english(parts[android - 1]).single()
            if (sdk >= 31) assertTrue(list.startsWith("Android's own list of the past 24 hours may name the app. Datapavan cannot.") && "system apps" in list && "silence" in list)
            else assertEquals("Android ${if (sdk == 29) 10 else 11} keeps no list that names the app. The maker of your phone may have added one: look in the privacy settings.", list)
            val cannot = parts.indexOfFirst { it is Part.Line && english(it).single().startsWith("Datapavan cannot tell whether ") }
            val todo = parts.indexOfFirst { it is Part.Button && it.press == Press.WHAT_TO_DO }
            val first = parts.indexOfFirst { it is Part.Use || it is Part.NoTimes }.takeIf { it >= 0 } ?: parts.size
            assertTrue("$android $cannot $todo $first", android < cannot && cannot < todo && todo < first)
        }
    }

    /**
     * That it is in use now stands right under the safety words and above every button, in "Now"'s own words, on the page of all uses
     * of these 24 hours alone: on one app's page it would read as that app's, and a day kept or a stopped VPN says nothing of now.
     */
    @Test
    fun thatItIsInUseNowStandsUnderTheSafetyWords() {
        fun under(log: SensorSnapshot, asked: SensorsAsked = microphone, change: (SensorsView) -> SensorsView = { it }) =
            page(change(view(log)), asked).let { parts -> parts.take(parts.indexOfFirst { it is Part.Button }).drop(3).flatMap(::english) }
        val runs = log(inUse = SensorSnapshot.InUse.YES)
        assertEquals(listOf("In use now."), under(runs))
        assertEquals(listOf("In use now, but Android gives the app silence."), under(log(inUse = SensorSnapshot.InUse.SILENCED)))
        val none = emptyList<String>()
        assertEquals("not in use", none, under(log()))
        assertEquals("the cameras have their own", none, under(runs, cameras))
        assertEquals("a camera's own", listOf("In use now."), under(log().copy(cameras = SensorSnapshot.InUse.YES), cameras))
        assertEquals("Android tells nothing here", none, under(log(inUse = SensorSnapshot.InUse.YES, sees = false)))
        assertEquals("one app's page", none, under(runs, microphone.copy(only = setOf(recorder))))
        assertEquals("a day kept", none, under(runs, microphone.copy(day = 0)) { it.copy(days = listOf(20_000, 19_999)) })
        assertEquals("the VPN is off", none, under(runs) { it.copy(running = false) })
    }

    /** Behind "What you can do": remember first, then look, and last take a permission away, never without its condition. */
    @Test
    fun whatYouCanDoTakesNothingAwayFirst() {
        val shut = read(view(log()))
        val open = read(view(log()), open = true).filter { it !in shut }
        assertEquals(3, open.size)
        assertTrue(open[0].endsWith("Did you do one of these at that time?"))
        assertTrue(open[1].startsWith("Look at the apps that were installed later. An app that you know can do it too."))
        assertTrue(open[2].startsWith("If nobody else could have put an app on this phone: you can take the microphone or the camera away"))
        assertTrue("no button takes anything", Press.entries.none { "remove" in it.tag || "take" in it.tag })
    }

    // Section 5: the log's own cases.

    /** Since when, by both causes always, so that a wipe shows no sign of its own; and that a younger page leaves such uses out. */
    @Test
    fun aYoungPageSaysSinceWhenAndWhatItLeavesOut() {
        val begins = "What Datapavan holds here begins at %s. Its VPN started then, or what it held before was cleared."
        val leaves = "Until this page holds six hours, it leaves such uses out after that hour."
        val holds = "This page holds 24 hours."
        fun said(held: Long) = read(view(log(held = held)))
        said(3 * hour).let { assertTrue(begins.format("06:30") in it && leaves in it && holds in it) }
        said(20 * hour).let { assertTrue(begins.format("yesterday, 13:30") in it && leaves !in it && holds in it) }
        said(90 * hour).let { all -> assertTrue(all.none { it.startsWith("What Datapavan holds here begins") } && leaves !in all) }
    }

    /** What the uses are and since when stands over uses alone: where none can show, or none is there, the time stands once. */
    @Test
    fun theTimeStandsOnceWhereThereIsNoUse() {
        val one = use(side("2026-12-23T08:00:00"), side("2026-12-23T08:10:00"))
        val over = "Uses of the microphone that Datapavan saw since "
        for ((held, since) in listOf(3 * hour to "06:30", 20 * hour to "yesterday, 13:30", 90 * hour to "yesterday, 09:30")) {
            assertEquals(1, read(view(log(one, held = held))).count { it == "$over$since, newest first." })
            for (log in listOf(log(held = held), log(held = held, sees = false), log(one.copy(number = 7), held = held))) {
                val asked = if (log.uses.isEmpty()) microphone else microphone.copy(upTo = 1)
                val page = read(view(log), asked)
                assertTrue("$page", page.none { it.startsWith(over) })
                assertEquals("$page", if (held > 24 * hour && (log.uses.isNotEmpty() || !log.seesMicrophone)) 0 else 1, page.count { since in it })
            }
        }
        assertTrue("the cameras' too", read(view(log(one)), cameras).none { it.startsWith("Uses of the cameras") })
    }

    /**
     * Nothing seen is never "nothing happened"; and a page that may leave a use out does not say that Datapavan saw none, with a
     * call or without, so that it is no sign of one.
     */
    @Test
    fun nothingSeenIsNotNothing() {
        val means = "That does not mean that there was none."
        fun after(view: SensorsView, asked: SensorsAsked = microphone) = read(view, asked).let { it[it.indexOf(means) - 1] }
        fun row(log: SensorSnapshot) = sensorRows(view(log), null).rows.first().second.map(::english)
        assertEquals("Datapavan has seen no use since yesterday, 09:30.", after(view(log(held = 30 * hour))))
        assertEquals("the line above gives the time", "Datapavan has seen no use since then.", after(view(log())))
        assertEquals("No use since then shows here.", after(view(log(held = 3 * hour))))
        for (held in listOf(3 * hour, 20 * hour)) read(view(log(held = held))).let { assertTrue(it[it.indexOf(means) - 2].startsWith("What Datapavan holds here begins at ")) }
        assertEquals("Datapavan saw no use with this app in the list.", after(view(log()), microphone.copy(only = setOf(recorder))))
        assertEquals("No use with this app in the list shows here.", after(view(log(held = 3 * hour)), microphone.copy(only = setOf(recorder))))
        assertEquals(listOf("Datapavan has seen no use since yesterday, 13:30.", means), row(log()))
        assertEquals(listOf("No use since 06:30 shows here.", means), row(log(held = 3 * hour)))
        val beside = log(beside = listOf(SeenBeside(SensorKind.MICROPHONE, events(app(recorder)))))
        assertEquals(listOf("No use since yesterday, 13:30 shows here.", means), row(beside))
        assertFalse("the page shows them", means in read(view(beside)))
        val unseen = read(view(log(sees = false)))
        assertTrue("Android does not tell Datapavan about its use on this phone, so no use can show here." in unseen && means !in unseen)
        assertEquals(listOf("Android does not tell Datapavan about its use on this phone, so no use can show here."), row(log(sees = false)))
        assertTrue("Datapavan sees their use only while its VPN is on." in read(view(null, running = false)))
    }

    /** The uses with no times: their apps alone, that one of them may have been active too, and what an app's own history can tell. */
    @Test
    fun usesWithNoTimesTellTheirAppsAlone() {
        val log = log(
            beside = listOf(
                SeenBeside(SensorKind.MICROPHONE, events(app(recorder), app(google, Reason.ASSISTANT), app(helper, Reason.ACCESSIBILITY))),
                SeenBeside(SensorKind.CAMERA, events(app(google, Reason.ASSISTANT))),
            ),
        )
        val read = read(view(log))
        val from = read.indexOf("During phone calls, or close to one")
        assertEquals(
            listOf(
                "An hour after a phone call, Datapavan shows no times for what the call touched. So this page does not show when you had it.",
                "Each list below can stand for more than one use.",
                "An app's history has times of its own. If an app in these lists was used only once that day, they can show about when the call was.",
                "Datapavan cannot tell which app it was. This app was active then. It may also be one that is not listed.",
                "It was installed later.", "Recorder · $recorder",
                "It can also be one of these. They can use the microphone at any time. That does not show that one of them did it, nor that none did.",
                "One of these may have been active then too. Datapavan does not keep that.",
                "It was the phone's assistant.", "It came with the phone.", "Google · $google",
                "Its accessibility service was on.", "It was installed later.", "Screen Helper · $helper",
                "What this page cannot see",
            ),
            read.subList(from + 1, from + 16),
        )
        val camera = english(page(view(log), cameras).filterIsInstance<Part.NoTimes>().single())
        assertEquals("never that no app was active, which is not kept", "These can use a camera at any time. That does not show that one of them did it, nor that none did.", camera.first())
        assertEquals("It can also be Android itself, or an app that Datapavan cannot see.", camera.last())
        assertTrue(read.none { "active then that may" in it })
    }

    /** A use that begins while the page is open moves no card: it is counted on a button, and said once; a use shown goes on as it runs. */
    @Test
    fun aUseThatBeginsMeanwhileWaits() {
        val one = use(side("2026-12-23T08:00:00"), null, running = true, number = 4)
        val two = use(side("2026-12-23T09:00:00"), side("2026-12-23T09:10:00"), number = 5)
        assertEquals(4L, newest(log(one)))
        val asked = microphone.copy(upTo = 4)
        val parts = page(view(log(one.copy(end = side("2026-12-23T09:05:00"), running = false), two, two.copy(number = 6))), asked)
        assertEquals(listOf("Today, 08:00 to 09:05 (1 h 5 min)"), parts.filterIsInstance<Part.Use>().map { english(it.card.heading) })
        assertEquals("[Show 2 new uses]", english(parts.single { it is Part.Button && it.press == Press.SHOW_NEW }).single())
        assertEquals("(2 new uses are not shown yet.)", english(parts.single { it is Part.Aloud }).single())
        val none = read(view(log(two)), asked)
        assertTrue("none is shown yet, and it does not say that there was none", "[Show 1 new use]" in none && none.none { "seen no use" in it })
        assertEquals(2, page(view(log(one, two)), asked.copy(upTo = 5)).count { it is Part.Use })
        assertNull("one of the cameras is none of this page's", page(view(log(one, two.copy(kind = SensorKind.CAMERA, camera = "0"))), asked).find { it is Part.Aloud })
    }

    /** Each page has the uses of its own sensor alone. */
    @Test
    fun eachPageHasItsOwnUses() {
        val log = log(use(side("2026-12-23T08:00:00"), side("2026-12-23T08:10:00")), use(side("2026-12-23T09:00:00"), side("2026-12-23T09:20:00"), number = 2, camera = "0"))
        fun headings(asked: SensorsAsked) = page(view(log), asked).filterIsInstance<Part.Use>().map { english(it.card.heading) }
        assertEquals(listOf("Today, 08:00 to 08:10 (10 min)") to listOf("Today, 09:00 to 09:20 (20 min)"), headings(microphone) to headings(cameras))
    }

    /** The bound says of which it dropped, and only what it dropped of this page's. */
    @Test
    fun whatTheBoundDroppedIsSaidOfItsKind() {
        val log = log(use(side("2026-12-23T08:00:00"), null, running = true), dropped = mapOf(SensorKind.MICROPHONE to 12))
        assertTrue("12 short uses are not shown: there were too many." in read(view(log)))
        assertTrue(read(view(log), cameras).none { "too many" in it })
    }

    // Section 2: "Now".

    /** No app, no package and no label in the section, whatever the log holds; its number counts the uses with a card. */
    @Test
    fun theSectionNamesNoApp() {
        val log = log(
            use(side("2026-12-22T23:50:00"), side("2026-12-23T00:20:00")), use(side("2026-12-23T08:00:00"), null, running = true, number = 2),
            beside = listOf(SeenBeside(SensorKind.MICROPHONE, events(app(helper)))), inUse = SensorSnapshot.InUse.YES,
            off = ScreenOffUse(0, 8 * hour, 30 * minute, 0, 12 * minute, minute, 5 * minute, 2),
        )
        val rows = sensorRows(view(log), null)
        val read = listOf(rows.title) + rows.rows.flatMap { it.second } + rows.lines
        assertEquals(
            listOf(
                "Microphone and cameras", "In use now.", "2 uses since yesterday, 13:30.", "Datapavan has seen no use since yesterday, 13:30.", "That does not mean that there was none.",
                "While the screen was off (8 h 0 min), the microphone was in use for 30 min.", "During phone calls in that time: the microphone for 12 min.", "During phone calls in that time: a camera for 1 min.", "An app also had the microphone open for 5 min, but Android gave it silence.",
            ),
            read.map(::english),
        )
        assertTrue(read.flatMap { it.with }.none { it is Told.App })
        fun first(log: SensorSnapshot) = sensorRows(view(log), null).rows.first().second.map(::english)
        assertEquals(listOf("1 use in the last 24 hours."), first(log(use(side("2026-12-23T08:00:00"), side("2026-12-23T08:01:00")), held = 30 * hour)))
        assertEquals("one that runs and began in a call is in use, and in no count", listOf("In use now, but Android gives the app silence."), first(log(held = hour, inUse = SensorSnapshot.InUse.SILENCED)))
        assertEquals("while the window runs it has no line", emptyList<Say>(), sensorRows(view(log.copy(screenOff = ScreenOffUse(0, null, hour))), null).lines)
        assertEquals("Datapavan sees their use only while its VPN is on.", english(sensorRows(view(null, running = false), null).lines.single()))
    }

    /** For one app: the way to the uses with it in the list, and no number and no word that would read as that app's. */
    @Test
    fun forOneAppTheSectionIsAWayAlone() {
        val rows = sensorRows(view(log(use(side("2026-12-23T08:00:00"), null, running = true), inUse = SensorSnapshot.InUse.YES)), setOf(recorder))
        assertEquals("Microphone and camera uses with this app in the list", english(rows.title))
        assertTrue(rows.rows.all { it.second.isEmpty() } && rows.lines.isEmpty() && rows.rows.size == 2)
        val asked = microphone.copy(only = setOf(helper))
        val log = log(
            use(side("2026-12-23T08:00:00"), side("2026-12-23T08:01:00")), use(side("2026-12-23T09:00:00"), side("2026-12-23T09:01:00"), events(app(recorder, Reason.IN_USE), app(helper, Reason.ACCESSIBILITY)), number = 2),
            beside = listOf(SeenBeside(SensorKind.MICROPHONE, events(app(recorder)))),
        )
        val parts = page(view(log), asked)
        assertEquals(listOf("Today, 09:00 to 09:01 (1 min)"), parts.filterIsInstance<Part.Use>().map { english(it.card.heading) })
        assertEquals("the list stays whole", listOf(recorder, helper), parts.filterIsInstance<Part.Use>().single().card.apps.let { it.active + it.anyTime }.map { it.app })
        assertTrue(parts.none { it is Part.NoTimes })
        assertTrue(
            "Only uses with Screen Helper in the list. An app is there for what it was doing then, or because it can use the microphone at any time. This does not show that it used the microphone."
                in read(view(log), asked) && "[Show all uses]" in read(view(log), asked),
        )
    }

    // A kept day.

    private val kept = listOf(day("2026-12-23"), day("2026-12-22"), day("2026-12-21"))
    private val yesterday = microphone.copy(day = 1)

    private fun keptView(records: List<SensorRecord>?, index: Int = 1, days: List<Long> = kept, reading: Boolean = false) =
        view(log()).copy(days = days, day = SensorDay(days[index], records, reading))

    private fun session(from: String, to: String, start: Edge? = Edge.SENSOR, end: Edge? = Edge.SENSOR, silence: Silence = Silence.NEVER, inferred: Inferred = events(app(recorder, Reason.SERVICE))) =
        SensorRecord.Session(
            SensorKind.MICROPHONE, 1, null, SensorRecord.Side(at(from), start, start?.let { false }, start?.let { true }),
            SensorRecord.Side(at(to), end, end?.let { false }, end?.let { true }), silence, inferred,
        )

    /** The page of a day kept from the heading of the day on, without its limits. */
    private fun kept(view: SensorsView, asked: SensorsAsked = yesterday) =
        read(view, asked).let { all -> all.subList(all.indexOf("[What you can do]") + 1, all.indexOf("What this page cannot see")) }

    /** Its uses with their times, in the words of a use, its edges at midnight and at the VPN's stop. */
    @Test
    fun aKeptDaysUsesHaveTheirTimes() {
        val records = listOf(
            session("2026-12-22T00:00:00", "2026-12-22T01:00:00", start = null),
            session("2026-12-22T10:00:00", "2026-12-22T10:20:00", end = Edge.LOG, silence = Silence.PARTLY),
            session("2026-12-22T23:00:00", "2026-12-23T00:00:00", start = Edge.LOG, end = null),
            SensorRecord.Day(0, 0, 0, 0, 0, emptyList(), emptyList()),
        )
        assertEquals(
            listOf(
                "The microphone on 2026-12-22", "[Earlier day]", "[Later day]", "[See the last 24 hours]",
                "In use already at 23:00, until 00:00", "It went on after midnight.",
                "2026-12-22, 10:00 to 10:20 (20 min)", "The screen was off when it began and when it ended.", "Android gave the app silence for part of that time.",
                "It was still in use when Datapavan's VPN stopped.", "2026-12-22, 00:00 to 01:00 (1 h 0 min)", "It began before midnight.",
            ),
            kept(keptView(records)).filterNot { "Datapavan cannot tell" in it || it.startsWith("As ") || "Its screen was not open" in it || "installed later" in it || "ecorder" in it },
        )
    }

    /** What a call touched that day: how many, their minutes, each list with its two groups, in the past; and what still ran. */
    @Test
    fun aKeptDaysRecordHasTwoGroups() {
        val touched = SensorRecord.Touched(SensorKind.MICROPHONE, 60, 180, 5, events(app(recorder), app(helper, Reason.ACCESSIBILITY), app(keys, Reason.KEYBOARD), app(google, Reason.ASSISTANT)))
        val record = SensorRecord.Day(2, 18, 1, 1, 300, listOf(touched), listOf(SensorRecord.Running(SensorKind.MICROPHONE, events(app(google, Reason.ASSISTANT)))))
        assertEquals(
            listOf(
                "The microphone on 2026-12-22", "[Earlier day]", "[Later day]", "[See the last 24 hours]", "During phone calls, or close to one",
                "The log keeps no times for these, so that it does not show when you had a phone call.", "2 uses during phone calls, 18 min in all.",
                "Each list below is of the whole day, so it can stand for more than one use.",
                "An app's history has times of its own. If an app in these lists was used only once that day, they can show about when the call was.",
                "Outside phone calls: up to 1 h 0 min.", "Maybe during a phone call: up to 3 h 0 min.", "Android gave silence for up to 5 min of this.",
                "Datapavan cannot tell which app it was. This app was active that day. It may also be one that is not listed.", "It was installed later.", "Recorder · $recorder",
                "These could use the microphone at any time that day. That does not show that one of them did it, nor that none did.",
                "One of these may have been active then too. Datapavan does not keep that.",
                "It was the phone's assistant.", "It came with the phone.", "Google · $google", "It was the keyboard, which may type by voice.", "It came with the phone.", "Keys · $keys",
                "Its accessibility service was on.", "It was installed later.", "Screen Helper · $helper",
                "Still in use when the day ended", "These could use the microphone at any time that day. That does not show that one of them did it, nor that none did.",
                "One of these may have been active then too. Datapavan does not keep that.", "It was the phone's assistant.", "It came with the phone.", "Google · $google",
                "It can also be Android itself, or an app that Datapavan cannot see.",
                "The log left out 300 short uses of the microphone or a camera on this day: there were too many.",
                "The log has no use with a time on this day.", "That does not mean that there was none.",
            ),
            kept(keptView(listOf(record))),
        )
        val two = kept(keptView(listOf(SensorRecord.Day(0, 0, 1, 2, 0, listOf(touched.copy(inferred = events(app(recorder), app(helper)))), emptyList()))))
        assertTrue("Datapavan cannot tell which app it was. It may be one of these, which were active that day, or one that is not listed." in two)
        assertTrue("nothing at nought", two.none { "during phone calls, " in it })
        val none = kept(keptView(listOf(SensorRecord.Day(0, 0, 1, 2, 0, emptyList(), emptyList()))))
        assertTrue("the cameras' is no word here", "During phone calls, or close to one" !in none)
        assertTrue("1 use during phone calls, 2 min in all." in kept(keptView(listOf(SensorRecord.Day(0, 0, 1, 2, 0, emptyList(), emptyList()))), cameras.copy(day = 1)).ifEmpty { listOf("") })
    }

    /** Today first; a day without its record; a log of one day; and one that is read, or shut. */
    @Test
    fun aKeptDaySaysWhatItHasNot() {
        val noRecord = "For this day the log does not say what was in use during phone calls. It says so only if Datapavan's VPN ran for six hours or more that day. After a crash, those hours are counted anew."
        val today = "What was in use during a phone call today, or close to one, is added after midnight, without its times."
        val oneDay = "With one day, the log leaves out which apps may have used the microphone or a camera during your phone calls."
        assertTrue(kept(keptView(emptyList())).let { noRecord in it && today !in it && oneDay !in it })
        kept(keptView(emptyList(), index = 0), microphone.copy(day = 0)).let { all ->
            assertTrue(today in all && noRecord !in all && oneDay !in all)
            assertEquals("today is the last", listOf("[Earlier day]", "[See the last 24 hours]"), all.filter { it.startsWith("[") })
        }
        kept(keptView(emptyList(), index = 0, days = kept.take(1)), microphone.copy(day = 0)).let { assertTrue(oneDay in it && today !in it && noRecord !in it) }
        assertEquals("[Later day]", kept(keptView(emptyList(), index = 2), microphone.copy(day = 2)).first { it.startsWith("[") })
        assertEquals("Opening the log.", kept(keptView(null, reading = true)).last())
        assertEquals("This day cannot be opened now.", kept(keptView(null)).last())
        assertTrue("[See the days you keep]" in read(view(log()).copy(days = kept)) && "[See the days you keep]" !in read(view(log())))
    }

    // Section 7, and what no screen may say.

    /** With "Keep nothing on this phone": this screen-on session alone, and where Android's own record is, by its version. */
    @Test
    fun underTheProfileThePageSaysWhatItLeavesOut() {
        val said = "Datapavan does not show what used the microphone or a camera while the screen was off."
        for (sdk in listOf(29, 30, 31, 36)) {
            val on = read(view(log(), sdk, profile = true))
            assertTrue("Only what was in use since the screen came on shows here. Datapavan keeps nothing of the time while it was off." in on)
            val line = on.single { it.startsWith(said) }
            if (sdk >= 31) assertTrue(line.endsWith("Android's own privacy dashboard does, for the past 24 hours."))
            else assertTrue(line.endsWith("Android ${sdk - 19} itself does not show it either. The maker of your phone may have added a list of its own."))
            assertTrue(read(view(log(), sdk)).none { it.startsWith(said) })
        }
    }

    /** The limits are the phone's version's alone: a line that stood only where there is another profile would tell of a hidden space. */
    @Test
    fun theLimitsAreTheSameOnEveryPhone() {
        fun limits(sdk: Int, log: SensorSnapshot? = log()) = read(view(log, sdk)).let { it.drop(it.indexOf("What this page cannot see")) }
        val calls = "On Android 10 and 11, Android also tells Datapavan when a call rings, runs or ends, but not the number."
        val ten = "Android 10 can leave a recording out of what it tells apps, so Datapavan can miss it."
        assertEquals(listOf(true to true, true to false, false to false), listOf(29, 30, 31).map { sdk -> limits(sdk).let { (calls in it) to (ten in it) } })
        assertEquals(limits(34), limits(34, log(use(side("2026-12-23T08:00:00"), null, running = true))))
        assertTrue("Apps in a work profile, a private space or another user of this phone are never in the lists." in limits(34))
        assertTrue(SensorSnapshot::class.java.declaredFields.none { "profile" in it.name.lowercase() })
    }

    /** "Did Datapavan get something wrong?" ends each page (0.3.0; ADR 0039, gate 7), under the limits and once: of both sensors, of one app, of a day kept, open or shut. */
    @Test
    fun theWayToSayThatItIsWrongEndsEveryPage() {
        val full = log(use(side("2026-12-23T08:00:00"), side("2026-12-23T08:10:00")))
        val pages = SensorKind.entries.flatMap { kind ->
            (29..37).flatMap { sdk ->
                listOf(false, true).flatMap { profile ->
                    listOf(
                        view(null, sdk, profile, running = false) to SensorsAsked(kind), view(full, sdk, profile) to SensorsAsked(kind),
                        view(full, sdk, profile) to SensorsAsked(kind, only = setOf(recorder)),
                        keptView(emptyList()).copy(sdk = sdk, profile = profile) to SensorsAsked(kind, day = 1), keptView(null, reading = true) to SensorsAsked(kind, day = 1),
                        keptView(null) to SensorsAsked(kind, day = 1),
                    )
                }
            }
        }
        for ((view, asked) in pages) for (open in listOf(false, true)) {
            val parts = page(view, asked, open)
            assertEquals("[Did Datapavan get something wrong?]", english(parts.last()).single())
            assertEquals("once", 1, parts.count { it is Part.Button && it.press == Press.WRONG })
            val limits = parts.indexOfLast { it is Part.Heading }
            assertEquals("What this page cannot see", english(parts[limits]).single())
            assertTrue("only its lines between", parts.subList(limits + 1, parts.lastIndex).let { it.isNotEmpty() && it.all { part -> part is Part.Line } })
        }
    }

    /** No function takes both a use and what an app sent (ADR 0061, decision 3a): the files know nothing of the engine's snapshot. */
    @Test
    fun noBytesBesideAUse() {
        for (file in listOf("activity/SensorUses.kt", "activity/SensorFacts.kt", "ui/SensorSection.kt", "ui/SensorPage.kt")) {
            val text = File("src/main/java/org/visadahyu/datapavan/network/$file").readText()
            for (word in listOf("activity.Snapshot", "NowRows", "LogRecord", "History.Day", "formatFileSize", "size(context", "Engine")) assertFalse("$file: $word", word in text)
            for (word in listOf("userProfiles", "UserManager", "isManagedProfile")) assertFalse("$file: $word", word in text)
        }
        assertTrue("nothing here holds a number of bytes", SeenUse::class.java.declaredFields.none { "sent" in it.name.lowercase() || "byte" in it.name.lowercase() })
    }

    /** ADR 0025's words over the whole block of strings, and those that would claim an order or a rate that nobody measured. */
    @Test
    fun theWordsAreFacts() {
        val block = Regex("<(string|plurals) name=\"([a-z_0-9]+)\"[^>]*>(.*?)</\\1>", RegexOption.DOT_MATCHES_ALL).findAll(texts)
            .map { it.groupValues[2] to clean(it.groupValues[3]) }
            .filter { (name, _) -> listOf("sensor", "setup_sensors", "setup_events", "summary_sensors", "events_", "cannot_see_sensors", "now_sensors", "profile_limit_sensors").any(name::startsWith) }.toList()
        assertTrue("${block.size} strings", block.size > 150)
        val judging = listOf(
            "suspicious", "unusual", "abnormal", "excessive", "leak", "spying", "spy", "spyware", "stalkerware", "secretly", "malicious", "threat", "risk", "normal", "expected", "safe",
            "dangerous", "bad", "harmful", "score", "grade", "rank", "probably", "likely", "culprit", "listened", "eavesdrop", "certainly",
        )
        for ((name, text) in block) for (word in judging) assertFalse("$name: $word", Regex("\\b$word\\b", RegexOption.IGNORE_CASE).containsMatchIn(text))
        for ((name, text) in block) assertFalse("$name: nearly every list", "nearly every" in text || "Inferred:" in text)
    }

    /** The unit's reads of the day bound: what the page says of "24 hours" is what the log holds. */
    @Test
    fun aDayIsADay() = assertEquals(24 * hour, HeldUse.DAY_MS)

    // Android's own record, with the optional mode on (BH3).

    private val morning = side("2026-12-23T08:00:00") to side("2026-12-23T08:10:00")
    private fun recorded(answer: Recorded.Answer, vararg apps: String, of: Inferred = events(app(recorder, Reason.IN_USE)), camera: String? = null) =
        use(morning.first, morning.second, of, camera = camera).copy(recorded = Recorded(answer, apps.toList()))

    private val cannot = "Datapavan cannot tell which app it was."
    private val own = "Datapavan's own list, made without that record."

    /** Android's answer stands first, and under it the log's own list, which says that it was made without it. */
    @Test
    fun aCardWithAnAppFromAndroidsRecord() {
        assertEquals(
            listOf(
                "Today, 08:00 to 08:10 (10 min)", "The screen was on when it began.",
                "As Android recorded it, this app was the one for all of this use that had sound:", "It was installed later.", "Recorder · $recorder",
                "$own These apps were active then:", "As it began:",
                "It was on the screen.", "It was installed later.", "Recorder · $recorder",
                "These can use the microphone at any time. That does not show that one of them did it, nor that none did.",
                "Its accessibility service was on.", "It was installed later.", "Screen Helper · $helper",
            ),
            card(recorded(Recorded.Answer.ONE, recorder, of = events(app(recorder, Reason.IN_USE), app(helper, Reason.ACCESSIBILITY)))),
        )
        val missing = card(recorded(Recorded.Answer.ONE, helper))
        assertTrue("$missing", "Datapavan's own list, below, does not have this app." in missing)
        assertTrue("$missing", missing.indexOf("Screen Helper · $helper") in 0 until missing.indexOfFirst { it.startsWith(own) })
        val none = card(recorded(Recorded.Answer.ONE, helper, of = events()))
        assertTrue("$none", "$own".dropLast(1) + ", has no app that was active then." in none)
    }

    /** "Datapavan cannot tell which app it was" goes only from a card that has an app; each answer has its own sentence, of its own sensor. */
    @Test
    fun eachAnswerOfTheRecordHasItsSentence() {
        val sentences = HashSet<String>()
        for (answer in Recorded.Answer.entries) for (camera in listOf(null, "0")) {
            val apps = when (answer) {
                Recorded.Answer.SILENT, Recorded.Answer.UNSETTLED -> emptyArray()
                Recorded.Answer.SEVERAL -> arrayOf(recorder, helper)
                else -> arrayOf(recorder)
            }
            if (answer == Recorded.Answer.SILENT && camera != null) continue
            val card = card(recorded(answer, *apps, camera = camera))
            assertEquals("$answer: $card", apps.isEmpty(), card.any { it.startsWith(cannot) })
            assertEquals("$answer: $card", apps.isNotEmpty(), card.any { it.startsWith(own) })
            val said = card.first { "ndroid" in it }
            if (answer in setOf(Recorded.Answer.SEVERAL, Recorded.Answer.BESIDE)) assertEquals("$said", camera != null, "camera" in said)
            sentences += said
            for (one in apps) assertTrue("$card", card.any { it.endsWith("· $one") })
        }
        assertEquals("${sentences.joinToString("\n")}", 9, sentences.size)
        assertFalse("no other words for a cause that must not be told", card(recorded(Recorded.Answer.UNSETTLED)).any { "user" in it || "profile" in it || "space" in it })
    }

    /** While it runs, that the record may still tell; with the mode off, nothing of the record at all. */
    @Test
    fun aUseThatIsNotToldYetSaysSo() {
        val later = "Android's record may name the app once this use is over."
        val running = use(morning.first, null, running = true)
        assertTrue(later in card(running.copy(recordWaits = true)))
        assertTrue(card(running).none { "Android's record" in it || "As Android recorded" in it })
        val part = card(running.copy(recordWaits = true, recorded = Recorded(Recorded.Answer.PART, listOf(recorder))))
        assertTrue("$part", later in part && part.any { it.startsWith("As Android recorded it, this app was the one for a part of this use.") })
    }

    /** Of one that a call touched the app that the record has stands alone, on its card, among the uses without times and in a kept day. */
    @Test
    fun whatACallTouchedHasTheRecordsAppAlone() {
        val one = events(app(recorder, Reason.ACCESSIBILITY))
        val lost = use(null, morning.second, one).copy(recorded = Recorded(Recorded.Answer.ONE, listOf(recorder)))
        assertEquals(listOf("As Android recorded it, this app was the one for all of this use that had sound:", "It was installed later.", "Recorder · $recorder"), card(lost).takeLast(3))
        val beside = page(view(log(beside = listOf(SeenBeside(SensorKind.MICROPHONE, one, recorded = true))))).filterIsInstance<Part.NoTimes>().single().let(::english)
        assertEquals(listOf("As Android recorded it, this app was the one for all of this use that had sound:", "Its accessibility service was on.", "It was installed later.", "Recorder · $recorder"), beside)
        val touched = SensorRecord.Touched(SensorKind.MICROPHONE, 60, 0, 0, one, recorded = true)
        val record = SensorUses.record(SensorRecord.Day(0, 0, 0, 0, 0, listOf(touched), listOf(SensorRecord.Running(SensorKind.MICROPHONE, one, recorded = true))), SensorKind.MICROPHONE, null, phone)
        for (apps in listOf(record.lists.single().apps, record.running.single().apps)) assertEquals(beside, english(apps))
        val session = SensorRecord.Session(
            SensorKind.MICROPHONE, 1, null, SensorRecord.Side(morning.first.wall, Edge.SENSOR, interactive = true, locked = false),
            SensorRecord.Side(morning.second.wall, Edge.SENSOR, interactive = true, locked = false), Silence.NEVER, events(app(helper, Reason.ACCESSIBILITY)), recorded = recorder,
        )
        val kept = SensorUses.cards(listOf(session), day("2026-12-23"), SensorKind.MICROPHONE, null, phone).single()
        assertEquals("As Android recorded it, this app was the one for all of this use that had sound:", english(kept.record!!.lines.single()))
        assertEquals(setOf(recorder, helper), SensorUses.apps(listOf(session)))
    }

    /** The page says what the record can do only with the mode on, and that Datapavan cannot only with it off; the safety words stand first in both. */
    @Test
    fun thePageWithTheModeOnAndOff() {
        for (sdk in listOf(30, 34)) for (asked in listOf(microphone, cameras)) {
            val (off, on) = listOf(false, true).map { read(view(log(), sdk = sdk).copy(record = it), asked) }
            assertEquals("the safety words", off.take(3), on.take(3))
            assertTrue(off.any { it.startsWith("Android does not tell Datapavan which app it was.") } && on.none { it.startsWith("Android does not tell Datapavan which app it was.") })
            assertTrue("$on", on.none { "Datapavan cannot. The list" in it })
            assertEquals(listOf(1, 0), listOf(off, on).map { page -> page.count { "once you allow that" in it } })
            assertEquals(1, on.count { it.startsWith("Where Android's record leaves only one app possible") })
            val limits = on.drop(on.indexOf("What this page cannot see")) - off.toSet()
            assertEquals("its limits: $limits", 4, limits.size)
            // In a work profile or for a second user the computer's step reaches no copy of Datapavan.
            assertTrue("not offered where it cannot be", read(view(log(), sdk = sdk).copy(recordable = false), asked).let { page -> page.none { "once you allow that" in it } && page.size == off.size - 1 })
        }
    }

    /** Several apps of a maker's under one UID: Android can have the use of one under the name of another, and each card with a name says so. */
    @Test
    fun anAppThatSharesItsIdentityIsNotAlone() {
        val other = "org.example.sibling"
        val phone = SensorUses.Phone(phone.apps + (recorder to phone.apps.getValue(recorder).copy(shares = listOf(other))), phone.cameras, phone.now, phone.zone)
        val says = "It can also be another app of the same maker that shares its identity: $other."
        val one = events(app(recorder, Reason.ACCESSIBILITY))
        fun page(now: SensorSnapshot) = read(view(now).copy(phone = phone), microphone)
        for (answer in listOf(Recorded.Answer.ONE, Recorded.Answer.PART, Recorded.Answer.BESIDE)) assertEquals("$answer", 1, page(log(recorded(answer, recorder))).count { it == says })
        assertEquals(1, page(log(beside = listOf(SeenBeside(SensorKind.MICROPHONE, one, recorded = true)))).count { it == says })
        assertEquals("not where it is told already", 0, page(log(recorded(Recorded.Answer.SEVERAL, recorder, other))).count { it == says })
        for (none in listOf(log(recorded(Recorded.Answer.ONE, helper)), log(recorded(Recorded.Answer.UNSETTLED)), log(beside = listOf(SeenBeside(SensorKind.MICROPHONE, one))))) assertEquals(0, page(none).count { it == says })
    }

    /** Once the record is not read any more, the names it gave stay on their uses, and no line above them says that Datapavan cannot tell. */
    @Test
    fun namesThatStayAreNotDenied() {
        val named = recorded(Recorded.Answer.ONE, recorder)
        val one = events(app(recorder, Reason.ACCESSIBILITY))
        for (now in listOf(log(named), log(beside = listOf(SeenBeside(SensorKind.MICROPHONE, one, recorded = true))))) for (sdk in listOf(30, 34)) {
            val page = read(view(now, sdk = sdk), microphone)
            assertTrue("$page", page.none { it.startsWith("Android does not tell Datapavan which app it was.") || "Datapavan cannot. The list" in it })
            assertEquals("and how the record can be read again", 1, page.count { "once you allow that" in it })
            assertTrue("of the other sensor as ever", read(view(now, sdk = sdk), cameras).any { it.startsWith("Android does not tell Datapavan which app it was.") })
        }
        assertTrue(read(view(log(recorded(Recorded.Answer.UNSETTLED))), microphone).any { it.startsWith("Android does not tell Datapavan which app it was.") })
    }

    /** How often the two agree goes by the cards on the page alone, and is said only where there is one to tell. */
    @Test
    fun howOftenTheTwoAgree() {
        val uses = arrayOf(
            recorded(Recorded.Answer.ONE, recorder), recorded(Recorded.Answer.ONE, helper).copy(number = 2), recorded(Recorded.Answer.SEVERAL, helper, recorder).copy(number = 3),
            recorded(Recorded.Answer.ONE, recorder, of = Inferred(Basis.NO_ACCESS)).copy(number = 4),
        )
        val said = read(view(log(*uses)).copy(record = true))
        assertTrue("$said", "Uses here for which Android's record names one app: 2. Uses of these where Datapavan's own list had that app too: 1." in said)
        assertTrue(read(view(log(uses[2])).copy(record = true)).none { it.startsWith("Uses here for which") })
        assertEquals("with one app asked for, the uses that the record gives it too", 2, page(view(log(*uses)), microphone.copy(only = setOf(helper))).filterIsInstance<Part.Use>().size)
    }

    /** "Now" itself names no app, the record's neither. */
    @Test
    fun theSectionNamesNoAppOfTheRecord() {
        val rows = sensorRows(view(log(recorded(Recorded.Answer.ONE, recorder), inUse = SensorSnapshot.InUse.YES)).copy(record = true), null)
        val read = listOf(rows.title) + rows.rows.flatMap { it.second } + rows.lines
        assertTrue(read.map(::english).none { recorder in it || "Recorder" in it })
    }
}
