package org.visadahyu.datapavan.network.outside

import android.os.Build

/** Bytes received and sent. */
internal data class Ways(val received: Long = 0, val sent: Long = 0) {
    operator fun plus(other: Ways) = Ways(received + other.received, sent + other.sent)
    operator fun minus(other: Ways) = Ways(received - other.received, sent - other.sent)

    /** Each way, never less than nought. */
    fun floored() = Ways(received.coerceAtLeast(0), sent.coerceAtLeast(0))
}

/**
 * What the engine carried in the tunnel ([org.visadahyu.datapavan.network.Engine.nativeCounted]; core/net/src/engine/counted.rs):
 * for each app what it received and the most that Android can have counted of what it sent, and what was [placed] of all that
 * the tunnel read, at the least that Android can have counted of it.
 */
internal data class Counted(val placed: Long, val apps: Map<Int?, Ways>) {
    fun of(uid: Int): Ways = apps[uid] ?: Ways()

    /** What it carried for the apps that [counts] says, null for traffic Android named no app for. */
    fun sum(counts: (Int?) -> Boolean = { true }): Ways = apps.entries.fold(Ways()) { all, (uid, ways) -> if (counts(uid)) all + ways else all }

    companion object {
        val NONE = Counted(0, emptyMap())

        /** The engine's answer; [NONE] where no engine runs, and for one that is not whole. */
        fun parse(values: LongArray): Counted {
            if ((values.size - 1) % 3 != 0) return NONE
            val apps = (1 until values.size step 3).associate { i ->
                values[i].toInt().takeIf { it >= 0 } to Ways(values[i + 1], values[i + 2])
            }
            return Counted(values[0], apps)
        }
    }
}

/**
 * Whether Android here counts sent bytes with `xt_qtaguid`, resent and unsent ones among them: 10 to 29 % high on the lab's
 * Galaxy A40 (the guided check's spike). A kernel below 4.9 always; on Android 10 and 11 one below 4.14 too, since Android 10 still
 * counts so on a phone that first came out with Android 8, and Android 11 with a kernel of 4.9 (netd's `bpfloader`). An unknown
 * version is taken as new.
 */
internal fun countsHigh(sdk: Int = Build.VERSION.SDK_INT, kernel: String? = System.getProperty("os.version")): Boolean {
    val (major, minor) = Regex("""^(\d+)\.(\d+)""").find(kernel.orEmpty())?.destructured ?: return false
    val below = { a: Int, b: Int -> major.toInt() < a || (major.toInt() == a && minor.toInt() < b) }
    return below(4, 9) || (sdk <= Build.VERSION_CODES.R && below(4, 14))
}

/**
 * One reading of Android's count of every app of this user, over Wi-Fi and over mobile data, by the call an app may make
 * (`NetworkStatsManager.querySummary`), from [began] to [ended] by the time since the phone started. Android answers each of the
 * two questions with what it last counted, and [mobileFirst] says which was asked first ([Proof]). [before] and [after] are the
 * engine's own count, read just before and just after, and [interfaces] what Android counted as sent on the VPN's interfaces, read
 * after that where it is wanted and Android tells it (from 12 on).
 */
internal class Reading(
    val began: Long,
    val ended: Long,
    private val wifi: Map<Int, Ways>,
    private val mobile: Map<Int, Ways>,
    val mobileFirst: Boolean = false,
    val before: Counted = Counted.NONE,
    val after: Counted = Counted.NONE,
    val interfaces: Long? = null,
) {
    val uids: Set<Int> get() = wifi.keys + mobile.keys

    fun of(uid: Int): Ways = (wifi[uid] ?: Ways()) + (mobile[uid] ?: Ways())

    /** Whether any app's count of mobile data ([mobile]), or of Wi-Fi, is more here than in [earlier]. */
    fun grewSince(earlier: Reading, mobile: Boolean): Boolean {
        val was = if (mobile) earlier.mobile else earlier.wifi
        return (if (mobile) this.mobile else wifi).any { (uid, ways) ->
            val then = was[uid] ?: Ways()
            ways.received > then.received || ways.sent > then.sent
        }
    }
}

/**
 * What each reading is known to hold. Android answers with an old count for 15 seconds after any app's question, and so for as
 * long as an app goes on asking, and no app is told. But where a reading says more than an earlier one, Android has counted
 * since that one began: so it holds all that moved **before the earlier one began** (`Run.since` in lab/byte-count/check.py).
 *
 * The two networks are asked one after the other. Where the one asked first grew, Android had counted before all of the reading
 * was answered. Where only the other did, it may have counted between the two questions: that proves it for the next reading.
 */
internal class Proof {
    /** All that moved before [through] is held; [counted] is what the engine had carried just before then. */
    class Held(val through: Long, val counted: Counted)

    /** The reading before, kept to compare the next with. */
    var last: Reading? = null
        private set
    private var held: Held? = null
    private var next: Held? = null

    /** What [reading], the next one, is known to hold; null where nothing is known. */
    fun take(reading: Reading): Held? {
        last?.let { was ->
            val here = Held(was.began, was.before)
            val first = reading.grewSince(was, reading.mobileFirst)
            val other = reading.grewSince(was, !reading.mobileFirst)
            held = if (first) here else listOfNotNull(held, next).maxByOrNull { it.through }
            if (other) next = here
        }
        last = reading
        return held
    }

    fun forget() {
        last = null
        held = null
        next = null
    }
}
