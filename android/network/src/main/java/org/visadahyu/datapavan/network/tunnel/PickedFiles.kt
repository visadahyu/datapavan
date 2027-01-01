package org.visadahyu.datapavan.network.tunnel

import java.security.MessageDigest

/**
 * The file a configuration was added from, for the button that deletes it (ADR 0072, decision 1): its document's address, its
 * name and a SHA-256 of the bytes that were read. In memory alone: never in a saved state, a file, the log or a dump, and its
 * words say nothing of it ([toString]).
 */
class PickedFile private constructor(
    /** The document's address, as Android's documents screen gave it. */
    val address: String,
    /** Its name for a sentence ([shownName]), or null where it has none to show. */
    val name: String?,
    private val hash: ByteArray,
    /** What it was picked in ([PickedFiles.era]): once that is over, it is not remembered any more. */
    internal val era: Any?,
) {
    /** What came of a deletion, as far as it is known: Android takes the leave to look back with the file. */
    enum class Deletion {
        /** Android said that it deleted it. */
        DELETED,

        /** What stands there now is not what was read: left alone. */
        ANOTHER,

        /** It could not be read again or Android did not say that it deleted it: it may stand there still. */
        NOT_CONFIRMED,
    }

    /**
     * Deletes the file, and only the very one that was read: its place still allows it ([mayDelete]), its bytes are [read] once
     * more and are the same, and then [delete] asks Android, which answers true or throws. Never on the main thread.
     */
    fun delete(mayDelete: () -> Boolean, read: () -> DocumentRead.Result, delete: () -> Boolean): Deletion {
        if (!mayDelete()) return Deletion.NOT_CONFIRMED
        when (val again = read()) {
            is DocumentRead.Result.Bytes -> {
                val same = MessageDigest.isEqual(hash, sha256(again.bytes))
                again.bytes.fill(0)
                if (!same) return Deletion.ANOTHER
            }
            DocumentRead.Result.TooLong -> return Deletion.ANOTHER
            DocumentRead.Result.TooSlow, DocumentRead.Result.Unreadable -> return Deletion.NOT_CONFIRMED
        }
        return try {
            if (delete()) Deletion.DELETED else Deletion.NOT_CONFIRMED
        } catch (e: Exception) {
            // A provider refuses in many ways, as at a read ([DocumentRead]); a FileNotFoundException is one of them.
            Deletion.NOT_CONFIRMED
        }
    }

    override fun toString(): String = "PickedFile"

    companion object {
        /** The longest name shown, in characters: the start and the end of a longer one. */
        const val NAME_LENGTH = 64
        private const val NAME_END = 16

        /**
         * Android's own places for files on the phone itself. A cloud folder's provider may say of its files that they can be
         * deleted, and would delete them on its server, for every device (ADR 0072, decision 1).
         */
        private val LOCAL = setOf(
            "com.android.providers.downloads.documents",
            "com.android.externalstorage.documents",
            "com.android.providers.media.documents",
        )

        /** The file at [address], read as [bytes], which stay the caller's; [era] is [PickedFiles.era] as it was picked. */
        fun of(address: String, name: String?, bytes: ByteArray, era: Any?) = PickedFile(address, shownName(name), sha256(bytes), era)

        /**
         * Whether a chosen document may be deleted: its [authority] is exactly one of Android's own three, so that one with
         * another user's number before it ("10@...", as of a work profile) is none; its address is a [document]'s; a
         * [systemApp] answers for that authority; and the document's own flags allow it ([supportsDelete]). Asked in this
         * order, so that nothing is asked of any other place.
         */
        fun mayDelete(authority: String?, document: () -> Boolean, systemApp: (String) -> Boolean, supportsDelete: () -> Boolean): Boolean =
            authority != null && authority in LOCAL && document() && systemApp(authority) && supportsDelete()

        /**
         * A file's own name for a sentence: what whoever wrote the file chose, so no line break, control or direction mark
         * stays in it, spaces are made one, and of one longer than [NAME_LENGTH] its start and its end are shown; null where
         * nothing is left of it.
         */
        fun shownName(name: String?): String? {
            val kept = buildString {
                for (c in name.orEmpty()) {
                    when {
                        c.isWhitespace() || Character.isSpaceChar(c) -> if (isNotEmpty() && last() != ' ') append(' ')
                        Character.isISOControl(c) || Character.getType(c) == Character.FORMAT.toInt() -> Unit
                        else -> append(c)
                    }
                }
            }.trim()
            if (kept.length <= NAME_LENGTH) return kept.ifEmpty { null }
            // Not between the two halves of a character outside the basic plane.
            var start = NAME_LENGTH - NAME_END - 1
            if (Character.isHighSurrogate(kept[start - 1])) start--
            var end = kept.length - NAME_END
            if (Character.isLowSurrogate(kept[end])) end++
            return kept.substring(0, start) + "…" + kept.substring(end)
        }

        private fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)
    }
}

/**
 * The files that the network screen remembers, each with the configuration saved from it (ADR 0072, decision 1), and when the
 * button that deletes one may stand: after the first handshake of that very configuration. In the screen's model alone, and
 * gone with the screen ([end]), with the configuration, and with what else ends a request to Android ([forget]). Main thread
 * only.
 */
class PickedFiles {
    /** What the engine took last for a slot: which writing of its text ([TunnelStore.mark]), and when. */
    class Taken(val mark: Any?, val at: Long)

    private class Kept(val file: PickedFile, val mark: Any) {
        var answered = false
    }

    private val kept = mutableMapOf<Int, Kept>()

    /** What a file is picked in now, or null once the screen is gone: a file picked before a [forget] is not remembered after it. */
    var era: Any? = Any()
        private set

    /**
     * A configuration was saved in [slot], its text's writing known by [mark] ([TunnelStore.mark]): from [file], or from
     * anything else, a picture, a photo or a place that does not delete, with null. Only the last counts.
     */
    fun saved(slot: Int, file: PickedFile?, mark: Any?) {
        kept.remove(slot)
        if (file != null && mark != null && file.era != null && file.era === era) kept[slot] = Kept(file, mark)
    }

    /**
     * The engine's state of [slot]: its session's handshake [handshakeMs] ago, or null for none, at [now], on the clock of
     * [Taken.at]. It counts where the engine holds the very text that was saved from the file ([taken]) and the handshake came
     * after it took it: a slot whose configuration was replaced has the tunnel of before, and its handshakes, until then.
     */
    fun saw(slot: Int, taken: Taken?, handshakeMs: Long?, now: Long) {
        val of = kept[slot] ?: return
        if (taken == null || taken.mark !== of.mark) return
        if (handshakeMs != null && now - handshakeMs >= taken.at) of.answered = true
    }

    /**
     * The file of [slot] that the button deletes, or null where no button stands. [mark] is its text's last writing now: where
     * another one came since, from another screen as from this, the file is that configuration's no more.
     */
    fun standing(slot: Int, mark: Any?): PickedFile? = kept[slot]?.takeIf { it.answered && it.mark === mark }?.file

    /** [standing], to be deleted now: remembered no more, for any slot, whatever comes of it. */
    fun take(slot: Int, mark: Any?): PickedFile? = standing(slot, mark)?.also { file -> kept.values.removeIf { it.file.address == file.address } }

    /** The configurations there are: a file of any other is forgotten. */
    fun only(slots: Collection<Int>) {
        kept.keys.retainAll(slots.toSet())
    }

    /** Everything remembered is forgotten, and a file picked before is not remembered any more. */
    fun forget() {
        kept.clear()
        era = Any()
    }

    /** The screen is gone for good. */
    fun end() {
        kept.clear()
        era = null
    }
}
