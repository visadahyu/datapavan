package org.visadahyu.datapavan.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.PrintWriter
import java.io.StringWriter

/** The debug build's switch of option B's prototype: which commands go to the engine, and which the dump refuses. */
class StandInsBTest {
    @Test
    fun theCommandsItTakes() {
        assertEquals("status", StandInsB.parse(emptyList()))
        assertEquals("status", StandInsB.parse(listOf("status")))
        assertEquals("clear", StandInsB.parse(listOf("clear")))
        for (mode in listOf("off", "auto", "forced-all")) {
            assertEquals("mode $mode", StandInsB.parse(listOf("mode", mode)))
        }
        assertEquals("fetch on", StandInsB.parse(listOf("fetch", "on")))
        assertEquals("fetch off", StandInsB.parse(listOf("fetch", "off")))
        assertEquals("real stun.example.org", StandInsB.parse(listOf("real", "stun.example.org")))
        assertEquals("fill 4096", StandInsB.parse(listOf("fill", "4096")))
        assertEquals("fill 18432", StandInsB.parse(listOf("fill", "18432")))
        assertEquals("fill 1", StandInsB.parse(listOf("fill", "1")))
    }

    @Test
    fun theCommandsItRefuses() {
        val refused = listOf(
            listOf("mode"), listOf("mode", "on"), listOf("mode", "auto", "now"), listOf("mode", "forced"), listOf("fetch", "maybe"),
            listOf("real", "Stun.Example.org"), listOf("real", "a b"), listOf("real", "-bad.example"), listOf("real", ""),
            listOf("fill", "0"), listOf("fill", "18433"), listOf("fill", "+5"), listOf("fill", "x"), listOf("clear", "all"),
            listOf("lab-trace", "start"),
        )
        for (words in refused) assertNull(words.toString(), StandInsB.parse(words))
    }

    /** Arguments without the word are not its; a refused command gets the usage line, and the engine is not called. */
    @Test
    fun theDumpAnswersOnlyItsWord() {
        val out = StringWriter()
        assertFalse(StandInsB.dump(listOf("dns-uncached", "on"), PrintWriter(out)))
        assertEquals("", out.toString())
        val writer = PrintWriter(out)
        assertTrue(StandInsB.dump(listOf("standins-b", "mode", "sometimes"), writer))
        writer.flush()
        assertEquals(StandInsB.USAGE, out.toString().trim())
    }
}
