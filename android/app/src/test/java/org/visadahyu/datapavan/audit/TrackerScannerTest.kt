package org.visadahyu.datapavan.audit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class TrackerScannerTest {
    @Test
    fun `reads the bundled tracker data`() {
        // Unit tests run in the app module's directory.
        val trackers = TrackerData.parse(File("../../data/exodus/trackers.tsv").readText())
        assertTrue(trackers.size > 400)
        val sentry = trackers.values.single { it.name == "Sentry" }
        assertEquals(listOf("Crash reporting"), sentry.categories)
        assertTrue(sentry.website.startsWith("https://"))
    }

    @Test
    fun `skips comments and malformed lines`() {
        val tsv = "# comment\n1\tOne\tAnalytics,Profiling\thttps://one.example\tcom.one.\tone\\.example\nnot a line\n2\tshort\n"
        assertEquals(mapOf(1 to TrackerInfo(1, "One", listOf("Analytics", "Profiling"), "https://one.example")), TrackerData.parse(tsv))
    }

    @Test
    fun `cached results are reused only with the same signature data`() {
        val file = File.createTempFile("tracker-scan", ".tsv").apply { deleteOnExit() }
        val result = AppTrackers(embedded = listOf(49, 447), referencedOnly = listOf(52))
        val unreadable = AppTrackers(emptyList(), emptyList(), unreadable = true)
        ScanCache.write(file, "v1", listOf(Triple("org.example.app", 1234L, result), Triple("org.example.broken", 5L, unreadable)))
        assertEquals(
            mapOf("org.example.app" to (1234L to result), "org.example.broken" to (5L to unreadable)),
            ScanCache.read(file, "v1"),
        )
        assertEquals(emptyMap<String, Pair<Long, AppTrackers>>(), ScanCache.read(file, "v2"))
        assertEquals(emptyMap<String, Pair<Long, AppTrackers>>(), ScanCache.read(File(file.path + ".missing"), "v1"))
    }

    /**
     * A scan still running when its results are forgotten writes nothing back (W9, part 1, review C1): not the file
     * after the wipe or the switch deletes it, not the memory after a screen-off clear, and not the file once the
     * switch, read again, has turned on. A scan started after them writes as before.
     */
    @Test
    fun `a scan running across a wipe, the switch or a clear writes nothing back`() {
        val dir = createTempDirectory("scan").toFile().apply { deleteOnExit() }
        val file = File(dir, "tracker-scan.tsv")
        val entries = mapOf("org.example.uninstalled" to (1L to AppTrackers(listOf(49), emptyList())))
        // On the disk: the wipe's or the switch's delete comes while the scan runs.
        val running = ScanSaver(file, "v1", ScanEpoch.now(), memoryOnly = false) { false }
        assertTrue(running.save(entries))
        TrackerScanner.deleteCache(dir)
        assertFalse(running.save(entries))
        assertFalse("the forgotten results are written back", file.exists())
        // In memory: a screen-off clear while the scan runs under the profile.
        val inMemory = ScanSaver(file, "v1", ScanEpoch.now(), memoryOnly = true) { true }
        assertTrue(inMemory.save(entries))
        SessionMemory.clear()
        assertFalse(inMemory.save(entries))
        assertNull("the cleared results are written back", SessionMemory.scan)
        // The switch turned on with no delete yet seen: the scan that started off writes no file.
        var on = false
        val crossing = ScanSaver(file, "v1", ScanEpoch.now(), memoryOnly = false) { on }
        on = true
        assertFalse(crossing.save(entries))
        assertFalse(file.exists())
        // A scan that starts after them writes.
        assertTrue(ScanSaver(file, "v1", ScanEpoch.now(), memoryOnly = false) { false }.save(entries))
        assertEquals(entries, ScanCache.read(file, "v1"))
    }
}
