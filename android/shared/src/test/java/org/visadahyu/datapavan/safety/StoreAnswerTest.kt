package org.visadahyu.datapavan.safety

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The question's answer stored in its order (W9 part 2's review O4): the edition hears of it right after it is written,
 * before "I'm not sure"'s screen of costs shows, so that Advanced's lock guards that screen, and its switch, from the
 * moment the profile turns on, not only once the user goes on from it.
 */
class StoreAnswerTest {
    @Test
    fun the_edition_hears_of_the_answer_before_any_screen_follows() {
        for (answer in ProfileAnswer.entries) {
            val said = mutableListOf<String>()
            storeAnswer(
                answer,
                write = { said += "write $it" },
                onStored = { said += "stored $it" },
                showUnsure = { said += "unsure" },
                onDone = { said += "done $it" },
            )
            val then = if (answer == ProfileAnswer.UNSURE) "unsure" else "done $answer"
            assertEquals(listOf("write $answer", "stored $answer", then), said)
        }
    }
}
