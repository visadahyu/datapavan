package org.visadahyu.datapavan.verifier

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.ParcelFileDescriptor
import androidx.activity.ComponentActivity
import androidx.lifecycle.ViewModelProvider
import org.visadahyu.datapavan.qr.QrModules
import org.visadahyu.datapavan.ui.SecondPhoneModel
import java.io.File
import java.io.PrintWriter
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Debug builds only: the check from a second phone (ADR 0071) through MainActivity's dump, in both editions, for
 * scripts/verify-second-phone.sh. Everything goes the product's own way, the isolated processes included; only the pictures come from the
 * lab's folder ([VerifierLab.folder]) in place of a camera or the picker, and go there, since nothing can photograph an emulator's screen.
 *
 * `adb shell dumpsys activity <package>/org.visadahyu.datapavan.MainActivity` and one of:
 * - `verifier-ask`: a new question of this phone; its code as `question.png`.
 * - `verifier-answer [DIGITS]`: answers those digits, or reads `question-in.png`, "for now only"; the codes as `answer-N.png`, or `large-N.png`.
 * - `verifier-check PREFIX [frames]`: reads `PREFIX-1.png` and on, and says what the answer in them says to this phone's question. With `frames`, each as a
 *   frame of the live camera, through the memory that the two processes share.
 * - `verifier-pick PREFIX`: hands `PREFIX-1.png` and on to the page that reads codes now, as the picker hands over what the user marked.
 * - `verifier-leave`: makes a key as an answer does and leaves it, as a killed process would.
 * - `verifier-keys`: how many keys of answers this app's keystore holds.
 * - `verifier-said`: what the last command said, `done` in the last line once it is.
 *
 * Android cuts a dump after five seconds, so each runs on a thread of its own, and `verifier-said` is asked until it is done.
 */
object VerifierDump {
    @Volatile
    private var said: List<String> = emptyList()

    @Volatile
    private var asked: Asked? = null

    private val busy = AtomicBoolean()

    fun dump(context: Context, args: List<String>, writer: PrintWriter) {
        val app = context.applicationContext
        when (args.first()) {
            "verifier-said" -> said.forEach(writer::println)
            "verifier-ask" -> begin { ask(app) }
            "verifier-answer" -> begin { answer(app, args.getOrNull(1)) }
            "verifier-pick" -> pick(context, args.getOrElse(1) { "answer-in" }, writer)
            "verifier-check" -> begin { check(app, args.getOrElse(1) { "answer-in" }, asFrames = args.getOrNull(2) == "frames") }
            "verifier-leave" -> begin {
                AndroidFreshKeys(app).make("${Answering.ALIAS_PREFIX}-left", ByteArray(32), chip = false, model = false)
                keys(app)
            }
            "verifier-keys" -> begin { keys(app) }
            else -> writer.println("verifier: unknown command ${args.first()}")
        }
        writer.flush()
    }

    private fun say(line: String) {
        said = said + line
    }

    /** Runs [work] while no other command does: Android asks every screen of the app's for its dump, and there may be two. */
    private fun begin(work: () -> Unit) {
        if (!busy.compareAndSet(false, true)) return
        said = emptyList()
        thread(name = "verifier-lab") {
            try {
                work()
            } catch (error: Exception) {
                say("failed ${error.javaClass.simpleName}")
            }
            busy.set(false)
            say("done")
        }
    }

    private fun picture(context: Context, name: String) = File(VerifierLab.folder(context).apply { mkdirs() }, "$name.png")

    private fun draw(context: Context, name: String, code: QrModules) {
        val (pixels, side) = code.pixels(SCALE)
        val bitmap = Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888)
        picture(context, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    private fun open(file: File) = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)

    private fun ask(context: Context) {
        val question = Asked.ask().also { asked = it }.question
        draw(context, "question", DrawnCodes.of(question))
        say("question ${question.digits}")
    }

    /** The pictures [prefix]-1 and on, as many as there are. */
    private fun pictures(context: Context, prefix: String) = generateSequence(1) { it + 1 }.map { picture(context, "$prefix-$it") }.takeWhile { it.isFile }.toList()

    /** On the main thread, as the picker's answer comes. Of two screens the one that reads takes them. */
    private fun pick(context: Context, prefix: String, writer: PrintWriter) {
        val flow = (context as? ComponentActivity)?.let { ViewModelProvider(it)[SecondPhoneModel::class.java] }?.checking ?: return
        val pictures = pictures(context, prefix)
        flow.pictures(pictures.map { file -> Picture { open(file) } })
        writer.println("picked ${pictures.size}")
    }

    private fun answer(context: Context, digits: String?) {
        val question = when (val read = if (digits == null) QuestionReading.read(context, open(picture(context, "question-in"))) else QuestionReading.decode(digits.toByteArray(), IntArray(0))) {
            is QuestionReading.Read.Failed -> return say("question ${read.why}")
            is QuestionReading.Read.Whole -> read.question
        }
        say("question ${question.digits}")
        when (val answered = answeringOnThisPhone(context).forNowOnly(question)) {
            is Answered.NotMade -> say("answer ${answered.why}")
            Answered.NotAsKnown -> say("answer NotAsKnown")
            is Answered.Answer -> for ((size, name) in listOf(DrawnCodes.Size.MEDIUM to "answer", DrawnCodes.Size.LARGE to "large")) {
                val codes = DrawnCodes.of(answered.bytes, size)
                codes?.forEachIndexed { at, code -> draw(context, "$name-${at + 1}", code) }
                say("$name codes=${codes?.size ?: 0} bytes=${answered.bytes.size}")
            }
        }
    }

    private fun check(context: Context, prefix: String, asFrames: Boolean) {
        val asked = asked ?: return say("no question")
        AnswerReading(context, asked).use { reading ->
            FrameSlot().use { slot ->
                pictures(context, prefix).forEach { file ->
                    say("picture ${file.name} ${if (asFrames) frame(reading, slot, file) else reading.add(open(file))}")
                }
            }
            say("result ${reading.result()}")
        }
    }

    /** What [file]'s picture comes to as a frame of the live camera: its brightness alone, and a row longer than it is, as a camera's are. */
    private fun frame(reading: AnswerReading, slot: FrameSlot, file: File): PictureRead? {
        val picture = BitmapFactory.decodeFile(file.path) ?: return null
        val (width, height) = picture.width to picture.height
        val pixels = IntArray(width * height).also { picture.getPixels(it, 0, width, 0, 0, width, height) }
        picture.recycle()
        val stride = width + SPARE
        val rows = ByteArray(stride * height) { at -> if (at % stride < width) (pixels[at / stride * width + at % stride] and 0xff).toByte() else 0 }
        var read: PictureRead? = null
        slot.offer(ByteBuffer.wrap(rows), width, height, stride) { frame, done ->
            read = reading.frame(frame)
            done()
        }
        return read
    }

    private const val SPARE = 32

    private fun keys(context: Context) = say("keys ${AndroidFreshKeys(context).aliases().count { it.startsWith(Answering.ALIAS_PREFIX) }}")

    /** Pixels a module: a code of version 20 is then 630 a side, as on a small screen. */
    private const val SCALE = 6
}
