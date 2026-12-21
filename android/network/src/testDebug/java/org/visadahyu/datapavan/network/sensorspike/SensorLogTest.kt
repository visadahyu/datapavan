package org.visadahyu.datapavan.network.sensorspike

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** BH2's spike's observer (debug builds only), its pure part: sessions, candidates and the dump's words. */
class SensorLogTest {
    private var asked = 0

    private fun moment(time: Long, interactive: Boolean = true, mode: Int = 0, candidates: List<Candidates.Candidate> = emptyList()) =
        { _: SensorLog.Kind ->
            asked++
            SensorLog.Moment(time, interactive, !interactive, mode, candidates)
        }

    private fun lines(log: SensorLog) = log.lines { it }.filter { it.startsWith("sensor-session") }

    @Test
    fun aRecordingOpensChangesItsSilenceAndCloses() {
        val log = SensorLog()
        log.recordings(1_000, listOf(SensorLog.Recording(17, 1, false)), moment = moment(1_000))
        log.recordings(1_500, listOf(SensorLog.Recording(17, 1, false)), moment = moment(1_500))
        log.recordings(2_000, listOf(SensorLog.Recording(17, 1, true)), moment = moment(2_000))
        log.recordings(5_000, emptyList(), moment = moment(5_000, interactive = false, mode = 2))
        assertEquals("one moment at the open and one at the close", 2, asked)
        val line = lines(log).single()
        assertTrue(line, line.startsWith("sensor-session n=1 kind=mic key=17 source=MIC start=1000 end=5000 "))
        assertTrue(line, " silenced=1000:false|2000:true " in line)
        assertTrue(line, " screen_start=on lock_start=unlocked mode_start=NORMAL " in line)
        assertTrue(line, " screen_end=off lock_end=locked mode_end=IN_CALL " in line)
    }

    @Test
    fun twoRecordingsAtOnceAreTwoSessions() {
        val log = SensorLog()
        log.recordings(1_000, listOf(SensorLog.Recording(17, 1, false)), moment = moment(1_000))
        log.recordings(1_200, listOf(SensorLog.Recording(17, 1, false), SensorLog.Recording(18, 7, true)), moment = moment(1_200))
        log.recordings(3_000, listOf(SensorLog.Recording(18, 7, true)), moment = moment(3_000))
        val sessions = lines(log)
        assertEquals(2, sessions.size)
        assertTrue(sessions[0], " end=3000 " in sessions[0])
        assertTrue(sessions[1], "key=18 source=VOICE_COMMUNICATION start=1200 end=open silenced=1200:true " in sessions[1])
    }

    @Test
    fun aCameraIsInUseFromUnavailableToAvailable() {
        val log = SensorLog()
        log.cameraAvailable("0", moment(500))
        assertEquals("an available camera never seen unavailable opens nothing", 0, lines(log).size)
        log.cameraUnavailable("0", atObserverStart = true, moment = moment(1_000))
        log.cameraUnavailable("0", moment = moment(1_100))
        log.cameraAvailable("0", moment(4_000))
        val line = lines(log).single()
        assertTrue(line, line.startsWith("sensor-session n=1 kind=camera key=0 start=1000 end=4000 "))
        assertFalse("a camera's line has no source or silence: $line", "source=" in line || "silenced=" in line)
        assertTrue(line, " at_observer_start=true " in line)
    }

    private fun input(
        kind: SensorLog.Kind = SensorLog.Kind.MIC,
        interactive: Boolean = true,
        inUse: Map<String, Long> = emptyMap(),
        services: Map<String, Pair<Long, Int>> = emptyMap(),
        keyboard: String? = null,
        assistant: String? = null,
        accessibility: Set<String> = emptySet(),
        denied: Set<String> = emptySet(),
        recent: Map<String, Long> = emptyMap(),
    ) = Candidates.Input(
        kind = kind,
        interactive = interactive,
        inUse = inUse,
        recent = recent,
        services = services,
        assistant = assistant,
        accessibility = accessibility,
        keyboard = keyboard,
        granted = { it !in denied },
        never = setOf("advanced"),
    )

    @Test
    fun aServiceOfTheSensorsTypeComesFirstThenTheAppInUse() {
        val ranked = Candidates.rank(
            input(
                inUse = mapOf("launcher" to 10L),
                services = mapOf("fixture" to (5L to Candidates.TYPE_MICROPHONE), "music" to (20L to 2), "advanced" to (1L to 0)),
                keyboard = "keys",
                assistant = "assistant",
                accessibility = setOf("reader"),
            ),
        )
        assertEquals(listOf("fixture", "launcher", "music", "reader", "assistant", "keys"), ranked.map { it.app })
        assertEquals(listOf(Candidates.Reason.SERVICE_TYPED), ranked.first().reasons)
    }

    @Test
    fun aCameraSessionWantsTheCameraType() {
        val ranked = Candidates.rank(
            input(kind = SensorLog.Kind.CAMERA, services = mapOf("recorder" to (5L to Candidates.TYPE_MICROPHONE), "scanner" to (1L to Candidates.TYPE_CAMERA))),
        )
        assertEquals(listOf("scanner", "recorder"), ranked.map { it.app })
    }

    @Test
    fun withTheScreenOffTheAppInUseAndTheKeyboardFallAway() {
        val ranked = Candidates.rank(
            input(interactive = false, inUse = mapOf("app" to 10L), keyboard = "keys", services = mapOf("fixture" to (5L to 0))),
        )
        assertEquals(listOf("fixture"), ranked.map { it.app })
    }

    @Test
    fun oneAppIsOneCandidateWithEveryReasonAndTheLatestComesFirstInATier() {
        val ranked = Candidates.rank(
            input(
                inUse = mapOf("fixture" to 30L, "other" to 40L),
                services = mapOf("fixture" to (31L to Candidates.TYPE_MICROPHONE)),
            ),
        )
        assertEquals(listOf("fixture", "other"), ranked.map { it.app })
        assertEquals(listOf(Candidates.Reason.SERVICE_TYPED, Candidates.Reason.IN_USE), ranked.first().reasons)
        val tied = Candidates.rank(input(inUse = mapOf("a" to 30L, "b" to 40L)))
        assertEquals(listOf("b", "a"), tied.map { it.app })
    }

    @Test
    fun anAppWithoutThePermissionGoesBelowEveryOneWithIt() {
        val ranked = Candidates.rank(
            input(inUse = mapOf("launcher" to 50L), services = mapOf("fixture" to (5L to 0)), denied = setOf("launcher")),
        )
        assertEquals(listOf("fixture", "launcher"), ranked.map { it.app })
        assertEquals(false, ranked.last().granted)
    }

    @Test
    fun anAppJustLeftComesAfterTheServicesAndBeforeTheAssistant() {
        val ranked = Candidates.rank(
            input(
                inUse = mapOf("launcher" to 50L),
                recent = mapOf("fixture" to 40L),
                assistant = "assistant",
                accessibility = setOf("reader"),
                keyboard = "keys",
                services = mapOf("music" to (5L to 2)),
            ),
        )
        assertEquals(listOf("launcher", "music", "fixture", "reader", "assistant", "keys"), ranked.map { it.app })
        assertEquals(ranked[2].tier, ranked[3].tier)
    }

    @Test
    fun anAppJustLeftAndAnAccessibilityServiceAreEqualAndListedByPackage() {
        val ranked = Candidates.rank(input(interactive = false, recent = mapOf("zz.just.left" to 90L), accessibility = setOf("aa.reader")))
        assertEquals(listOf("aa.reader", "zz.just.left"), ranked.map { it.app })
        assertEquals(Candidates.EQUAL_TIER, ranked[0].tier)
        assertEquals(Candidates.EQUAL_TIER, ranked[1].tier)
        assertEquals("aa.reader/accessibility/-/4;zz.just.left/recently-used/-/4",
            SensorFormat.candidates(ranked.map { it.copy(granted = null) }) { it })
    }

    @Test
    fun anAppLeftAMomentAgoIsACandidateEvenWithTheScreenOff() {
        val ranked = Candidates.rank(
            input(interactive = false, keyboard = "keys", recent = mapOf("fixture" to 90L, "older" to 80L), services = mapOf("music" to (5L to 2))),
        )
        assertEquals("equal among themselves: listed by package", listOf("music", "fixture", "older"), ranked.map { it.app })
        assertEquals(listOf(Candidates.Reason.RECENT), ranked[1].reasons)
        val view = UsageView()
        view.apply(UsageView.Event(1_000, UsageView.RESUMED, "fixture", "F"))
        view.apply(UsageView.Event(2_000, UsageView.STOPPED, "fixture", "F"))
        view.apply(UsageView.Event(3_000, UsageView.RESUMED, "launcher", "L"))
        view.apply(UsageView.Event(3_500, UsageView.STOPPED, "launcher", "L2"))
        assertEquals("left, and not in use since", mapOf("fixture" to 2_000L), view.recent(10_000, Candidates.RECENT_MS))
        assertTrue("too long ago", view.recent(2_000 + Candidates.RECENT_MS + 1, Candidates.RECENT_MS).isEmpty())
    }

    @Test
    fun datapavanItselfIsNeverACandidate() {
        assertTrue(Candidates.rank(input(services = mapOf("advanced" to (1L to Candidates.TYPE_MICROPHONE)))).isEmpty())
    }

    @Test
    fun usageEventsGiveTheAppsInUseAndTheServices() {
        val view = UsageView()
        view.apply(UsageView.Event(1, UsageView.RESUMED, "a", "A"))
        view.apply(UsageView.Event(2, UsageView.RESUMED, "a", "A2"))
        view.apply(UsageView.Event(3, UsageView.STOPPED, "a", "A"))
        view.apply(UsageView.Event(4, UsageView.SERVICE_START, "s", "S"))
        assertEquals(mapOf("a" to 2L), view.inUse())
        assertEquals(mapOf(("s" to "S") to 4L), view.services())
        view.apply(UsageView.Event(5, UsageView.SERVICE_STOP, "s", "S"))
        view.apply(UsageView.Event(6, 2, "a", "A2"))
        assertTrue(view.services().isEmpty())
        assertEquals("a pause leaves the activity in use", mapOf("a" to 2L), view.inUse())
        view.apply(UsageView.Event(7, UsageView.SHUTDOWN, "android", null))
        assertTrue(view.inUse().isEmpty())
    }

    @Test
    fun theDumpNamesOnlyTheProjectsOwnAppsWhenRedacted() {
        val candidates = listOf(
            Candidates.Candidate("org.visadahyu.lab.sensorfixture", listOf(Candidates.Reason.SERVICE_TYPED, Candidates.Reason.IN_USE), true),
            Candidates.Candidate("com.example.keyboard", listOf(Candidates.Reason.KEYBOARD), null),
        )
        assertEquals(
            "org.visadahyu.lab.sensorfixture/fgs-typed+in-use/granted/1;other/keyboard/-/6",
            SensorFormat.candidates(candidates, SensorFormat::redacted),
        )
        assertEquals("-", SensorFormat.candidates(emptyList()) { it })
        val log = SensorLog()
        log.recordings(1, listOf(SensorLog.Recording(3, 7, null)), moment = moment(1, candidates = candidates))
        val line = log.lines(SensorFormat::redacted).single { it.startsWith("sensor-session") }
        assertTrue(line, line.endsWith(" candidates=org.visadahyu.lab.sensorfixture/fgs-typed+in-use/granted/1;other/keyboard/-/6"))
        assertFalse(line, "example" in line)
    }

    @Test
    fun aRunNamesOnlyThePackagesItGives() {
        val named = SensorFormat.named(listOf("sensor-start", "named=com.whatsapp,com.imo.android.imoim,bad name,x", "named=a.b"))
        assertEquals(setOf("com.whatsapp", "com.imo.android.imoim", "a.b"), named)
        assertTrue(SensorFormat.named(listOf("sensor-start")).isEmpty())
        val candidates = listOf(
            Candidates.Candidate("com.whatsapp", listOf(Candidates.Reason.SERVICE_TYPED), true),
            Candidates.Candidate("com.example.keyboard", listOf(Candidates.Reason.KEYBOARD), null),
        )
        assertEquals(
            "com.whatsapp/fgs-typed/granted/1;other/keyboard/-/6",
            SensorFormat.candidates(candidates) { SensorFormat.redacted(it, named) },
        )
        assertEquals("other", SensorFormat.redacted("com.whatsapp"))
        assertEquals("org.visadahyu.datapavan.advanced.lab", SensorFormat.redacted("org.visadahyu.datapavan.advanced.lab", named))
    }

    @Test
    fun theLogKeepsItsBound() {
        val log = SensorLog(bound = 3)
        for (i in 1..5) log.cameraUnavailable("$i", moment = moment(i.toLong()))
        for (i in 1..5) log.note("sensor-mode at=$i mode=NORMAL by=read")
        val all = log.lines { it }
        assertEquals(listOf("key=3", "key=4", "key=5"), all.filter { it.startsWith("sensor-session") }.map { it.split(' ')[3] })
        assertEquals(3, all.count { it.startsWith("sensor-mode") })
        log.clear()
        assertTrue(log.lines { it }.isEmpty())
        assertNull(SensorFormat.mode(null).takeIf { it != "-" })
    }
}
