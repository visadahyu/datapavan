package org.visadahyu.datapavan.network.blocking

/**
 * Debug builds only (the A40 real-apps lab's forced arm; its plan's audit, B1): rows of the graded table blocked as
 * `block` rows in every path, for the lab's test of what breaks without a host the table keeps. The table's bytes are
 * rewritten before the engine and Kotlin read them ([BlockingFacts.tableBytes], after [LabRow]), each forced row's grade
 * set to `block` and its condition to `-`, which both parsers need of a `block` row; and an app's exception that keeps a
 * forced row is handed as `block` ([decided]). So the engine's verdicts, lookups, hellos, DNS uncaching and the tie of
 * addresses all follow, since they read the table's grade. The rows are kept in memory only: the process's end clears
 * them. Release builds force nothing: their LabForce, in src/release, changes nothing.
 */
internal object LabForce {
    @Volatile
    private var forced: Set<String> = emptySet()

    /** The hosts forced now. */
    val hosts: Set<String> get() = forced

    /** Forces the rows of [hosts] too, as the table writes them; the caller keeps to hosts the table holds. */
    @Synchronized
    fun force(hosts: Collection<String>) {
        forced = forced + hosts
    }

    /** Forces no row any more. */
    @Synchronized
    fun clear() {
        forced = emptySet()
    }

    /**
     * [table] with each forced row's grade `block` and its condition `-`; every other line, comments and line ends
     * included, as it was. The same array where nothing is forced.
     */
    fun rewrite(table: ByteArray): ByteArray {
        val hosts = forced
        if (hosts.isEmpty()) return table
        val lines = String(table, Charsets.UTF_8).split('\n').map { line ->
            val columns = line.split('\t')
            if (line.startsWith("#") || columns.size != COLUMNS || columns[0] !in hosts) {
                line
            } else {
                (columns.take(3) + listOf("block", "-") + columns.drop(5)).joinToString("\t")
            }
        }
        return lines.joinToString("\n").toByteArray(Charsets.UTF_8)
    }

    /** The rows [decided] for each app with an exception's keep of a forced row handed as `block`. */
    fun decided(decided: Map<Int, Map<String, Grades.Decided>>): Map<Int, Map<String, Grades.Decided>> {
        val hosts = forced
        if (hosts.isEmpty()) return decided
        return decided.mapValues { (_, rows) -> rows.mapValues { (host, grade) -> if (host in hosts) Grades.Decided.BLOCK else grade } }
    }

    private const val COLUMNS = 9
}
