package org.visadahyu.datapavan.network.outside

import org.visadahyu.datapavan.network.proxy.ProxyChoice

/**
 * What the running tunnel leaves outside: the apps the user left out, each package with the UID it had as the tunnel was
 * established ([leftOut]), and every UID left out, whoever chose it ([outside]). From what Android took ([TunnelSetup]), never
 * from the list on the screen or in the store: a hold leaves nobody out, and an app installed anew has another UID, which is
 * inside.
 */
internal data class LeftOutside(val leftOut: Map<String, Int> = emptyMap(), val outside: Set<Int> = emptySet())

/**
 * One app left out, as "Now" tells it: its [uid] and the packages the user chose of it. [most] is what Android counted for it
 * outside the tunnel, between [from] and [to] by the time since the phone started; [least] is that without all that the tunnel
 * carried meanwhile for the services that may have Android count their traffic for another app. Where nothing is proven yet, [most]
 * is null and [from] is since when the app is left out.
 */
internal data class LeftOutLine(
    val uid: Int,
    val packages: List<String>,
    val from: Long,
    val to: Long? = null,
    val least: Ways = Ways(),
    val most: Ways? = null,
) {
    /** Whether [least] and [most] are to be told as one: they are within 5 % of each other, each way. */
    val one: Boolean get() = most != null && near(least.received, most.received) && near(least.sent, most.sent)

    private fun near(least: Long, most: Long) = least * 20 >= most * 19
}

/**
 * What Android counted outside the tunnel, for "Now" to say (BH4, DESIGN §13.3): of the apps the user left out while it runs, and
 * of all the apps it carries together in each stretch without it. It takes the readings in their order and says when the next is due;
 * it reads nothing itself, and holds its state for one thread.
 *
 * **A window begins and ends only where a reading is known to hold what came before** ([Proof]). Android's count is behind for as
 * long as it was not made to count, and what the tunnel carried would then be told as outside.
 *
 * **A stretch's sum is taken over all apps and clipped once.** Android counts what a service moves for an app under the app, and
 * shares what the network part sent on among the apps in the tunnel by what each handed over: for one app alone, neither is what it
 * moved outside. What the tunnel carried for anybody is taken off the whole. An app left out before or after the stretch is not in
 * it: it is outside with the tunnel on as well.
 *
 * **Where Android counts sent bytes too high** ([countsHigh], an old kernel), no stretch says what was sent: it would be more than left,
 * and a part of what the tunnel carried would be told as outside it.
 */
internal class Ledger(private val own: Int, private val countsHigh: Boolean = false, private val tell: (Any, Ways?) -> Unit) {
    private class Line(val uid: Int, val packages: List<String>, var at: Long) {
        var base: Base? = null
        var told: LeftOutLine? = null
    }

    /**
     * Where an app's window begins: Android's count of it, read at [from] and known to hold all from before [through], and what the engine
     * had carried by then. Not [settled] where the tunnel carried more for the app from [through] on, of which it is not known whether
     * [counts] has it, as while its last connections in the tunnel end: a later reading is a better beginning.
     */
    private class Base(val counts: Ways, val from: Long, val through: Long, val carried: Ways, val services: Ways, var settled: Boolean)

    /** A stretch without the tunnel, from [at]; [carried] is what the tunnel still carried from then to its end. */
    private class Stop(val at: Long, val carried: Ways, var outside: Set<Int>) {
        var base: Reading? = null
        var interfaces: Long? = null

        /** Once the tunnel is back: since when, and which stretch of "Now" waits for the sum. */
        var until: Long? = null
        var stretch: Any? = null
    }

    private val proof = Proof()
    private var lines: List<Line> = emptyList()
    private var stop: Stop? = null
    private var running: LeftOutside? = null

    /** The UIDs that may have Android count what they move under another app's (`UPDATE_DEVICE_STATS`). */
    var services: Set<Int> = emptySet()

    /** The edge that is to be proven: a reading must hold all from before [at]. */
    private class Proving(val at: Long, val network: Boolean) {
        var tries = 0
    }

    private var proving: Proving? = null

    /** Since when "Now" shows the apps left out, null while it does not. */
    private var shown: Long? = null
    private var shownTries = 0

    /** The apps left out, as they stand. */
    fun told(): List<LeftOutLine> = lines.map { it.told ?: LeftOutLine(it.uid, it.packages, it.at) }

    /** Whether anything was read that the next reading is compared with: until then its period may be another. */
    val begun: Boolean get() = proof.last != null

    val isShown: Boolean get() = shown != null

    val hasLines: Boolean get() = lines.isNotEmpty()

    /** Whether a stretch without the tunnel waits for its end. */
    val waits: Boolean get() = stop != null

    /** Whether the next reading needs what Android counted on the VPN's interfaces. */
    val wantsInterfaces: Boolean get() = stop != null

    /** Whether a reading that begins now closes a stretch, so that the interfaces' count must be no older than the engine's. */
    val closes: Boolean get() = stop?.until != null

    // --- What happens to the tunnel -----------------------------------------------------------------------------------

    /** The tunnel is about to end, or to be set up with another list, at [at]: what comes before is to be held. */
    fun edge(at: Long) {
        proving = Proving(at, network = true)
    }

    /** The tunnel about to end at [at] has ended, having carried [carried] since then. */
    fun stopped(at: Long, carried: Ways) {
        giveUp()
        stop = Stop(at, carried, running?.outside.orEmpty())
        lines = emptyList()
        running = null
    }

    /** The tunnel went with nothing known of its end, or nothing may be read of it: all that was open is dropped. */
    fun drop() {
        giveUp()
        lines = emptyList()
        running = null
        proving = null
        proof.forget()
    }

    /**
     * The tunnel is up, its start begun at [at], with [now] outside; null where that is not known. [stretch] is the one that ended with
     * it, for its sum.
     */
    fun started(at: Long, now: LeftOutside?, stretch: Any?) {
        // A beginning read only once the start was under way is none.
        val open = stop?.takeIf { stretch != null && now != null && it.base.let { base -> base != null && base.ended <= at } }
        if (open != null) {
            open.until = at
            open.stretch = stretch
            open.outside += now?.outside.orEmpty()
        } else if (stretch != null) {
            tell(stretch, null)
        }
        stop = open
        running = now
        lines = linesOf(now, emptyList(), at)
        settle(at)
    }

    /** What the edge at [at] is to be proven for: nothing, where no stretch waits and no app needs a beginning. */
    private fun settle(at: Long) {
        shownTries = 0
        if (stop == null && lines.all { it.base?.settled == true }) proving = null else if (proving?.at != at) edge(at)
    }

    /**
     * The running tunnel is about to be set up again, in which apps are without it for a moment that is told as a stretch of its own. One
     * before it that still waits for its sum would have what they move in that moment too: it gets none.
     */
    fun interrupted() {
        if (closes) giveUp()
    }

    /** The running tunnel was set up again, which began at [at], with [now] outside. */
    fun changed(at: Long, now: LeftOutside?) {
        if (now != running) {
            running = now
            lines = linesOf(now, lines, at)
        }
        settle(at)
    }

    private fun linesOf(now: LeftOutside?, before: List<Line>, at: Long): List<Line> =
        now?.leftOut.orEmpty().entries.groupBy({ it.value }, { it.key }).map { (uid, packages) ->
            val names = packages.sorted()
            before.firstOrNull { it.uid == uid && it.packages == names } ?: Line(uid, names, at)
        }

    /** The packages of a line that no longer have its UID, as after an app was removed or installed anew, have none. */
    fun check(uidOf: (String) -> Int?) {
        lines = lines.mapNotNull { line ->
            val left = line.packages.filter { uidOf(it) == line.uid }
            when (left) {
                line.packages -> line
                emptyList<String>() -> null
                else -> Line(line.uid, left, line.at).also { new ->
                    new.base = line.base
                    new.told = line.told?.copy(packages = left)
                }
            }
        }
    }

    /**
     * All that was read is forgotten at [at], as at a wipe and at each screen-off and screen-on under ADR 0047's profile. What is
     * told after is of the time after; the first reading of it is made only where [goesOn], once the screen is on.
     */
    fun clear(at: Long, goesOn: Boolean) {
        // A stretch keeps its length and has no sum, whether it has ended or not.
        giveUp()
        proof.forget()
        shownTries = 0
        // The screen is off, or shows nothing more: "Now" says anew when it is back ([Looks.gone]).
        if (!goesOn) shown = null
        lines = lines.map { Line(it.uid, it.packages, at) }
        proving = if (goesOn && lines.isNotEmpty()) Proving(at, network = false) else null
    }

    /**
     * Nothing read so far can be compared with what comes, from [at] on: Android did not answer, or its period is another. A
     * stretch gets no sum, and each app left out begins anew.
     */
    fun lost(at: Long) {
        giveUp()
        proof.forget()
        proving = null
        lines = lines.map { Line(it.uid, it.packages, at) }
        notBefore = at + FRESH_MS
        shownTries = 0
    }

    /** After an answer that did not come, the next question waits. */
    private var notBefore = 0L

    /** A stretch that waits for its sum gets none. */
    private fun giveUp() {
        stop?.stretch?.let { tell(it, null) }
        stop = null
    }

    // --- When to read -------------------------------------------------------------------------------------------------

    /** "Now" came on the screen at [now], or came back to it; null: it left. Where nothing is known it asks at once, as after usage access was given. */
    fun shown(now: Long?) {
        shown = now
        shownTries = 0
        notBefore = 0
    }

    /** When the next reading is due, by the time since the phone started, which may be past; null for none. */
    fun due(): Long? {
        val last = proof.last?.ended
        proving?.let { edge ->
            return when {
                last == null || edge.tries == 0 -> edge.at
                edge.tries == 1 && edge.network -> last + SOON_MS
                else -> last + FRESH_MS
            }
        }
        val since = shown
        if (since == null || lines.isEmpty()) return null
        return when {
            last == null -> notBefore
            shownTries < SHOWN_TRIES -> last + FRESH_MS
            else -> last + EACH_MS
        }
    }

    /** One reading, the next in order. */
    fun read(reading: Reading) {
        val held = proof.take(reading)
        for (line in lines) readLine(line, reading, held)
        proving?.let { edge ->
            edge.tries++
            val proven = held != null && held.through >= edge.at && lines.all { it.base?.settled != false }
            if (proven || edge.tries >= TRIES) proving = null
        }
        // With no reading more to come for it, a beginning stands as it is: what the tunnel carried is taken off it all the same.
        if (proving == null) for (line in lines) line.base?.settled = true
        stop?.let { readStop(it, reading, held) }
        // Until each app left out has an amount since "Now" shows it, the next follows as soon as Android may count anew.
        shown?.let { since -> shownTries = if (lines.all { (it.told?.to ?: 0) >= since }) SHOWN_TRIES else shownTries + 1 }
        if (stop == null && lines.isEmpty() && proving == null) proof.forget()
    }

    private fun readStop(open: Stop, reading: Reading, held: Proof.Held?) {
        val until = open.until
        if (until == null) {
            if (open.interfaces == null) open.interfaces = reading.interfaces
            val whole = held != null && held.through >= open.at
            if (open.base == null && whole && reading.began <= open.at + BEGIN_MS) open.base = reading
            return
        }
        val stretch = open.stretch ?: return
        if (held != null && held.through >= until) {
            stop = null
            // Long after it, as on a phone that slept, the reading has whatever went around the tunnel since.
            tell(stretch, if (reading.began <= until + END_MS) sum(open, reading) else null)
        } else if (proving == null) {
            stop = null
            tell(stretch, null)
        }
    }

    /** What the apps that the tunnel carries moved without it, at the least; null where it is not known, or nothing. */
    private fun sum(open: Stop, reading: Reading): Ways? {
        val base = open.base ?: return null
        var counted = Ways()
        for (uid in (reading.uids + base.uids)) {
            if (uid == own || !isApp(uid) || isOutside(uid, open.outside)) continue
            val moved = reading.of(uid) - base.of(uid)
            // An app removed since: what it moved is Android's "removed apps" now.
            if (moved.received < 0 || moved.sent < 0) return null
            counted += moved
        }
        val dropped = if (reading.interfaces == null) 0 else {
            val on = reading.interfaces - (open.interfaces ?: return null)
            // An interface that sent less than the engine read from it is not one whose count can be used.
            if (on < reading.after.placed) return null
            on - reading.after.placed
        }
        val outside = (counted - open.carried - reading.after.sum() - Ways(0, dropped)).floored()
        return (if (countsHigh) outside.copy(sent = 0) else outside).takeIf { it != Ways() }
    }

    private fun readLine(line: Line, reading: Reading, held: Proof.Held?) {
        held ?: return
        val base = line.base
        val carried = ofApp(line.uid, reading.after::of)
        if (base == null || (!base.settled && held.through > base.through)) {
            if (held.through < line.at) return
            val before = ofApp(line.uid, held.counted::of)
            line.base = Base(ofApp(line.uid, reading::of), reading.began, held.through, before, ofServices(held.counted), settled = before == carried)
            return
        }
        val moved = ofApp(line.uid, reading::of) - base.counts
        if (moved.received < 0 || moved.sent < 0) {
            line.base = null
            line.told = null
            line.at = reading.began
            return
        }
        // Nor is there a window yet for a beginning that is not settled: what is held then is of before it was read.
        if (held.through <= base.from) return
        val most = (moved - (carried - base.carried).floored()).floored()
        val least = (most - (ofServices(reading.after) - base.services).floored()).floored()
        // Android counted something, all of which the tunnel may have carried: that is no "no traffic", and nothing else is known.
        line.told = if (most == Ways() && moved != Ways()) null else LeftOutLine(line.uid, line.packages, base.from, held.through, least, most)
    }

    /** What [of] says of the app [uid], with its SDK sandbox, whose UID Android leaves out of the VPN with the app's. */
    private fun ofApp(uid: Int, of: (Int) -> Ways): Ways = if (ProxyChoice.application(uid)) of(uid) + of(uid + SANDBOX) else of(uid)

    /** What the tunnel carried for those whose traffic Android may count under another app: its services, and nobody it named. */
    private fun ofServices(counted: Counted): Ways = counted.sum { it == null || !isApp(it) || it in services }

    companion object {
        /** Android counts anew at an app's question only where no app asked it anything for 15 s; and a moment more. */
        const val FRESH_MS = 16_500L

        /** After a change of the networks, at which Android counts by itself. */
        const val SOON_MS = 2_000L

        /** While "Now" shows the apps left out, once their count is proven. */
        const val EACH_MS = 60_000L

        /** A stretch's beginning read later than this after it is none. */
        const val BEGIN_MS = 30_000L

        /** Nor an end read later than this after it: the last of its [TRIES] is some 35 s after. */
        const val END_MS = 60_000L

        private const val TRIES = 4
        private const val SHOWN_TRIES = 4
        private const val PER_USER = ProxyChoice.PER_USER_RANGE
        private const val FIRST_APP = 10_000

        /** How far above an app's UID its SDK sandbox's is ([ProxyChoice.appOf]). */
        private const val SANDBOX = 10_000

        /**
         * Whether [uid] is an app's: not one of Android's own, nor below nought, as shared connections and removed apps are, which stay
         * below it in Kotlin's remainder (not in Python's).
         */
        fun isApp(uid: Int): Boolean = uid % PER_USER >= FIRST_APP

        /** Whether [uid], or the app whose SDK sandbox it is, is among [outside]: Android leaves both out together. */
        fun isOutside(uid: Int, outside: Set<Int>): Boolean = uid in outside || ProxyChoice.appOf(uid) in outside
    }
}
