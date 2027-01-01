package org.visadahyu.datapavan.verifier

import android.content.Context
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import java.util.concurrent.Executor

/** An isolated process of the check's readers, as [SecondPhoneLink] binds one. */
internal interface ReaderProcess : AutoCloseable {
    /** What [work] gives in the process; throws [ReaderStopped] for any failure of it, its silence included. Blocks: never on the main thread. */
    fun <T> call(work: (ISecondPhone) -> T): T
}

/**
 * The verifying phone's way to another phone's answer, and the only one in the app: from the pictures of its codes, one at a time
 * ([add]), to what they say of the question that this phone [asked] ([result]). Nothing of a stranger's is read in the app's own process:
 * pictures and codes go to one isolated process, and the joined answer, unread, to another ([SecondPhoneService]). Both end with
 * [close] at the latest. Every call blocks: never on the main thread.
 */
internal class AnswerReading(
    private val asked: Asked,
    /** A process of the readers', by the name of its instance; only tests give others than Android's. */
    private val process: (String) -> ReaderProcess,
    /** This phone's own lists; reading them can fail. */
    private val lists: () -> PhoneLists,
    private val testAnswersCount: () -> Boolean,
    /** This phone's date, in milliseconds. */
    private val now: () -> Long,
    /** What this phone remembers of others. */
    private val memory: RememberedPhones,
) : CodesReader<ParcelFileDescriptor> {
    constructor(context: Context, asked: Asked, memory: RememberedPhones = RememberedPhones(context)) : this(
        asked, { SecondPhoneLink(context, it) }, { PhoneLists.read(context) }, { VerifierLab.testAnswersCount(context) }, System::currentTimeMillis, memory,
    )

    private var pictures = process(PICTURES)

    /** Reads the code in [picture], which this closes. */
    override fun add(picture: ParcelFileDescriptor): PictureRead = picture.use {
        if (Pictures.isTooLong(picture)) PictureRead.Failed(PictureFailure.TOO_LARGE) else add { it.addPicture(picture) }
    }

    /**
     * What became of the picture that [read] hands over. Where the reader stopped or was too slow its process is gone, and the codes read
     * before with it ([PictureFailure.losesCodes]): the next picture, or the codes that the page kept, go to another.
     */
    @Synchronized
    internal fun add(read: (ISecondPhone) -> IntArray?): PictureRead {
        val became = try {
            PictureRead.decode(pictures.call(read))
        } catch (_: ReaderStopped) {
            PictureRead.Failed(PictureFailure.STOPPED)
        }
        if (became is PictureRead.Failed && became.why.losesCodes) {
            pictures.close()
            pictures = process(PICTURES)
        }
        return became
    }

    /** The memory that the process [pictures] sees: each process, and each new memory, is told once. */
    private var given: FrameMemory? = null

    @Synchronized
    override fun frame(frame: Frame): PictureRead {
        val isNew = given !== frame.memory
        val became = add {
            if (isNew) frame.memory.giveTo(it)
            it.addFrame(frame.width, frame.height, frame.stride)
        }
        given = frame.memory.takeUnless { became is PictureRead.Failed && became.why.losesCodes }
        return became
    }

    /** The codes read so far, held to their bound and no more: they are a stranger's, and only a process of the readers' reads them again. */
    @Synchronized
    override fun kept(): ByteArray = try {
        pictures.call<ByteArray?> { it.kept() }?.takeIf { it.size <= AnswerCodes.KEPT_LONGEST }
    } catch (_: ReaderStopped) {
        null
    } ?: ByteArray(0)

    override fun keep(kept: ByteArray): PictureRead = add { it.keep(kept) }

    /**
     * What the answer says, once [PictureRead.Code.isWhole]; before, that it cannot be read. Nothing of it can be remembered: an answer with a lasting key is one of a kind to come
     * ([WhyNot.KIND_TO_COME]). The debug builds' command asks for it, and no page.
     */
    @Synchronized
    fun result(): CheckResult = taken(recognises = false, known = null)

    override fun told(): Told = told(memory)

    /**
     * The same beside what [memory] has of the phone that these digits were for. Where that cannot be opened the check is not made, and the question stays open: it is never told as a
     * first one.
     */
    @Synchronized
    fun told(memory: RememberedPhones): Told {
        val pair = asked.question.pair
        val held = memory.held() as? Held.Phones ?: return Told.NotMade(CheckResult.NotMade(WhyNot.MEMORY_CLOSED))
        val before = held.phones.firstOrNull { it.pair == pair }
        return memory.told(pair, before, taken(recognises = true, known = before?.key))
    }

    private fun taken(recognises: Boolean, known: LastingKey?): CheckResult = asked.take { question ->
        val answer = pictures.call { it.answer() }
        if (answer == null || answer.size > AnswerCodes.LONGEST) CheckResult.NotMade(WhyNot.UNREADABLE) else check(question, answer, recognises, known)
    }

    private fun check(question: Question, answer: ByteArray, recognises: Boolean, known: LastingKey?): CheckResult {
        val lists = try {
            lists()
        } catch (_: Exception) {
            return CheckResult.NotMade(WhyNot.FAILED_HERE)
        }
        val test = testAnswersCount()
        val record = process(CHECK).use { reader ->
            reader.call {
                it.check(
                    answer, question.digits, lists.attestation.roots, lists.attestation.revoked, lists.attestation.source, lists.apps, lists.signers, now(), test, recognises,
                    known?.let(RecordParts::encode),
                )
            }
        }
        // Whatever is no result is a reader that did not do its work, and so is one that speaks of a lasting key which it was not asked about.
        return ResultRecord.decode(record, test)?.takeIf { result ->
            when ((result as? CheckResult.Facts)?.tied) {
                null -> true
                is CheckResult.Tied.New -> recognises
                CheckResult.Tied.Known -> known != null
            }
        } ?: CheckResult.NotMade(WhyNot.READER_STOPPED)
    }

    @Synchronized
    override fun close() = pictures.close()

    companion object {
        /** The instances' names: the one that reads pictures never checks, and the one that checks has seen no picture. */
        internal const val PICTURES = "pictures"
        internal const val CHECK = "check"
    }
}

/** The pages of the phone that checks, on this phone, with everything that blocks on [worker]. */
internal fun checkingOnThisPhone(context: Context, worker: Executor): CheckingFlow<ParcelFileDescriptor> {
    val memory = RememberedPhones(context)
    return CheckingFlow(
        Asked::ask, Asked::again, { AnswerReading(context, it, memory) }, { ResultRecord.decode(it, VerifierLab.testAnswersCount(context)) }, worker, SystemClock::elapsedRealtime, memory,
    )
}

/** The checked phone's way to a question that it was shown: from a picture of its code, read in an isolated process of its own. */
internal object QuestionReading {
    sealed interface Read {
        data class Whole(val question: Question) : Read
        data class Failed(val why: PictureFailure) : Read
    }

    /** The question in [picture], which this closes. Blocks: never on the main thread. */
    fun read(context: Context, picture: ParcelFileDescriptor): Read = picture.use {
        if (Pictures.isTooLong(picture)) return Read.Failed(PictureFailure.TOO_LARGE)
        val failure = IntArray(1) { -1 }
        val digits = try {
            SecondPhoneLink(context, "question").use { link -> link.call { it.readQuestion(picture, failure) } }
        } catch (_: ReaderStopped) {
            return Read.Failed(PictureFailure.STOPPED)
        }
        decode(digits, failure)
    }

    /** What the app reads of the reader's answer: digits that are a question, checked again here, or a reason, and "stopped" for anything else. */
    fun decode(digits: ByteArray?, failure: IntArray): Read =
        digits?.takeIf { it.size == Question.DIGITS }?.let { Question.read(it.toString(Charsets.US_ASCII)) }?.let(Read::Whole)
            ?: Read.Failed(if (digits == null) PictureFailure.entries.getOrNull(failure.firstOrNull() ?: -1) ?: PictureFailure.STOPPED else PictureFailure.STOPPED)
}
