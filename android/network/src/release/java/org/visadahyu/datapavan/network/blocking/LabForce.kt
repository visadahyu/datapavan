package org.visadahyu.datapavan.network.blocking

/** Release builds force no row of the graded table; the debug build's forced arm is in src/debug. */
internal object LabForce {
    val hosts: Set<String> get() = emptySet()

    @Suppress("UNUSED_PARAMETER")
    fun force(hosts: Collection<String>) = Unit

    fun clear() = Unit

    fun rewrite(table: ByteArray): ByteArray = table

    fun decided(decided: Map<Int, Map<String, Grades.Decided>>): Map<Int, Map<String, Grades.Decided>> = decided
}
