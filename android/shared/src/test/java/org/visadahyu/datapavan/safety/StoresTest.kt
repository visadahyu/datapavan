package org.visadahyu.datapavan.safety

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The registry of stores (W9, part 1, decision 8, and its audit's minor): every call in the three modules' sources that
 * makes a store, a preference file, a file or folder under an app folder, a database or a Keystore key, takes its name
 * from [Stores] (`Stores.X`) on its own line, or names its entry in a comment (`// Stores: X`) on that line or just above
 * at one of the sites [commentSites] lists, so that no store is added without the profile and the wipes knowing its
 * fate, and no comment lets a helper's callers through unseen (review C7 and K8). The emulator's listing after a wipe
 * catches what libraries write, and the sweep takes the whole data folder but `lib` whatever the registry says.
 */
class StoresTest {
    /** The modules' sources, from this module's folder, where Gradle runs the tests. */
    private val roots = listOf("../app/src", "../network/src", "../shared/src").map(::File)

    private val dirs = "filesDir|noBackupFilesDir|cacheDir|codeCacheDir|dataDir|dataDirectory"

    private val gated = listOf(
        Regex("""getSharedPreferences\(|getDefaultSharedPreferences\("""),
        Regex("""File\([A-Za-z_.()]*($dirs)\b"""),
        Regex("""\b($dirs)\.(resolve|resolveSibling)\(|\$\{[^}]*\b($dirs)\b|\$($dirs)\b"""),
        Regex("""createTempFile\(|createTempDirectory\("""),
        Regex("""getExternalFilesDirs?\(|getExternalCacheDirs?\(|externalCacheDirs?\b|getExternalMediaDirs\(|externalMediaDirs\b|obbDirs?\b"""),
        Regex("""createDeviceProtectedStorageContext\(|deviceProtectedDataDir\b"""),
        Regex("""KeyGenParameterSpec\.Builder\(|KeyProtection\b|\.setEntry\("""),
        Regex("""(?<!class )KeystoreWrap\("""),
        Regex("""\bALIAS[A-Z_]*\s*(:\s*String\s*)?="""),
        Regex("""deleteDatabase\(|getDatabasePath\(|SQLiteOpenHelper\(|openOrCreateDatabase\("""),
        Regex("""Room\.(databaseBuilder|inMemoryDatabaseBuilder)\(|dataStore\(|preferencesDataStore\(|DataStoreFactory\b"""),
        Regex("""openFileOutput\(|openFileInput\(|getDir\("""),
    )

    /**
     * The sites that may name their entry in a comment, by file and entry: a name built at run time, a key made by an
     * alias that the caller passes, a lab's file. Any other `// Stores:` comment fails, so that a new one is seen here.
     */
    private val commentSites = mapOf(
        "AttestationLab.kt" to setOf("ATTESTATION_LAB"),
        "Collectors.kt" to setOf("ATTESTATION_KEY_PREFIX"),
        "AndroidFreshKeys.kt" to setOf("ANSWER_KEY_PREFIX", "LASTING_KEY_PREFIX"),
        // The photos of QR codes, in a folder of each part's own, by the name that the caller gives.
        "PhotoFiles.kt" to setOf("QR_CAPTURE", "CODE_PHOTOS"),
        "DnsSettings.kt" to setOf("DNS_LAB"),
        "Wrap.kt" to setOf("TUNNELS_KEY_A", "TUNNELS_KEY_B"),
        "LogKeys.kt" to setOf("LOG_KEY"),
        "ChainSettings.kt" to setOf("CHAIN_KEY"),
        // The plain preference files of an earlier build, read once into the sealed settings by a section's name.
        "SealedSettings.kt" to setOf("CHAIN", "LEFT_OUT", "BLOCKING", "NETWORK_PROXY", "DNS", "LOGGED_PROXIES"),
        "AppLock.kt" to setOf("LOCK_KEY"),
        "NetworkVpnService.kt" to setOf("DATAPACK", "DNS_LAB", "NETWORK_LAB", "LAB_INPUT"),
        "ConnectionLog.kt" to setOf("LOG_DB", "LOG_PREFS"),
        "LogModel.kt" to setOf("LOG_MODEL_PREFS", "LOG_MODEL_DB"),
    )

    /** The registry's names that are not a store but the start of its keys' aliases, one alias for each key. */
    private val prefixes = setOf("ATTESTATION_KEY_PREFIX", "ANSWER_KEY_PREFIX", "LASTING_KEY_PREFIX")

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
                val trimmed = line.trimStart()
                if (trimmed.startsWith("*") || trimmed.startsWith("/*") || trimmed.startsWith("//")) return@forEachIndexed
                val code = line.substringBefore("//")
                if (gated.none { it.containsMatchIn(code) }) return@forEachIndexed
                // A name in the code of the line itself; a comment's on the line or on a comment line just above.
                val above = lines.getOrNull(index - 1)?.takeIf { it.trimStart().startsWith("//") }
                val inCode = named.findAll(code).map { it.groupValues[1] }.toList()
                val inComment = listOfNotNull(line, above).flatMap { text -> commented.find(text)?.groupValues?.get(1)?.split(',')?.map(String::trim).orEmpty() }
                val names = inCode + inComment
                val allowed = commentSites[file.name].orEmpty()
                when {
                    names.isEmpty() -> problems += "${file.path}:${index + 1} names no store of Stores.kt: ${line.trim()}"
                    names.any { it !in entries && it !in prefixes } -> problems += "${file.path}:${index + 1} names ${names - entries} which Stores.kt lacks"
                    inCode.isEmpty() && inComment.any { it !in allowed } ->
                        problems += "${file.path}:${index + 1} names ${inComment - allowed} by a comment at a site StoresTest does not list"
                }
            }
        }
        assertEquals(problems.joinToString("\n"), 0, problems.size)
    }

    /**
     * Every entry is used somewhere, in code rather than in a comment but at a listed site, so that the registry does
     * not keep a store that no longer exists.
     */
    @Test
    fun every_entry_is_used() {
        val code = sources().filter { it.name != "Stores.kt" }.joinToString("\n") { file ->
            file.readLines().filterNot { it.trimStart().startsWith("*") || it.trimStart().startsWith("//") }.joinToString("\n") { it.substringBefore("//") }
        }
        val entries = Stores::class.java.declaredFields.filter { it.type == Stores.Store::class.java }.map { it.name }
        val listed = commentSites.values.flatten().toSet()
        val unused = entries.filter { name -> "Stores.$name" !in code && name !in listed }
        assertEquals("entries no source uses: $unused", emptyList<String>(), unused)
        assertEquals("every entry is listed in Stores.all", entries.size, Stores.all.size)
    }

    /** The test's own rules catch what they are there for: each kind of call, and a comment at a site it does not list. */
    @Test
    fun the_rules_catch_what_they_name() {
        for (line in listOf(
            "PreferenceManager.getDefaultSharedPreferences(context)",
            "File(requireContext().filesDir, \"x\")",
            "context.cacheDir.resolve(\"x\")",
            "File(\"\${context.filesDir}/x\")",
            "File.createTempFile(\"x\", null)",
            "context.getExternalFilesDir(null)",
            "context.createDeviceProtectedStorageContext()",
            "Room.databaseBuilder(context, Db::class.java, \"x\")",
            "SQLiteDatabase.openOrCreateDatabase(file, null)",
            "store.setEntry(\"x\", entry, KeyProtection.Builder(0).build())",
            "KeystoreWrap(prefs, name)",
            "const val ALIAS = \"network-x\"",
        )) assertTrue("not gated: $line", gated.any { it.containsMatchIn(line) })
        assertTrue("a declaration of the helper is no call", gated.none { it.containsMatchIn("class KeystoreWrap(private val alias: String)") })
    }

    /** The keys whose aliases are made at run time: the profile keeps none of those by which another phone recognises this one, and a wipe none of any kind (ADR 0071, decision 8). */
    @Test
    fun the_keys_named_at_run_time_have_their_fate() {
        val fates = mapOf(Stores.ATTESTATION_KEY_PREFIX to Stores.Fate.WIPED, Stores.ANSWER_KEY_PREFIX to Stores.Fate.WIPED, Stores.LASTING_KEY_PREFIX to Stores.Fate.PROFILE)
        for ((prefix, fate) in fates) {
            assertEquals(prefix, fate, Stores.fateOf(Stores.Place.KEY, "$prefix-at-12345-1")?.second)
            assertTrue(prefix, !Stores.keptAlias("$prefix-at-12345-1", keepLock = true))
        }
        assertTrue(!Stores.keptAlias(Stores.REMEMBERED_PHONES_KEY.name, keepLock = true))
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
        // What the profile does not keep (decision 3): the journal, the review, the scan, the phones remembered from a check, the log, the baseline and the notice's days, each with its key, and the
        // chain's tool and the apps' proxies' lines, which are parts of their stores, and of the sealed file that holds
        // both (W9, part 3b).
        val profile = Stores.all.filter { it.fate == Stores.Fate.PROFILE || it.fate == Stores.Fate.PROFILE_PART }.map { it.name }.toSet()
        assertEquals(
            setOf("journal.txt", "sensor_review", "tracker-scan.tsv", "remembered-phones", "datapavan-remembered-phones", "log.db", "network-log", "baseline", "network-baseline", "notice-days", "network-notice-days", "chain", "logged_proxies", "network-settings"),
            profile,
        )
    }
}
