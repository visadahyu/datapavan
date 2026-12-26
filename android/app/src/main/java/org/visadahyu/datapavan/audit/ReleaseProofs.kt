package org.visadahyu.datapavan.audit

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import org.visadahyu.datapavan.datapack.RecordPolicy

/*
 * The proofs that a file is in the public record of releases (ADR 0062): what the audit asks the isolated reader, how it
 * reads the answer, and what it then says of a copy. The rules here are plain functions, tested on the JVM; reading the
 * phone is RecordReader's.
 */

/** A file asked about: its SHA-256 in hex, and its name on a list of proofs. */
internal data class AskedFile(val sha256: String, val listed: String)

/** Why a proof shows nothing. The first eight come from the Rust engine, with its codes. */
internal enum class ProofRefusal(val code: Int) {
    DAMAGED(1),
    NEWER_FORM(2),
    UNKNOWN_KEY(3),

    /** For none of the files asked about, or its entry was changed: a proof cannot tell which. */
    OTHER_FILE(4),
    UNKNOWN_RECORD(5),
    BROKEN(6),
    FEW_WITNESSES(7),
    ENDED_POLICY(8),

    /** Under a key the project stopped using, for a file that is not among those it still stands behind ([SubmitKey]). */
    ENDED_KEY(-1),

    /** The file could not be read, or the reader gave no answer that makes sense. */
    UNREADABLE(-2),
}

/** What the reader says of one file. */
internal sealed interface ProofCheck {
    /** The proof holds: [witnesses] had seen the entry by [time] (seconds since 1970; null where it is no date). */
    data class Seen(val key: Int, val time: Long?, val witnesses: Int) : ProofCheck

    data class Refused(val reason: ProofRefusal) : ProofCheck

    /** The list has neither these bytes nor this name. */
    data object NotListed : ProofCheck

    /** The list has a whole proof under this name, for other bytes. */
    data object OtherBytes : ProofCheck
}

/** Three numbers with dots, compared as numbers: the only form of a version the project uses. */
internal data class ReleaseVersion(val major: Int, val minor: Int, val patch: Int) : Comparable<ReleaseVersion> {
    override fun compareTo(other: ReleaseVersion): Int = compareValuesBy(this, other, { it.major }, { it.minor }, { it.patch })

    override fun toString(): String = "$major.$minor.$patch"

    companion object {
        /** From this version on, each file the project publishes is entered in the record. */
        val FIRST = ReleaseVersion(0, 3, 0)
        private val FORM = Regex("(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})")

        fun parse(text: String?): ReleaseVersion? = text?.let(FORM::matchEntire)?.destructured
            ?.let { (major, minor, patch) -> ReleaseVersion(major.toInt(), minor.toInt(), patch.toInt()) }
    }
}

/** The two editions as their files are named. Basic on Google Play has none: Google packs and signs it. */
internal enum class RecordEdition(val label: String, val packageName: String, private val file: String) {
    BASIC("Datapavan Basic", "org.visadahyu.datapavan", "datapavan-basic-"),
    ADVANCED("Datapavan Advanced", "org.visadahyu.datapavan.advanced", "datapavan-advanced-"),
    ;

    fun listed(version: String): String = "$file$version.apk"
}

/** The reader's answer about a proof, or about a list of them. */
internal sealed interface ProofAnswer {
    /** About one proof: which of the files asked about it is for, where it holds. */
    data class One(val file: Int?, val check: ProofCheck) : ProofAnswer

    /** About a list: each file asked about, and the oldest and newest release of each edition on it. */
    data class Listed(val checks: List<ProofCheck>, val releases: Map<RecordEdition, ClosedRange<ReleaseVersion>>) : ProofAnswer

    companion object {
        private const val PER_FILE = 5
        private const val PER_EDITION = 6
        private const val NOT_LISTED = 100L
        private const val OTHER_BYTES = 101L
        private const val LIST_NEWER = 2L

        /** The seconds a time may name: 2026-01-01 to 2099-12-31, as the engine holds it. */
        private val TIMES = 1_767_225_600L..4_102_444_799L

        /**
         * Reads the engine's numbers (`transparency::answer` in core/engine) for a question about [files] files under
         * [keys] keys and [policies] policies. Null for anything that is not such an answer: the reader may have been
         * subverted by what it read, and can then send any numbers.
         */
        fun decode(numbers: LongArray?, files: Int, keys: Int, policies: Int): ProofAnswer? {
            fun check(at: Int): ProofCheck? {
                val (state, key, policy, time, witnesses) = numbers!!.copyOfRange(at, at + PER_FILE)
                if (state != 0L) {
                    return when (state) {
                        NOT_LISTED -> ProofCheck.NotListed
                        OTHER_BYTES -> ProofCheck.OtherBytes
                        else -> ProofRefusal.entries.firstOrNull { it.code.toLong() == state && it.code > 0 }?.let { ProofCheck.Refused(it) }
                    }
                }
                if (key !in 0 until keys || policy !in 0 until policies || witnesses !in 2..RecordQuestion.MAX_WITNESSES) return null
                if (time != -1L && time !in TIMES) return null
                return ProofCheck.Seen(key.toInt(), time.takeIf { it != -1L }, witnesses.toInt())
            }
            when {
                numbers == null || numbers.size < 2 -> return null
                numbers[0] == 0L -> {
                    if (numbers.size != 2 + PER_FILE) return null
                    val check = check(2) ?: return null
                    if (check is ProofCheck.NotListed || check is ProofCheck.OtherBytes) return null
                    val file = numbers[1]
                    if (check is ProofCheck.Seen && file !in 0 until files) return null
                    return One(file.toInt().takeIf { check is ProofCheck.Seen }, check)
                }
                numbers[0] != 1L -> return null
                numbers.size == 2 -> {
                    val reason = if (numbers[1] == LIST_NEWER) ProofRefusal.NEWER_FORM else ProofRefusal.DAMAGED
                    return One(null, ProofCheck.Refused(reason))
                }
                numbers[1] != 0L || numbers.size != 2 + files * PER_FILE + RecordEdition.entries.size * PER_EDITION -> return null
            }
            val checks = List(files) { check(2 + it * PER_FILE) ?: return null }
            val releases = buildMap {
                RecordEdition.entries.forEachIndexed { index, edition ->
                    val at = 2 + files * PER_FILE + index * PER_EDITION
                    val parts = numbers.copyOfRange(at, at + PER_EDITION)
                    if (parts.all { it == -1L }) return@forEachIndexed
                    if (parts.any { it !in 0..Int.MAX_VALUE }) return null
                    val (old, new) = parts.toList().chunked(3) { (major, minor, patch) -> ReleaseVersion(major.toInt(), minor.toInt(), patch.toInt()) }
                    if (old > new) return null
                    put(edition, old..new)
                }
            }
            return Listed(checks, releases)
        }
    }
}

/** A question to the isolated reader, as the numbers and texts that cross to it (`transparency::Question` in core/engine). */
internal class RecordQuestion(val asked: List<AskedFile>, keys: List<SubmitKey>, policies: List<RecordPolicy>) {
    val files: ByteArray = hex(asked.joinToString("") { it.sha256 })
    val names: String = asked.joinToString("\n") { it.listed }
    val keys: ByteArray = hex(keys.joinToString("") { it.publicKey })
    val policies: ByteArray = policies.fold(ByteArray(0)) { texts, policy -> texts + policy.text }
    val table: String = policies.joinToString("\n") { "${it.name} ${it.text.size} ${it.lastSecond ?: "-"}" }

    companion object {
        /** As the engine reads a policy: at most 32 witnesses. */
        const val MAX_WITNESSES = 32

        private fun hex(digits: String): ByteArray = digits.chunked(2) { it.toString().toInt(16).toByte() }.toByteArray()
    }
}

/**
 * [check] of the file [sha256] once the pinned [keys] had their say: a key the project stopped using counts only for the
 * files it still stands behind.
 */
internal fun held(check: ProofCheck, sha256: String, keys: List<SubmitKey>): ProofCheck {
    val good = (check as? ProofCheck.Seen)?.let { keys[it.key].stillGoodFor } ?: return check
    return if (sha256 in good) check else ProofCheck.Refused(ProofRefusal.ENDED_KEY)
}

/** Who signed an installed edition, as far as the record's words need it. */
internal enum class RecordSigner { PROJECT, TEST, OTHER, UNREAD }

/** An installed edition as Android has it now: the bytes of its main file, its version, and whether it has other parts. */
internal data class InstalledCopy(
    val edition: RecordEdition,
    val signer: RecordSigner,
    /** Whether this is Basic for Google Play, whose bytes are Google's. */
    val play: Boolean,
    /** Null where Android did not let the file be read, or it kept changing. */
    val file: InstalledFile.Read?,
)

/** What the page says of a copy. The words are in ui/PublicRecord.kt. */
internal sealed interface RecordState {
    data object NotHere : RecordState
    data object Unreadable : RecordState
    data object TestBuild : RecordState
    data object OtherKey : RecordState
    data object FromPlay : RecordState

    /** The app has more parts (splits) than its one file: nothing is confirmed, whatever a proof says. */
    data object Parts : RecordState

    /** In the record: [witnesses] had seen the entry by [day]. */
    data class Confirmed(val day: LocalDate?, val witnesses: Int) : RecordState

    /** The signed data in use has the proof of this version, for other bytes. */
    data class OtherBytes(val version: ReleaseVersion) : RecordState

    /** Its version name is none that the project uses. */
    data object StrangeVersion : RecordState

    /** A version from before the first that was entered. */
    data object TooOld : RecordState

    /** The signed data in use lists the versions from [old] to [new], and this one is not among them. */
    data class NotListed(val version: ReleaseVersion, val old: ReleaseVersion, val new: ReleaseVersion) : RecordState

    data class NoProof(val version: ReleaseVersion) : RecordState

    /** A proof or a list is here and its reader gave no answer, so that "none has come" would not be true. */
    data object NoAnswer : RecordState
}

/** The day in UTC of a time that a proof gives. */
internal fun dayOf(time: Long): LocalDate = Instant.ofEpochSecond(time).atZone(ZoneOffset.UTC).toLocalDate()

internal fun confirmed(checks: List<ProofCheck>): RecordState.Confirmed? =
    // Of several proofs of one file, the earliest day that is told; one with no day last.
    checks.filterIsInstance<ProofCheck.Seen>().minByOrNull { it.time ?: Long.MAX_VALUE }
        ?.let { RecordState.Confirmed(it.time?.let(::dayOf), it.witnesses) }

/**
 * What to say of [copy] (null where it is not installed), in the one order that is safe: what makes its bytes meaningless
 * for the record comes before any proof. [proofs] are the checks of the proofs kept for it, which can only confirm.
 * [listed] is its place on the list in the signed data in use, and [releases] that list's versions of its edition; only
 * they can say that a copy is not the project's. [isWhole] is false where the reader gave no answer about a proof or about the
 * list.
 */
internal fun recordState(
    copy: InstalledCopy?,
    proofs: List<ProofCheck>,
    listed: ProofCheck?,
    releases: ClosedRange<ReleaseVersion>?,
    isWhole: Boolean = true,
    testBuildsCount: Boolean = TestRecord.TEST_BUILDS_COUNT,
): RecordState {
    copy ?: return RecordState.NotHere
    val file = copy.file ?: return RecordState.Unreadable
    when (copy.signer) {
        RecordSigner.UNREAD -> return RecordState.Unreadable
        RecordSigner.TEST -> if (!testBuildsCount) return RecordState.TestBuild
        RecordSigner.OTHER -> return RecordState.OtherKey
        RecordSigner.PROJECT -> {}
    }
    if (copy.play) return RecordState.FromPlay
    if (file.hasParts) return RecordState.Parts
    confirmed(proofs + listOfNotNull(listed))?.let { return it }
    val version = ReleaseVersion.parse(file.version) ?: return RecordState.StrangeVersion
    return when {
        listed is ProofCheck.OtherBytes -> RecordState.OtherBytes(version)
        version < ReleaseVersion.FIRST -> RecordState.TooOld
        listed is ProofCheck.NotListed && releases != null && version in releases ->
            RecordState.NotListed(version, releases.start, releases.endInclusive)
        else -> if (isWhole) RecordState.NoProof(version) else RecordState.NoAnswer
    }
}

/**
 * Whether a proof that is kept has no more to say: it [holds] for no file on the phone, and each of [copies] was read. The
 * page is read again as the user comes back from an update, and a copy that Android holds back in that moment may be the
 * proof's own.
 */
internal fun isOutlived(holds: Boolean, copies: List<InstalledCopy>): Boolean = !holds && copies.all { it.file != null }

/** What came of a file the user picked: null where one of its proofs holds for a file on this phone, else why not. */
internal fun importRefusal(answer: ProofAnswer?, asked: List<AskedFile>, keys: List<SubmitKey>): ProofRefusal? {
    val checks = when (answer) {
        null -> return ProofRefusal.UNREADABLE
        is ProofAnswer.One -> listOf(answer.file?.let { held(answer.check, asked[it].sha256, keys) } ?: answer.check)
        is ProofAnswer.Listed -> answer.checks.mapIndexed { index, check -> held(check, asked[index].sha256, keys) }
    }
    if (checks.any { it is ProofCheck.Seen }) return null
    // A list's names are signed by nobody: other bytes under a name there are only another file.
    return checks.firstNotNullOfOrNull { (it as? ProofCheck.Refused)?.reason } ?: ProofRefusal.OTHER_FILE
}
