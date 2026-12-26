package org.visadahyu.datapavan.record

import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.lang.reflect.InvocationTargetException

/** What came of one question to Android's record. Only [Read] has accesses, and only [AndroidRecord] makes one. */
sealed interface RecordAnswer {
    /** The record, read with the permission held before the question and after it. None in it is "Android recorded none". */
    sealed interface Read : RecordAnswer {
        val op: RecordedOp
        val accesses: List<RecordedAccess>

        /** When it was read, by the wall clock: from just before the question to just after the answer. */
        val asked: Long
        val read: Long
    }

    /** Nothing was asked, or nothing of the answer is told: the permission is not held, or nobody said yes in the app ([RecordChoice]). */
    data object NotHeld : RecordAnswer

    /** Held, and Android refused all the same. */
    data object Refused : RecordAnswer

    /** Held, and this phone knows no such question, or its answer has not the methods that Android's has. */
    data object Unknown : RecordAnswer

    /** Held, and there was no answer this time, or one to another question. */
    data object Failed : RecordAnswer
}

private class ReadRecord(
    override val op: RecordedOp,
    override val accesses: List<RecordedAccess>,
    override val asked: Long,
    override val read: Long,
) : RecordAnswer.Read

/**
 * Android's own record of each app's last use of the microphone, the cameras and the clipboard (ADR 0060, decision 4), and the one
 * place that names its permission and its calls (scripts/check-record.py).
 *
 * **Whether it may ask is never told from what comes back:** without the permission Android 12 and later answer with the caller's own
 * entries, which would read as "no app used the microphone". So [held] is asked before each question and again after it, since a
 * permission taken back in between would give the same.
 */
class AndroidRecord internal constructor(
    private val sdk: Int,
    private val held: () -> Boolean,
    private val clock: () -> Long,
    /** `getPackagesForOps(String[])`: every app's entries. */
    private val ofAll: (ops: Array<String>) -> Any?,
    /** `getOpsForPackage(int, String, String...)`: one app's. */
    private val ofOne: (uid: Int, app: String, ops: Array<String>) -> Any?,
) {
    /** Every app's accesses of [op], those of the phone's other users among them: who shows any of it leaves those out. */
    fun all(op: RecordedOp): RecordAnswer = ask(op) { ofAll(arrayOf(op.op)) }

    /** [app]'s alone, of the user and the identity that [uid] is; where a phone does not answer for one app, picked from all. */
    fun of(app: String, uid: Int, op: RecordedOp): RecordAnswer {
        val answer = ask(op) { ofOne(uid, app, arrayOf(op.op)) }
        val whole = if (answer == RecordAnswer.Refused || answer == RecordAnswer.Unknown) all(op) else answer
        if (whole !is RecordAnswer.Read) return whole
        return ReadRecord(op, whole.accesses.filter { it.app == app && it.uid == uid }, whole.asked, whole.read)
    }

    private fun ask(op: RecordedOp, question: () -> Any?): RecordAnswer {
        if (!held()) return RecordAnswer.NotHeld
        val answer = try {
            val asked = clock()
            val given = question()
            val read = clock()
            ReadRecord(op, UseRecord.accesses(given, op, sdk, asked, read), asked, read)
        } catch (e: InvocationTargetException) {
            when (e.targetException) {
                is SecurityException -> RecordAnswer.Refused
                // Android 10 and 11 look an operation up by its name and trip over one that they do not know.
                is IllegalArgumentException, is NullPointerException -> RecordAnswer.Unknown
                else -> RecordAnswer.Failed
            }
        } catch (e: NoSuchMethodException) {
            RecordAnswer.Unknown
        } catch (e: ReflectiveOperationException) {
            RecordAnswer.Failed
        } catch (e: RuntimeException) {
            // Something else than the entries asked for: never taken for an empty record.
            RecordAnswer.Failed
        }
        return if (held()) answer else RecordAnswer.NotHeld
    }

    companion object {
        /** Android's name of it, which `Manifest.permission` does not list for an app: only a computer's `adb` can give it. */
        const val PERMISSION = "android.permission.GET_APP_OPS_STATS"

        /** Whether Datapavan holds the permission now. */
        fun permitted(context: Context): Boolean = context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

        /** Whether the record may be read now: the permission is held, and the person said yes in the app. */
        fun on(context: Context): Boolean {
            if (permitted(context)) return RecordChoice.yes(context).also { lost = false }
            // The yes goes with it, as soon as a process sees that it is gone: once, since most phones never had it.
            if (!lost) RecordChoice.lost(context)
            lost = true
            return false
        }

        /** Whether this process saw that the permission is not held. */
        @Volatile
        private var lost = false

        /** The record as the person allowed it: nothing is asked without the permission, and nothing before the yes in the app. */
        fun of(context: Context): AndroidRecord {
            val ops = context.getSystemService(AppOpsManager::class.java)
            return AndroidRecord(
                sdk = Build.VERSION.SDK_INT,
                held = { on(context) },
                clock = System::currentTimeMillis,
                ofAll = { names -> everyApp(ops, names) },
                ofOne = { uid, app, names -> oneApp(ops, uid, app, names) },
            )
        }

        // System APIs on every version since Android 10, and so open to an app's reflection under the rules on hidden ones.
        @SuppressLint("PrivateApi", "DiscouragedPrivateApi", "SoonBlockedPrivateApi", "BlockedPrivateApi")
        private fun everyApp(ops: AppOpsManager, names: Array<String>): Any? =
            AppOpsManager::class.java.getMethod("getPackagesForOps", Array<String>::class.java).invoke(ops, names)

        @SuppressLint("PrivateApi", "DiscouragedPrivateApi", "SoonBlockedPrivateApi", "BlockedPrivateApi")
        private fun oneApp(ops: AppOpsManager, uid: Int, app: String, names: Array<String>): Any? =
            AppOpsManager::class.java.getMethod("getOpsForPackage", Int::class.javaPrimitiveType, String::class.java, Array<String>::class.java)
                .invoke(ops, uid, app, names)
    }
}
