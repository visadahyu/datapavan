package org.visadahyu.datapavan.datapack

import java.security.MessageDigest
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeParseException

/**
 * A policy by which proofs of the public record are checked (ADR 0062, decision 3): which logs and witnesses count, as
 * the text the engine reads, and the last day on which a proof made under it counts ([until]; null while it is in use).
 */
class RecordPolicy(val name: String, val text: ByteArray, val until: LocalDate?) {
    /** The last second of [until] in UTC, in seconds since 1970, or null. */
    val lastSecond: Long? get() = until?.plusDays(1)?.atStartOfDay(ZoneOffset.UTC)?.toEpochSecond()?.minus(1)

    override fun equals(other: Any?): Boolean =
        other is RecordPolicy && name == other.name && until == other.until && text.contentEquals(other.text)

    override fun hashCode(): Int = name.hashCode()
}

/**
 * The policies held: the APK's and an imported pack's, by name. A named policy's text never changes: where the two
 * differ, the APK's is used. Its end can only come earlier, so the earlier of the two counts, and a pack cannot drop a
 * policy that the APK holds. A pack that changes what is held is a change of trust ([TrustChange.RECORD_POLICIES]).
 *
 * An end serves a policy that is replaced. Where its witnesses' keys were stolen, the thief writes the times too, and only
 * a release of the app without the policy helps.
 */
object RecordPolicies {
    const val DATASET = "transparency"
    const val TABLE = "$DATASET/policies.tsv"

    /** The most that are held in all, as many as the engine takes in one question; the APK's own are never the ones left out. */
    private const val MAX_POLICIES = 16
    private val NAME = Regex("[a-z0-9][a-z0-9-]{0,63}")
    private val END = Regex("-|20[0-9]{2}-[0-9]{2}-[0-9]{2}")

    fun path(name: String): String = "$DATASET/policy-$name.txt"

    /**
     * What is held over the APK's pack [bundled] and the imported pack in use [installed] (or null), in the order in which
     * a proof that names no policy is tried: the newest first, the last row of a table, and a pack's own before the APK's.
     */
    fun held(bundled: DataPack, installed: DataPack?): List<RecordPolicy> {
        val ours = read(bundled)
        val theirs = installed?.let(::read).orEmpty().associateBy { it.name }
        val kept = ours.map { policy -> RecordPolicy(policy.name, policy.text, earlier(policy.until, theirs[policy.name]?.until)) }
        val names = ours.map { it.name }.toSet()
        return theirs.values.filter { it.name !in names }.take(MAX_POLICIES - kept.size) + kept
    }

    /** The policies of one pack, the last row first. A row whose file is missing or another one holds nothing. */
    private fun read(pack: DataPack): List<RecordPolicy> {
        val rows = pack.text(TABLE)?.lineSequence().orEmpty()
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { line ->
                val (name, sha256, until) = line.split('\t').takeIf { it.size == 3 } ?: return@mapNotNull null
                val text = if (NAME.matches(name) && END.matches(until)) pack.file(path(name)) else null
                if (text == null || sha256(text) != sha256) return@mapNotNull null
                try {
                    RecordPolicy(name, text, if (until == "-") null else LocalDate.parse(until))
                } catch (_: DateTimeParseException) {
                    // An end that cannot be read is an end all the same: such a row holds nothing.
                    null
                }
            }
            .take(MAX_POLICIES).toList()
        // A name twice: the first row's text, and the earliest end.
        return rows.groupBy { it.name }.values
            .map { same -> RecordPolicy(same.first().name, same.first().text, same.map { it.until }.reduce(::earlier)) }
            .reversed()
    }

    private fun earlier(one: LocalDate?, other: LocalDate?): LocalDate? = listOfNotNull(one, other).minOrNull()

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(java.util.Locale.ROOT, it) }
}
