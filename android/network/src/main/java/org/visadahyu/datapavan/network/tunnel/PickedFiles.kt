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
    /** Its name as shown ([shownName]), or null where it has none to show. */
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

    /** Whether [other] is the same file: the same bytes at the same place. */
    internal fun sameAs(other: PickedFile): Boolean = address == other.address && MessageDigest.isEqual(hash, other.hash)

    override fun toString(): String = "PickedFile"

    companion object {
        /** The longest name shown, in characters as a reader counts them: the start and the end of a longer one. */
        const val NAME_LENGTH = 64
        private const val NAME_END = 16

        /** Android's own two places whose documents say where their file lies. */
        private const val DOWNLOADS = "com.android.providers.downloads.documents"
        private const val STORAGE = "com.android.externalstorage.documents"

        /** How the ids of [STORAGE]'s documents begin on the phone's own volume; a card's or a stick's begin with its number. */
        private val OWN_VOLUME = listOf("primary:", "home:")

        /**
         * Where an opened file lies in the phone's own storage, by each name that Android's providers open it under: the apps' own,
         * the views of it that Android mounts for its processes (MediaProvider opens under `/mnt/user/0/`), and the folder beneath.
         * A card or a stick stands there by its number in the place of `emulated`, or under `/mnt/media_rw/`.
         */
        private val OWN_STORAGE = Regex("^/(storage|mnt/(user|runtime|pass_through|installer|androidwritable)/[^/]+)/emulated/|^/data/media/")

        /** The file at [address], read as [bytes], which stay the caller's; [era] is [PickedFiles.era] as it was picked. */
        fun of(address: String, name: String?, bytes: ByteArray, era: Any?) = PickedFile(address, shownName(name), sha256(bytes), era)

        /**
         * Whether a chosen document may be deleted: it lies in the phone's own storage, and Android's own provider answers for it.
         * - Its [authority] is exactly one of Android's two, so that one with another user's number before it ("10@...", as of a
         *   work profile) is none. A cloud folder's provider may say of its files that they can be deleted, and would delete them on
         *   its server, for every device. Android's provider for media is left out, since its ids do not say which volume holds a file.
         * - It is a [document], known by its id, or null where the address is no document's; a [systemApp] answers for that
         *   authority; and the document's own flags allow it ([supportsDelete]).
         * - It is on no card and no stick: [STORAGE]'s ids name the volume, and [DOWNLOADS], which lists a card's files too, is
         *   asked for the file itself, whose [link] says where it lies. Where that cannot be read, or names a place not known
         *   here, the file counts as elsewhere.
         *
         * Asked in this order, so that nothing is asked of any other place (ADR 0072, decision 1).
         */
        fun mayDelete(authority: String?, document: () -> String?, systemApp: (String) -> Boolean, supportsDelete: () -> Boolean, link: () -> String?): Boolean {
            val place = authority?.takeIf { it == DOWNLOADS || it == STORAGE } ?: return false
            val id = document() ?: return false
            if (!systemApp(place) || !supportsDelete()) return false
            return if (place == STORAGE) OWN_VOLUME.any(id::startsWith) else link()?.let(OWN_STORAGE::containsMatchIn) == true
        }

        /** Letters and signs that show as nothing: the Hangul fillers and the empty Braille pattern. */
        private val BLANK = setOf(0x115F, 0x1160, 0x3164, 0xFFA0, 0x2800)

        /** What shows as nothing, moves the letters around it, or has no shape that every phone knows. */
        private val UNSEEN = setOf(Character.CONTROL, Character.FORMAT, Character.SURROGATE, Character.PRIVATE_USE, Character.UNASSIGNED)

        /** What is drawn onto the letter before it. Many in a row would reach into the lines above and below. */
        private val MARKS = setOf(Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.COMBINING_SPACING_MARK)
        private const val MARKS_IN_A_ROW = 2

        /**
         * A file's own name as shown, on a line of its own: what whoever wrote the file chose. No line break, control or direction
         * mark and nothing unseen stays in it, spaces are made one, a letter keeps [MARKS_IN_A_ROW] marks, and of a name longer
         * than [NAME_LENGTH] its start and its end are shown; null where no letter, digit or sign is left.
         */
        fun shownName(name: String?): String? {
            val space = ' '.code
            val kept = mutableListOf<Int>()
            var marks = 0
            for (c in name.orEmpty().codePoints().toArray()) {
                val type = Character.getType(c).toByte()
                when {
                    Character.isWhitespace(c) || Character.isSpaceChar(c) || c in BLANK -> if (kept.isNotEmpty() && kept.last() != space) kept += space
                    type in UNSEEN -> Unit
                    type in MARKS -> if (kept.isNotEmpty() && kept.last() != space && marks < MARKS_IN_A_ROW) {
                        kept += c
                        marks++
                    }
                    else -> {
                        kept += c
                        marks = 0
                    }
                }
            }
            if (kept.lastOrNull() == space) kept.removeAt(kept.lastIndex)
            if (kept.isEmpty()) return null
            val shown = if (kept.size <= NAME_LENGTH) kept else {
                // No mark of the end part is left to be drawn onto the "…".
                kept.take(NAME_LENGTH - NAME_END - 1) + '…'.code + kept.takeLast(NAME_END).dropWhile { Character.getType(it).toByte() in MARKS }
            }
            return shown.toIntArray().let { String(it, 0, it.size) }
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

    /**
     * [file], to be deleted now, as the user answered of that one: null where the button of [slot] is another file's by now, or
     * none's. It is remembered no more, for any slot, whatever comes of it; another file at the same place still is.
     */
    fun take(slot: Int, mark: Any?, file: PickedFile): PickedFile? =
        standing(slot, mark)?.takeIf { it === file }?.also { kept.values.removeIf { of -> of.file.sameAs(file) } }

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
