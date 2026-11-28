package org.visadahyu.datapavan.audit

/**
 * The reads of the phone's identity in the audit (the identity unit, ADR 0056), apart from Android so that they are
 * tested: the system's security patch, its partitions' builds, and how a value from the system or the hardware is
 * shown. Nothing here is kept: each audit reads it again.
 */

/**
 * `Build.VERSION.SECURITY_PATCH` as `YYYYMM`, as the attestation states the patch level, or null unless it is exactly
 * `YYYY-MM-DD` with a month of 1 to 12.
 */
internal fun securityPatchMonth(text: String?): Int? {
    val match = text?.let(SECURITY_PATCH::matchEntire) ?: return null
    val (year, month) = match.destructured
    return month.toInt().takeIf { it in 1..12 }?.let { year.toInt() * 100 + it }
}

private val SECURITY_PATCH = Regex("([0-9]{4})-([0-9]{2})-[0-9]{2}")

/** A partition's build, from its fingerprint: the build ID and the incremental. */
data class PartitionBuild(val id: String, val incremental: String)

/**
 * The build of a fingerprint `brand/product/device:release/id/incremental:type/tags`: exactly three `:`-parts, the
 * middle one exactly three `/`-parts, the ID and incremental not empty; null for anything else. The product names
 * are left out: stock firmware names other products in its partitions than in `Build.FINGERPRINT` (the Galaxy A40,
 * `a40xx` against `a40eea`; the A56, `a56xnaxx` against `a56xnatur`), and so does Google's Android 17 image.
 */
internal fun partitionBuild(fingerprint: String?): PartitionBuild? {
    val parts = fingerprint?.split(':')?.takeIf { it.size == 3 } ?: return null
    val build = parts[1].split('/').takeIf { it.size == 3 } ?: return null
    val (id, incremental) = build[1] to build[2]
    return if (id.isEmpty() || incremental.isEmpty()) null else PartitionBuild(id, incremental)
}

/**
 * The system's and the vendor's builds among [partitions] (`Build.getFingerprintedPartitions()`, as name and
 * fingerprint), picked by name whatever their order; null where a partition is missing or its fingerprint malformed.
 */
internal fun systemAndVendor(partitions: List<Pair<String, String>>): Pair<PartitionBuild?, PartitionBuild?> {
    fun named(name: String) = partitions.filter { it.first == name }.singleOrNull()?.second?.let(::partitionBuild)
    return named(PARTITION_SYSTEM) to named(PARTITION_VENDOR)
}

/** `Build.Partition.PARTITION_NAME_SYSTEM`, and the vendor partition's name, which Build gives no constant. */
internal const val PARTITION_SYSTEM = "system"
internal const val PARTITION_VENDOR = "vendor"

/** The longest value shown, in characters (code points). */
internal const val SHOWN_CHARACTERS = 64

/**
 * A value from the system or the hardware (a maker's or a model's name, a build), for display only: without control,
 * format, line and paragraph separator, surrogate, private-use and unassigned characters (Unicode's Cc, Cf, Zl, Zp,
 * Cs, Co, Cn), which could reorder or break the words around it, and at most [SHOWN_CHARACTERS] characters. The
 * rules compare the same values without those characters, whatever their length ([visibleValue]).
 */
internal fun shownValue(text: String): String {
    val kept = withoutHidden(text)
    val end = if (kept.codePointCount(0, kept.length) > SHOWN_CHARACTERS) kept.offsetByCodePoints(0, SHOWN_CHARACTERS) else kept.length
    return kept.substring(0, end).trim()
}

/**
 * [text] without the characters [shownValue] drops, trimmed, and not cut: the form in which the rules and the phone's
 * page compare a value, so that a difference made only of characters the display drops (a zero-width space, a NUL)
 * raises no card whose two sides read the same (the identity unit's review, n5).
 */
internal fun visibleValue(text: String): String = withoutHidden(text).trim()

/** Two names alike in their visible forms ([visibleValue]), without case, whatever the phone's language (in Turkish, I and ı stay apart otherwise). */
internal fun sameName(attested: String, stated: String) = visibleValue(attested).equals(visibleValue(stated), ignoreCase = true)

private fun withoutHidden(text: String): String {
    val kept = StringBuilder()
    var at = 0
    while (at < text.length) {
        val point = text.codePointAt(at)
        at += Character.charCount(point)
        if (Character.getType(point) !in HIDDEN) kept.appendCodePoint(point)
    }
    return kept.toString()
}

private val HIDDEN = setOf(
    Character.CONTROL, Character.FORMAT, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR,
    Character.SURROGATE, Character.PRIVATE_USE, Character.UNASSIGNED,
).map(Byte::toInt).toSet()
