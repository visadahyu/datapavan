package org.visadahyu.datapavan.record

/**
 * What Datapavan may ask Android's own record of use (ADR 0060, decision 4), one operation a call and no other: never every
 * operation, never the calls' and the wake word's, which are a record of phone calls, and never their history. The clipboard's
 * is for an app's page alone, never for the network part, and says when, never what (scripts/check-record.py holds both).
 */
enum class RecordedOp(internal val op: String) {
    MICROPHONE("android:record_audio"),
    CAMERA("android:camera"),
    CLIPBOARD("android:read_clipboard"),
}

/**
 * One access of [app] by Android's record: its last in one [state] of the app and by one way of using it ([flag]). Its times are the
 * wall clock's as it was set then.
 *
 * Android keeps an access's beginning from version 11 on. On Android 10 it keeps the end of one that is over, and its length is
 * wrong where the app's state changed meanwhile: then, as for a use that has none, [began] is [ended].
 */
data class RecordedAccess(
    val app: String,
    val uid: Int,
    /** `AppOpsManager.UID_STATE_*`, 100 for a part of Android that always runs to 700 for an app kept in memory alone. */
    val state: Int,
    /** `AppOpsManager.OP_FLAG_*`. */
    val flag: Int,
    val began: Long,
    /** Where it [runs], the moment of the reading. */
    val ended: Long,
    /** Null where Android recorded none, or an impossible one. */
    val lengthMs: Long?,
    val runs: Boolean,
    /** An app's word at one moment that it used it, as any app may give of itself: Android marks it with a length of its own, and no use that went on has that. */
    val noted: Boolean = false,
) {
    /** Whether Android recorded it in the background: above `UID_STATE_FOREGROUND`. */
    val background: Boolean get() = state > FOREGROUND

    private companion object {
        const val FOREGROUND = 500
    }
}

/** The answer's shape, read through the methods that Android 10 to 17 have in common; pure, so that the JVM tests make answers up. */
internal object UseRecord {
    /**
     * The ways of use that are read: the app's own, and those that a part of Android took or gave for it
     * (`OP_FLAG_SELF`, `OP_FLAG_TRUSTED_PROXY`, `OP_FLAG_TRUSTED_PROXIED`), which Android's own dashboard counts. Entries Android
     * marks as untrusted are left out.
     */
    private val TRUSTED = listOf(1, 2, 8)
    private val UNTRUSTED = listOf(4, 16)

    /** `AppOpsManager.UID_STATE_*`, the same since Android 10. */
    private val STATES = listOf(100, 200, 300, 400, 500, 600, 700)

    /** The length of an access that is only noted, and never began or ended (`AppOpsService`, android10- to android17-release). */
    private const val NOTED = -1L

    /** What an access that runs may lack to the moment of the reading: as much as the clock may be set without a use's times being given up. */
    private const val REACH_MS = 500L

    private class Raw(val state: Int, val flag: Int, val time: Long, val length: Long)

    /**
     * The accesses in [answer] to a question for [op], an answer of `getPackagesForOps` or `getOpsForPackage` given between [asked]
     * and [read] by the wall clock, on Android [sdk]. An entry of another operation is an answer to a question not asked, and fails
     * the reading.
     */
    fun accesses(answer: Any?, op: RecordedOp, sdk: Int, asked: Long, read: Long): List<RecordedAccess> =
        (answer as List<*>?).orEmpty().filterNotNull().flatMap { app ->
            val name = call(app, "getPackageName") as String
            val uid = call(app, "getUid") as Int
            (call(app, "getOps") as List<*>).filterNotNull().flatMap { entry ->
                val answered = call(entry, "getOpStr") as String
                check(answered == op.op) { "asked for ${op.op}, answered $answered" }
                // From Android 11 an entry's accesses stand by the app's own tags; the tags' names are nobody's to see and are not read.
                val parts = if (sdk >= TAGS) (call(entry, "getAttributedOpEntries") as Map<*, *>).values.filterNotNull() else listOf(entry)
                parts.flatMap { of(it, name, uid, sdk, asked, read) }
            }
        }

    /** The accesses of one tag of an app. */
    private fun of(part: Any, name: String, uid: Int, sdk: Int, asked: Long, read: Long): List<RecordedAccess> {
        val kept = raw(part, TRUSTED)
        val running = if (call(part, "isRunning") as Boolean) running(part, kept, sdk, asked) else emptySet()
        return kept.map {
            val runs = it in running
            // On Android 10 nought is no length either: an app's state that changed leaves it (docs/spikes/2026-12-bh3-ops-record.md).
            val length = it.length.takeIf { ms -> ms > 0 || ms == 0L && sdk >= TAGS }
            val noted = it.length == NOTED || it.length < 0 && sdk >= TAGS
            when {
                runs -> RecordedAccess(name, uid, it.state, it.flag, it.time, maxOf(read, it.time), length ?: (read - it.time).coerceAtLeast(0), runs = true)
                sdk >= TAGS -> RecordedAccess(name, uid, it.state, it.flag, it.time, it.time + (length ?: 0), length, runs = false, noted)
                else -> RecordedAccess(name, uid, it.state, it.flag, it.time - (length ?: 0), it.time, length, runs = false, noted)
            }
        }
    }

    /**
     * Which of [kept] run, of a tag of which something runs: Android tells it for the tag, not for the access. One that runs reaches
     * the reading. If none does and an untrusted one does, none of them runs. If nothing reaches it, the clock was set meanwhile,
     * and the last begun is taken to run, so that no app is ruled out that may be using it. On Android 10 only an app's own can run.
     */
    private fun running(part: Any, kept: List<Raw>, sdk: Int, asked: Long): Set<Raw> {
        if (sdk < TAGS) return setOfNotNull(kept.filter { it.flag == 1 }.maxByOrNull { it.time })
        fun reaches(it: Raw) = it.length >= 0 && it.time + it.length >= asked - REACH_MS
        val reaching = kept.filter(::reaches)
        if (reaching.isNotEmpty()) return reaching.toSet()
        if (raw(part, UNTRUSTED).any(::reaches)) return emptySet()
        return setOfNotNull(kept.filter { it.length >= 0 }.maxByOrNull { it.time })
    }

    private fun raw(part: Any, flags: List<Int>): List<Raw> = STATES.flatMap { state ->
        flags.mapNotNull { flag ->
            val time = call(part, "getLastAccessTime", state, state, flag) as Long
            if (time <= 0) null else Raw(state, flag, time, call(part, "getLastDuration", state, state, flag) as Long)
        }
    }

    private fun call(target: Any, name: String, vararg args: Int): Any? =
        target.javaClass.getMethod(name, *Array<Class<*>>(args.size) { Int::class.javaPrimitiveType!! }).invoke(target, *args.toTypedArray())

    /** Android 11, API 30, which brought the tags and keeps an access's beginning. */
    private const val TAGS = 30
}
