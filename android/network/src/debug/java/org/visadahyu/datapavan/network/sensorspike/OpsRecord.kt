package org.visadahyu.datapavan.network.sensorspike

import java.lang.reflect.InvocationTargetException

/**
 * Debug builds only: BH3's spike of Android's own record of use (DESIGN §13.3, BH3; ADR 0060, decision 4), its pure
 * part, which the JVM tests drive with made-up answers ([org.visadahyu.datapavan.network.OpsSpike] asks Android on the
 * phone). Nothing of it is in a release build.
 *
 * What it may ask for is this list, one operation per call: the microphone's and the cameras', the calls' and the wake
 * word's (Android 12 and later), and the clipboard's (in the product, the audit's page only). Never every operation,
 * and never the operations' history.
 */
enum class RecordOp(val op: String) {
    MICROPHONE("android:record_audio"),
    CAMERA("android:camera"),
    CALL_MICROPHONE("android:phone_call_microphone"),
    CALL_CAMERA("android:phone_call_camera"),
    WAKE_WORD("android:record_audio_hotword"),
    CLIPBOARD("android:read_clipboard"),
    ;

    /** The operation's word in the dump: its name without `android:`. */
    val word: String get() = op.removePrefix("android:")

    companion object {
        /** The operations `op=a,b` among the dump's arguments names, or every one of the list where none is given. */
        fun asked(args: List<String>): List<RecordOp> {
            val words = args.filter { it.startsWith("op=") }.flatMap { it.removePrefix("op=").split(',') }
            return if (words.isEmpty()) entries else entries.filter { it.word in words }
        }

        /** The operation a session of [kind] is recorded under. */
        fun of(kind: SensorLog.Kind): RecordOp = if (kind == SensorLog.Kind.MIC) MICROPHONE else CAMERA
    }
}

/**
 * One app's entry for one operation, as Android's record gives it: whether it runs now, and for each state of the app
 * (`AppOpsManager.UID_STATE_*`) the time of its last access and that access's duration (for a running one, to now).
 *
 * [parts] are the same accesses told apart: by state, by who made them (`OP_FLAG_*`: the app itself, or one for it, as
 * Android's audio server is from Android 12) and by attribution tag (Android 11 and later). Android answers "the last
 * access of a state" with the one that **began** last, so that a short access hides a longer one that began before it and
 * ended after: an app could hide its recording by noting the operation for itself while it records.
 */
data class RecordEntry(
    val app: String,
    val uid: Int,
    val op: RecordOp,
    val mode: Int?,
    val running: Boolean,
    val foreground: Access?,
    val background: Access?,
    val states: List<Pair<Int, Access>>,
    val parts: List<Part> = emptyList(),
) {
    /** One access apart; [tag] is the place of its attribution tag among the entry's, never its name. */
    data class Part(val state: Int, val flag: Int, val tag: Int, val access: Access)

    /**
     * One access. [time] is its start while it runs, and after on Android 11 and later; on Android 10 an access that ended
     * is stamped with its end. [duration] is -1 where Android keeps none, and on Android 10 an impossible negative number
     * once the app's state changed while the operation ran (docs/spikes/2026-12-bh3-ops-record.md, Results).
     */
    data class Access(val time: Long, val duration: Long)

    /** The newest access of any state, or null where Android holds none (a mode set or a refusal only). */
    val newest: Access? get() = states.map { it.second }.maxByOrNull { it.time }
}

/**
 * Asks Android's record, one operation per call, and only where the app holds the grant: [granted] is
 * `checkSelfPermission`, read before every call, never inferred from an answer (without the grant Android 12 and later
 * answer with the caller's own entries, which would read as "no app used the microphone"). [byName] is
 * `getPackagesForOps(String[])`, a system API reached by reflection, and [byCode] its older form, `(int[])`, tried only
 * where the first is not there to call.
 */
class OpsReader(
    private val granted: () -> Boolean,
    private val byName: (Array<String>) -> Any?,
    private val byCode: (String) -> Any?,
) {
    /** What came of one question: [result] is `ok`, `not-granted`, `refused`, `unknown-op`, `hidden` or `failed`. */
    data class Answer(
        val op: RecordOp,
        val granted: Boolean,
        val result: String,
        val form: String,
        val entries: List<RecordEntry>,
        val error: String?,
    )

    /**
     * Asks for [op]. Without the grant it asks nothing and says so; [forced] asks all the same, for the spike's own
     * question of what Android then does, and its answer is never a result for the user.
     */
    fun ask(op: RecordOp, forced: Boolean = false): Answer {
        val holds = granted()
        if (!holds && !forced) return Answer(op, false, "not-granted", "-", emptyList(), null)
        var form = "String[]"
        return try {
            val answer = try {
                byName(arrayOf(op.op))
            } catch (e: NoSuchMethodException) {
                form = "int[]"
                byCode(op.op)
            }
            Answer(op, holds, "ok", form, entries(answer, op), null)
        } catch (e: NoSuchMethodException) {
            Answer(op, holds, "hidden", form, emptyList(), words(e))
        } catch (e: InvocationTargetException) {
            val cause = e.targetException
            val result = when (cause) {
                is SecurityException -> "refused"
                is IllegalArgumentException -> "unknown-op"
                // Android 10 and 11 look the name up in a map and unbox what is not there (run 50950026321).
                is NullPointerException -> "unknown-op"
                else -> "failed"
            }
            Answer(op, holds, result, form, emptyList(), words(cause))
        } catch (e: ReflectiveOperationException) {
            Answer(op, holds, "failed", form, emptyList(), words(e))
        } catch (e: RuntimeException) {
            // An answer of another shape than the one read here: said, never taken for an empty record.
            Answer(op, holds, "failed", form, emptyList(), words(e))
        }
    }

    companion object {
        /** `AppOpsManager.OP_FLAGS_ALL`: the app's own accesses and those made for it or by it for another. */
        const val FLAGS_ALL = 0x1f

        /** Each of those flags apart: `OP_FLAG_SELF`, trusted and untrusted proxy, trusted and untrusted proxied. */
        val FLAGS = listOf(1, 2, 4, 8, 16)

        /** `AppOpsManager.UID_STATE_*`, Android 10 and later: persistent to cached. */
        val STATES = listOf(100, 200, 300, 400, 500, 600, 700)

        private fun words(e: Throwable): String =
            (e.javaClass.simpleName + ":" + e.message.orEmpty()).replace(Regex("[^A-Za-z0-9._:-]+"), "_").take(160)

        private fun call(target: Any, name: String, vararg args: Int): Any? =
            target.javaClass.getMethod(name, *Array<Class<*>>(args.size) { Int::class.javaPrimitiveType!! }).invoke(target, *args.toTypedArray())

        private fun access(time: Any?, duration: Any?): RecordEntry.Access? =
            (time as Long).takeIf { it > 0 }?.let { RecordEntry.Access(it, (duration as? Long) ?: -1) }

        /** The accesses of an `OpEntry` apart; before Android 11, which has no attribution tags, those of the entry itself. */
        private fun parts(entry: Any): List<RecordEntry.Part> {
            val tagged = try {
                (call(entry, "getAttributedOpEntries") as Map<*, *>).entries.sortedBy { it.key?.toString().orEmpty() }.mapNotNull { it.value }
            } catch (e: NoSuchMethodException) {
                listOf(entry)
            }
            return tagged.flatMapIndexed { tag, attributed ->
                STATES.flatMap { state ->
                    FLAGS.mapNotNull { flag ->
                        access(call(attributed, "getLastAccessTime", state, state, flag), call(attributed, "getLastDuration", state, state, flag))
                            ?.let { RecordEntry.Part(state, flag, tag, it) }
                    }
                }
            }
        }

        /**
         * The entries of an answer: a list of `AppOpsManager.PackageOps`, each with its `OpEntry` list, read through the
         * methods both have on Android 10 and later. An entry of another operation than [op] is an answer to a question
         * not asked, and fails the reading.
         */
        fun entries(answer: Any?, op: RecordOp): List<RecordEntry> = (answer as List<*>?).orEmpty().filterNotNull().flatMap { app ->
            val name = call(app, "getPackageName") as String
            val uid = call(app, "getUid") as Int
            (call(app, "getOps") as List<*>).filterNotNull().map { entry ->
                val asked = call(entry, "getOpStr") as String
                check(asked == op.op) { "asked for ${op.op}, answered $asked" }
                RecordEntry(
                    app = name,
                    uid = uid,
                    op = op,
                    mode = call(entry, "getMode") as Int,
                    running = call(entry, "isRunning") as Boolean,
                    foreground = access(call(entry, "getLastAccessForegroundTime", FLAGS_ALL), call(entry, "getLastForegroundDuration", FLAGS_ALL)),
                    background = access(call(entry, "getLastAccessBackgroundTime", FLAGS_ALL), call(entry, "getLastBackgroundDuration", FLAGS_ALL)),
                    states = STATES.mapNotNull { state ->
                        access(call(entry, "getLastAccessTime", state, state, FLAGS_ALL), call(entry, "getLastDuration", state, state, FLAGS_ALL))
                            ?.let { state to it }
                    },
                    parts = parts(entry),
                )
            }
        }
    }
}

/**
 * The record over time, from readings one after another: a line for each entry that changed since the reading before,
 * with both readings' times, so that what the record held at any moment can be told from the lines, within the readings'
 * distance (lab/sensor-log/check_ops.py does). While an entry runs its duration grows at every reading, which is no
 * change. [name] gives the name an app may be shown by, or null where nothing of it may be shown (a phone's other app
 * whose last access is from before the observer's start).
 */
class OpsTimeline(private val name: (RecordEntry) -> String?) {
    private val last = HashMap<Pair<RecordOp, String>, RecordEntry>()
    private val readAt = HashMap<RecordOp, Long>()

    /** The changes of a reading of [op] at [time]. */
    fun read(time: Long, op: RecordOp, entries: List<RecordEntry>): List<String> {
        val before = readAt.put(op, time)
        val lines = mutableListOf<String>()
        val now = entries.mapNotNull { entry -> name(entry)?.let { it to entry } }.toMap()
        for ((shown, entry) in now) {
            val old = last.put(op to shown, entry)
            if (old == null || !same(old, entry)) {
                lines += "sensor-ops-change at=$time prev=${before ?: "-"} " + OpsFormat.entry(entry, shown)
            }
        }
        for (key in last.keys.filter { it.first == op && it.second !in now }) {
            last.remove(key)
            lines += "sensor-ops-change at=$time prev=${before ?: "-"} op=${op.word} app=${key.second} gone=true"
        }
        return lines
    }

    private fun same(a: RecordEntry, b: RecordEntry): Boolean = when {
        a.running != b.running || a.mode != b.mode -> false
        a.running -> a.states.map { it.first to it.second.time } == b.states.map { it.first to it.second.time } &&
            a.parts.map { it.copy(access = it.access.copy(duration = 0)) } == b.parts.map { it.copy(access = it.access.copy(duration = 0)) }
        else -> a.states == b.states && a.parts == b.parts
    }
}

/** The record's words in the dump (lab/sensor-log/check_ops.py reads them). */
object OpsFormat {
    private fun access(access: RecordEntry.Access?) = access?.let { "${it.time}:${it.duration}" } ?: "-"

    /** `states=` holds each state's last access as `STATE:TIME:DURATION`, comma-separated; `parts=`, `STATE/FLAG/TAG:TIME:DURATION`. */
    fun entry(entry: RecordEntry, shown: String): String =
        "op=${entry.op.word} app=$shown uid=${if (shown == entry.app) entry.uid else "-"} mode=${entry.mode ?: "-"} " +
            "running=${entry.running} fg=${access(entry.foreground)} bg=${access(entry.background)} " +
            "states=" + entry.states.joinToString(",") { "${it.first}:${access(it.second)}" }.ifEmpty { "-" } +
            " parts=" + entry.parts.joinToString(",") { "${it.state}/${it.flag}/${it.tag}:${access(it.access)}" }.ifEmpty { "-" }

    fun answer(answer: OpsReader.Answer, label: String, time: Long, pid: Int, forced: Boolean, tookUs: Long): String =
        "sensor-ops-read label=$label at=$time pid=$pid grant=${answer.granted} forced=$forced op=${answer.op.word} " +
            "result=${answer.result} form=${answer.form} took_us=$tookUs entries=${answer.entries.size}" +
            (answer.error?.let { " error=$it" } ?: "")

    /** The word of `label=...` among the dump's arguments, or `-`. */
    fun label(args: List<String>): String =
        args.firstOrNull { it.startsWith("label=") }?.removePrefix("label=")?.takeIf { it.matches(Regex("[A-Za-z0-9-]{1,60}")) } ?: "-"
}

/**
 * The names a phone's dump gives other apps in the record: the project's own and the run's named ones as they are, any
 * other `other1`, `other2` ... in the order seen, so that two of them stay two, and nothing at all of one whose last
 * access is from before [since] (the observer's start) and that does not run. On an emulator every app by its name.
 */
class OpsNames(private val redact: Boolean, private val named: Set<String>, private val since: Long) {
    private val others = LinkedHashMap<String, String>()

    fun of(entry: RecordEntry): String? {
        if (!redact || SensorFormat.redacted(entry.app, named) == entry.app) return entry.app
        val newest = entry.newest?.time ?: 0
        if (!entry.running && newest < since) return null
        return others.getOrPut(entry.app) { "other${others.size + 1}" }
    }
}
