package org.visadahyu.datapavan.network.sensorspike

import org.visadahyu.datapavan.network.sensors.Pieces
import org.visadahyu.datapavan.network.sensors.SensorLog
import org.visadahyu.datapavan.network.sensors.SensorSession

/**
 * Debug builds only: each piece the product's log told of, as Android gave it, for `sensor-log` and the lab's check, which judges
 * each recording by itself (criteria 1 to 5). At most [SensorLog.MAX_SESSIONS] of them, the shortest going first, as the log did
 * while it held pieces itself. Called and read under the log's lock ([org.visadahyu.datapavan.network.sensors.SensorWatch.still]).
 */
internal class KeptPieces : Pieces {
    private val held = ArrayList<() -> SensorSession>()
    var dropped = 0
        private set

    override fun began(piece: () -> SensorSession) {
        held += piece
        if (held.size <= SensorLog.MAX_SESSIONS) return
        val old = held.subList(0, held.size - SensorLog.RECENT_SESSIONS).filter { it().end != null }
        held.remove(old.minByOrNull { one -> one().let { (it.end?.elapsed ?: 0) - it.start.elapsed } } ?: held.first())
        dropped++
    }

    override fun cleared() {
        held.clear()
        dropped = 0
    }

    fun shown(): List<SensorSession> = held.map { it() }
}
