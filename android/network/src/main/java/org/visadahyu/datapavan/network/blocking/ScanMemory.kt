package org.visadahyu.datapavan.network.blocking

/**
 * The network process's own copy of the audit's scan of each app's code, under ADR 0047's profile (W9, part 3, decision
 * 3; the coordinator's answer to the brief's question 6): the profile keeps no scan file, and the audit's copy in its
 * memory goes at each screen-off, so without this one a screen-off would quietly weaken tracker blocking until the next
 * audit (the maintainer's monitoring floor: nothing escapes protection).
 *
 * Kept in this process's memory alone, never on disk, behind Advanced's own lock like every screen of the network part;
 * only for packages installed now, at the version they have now ([merge]: an entry goes when its package is removed or
 * updated); merged per package and version from each successful read of the audit's memory (`ScanShare`), never
 * replaced by a partial or an empty read; wiped by a wipe ([wipe]), and gone with the process. It names only installed
 * apps, which the phone shows anyway (ADR 0047's reason for the scan's row is apps since removed). A wipe while the
 * tunnel runs keeps the grades already handed to the engine, from the copy `Frozen` took, until the tunnel stops.
 */
internal object ScanMemory {
    private var scans: Map<String, ScanResults.Scan> = emptyMap()

    /**
     * Merges [read], one read of the audit's scan, into the copy, and keeps of it only what [installed] (each installed
     * package's `lastUpdateTime`) still has at the same version: the copy as it stands after.
     */
    @Synchronized
    fun merge(read: Map<String, ScanResults.Scan>, installed: Map<String, Long>): Map<String, ScanResults.Scan> {
        scans = merged(scans, read, installed)
        return scans
    }

    /** The copy, of what [installed] still has at the same version. */
    @Synchronized
    fun current(installed: Map<String, Long>): Map<String, ScanResults.Scan> = merge(emptyMap(), installed)

    /** The copy as it stands, for the wipe's frozen grades (`Frozen.freeze`). */
    @Synchronized
    fun copy(): Map<String, ScanResults.Scan> = scans

    /** Whether the copy holds any app's scan. */
    @Synchronized
    fun has(): Boolean = scans.isNotEmpty()

    /** ADR 0047's wipe: the copy goes. */
    @Synchronized
    fun wipe() {
        scans = emptyMap()
    }

    /**
     * [merge] as a pure function the JVM tests hold: each package of [read] replaces its entry, the others stay, and only
     * entries of packages in [installed] at the version they were scanned at are kept.
     */
    fun merged(
        before: Map<String, ScanResults.Scan>,
        read: Map<String, ScanResults.Scan>,
        installed: Map<String, Long>,
    ): Map<String, ScanResults.Scan> = (before + read).filter { (name, scan) -> installed[name] == scan.lastUpdate }
}
