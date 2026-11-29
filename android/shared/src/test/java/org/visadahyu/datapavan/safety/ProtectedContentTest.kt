package org.visadahyu.datapavan.safety

import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertEquals
import org.junit.Test

/** The helpers of W9's part 1, decision 7: the keyboard's flag and the clipboard's extra (Recents is the emulator's). */
class ProtectedContentTest {
    /** The flag is added to what a field asked for, never in its place. */
    @Test
    fun the_keyboard_is_asked_not_to_learn() {
        val attributes = EditorInfo().apply { imeOptions = EditorInfo.IME_ACTION_DONE }
        noLearning(attributes)
        assertEquals(EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING, attributes.imeOptions)
        noLearning(attributes)
        assertEquals(EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING, attributes.imeOptions)
    }

    /** Android 13's constant has the same name that Android 10 to 12 read as a plain string. */
    @Test
    fun the_sensitive_extra_has_one_name() {
        assertEquals("android.content.extra.IS_SENSITIVE", SensitiveCopy.EXTRA_BEFORE_33)
    }
}
