package org.visadahyu.datapavan.ui

import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.verifier.Question
import java.io.File

/** How the digits of a question are typed, shown and said. */
class SecondPhonePicturesTest {
    @Test
    fun `digits stand in groups of four, three to a line, while they are typed, and the cursor finds its place both ways`() {
        for ((typed, shown) in listOf("" to "", "1" to "1", "1234" to "1234", "12345" to "1234 5", "123456789" to "1234 5678 9", "1234567890123" to "1234 5678 9012\n3", "1234567890123456789012345678" to "1234 5678 9012\n3456 7890 1234\n5678", "\u06f1\u06f2\u06f3\u06f4\u06f5" to "1234 5", "\u0661\u0662\u0663\u0664\u0665" to "1234 5")) {
            val transformed = GroupedDigits.filter(AnnotatedString(typed))
            assertEquals(shown, transformed.text.text)
            for (at in 0..typed.length) {
                val there = transformed.offsetMapping.originalToTransformed(at)
                assertEquals("$typed $at", typed.take(at).map(Char::digitToInt), shown.take(there).filter(Char::isDigit).map(Char::digitToInt))
                assertEquals("$typed $at and back", at, transformed.offsetMapping.transformedToOriginal(there))
            }
            for (at in 0..shown.length) assertEquals("$shown $at", shown.take(at).count(Char::isDigit), transformed.offsetMapping.transformedToOriginal(at))
        }
    }

    /**
     * What a screen shows and no test here lays out, held to how it is written: each button is one of two kinds, which stand one below the other and grow
     * with their words, so that text at 200 per cent cuts none; each has its words as its name; nothing cuts a text; and the pictures, which are codes, have
     * a name too, the answer's with which of how many it is.
     */
    @Test
    fun `every button grows with its words, and every code has a name`() {
        val pages = File("src/main/java/org/visadahyu/datapavan/ui/SecondPhoneScreens.kt").readText()
        val pictures = File("src/main/java/org/visadahyu/datapavan/ui/SecondPhonePictures.kt").readText()
        for (kind in listOf("Button", "OutlinedButton")) {
            val made = Regex("""(?<![A-Za-z])$kind\(.*""").findAll(pages).map { it.value }.toList()
            assertEquals(listOf("$kind(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(tag)) { ButtonWords(stringResource(words)) }"), made)
        }
        // On two lines, as at 200 per cent, in the middle as on one.
        assertTrue("internal fun ButtonWords(words: String) = Text(words, style = LocalTextStyle.current.copy(textAlign = TextAlign.Center))\n" in pages)
        // The memory's lists have two kinds of their own, as high and as wide.
        val lists = File("src/main/java/org/visadahyu/datapavan/ui/SecondPhoneMemory.kt").readText()
        assertTrue("OutlinedButton(onClick = onClick, enabled = enabled, modifier = modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(tag)) { ButtonWords(words) }\n" in lists)
        assertTrue("TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(\"second-forget-all\")) { ButtonWords(" in lists)
        for (cut in listOf("maxLines", "TextOverflow", "IconButton", ".height(", ".width(")) assertFalse(cut, cut in lists)
        // Digits are spelled in both places where they stand to be compared.
        assertTrue("val spoken = stringResource(item.words, spokenDigits(item.digits))\n" in lists && "contentDescription = spoken })\n}\n" in lists)
        assertEquals(2, Regex("""contentDescription = spoken""").findAll(lists).count())
        // The way back, and the two ways in: Material's own height for a finger, and as wide as their words.
        assertEquals(3, Regex("""\bTextButton\(onClick = .*Modifier\.testTag\("[a-z-]+"\)\) \{ Text\(stringResource\(R\.string\.[a-z_]+\)\) \}""").findAll(pages).count())
        assertEquals(3, Regex("""\bTextButton\(""").findAll(pages).count())
        for (cut in listOf("maxLines", "TextOverflow", "singleLine", "IconButton", ".height(", ".width(", "contentDescription")) assertFalse(cut, cut in pages + pictures)
        assertEquals(2, Regex("""\bCodePicture\(""").findAll(pages).count())
        assertTrue("stringResource(R.string.second_code_of, codes.at + 1, codes.count)" in pages && "CodePicture(codes.code, name, " in pages)
        assertTrue("CodePicture(code, stringResource(R.string.second_ask_code), " in pages)
    }

    @Test
    fun `a screen reader says each digit, and pauses where a group ends`() {
        assertEquals("1 2 3 4, 5 6 7 8, 9", spokenDigits("123456789"))
        val question = Question.ask()
        assertEquals(question.digits, spokenDigits(question.digits).filter(Char::isDigit))
    }
}
