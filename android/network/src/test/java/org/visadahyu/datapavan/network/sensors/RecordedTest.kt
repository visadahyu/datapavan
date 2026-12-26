package org.visadahyu.datapavan.network.sensors

import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.sensors.RecordPhone.Hazard
import org.visadahyu.datapavan.network.sensors.Recorded.Answer

/** The rule that names a use's app from Android's record (ADR 0060, decision 4), alone: made-up phones, and each case the audit found. */
class RecordedTest {
    /** One use, whose it was, and what is told of it. */
    private class Use(val app: String, val kind: SensorKind, val open: Long, val naming: Naming) {
        var end: Long? = null

        /** The name given while it ran, or by its opening alone. */
        var early: Recorded? = null
    }

    /** The log's part, by the product's own [Namings]: it tells of what opens and closes, reads as it is asked to, and wakes when it is due. */
    private class Log(private val sdk: Int, private val asked: MutableList<Long>) : RecordPhone.Told {
        lateinit var phone: RecordPhone
        val uses = LinkedHashMap<Int, Use>()
        val silenced = HashMap<Int, Boolean>()
        val namings = Namings(sdk, user = 0)

        private fun moment(at: Long) = Moment(phone.wall(at), at, interactive = true, locked = false, mode = 0)

        private fun at(at: Long, what: () -> Unit = {}) {
            namings.settle(moment(at))
            for (use in uses.values) if (use.early == null && !use.naming.told) use.early = use.naming.now
            what()
            for (ask in namings.asks()) (at + phone.took()).also { asked += at }.let { then ->
                phone.later(then) { at(then) { namings.answered(ask, phone.read(then), then) } }
            }
            namings.next()?.let { phone.later(maxOf(it, at + 1)) { at(maxOf(it, at + 1)) } }
        }

        private fun opens(n: Int, app: String, kind: SensorKind, source: Int?, silent: Boolean, at: Long) {
            uses[n] = Use(app, kind, at, namings.began(kind, source, n.toLong(), moment(at), silent))
        }

        private fun ends(n: Int, at: Long) {
            val use = uses.getValue(n)
            use.end = at
            namings.ended(use.naming, at)
        }

        override fun listed(at: Long, recordings: Map<Int, RecordPhone.Listed>) = at(at) {
            for ((n, use) in uses) if (use.end == null && use.kind == SensorKind.MICROPHONE && n !in recordings) ends(n, at)
            for ((n, one) in recordings) {
                val use = uses[n]
                if (use == null) opens(n, one.app, SensorKind.MICROPHONE, one.source, one.silenced, at) else if (silenced[n] != one.silenced) namings.silence(use.naming, at, one.silenced)
                silenced[n] = one.silenced
            }
        }

        override fun camera(at: Long, use: Int, app: String, inUse: Boolean) = at(at) { if (inUse) opens(use, app, SensorKind.CAMERA, null, false, at) else ends(use, at) }
    }

    private fun phone(sdk: Int, vararg hazards: Hazard, random: Random = Random(1), asked: MutableList<Long> = mutableListOf(), steps: RecordPhone.() -> Unit): Map<Int, Use> {
        val log = Log(sdk, asked)
        val phone = RecordPhone(random, sdk, hazards.toSet(), log)
        log.phone = phone
        phone.steps()
        phone.run()
        return log.uses
    }

    private class Count {
        var uses = 0
        val right = HashMap<Answer, Int>()
        val wrong = HashMap<Answer, Int>()
        var wrongEarly = 0
        var example: String? = null
        override fun toString() = "$uses uses; " + Answer.entries.joinToString("; ") { "$it ${right[it] ?: 0}" + (wrong[it]?.let { n -> "/WRONG $n" } ?: "") } + "; wrong while it ran $wrongEarly" + example?.let { "\n  $it" }.orEmpty()
    }

    private fun count(sdk: Int, phones: Int, hazards: Set<Hazard>, seed: Long = 7): Count {
        val count = Count()
        for (i in 0 until phones) {
            val uses = phone(sdk, *hazards.toTypedArray(), random = Random(seed * 1_000_003 + i)) { script() }
            for (use in uses.values) {
                assertTrue("told", use.naming.told)
                val told = checkNotNull(use.naming.now)
                assertEquals("with no call, what is kept is what is told", told, use.naming.kept)
                count.uses++
                // "Beside" says that the app used it then, not that this use is its own.
                val right = when (told.answer) {
                    Answer.BESIDE -> uses.values.any { it.app in told.apps && it.kind == use.kind && it.open <= use.end!! + Naming.LATE_MS && it.end!! >= use.open - Naming.LATE_MS }
                    Answer.ONE, Answer.SEVERAL -> use.app in told.apps
                    else -> true
                }
                (if (right) count.right else count.wrong).merge(told.answer, 1, Int::plus)
                if (!right && count.example == null) count.example = "phone $i: $told of ${uses.values.map { "${it.app} ${it.kind} ${it.open}..${it.end}" + if (it === use) " <" else "" }}"
                if (use.early?.answer == Answer.ONE && use.early?.apps != listOf(use.app)) count.wrongEarly++
                if (use.early?.answer == Answer.ONE) assertEquals("a name that stands stays", use.early, told)
                assertTrue("another user's app is never listed", Hazard.OTHER_USER !in hazards || "C" !in told.apps)
            }
        }
        return count
    }

    private val microphone = listOf(
        setOf(Hazard.FRONT), setOf(Hazard.FRONT, Hazard.BUSY), setOf(Hazard.FRONT, Hazard.STATE), setOf(Hazard.FRONT, Hazard.ACCESSIBILITY, Hazard.STATE),
        setOf(Hazard.FRONT, Hazard.OTHER_USER, Hazard.STATE), setOf(Hazard.FRONT, Hazard.SYSTEM), setOf(Hazard.FRONT, Hazard.SYSTEM, Hazard.STATE),
        setOf(Hazard.FRONT, Hazard.DOWNLINK), setOf(Hazard.FRONT, Hazard.NOTED), setOf(Hazard.FRONT, Hazard.NOTED, Hazard.SYSTEM), setOf(Hazard.FRONT, Hazard.CLOCK),
        setOf(Hazard.FRONT, Hazard.CLOCK_BEFORE), setOf(Hazard.FRONT, Hazard.CLOCK_BEFORE, Hazard.SYSTEM),
        setOf(Hazard.FRONT, Hazard.BUSY, Hazard.STATE, Hazard.ACCESSIBILITY, Hazard.SYSTEM, Hazard.DOWNLINK, Hazard.NOTED, Hazard.CLOCK),
    )
    private val cameras = listOf(
        setOf(Hazard.CAMERA), setOf(Hazard.CAMERA, Hazard.IDLE), setOf(Hazard.CAMERA, Hazard.IDLE, Hazard.BUSY), setOf(Hazard.CAMERA, Hazard.IDLE, Hazard.STATE),
        setOf(Hazard.CAMERA, Hazard.IDLE, Hazard.OTHER_USER), setOf(Hazard.CAMERA, Hazard.IDLE, Hazard.NATIVE), setOf(Hazard.CAMERA, Hazard.IDLE, Hazard.NOTED),
        setOf(Hazard.CAMERA, Hazard.IDLE, Hazard.CLOCK), setOf(Hazard.CAMERA, Hazard.IDLE, Hazard.CLOCK_BEFORE),
        setOf(Hazard.CAMERA, Hazard.IDLE, Hazard.BUSY, Hazard.STATE, Hazard.NATIVE, Hazard.NOTED, Hazard.CLOCK),
    )

    /** The figures of a run by hand, with BH3_TABLE=PHONES in the environment: nothing here is a phone's share. */
    @Test
    fun table() {
        val phones = System.getenv("BH3_TABLE")?.toInt() ?: return
        for (sdk in listOf(29, 30, 34, 36)) for (hazards in microphone + cameras) println("$sdk $hazards: ${count(sdk, phones, hazards)}")
    }

    /**
     * No app is named that the use was not of, over made-up phones of each kind of hazard. Two are left with a few: a clock set back, before anything
     * else, to within a second of an old use beside a recording of Android's own; and all hazards at once.
     */
    @Test
    fun noWrongAppIsNamed() {
        for (sdk in listOf(29, 30, 34, 36)) for (hazards in microphone + cameras) {
            val got = count(sdk, 400, hazards)
            val most = if (hazards.containsAll(setOf(Hazard.CLOCK_BEFORE, Hazard.SYSTEM)) || hazards.size > 5) got.uses / 100 else 0
            assertTrue("$sdk $hazards: $got", (got.wrong[Answer.ONE] ?: 0) <= most && got.wrongEarly <= most)
            assertTrue("$sdk $hazards: $got", (got.wrong[Answer.BESIDE] ?: 0) <= most)
            // Beside one of Android's own it is told as apps that the record has at about that time, and its words say no more; and an app that
            // opens a second camera has the first one's entry alone.
            if (Hazard.SYSTEM !in hazards && Hazard.NATIVE !in hazards && hazards.size <= 5) assertTrue("$sdk $hazards: $got", (got.wrong[Answer.SEVERAL] ?: 0) <= got.uses / 200)
            assertTrue("$sdk $hazards names some: $got", (got.right[Answer.ONE] ?: 0) > got.uses / 10)
        }
    }

    private fun Map<Int, Use>.told(n: Int) = checkNotNull(getValue(n).naming.now).let { "${it.answer} ${it.apps.joinToString(" ")}".trim() }

    private val every = listOf(29, 30, 31, 34, 35, 36, 37)
    private val sounding = every.filter { it >= Naming.SOUND_ONLY }

    /** ADR 0060, decision 7: a silenced recording beside another app's; and a silence that begins, and one that ends, within a recording. */
    @Test
    fun aSilencedRecordingIsNotNamedByTheOthersEntry() {
        for (sdk in sounding) {
            val uses = phone(sdk) {
                record(1_000, 1, "A", length = 60_000)
                record(20_000, 2, "B", length = 10_000)
            }
            assertEquals("$sdk: silenced in its middle", "ONE A", uses.told(1))
            // As it ends the other has its sound back, in the same moment: the record has both.
            assertEquals("$sdk: what silenced it", "SEVERAL A B", uses.told(2))
            // Silent from its beginning, since the app at the front has the sound; and once that ends it has it.
            val silent = phone(sdk) {
                front(500, "B")
                record(1_000, 1, "B", length = 60_000)
                record(20_000, 2, "A", length = 10_000)
                record(50_000, 3, "A", length = 30_000)
            }
            assertEquals("$sdk", "SILENT", silent.told(2))
            assertEquals("$sdk: sound comes back", "ONE A", silent.told(3))
        }
    }

    /** An app that closes one recording of two still uses the microphone, and is not ruled out; another app's short use is not taken for it. */
    @Test
    fun anAppsTwoRecordingsAtOnce() {
        for (sdk in every) {
            val alone = phone(sdk) {
                record(1_000, 1, "A", length = 60_000)
                record(20_000, 2, "A", length = 10_000)
            }
            assertEquals("$sdk", "ONE A", alone.told(1))
            assertEquals("$sdk: the record does not say which of the two is whose", "BESIDE A", alone.told(2))
            val beside = phone(sdk, Hazard.ACCESSIBILITY) {
                record(1_000, 1, "A", length = 60_000)
                record(20_000, 2, "A", length = 10_000)
                record(28_500, 3, "C", length = 1_400)
            }
            assertEquals("$sdk", "ONE A", beside.told(1))
            assertTrue("$sdk: ${beside.told(2)}", beside.told(2) == "BESIDE A" || beside.told(2) == "SEVERAL A C")
        }
    }

    /** From Android 12 a camera's entry follows its stream: held open and idle at its end, or never streaming, it is not the other's. */
    @Test
    fun aCameraThatDoesNotStreamIsNotTheOthers() {
        for (sdk in sounding) {
            val idle = phone(sdk) {
                camera(1_000, 1, "A", "0", 20_000, listOf(1_300L to 5_000L))
                camera(8_000, 2, "B", "1", 30_000, listOf(8_300L to 38_000L))
            }
            assertEquals("$sdk", "ONE A", idle.told(1))
            assertEquals("$sdk", "BESIDE B", idle.told(2))
            // Not named a second after its opening, having streamed for a moment later alone.
            val late = phone(sdk) {
                camera(1_000, 1, "A", "0", 20_000, listOf(4_000L to 5_000L))
                camera(8_000, 2, "B", "1", 30_000, listOf(8_300L to 38_000L))
            }
            assertTrue("$sdk: ${late.told(1)}", late.told(1) == "SEVERAL A B")
            val never = phone(sdk) {
                camera(1_000, 1, "A", "0", 20_000, emptyList())
                camera(8_000, 2, "B", "1", 30_000, listOf(8_300L to 38_000L))
            }
            assertEquals("$sdk: cut before its stream, the other's alone is in the record", "BESIDE B", never.told(1))
            val alone = phone(sdk) { camera(1_000, 1, "A", "0", 20_000, emptyList()) }
            assertEquals("$sdk", "UNSETTLED", alone.told(1))
        }
        for (sdk in listOf(29, 30)) assertEquals("ONE A", phone(sdk) { camera(1_000, 1, "A", "0", 20_000, emptyList()) }.told(1))
        for (sdk in every) assertEquals(
            "$sdk: a part of Android's own has no entry, and the app that used one before is none of it", "UNSETTLED",
            phone(sdk) {
                camera(1_000, 1, "A", "0", 5_000, listOf(1_300L to 6_000L))
                camera(6_300, 2, RecordPhone.NATIVE, "0", 5_000, emptyList())
            }.told(2),
        )
    }

    /** Two recordings begun within a tenth of a second: neither is the other's alone. */
    @Test
    fun twoBegunAtOnce() {
        for (sdk in every) {
            val uses = phone(sdk, Hazard.ACCESSIBILITY) {
                record(1_000, 1, "A", length = 10_000)
                record(1_100, 2, "C", length = 20_000)
            }
            assertTrue("$sdk: ${uses.told(1)}", uses.told(1) in listOf("SEVERAL A C", "BESIDE A"))
            assertTrue("$sdk: ${uses.told(2)}", uses.told(2) in listOf("SEVERAL A C", "BESIDE C"))
        }
    }

    /** An app that came to use the microphone only later did not open the recording, though it still runs as that ends. */
    @Test
    fun whoCameLaterDidNotOpenIt() {
        for (sdk in every.filter { it >= 30 }) {
            val uses = phone(sdk, Hazard.ACCESSIBILITY) {
                // Android's own recording, of which the record has nothing, keeps the opening from naming.
                record(1_000, 1, "SYS", length = 40_000)
                record(10_000, 2, "A", length = 10_000)
                record(15_000, 3, "C", length = 20_000)
            }
            assertEquals("$sdk", "BESIDE A", uses.told(2))
        }
    }

    /** One that another took the sound from, until its end: it goes by its last stretch with sound, not by who had it as it ended. */
    @Test
    fun aRecordingSilencedToItsEndGoesByItsLastSound() {
        for (sdk in sounding) {
            val uses = phone(sdk) {
                record(1_000, 1, "SYS", length = 60_000)
                record(10_000, 2, "A", length = 20_000)
                record(20_000, 3, "B", length = 20_000)
            }
            assertEquals("$sdk", "BESIDE A", uses.told(2))
        }
    }

    /** What an app says of itself is a moment, not a use: it names nobody, and Android's own recording beside it is not that app's. */
    @Test
    fun anAppsOwnWordNamesNobody() {
        for (sdk in every) assertEquals(
            "$sdk", "UNSETTLED",
            phone(sdk) {
                camera(1_000, 1, RecordPhone.NATIVE, "0", 10_000, emptyList())
                noted(10_800, "A")
                noted(1_005, "A")
            }.told(1),
        )
    }

    /** From Android 12 a recording of the downlink alone is under another operation, while the log sees it as any other. */
    @Test
    fun theDownlinksRecordingIsNotSettled() {
        for (sdk in sounding) {
            val asked = ArrayList<Long>()
            assertEquals("$sdk", "UNSETTLED", phone(sdk, asked = asked) { record(1_000, 1, "A", Naming.VOICE_DOWNLINK, 10_000) }.told(1))
            assertEquals("$sdk: unread", emptyList<Long>(), asked)
            // Nor is it told beside the app whose own recording the record has.
            val beside = phone(sdk) {
                record(1_000, 1, "A", Naming.VOICE_DOWNLINK, 10_000)
                record(3_000, 2, "B", length = 20_000)
            }
            assertEquals("$sdk", "UNSETTLED", beside.told(1))
        }
        for (sdk in listOf(29, 30)) assertEquals("$sdk", "ONE A", phone(sdk) { record(1_000, 1, "A", Naming.VOICE_DOWNLINK, 10_000) }.told(1))
    }

    /** A clock set while the use runs moves the record's times against its own; one set before leaves an old access with a time of now. */
    @Test
    fun aClockThatIsSetNamesNobodyFalsely() {
        for (sdk in every) for (by in listOf(-3_600_000L, -30_000L, 30_000L, 3_600_000L)) {
            val during = phone(sdk) {
                camera(1_000, 1, "A", "0", 20_000, listOf(3_000L to 21_000L))
                clock(2_500, by)
            }
            assertEquals("$sdk, $by", "UNSETTLED", during.told(1))
            val named = phone(sdk) {
                record(1_000, 1, "A", length = 20_000)
                clock(10_000, by)
            }
            assertEquals("$sdk, $by: a name given before that stands", "ONE A", named.told(1))
        }
        for (sdk in every) assertEquals(
            "$sdk: an hour ahead as B used it, set back since, and then a camera of Android's own", "UNSETTLED",
            phone(sdk, Hazard.CAMERA) {
                clock(100, 3_600_000)
                camera(200, 1, "B", "0", 3_000, listOf(500L to 3_200L))
                clock(5_000, -3_600_000)
                camera(8_000, 2, RecordPhone.NATIVE, "0", 9_000, emptyList())
            }.told(2),
        )
    }

    /** An app of another of the phone's users counts as possible and is never listed, not even as "several". */
    @Test
    fun anotherUsersAppIsNeverToldOf() {
        for (sdk in every) {
            assertEquals("$sdk", "UNSETTLED", phone(sdk, Hazard.OTHER_USER) { record(1_000, 1, "C", length = 20_000) }.told(1))
            val both = phone(sdk, Hazard.OTHER_USER, Hazard.ACCESSIBILITY) {
                record(1_000, 1, "C", length = 20_000)
                record(1_200, 2, "A", length = 19_900)
            }
            assertEquals("$sdk", "UNSETTLED", both.told(1))
            assertEquals("$sdk", "UNSETTLED", both.told(2))
        }
    }

    /** The pieces of one use together, in whatever order they are put. */
    @Test
    fun theAnswersOfAUsesPiecesTogether() {
        fun one(app: String) = Recorded(Answer.ONE, listOf(app))
        fun beside(app: String) = Recorded(Answer.BESIDE, listOf(app))
        val (silent, unsettled) = Recorded.SILENT to Recorded.UNSETTLED
        val part = Recorded(Answer.PART, listOf("a"))
        val several = Recorded(Answer.SEVERAL, listOf("a", "b"))
        for ((all, told) in listOf(
            listOf(one("a"), one("a")) to one("a"), listOf(one("a"), silent) to part, listOf(one("a"), unsettled, one("a")) to part, listOf(one("a"), beside("a")) to part,
            listOf(one("a"), one("b")) to several, listOf(one("a"), beside("b")) to several, listOf(several, unsettled) to several, listOf(several, one("a")) to several,
            listOf(beside("a"), beside("a"), unsettled) to beside("a"), listOf(beside("a"), silent) to beside("a"), listOf(silent, silent) to silent, listOf(silent, unsettled) to unsettled,
        )) {
            for (order in listOf(all, all.reversed(), all.drop(1) + all.first())) assertEquals("$order", told, order.reduce(Recorded::and))
            assertEquals(told, Answers().also { all.forEach(it::add) }.whole)
        }
        assertEquals("read for none", null, Answers().also { it.add(null as Recorded?) }.whole)
        assertEquals("not read for one", part, Answers().also { it.add(null as Recorded?) }.also { it.add(one("a")) }.whole)
    }

    /** An app that begins and ends recordings in a loop: no more than twenty readings a minute are for such, and a long one keeps its name. */
    @Test
    fun aLoopOfShortRecordingsAsksWithinItsBound() {
        for (sdk in every) {
            val asked = ArrayList<Long>()
            val uses = phone(sdk, asked = asked) {
                for (i in 0 until 100) record(1_000L + i * 1_000, i + 10, "B", length = 300)
                record(30_500, 1, "A", Naming.VOICE_DOWNLINK + 1, 60_000)
            }
            assertTrue("$sdk: ${asked.size}", asked.size in 20..45)
            for (at in asked) assertTrue("$sdk: ${asked.count { it in at..at + 59_999 }}", asked.count { it in at..at + 59_999 } <= Namings.A_MINUTE + 2)
            assertEquals("$sdk", "A", uses.getValue(1).app)
            assertTrue("$sdk: ${uses.told(1)}", "A" in uses.told(1))
            assertEquals("$sdk: one that was not read", "UNSETTLED", uses.told(60))
        }
    }

    /** A long recording whose opening came as the minute's readings were used up is read once it ran ten seconds, and that stands for its opening. */
    @Test
    fun aLongOneWhoseOpeningWasNotReadIsReadLater() {
        for (sdk in every) {
            val asked = ArrayList<Long>()
            val uses = phone(sdk, asked = asked) {
                for (i in 0 until 25) record(1_000L + i * 1_000, i + 10, "B", length = 300)
                record(30_000, 1, "A", length = 40_000)
            }
            assertEquals("$sdk: the short ones used them up; named by this one, it needs none at its end", listOf(40L), asked.filter { it > 29_000 }.map { it / 1_000 })
            assertEquals("$sdk", "ONE A", uses.told(1))
        }
    }
}
