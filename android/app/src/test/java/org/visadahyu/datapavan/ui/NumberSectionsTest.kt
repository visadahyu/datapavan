package org.visadahyu.datapavan.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.R
import java.io.File
import java.net.URI
import java.time.LocalDate

/** The page "Your number and your SIM" (ADR 0050, decision 3). Its words and sources are scripts/number-page.py's to hold. */
class NumberSectionsTest {
    private val parts = NUMBER_SECTIONS.flatMap { it.parts }

    @Test
    fun `what takes an SMS code's place comes in the ADR's order, a passkey first and SMS last`() {
        val section = NUMBER_SECTIONS.single { it.title == R.string.number_instead_title }
        assertEquals(
            listOf(R.string.number_instead_passkey, R.string.number_instead_app, R.string.number_instead_sms),
            section.parts.filterIsInstance<NumberPart.Item>().map { it.text },
        )
    }

    @Test
    fun `each messenger's step is followed by its own help page, over https`() {
        val own = mapOf(
            R.string.number_telegram to ("Telegram" to "telegram.org"),
            R.string.number_whatsapp to ("WhatsApp" to "faq.whatsapp.com"),
            R.string.number_signal to ("Signal" to "support.signal.org"),
        )
        for ((text, page) in own) {
            val next = parts[parts.indexOf(NumberPart.Item(text)) + 1] as NumberPart.HelpPage
            val address = URI(next.address)
            assertEquals(page, next.name to address.host)
            assertEquals("https", address.scheme)
        }
        assertEquals(own.size, parts.count { it is NumberPart.HelpPage })
    }

    @Test
    fun `the page says when the help pages were read, by a real date`() {
        val read = parts.filterIsInstance<NumberPart.ReadOn>().single()
        assertEquals(HELP_PAGES_READ, read.date)
        assertTrue(LocalDate.parse(read.date) >= LocalDate.of(2026, 12, 23))
    }

    @Test
    fun `each of the app's languages names the page of its own that the website has`() {
        val tags = File("src/main/res").listFiles().orEmpty().filter { it.name.startsWith("values") }.mapNotNull { values ->
            File(values, "strings.xml").takeIf { it.isFile }?.readText()
                ?.let { Regex("""<string name="text_language">([^<]+)</string>""").find(it)?.groupValues?.get(1) }
        }
        assertEquals(setOf("en", "fr", "de", "es", "ru", "zh-CN", "ar", "fa"), tags.toSet())
        for (tag in tags) {
            val folder = if (tag == "en") "" else tag.substringBefore('-') + "/"
            assertEquals("datapavan.org/${folder}your-number/", numberPageAddress(tag))
            assertTrue(tag, File("../../docs/site/${folder}your-number/index.html").isFile)
        }
        assertEquals("a language with no page of its own gets the English one", "datapavan.org/your-number/", numberPageAddress("zh-TW"))
    }

    @Test
    fun `the way to set the SIM's PIN comes after the warning about wrong tries and what to do next`() {
        val section = NUMBER_SECTIONS.single { it.title == R.string.number_pin_title }
        val care = listOf(R.string.number_pin_care, R.string.number_pin_after).map { NumberPart.Paragraph(it) }
        assertEquals(care + NumberPart.SecuritySettings, section.parts.takeLast(3))
    }
}
