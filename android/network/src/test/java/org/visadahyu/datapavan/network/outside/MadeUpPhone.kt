package org.visadahyu.datapavan.network.outside

/**
 * A made-up Android with a tunnel, and the readings that a [Ledger] asks of it, made when it says. The kernel counts at once; Android
 * tells what it last counted, and counts anew at a question only where no app asked it anything for 15 seconds, or by itself as
 * a network changes ([countsAtChanges]). An app's bytes in the tunnel are counted for it beneath; what a service moves for an app
 * is the app's to Android and the service's to the tunnel; and what the tunnel's queue dropped takes a share of what it carried.
 * With [countsHigh] its kernel is an old one, which counts a fifth more than was sent, in the tunnel as well.
 */
internal class MadeUpPhone(var countsAtChanges: Boolean = true, private val countsHigh: Boolean = false) {
    var now = 1_000_000L
    val told = mutableMapOf<Any, Ways?>()
    val ledger = Ledger(OWN, countsHigh) { stretch, ways -> told[stretch] = ways }.apply { services = setOf(DOWNLOADS) }

    /** How many readings were made, and whether usage access is there. */
    var readings = 0
    var access = true
    var mobile = false
    var lateBy = 0L

    /** What happens between Android's answer to a reading and the engine's own count after it. */
    var within: () -> Unit = {}

    /** Android counts by itself once as the tunnel ends or changes, before the last of what goes through it. */
    var countsWithin = false
    var interfacesCount = true

    private val kernel = mutableMapOf<Pair<Boolean, Int>, Ways>()
    private var shown = mapOf<Pair<Boolean, Int>, Ways>()
    private var asked = -100_000L
    var outside = LeftOutside()
    var up = false
    private var engine = mutableMapOf<Int?, Ways>()
    private var placed = 0L
    private var interfaces = 0L
    val installed = mutableMapOf(VIDEO_APP to VIDEO, MAIL_APP to MAIL, CHAT_APP to CHAT)

    /** [uid] moves [ways]; in the tunnel as [by], where that is another. Outside where the tunnel is off, or leaves it out. */
    fun move(uid: Int, received: Long, sent: Long, by: Int? = uid) {
        val ways = Ways(received, sent)
        kernel.merge(mobile to uid, if (countsHigh) Ways(received, sent * 6 / 5) else ways, Ways::plus)
        // An app's SDK sandbox, 10,000 above it, is left out with it.
        if (up && by !in outside.outside && (by == null || by - 10_000 !in outside.outside)) {
            engine.merge(by, ways, Ways::plus)
            placed += sent
            if (interfacesCount) interfaces += sent
        }
    }

    /** An old connection of [uid]'s receives [bytes] through the tunnel still, though the app is left out of it now. */
    fun carriedStill(uid: Int, bytes: Long) {
        kernel.merge(mobile to uid, Ways(bytes, 0), Ways::plus)
        engine.merge(uid, Ways(bytes, 0), Ways::plus)
    }

    /** An app sends [bytes] that the tunnel's queue drops, and Android gives it as much of what was carried for [from]. */
    fun flood(uid: Int, bytes: Long, from: Int, share: Long) {
        interfaces += bytes
        kernel.merge(mobile to uid, Ways(0, share), Ways::plus)
        kernel.merge(mobile to from, Ways(0, -share), Ways::plus)
    }

    /** An app that is gone has no count of its own any more. */
    fun removed(uid: Int) {
        kernel.keys.removeAll { it.second == uid }
    }

    fun count() {
        shown = kernel.toMap()
    }

    /** Another app asks Android for its counts. */
    fun askedByAnother() {
        if (now - asked > 15_000) count()
        asked = now
    }

    private fun counted() = if (up) Counted(placed, engine.toMap()) else Counted.NONE

    private fun reading(): Reading? {
        if (!access) return null
        readings++
        val before = counted()
        askedByAnother()
        val began = now
        val (wifi, onMobile) = listOf(false, true).map { network -> shown.filterKeys { it.first == network }.mapKeys { it.key.second } }
        within()
        now += 20
        return Reading(began, now, wifi, onMobile, mobile, before, counted(), interfaces.takeIf { ledger.wantsInterfaces })
    }

    /** The time passes, [each] once a second, and the ledger's readings are made as they fall due. */
    fun pass(ms: Long, each: () -> Unit = {}) {
        goesOn = each
        val end = now + ms
        var second = now
        while (true) {
            val due = ledger.due()?.let { it + lateBy }
            if (due != null && due <= minOf(second, end)) {
                now = maxOf(now, due)
                ledger.check { installed[it] }
                reading()?.let(ledger::read) ?: ledger.lost(now)
                continue
            }
            if (second >= end) break
            now = maxOf(now, second)
            each()
            second += 1_000
        }
        now = maxOf(now, end)
    }

    /** What the apps do as the time passes ([pass]), and go on doing while the tunnel ends or comes. */
    private var goesOn: () -> Unit = {}

    private fun changed() {
        if (countsAtChanges) count()
    }

    /** The first reading of an edge is made beside it, and what the apps do goes on. */
    private fun meanwhile() {
        val each = goesOn
        pass(1)
        each()
        if (countsWithin) {
            count()
            each()
        }
        goesOn = each
    }

    /** The tunnel starts, over [stretch] without it, with [leaves] left out; the user takes [ms] ms. */
    fun start(leaves: LeftOutside? = LeftOutside(), stretch: Any? = null) {
        val at = now
        if (leaves?.leftOut.orEmpty().isNotEmpty() || ledger.waits) ledger.edge(at)
        meanwhile()
        up = true
        outside = leaves ?: LeftOutside()
        engine = mutableMapOf()
        placed = 0
        changed()
        ledger.started(at, leaves, stretch)
    }

    fun stop() {
        val at = now
        val carried = counted().sum()
        ledger.edge(at)
        meanwhile()
        val last = counted().sum()
        up = false
        changed()
        ledger.stopped(at, (last - carried).floored())
    }

    /** The tunnel is set up again with the same list, and [meanwhile] is what apps do in the moment without it. */
    fun setUpAgain(meanwhile: () -> Unit) {
        ledger.interrupted()
        up = false
        meanwhile()
        up = true
        changed()
    }

    fun change(leaves: LeftOutside) {
        val at = now
        ledger.interrupted()
        ledger.edge(at)
        meanwhile()
        outside = leaves
        changed()
        ledger.changed(at, leaves)
    }

    companion object {
        const val OWN = 10_100
        const val VIDEO = 10_201
        const val MAIL = 10_202
        const val CHAT = 10_203
        const val DOWNLOADS = 10_050
        const val VIDEO_APP = "video"
        const val MAIL_APP = "mail"
        const val CHAT_APP = "chat"
        val VIDEO_OUT = LeftOutside(mapOf(VIDEO_APP to VIDEO), setOf(VIDEO))
    }
}
