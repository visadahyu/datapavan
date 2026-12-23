package org.visadahyu.datapavan.network.outside

import org.visadahyu.datapavan.network.Stretches

/**
 * What "Now" says went outside the tunnel, for debug builds' dump and lab/byte-count/product.py, which judges it:
 *
 *   outside-access true|false
 *   outside-app PACKAGE[,PACKAGE] from MS to MS|- least RECEIVED SENT most RECEIVED SENT|-     by the time since the phone started
 *   outside-stretch WHY LENGTH_MS|- moved RECEIVED SENT|unknown|-                               the newest first
 *   outside-end
 */
internal object OutsideDump {
    fun lines(told: Outside.Told, stretches: Stretches.Told): List<String> = buildList {
        add("outside-access ${told.access}")
        for (line in told.lines) {
            val most = line.most?.let { "${it.received} ${it.sent}" } ?: "-"
            add(
                "outside-app ${line.packages.joinToString(",")} from ${line.from} to ${line.to ?: "-"} " +
                    "least ${line.least.received} ${line.least.sent} most $most",
            )
        }
        for (one in stretches.stretches) {
            val moved = one.moved?.let { moved -> moved.ways?.let { "${it.received} ${it.sent}" } ?: "unknown" } ?: "-"
            add("outside-stretch ${one.why.name.lowercase()} ${one.lasted ?: "-"} moved $moved")
        }
        add("outside-end")
    }
}
