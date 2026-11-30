package org.visadahyu.datapavan.network.setup

/**
 * The phone makers' battery managers, step by step (data/battery/steps.tsv; W9, part 2), as the checklist's battery
 * item shows them: chosen by `Build.MANUFACTURER` and the Android version. Every step has its source and its licence;
 * a row without them is refused, and a maker with no sourced step for this Android version gets no guide, never a
 * guessed one. Pure: the JVM tests hold the choice and the refusals.
 */
object BatteryGuides {
    /** Where a step was read: the maker's own page, or dontkillmyapp.com under CC BY 4.0. */
    enum class Licence(val word: String) { MAKER("maker"), CC_BY("CC-BY-4.0") }

    /** One step: [string] is the network part's string that says it, [labels] the maker's words that fill its places. */
    data class Step(
        val maker: String,
        val apis: IntRange,
        val order: Int,
        val string: String,
        val labels: List<List<String>>,
        val source: String,
        val licence: Licence,
        /** A phone's model and build that showed it, or null while it was not seen on one. */
        val checkedOn: String?,
        /** Waiting for the maintainer's look on the Galaxy A56 (never driven by an agent). */
        val confirmOnA56: Boolean,
    )

    /** The file's name in the assets. */
    const val ASSET = "battery-steps.tsv"

    /** The strings a step may name, each with how many labels it takes. */
    val STRINGS = mapOf(
        "battery_step_open" to 1,
        "battery_step_off" to 1,
        "battery_step_on" to 1,
        "battery_step_add" to 1,
        "battery_step_add_either" to 2,
        "battery_step_remove" to 2,
        "battery_step_app" to 0,
        "battery_step_on_app" to 0,
        "battery_step_choose" to 1,
        "battery_step_choose_for_app" to 1,
    )

    private val MAKER = Regex("[a-z][a-z0-9 _-]{0,31}")
    private val API = Regex("""(\d{2})-(\d{0,2})""")
    private val SOURCE = Regex("""https://[A-Za-z0-9.-]+/\S*""")

    /** The rows of [text] that hold to the file's form; any other is left out, never guessed into a step. */
    fun parse(text: String): List<Step> = text.lineSequence()
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .mapNotNull(::row)
        .toList()

    private fun row(line: String): Step? {
        val cells = line.split('\t')
        if (cells.size != 8) return null
        val (maker, api, order, string, labels, source, licence, checked) = cells
        if (!MAKER.matches(maker)) return null
        val range = API.matchEntire(api) ?: return null
        val low = range.groupValues[1].toInt().takeIf { it in 29..99 } ?: return null
        val high = if (range.groupValues[2].isEmpty()) Int.MAX_VALUE else range.groupValues[2].toIntOrNull()?.takeIf { it >= low } ?: return null
        val place = order.toIntOrNull()?.takeIf { it in 1..20 } ?: return null
        val takes = STRINGS[string] ?: return null
        val filled = if (labels == "-") emptyList() else labels.split('|').map { label -> label.split(" > ").map(String::trim) }
        if (filled.size != takes || filled.any { path -> path.any(String::isBlank) }) return null
        if (!SOURCE.matches(source)) return null
        val kind = Licence.entries.firstOrNull { it.word == licence } ?: return null
        // A step adapted from dontkillmyapp.com names its page there for the maker; a maker's names the maker's own site
        // (the review's minor: never any other https host).
        if (kind == Licence.CC_BY && source != "https://dontkillmyapp.com/$maker") return null
        if (kind == Licence.MAKER && source.substringAfter("https://").substringBefore('/') !in SITES[maker].orEmpty()) return null
        val checkedOn = checked.removePrefix("device:").takeIf { checked.startsWith("device:") && it.isNotBlank() }
        val a56 = checked == "confirm:A56"
        if (checkedOn == null && !a56 && checked != "unchecked") return null
        return Step(maker, low..high, place, string, filled, source, kind, checkedOn, a56)
    }

    private operator fun <T> List<T>.component6(): T = this[5]
    private operator fun <T> List<T>.component7(): T = this[6]
    private operator fun <T> List<T>.component8(): T = this[7]

    /**
     * The guide for [maker] (`Build.MANUFACTURER`, any case) on [sdk]: its steps in order, or none. A range whose steps
     * are not numbered 1 to n without a gap is no guide, since a step would be missing.
     */
    fun of(steps: List<Step>, maker: String, sdk: Int): List<Step> {
        val mine = steps.filter { it.maker == maker.lowercase().trim() && sdk in it.apis }.sortedBy { it.order }
        return mine.takeIf { it.map(Step::order) == (1..it.size).toList() }.orEmpty()
    }

    /**
     * Each maker's own sites, where a step under the maker's licence must be read: its help pages, and no other host
     * (scripts/battery-guides.py reads this list too).
     */
    val SITES = mapOf(
        "samsung" to setOf("www.samsung.com"),
        "xiaomi" to setOf("www.mi.com"),
        "huawei" to setOf("consumer.huawei.com"),
        "realme" to setOf("www.realme.com"),
        "vivo" to setOf("www.vivo.com", "www.vivoglobal.ph"),
    )

    /** The makers' names as the checklist writes them, by `Build.MANUFACTURER` in lower case. */
    val NAMES = mapOf(
        "samsung" to "Samsung",
        "xiaomi" to "Xiaomi",
        "huawei" to "Huawei",
        "realme" to "realme",
        "vivo" to "vivo",
    )
}
