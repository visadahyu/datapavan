package org.visadahyu.datapavan.record

import android.content.Context
import java.io.File
import org.visadahyu.datapavan.safety.LockedFile
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.Stores

/**
 * What the person said in the app to showing Android's record (ADR 0060, decision 4), and whether Datapavan was ever seen to hold the
 * permission: two words in a file of their own that both processes read. The permission alone shows nothing: somebody else may have
 * given it, and it can be stopped here without a computer.
 *
 * Kept under ADR 0047's profile, since it tells no more than the permission, which a search finds in Android's settings anyway; every
 * full wipe deletes it.
 */
data class RecordChoice(val answer: Answer = Answer.NONE, val seen: Boolean = false) {
    enum class Answer(internal val word: String) {
        /** Nobody was asked, or the permission went after the answer. */
        NONE("none"),
        YES("yes"),
        NO("no"),
    }

    /** What the screens say of the mode; what is shown of the record hangs on [ON] alone. */
    enum class State {
        /** The permission is not held, and was never seen to be. */
        NEVER,

        /** Held, and nobody said yes or no yet. */
        GIVEN,
        ON,

        /** Held, and the person chose not to show it. */
        OFF,

        /** Held and chosen, and this phone does not give the record. */
        CLOSED,

        /** It was held and is not any more, until that was read once ([read]). */
        GONE,
    }

    /**
     * This with the permission [held] now: the answer goes with the permission, so that who gives it again without the person's
     * knowledge has not their yes.
     */
    fun with(held: Boolean): RecordChoice = when {
        held -> copy(seen = true)
        else -> copy(answer = Answer.NONE)
    }

    /** The state, with the permission [held] now, and [last] the last answer of Android's record, null where it was not asked yet. */
    fun state(held: Boolean, last: RecordAnswer? = null): State = when {
        !held -> if (seen) State.GONE else State.NEVER
        answer == Answer.NONE -> State.GIVEN
        answer == Answer.NO -> State.OFF
        last == RecordAnswer.Refused || last == RecordAnswer.Unknown -> State.CLOSED
        else -> State.ON
    }

    internal fun encode(): ByteArray = "${answer.word} ${if (seen) SEEN else UNSEEN}".toByteArray(Charsets.US_ASCII)

    companion object {
        private const val SEEN = "seen"
        private const val UNSEEN = "unseen"

        /** The file's two words; anything else, or no file, is nothing said: then nothing is read. */
        internal fun decode(bytes: ByteArray?): RecordChoice {
            val words = bytes?.toString(Charsets.US_ASCII)?.trim()?.split(' ').orEmpty()
            val answer = Answer.entries.firstOrNull { it.word == words.getOrNull(0) }
            if (words.size != 2 || answer == null || words[1] != SEEN && words[1] != UNSEEN) return RecordChoice()
            return RecordChoice(answer, words[1] == SEEN)
        }

        private fun file(context: Context) = LockedFile(
            File(context.noBackupFilesDir, Stores.RECORD.name),
            File(context.noBackupFilesDir, Stores.RECORD_LOCK.name),
            Profile.atomicIo,
        )

        /** The choice as it stands with the permission held or not now; written where that changed it. */
        fun now(context: Context): RecordChoice = settle(file(context), AndroidRecord.permitted(context))

        internal fun settle(file: LockedFile, held: Boolean): RecordChoice {
            val stored = decode(file.read())
            if (stored.with(held) == stored) return stored
            return change(file) { it.with(held) }
        }

        /** The permission is not held: what was said goes with it, where anything was. Nothing is written where there is no file. */
        internal fun lost(context: Context) {
            if (File(context.noBackupFilesDir, Stores.RECORD.name).exists()) now(context)
        }

        /** Whether the person said yes, and the permission did not go since. */
        internal fun yes(context: Context): Boolean = now(context).answer == Answer.YES

        /** Keeps what the person said: [show] the record, or stop showing it. */
        fun choose(context: Context, show: Boolean): RecordChoice = choose(file(context), show, AndroidRecord.permitted(context))

        internal fun choose(file: LockedFile, show: Boolean, held: Boolean): RecordChoice =
            change(file) { it.copy(answer = if (show) Answer.YES else Answer.NO).with(held) }

        /** The person read that the permission is gone ([State.GONE]): from now on it is one that was never held. */
        fun read(context: Context) = read(file(context), AndroidRecord.permitted(context))

        internal fun read(file: LockedFile, held: Boolean) {
            if (!held) change(file) { RecordChoice() }
        }

        /** Nothing said and nothing seen is no file. */
        private fun change(file: LockedFile, to: (RecordChoice) -> RecordChoice): RecordChoice {
            var after = RecordChoice()
            file.update { bytes ->
                after = to(decode(bytes))
                after.takeIf { it != RecordChoice() }?.encode()
            }
            return after
        }
    }
}
