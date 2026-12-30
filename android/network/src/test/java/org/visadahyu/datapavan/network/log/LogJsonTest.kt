package org.visadahyu.datapavan.network.log

import java.lang.reflect.Modifier
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The debug builds' `log-json` lines (the A40 real-apps lab; scripts/real-apps/FORMAT.md, section 2). */
class LogJsonTest {
    private val proxy = LogRecord.Proxy(
        kind = LogRecord.PROXY_SOCKS5,
        setting = true,
        password = true,
        outsideMaker = true,
        asked = "example.org",
        askedPort = 443,
        proxyName = "proxy.example",
        organisation = "Org",
        cover = "cover.example",
        leftOut = true,
        trackers = listOf(5, 7),
        local = true,
        unsure = true,
        sureTrackers = listOf(7),
    )

    private val segment = LogRecord.Segment(
        flow = 7, uid = 10_123, start = 1_000, end = 2_000, up = 10, down = 20, wireUp = 30, wireDown = 40,
        protocol = 6, outcome = LogRecord.OUTCOME_BLOCKED, namedBy = 1, ech = 1, dns = 2, continues = true, cameIn = true,
        address = InetAddress.getByAddress(byteArrayOf(192.toByte(), 0, 2, 1)), port = 443, asn = 64_496, network = 2,
        name = "a\"b\\c" + Char(1), resolver = "r", dnsName = "d", state = AppState.IN_USE, via = LogRecord.VIA_TUNNEL,
        tunnel = 3, proxy = proxy, blockedSdk = "com.example:sdk",
    )

    /** A segment with every field set: every property by its Kotlin name, in the format's order, then `blocked` and `cut`. */
    @Test
    fun aSegmentIsOneObjectOfEveryProperty() {
        val control = "\\" + "u0001"
        val expected = """{"kind":"segment","flow":7,"uid":10123,"start":1000,"end":2000,"up":10,"down":20,"wireUp":30,""" +
            """"wireDown":40,"protocol":6,"outcome":4,"namedBy":1,"ech":1,"dns":2,"continues":true,"cameIn":true,""" +
            """"address":"192.0.2.1","port":443,"asn":64496,"network":2,"name":"a\"b\\c$control","resolver":"r",""" +
            """"dnsName":"d","state":1,"via":2,"tunnel":3,"proxy":{"kind":1,"setting":true,"password":true,""" +
            """"outsideMaker":true,"asked":"example.org","askedPort":443,"proxyName":"proxy.example","organisation":"Org",""" +
            """"cover":"cover.example","leftOut":true,"trackers":[5,7],"local":true,"unsure":true,"sureTrackers":[7],"declared":true,""" +
            """"kept":false},"blockedSdk":"com.example:sdk","blocked":true,"cut":false}"""
        assertEquals(expected, LogJson.line(segment))
    }

    /** No app, no proxy, an IPv6 address and an unknown `local`: nulls, and the address as Java writes it. */
    @Test
    fun whatASegmentLacksIsNull() {
        val bare = segment.copy(
            uid = null,
            address = InetAddress.getByAddress(ByteArray(16).also { it[0] = 0x20; it[1] = 0x01; it[2] = 0x0d; it[3] = 0xb8.toByte(); it[15] = 1 }),
            proxy = null,
            name = "",
            blockedSdk = "",
            outcome = 0,
        )
        val line = LogJson.line(bare)
        assertTrue(line, line.contains(""""uid":null,"""))
        assertTrue(line, line.contains(""""address":"2001:db8:0:0:0:0:0:1","""))
        assertTrue(line, line.endsWith(""""proxy":null,"blockedSdk":"","blocked":false,"cut":false}"""))
        assertTrue(LogJson.line(segment.copy(proxy = proxy.copy(local = null))).contains(""""local":null,"""))
    }

    /** An app's lookups: their own few properties. */
    @Test
    fun lookupsAreOneObjectOfTheirProperties() {
        assertEquals(
            """{"kind":"lookups","uid":null,"start":1,"end":2,"count":3,"wireUp":100,"wireDown":200,"state":64}""",
            LogJson.line(LogRecord.Lookups(uid = null, start = 1, end = 2, count = 3, wireUp = 100, wireDown = 200, state = AppState.NO_APP)),
        )
    }

    /** Every field the record classes hold is a key of its line, so that a field added later cannot be left out. */
    @Test
    fun everyFieldOfTheRecordsIsWritten() {
        fun fields(type: Class<*>) = type.declaredFields.filter { !Modifier.isStatic(it.modifiers) }.map { it.name }.toSet()
        fun keys(json: String) = Regex(""""([A-Za-z]+)":""").findAll(json).map { it.groupValues[1] }.toSet()
        val line = LogJson.line(segment)
        val proxyPart = line.substringAfter(""""proxy":""").substringBefore('}')
        assertEquals(fields(LogRecord.Proxy::class.java) + setOf("declared", "kept"), keys(proxyPart))
        assertEquals(fields(LogRecord.Segment::class.java) + setOf("kind", "blocked", "cut"), keys(line.replace(proxyPart, "")) + "proxy")
        val lookups = LogRecord.Lookups(uid = 1, start = 1, end = 2, count = 3, wireUp = 4, wireDown = 5)
        assertEquals(fields(LogRecord.Lookups::class.java) + "kind", keys(LogJson.line(lookups)))
    }

    /** A record is in a window its span overlaps, its ends included. */
    @Test
    fun aRecordIsInTheWindowsItsSpanOverlaps() {
        assertTrue(LogJson.overlaps(segment, 2_000, 3_000))
        assertTrue(LogJson.overlaps(segment, 0, 1_000))
        assertTrue(LogJson.overlaps(segment, 1_500, 1_600))
        assertFalse(LogJson.overlaps(segment, 2_001, 3_000))
        assertFalse(LogJson.overlaps(segment, 0, 999))
    }
}
