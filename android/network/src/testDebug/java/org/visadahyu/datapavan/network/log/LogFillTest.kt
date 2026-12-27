package org.visadahyu.datapavan.network.log

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The made-up flows of the debug builds, read back by the log's own reader. */
class LogFillTest {
    @Test
    fun aMadeUpFlowIsReadAsTheEnginesOwn() {
        val send = checkNotNull(LogFill.sendOf("2000:9000:background:api.mixpanel.com"))
        val read = LogRecord.batch(LogFill.batch(listOf(LogFill.record(send, 5_000), LogFill.record(checkNotNull(LogFill.sendOf("10123:7:in-use:-")), 6_000)))) { throw AssertionError("skipped") }
            .map { it.first as LogRecord.Segment }
        assertEquals(listOf<Any?>(2000, 9_000L, AppState.BACKGROUND, "api.mixpanel.com", 1), read[0].run { listOf(uid, up, state, name, namedBy) })
        assertEquals(listOf<Any?>(10_123, 7L, AppState.IN_USE, "", 4), read[1].run { listOf(uid, up, state, name, namedBy) })
        assertEquals(5_000L to 6_000L, read[0].start to read[0].end)
        assertEquals(listOf<Any?>(false, null, LogRecord.VIA_DIRECT, "", 443), read[0].run { listOf(blocked, proxy, via, dnsName, port) })
    }

    @Test
    fun aWordOfAnotherFormIsNoSend() {
        for (word in listOf("2000:9000:background", "x:1:background:-", "1:x:background:-", "1:1:asleep:-", "")) assertNull(word, LogFill.sendOf(word))
    }
}
