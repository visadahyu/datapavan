package org.visadahyu.datapavan.audit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.audit.LastUse.About
import org.visadahyu.datapavan.audit.LastUse.Form
import org.visadahyu.datapavan.record.RecordAnswer
import org.visadahyu.datapavan.record.RecordedAccess
import org.visadahyu.datapavan.record.RecordedOp

/** What an app's page says of its last use, by version, edition and profile (ADR 0060, decision 4): the words' rules on made-up records. */
class LastUseTest {
    private val now = 1_798_000_000_000L
    private val minute = 60_000L
    private val hour = 60 * minute
    private val every = 29..38

    private fun about(sdk: Int = 34, advanced: Boolean = false, profile: Boolean = false) = About(sdk, advanced, profile, now)

    /** A use that ended [ago], after [length]; null for one with no length. */
    private fun use(ago: Long, length: Long? = 4 * minute, runs: Boolean = false, state: Int = 200) =
        RecordedAccess("app", 10_001, state, 8, now - ago - (length ?: 0), now - ago, length, runs)

    private fun told(about: About, microphone: List<RecordedAccess>? = emptyList(), camera: List<RecordedAccess>? = emptyList(), clipboard: List<RecordedAccess>? = emptyList()) =
        LastUse.told(about, mapOf(RecordedOp.MICROPHONE to microphone, RecordedOp.CAMERA to camera, RecordedOp.CLIPBOARD to clipboard).filterKeys { it in LastUse.asks(about) })

    private fun List<LastUse.Line>.of(op: RecordedOp) = single { it.of == op }
    private fun List<LastUse.Line>.words() = map { it.words }

    @Test
    fun aUseOfTheDayHasItsTimeAndLength() {
        for (sdk in every) {
            val line = told(about(sdk), microphone = listOf(use(3 * hour))).of(RecordedOp.MICROPHONE)
            val (words, at) = if (sdk == 29) R.string.last_ended to now - 3 * hour else R.string.last_began to now - 3 * hour - 4 * minute
            assertEquals("$sdk", LastUse.Line(words, RecordedOp.MICROPHONE, at, Form.TIME, 4 * minute), line)
            val unknown = told(about(sdk), camera = listOf(use(3 * hour, length = null))).of(RecordedOp.CAMERA)
            assertEquals("$sdk", if (sdk == 29) R.string.last_ended_unknown else R.string.last_began_unknown, unknown.words)
            assertEquals("$sdk: no length is said", null, unknown.forMs)
        }
    }

    /** What the log forgets of a call an hour after it, the page does not give back: after a day a use has its day alone. */
    @Test
    fun anOlderUseHasItsDayAlone() {
        for (sdk in every) for (advanced in listOf(true, false)) for (ago in listOf(24 * hour + 1, 30 * hour, 40 * 24 * hour)) for (length in listOf<Long?>(null, 0, 4 * minute)) {
            val lines = told(about(sdk, advanced), listOf(use(ago, length)), listOf(use(ago, length)), listOf(use(ago, null)))
            for (op in listOf(RecordedOp.MICROPHONE, RecordedOp.CAMERA)) assertEquals("$sdk", LastUse.Line(R.string.last_day, op, now - ago, Form.DAY), lines.of(op))
            assertEquals(Form.DAY, lines.single { it.words == R.string.last_clipboard || it.words == R.string.last_clipboard_10 }.form)
            assertTrue("no time and no length anywhere", lines.none { it.at != null && it.form == Form.TIME || it.forMs != null })
        }
    }

    /** One that ended within the day and began before it: its beginning would date what came then, as a call that gave its sound back by its end. */
    @Test
    fun oneThatBeganBeforeTheDayHasNoBeginning() {
        for (sdk in every) for (advanced in listOf(true, false)) for (profile in listOf(true, false)) {
            if (profile && sdk < 31) continue
            val lines = told(about(sdk, advanced, profile), microphone = listOf(use(hour, 23 * hour + minute)), camera = listOf(use(hour, 22 * hour)))
            assertEquals("$sdk", LastUse.Line(R.string.last_day, RecordedOp.MICROPHONE, now - hour, Form.DAY), lines.of(RecordedOp.MICROPHONE))
            assertEquals("$sdk", if (advanced && sdk < 31) Form.DAY else Form.TIME, lines.of(RecordedOp.CAMERA).form)
        }
    }

    /** In Advanced on Android 10 and 11 the day alone at any age: Android itself shows none of it, and "Now" has the times its log saw. */
    @Test
    fun inAdvancedBeforeAndroid12TheDayAlone() {
        for (sdk in every) {
            val line = told(about(sdk, advanced = true), microphone = listOf(use(minute))).of(RecordedOp.MICROPHONE)
            assertEquals("$sdk", if (sdk < 31) Form.DAY else Form.TIME, line.form)
        }
    }

    /** From Android 12 the time of a use that runs can be when its sound came back, as a call ended: it is not told, in any edition. */
    @Test
    fun inUseNowHasNoSince() {
        for (sdk in every) for (advanced in listOf(true, false)) for (profile in listOf(true, false)) {
            if (profile && sdk < 31) continue
            val lines = told(about(sdk, advanced, profile), microphone = listOf(use(2 * hour), use(0, 9 * hour, runs = true)))
            assertEquals("$sdk", LastUse.Line(R.string.last_now, RecordedOp.MICROPHONE), lines.of(RecordedOp.MICROPHONE))
        }
    }

    @Test
    fun theNewestUseIsTheLast() {
        val line = told(about(), microphone = listOf(use(5 * hour, 5 * minute), use(2 * hour, 2 * minute), use(9 * hour, 9 * minute))).of(RecordedOp.MICROPHONE)
        assertEquals(2 * minute, line.forMs)
        // By its end: the one that began first can be the last.
        assertEquals(6 * hour, told(about(), microphone = listOf(use(2 * hour, minute), use(hour, 6 * hour))).of(RecordedOp.MICROPHONE).forMs)
    }

    /** From Android 12 a try that Android silenced leaves some milliseconds. */
    @Test
    fun aTryOfLessThanASecondSaysSo() {
        for (sdk in every) {
            val short = told(about(sdk), microphone = listOf(use(hour, 40))).of(RecordedOp.MICROPHONE).words
            assertEquals("$sdk", if (sdk == 29) R.string.last_ended else if (sdk == 30) R.string.last_began else R.string.last_began_short, short)
        }
    }

    @Test
    fun aTimeStillToComeIsNotShown() {
        for (sdk in every) for (profile in listOf(true, false)) {
            if (profile && sdk < 31) continue
            val lines = told(about(sdk, profile = profile), listOf(use(-hour)), listOf(use(-hour)), listOf(use(-hour, null)))
            assertTrue("$sdk", lines.none { it.at != null })
            if (profile) assertTrue(R.string.last_profile_none in lines.words()) else assertEquals(3, lines.count { it.words == R.string.last_ahead })
        }
    }

    /** "Android recorded none" is of an answer that was read; without one the section says that Android did not answer. */
    @Test
    fun noneIsOfAnAnswerAlone() {
        val none = told(about())
        assertEquals(listOf(R.string.last_none, R.string.last_none, R.string.last_clipboard_none), none.words().take(3))
        for (lines in listOf(told(about(), microphone = null), told(about(), camera = null), told(about(), clipboard = null))) assertEquals(listOf(R.string.last_failed), lines.words())
        for (answer in listOf(RecordAnswer.NotHeld, RecordAnswer.Refused, RecordAnswer.Unknown, RecordAnswer.Failed)) {
            assertEquals(listOf(R.string.last_failed), LastUse.lines(about(), RecordedOp.entries.associateWith { answer }).words())
        }
    }

    @Test
    fun theBackgroundIsSaidOnlyWhereItWasRecorded() {
        val lines = told(about(), microphone = listOf(use(hour, state = 600)), camera = listOf(use(hour, state = 500)))
        assertEquals(listOf(RecordedOp.MICROPHONE), lines.filter { it.words == R.string.last_background }.map { it.of })
        assertEquals("with what Android can count otherwise", 1, lines.count { it.words == R.string.last_background_note })
        assertFalse(R.string.last_background_note in told(about(), microphone = listOf(use(hour))).words())
    }

    /** The phone's own call apps: nothing of the sensors is asked, and that they are left out is said whatever the record has. */
    @Test
    fun aCallAppHasNoTime() {
        for (sdk in every) for (profile in listOf(true, false)) {
            val about = about(sdk, profile = profile).copy(calls = true)
            assertEquals(if (profile) emptyList() else listOf(RecordedOp.CLIPBOARD), LastUse.asks(about))
            if (profile && sdk < 31) continue
            val lines = told(about, clipboard = listOf(use(hour, null)))
            assertTrue(R.string.last_calls in lines.words())
            assertTrue(lines.none { it.of == RecordedOp.MICROPHONE || it.of == RecordedOp.CAMERA })
        }
        // One that came with the phone alone, or a recorder could hide so.
        for (kind in 0..2) {
            assertTrue(LastUse.callApp(came = true, dialer = kind == 0, inCallService = kind == 1, inCallExperience = kind == 2))
            assertFalse(LastUse.callApp(came = false, dialer = kind == 0, inCallService = kind == 1, inCallExperience = kind == 2))
        }
        assertFalse(LastUse.callApp(came = true, dialer = false, inCallService = false, inCallExperience = false))
    }

    /** Under the profile: the past 24 hours from Android 12 on, nothing on 10 and 11, and never the clipboard; what is not shown is not asked. */
    @Test
    fun underTheProfileOnlyWhatAndroidShows() {
        for (sdk in every) {
            val about = about(sdk, profile = true)
            if (sdk < 31) {
                assertEquals("$sdk", emptyList<RecordedOp>(), LastUse.asks(about))
                assertEquals(listOf(LastUse.Line(R.string.last_profile_no_list, android = if (sdk == 29) "10" else "11")), LastUse.lines(about, emptyMap()))
                continue
            }
            assertEquals("$sdk", listOf(RecordedOp.MICROPHONE, RecordedOp.CAMERA), LastUse.asks(about))
            val lines = told(about, microphone = listOf(use(23 * hour, hour / 2)), camera = listOf(use(25 * hour)))
            assertEquals("$sdk", Form.TIME, lines.of(RecordedOp.MICROPHONE).form)
            assertTrue("nothing of the older one, not even that there is one", lines.none { it.of == RecordedOp.CAMERA })
            assertEquals(1, told(about, camera = listOf(use(25 * hour))).count { it.words == R.string.last_profile_none })
            assertEquals("the same with none", told(about).words(), told(about, camera = listOf(use(25 * hour))).words())
        }
    }

    @Test
    fun theClipboardByVersion() {
        for (sdk in every) {
            val lines = told(about(sdk).copy(keyboard = true), clipboard = listOf(use(hour, null)))
            assertEquals("$sdk", LastUse.Line(if (sdk == 29) R.string.last_clipboard_10 else R.string.last_clipboard, at = now - hour), lines.single { it.at != null })
            assertEquals("$sdk", sdk >= 30, R.string.last_clipboard_keyboard in lines.words())
        }
        assertFalse(R.string.last_clipboard_keyboard in told(about(), clipboard = listOf(use(hour, null))).words())
    }

    /** What the record cannot know: Android's own part's microphone, the assistant's wake word on Android 10, and which app of one identity it was. */
    @Test
    fun whatTheRecordCannotTellIsSaid() {
        for (sdk in every) {
            val system = told(about(sdk).copy(system = true))
            assertEquals("$sdk", sdk >= 30, R.string.last_system in system.words())
            assertEquals("$sdk: its cameras as any app's", R.string.last_none, system.of(RecordedOp.CAMERA).words)
            // That its listening for the wake word is not here is said beside "none" above all, which would else read as that it does not listen.
            for (with in listOf(emptyList(), listOf(use(hour)))) for (profile in listOf(true, false)) {
                val words = told(about(sdk, profile = profile).copy(assistant = true), microphone = with).words()
                assertEquals("$sdk", if (profile && sdk < 31) emptyList() else listOf(if (sdk == 29) R.string.last_assistant_10 else R.string.last_assistant), words.filter { it == R.string.last_assistant_10 || it == R.string.last_assistant })
            }
            assertFalse(told(about(sdk)).words().any { it == R.string.last_assistant_10 || it == R.string.last_assistant })
        }
        val shared = about().copy(shares = listOf("b", "c"))
        for (one in listOf(use(hour), use(0, hour, runs = true), use(40 * 24 * hour))) {
            assertEquals(listOf("b", "c"), told(shared, microphone = listOf(one)).single { it.words == R.string.last_shared }.names)
        }
        assertFalse("beside no use it would say nothing", R.string.last_shared in told(shared).words())
        assertFalse(R.string.last_shared in told(about()).words())
        assertTrue("whose record it is, last", every.all { told(about(it)).last().words == R.string.last_kept })
    }
}
