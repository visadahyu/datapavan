package org.visadahyu.datapavan.network.tunnel

import java.io.FileNotFoundException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The button that deletes the file a configuration was added from (ADR 0072, decision 1): where it may stand, when, and what it
 * deletes. Each line of the rule has a mutant in the strategy repository's `mutants-unit-1.py`.
 */
class PickedFilesTest {
    private val downloads = "com.android.providers.downloads.documents"
    private val address = "content://$downloads/document/msf%3A31"
    private val text = "[Interface]\nPrivateKey = yAnz5TF+lXXJte14tji3zlMNq+hd2rYUIgJBgB3fBmk=\n"
    private val files = PickedFiles()

    /** The writings of two configurations' texts, as the store marks them. */
    private val first = Any()
    private val second = Any()

    private fun picked(address: String = this.address, name: String? = "wg.conf") = PickedFile.of(address, name, text.toByteArray(), files.era)

    private fun may(authority: String?, document: Boolean = true, system: Boolean = true, flag: Boolean = true) =
        PickedFile.mayDelete(authority, { document }, { system }, { flag })

    private fun read(text: String) = DocumentRead.Result.Bytes(text.toByteArray())

    // Where.

    @Test
    fun only_androids_own_three_places_on_the_phone_count() {
        for (own in listOf(downloads, "com.android.externalstorage.documents", "com.android.providers.media.documents")) assertTrue(own, may(own))
        for (other in listOf(
            null, "", "org.nextcloud.documents", "com.google.android.apps.docs.storage", "com.android.mtp.documents", "com.android.providers.downloads",
            "org.example.$downloads", "$downloads.example", downloads.uppercase(),
        )) assertFalse("$other", may(other))
    }

    @Test
    fun an_address_of_another_user_does_not_count() {
        assertFalse(may("10@$downloads"))
        assertFalse(may("0@$downloads"))
    }

    @Test
    fun it_is_a_document_of_a_system_app_that_lets_it_be_deleted() {
        assertFalse("no document", may(downloads, document = false))
        assertFalse("no system app", may(downloads, system = false))
        assertFalse("no flag", may(downloads, flag = false))
    }

    @Test
    fun nothing_is_asked_of_another_place() {
        var asked = 0
        assertFalse(PickedFile.mayDelete("org.nextcloud.documents", { asked++ >= 0 }, { asked++ >= 0 }, { asked++ >= 0 }))
        assertEquals(0, asked)
        // The app that is asked about is the one that answers for this authority.
        PickedFile.mayDelete(downloads, { true }, { assertEquals(downloads, it); true }, { true })
    }

    // When.

    @Test
    fun the_button_comes_with_the_first_handshake_of_that_very_text() {
        val file = picked()
        files.saved(1, file, first)
        assertNull("saved", files.standing(1, first))
        files.saw(1, null, 5, 1_000)
        assertNull("not taken by the engine yet", files.standing(1, first))
        files.saw(1, PickedFiles.Taken(first, 2_000), null, 2_100)
        assertNull("taken, no handshake", files.standing(1, first))
        files.saw(1, PickedFiles.Taken(first, 2_000), 0, 2_200)
        assertSame(file, files.standing(1, first))
        // It stays once its session ended, the VPN went off, or the engine took the same writing again, as at the VPN's next start.
        for (later in listOf(PickedFiles.Taken(first, 2_000), null, PickedFiles.Taken(first, 800_000))) {
            files.saw(1, later, null, 900_000)
            assertSame(file, files.standing(1, first))
        }
    }

    @Test
    fun the_handshake_of_the_tunnel_before_does_not_count() {
        files.saved(1, picked(), second)
        // The slot's file was replaced: the engine still has the configuration of before, which even has a handshake after the saving.
        files.saw(1, PickedFiles.Taken(first, 1_000), 10, 5_000)
        assertNull("the text of before", files.standing(1, second))
        // The same text saved again: the engine keeps the tunnel, whose last handshake came before it took this writing.
        files.saw(1, PickedFiles.Taken(second, 5_000), 400, 5_300)
        assertNull("the handshake of before", files.standing(1, second))
        files.saw(1, PickedFiles.Taken(second, 5_000), 300, 5_300)
        assertNotNull(files.standing(1, second))
    }

    @Test
    fun another_configurations_handshake_does_not_count() {
        files.saved(1, picked(), first)
        files.saved(2, picked("content://$downloads/document/msf%3A32"), second)
        files.saw(2, PickedFiles.Taken(second, 1_000), 0, 2_000)
        assertNull(files.standing(1, first))
        assertNotNull(files.standing(2, second))
        assertNull("a slot with no file", files.standing(3, first))
    }

    private fun answered(slot: Int = 1, mark: Any = first, file: PickedFile = picked()) {
        files.saved(slot, file, mark)
        files.saw(slot, PickedFiles.Taken(mark, 1_000), 0, 2_000)
        assertNotNull(files.standing(slot, mark))
    }

    // Until when.

    @Test
    fun what_replaces_the_configuration_ends_it() {
        answered()
        files.saved(1, null, second)
        assertNull("from a picture", files.standing(1, second))
        answered()
        files.saved(1, null, first)
        assertNull("not only hidden by the mark: forgotten", files.standing(1, first))
        answered()
        // Saved from another file: that one's handshake is waited for.
        files.saved(1, picked(), second)
        assertNull(files.standing(1, second))
        answered()
        // Saved or removed from another screen, which has files of its own.
        assertNull("written since", files.standing(1, second))
        assertNull("removed since", files.standing(1, null))
        assertNull(files.take(1, second))
    }

    @Test
    fun a_configuration_removed_takes_its_file_along() {
        answered(1)
        answered(2, second)
        files.only(listOf(2))
        assertNull(files.standing(1, first))
        assertNotNull(files.standing(2, second))
    }

    @Test
    fun what_forgets_a_request_forgets_the_files() {
        answered()
        val waiting = picked()
        files.forget()
        assertNull(files.standing(1, first))
        // A file picked before, its confirmation still open or its saving under way.
        files.saved(1, waiting, first)
        files.saw(1, PickedFiles.Taken(first, 1_000), 0, 2_000)
        assertNull("picked before", files.standing(1, first))
        answered()
    }

    @Test
    fun nothing_is_remembered_past_the_screens_end() {
        answered()
        val waiting = picked()
        files.end()
        assertNull(files.standing(1, first))
        for (late in listOf(waiting, picked())) {
            files.saved(1, late, first)
            files.saw(1, PickedFiles.Taken(first, 1_000), 0, 2_000)
            assertNull(files.standing(1, first))
        }
    }

    @Test
    fun it_is_taken_once_and_for_every_configuration_of_that_file() {
        val file = picked()
        answered(1, first, file)
        answered(2, second)
        val other = Any()
        answered(3, other, picked("content://$downloads/document/msf%3A32"))
        assertSame(file, files.take(1, first))
        assertNull("a second tap", files.take(1, first))
        assertNull("the same file", files.standing(2, second))
        assertNotNull("another file", files.standing(3, other))
    }

    @Test
    fun it_is_not_taken_before_its_button_stands() {
        files.saved(1, picked(), first)
        assertNull(files.take(1, first))
        files.saw(1, PickedFiles.Taken(first, 1_000), 0, 2_000)
        assertNotNull("still remembered", files.take(1, first))
    }

    // The deletion.

    private var deletions = 0
    private fun delete(may: Boolean = true, read: DocumentRead.Result = read(text), answer: () -> Boolean = { true }) =
        picked().delete({ may }, { read }, { deletions++; answer() })

    @Test
    fun the_very_file_that_was_read_is_deleted() {
        assertEquals(PickedFile.Deletion.DELETED, delete())
        assertEquals(1, deletions)
    }

    @Test
    fun a_file_that_differs_is_left_alone() {
        for (other in listOf(read("$text# written anew\n"), read(text.replace('y', 'x')), read(""), DocumentRead.Result.TooLong)) {
            assertEquals(PickedFile.Deletion.ANOTHER, delete(read = other))
        }
        assertEquals(0, deletions)
    }

    @Test
    fun a_file_that_cannot_be_read_again_or_no_longer_allows_it_is_left_alone() {
        assertEquals(PickedFile.Deletion.NOT_CONFIRMED, delete(read = DocumentRead.Result.Unreadable))
        assertEquals(PickedFile.Deletion.NOT_CONFIRMED, delete(read = DocumentRead.Result.TooSlow))
        assertEquals(PickedFile.Deletion.NOT_CONFIRMED, delete(may = false))
        assertEquals(0, deletions)
    }

    @Test
    fun only_androids_own_yes_is_a_deletion() {
        assertEquals(PickedFile.Deletion.NOT_CONFIRMED, delete { false })
        assertEquals(PickedFile.Deletion.NOT_CONFIRMED, delete { throw FileNotFoundException("no such document") })
        assertEquals(PickedFile.Deletion.NOT_CONFIRMED, delete { throw SecurityException("no grant") })
        assertEquals(PickedFile.Deletion.NOT_CONFIRMED, delete { throw IllegalStateException("Failed to delete") })
    }

    @Test
    fun the_bytes_read_again_are_zeroed() {
        val again = text.toByteArray()
        delete(read = DocumentRead.Result.Bytes(again))
        assertTrue(again.all { it == 0.toByte() })
        val other = "$text#".toByteArray()
        delete(read = DocumentRead.Result.Bytes(other))
        assertTrue(other.all { it == 0.toByte() })
    }

    // Its name, and its words.

    @Test
    fun a_hostile_name_breaks_no_sentence() {
        assertEquals("wg-nl 12.conf", PickedFile.shownName("wg-nl 12.conf"))
        assertEquals("wg.conf", PickedFile.shownName("  wg.conf \n"))
        assertEquals("fnoc.gw a b", PickedFile.shownName("\u202Efnoc.gw\u2069 \n\n a\u2028b\u200F\u0007"))
        for (empty in listOf(null, "", "  ", "\n", "\u200F\u202E\u2066", "\u2029\u00A0")) assertNull(PickedFile.shownName(empty))
        val long = PickedFile.shownName("a".repeat(5_000) + "-the-end.conf")!!
        assertEquals(PickedFile.NAME_LENGTH, long.length)
        assertTrue(long, long.startsWith("aaaa") && long.endsWith("a-the-end.conf") && "…" in long)
        assertEquals("a".repeat(64), PickedFile.shownName("a".repeat(64)))
        // A character of two halves is kept whole or left out, wherever the cuts fall.
        for (before in 0..3) {
            val cut = PickedFile.shownName("a".repeat(before) + "\uD83D\uDE00".repeat(100) + "b".repeat(before))!!
            assertTrue(cut.length <= PickedFile.NAME_LENGTH)
            assertEquals("whole characters alone", cut, String(cut.toByteArray(Charsets.UTF_8), Charsets.UTF_8))
        }
    }

    @Test
    fun its_words_say_nothing_of_it() {
        assertEquals("PickedFile", picked().toString())
        answered()
        for (said in listOf(files.toString(), files.standing(1, first).toString())) assertFalse(said, "msf" in said || "wg" in said)
    }
}
