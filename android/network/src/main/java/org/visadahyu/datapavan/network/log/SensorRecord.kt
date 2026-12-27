package org.visadahyu.datapavan.network.log

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.visadahyu.datapavan.network.sensors.Basis
import org.visadahyu.datapavan.network.sensors.Candidate
import org.visadahyu.datapavan.network.sensors.Edge
import org.visadahyu.datapavan.network.sensors.Inferred
import org.visadahyu.datapavan.network.sensors.Reason
import org.visadahyu.datapavan.network.sensors.SensorKind
import org.visadahyu.datapavan.network.sensors.SensorUse.Silence

/**
 * A record of the sensor log in the sealed history (ADR 0060, decision 3; ADR 0037, decision 7): the second kind of record
 * under the same day keys, beside the engine's [LogRecord]s, with a version of its own. Its first byte is one no version of
 * those has ([MARK]), so that neither reader takes the other's for its own. [bytes] writes it and [parse] reads it; one
 * fixture holds both (`sensor-records.hex` among the test resources). A record of a version, a code or a length this does
 * not know is not read, never read as another.
 *
 * The row says which local day it is of; nothing else here does, but a [Session]'s own times.
 */
internal sealed interface SensorRecord {
    /** One end of a [Session]: when, by the wall clock; why there; and the screen and the lock then. */
    data class Side(
        val wall: Long,
        /** The sensor or the log; null where the local day ends, the use going on in the next day's record. */
        val by: Edge?,
        /** Null with [by]. */
        val interactive: Boolean? = null,
        val locked: Boolean? = null,
    )

    /**
     * A recording or a camera's use, neither edge of it a call's: its two times, on this day. Nothing here says whether a
     * call was up within it.
     */
    data class Session(
        val kind: SensorKind,
        /** A recording's audio source, as Android gives it; null for a camera. */
        val source: Int?,
        /** The camera's id; null for a recording. */
        val camera: String?,
        val start: Side,
        val end: Side,
        /** Whether Android gave a recording silence; null for a camera. */
        val silence: Silence?,
        val inferred: Inferred,
        /** The one app that Android's own record had for all of it, with the optional mode on (ADR 0060, decision 4); beside [inferred], the log's own list. */
        val recorded: String? = null,
    ) : SensorRecord

    /**
     * All else of a day that the log ran for hours of ([org.visadahyu.datapavan.network.sensors.SensorHistory]): one for each
     * such day, whatever is in it, and as long as any other ([LENGTHS]), so that on a locked phone too no row tells of a call.
     * It has no time.
     */
    data class Day(
        /** How many uses ran under the phone's own call mode, and for how long: of those alone that have no [Session]. */
        val recordings: Int,
        val microphoneMinutes: Int,
        val cameras: Int,
        val cameraMinutes: Int,
        /** How many uses of the day have no record, there having been too many. */
        val leftOut: Int,
        val touched: List<Touched>,
        val running: List<Running>,
    ) : SensorRecord

    /**
     * The uses that a call touches, or that a mode any app can set may have made a call's, and whose most likely app is the
     * same: how many they were is not told. Minutes in coarse steps, rounded up; the candidates of all of them, of their reasons
     * only what the phone was set to ([Reason.AT_ANY_TIME]), since the connections say when an app was in use.
     */
    data class Touched(
        val kind: SensorKind,
        /** Outside the phone's own call. */
        val outsideMinutes: Int,
        /** Where it "may have been during a call". */
        val maybeMinutes: Int,
        /** Of those two, how long Android gave it silence. */
        val silencedMinutes: Int,
        val inferred: Inferred,
        /**
         * Whether the one app of [inferred] is by Android's own record, for each of these uses: it stands alone, in place of all that were active
         * then, any of which could date a call beside the connection log.
         */
        val recorded: Boolean = false,
    )

    /** What still ran as the day ended, by its most likely app: its times, if it has any, come when it is over. [recorded] as in [Touched]. */
    data class Running(val kind: SensorKind, val inferred: Inferred, val recorded: Boolean = false)

    /** The record as it is sealed. */
    fun bytes(): ByteArray {
        val b = ByteBuffer.allocate(atMost()).order(ByteOrder.LITTLE_ENDIAN).put(MARK).put(VERSION)
        when (this) {
            is Session -> {
                require((source == null) == (kind == SensorKind.CAMERA) && (silence == null) == (kind == SensorKind.CAMERA))
                b.put(SESSION).put(code(KINDS, kind))
                if (source != null) b.putInt(source) else text(b, camera.orEmpty())
                b.putLong(start.wall).putLong(end.wall).put(side(start)).put(side(end))
                b.put(if (silence == null) 0 else code(SILENCES, silence))
                apps(b, inferred)
                text(b, recorded.orEmpty())
            }
            is Day -> {
                b.put(DAY).putInt(recordings).putInt(microphoneMinutes).putInt(cameras).putInt(cameraMinutes).putInt(leftOut)
                b.put(size(touched))
                for (one in touched) {
                    b.put(code(KINDS, one.kind)).putInt(one.outsideMinutes).putInt(one.maybeMinutes).putInt(one.silencedMinutes)
                    apps(b, undated(one.inferred))
                    alone(b, one.recorded, one.inferred)
                }
                b.put(size(running))
                for (one in running) {
                    apps(b.put(code(KINDS, one.kind)), undated(one.inferred))
                    alone(b, one.recorded, one.inferred)
                }
                return b.array().copyOf(lengthOf(b.position()))
            }
        }
        return b.array().copyOf(b.position())
    }

    /** No fewer bytes than this record has: what it holds beside its texts, and three for each letter of those. */
    private fun atMost(): Int {
        fun of(text: String) = 2 + minOf(TEXT, 3 * text.length)
        fun of(inferred: Inferred) = inferred.candidates.sumOf { of(it.app) }
        return BESIDE_TEXTS + when (this) {
            is Session -> of(camera.orEmpty()) + of(inferred) + of(recorded.orEmpty())
            is Day -> touched.sumOf { BESIDE_TEXTS + of(it.inferred) } + running.sumOf { BESIDE_TEXTS + of(it.inferred) }
        }
    }

    companion object {
        /** What a sensor's record begins with, where the engine's begin with their version, from 1 up. */
        const val MARK: Byte = 0x53
        const val VERSION: Byte = 1

        private const val SESSION: Byte = 1
        private const val DAY: Byte = 2

        /**
         * How long a day's record is: the first of these that holds it, the rest noughts; one longer than the last, a multiple of
         * that. The first is far more than the days measured need: some fifty apps' names.
         */
        val LENGTHS = listOf(2_048, 8_192, 32_768, 131_072)

        private fun lengthOf(needed: Int): Int = LENGTHS.firstOrNull { needed <= it } ?: LENGTHS.last().let { (needed + it - 1) / it * it }

        // Each code is the place in its list, from 1: a new one goes last, and none is ever moved.
        private val KINDS = listOf(SensorKind.MICROPHONE, SensorKind.CAMERA)
        private val SILENCES = listOf(Silence.NEVER, Silence.PARTLY, Silence.THROUGHOUT)
        private val BASES = listOf(Basis.EVENTS, Basis.NO_ACCESS, Basis.LOCKED, Basis.REFUSED, Basis.NOT_TOLD)
        private val EDGES = listOf(Edge.SENSOR, Edge.LOG)

        /** A reason is a bit, by its place from the lowest; the highest of the byte says that the app holds the permission. */
        private val REASONS = listOf(
            Reason.SERVICE_OF_SENSOR, Reason.IN_USE, Reason.SERVICE, Reason.JUST_LEFT, Reason.ACCESSIBILITY, Reason.ASSISTANT,
            Reason.KEYBOARD,
        )
        private const val GRANTED = 0x80
        private const val SCREEN_ON = 0x10
        private const val LOCKED = 0x20

        /** The longest text, by the byte that says how long; Android's package names are shorter. */
        private const val TEXT = 255

        /** More than any record has beside its texts: its three first bytes, two times, five numbers and some codes. */
        private const val BESIDE_TEXTS = 64

        /** Whether [bytes] are a sensor's record, of whatever version, rather than one of the engine's. */
        fun isOne(bytes: ByteArray): Boolean = bytes.isNotEmpty() && bytes[0] == MARK

        /** The record in [bytes], or null if it is not one this reads. */
        fun parse(bytes: ByteArray): SensorRecord? = try {
            val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            require(b.get() == MARK && b.get() == VERSION)
            val record = when (b.get()) {
                SESSION -> {
                    val kind = of(KINDS, b.get())
                    val recording = kind == SensorKind.MICROPHONE
                    val source = if (recording) b.int else null
                    val camera = if (recording) null else text(b)
                    val (start, end) = b.long to b.long
                    require(start <= end)
                    val sides = side(start, b.get()) to side(end, b.get())
                    val silence = b.get()
                    Session(
                        kind, source, camera, sides.first, sides.second,
                        if (recording) of(SILENCES, silence) else null.also { require(silence.toInt() == 0) },
                        apps(b).also { of -> require(of.candidates.all { it.reasons.isNotEmpty() }) }, text(b).ifEmpty { null },
                    )
                }
                DAY -> {
                    val day = Day(
                        count(b), count(b), count(b), count(b), count(b),
                        List(b.get().toInt() and 0xff) {
                            val one = Touched(of(KINDS, b.get()), count(b), count(b), count(b), undated(apps(b)))
                            one.copy(recorded = alone(b, one.inferred))
                        },
                        List(b.get().toInt() and 0xff) { Running(of(KINDS, b.get()), undated(apps(b))).let { it.copy(recorded = alone(b, it.inferred)) } },
                    )
                    require(bytes.size == lengthOf(b.position()))
                    while (b.hasRemaining()) require(b.get().toInt() == 0)
                    day
                }
                else -> null
            }
            record.takeIf { !b.hasRemaining() }
        } catch (e: java.nio.BufferUnderflowException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }

        private fun <T> code(list: List<T>, value: T): Byte = (list.indexOf(value) + 1).also { require(it > 0) { "no code" } }.toByte()

        private fun <T> of(list: List<T>, code: Byte): T = requireNotNull(list.getOrNull(code - 1))

        private fun size(list: List<*>): Byte = list.size.also { require(it <= 255) }.toByte()

        private fun count(b: ByteBuffer): Int = b.int.also { require(it >= 0) }

        private fun side(side: Side): Byte {
            val by = side.by ?: return 0
            return (code(EDGES, by) + (if (side.interactive == true) SCREEN_ON else 0) + (if (side.locked == true) LOCKED else 0)).toByte()
        }

        private fun side(wall: Long, code: Byte): Side {
            if (code.toInt() == 0) return Side(wall, null)
            val flags = code.toInt() and 0xf0
            require(flags and (SCREEN_ON or LOCKED).inv() == 0)
            return Side(wall, of(EDGES, (code.toInt() and 0x0f).toByte()), flags and SCREEN_ON != 0, flags and LOCKED != 0)
        }

        private fun apps(b: ByteBuffer, inferred: Inferred) {
            b.put(code(BASES, inferred.basis)).putInt(inferred.more).put(size(inferred.candidates))
            for (app in inferred.candidates) {
                val why = app.reasons.sumOf { 1 shl REASONS.indexOf(it) }
                b.put((why or if (app.granted) GRANTED else 0).toByte())
                text(b, app.app)
            }
        }

        /** A day's record says of no app that it was active: such a reason is neither written there nor read. */
        private fun undated(inferred: Inferred): Inferred = inferred.also { of -> require(of.candidates.all { Reason.AT_ANY_TIME.containsAll(it.reasons) }) }

        private fun apps(b: ByteBuffer): Inferred {
            val basis = of(BASES, b.get())
            val more = count(b)
            val apps = List(b.get().toInt() and 0xff) {
                val flags = b.get().toInt() and 0xff
                val why = REASONS.filterIndexedTo(HashSet()) { bit, _ -> flags and (1 shl bit) != 0 }
                Candidate(text(b), why, granted = flags and GRANTED != 0)
            }
            require(basis == Basis.EVENTS || (apps.isEmpty() && more == 0))
            return Inferred(basis, apps, more)
        }

        /** Whether the apps before it are the one that Android's record had. */
        private fun alone(b: ByteBuffer, recorded: Boolean, inferred: Inferred) {
            require(!recorded || inferred.candidates.size == 1 && inferred.more == 0)
            b.put(if (recorded) 1 else 0)
        }

        private fun alone(b: ByteBuffer, inferred: Inferred): Boolean {
            val code = b.get().toInt()
            require(code == 0 || code == 1 && inferred.candidates.size == 1 && inferred.more == 0)
            return code == 1
        }

        private fun text(b: ByteBuffer, text: String) {
            val bytes = text.toByteArray(Charsets.UTF_8).let { if (it.size > TEXT) it.copyOf(TEXT) else it }
            b.put(bytes.size.toByte()).put(bytes)
        }

        private fun text(b: ByteBuffer): String {
            val bytes = ByteArray(b.get().toInt() and 0xff).also { b.get(it) }
            return String(bytes, Charsets.UTF_8)
        }
    }
}

/**
 * A row the connection log writes beside the engine's records, filed under [day]: no app's, since it may name several.
 * [ofWholeDay], where it is a day's record, which comes once the day is over; [forComparing], where it serves the comparison of an
 * app's days alone ([DayRecord]), for which the log must keep them for [ConnectionLog.KEPT_TO_COMPARE] days.
 */
internal class HeldRow(val day: Long, val bytes: ByteArray, val ofWholeDay: Boolean = false, val forComparing: Boolean = false)

/**
 * Who holds rows for the connection log until it writes ([ConnectionLog.beside]): the sensor log, and beside it the day's marks. Asked
 * on the log's own thread.
 */
internal interface HeldRows {
    /** What is due now, held until it is [written]: asked again before that, it gives the same, and what fell due since. */
    fun due(): List<HeldRow>

    /** What [due] gave last is on the disk, or is not to be: it is held no more. */
    fun written()

    /** The history was wiped, or begins to be kept: nothing of before now is to be written after. */
    fun forget()
}

/** Several that hold rows, as one: what they have due is written together or not at all. */
internal class HeldTogether(private val all: List<HeldRows>) : HeldRows {
    override fun due(): List<HeldRow> = all.flatMap { it.due() }
    override fun written() = all.forEach { it.written() }
    override fun forget() = all.forEach { it.forget() }
}
