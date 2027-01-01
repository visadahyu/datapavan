package org.visadahyu.datapavan.safety

/**
 * Every file, folder, preference file, database and Keystore alias that either edition keeps, with the process that
 * owns it and what ADR 0047's profile and its wipes do to it (W9, part 1, decision 8). The call sites that make a store
 * take its name from here (`getSharedPreferences(Stores.CHAIN.name, …)`), and a JVM test (StoresTest) fails on any
 * such call in the sources that names none, so that no later store escapes the profile. The wipes read the same list:
 * the full wipe's sweep deletes everything under the app's folders that [kept] does not keep.
 */
object Stores {
    /** Where a store lives. */
    enum class Place {
        /** `filesDir`. */
        FILES,

        /** `noBackupFilesDir`. */
        NO_BACKUP,

        /** `cacheDir`. */
        CACHE,

        /** `shared_prefs`, by file name without `.xml`. */
        PREFS,

        /** `databases`, with its `-wal`, `-shm` and `-journal`. */
        DATABASE,

        /** The app's AndroidKeyStore. */
        KEY,
    }

    /** The process that writes it. */
    enum class Owner { AUDIT, NETWORK, BOTH }

    /** What the profile and the wipes do with it. */
    enum class Fate {
        /** Kept by everything: the switch, the appearance, the language, the data packs. */
        KEPT,

        /** Kept by the profile, deleted by the full wipe (ADR 0047, decision 7). */
        WIPED,

        /** Not kept while the profile is on (decision 3): deleted when it is turned on, and by the full wipe. */
        PROFILE,

        /** Part of a store whose other part stays under the profile: `chain`'s tool, host and port (decision 3). */
        PROFILE_PART,

        /**
         * Kept by the button's and the panic's wipes, at the maintainer's word of 2026-11-29 ([Wipe.KEEPS_LOCK_AND_PIN]);
         * the lock's are deleted by the forgotten-code wipe.
         */
        LOCK_AND_PIN,

        /** Debug builds' lab files: kept, never written by a release build. */
        LAB,

        /** The wipe's own markers, deleted by the wipe itself. */
        MARKER,
    }

    /** One store: [name] is the file, folder, preference file, database or alias as the code names it. */
    data class Store(val name: String, val place: Place, val owner: Owner, val fate: Fate, val advancedOnly: Boolean = false)

    /**
     * Names the code builds at run time, by pattern: the hardware check's keys and the answers' (one alias per key), `AtomicFile`'s and
     * the code's own `.new` and `.bak` files beside a store, and libraries' files (androidx.profileinstaller).
     */
    data class Pattern(val regex: Regex, val place: Place, val fate: Fate, val why: String)

    // The audit, in both editions (the main process).
    val JOURNAL = Store("journal.txt", Place.FILES, Owner.AUDIT, Fate.PROFILE)
    val SENSOR_REVIEW = Store("sensor_review", Place.PREFS, Owner.AUDIT, Fate.PROFILE)
    val TRACKER_SCAN = Store("tracker-scan.tsv", Place.NO_BACKUP, Owner.AUDIT, Fate.PROFILE)
    val SETTINGS = Store("settings", Place.PREFS, Owner.AUDIT, Fate.KEPT)

    /** The photo of a code that the phone's camera takes for a check from a second phone (verifier/CodePhotos.kt), deleted once it is read. */
    val CODE_PHOTOS = Store("code-photos", Place.CACHE, Owner.AUDIT, Fate.WIPED)
    val DATAPACK = Store("datapack", Place.NO_BACKUP, Owner.BOTH, Fate.KEPT)

    /**
     * The other phones that this one remembers, each after a yes (ADR 0071, decision 7; verifier/SealedPhones.kt), sealed under a key of their own that works
     * only on an unlocked phone, but on Android 12 to 14. There only while one is remembered.
     */
    val REMEMBERED_PHONES = Store("remembered-phones", Place.NO_BACKUP, Owner.AUDIT, Fate.PROFILE)
    val REMEMBERED_PHONES_KEY = Store("datapavan-remembered-phones", Place.KEY, Owner.AUDIT, Fate.PROFILE)

    // ADR 0047's switch and the PanicKit pin, read by both processes.
    val PROFILE = Store("profile", Place.NO_BACKUP, Owner.BOTH, Fate.KEPT)
    val PROFILE_LOCK = Store("profile.lock", Place.NO_BACKUP, Owner.BOTH, Fate.KEPT)
    val PANIC = Store("panic", Place.NO_BACKUP, Owner.BOTH, Fate.LOCK_AND_PIN)
    val PANIC_LOCK = Store("panic.lock", Place.NO_BACKUP, Owner.BOTH, Fate.LOCK_AND_PIN)

    // What the person said to showing Android's record of last use, and whether its permission was ever seen held (ADR 0060,
    // decision 4; record/RecordChoice.kt): written and read by both processes. Kept by the profile, since it tells no more than the
    // permission does; deleted by the full wipe.
    val RECORD = Store("record", Place.NO_BACKUP, Owner.BOTH, Fate.WIPED)
    val RECORD_LOCK = Store("record.lock", Place.NO_BACKUP, Owner.BOTH, Fate.WIPED)

    // Advanced's onboarding (W9, part 2): the steps passed and the summary's answer, written by the network part and read
    // by the audit's launcher. Nothing about what apps did; kept by the profile, deleted by the full wipe, which ADR 0047
    // decision 7 lets keep only the switch, the appearance, the language, the data packs, the code and the pin
    // (setup/Setup.kt). After a wipe onboarding runs again, behind the code the wipe keeps.
    val SETUP = Store("setup", Place.NO_BACKUP, Owner.BOTH, Fate.WIPED, advancedOnly = true)
    val SETUP_LOCK = Store("setup.lock", Place.NO_BACKUP, Owner.BOTH, Fate.WIPED, advancedOnly = true)

    // The wipe's markers (Wipe.kt).
    val WIPE_AUDIT = Store("wipe-app", Place.NO_BACKUP, Owner.AUDIT, Fate.MARKER)
    val WIPE_NETWORK = Store("wipe-network", Place.NO_BACKUP, Owner.NETWORK, Fate.MARKER, advancedOnly = true)
    val WIPE_SWEEP = Store("wipe-sweep", Place.NO_BACKUP, Owner.BOTH, Fate.MARKER)

    // The network part, in Advanced only (the :network process).
    val LOG_DB = Store("log.db", Place.DATABASE, Owner.NETWORK, Fate.PROFILE, advancedOnly = true)
    val LOG_PREFS = Store("log", Place.PREFS, Owner.NETWORK, Fate.WIPED, advancedOnly = true)
    val LOG_KEY = Store("network-log", Place.KEY, Owner.NETWORK, Fate.PROFILE, advancedOnly = true)

    /**
     * The opt-in baseline, each app's largest days in the background (ADR 0046, decision 4; ADR 0061, decision 4), sealed under a key of its own that
     * works only on an unlocked phone (network/activity/BaselineStore.kt). There only while it is on.
     */
    val BASELINE = Store("baseline", Place.NO_BACKUP, Owner.NETWORK, Fate.PROFILE, advancedOnly = true)
    val BASELINE_KEY = Store("network-baseline", Place.KEY, Owner.NETWORK, Fate.PROFILE, advancedOnly = true)

    /**
     * How often the opt-in notice spoke of marks: the days of the last 28 on which an app was marked and on which one was counted, sealed as the baseline
     * is (network/summary/NoticeMarks.kt). There only while the notice counts marks.
     */
    val NOTICE_DAYS = Store("notice-days", Place.NO_BACKUP, Owner.NETWORK, Fate.PROFILE, advancedOnly = true)
    val NOTICE_DAYS_KEY = Store("network-notice-days", Place.KEY, Owner.NETWORK, Fate.PROFILE, advancedOnly = true)

    /**
     * The network part's six small settings in one file sealed under key A (W9, part 3b; ADR 0047's threat 3):
     * `network.SealedSettings`, one section per store below whose name it bears ([CHAIN], [LEFT_OUT], [BLOCKING],
     * [NETWORK_PROXY], [DNS], [LOGGED_PROXIES]), each with that store's fate; those six entries are also the plain
     * preference files an earlier build wrote, each read once into its section and deleted. Absent while every section
     * is empty.
     */
    val SEALED_SETTINGS = Store("network-settings", Place.NO_BACKUP, Owner.NETWORK, Fate.PROFILE_PART, advancedOnly = true)

    /**
     * Present, and nothing else, once the sealed settings could not be opened again (key A gone, or the file damaged):
     * they went, and every app is held until the user has read so on the network screen.
     */
    val SETTINGS_LOST = Store("network-settings.lost", Place.NO_BACKUP, Owner.NETWORK, Fate.WIPED, advancedOnly = true)
    val CHAIN = Store("chain", Place.PREFS, Owner.NETWORK, Fate.PROFILE_PART, advancedOnly = true)
    val CHAIN_KEY = Store("network-chain", Place.KEY, Owner.NETWORK, Fate.WIPED, advancedOnly = true)
    val TUNNELS = Store("tunnels", Place.NO_BACKUP, Owner.NETWORK, Fate.WIPED, advancedOnly = true)
    val TUNNELS_KEY_A = Store("network-tunnels", Place.KEY, Owner.NETWORK, Fate.WIPED, advancedOnly = true)
    val TUNNELS_KEY_B = Store("network-tunnels-unlocked", Place.KEY, Owner.NETWORK, Fate.WIPED, advancedOnly = true)
    val LOGGED_PROXIES = Store("logged_proxies", Place.PREFS, Owner.NETWORK, Fate.PROFILE_PART, advancedOnly = true)
    val LEFT_OUT = Store("left_out", Place.PREFS, Owner.NETWORK, Fate.WIPED, advancedOnly = true)
    val BLOCKING = Store("blocking", Place.PREFS, Owner.NETWORK, Fate.WIPED, advancedOnly = true)
    val NETWORK_PROXY = Store("network_proxy", Place.PREFS, Owner.NETWORK, Fate.WIPED, advancedOnly = true)
    val DNS = Store("network-dns", Place.PREFS, Owner.NETWORK, Fate.WIPED, advancedOnly = true)
    val NOW_SCREEN = Store("now_screen", Place.PREFS, Owner.NETWORK, Fate.WIPED, advancedOnly = true)

    /**
     * What the running tunnel last read of Android's always-on VPN and lockdown, and the boot it ran in (W9, part 2), for
     * the tile's "Off until you turn it on" and the checklist once the tunnel is off; whether Android last took the slot
     * from it (`onRevoke`), so that the tile asks before it takes the slot back (review T2): no app, no destination.
     */
    val NETWORK_STATE = Store("network_state", Place.PREFS, Owner.NETWORK, Fate.WIPED, advancedOnly = true)
    val QR_CAPTURE = Store("qr-capture", Place.CACHE, Owner.NETWORK, Fate.WIPED, advancedOnly = true)
    val LOCK = Store("lock", Place.NO_BACKUP, Owner.NETWORK, Fate.LOCK_AND_PIN, advancedOnly = true)
    val LOCK_KEY = Store("network-lock", Place.KEY, Owner.NETWORK, Fate.LOCK_AND_PIN, advancedOnly = true)

    // Debug builds' labs, which only `adb shell run-as` or the debug builds' dump put there.
    val ATTESTATION_LAB = Store("attestation-lab", Place.FILES, Owner.AUDIT, Fate.LAB)

    /** The check from a second phone on emulators, none of which can photograph another: the pictures of the codes, the result, and the switch that lets test answers count. */
    val VERIFIER_LAB = Store("verifier-lab", Place.FILES, Owner.AUDIT, Fate.LAB)
    val NETWORK_LAB = Store("lab", Place.NO_BACKUP, Owner.NETWORK, Fate.LAB, advancedOnly = true)
    val DNS_LAB = Store("dnslab", Place.FILES, Owner.NETWORK, Fate.LAB, advancedOnly = true)
    val TUNNEL_KEY_PROBE = Store("tunnel-key-probe", Place.FILES, Owner.NETWORK, Fate.LAB, advancedOnly = true)
    /**
     * The files an emulator check puts in `filesDir` by a name it chooses (a configuration's text for `tunnel-add`, a
     * picture for `qr-decode`): read only by the debug builds' dump, and deleted by the full wipe like any other file.
     */
    val LAB_INPUT = Store("lab-input", Place.FILES, Owner.NETWORK, Fate.WIPED, advancedOnly = true)
    val LOG_MODEL_PREFS = Store("log-model", Place.PREFS, Owner.NETWORK, Fate.LAB, advancedOnly = true)
    val LOG_MODEL_DB = Store("log-model.db", Place.DATABASE, Owner.NETWORK, Fate.LAB, advancedOnly = true)

    /** The debug builds' Keystore aliases: the log's model's key and the measure of `setUnlockedDeviceRequired`. */
    val LOG_MODEL_KEY = Store("network-log-model", Place.KEY, Owner.NETWORK, Fate.LAB, advancedOnly = true)
    val TUNNELS_PROBE_KEY = Store("network-tunnels-probe", Place.KEY, Owner.NETWORK, Fate.LAB, advancedOnly = true)

    val all: List<Store> = listOf(
        JOURNAL, SENSOR_REVIEW, TRACKER_SCAN, SETTINGS, CODE_PHOTOS, DATAPACK, REMEMBERED_PHONES, REMEMBERED_PHONES_KEY, PROFILE, PROFILE_LOCK, PANIC, PANIC_LOCK, RECORD, RECORD_LOCK, SETUP, SETUP_LOCK,
        WIPE_AUDIT, WIPE_NETWORK, WIPE_SWEEP,
        LOG_DB, LOG_PREFS, LOG_KEY, BASELINE, BASELINE_KEY, NOTICE_DAYS, NOTICE_DAYS_KEY, SEALED_SETTINGS, SETTINGS_LOST, CHAIN, CHAIN_KEY, TUNNELS, TUNNELS_KEY_A, TUNNELS_KEY_B, LOGGED_PROXIES, LEFT_OUT,
        BLOCKING, NETWORK_PROXY, DNS, NOW_SCREEN, NETWORK_STATE, QR_CAPTURE, LOCK, LOCK_KEY,
        ATTESTATION_LAB, VERIFIER_LAB, NETWORK_LAB, DNS_LAB, TUNNEL_KEY_PROBE, LAB_INPUT, LOG_MODEL_PREFS, LOG_MODEL_DB, LOG_MODEL_KEY,
        TUNNELS_PROBE_KEY,
    )

    /** The hardware check's keys: one alias per check (audit/HardwareCheck.kt), deleted when it ends. */
    const val ATTESTATION_KEY_PREFIX = "datapavan-integrity-check"

    /** The keys that answer another phone's check: one alias per key (verifier/Answering.kt), deleted once its certificates are read. */
    const val ANSWER_KEY_PREFIX = "datapavan-answer"

    /**
     * The lasting keys by which another phone recognises this one, each after a yes: one alias for each pair of phones (verifier/Recognisers.kt). Nothing else
     * of them is kept.
     */
    const val LASTING_KEY_PREFIX = "datapavan-recognised"

    val patterns: List<Pattern> = listOf(
        Pattern(Regex("${Regex.escape(ATTESTATION_KEY_PREFIX)}-.*"), Place.KEY, Fate.WIPED, "the hardware check's key, one per check"),
        Pattern(Regex("${Regex.escape(ANSWER_KEY_PREFIX)}-.*"), Place.KEY, Fate.WIPED, "the key of an answer to another phone's check, one per key"),
        Pattern(Regex("${Regex.escape(LASTING_KEY_PREFIX)}-.*"), Place.KEY, Fate.PROFILE, "a lasting key by which another phone recognises this one, one per pair"),
        Pattern(Regex(".+\\.(new|bak)"), Place.FILES, Fate.WIPED, "AtomicFile's and the stores' own files beside a store"),
        Pattern(Regex(".+\\.(new|bak)"), Place.NO_BACKUP, Fate.WIPED, "AtomicFile's and the stores' own files beside a store"),
        Pattern(Regex("profileinstaller_.*|profileInstalled"), Place.FILES, Fate.WIPED, "androidx.profileinstaller's records"),
        Pattern(Regex("log\\.db-(wal|shm|journal)"), Place.DATABASE, Fate.PROFILE, "SQLite's files beside the log"),
    )

    /**
     * The fate of the entry [name] directly under [place]: its store's, a kept file's own `AtomicFile` backup or new copy
     * with it (a crash may leave the value there), or a [patterns]' entry; null for a name the registry does not know,
     * which the sweep deletes.
     */
    fun fateOf(place: Place, name: String): Pair<Store?, Fate>? {
        all.firstOrNull { it.place == place && (it.name == name || name.removeSuffix(".bak") == it.name || name.removeSuffix(".new") == it.name) }
            ?.let { return it to it.fate }
        return patterns.firstOrNull { it.place == place && it.regex.matches(name) }?.let { null to it.fate }
    }

    /**
     * Whether the full wipe's sweep keeps the entry [name] directly under [place]: the stores whose fate is [Fate.KEPT],
     * the lock's while the wipe keeps it ([keepLock]) and the PanicKit pin while it keeps that ([keepPin]), the marker
     * that the sweep deletes last, and in a debuggable build ([lab]) the labs' files. Anything else goes.
     */
    fun kept(place: Place, name: String, keepLock: Boolean, keepPin: Boolean, lab: Boolean): Boolean {
        val (store, fate) = fateOf(place, name) ?: return false
        return when (fate) {
            Fate.KEPT -> true
            Fate.LOCK_AND_PIN -> if (store == PANIC || store == PANIC_LOCK) keepPin else keepLock
            Fate.LAB -> lab
            Fate.MARKER -> store == WIPE_SWEEP
            Fate.WIPED, Fate.PROFILE, Fate.PROFILE_PART -> false
        }
    }

    /**
     * The folders directly under the app's data folder whose entries the registry names, by the folder's name: every
     * other entry there (`code_cache`, a `getDir` folder `app_*`, a file no one named) is the sweep's whole, but [LIB].
     */
    val folders: Map<String, Place> = mapOf(
        "files" to Place.FILES,
        "no_backup" to Place.NO_BACKUP,
        "cache" to Place.CACHE,
        "databases" to Place.DATABASE,
        "shared_prefs" to Place.PREFS,
    )

    /** The one entry of the data folder the sweep never touches: the link to the app's native libraries, the system's. */
    const val LIB = "lib"

    /** The Keystore aliases the full wipe keeps: the lock's key while it keeps the lock ([keepLock]). */
    fun keptAlias(alias: String, keepLock: Boolean): Boolean = keepLock && alias == LOCK_KEY.name
}
