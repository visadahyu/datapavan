package org.visadahyu.datapavan.verifier

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.audit.AttestationChain
import org.visadahyu.datapavan.audit.IntegrityFailure
import org.visadahyu.datapavan.qr.QrModules
import org.visadahyu.datapavan.qr.QrPixels
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.time.LocalDate
import java.util.Base64
import java.util.Random

/** What the isolated process and the app say to each other in a check from a second phone, and the whole way of an answer but for Android's part of it. */
class SecondPhoneTest {
    private val facts = CheckResult.Facts(
        edition = AnswerEdition.PLAY, chip = true, deviceLocked = true, verifiedBoot = 1, bootKey = "aa".repeat(32), bootHash = "0b".repeat(32), osVersion = 160_000,
        osPatchLevel = 202_612, vendorPatchLevel = 202_611, bootPatchLevel = 202_610, model = CheckResult.Model("Google", "Pixel 9 Pro\u00e9"),
        withdrawnKeysOf = LocalDate.of(2026, 12, 30), test = false,
    )

    private fun code(modules: QrModules) = modules.pixels(3).let { (pixels, side) -> requireNotNull(QrPixels.read(pixels, side, side)) }

    @Test
    fun `an answer goes the whole way from the key to the result`() {
        val google = MadeCertificates.root()
        val phone = MadeCertificates.remotePhone(google)
        val asked = Asked(MadeStatements.QUESTION) { 0 }
        // The question's code, as the checked phone reads it.
        val question = requireNotNull(Question.read(code(DrawnCodes.of(asked.question)).text))
        val keys = FakeKeys { _, _, _ -> phone.attest(MadeStatements.of("basic")) }
        val answered = Answering(keys, AnswerEdition.BASIC, 36) { IntegrityFailure.FAILED }.forNowOnly(question) as Answered.Answer
        // The answer's codes, as the verifying phone reads them, in another order.
        val gathering = AnswerCodes.Gathering()
        val codes = requireNotNull(DrawnCodes.of(answered.bytes, DrawnCodes.Size.LARGE))
        val reads = codes.reversed().map { PictureRead.decode(PictureRead.encode(SecondPhoneService.gathered(gathering, code(it)))) as PictureRead.Code }
        assertEquals((1..codes.size).map { PictureRead.Code(AnswerCodes.Read.NEW, it, codes.size) }, reads)
        assertEquals(listOf(true), reads.map { it.isWhole }.filter { it })
        val pem = "-----BEGIN CERTIFICATE-----\n${Base64.getMimeEncoder().encodeToString(google.certificate.encoded)}\n-----END CERTIFICATE-----\n"
        fun lists(roots: String) = PhoneLists(
            AttestationChain.Files(roots.toByteArray(), "# none\n".toByteArray(), "retrieved: 2026-12-30T00:00:00Z\n".toByteArray()),
            File("../../data/app-signers/apps.tsv").readBytes(), File("../../data/app-signers/signers.tsv").readBytes(),
        )
        fun result(lists: PhoneLists) = asked.take {
            val record = SecondPhoneService.checked(
                requireNotNull(gathering.answer()), it.digits, lists, MadeCertificates.TODAY.time, false, EngineStandIn::readAnswer, MadeStatements::parse,
            )
            requireNotNull(ResultRecord.decode(record, testAnswersCount = false))
        }
        // A phone that cannot read its own list says so, and the question stays open.
        assertEquals(CheckResult.NotMade(WhyNot.FAILED_HERE), result(lists("no certificate")))
        val result = result(lists(pem)) as CheckResult.Facts
        assertEquals(AnswerEdition.BASIC to CheckResult.Model("Google", "Pixel 9 Pro"), result.edition to result.model)
        assertEquals(LocalDate.of(2026, 12, 30), result.withdrawnKeysOf)
        assertEquals(CheckResult.NotMade(WhyNot.ANSWERED_ALREADY), result(lists(pem)))
    }

    /** The readers' processes as the app sees them: [reads] for the pictures in turn, null for one that ends the process; then [answer]; then [record]. */
    private inner class Processes(private val reads: List<PictureRead?>, private val answer: ByteArray?, private val record: () -> ByteArray?) {
        val began = mutableListOf<String>()
        val ended = mutableListOf<String>()

        /** What each check was told of lasting keys: whether the app remembers phones at all, and the key that it remembers. */
        val asked = mutableListOf<Pair<Boolean, LastingKey?>>()
        private var next = 0

        fun reading(asked: Asked, testAnswersCount: Boolean = false, lists: () -> PhoneLists = { PhoneLists(AttestationChain.Files(ByteArray(1), ByteArray(2), null), ByteArray(3), ByteArray(4)) }) =
            AnswerReading(asked, ::process, lists, { testAnswersCount }, { 7 }, memory(Held.Phones(emptyList())))

        fun AnswerReading.addAll() = reads.map { add { reader -> reader.addPicture(null) } }

        private fun process(instance: String) = object : ReaderProcess {
            private val name = "$instance ${began.size}".also(began::add)
            private val reader = object : ISecondPhone.Default() {
                override fun addPicture(picture: android.os.ParcelFileDescriptor?): IntArray {
                    assertEquals(AnswerReading.PICTURES, instance)
                    return PictureRead.encode(reads[next++] ?: throw ReaderStopped("ended"))
                }

                override fun answer(): ByteArray? = this@Processes.answer.also { assertEquals(AnswerReading.PICTURES, instance) }

                override fun check(
                    answer: ByteArray?, digits: String?, roots: ByteArray?, withdrawn: ByteArray?, source: ByteArray?, apps: ByteArray?, signers: ByteArray?, now: Long, testAnswersCount: Boolean,
                    recognises: Boolean, known: ByteArray?,
                ): ByteArray? {
                    asked += recognises to known?.let(RecordParts::decodeKey)
                    assertEquals(AnswerReading.CHECK, instance)
                    assertEquals(listOf(1, 2, null, 3, 4), listOf(roots, withdrawn, source, apps, signers).map { it?.size })
                    assertEquals(MadeStatements.QUESTION.digits to 7L, digits to now)
                    return record()
                }
            }

            override fun <T> call(work: (ISecondPhone) -> T): T = work(reader)
            override fun close() {
                ended += name
            }
        }
    }

    private fun asked() = Asked(MadeStatements.QUESTION) { 0 }

    @Test
    fun `pictures and the check are read in two processes, and both end`() {
        val read = PictureRead.Code(AnswerCodes.Read.NEW, 1, 1)
        val processes = Processes(listOf(read), byteArrayOf(1)) { ResultRecord.encode(facts) }
        processes.reading(asked()).use { reading ->
            assertEquals(listOf(read), with(processes) { reading.addAll() })
            assertEquals(facts, reading.result())
            assertEquals(listOf("check 1"), processes.ended)
            assertEquals(CheckResult.NotMade(WhyNot.ANSWERED_ALREADY), reading.result())
        }
        assertEquals(listOf("pictures 0", "check 1"), processes.began)
        assertEquals(listOf("check 1", "pictures 0"), processes.ended)
    }

    @Test
    fun `a picture that ends its reader costs the codes and not the way`() {
        val read = PictureRead.Code(AnswerCodes.Read.NEW, 1, 2)
        val slow = PictureRead.Failed(PictureFailure.TOO_SLOW)
        val processes = Processes(listOf(read, null, slow, PictureRead.Failed(PictureFailure.NO_CODE), read), null) { null }
        val reading = processes.reading(asked())
        assertEquals(listOf(read, PictureRead.Failed(PictureFailure.STOPPED), slow, PictureRead.Failed(PictureFailure.NO_CODE), read), with(processes) { reading.addAll() })
        // A picture without a code ends nothing.
        assertEquals(listOf("pictures 0", "pictures 1", "pictures 2"), processes.began)
        assertEquals(listOf("pictures 0", "pictures 1"), processes.ended)
        assertEquals(listOf(PictureFailure.TOO_SLOW, PictureFailure.STOPPED), PictureFailure.entries.filter { it.losesCodes })
    }

    private class Memory(val name: String) : FrameMemory {
        override val room = 0
        override fun write(rows: ByteBuffer) = Unit
        override fun giveTo(process: ISecondPhone) = process.keep(name.toByteArray()).let { }
        override fun wipe() = Unit
    }

    /** Each process is given the memory of the frames once, before the first of them, and a new one again. */
    @Test
    fun `a frame is read in the process that has its memory`() {
        val events = mutableListOf<String>()
        var process = 0
        var ends = false
        val reading = AnswerReading(
            asked(),
            {
                val number = process++
                object : ReaderProcess {
                    override fun <T> call(work: (ISecondPhone) -> T): T = work(object : ISecondPhone.Default() {
                        // The memory's stand-in: no test can make Android's own.
                        override fun keep(kept: ByteArray): IntArray = intArrayOf().also { events += "$number has ${String(kept)}" }
                        override fun addFrame(width: Int, height: Int, stride: Int): IntArray {
                            events += "$number reads $width $height $stride"
                            if (ends) throw ReaderStopped("ended")
                            return PictureRead.encode(PictureRead.Failed(PictureFailure.TOO_SMALL))
                        }
                    })
                    override fun close() {
                        events += "$number ends"
                    }
                }
            },
            { throw AssertionError("no check was to be made") }, { false }, { 7 }, memory(Held.Phones(emptyList())),
        )
        val (first, second) = Memory("first") to Memory("second")
        fun read(memory: Memory) = reading.frame(Frame(memory, 4, 3, 5))
        assertEquals(PictureRead.Failed(PictureFailure.TOO_SMALL), read(first))
        read(first)
        read(second)
        ends = true
        assertEquals(PictureRead.Failed(PictureFailure.STOPPED), read(second))
        ends = false
        read(second)
        assertEquals(
            listOf("0 has first", "0 reads 4 3 5", "0 reads 4 3 5", "0 has second", "0 reads 4 3 5", "0 reads 4 3 5", "0 ends", "1 has second", "1 reads 4 3 5"), events,
        )
    }

    /** What the process does with a frame: bounds first, whatever the app says of it, and then as with a picture. */
    @Test
    fun `a frame is held to its memory, and its code is one of the answer's`() {
        val random = Random(5)
        val codes = requireNotNull(DrawnCodes.of(ByteArray(900).also(random::nextBytes), DrawnCodes.Size.MEDIUM))
        val gathering = AnswerCodes.Gathering()
        fun read(frame: MadeFrame, memory: ByteBuffer? = ByteBuffer.wrap(frame.brightness)) = SecondPhoneService.inFrame(gathering, memory, frame.width, frame.height, frame.stride)
        assertEquals(PictureRead.Code(AnswerCodes.Read.NEW, 1, 2), read(frameOf(codes[0])))
        assertEquals(PictureRead.Code(AnswerCodes.Read.KNOWN, 1, 2), read(frameOf(codes[0])))
        // Memory that is longer than the frame, and whose place somebody moved.
        val last = frameOf(codes[1])
        assertEquals(PictureRead.Code(AnswerCodes.Read.NEW, 2, 2), read(last, ByteBuffer.wrap(last.brightness + ByteArray(50)).apply { position(40) }))
        assertEquals(PictureRead.Code(AnswerCodes.Read.NOT_OURS, 2, 2), read(frameOf(QrModules.text(MadeStatements.QUESTION.digits), 12)))
        assertEquals(PictureRead.Failed(PictureFailure.NO_CODE), read(MadeFrame(ByteArray(100 * 100), 100, 100, 100)))
        val none = PictureRead.Failed(PictureFailure.NOT_A_PICTURE)
        assertEquals("before there is memory", none, read(last, null))
        assertEquals("longer than the memory", none, read(last, ByteBuffer.wrap(last.brightness.copyOf(last.brightness.size - 1))))
        for ((width, height, stride) in listOf(Triple(-1, 10, 10), Triple(10, 0, 10), Triple(10, 10, 5), Triple(1 shl 20, 1 shl 20, 1 shl 20))) {
            assertEquals("$width $height $stride", none, read(MadeFrame(ByteArray(200), width, height, stride)))
        }
    }

    private class MadeFrame(val brightness: ByteArray, val width: Int, val height: Int, val stride: Int)

    /** [code] filling a frame, as sharp as no camera gives it. */
    private fun frameOf(code: QrModules, scale: Int = 5): MadeFrame = code.pixels(scale).let { (pixels, side) ->
        MadeFrame(ByteArray(pixels.size) { if (pixels[it] == QrModules.DARK) 20 else -36 }, side, side, side)
    }

    /** What a process read goes to the next one as it was, whatever the app is told of it: the app holds it unread, and not past its bound. */
    @Test
    fun `the codes that were read go from one process to the next`() {
        val answer = ByteArray(1_500).also(Random(2)::nextBytes)
        val codes = requireNotNull(AnswerCodes.part(answer))
        val first = AnswerCodes.Gathering().apply { listOf(2, 0).forEach { add(codes[it]) } }
        var kept: () -> ByteArray? = { first.kept() }
        val next = AnswerCodes.Gathering()
        fun reading() = AnswerReading(
            asked(),
            {
                object : ReaderProcess {
                    override fun <T> call(work: (ISecondPhone) -> T): T = work(object : ISecondPhone.Default() {
                        override fun kept(): ByteArray? = kept()
                        override fun keep(kept: ByteArray): IntArray = PictureRead.encode(PictureRead.Code(next.keep(kept), next.read, next.count))
                    })
                    override fun close() = Unit
                }
            },
            { throw AssertionError("no check was to be made") }, { false }, { 7 }, memory(Held.Phones(emptyList())),
        )
        assertEquals(PictureRead.Code(AnswerCodes.Read.NEW, 2, 3), reading().keep(reading().kept()))
        assertEquals(AnswerCodes.Read.NEW, next.add(codes[1]))
        assertArrayEquals(answer, next.answer())
        // A process that sends too much, nothing, or ends, has kept nothing.
        for (bad in listOf<() -> ByteArray?>({ ByteArray(AnswerCodes.KEPT_LONGEST + 1) }, { null }, { throw ReaderStopped("ended") })) {
            kept = bad
            assertEquals(0, reading().kept().size)
        }
        kept = { ByteArray(AnswerCodes.KEPT_LONGEST) }
        assertEquals(AnswerCodes.KEPT_LONGEST, reading().kept().size)
    }

    @Test
    fun `what is no result leaves the question open and never looks like one`() {
        val asked = asked()
        fun result(answer: ByteArray? = byteArrayOf(1), test: Boolean = false, lists: (() -> PhoneLists)? = null, record: () -> ByteArray?): WhyNot {
            val processes = Processes(emptyList(), answer, record)
            val reading = if (lists == null) processes.reading(asked, test) else processes.reading(asked, test, lists)
            return (reading.result() as CheckResult.NotMade).why
        }
        val unasked = { throw AssertionError("no check was to be made") }
        assertEquals("not every code was read", WhyNot.UNREADABLE, result(answer = null, record = unasked))
        assertEquals("longer than the codes hold", WhyNot.UNREADABLE, result(answer = ByteArray(AnswerCodes.LONGEST + 1), record = unasked))
        assertEquals(WhyNot.FAILED_HERE, result(lists = { throw IOException("data pack") }, record = unasked))
        assertEquals("the process ended", WhyNot.READER_STOPPED, result { throw ReaderStopped("ended") })
        assertEquals("the process sent nothing", WhyNot.READER_STOPPED, result { null })
        assertEquals("the process sent something else", WhyNot.READER_STOPPED, result { ByteArray(10) })
        assertEquals("a test phone, which nobody asked for", WhyNot.READER_STOPPED, result { ResultRecord.encode(facts.copy(test = true)) })
        assertEquals(facts, Processes(emptyList(), byteArrayOf(1)) { ResultRecord.encode(facts) }.reading(asked).result())
    }

    @Test
    fun `a code of anything else is not ours, and is not counted`() {
        val gathering = AnswerCodes.Gathering()
        for (other in listOf(QrModules.text("https://example.org"), QrModules.text(MadeStatements.QUESTION.digits), requireNotNull(QrModules.bytes(ByteArray(600), 20)))) {
            assertEquals(PictureRead.Code(AnswerCodes.Read.NOT_OURS, 0, 0), SecondPhoneService.gathered(gathering, code(other)))
        }
    }

    @Test
    fun `what became of a picture crosses as numbers, held to their bounds`() {
        val reads = AnswerCodes.Read.entries.map { PictureRead.Code(it, 2, 3) } + PictureFailure.entries.map { PictureRead.Failed(it) } + PictureRead.Code(AnswerCodes.Read.DO_NOT_FIT, 0, 0)
        for (read in reads) assertEquals(read, PictureRead.decode(PictureRead.encode(read)))
        val stopped = PictureRead.Failed(PictureFailure.STOPPED)
        for (numbers in listOf(
            null, intArrayOf(), intArrayOf(0), intArrayOf(0, 0, 1), intArrayOf(0, 0, 1, 1, 1), intArrayOf(0, 99, 1, 1), intArrayOf(0, -1, 1, 1), intArrayOf(0, 0, 2, 1),
            intArrayOf(0, 0, -1, 1), intArrayOf(0, 0, 1, 9), intArrayOf(1, 99), intArrayOf(1, -1), intArrayOf(2, 0), intArrayOf(1, 0, 0),
        )) assertEquals(numbers?.joinToString(), stopped, PictureRead.decode(numbers))
        assertEquals(false, PictureRead.Code(AnswerCodes.Read.NOT_OURS, 0, 0).isWhole)
    }

    @Test
    fun `a result crosses whole`() {
        val untold = facts.copy(
            edition = AnswerEdition.ADVANCED, chip = false, deviceLocked = false, verifiedBoot = 2, bootKey = "", bootHash = null, osVersion = null, osPatchLevel = null,
            vendorPatchLevel = null, bootPatchLevel = null, model = null, withdrawnKeysOf = null,
        )
        val lasting = Way.entries.map { LastingKey(it, MadeStatements.hex(MadeCertificates.newKeys().public.encoded), listOf("1", "-7f", "a0"), test = false) }
        val tied = (lasting.map { CheckResult.Tied.New(it) } + CheckResult.Tied.Known).map { untold.copy(tied = it) }
        val results = listOf(facts, untold) + tied + WhyNot.entries.map { CheckResult.NotMade(it, format = if (it == WhyNot.OTHER_FORMAT) 2 else null) } +
            CheckResult.NotMade(WhyNot.OTHER_ROOT, LocalDate.of(2026, 12, 30))
        for (result in results) assertEquals(result, ResultRecord.decode(ResultRecord.encode(result), testAnswersCount = false))
    }

    @Test
    fun `a record of any other shape is no result`() {
        val record = ResultRecord.encode(facts)
        fun with(at: Int, number: Int) = record.copyOf().also { ByteBuffer.wrap(it).putInt(1 + 4 * at, number) }
        assertNull(ResultRecord.decode(null, true))
        for (size in 0 until record.size) assertNull("$size", ResultRecord.decode(record.copyOf(size), true))
        assertNull(ResultRecord.decode(record + 0, true))
        assertNull(ResultRecord.decode(record.copyOf().also { it[0] = 3 }, true))
        // Each number out of its bounds: the edition, the three flags, the boot state, the version, the patch levels, the day.
        // And how it is tied to a lasting key, which this one is not: to one without a key, to none that there is, and a test's without one.
        for ((at, number) in listOf(10 to 1, 10 to 2, 10 to 4, 10 to -1, 11 to 1, 11 to 2, 0 to 0, 0 to 4, 1 to 2, 1 to -1, 2 to 2, 3 to 4, 3 to -1, 4 to -2, 5 to 202_613, 5 to 0, 6 to 99, 7 to 1_000_000, 8 to -2, 8 to 100_001, 9 to 2)) {
            assertNull("$at $number", ResultRecord.decode(with(at, number), true))
        }
        // The strings: a digest and a name past their bounds, a name of nothing, one that is not UTF-8, and a maker without a model.
        fun strings(head: ByteArray, strings: List<ByteArray?>) = strings.fold(head) { made, bytes -> made + ByteBuffer.allocate(4).putInt(bytes?.size ?: -1).array() + (bytes ?: ByteArray(0)) }
        val head = record.copyOf(1 + 12 * 4)
        fun strings(vararg strings: ByteArray?) = strings(head, strings.toList() + null + null)
        val key = ByteArray(32)
        val name = "x".toByteArray()
        assertTrue(ResultRecord.decode(strings(key, null, name, ByteArray(256) { 'x'.code.toByte() }), false) is CheckResult.Facts)
        for (bad in listOf(
            strings(ByteArray(65), null, name, name), strings(key, ByteArray(65), name, name), strings(null, null, name, name), strings(key, null, name, ByteArray(257) { 'x'.code.toByte() }),
            strings(key, null, ByteArray(0), name), strings(key, null, byteArrayOf(-1), name), strings(key, null, name, null), strings(key, null, null, name),
        )) assertNull(ResultRecord.decode(bad, true))
        // A lasting key that is not of Datapavan's form, or whose certificates have no numbers.
        val publicKey = MadeCertificates.newKeys().public.encoded
        fun tied(publicKey: ByteArray?, serials: String?, number: Int = 1) =
            ResultRecord.decode(strings(head.copyOf().also { ByteBuffer.wrap(it).putInt(1 + 4 * 10, number) }, listOf(key, null, null, null, publicKey, serials?.toByteArray())), true)
        val serials = List(LastingKey.MOST_SERIALS) { "f".repeat(64) }
        assertEquals(LastingKey(Way.ATTESTS, MadeStatements.hex(publicKey), serials, test = false), ((tied(publicKey, serials.joinToString(" ")) as CheckResult.Facts).tied as CheckResult.Tied.New).key)
        for ((bad, numbers) in listOf(
            null to "1", publicKey to null, publicKey.copyOf(90) to "1", publicKey + 0 to "1", ByteArray(0) to "1", ByteArray(91) to "1", publicKey to "", publicKey to "1 ", publicKey to "1,2",
            publicKey to "F", publicKey to (serials + "1").joinToString(" "), publicKey to "1".repeat(65),
        )) assertNull("$numbers", tied(bad, numbers))
        for (number in listOf(0, 3)) assertNull("a key beside an answer that brings none", tied(publicKey, "1", number))
        // What a test's key vouches for is a test's: one beside facts that are none is no record.
        val testKey = CheckResult.Tied.New(LastingKey(Way.ATTESTS, MadeStatements.hex(publicKey), listOf("1"), test = true))
        assertEquals(testKey, (ResultRecord.decode(ResultRecord.encode(facts.copy(test = true, tied = testKey)), true) as CheckResult.Facts).tied)
        assertNull(ResultRecord.decode(ResultRecord.encode(facts.copy(tied = testKey)), true))
        val notMade = ResultRecord.encode(CheckResult.NotMade(WhyNot.FORGED))
        assertNull(ResultRecord.decode(notMade.copyOf().also { ByteBuffer.wrap(it).putInt(1, WhyNot.entries.size) }, true))
        assertNull(ResultRecord.decode(notMade + 0, true))
        // A format out of its byte, one beside another reason, and the reason without one.
        val otherFormat = ResultRecord.encode(CheckResult.NotMade(WhyNot.OTHER_FORMAT, format = 2))
        for (format in listOf(-1, -2, 256)) assertNull(ResultRecord.decode(otherFormat.copyOf().also { ByteBuffer.wrap(it).putInt(1 + 2 * 4, format) }, true))
        assertNull(ResultRecord.decode(ResultRecord.encode(CheckResult.NotMade(WhyNot.FORGED, format = 2)), true))
    }

    @Test
    fun `the key that is remembered crosses to the process as it is`() {
        val publicKey = MadeStatements.hex(MadeCertificates.newKeys().public.encoded)
        for (key in listOf(LastingKey(Way.ATTESTS, publicKey, listOf("1", "ab"), test = false), LastingKey(Way.SIGNS, publicKey, listOf("-1"), test = true))) {
            assertEquals(key, RecordParts.decodeKey(RecordParts.encode(key)))
        }
    }

    /** What is remembered, in the place of the store: [phones], or why there is nothing to read. */
    private class Place(var held: Held) : PhonesPlace {
        override fun read() = held
        override fun write(phones: List<RememberedPhone>): Boolean {
            held = Held.Phones(phones)
            return true
        }
        override fun forget(): Boolean = write(emptyList())
    }

    private val day = LocalDate.of(2027, 1, 1)
    private val known = LastingKey(Way.ATTESTS, MadeStatements.hex(MadeCertificates.newKeys().public.encoded), listOf("1"), test = false)
    private val phone = RememberedPhone(MadeStatements.QUESTION.pair, 1, null, known, PhoneState(facts), day, day)
    private fun memory(held: Held) = RememberedPhones({ Place(held) }, { day })

    /** The process is given the key that is remembered for the digits' pair and no other, and told where phones are remembered at all. */
    @Test
    fun `a check beside what is remembered asks for that phone's key`() {
        val answer = byteArrayOf(1)
        fun told(held: Held, result: CheckResult): Pair<Told, List<Pair<Boolean, LastingKey?>>> {
            val processes = Processes(emptyList(), answer) { ResultRecord.encode(result) }
            return processes.reading(asked()).told(memory(held)) to processes.asked
        }
        val same = facts.copy(tied = CheckResult.Tied.Known)
        assertEquals(Told.NoChange(phone, same, emptyList(), isWritten = true) to listOf(true to known), told(Held.Phones(listOf(phone.copy(pair = "54321", number = 2), phone)), same))
        val new = facts.copy(tied = CheckResult.Tied.New(known))
        assertEquals(Told.First(phone.pair, new, MayRemember.YES) to listOf(true to null), told(Held.Phones(listOf(phone.copy(pair = "54321"))), new))
        // The page of today, which remembers nothing, says so and has no key.
        val processes = Processes(emptyList(), answer) { ResultRecord.encode(facts) }
        assertEquals(facts, processes.reading(asked()).result())
        assertEquals(listOf(false to null), processes.asked)
    }

    /** What a process says of a lasting key that it was not asked about is no result: it read a stranger's answer. */
    @Test
    fun `a process that speaks of another lasting key than it was asked for is not believed`() {
        fun processes(tied: CheckResult.Tied) = Processes(emptyList(), byteArrayOf(1)) { ResultRecord.encode(facts.copy(tied = tied)) }
        val stopped = CheckResult.NotMade(WhyNot.READER_STOPPED)
        for (tied in listOf(CheckResult.Tied.Known, CheckResult.Tied.New(known))) assertEquals(stopped, processes(tied).reading(asked()).result())
        assertEquals(Told.NotMade(stopped), processes(CheckResult.Tied.Known).reading(asked()).told(memory(Held.Phones(emptyList()))))
    }

    /** With a memory that cannot be opened a check could not say whether it is a first one, so it is not made, and the answer can be checked once it opens. */
    @Test
    fun `a memory that cannot be opened makes no first check`() {
        val asked = asked()
        for (held in listOf(Held.Closed, Held.Lost)) {
            val processes = Processes(emptyList(), byteArrayOf(1)) { throw AssertionError("no check was to be made") }
            assertEquals(Told.NotMade(CheckResult.NotMade(WhyNot.MEMORY_CLOSED)), processes.reading(asked).told(memory(held)))
        }
        val first = Processes(emptyList(), byteArrayOf(1)) { ResultRecord.encode(facts) }.reading(asked).told(memory(Held.Phones(emptyList())))
        assertEquals(Told.First(phone.pair, facts, MayRemember.NO_LASTING_KEY), first)
    }

    /** A release build is not told of a test phone, whatever the process says. */
    @Test
    fun `facts of a test phone are no result where they do not count`() {
        val test = ResultRecord.encode(facts.copy(test = true))
        assertEquals(facts.copy(test = true), ResultRecord.decode(test, testAnswersCount = true))
        assertNull(ResultRecord.decode(test, testAnswersCount = false))
    }

    @Test
    fun `a question that was read is checked again`() {
        val digits = MadeStatements.QUESTION.digits.toByteArray()
        assertEquals(QuestionReading.Read.Whole(MadeStatements.QUESTION), QuestionReading.decode(digits, intArrayOf(-1)))
        for (why in PictureFailure.entries) assertEquals(QuestionReading.Read.Failed(why), QuestionReading.decode(null, intArrayOf(why.ordinal)))
        val stopped = QuestionReading.Read.Failed(PictureFailure.STOPPED)
        assertEquals(stopped, QuestionReading.decode(null, intArrayOf(99)))
        assertEquals(stopped, QuestionReading.decode(null, intArrayOf()))
        assertEquals(stopped, QuestionReading.decode(digits + ' '.code.toByte(), intArrayOf(-1)))
        assertEquals(stopped, QuestionReading.decode(digits.copyOf().also { it[3] = '9'.code.toByte() }, intArrayOf(-1)))
    }

    /** All of them go through the binder at once. Where this fails the lists have grown fourfold since the end of 2026: hand them over in shared memory. */
    @Test
    fun `the lists that the data holds today are far from too long to hand over`() {
        fun data(path: String) = File("../../data/$path").readBytes()
        val files = AttestationChain.Files(data("attestation/google-roots.pem"), data("attestation/revoked-serials.txt"), data("attestation/SOURCE"))
        val lists = PhoneLists(files, data("app-signers/apps.tsv"), data("app-signers/signers.tsv"))
        val size = files.roots.size + files.revoked.size + requireNotNull(files.source).size + lists.apps.size + lists.signers.size
        assertTrue("$size", size < PhoneLists.LONGEST / 2)
        assertThrows(IOException::class.java) { PhoneLists(AttestationChain.Files(files.roots, ByteArray(PhoneLists.LONGEST), null), lists.apps, lists.signers) }
    }

    @Test
    fun `what fails at the start keeps nothing after it from being done`() {
        val done = mutableListOf<String>()
        SecondPhoneStart.sweep({ done += "keys"; throw IllegalStateException("keystore") }, { done += "photos" })
        assertEquals(listOf("keys", "photos"), done)
    }

    @Test
    fun `the longest answer that the codes hold comes back whole`() {

        val answer = ByteArray(AnswerCodes.LONGEST).also(Random(1)::nextBytes)
        val gathering = AnswerCodes.Gathering()
        requireNotNull(DrawnCodes.of(answer, DrawnCodes.Size.MEDIUM)).forEach { SecondPhoneService.gathered(gathering, code(it)) }
        assertArrayEquals(answer, gathering.answer())
    }
}
