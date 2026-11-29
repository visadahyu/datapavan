package org.visadahyu.datapavan.safety

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The registry of stores (W9, part 1, decision 8, and its audit's minor): every call in the three modules' sources that
 * makes a store, a preference file, a file or folder under an app folder, a database or a Keystore key, takes its name
 * from [Stores] (`Stores.X`) or names its entry in a comment (`// Stores: X`), so that no store is added without the
 * profile and the wipes knowing its fate. The emulator's listing after a wipe catches what libraries write.
 */
class StoresTest {
    /** The modules' sources, from this module's folder, where Gradle runs the tests. */
    private val roots = listOf("../app/src", "../network/src", "../shared/src").map(::File)

    private val gated = listOf(
        Regex("""getSharedPreferences\("""),
        Regex("""File\([A-Za-z_.]*(filesDir|noBackupFilesDir|cacheDir|dataDir)\b"""),
        Regex("""KeyGenParameterSpec\.Builder\("""),
        Regex("""deleteDatabase\("""),
        Regex("""getDatabasePath\("""),
        Regex("""SQLiteOpenHelper\("""),
        Regex("""openFileOutput\(|openFileInput\(|getDir\("""),
    )

    private fun sources(): List<File> = roots.flatMap { root ->
        root.walkTopDown().filter { it.isFile && it.extension == "kt" && "/test/" !in it.path && "/testDebug/" !in it.path }.toList()
    }

    private val named = Regex("""Stores\.([A-Z][A-Z_]+)\b""")
    private val commented = Regex("""// Stores: ([A-Z_, ]+)""")

    @Test
    fun every_store_call_names_its_entry() {
        assertTrue("the sources are where the test looks", sources().size > 50)
        val entries = Stores::class.java.declaredFields.filter { it.type == Stores.Store::class.java }.map { it.name }.toSet()
        val problems = mutableListOf<String>()
        for (file in sources()) {
            // The registry itself, and the sweep, which goes through the app's folders by the registry.
            if (file.name == "Stores.kt" || file.name == "Wipe.kt") continue
            val lines = file.readLines()
            lines.forEachIndexed { index, line ->
                if (line.trimStart().startsWith("*") || line.trimStart().startsWith("//") && "Stores:" !in line) return@forEachIndexed
                if (gated.none { it.containsMatchIn(line) }) return@forEachIndexed
                // The name may be on the line, or on the comment line just above.
                val near = listOfNotNull(line, lines.getOrNull(index - 1))
                val names = near.flatMap { text -> named.findAll(text).map { it.groupValues[1] }.toList() } +
                    near.flatMap { text -> commented.find(text)?.groupValues?.get(1)?.split(',')?.map(String::trim).orEmpty() }
                when {
                    names.isEmpty() -> problems += "${file.path}:${index + 1} names no store of Stores.kt: ${line.trim()}"
                    names.any { it !in entries && it != "ATTESTATION_KEY_PREFIX" } -> problems += "${file.path}:${index + 1} names ${names - entries} which Stores.kt lacks"
                }
            }
        }
        assertEquals(problems.joinToString("\n"), 0, problems.size)
    }

    /** Every entry is used somewhere, so that the registry does not keep a store that no longer exists. */
    @Test
    fun every_entry_is_used() {
        val text = sources().filter { it.name != "Stores.kt" }.joinToString("\n") { it.readText() }
        val entries = Stores::class.java.declaredFields.filter { it.type == Stores.Store::class.java }.map { it.name }
        val unused = entries.filter { name -> "Stores.$name" !in text && !Regex("""// Stores: [A-Z_, ]*\b$name\b""").containsMatchIn(text) }
        assertEquals("entries no source uses: $unused", emptyList<String>(), unused)
        assertEquals("every entry is listed in Stores.all", entries.size, Stores.all.size)
    }

    /** One name per place, and the kept list holds only what ADR 0047 decision 7 keeps, with the lock and the pin. */
    @Test
    fun the_registry_keeps_what_decision_7_keeps() {
        val byPlace = Stores.all.groupBy { it.place to it.name }
        assertEquals("one entry per name and place", emptyMap<Any, Any>(), byPlace.filterValues { it.size > 1 })
        val kept = Stores.all.filter { it.fate == Stores.Fate.KEPT }.map { it.name }.toSet()
        assertEquals(setOf("settings", "datapack", "profile", "profile.lock"), kept)
        val lockAndPin = Stores.all.filter { it.fate == Stores.Fate.LOCK_AND_PIN }.map { it.name }.toSet()
        assertEquals(setOf("lock", "network-lock", "panic", "panic.lock"), lockAndPin)
        // What the profile does not keep (decision 3): the journal, the review, the scan, the log and its key, and the
        // chain's tool and the apps' proxies' lines, which are parts of their stores.
        val profile = Stores.all.filter { it.fate == Stores.Fate.PROFILE || it.fate == Stores.Fate.PROFILE_PART }.map { it.name }.toSet()
        assertEquals(setOf("journal.txt", "sensor_review", "tracker-scan.tsv", "log.db", "network-log", "chain", "logged_proxies"), profile)
    }
}
