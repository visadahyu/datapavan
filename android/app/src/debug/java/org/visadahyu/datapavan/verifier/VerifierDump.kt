package org.visadahyu.datapavan.verifier

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.ParcelFileDescriptor
import androidx.activity.ComponentActivity
import androidx.lifecycle.ViewModelProvider
import org.visadahyu.datapavan.qr.QrModules
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.Stores
import org.visadahyu.datapavan.safety.Wipe
import org.visadahyu.datapavan.ui.SecondPhoneModel
import java.io.File
import java.io.PrintWriter
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Debug builds only: the check from a second phone (ADR 0071) through MainActivity's dump, in both editions, for
 * scripts/verify-second-phone.sh and scripts/verify-second-memory.sh. Everything goes the product's own way, the isolated processes included; only the pictures come from the
 * lab's folder ([VerifierLab.folder]) in place of a camera or the picker, and go there, since nothing can photograph an emulator's screen.
 *
 * `adb shell dumpsys activity <package>/org.visadahyu.datapavan.MainActivity` and one of:
 * - `verifier-ask`: a new question of this phone; its code as `question.png`.
 * - `verifier-answer [DIGITS]`: answers those digits, or reads `question-in.png`, "for now only"; the codes as `answer-N.png`, or `large-N.png`.
 * - `verifier-check PREFIX [frames]`: reads `PREFIX-1.png` and on, and says what the answer in them says to this phone's question. With `frames`, each as a
 *   frame of the live camera, through the memory that the two processes share.
 * - `verifier-pick PREFIX`: hands `PREFIX-1.png` and on to the page that reads codes now, as the picker hands over what the user marked.
 * - `verifier-shown`: draws the larger codes that the page of the checked phone shows now as `shown-1.png` and on, since Android gives no picture of a protected screen.
 * - `verifier-leave`: makes a key as an answer does and leaves it, as a killed process would.
 * - `verifier-keys`: how many keys of answers this app's keystore holds.
 *
 * And of the memory of both phones, which no page has yet. Each of these stands for the yes of the person who has that phone:
 * - `verifier-recognise [DIGITS]`: answers as `verifier-answer` does, as a phone that wants to be recognised from now on.
 * - `verifier-again [DIGITS]`: the later answer, with the lasting key of the digits' pair; says first whether there is one.
 * - `verifier-recognisers`: how many phones can recognise this one. `verifier-forget-recognisers`: forgets them all.
 * - `verifier-ask-again N`: a new question of this phone, for the one that it remembers under that number.
 * - `verifier-compare PREFIX`: reads the pictures as `verifier-check` does, and says what the answer says beside what is remembered.
 * - `verifier-remember`: a yes to remembering what that answered.
 * - `verifier-remembered`: what this phone remembers, but for its lasting keys. `verifier-forget-remembered`: forgets it.
 * - `verifier-alter`: has this phone remember each phone as one month of Android's patches ahead, so that the next check tells an older one: an emulator has one state for ever.
 * - `verifier-sealing-key`: whether the keystore holds the key that seals the file of it.
 * - `verifier-keep-nothing on|off`: the setting "Keep nothing on this phone", as its switch sets it. `verifier-wipe`: "Delete everything now", once it was confirmed.
 *
 * - `verifier-said`: what the last command said, `done` in the last line once it is.
 *
 * Android cuts a dump after five seconds, so each runs on a thread of its own, and `verifier-said` is asked until it is done.
 */
object VerifierDump {
    @Volatile
    private var said: List<String> = emptyList()

    @Volatile
    private var asked: Asked? = null

    /** What `verifier-compare` said last, for `verifier-remember`. */
    @Volatile
    private var told: Told? = null

    private val busy = AtomicBoolean()

    fun dump(context: Context, args: List<String>, writer: PrintWriter) {
        val app = context.applicationContext
        when (args.first()) {
            "verifier-said" -> said.forEach(writer::println)
            "verifier-ask" -> begin { ask(app) }
            "verifier-answer" -> begin { answer(app, args.getOrNull(1)) { answeringOnThisPhone(app).forNowOnly(it) } }
            "verifier-recognise" -> begin { answer(app, args.getOrNull(1)) { recognisersOnThisPhone(app).first(it, Yes.given()) } }
            "verifier-again" -> begin {
                answer(app, args.getOrNull(1)) { question ->
                    recognisersOnThisPhone(app).run {
                        say("known ${known(question.pair).let { if (it == Recognisers.Whether.No) null else it }}")
                        later(question)
                    }
                }
            }
            "verifier-recognisers" -> begin { say("recognisers ${recognisersOnThisPhone(app).pairs()?.size}") }
            "verifier-forget-recognisers" -> begin { say("forgotten ${recognisersOnThisPhone(app).forgetAll()}") }
            "verifier-ask-again" -> begin { askAgain(app, args.getOrNull(1)?.toIntOrNull()) }
            "verifier-compare" -> begin { compare(app, args.getOrElse(1) { "answer-in" }) }
            "verifier-remember" -> begin { say("remembering ${told?.let { RememberedPhones(app).remember(it, Yes.given()) }}") }
            "verifier-remembered" -> begin { remembered(app) }
            "verifier-alter" -> begin { alter(app) }
            "verifier-sealing-key" -> begin { say("sealing key ${Stores.REMEMBERED_PHONES_KEY.name in AndroidFreshKeys(app).aliases()}") }
            "verifier-keep-nothing" -> begin { Profile.set(app, on = args.getOrNull(1) == "on").also { say("keeps nothing ${Profile.on(app)}") } }
            "verifier-wipe" -> begin { Wipe.start(app, Wipe.Kind.FULL) }
            "verifier-forget-remembered" -> begin { say("forgotten ${RememberedPhones(app).forgetAll()}") }
            "verifier-shown" -> {
                val codes = shown(context)
                begin {
                    codes.forEachIndexed { at, code -> draw(app, "shown-${at + 1}", code) }
                    say("shown codes=${codes.size}")
                }
            }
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

    private fun ask(context: Context) = ask(context, Asked.ask())

    private fun askAgain(context: Context, number: Int?) {
        val memory = RememberedPhones(context)
        val phone = (memory.held() as? Held.Phones)?.phones?.firstOrNull { it.number == number } ?: return say("no phone $number")
        ask(context, memory.ask(phone) ?: return say("no question"))
    }

    private fun ask(context: Context, asked: Asked) {
        val question = asked.also { this.asked = it }.question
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

    /** The codes on the page that [context]'s screen shows, all of them, or none where it shows none. */
    private fun shown(context: Context): List<QrModules> {
        val codes = ViewModelProvider(context as ComponentActivity)[SecondPhoneModel::class.java].checked?.state?.value?.codes?.resized(DrawnCodes.Size.LARGE) ?: return emptyList()
        return generateSequence(codes) { it.next() }.take(codes.count).map { it.code }.toList()
    }

    private fun answer(context: Context, digits: String?, answer: (Question) -> Answered) {
        val question = when (val read = if (digits == null) QuestionReading.read(context, open(picture(context, "question-in"))) else QuestionReading.decode(digits.toByteArray(), IntArray(0))) {
            is QuestionReading.Read.Failed -> return say("question ${read.why}")
            is QuestionReading.Read.Whole -> read.question
        }
        say("question ${question.digits}")
        when (val answered = answer(question)) {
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

    private fun compare(context: Context, prefix: String) {
        val asked = asked ?: return say("no question")
        AnswerReading(context, asked).use { reading ->
            pictures(context, prefix).forEach { file -> say("picture ${file.name} ${reading.add(open(file))}") }
            val now = reading.told(RememberedPhones(context)).also { told = it }
            // What is remembered and the lasting keys are not said here: of these the script asks by `verifier-remembered`, and nobody for a key.
            when (now) {
                is Told.NotMade -> say("told ${now.result}")
                is Told.First -> say("told First mayRemember=${now.mayRemember}")
                is Told.NoChange -> say("told NoChange newer=${now.newer} isWritten=${now.isWritten}")
                is Told.Changed -> say("told Changed ${now.differences} mayRemember=${now.mayRemember}")
                is Told.NotRecognised -> say("told NotRecognised why=${now.why} ${now.differences} mayRemember=${now.mayRemember}")
            }
        }
    }

    private fun alter(context: Context) {
        val place = SealedPhones.of(context)
        val phones = (place.read() as? Held.Phones)?.phones ?: return say("altered none")
        // The next month's patch, over the year's end too.
        fun later(month: Int) = if (month % 100 == 12) month + 89 else month + 1
        val altered = phones.map { phone -> phone.copy(state = phone.state.copy(osPatchLevel = phone.state.osPatchLevel?.let(::later))) }
        say("altered ${if (altered != phones && place.write(altered)) phones.size else 0}")
    }

    private fun remembered(context: Context) = when (val held = RememberedPhones(context).held()) {
        is Held.Phones -> {
            say("remembered ${held.phones.size}")
            held.phones.forEach { say("phone ${it.number} way=${it.key.way} first=${it.first} last=${it.last} ${it.state}") }
        }
        Held.Closed, Held.Lost -> say("remembered $held")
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
