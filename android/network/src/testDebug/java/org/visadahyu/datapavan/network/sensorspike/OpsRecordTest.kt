package org.visadahyu.datapavan.network.sensorspike

import java.lang.reflect.InvocationTargetException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** BH3's spike of Android's own record of use (debug builds only), its pure part: the narrow question and its answer. */
class OpsRecordTest {
    /** An `AppOpsManager.OpEntry` as the reader sees it, through its methods only: each state's last access. */
    class FakeEntry(
        private val op: String,
        private val running: Boolean = false,
        private val states: Map<Int, Pair<Long, Long>> = emptyMap(),
    ) {
        private fun newest(range: IntRange) = states.filterKeys { it in range }.values.maxByOrNull { it.first }

        // The accesses of these states are the app's own (OP_FLAG_SELF), as Android 10's and 11's are.

        fun getOpStr() = op
        fun getMode() = 0
        fun isRunning() = running
        fun getLastAccessForegroundTime(flags: Int) = newest(100..500).takeIf { flags == 31 }?.first ?: -1L
        fun getLastForegroundDuration(flags: Int) = newest(100..500).takeIf { flags == 31 }?.second ?: -1L
        fun getLastAccessBackgroundTime(flags: Int) = newest(501..700).takeIf { flags == 31 }?.first ?: -1L
        fun getLastBackgroundDuration(flags: Int) = newest(501..700).takeIf { flags == 31 }?.second ?: -1L
        fun getLastAccessTime(from: Int, to: Int, flags: Int) = newest(from..to).takeIf { flags and 1 != 0 }?.first ?: -1L
        fun getLastDuration(from: Int, to: Int, flags: Int) = newest(from..to).takeIf { flags and 1 != 0 }?.second ?: -1L
    }

    /** One access by its state and flag, of an `AttributedOpEntry`. */
    data class Made(val state: Int, val flag: Int, val time: Long, val duration: Long)

    /** An `AttributedOpEntry` (Android 11 and later): of the accesses asked for, the one that began last. */
    class FakeTag(private val made: List<Made>) {
        fun last(from: Int, to: Int, flags: Int) = made.filter { it.state in from..to && it.flag and flags != 0 }.maxByOrNull { it.time }
        fun getLastAccessTime(from: Int, to: Int, flags: Int) = last(from, to, flags)?.time ?: -1L
        fun getLastDuration(from: Int, to: Int, flags: Int) = last(from, to, flags)?.duration ?: -1L
    }

    /** An `OpEntry` of Android 11 and later, which answers over all its tags as each does. */
    class FakeTaggedEntry(private val op: String, private val tags: Map<String?, FakeTag>) {
        private fun last(from: Int, to: Int, flags: Int) = tags.values.mapNotNull { it.last(from, to, flags) }.maxByOrNull { it.time }

        fun getOpStr() = op
        fun getMode() = 0
        fun isRunning() = false
        fun getLastAccessForegroundTime(flags: Int) = last(100, 500, flags)?.time ?: -1L
        fun getLastForegroundDuration(flags: Int) = last(100, 500, flags)?.duration ?: -1L
        fun getLastAccessBackgroundTime(flags: Int) = last(501, 700, flags)?.time ?: -1L
        fun getLastBackgroundDuration(flags: Int) = last(501, 700, flags)?.duration ?: -1L
        fun getLastAccessTime(from: Int, to: Int, flags: Int) = last(from, to, flags)?.time ?: -1L
        fun getLastDuration(from: Int, to: Int, flags: Int) = last(from, to, flags)?.duration ?: -1L
        fun getAttributedOpEntries() = tags
    }

    class FakeApp(private val name: String, private val uid: Int, private vararg val ops: Any) {
        fun getPackageName() = name
        fun getUid() = uid
        fun getOps() = ops.toList()
    }

    private val mic = RecordOp.MICROPHONE.op

    private fun reader(granted: Boolean = true, byCode: (String) -> Any? = { error("the older form was asked") }, byName: (Array<String>) -> Any?) =
        OpsReader({ granted }, byName, byCode)

    @Test
    fun everyQuestionNamesOneOperationOfTheList() {
        val asked = mutableListOf<List<String>>()
        val reader = reader { names -> asked += names.toList(); emptyList<Any>() }
        for (op in RecordOp.entries) assertEquals("ok", reader.ask(op).result)
        assertEquals("one operation a call, never none and never two", List(RecordOp.entries.size) { 1 }, asked.map { it.size })
        assertEquals(
            listOf(
                "android:record_audio", "android:camera", "android:phone_call_microphone", "android:phone_call_camera",
                "android:record_audio_hotword", "android:read_clipboard",
            ),
            asked.flatten(),
        )
    }

    @Test
    fun withoutTheGrantNothingIsAskedAndNoAnswerIsAResult() {
        var calls = 0
        val reader = reader(granted = false) { calls++; listOf(FakeApp("own", 10_001, FakeEntry(mic))) }
        val answer = reader.ask(RecordOp.MICROPHONE)
        assertEquals("not-granted", answer.result)
        assertTrue(answer.entries.isEmpty())
        assertEquals(0, calls)
        // The spike's own question of what Android does without it: asked, and still said to be without the grant.
        val forced = reader.ask(RecordOp.MICROPHONE, forced = true)
        assertEquals(1, calls)
        assertEquals("ok", forced.result)
        assertFalse(forced.granted)
    }

    @Test
    fun aRefusalAnUnknownOperationAndAClosedMethodAreToldApart() {
        val refused = reader { throw InvocationTargetException(SecurityException("uid 10123 does not have GET_APP_OPS_STATS")) }
        assertEquals("refused", refused.ask(RecordOp.CAMERA).result)
        assertEquals("SecurityException:uid_10123_does_not_have_GET_APP_OPS_STATS", refused.ask(RecordOp.CAMERA).error)
        val unknown = reader { throw InvocationTargetException(IllegalArgumentException("Unknown operation string")) }
        assertEquals("unknown-op", unknown.ask(RecordOp.WAKE_WORD).result)
        val unboxed = reader { throw InvocationTargetException(NullPointerException("java.lang.Integer.intValue() on a null object reference")) }
        assertEquals("Android 10 and 11 of a name they do not know", "unknown-op", unboxed.ask(RecordOp.WAKE_WORD).result)
        val older = reader(byCode = { name -> listOf(FakeApp("a", 1, FakeEntry(name))) }) { throw NoSuchMethodException("closed") }
        val answer = older.ask(RecordOp.CAMERA)
        assertEquals("ok int[]", "${answer.result} ${answer.form}")
        assertEquals(listOf("a"), answer.entries.map { it.app })
        val closed = reader(byCode = { throw NoSuchMethodException("closed too") }) { throw NoSuchMethodException("closed") }
        assertEquals("hidden", closed.ask(RecordOp.CAMERA).result)
    }

    @Test
    fun anEntryHoldsEachStatesLastAccess() {
        val answer = reader {
            listOf(FakeApp("app", 10_007, FakeEntry(mic, running = true, states = mapOf(200 to (1_000L to 300L), 400 to (1_300L to 50L), 700 to (900L to 10L)))))
        }.ask(RecordOp.MICROPHONE)
        val entry = answer.entries.single()
        assertEquals(RecordEntry.Access(1_300, 50), entry.newest)
        assertEquals(RecordEntry.Access(1_300, 50), entry.foreground)
        assertEquals(RecordEntry.Access(900, 10), entry.background)
        assertEquals(listOf(200, 400, 700), entry.states.map { it.first })
        assertEquals(
            "op=record_audio app=app uid=10007 mode=0 running=true fg=1300:50 bg=900:10 states=200:1000:300,400:1300:50,700:900:10 " +
                "parts=200/1/0:1000:300,400/1/0:1300:50,700/1/0:900:10",
            OpsFormat.entry(entry, "app"),
        )
        // A mode set, or a refusal, with no access: an entry, with nothing in it.
        val empty = reader { listOf(FakeApp("app", 1, FakeEntry(mic))) }.ask(RecordOp.MICROPHONE).entries.single()
        assertNull(empty.newest)
        assertEquals("op=record_audio app=app uid=1 mode=0 running=false fg=- bg=- states=- parts=-", OpsFormat.entry(empty, "app"))
    }

    @Test
    fun anAccessHiddenByAShorterOneThatBeganLaterIsToldApart() {
        // The audio server's access for the app, 1000 to 6000; the app's own note and short access while it ran, and one
        // under a tag of its own.
        val entry = reader {
            listOf(
                FakeApp(
                    "app", 10_007,
                    FakeTaggedEntry(
                        mic,
                        linkedMapOf(
                            null to FakeTag(listOf(Made(200, 8, 1_000, 5_000), Made(200, 1, 2_000, 100))),
                            "tag" to FakeTag(listOf(Made(200, 1, 3_000, -1))),
                        ),
                    ),
                ),
            )
        }.ask(RecordOp.MICROPHONE).entries.single()
        assertEquals("Android's one answer for the state", listOf(200 to RecordEntry.Access(3_000, -1)), entry.states)
        assertEquals(
            listOf(
                RecordEntry.Part(200, 1, 0, RecordEntry.Access(2_000, 100)), RecordEntry.Part(200, 8, 0, RecordEntry.Access(1_000, 5_000)),
                RecordEntry.Part(200, 1, 1, RecordEntry.Access(3_000, -1)),
            ),
            entry.parts,
        )
        assertTrue("the tag's name is never said", "tag" !in OpsFormat.entry(entry, "app"))
    }

    @Test
    fun anAnswerToAnotherQuestionFailsTheReading() {
        val answer = reader { listOf(FakeApp("app", 1, FakeEntry("android:fine_location"))) }.ask(RecordOp.MICROPHONE)
        assertEquals("failed", answer.result)
        assertTrue(answer.entries.isEmpty())
        assertEquals("a null answer holds no entry", 0, reader { null }.ask(RecordOp.MICROPHONE).entries.size)
    }

    private fun entry(app: String, running: Boolean, vararg states: Triple<Int, Long, Long>) = RecordEntry(
        app = app, uid = 1, op = RecordOp.MICROPHONE, mode = 0, running = running, foreground = null, background = null,
        states = states.map { it.first to RecordEntry.Access(it.second, it.third) },
    )

    @Test
    fun theTimelineHoldsOnlyWhatChanged() {
        val timeline = OpsTimeline { it.app }
        val op = RecordOp.MICROPHONE
        val first = timeline.read(1_000, op, listOf(entry("a", true, Triple(200, 900, 100)), entry("b", false, Triple(200, 5, 5))))
        assertEquals(2, first.size)
        assertTrue(first[0], first[0].startsWith("sensor-ops-change at=1000 prev=- op=record_audio app=a "))
        assertTrue(
            "a running entry's growing duration is no change",
            timeline.read(1_500, op, listOf(entry("a", true, Triple(200, 900, 600)), entry("b", false, Triple(200, 5, 5)))).isEmpty(),
        )
        val split = timeline.read(2_000, op, listOf(entry("a", true, Triple(200, 900, 900), Triple(400, 1_800, 200)), entry("b", false, Triple(200, 5, 5))))
        assertTrue(split.single(), split.single().startsWith("sensor-ops-change at=2000 prev=1500 ") && "states=200:900:900,400:1800:200" in split.single())
        val ended = timeline.read(2_500, op, listOf(entry("a", false, Triple(200, 900, 900), Triple(400, 1_800, 400))))
        assertEquals(2, ended.size)
        assertTrue(ended[0], " running=false " in ended[0])
        assertEquals("sensor-ops-change at=2500 prev=2000 op=record_audio app=b gone=true", ended[1])
        assertTrue("each operation has its own readings", timeline.read(2_600, RecordOp.CAMERA, emptyList()).isEmpty())
        // The same answer for the state, another access behind it: a change.
        val hiding = entry("c", false, Triple(200, 5, 5))
        timeline.read(3_000, op, listOf(hiding))
        assertEquals(1, timeline.read(3_500, op, listOf(hiding.copy(parts = listOf(RecordEntry.Part(200, 8, 0, RecordEntry.Access(1, 9)))))).count { "app=c" in it })
    }

    @Test
    fun aPhonesOtherAppsStayUnnamedAndTheirOlderUseUnsaid() {
        val names = OpsNames(redact = true, named = setOf("com.example.calls"), since = 1_000)
        assertEquals("org.visadahyu.lab.sensorfixture", names.of(entry("org.visadahyu.lab.sensorfixture", false, Triple(200, 5, 5))))
        assertEquals("com.example.calls", names.of(entry("com.example.calls", false, Triple(200, 5, 5))))
        assertEquals("other1", names.of(entry("com.example.one", false, Triple(200, 1_000, 5))))
        assertEquals("other2", names.of(entry("com.example.two", true, Triple(200, 5, 5))))
        assertEquals("other1", names.of(entry("com.example.one", true, Triple(200, 1_000, 5))))
        assertNull("a use from before the run is not said", names.of(entry("com.example.three", false, Triple(200, 999, 5))))
        assertNull(names.of(entry("com.example.three", false)))
        assertTrue(" uid=- " in OpsFormat.entry(entry("com.example.one", false), "other1"))
        assertEquals("com.example.three", OpsNames(redact = false, named = emptySet(), since = 1_000).of(entry("com.example.three", false)))
    }

    @Test
    fun theDumpsArgumentsNameOperationsAndALabel() {
        assertEquals(RecordOp.entries.toList(), RecordOp.asked(listOf("sensor-ops-read")))
        assertEquals(listOf(RecordOp.CAMERA, RecordOp.CLIPBOARD), RecordOp.asked(listOf("op=read_clipboard,camera")))
        assertTrue("an operation outside the list is not asked", RecordOp.asked(listOf("op=fine_location")).isEmpty())
        assertEquals("clip-read-front", OpsFormat.label(listOf("label=clip-read-front")))
        assertEquals("-", OpsFormat.label(listOf("label=two words")))
        assertEquals(RecordOp.CAMERA, RecordOp.of(SensorLog.Kind.CAMERA))
    }
}
