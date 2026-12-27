package org.visadahyu.datapavan.network.activity

import org.visadahyu.datapavan.network.activity.SendMarks.Past
import org.visadahyu.datapavan.network.activity.SendMarks.Values

/**
 * Made-up apps of a made-up phone, a day's ten numbers at a time, and the days on which a second program marks each (`made-up-days.tsv`
 * among the test resources, from the research lane; no phone was read).
 */
internal object MadeUpDays {
    private const val MB = 1_000_000L

    /** The product's set, and the research lane's two stricter ones, by which the file's marks were made too. */
    val SETS = listOf(SendMarks.S1, Values("S2", 10_000, 100_000, 3, 5 * MB, true), Values("S3", MB, MB, 3, 5 * MB, false))

    class App(
        val number: Int,
        /** The day of its installation, or -1 where that was before the first. */
        val installed: Int,
        val days: Array<LongArray?>,
        val counts: BooleanArray,
        val marks: MutableMap<Pair<Values, Past>, List<Int>> = LinkedHashMap(),
    )

    fun marked(marks: IntArray): List<Int> = marks.indices.filter { marks[it] != 0 }

    fun read(): List<App> {
        val lines = checkNotNull(javaClass.getResourceAsStream("made-up-days.tsv")).bufferedReader().readLines().filter { !it.startsWith("#") }.map { it.split('\t') }
        val counts = lines.single { it[0] == "counts" }[1].map { it == '1' }.toBooleanArray()
        val apps = ArrayList<App>()
        for (f in lines) when (f[0]) {
            "counts" -> Unit
            "app" -> apps += App(f[1].toInt(), f[2].toInt(), arrayOfNulls(counts.size), counts)
            "d" -> apps.last().days[f[1].toInt()] = LongArray(SendMarks.NUMBERS).also { day -> f.drop(2).map { it.split(':') }.forEach { (place, bytes) -> day[place.toInt()] = bytes.toLong() } }
            "m" -> apps.last().marks[SETS.first { it.name == f[1] } to Past.valueOf(f[2])] = f.drop(3).filter { it.isNotEmpty() }.map { it.toInt() }
            else -> error("a line of the file that is none: $f")
        }
        return apps
    }
}
