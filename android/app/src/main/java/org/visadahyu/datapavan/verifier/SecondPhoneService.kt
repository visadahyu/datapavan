package org.visadahyu.datapavan.verifier

import android.app.Service
import android.content.Intent
import android.content.res.AssetFileDescriptor
import android.graphics.ImageDecoder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SharedMemory
import android.system.ErrnoException
import org.visadahyu.datapavan.audit.AppSigners
import org.visadahyu.datapavan.audit.AttestationChain
import org.visadahyu.datapavan.audit.AttestationFields
import org.visadahyu.datapavan.core.NativeCore
import org.visadahyu.datapavan.qr.QrFrames
import org.visadahyu.datapavan.qr.QrPixels
import java.io.IOException
import java.nio.ByteBuffer
import java.util.Date
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * The readers of a check from a second phone (ADR 0071, decisions 6 and 11), in isolated processes of their own, as the audit's
 * parsers of untrusted input are (ADR 0045, decision 9) and never in one with them: no permissions, no network, none of the app's
 * files. It is bound in two instances, each a process ([SecondPhoneLink]): one reads pictures, through Android's image decoders and
 * ZXing, and joins the codes; the other, started for the one answer, has seen no picture, and unpacks the answer and checks it, through
 * zlib, the engine and Android's certificate code. The frames of a live camera go to the first too, through memory that both see and the app alone
 * writes. So a picture that subverted the first cannot also write the result. Each ends once
 * the app lets it go ([onDestroy]).
 *
 * Bounds: a picture's size is read from its header and refused past [QrPixels.MAX_SIDE] a side, else brought down to at most
 * [QrPixels.TARGET] a side while Android decodes it; the codes by [AnswerCodes], the answer by [AnswerPacking] and the engine; each
 * call by [TIME_LIMIT_MS], after which the process ends. An isolated service cannot be exported, and the build fails unless it stays
 * isolated (app/build.gradle.kts).
 */
class SecondPhoneService : Service() {
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "second-phone").apply { isDaemon = true } }
    private val gathering = AnswerCodes.Gathering()

    /** The memory of a scan's frames, seen from here to be read alone. */
    @Volatile
    private var frames: ByteBuffer? = null

    override fun onBind(intent: Intent): IBinder = object : ISecondPhone.Stub() {
        override fun readQuestion(picture: ParcelFileDescriptor, failure: IntArray): ByteArray? {
            val read = found(picture, listOf(DrawnCodes.QUESTION_SIDE))
            val question = (read as? Found.Code)?.let { Question.read(it.code.text) }
            if (question == null && failure.isNotEmpty()) failure[0] = ((read as? Found.No)?.why ?: PictureFailure.NOT_OURS).ordinal
            return question?.digits?.toByteArray(Charsets.US_ASCII)
        }

        override fun addPicture(picture: ParcelFileDescriptor): IntArray = PictureRead.encode(
            when (val found = found(picture, SIDES)) {
                is Found.No -> PictureRead.Failed(found.why)
                is Found.Code -> gathered(gathering, found.code)
            },
        )

        override fun frames(memory: SharedMemory) {
            frames?.let(SharedMemory::unmap)
            frames = try {
                memory.use(SharedMemory::mapReadOnly)
            } catch (_: ErrnoException) {
                null
            }
        }

        override fun addFrame(width: Int, height: Int, stride: Int): IntArray = PictureRead.encode(
            inTime({ PictureRead.Failed(PictureFailure.TOO_SLOW) }, { PictureRead.Failed(PictureFailure.NOT_A_PICTURE) }) { inFrame(gathering, frames, width, height, stride) },
        )

        override fun kept(): ByteArray = synchronized(gathering) { gathering.kept() }

        override fun keep(kept: ByteArray): IntArray =
            PictureRead.encode(synchronized(gathering) { PictureRead.Code(gathering.keep(kept), gathering.read, gathering.count) })

        override fun answer(): ByteArray? = synchronized(gathering) { gathering.answer() }

        override fun check(
            answer: ByteArray, digits: String, roots: ByteArray, withdrawn: ByteArray, source: ByteArray?, apps: ByteArray, signers: ByteArray,
            now: Long, testAnswersCount: Boolean, recognises: Boolean, known: ByteArray?,
        ): ByteArray = inTime({ ResultRecord.encode(CheckResult.NotMade(WhyNot.READER_STOPPED)) }, { throw IllegalStateException(it) }) {
            val lists = PhoneLists(AttestationChain.Files(roots, withdrawn, source), apps, signers)
            // Never by the caller's word alone: a release build has no such switch.
            checked(answer, digits, lists, now, testAnswersCount && VerifierLab.TEST_ANSWERS_COUNT, NativeCore::readAnswer, ::parse, recognises, known?.let(RecordParts::decodeKey))
        }
    }

    private fun found(picture: ParcelFileDescriptor, sides: List<Int>): Found =
        inTime({ Found.No(PictureFailure.TOO_SLOW) }, { Found.No(PictureFailure.NOT_A_PICTURE) }) { picture.use { find(it, sides) } }

    private fun parse(extension: ByteArray): AttestationFields? = try {
        AttestationFields.decode(NativeCore.parseAttestation(extension))
    } catch (_: RuntimeException) {
        null
    }

    /** What [work] gives; what [late] gives where it takes too long, and then the process ends, once the answer has gone; and what [broken] makes of an exception, by its name. */
    private fun <T> inTime(late: () -> T, broken: (String?) -> T, work: () -> T): T = try {
        worker.submit<T> { work() }.get(TIME_LIMIT_MS, TimeUnit.MILLISECONDS)
    } catch (_: TimeoutException) {
        Handler(Looper.getMainLooper()).postDelayed({ Process.killProcess(Process.myPid()) }, END_DELAY_MS)
        late()
    } catch (error: ExecutionException) {
        broken(error.cause?.javaClass?.simpleName)
    }

    private sealed interface Found {
        class Code(val code: QrPixels.Code) : Found
        class No(val why: PictureFailure) : Found
    }

    /**
     * The code in [picture], read with Android's image decoder in one pass from the descriptor as it comes (a file or a pipe): its
     * size from its header first, refused when it is too large, else brought down by a power of two to fit [QrPixels.TARGET]. [sides] are
     * the codes' that are looked for, in modules.
     */
    private fun find(picture: ParcelFileDescriptor, sides: List<Int>): Found {
        val source = ImageDecoder.createSource { AssetFileDescriptor(picture, 0, AssetFileDescriptor.UNKNOWN_LENGTH) }
        val bitmap = try {
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.setTargetSampleSize(QrPixels.sampleSize(info.size.width, info.size.height) ?: throw TooLarge())
                // Pixels this process can read back, not a picture kept on the graphics processor.
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } catch (_: TooLarge) {
            return Found.No(PictureFailure.TOO_LARGE)
        } catch (_: IOException) {
            return Found.No(PictureFailure.NOT_A_PICTURE)
        } catch (_: IllegalArgumentException) {
            return Found.No(PictureFailure.NOT_A_PICTURE)
        }
        try {
            val (width, height) = bitmap.width to bitmap.height
            if (width.toLong() * height > QrPixels.MAX_PIXELS) return Found.No(PictureFailure.TOO_LARGE)
            val pixels = IntArray(width * height)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            return QrPixels.read(pixels, width, height, sides)?.let(Found::Code) ?: Found.No(PictureFailure.NO_CODE)
        } finally {
            bitmap.recycle()
        }
    }

    /** A picture larger than the bounds, refused from its header. */
    private class TooLarge : RuntimeException()

    override fun onDestroy() {
        super.onDestroy()
        worker.shutdownNow()
        // The app let it go: the process ends after this call returns, and with it whatever a stranger's bytes made of it.
        Handler(Looper.getMainLooper()).post { Process.killProcess(Process.myPid()) }
    }

    companion object {
        /** The time one call may take here, a picture's decoding or a whole check included. */
        const val TIME_LIMIT_MS = 10_000L
        private const val END_DELAY_MS = 500L

        /** The sizes of an answer's codes, in modules, for their readers. */
        private val SIDES = DrawnCodes.Size.entries.map { it.side }

        /** What [code] is to the answer that [gathering] holds the codes of. */
        internal fun gathered(gathering: AnswerCodes.Gathering, code: QrPixels.Code): PictureRead = synchronized(gathering) {
            val read = code.bytes?.let(gathering::add) ?: AnswerCodes.Read.NOT_OURS
            PictureRead.Code(read, gathering.read, gathering.count)
        }

        /** What the frame in [memory] is to the answer that [gathering] holds the codes of: held to its bounds, and copied, before it is looked at. */
        internal fun inFrame(gathering: AnswerCodes.Gathering, memory: ByteBuffer?, width: Int, height: Int, stride: Int): PictureRead {
            val length = QrFrames.length(width, height, stride)
            if (memory == null || length == null || length > memory.capacity()) return PictureRead.Failed(PictureFailure.NOT_A_PICTURE)
            val brightness = ByteArray(length)
            try {
                memory.duplicate().apply { clear() }.get(brightness)
                return when (val seen = QrFrames.read(brightness, width, height, stride, SIDES)) {
                    is QrFrames.Seen.Read -> gathered(gathering, seen.code)
                    QrFrames.Seen.Nothing -> PictureRead.Failed(PictureFailure.NO_CODE)
                    QrFrames.Seen.Small -> PictureRead.Failed(PictureFailure.TOO_SMALL)
                    QrFrames.Seen.Unsteady -> PictureRead.Failed(PictureFailure.NOT_STEADY)
                }
            } finally {
                // This process reads a stranger's pictures later too.
                brightness.fill(0)
            }
        }

        /**
         * The record of the check of [answer] against the question of [digits], with the phone's [lists]; [read] and [parse] are the engine's. Nothing is said of a lasting
         * key but where the app [recognises] phones, and of one that it remembers only with that key, [known].
         */
        internal fun checked(
            answer: ByteArray, digits: String, lists: PhoneLists, now: Long, testAnswersCount: Boolean,
            read: (ByteArray) -> IntArray, parse: (ByteArray) -> AttestationFields?, recognises: Boolean = false, known: LastingKey? = null,
        ): ByteArray {
            val attestation = lists.attestation
            val check = AnswerCheck(
                chains = { AttestationChain.load(attestation.roots.inputStream(), attestation.revoked.inputStream(), attestation.source?.inputStream()) },
                signers = { AppSigners.parse(lists.apps.decodeToString(), lists.signers.decodeToString()) },
                read = read,
                parse = parse,
                now = { Date(now) },
                testAnswersCount = testAnswersCount,
            )
            return ResultRecord.encode(check.check(requireNotNull(Question.read(digits)), answer, recognises, known))
        }
    }
}
