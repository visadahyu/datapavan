package org.visadahyu.datapavan.network.sensors

/**
 * Who hears each piece of the sensor log as Android told of it, a recording or a camera in use on one side of an edge of the phone's
 * own call: the lab's check, which judges each recording by itself, in debug builds alone. The log itself holds uses, not pieces, and
 * in a release build nobody hears any. Called under the log's lock.
 */
internal interface Pieces {
    /** One began; [piece] says how it stands, whenever it is asked. */
    fun began(piece: () -> SensorSession)

    /** The log was cleared, and nothing of before is held. */
    fun cleared()
}
