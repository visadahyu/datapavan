package org.visadahyu.datapavan.verifier

import android.content.Context
import android.os.ParcelFileDescriptor
import android.os.RemoteException

/**
 * The verifying phone's way to another phone's answer, and the only one in the app: from the pictures of its codes, one at a time
 * ([add]), to what they say of the question that this phone [asked] ([result]). Nothing of a stranger's is read in the app's own process:
 * pictures and codes go to one isolated process, and the joined answer, unread, to another ([SecondPhoneService]). Both end with
 * [close] at the latest. Every call blocks: never on the main thread.
 */
internal class AnswerReading(context: Context, private val asked: Asked) : AutoCloseable {
    private val context = context.applicationContext
    private var pictures = SecondPhoneLink(this.context, "pictures")

    /** Reads the code in [picture], which this closes. Where the reader stopped, the codes read before are gone with it: they are read again. */
    @Synchronized
    fun add(picture: ParcelFileDescriptor): PictureRead = picture.use {
        if (Pictures.isTooLong(picture)) return PictureRead.Failed(PictureFailure.TOO_LARGE)
        try {
            PictureRead.decode(pictures.call { it.addPicture(picture) })
        } catch (_: RemoteException) {
            pictures.close()
            pictures = SecondPhoneLink(context, "pictures")
            PictureRead.Failed(PictureFailure.STOPPED)
        }
    }

    /** What the answer says, once [PictureRead.Code.isWhole]; before, that it cannot be read. */
    @Synchronized
    fun result(): CheckResult = asked.take { question ->
        val answer = pictures.call { it.answer() }
        if (answer == null || answer.size > AnswerCodes.LONGEST) CheckResult.NotMade(WhyNot.UNREADABLE) else check(question, answer)
    }

    private fun check(question: Question, answer: ByteArray): CheckResult {
        val lists = try {
            PhoneLists.read(context)
        } catch (_: Exception) {
            return CheckResult.NotMade(WhyNot.FAILED_HERE)
        }
        val testAnswersCount = VerifierLab.testAnswersCount(context)
        val record = SecondPhoneLink(context, "check").use { link ->
            link.call {
                it.check(
                    answer, question.digits, lists.attestation.roots, lists.attestation.revoked, lists.attestation.source, lists.apps, lists.signers,
                    System.currentTimeMillis(), testAnswersCount,
                )
            }
        }
        // Whatever is no result is a reader that did not do its work.
        return ResultRecord.decode(record, testAnswersCount) ?: CheckResult.NotMade(WhyNot.READER_STOPPED)
    }

    @Synchronized
    override fun close() = pictures.close()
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
        } catch (_: RemoteException) {
            return Read.Failed(PictureFailure.STOPPED)
        }
        decode(digits, failure)
    }

    /** What the app reads of the reader's answer: digits that are a question, checked again here, or a reason, and "stopped" for anything else. */
    fun decode(digits: ByteArray?, failure: IntArray): Read =
        digits?.takeIf { it.size == Question.DIGITS }?.let { Question.read(it.toString(Charsets.US_ASCII)) }?.let(Read::Whole)
            ?: Read.Failed(if (digits == null) PictureFailure.entries.getOrNull(failure.firstOrNull() ?: -1) ?: PictureFailure.STOPPED else PictureFailure.STOPPED)
}
