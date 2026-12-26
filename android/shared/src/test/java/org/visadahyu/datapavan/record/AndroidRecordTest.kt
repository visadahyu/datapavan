package org.visadahyu.datapavan.record

import java.lang.reflect.InvocationTargetException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The narrow question to Android's record and what its answer is taken for (ADR 0060, decision 4), on answers made up here. */
class AndroidRecordTest {
    /** One access as Android keeps it: by the app's state and the way of use, a time and a length. */
    data class Made(val state: Int, val flag: Int, val time: Long, val length: Long)

    /** What an `OpEntry` of Android 10 and an `AttributedOpEntry` have in common. */
    open class FakePart(private val running: Boolean, private val made: List<Made>) {
        private fun last(from: Int, to: Int, flags: Int) = made.filter { it.state in from..to && it.flag and flags != 0 }.maxByOrNull { it.time }
        fun isRunning() = running
        fun getLastAccessTime(from: Int, to: Int, flags: Int) = last(from, to, flags)?.time ?: -1L
        fun getLastDuration(from: Int, to: Int, flags: Int) = last(from, to, flags)?.length ?: -1L
    }

    /** An `OpEntry`: on Android 10 its own accesses, later those of each tag. */
    class FakeEntry(private val op: String, running: Boolean, made: List<Made>, private val tags: Map<String?, FakePart>) : FakePart(running, made) {
        fun getOpStr() = op
        fun getAttributedOpEntries() = tags
    }

    class FakeApp(private val name: String, private val uid: Int, private vararg val ops: Any) {
        fun getPackageName() = name
        fun getUid() = uid
        fun getOps() = ops.toList()
    }

    private val mic = "android:record_audio"

    private fun app(name: String, uid: Int, vararg made: Made, running: Boolean = false, op: String = mic) =
        FakeApp(name, uid, FakeEntry(op, running, made.toList(), mapOf(null to FakePart(running, made.toList()))))

    private var held = true
    private var now = 100_000L
    private val asked = mutableListOf<List<String>>()

    private fun record(
        sdk: Int = 34,
        ofOne: (Int, String) -> Any? = { _, _ -> error("one app was asked for") },
        ofAll: () -> Any? = { error("all were asked for") },
    ) = AndroidRecord(sdk, { held }, { now }, { ops -> asked += ops.toList(); ofAll() }, { uid, app, ops -> asked += ops.toList(); ofOne(uid, app) })

    private fun read(answer: RecordAnswer) = (answer as RecordAnswer.Read).accesses

    @Test
    fun everyQuestionIsForOneOperationOfThree() {
        val record = record(ofOne = { _, _ -> emptyList<Any>() }) { emptyList<Any>() }
        for (op in RecordedOp.entries) {
            assertTrue(record.all(op) is RecordAnswer.Read)
            assertTrue(record.of("app", 10_001, op) is RecordAnswer.Read)
        }
        assertEquals(listOf("android:record_audio", "android:camera", "android:read_clipboard").flatMap { listOf(listOf(it), listOf(it)) }, asked)
    }

    @Test
    fun withoutThePermissionNothingIsAsked() {
        held = false
        val record = record(ofOne = { _, _ -> emptyList<Any>() }) { listOf(app("own", 10_001)) }
        assertEquals(RecordAnswer.NotHeld, record.all(RecordedOp.MICROPHONE))
        assertEquals(RecordAnswer.NotHeld, record.of("own", 10_001, RecordedOp.CLIPBOARD))
        assertTrue(asked.isEmpty())
    }

    /** From Android 12 on the answer is then one's own entries, with no error: it would read as "no app used the microphone". */
    @Test
    fun aPermissionTakenBackWhileAndroidAnswersLeavesNoAnswer() {
        val own = listOf(app("org.visadahyu.datapavan", 10_001, Made(200, 1, 5, 5)))
        assertEquals(RecordAnswer.NotHeld, record { held = false; own }.all(RecordedOp.MICROPHONE))
        held = true
        assertEquals(RecordAnswer.NotHeld, record(ofOne = { _, _ -> held = false; own }).of("org.visadahyu.datapavan", 10_001, RecordedOp.MICROPHONE))
        held = true
        val refused = record { held = false; throw InvocationTargetException(SecurityException("uid 10123 does not have it")) }
        assertEquals("the refusal is of the permission gone, not the phone's", RecordAnswer.NotHeld, refused.all(RecordedOp.MICROPHONE))
    }

    @Test
    fun eachKindOfErrorIsToldApart() {
        fun after(e: Exception) = record { throw e }.all(RecordedOp.CAMERA)
        assertEquals(RecordAnswer.Refused, after(InvocationTargetException(SecurityException("refused"))))
        assertEquals("Android 12 and later", RecordAnswer.Unknown, after(InvocationTargetException(IllegalArgumentException("Unknown operation string"))))
        assertEquals("Android 10 and 11", RecordAnswer.Unknown, after(InvocationTargetException(NullPointerException("java.lang.Integer.intValue()"))))
        assertEquals("closed to apps", RecordAnswer.Unknown, after(NoSuchMethodException("getPackagesForOps")))
        assertEquals(RecordAnswer.Failed, after(InvocationTargetException(IllegalStateException("the system is going down"))))
        assertEquals(RecordAnswer.Failed, after(IllegalAccessException("closed")))
        assertEquals("an answer whose methods are not there: this phone's, and not this time's", RecordAnswer.Unknown, record { listOf("a text") }.all(RecordedOp.CAMERA))
        assertEquals("no list", RecordAnswer.Failed, record { 7 }.all(RecordedOp.CAMERA))
        assertEquals("an answer to another question", RecordAnswer.Failed, record { listOf(app("a", 1, op = "android:fine_location")) }.all(RecordedOp.CAMERA))
        assertTrue("an app with nothing recorded, and no answer at all", read(record { null }.all(RecordedOp.CAMERA)).isEmpty())
    }

    @Test
    fun anAccessHasItsBeginningFromAndroid11AndItsEndOnAndroid10() {
        val made = arrayOf(Made(200, 1, 50_000, 4_000), Made(700, 1, 60_000, -1), Made(500, 1, 70_000, 0))
        fun of(sdk: Int) = read(record(sdk) { listOf(app("a", 10_001, *made)) }.all(RecordedOp.MICROPHONE)).associateBy { it.state }
        for (sdk in 30..37) {
            val by = of(sdk)
            assertEquals(RecordedAccess("a", 10_001, 200, 1, 50_000, 54_000, 4_000, runs = false), by[200])
            assertEquals("no length", RecordedAccess("a", 10_001, 700, 1, 60_000, 60_000, null, runs = false, noted = true), by[700])
            assertEquals("a length of nought", RecordedAccess("a", 10_001, 500, 1, 70_000, 70_000, 0, runs = false), by[500])
            assertEquals(listOf(700), by.values.filter { it.background }.map { it.state })
        }
        val ten = of(29)
        assertEquals(RecordedAccess("a", 10_001, 200, 1, 46_000, 50_000, 4_000, runs = false), ten[200])
        assertEquals(RecordedAccess("a", 10_001, 700, 1, 60_000, 60_000, null, runs = false, noted = true), ten[700])
        assertEquals("nought is none there", null, ten.getValue(500).lengthMs)
        // The impossible length that a change of the app's state leaves on Android 10.
        val odd = read(record(29) { listOf(app("a", 1, Made(200, 1, 50_000, -1_700_000_000_000))) }.all(RecordedOp.MICROPHONE)).single()
        assertEquals("of a use all the same, and not of a moment", RecordedAccess("a", 1, 200, 1, 50_000, 50_000, null, runs = false, noted = false), odd)
    }

    @Test
    fun entriesAndroidMarksAsUntrustedAreLeftOut() {
        val made = listOf(1, 2, 4, 8, 16).map { Made(200, it, 50_000L + it, 10) }.toTypedArray()
        for (sdk in 29..37) {
            assertEquals(listOf(1, 2, 8), read(record(sdk) { listOf(app("a", 1, *made)) }.all(RecordedOp.MICROPHONE)).map { it.flag }.sorted())
            for (untrusted in listOf(4, 16)) for (op in listOf(RecordedOp.MICROPHONE, RecordedOp.CLIPBOARD)) {
                val alone = record(sdk, ofOne = { _, _ -> listOf(app("a", 1, Made(200, untrusted, 50_000, 10), op = op.op)) })
                assertTrue("flag $untrusted on $sdk", read(alone.of("a", 1, op)).isEmpty())
            }
        }
    }

    /** Android tells that something of a tag runs, not which access. */
    @Test
    fun anAccessRunsOnlyIfItReachesTheReading() {
        now = 10_060_000
        fun runs(sdk: Int, vararg made: Made) = read(record(sdk) { listOf(app("a", 1, *made, running = true)) }.all(RecordedOp.MICROPHONE)).filter { it.runs }.map { it.flag to it.state }
        for (sdk in 30..37) {
            assertEquals(listOf(8 to 200), runs(sdk, Made(200, 8, 10_050_000, 10_000), Made(700, 8, 10_020_000, 5_000)))
            assertEquals("the untrusted one runs, not the app's", emptyList<Any>(), runs(sdk, Made(200, 1, 10_050_000, 5_000), Made(200, 16, 10_055_000, 5_000)))
            assertEquals("both run", listOf(1 to 200), runs(sdk, Made(200, 1, 10_050_000, 10_000), Made(200, 16, 10_055_000, 5_000)))
            assertEquals("a moment that has no length runs no more", listOf(8 to 200), runs(sdk, Made(200, 8, 10_050_000, 10_000), Made(300, 1, 10_059_900, -1)))
            // The clock was set an hour ahead while it ran: it does not reach the reading, and is not ruled out for that.
            assertEquals(listOf(8 to 200), runs(sdk, Made(200, 8, 10_050_000 - 3_600_000, 10_000), Made(700, 8, 10_020_000 - 3_600_000, 5_000)))
            // And an hour back: it is told as beyond the reading, and runs.
            assertEquals(listOf(8 to 200), runs(sdk, Made(200, 8, 10_050_000 + 3_600_000, 10_000), Made(700, 8, 10_020_000, 5_000)))
        }
        assertEquals("on Android 10 the app's own, whatever its length", listOf(1 to 400), runs(29, Made(400, 1, 10_050_000, -1_700_000_000_000), Made(200, 8, 10_055_000, -1), Made(200, 1, 10_040_000, 5)))
        val running = read(record { listOf(app("a", 1, Made(200, 8, 10_050_000, 9_990), running = true)) }.all(RecordedOp.MICROPHONE)).single()
        assertEquals("up to the reading", 10_060_000L, running.ended)
        assertFalse(read(record { listOf(app("a", 1, Made(200, 8, 10_050_000, 10_000))) }.all(RecordedOp.MICROPHONE)).single().runs)
    }

    /** An app's own short use under a tag of its own does not hide the longer one that the audio server took for it. */
    @Test
    fun eachTagsAccessesStandApart() {
        val tags = linkedMapOf<String?, FakePart>(
            null to FakePart(false, listOf(Made(200, 8, 1_000, 5_000))),
            "own" to FakePart(true, listOf(Made(200, 1, 99_000, 1_000))),
        )
        val entry = FakeEntry(mic, true, listOf(Made(200, 1, 99_000, 1_000)), tags)
        val got = read(record { listOf(FakeApp("a", 1, entry)) }.all(RecordedOp.MICROPHONE))
        assertEquals(listOf(1_000L to false, 99_000L to true), got.map { it.began to it.runs })
    }

    @Test
    fun oneAppsPageHoldsThatAppAlone() {
        val two = listOf(app("a", 10_001, Made(200, 1, 1_000, 10)), app("a", 1_010_001, Made(200, 1, 2_000, 10)), app("b", 10_001, Made(200, 1, 3_000, 10)))
        for (refusal in listOf(InvocationTargetException(SecurityException("one app is not told")), NoSuchMethodException("closed"))) {
            val picked = read(record(ofOne = { _, _ -> throw refusal }) { two }.of("a", 10_001, RecordedOp.MICROPHONE))
            assertEquals("another user's copy and another app of its identity are not it", listOf(1_000L), picked.map { it.began })
        }
        assertEquals(listOf(1_000L), read(record(ofOne = { _, _ -> two }).of("a", 10_001, RecordedOp.MICROPHONE)).map { it.began })
        val failed = record(ofOne = { _, _ -> throw InvocationTargetException(IllegalStateException()) })
        assertEquals("a failure asks for no app more", RecordAnswer.Failed, failed.of("a", 10_001, RecordedOp.MICROPHONE))
        val both = record(ofOne = { _, _ -> throw InvocationTargetException(SecurityException()) }) { throw InvocationTargetException(SecurityException()) }
        assertEquals(RecordAnswer.Refused, both.of("a", 10_001, RecordedOp.MICROPHONE))
    }
}
