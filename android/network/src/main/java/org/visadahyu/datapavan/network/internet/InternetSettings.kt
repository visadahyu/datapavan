package org.visadahyu.datapavan.network.internet

import android.content.Context
import org.visadahyu.datapavan.network.Frozen
import org.visadahyu.datapavan.network.SealedSettings
import org.visadahyu.datapavan.network.blocking.Allowances
import org.visadahyu.datapavan.network.blocking.BlockingSettings
import org.visadahyu.datapavan.network.internet.InternetChoice.Use
import org.visadahyu.datapavan.safety.Profile
import org.visadahyu.datapavan.safety.Stores

/**
 * The choices of internet per app (ADR 0067) and the undo's hour, kept in blocking's own section of the sealed settings, so that what is
 * decided there holds here: behind the lock, wiped by a wipe, and in memory until the tunnel stops where it runs on through one ([Frozen]).
 * The network part itself never has a choice: its engine's own connections carry every app's.
 */
class InternetSettings internal constructor(
    private val store: BlockingSettings.Store,
    private val self: String = "",
    /** Whether the list of the apps that are there, and of the new ones, stays out of the store: under ADR 0047's profile, and in the copy that runs on after a wipe. */
    private val memoryOnly: () -> Boolean = { false },
) {
    /** Each app's choice, by package; an app that is not here is allowed. */
    fun choices(): Map<String, InternetChoice> = InternetChoices.read(store.strings(CHOICES)) - self

    /** How many of the lines kept are no choice any more: the network screen says so, and never takes one for "allowed". */
    fun unread(): Int = InternetChoices.unread(store.strings(CHOICES))

    /**
     * Whether what Android names no app for goes through while an app's internet is limited (ADR 0067, decision 2 (e)): off until the user turns it
     * on, since a limited app's could be among it, and off again once no app is limited any more, nor any new one would be ([settle]).
     */
    var unnamedLet: Boolean
        get() = store.boolean(UNNAMED)
        set(value) = store.putBoolean(UNNAMED, value)

    /** Keeps [choice] for all of [packages], those that share a UID; an hour's allowance of theirs ends with it. */
    fun choose(packages: Collection<String>, choice: InternetChoice) {
        val those = packages.filterTo(sortedSetOf()) { it.isNotEmpty() && it != self }
        val others = store.strings(CHOICES).filterTo(mutableSetOf()) { it.substringBefore('\t') !in those }
        store.putStrings(CHOICES, if (choice.cuts) others + those.map { InternetChoices.line(it, choice) } else others)
        settle()
        looked(those)
        again(those)
    }

    /** What has no name was let through for the apps that were limited then: the next one is not limited with a hole that nobody sees. */
    private fun settle() {
        if (unnamedLet && !limits) unnamedLet = false
    }

    /** Whether any app's internet is limited, or a new one's would be: then what Android names no app for is refused, but where the user lets it through (ADR 0070, decision 5). */
    val limits: Boolean get() = forNew != Use.ALWAYS || choices().isNotEmpty()

    /** What apps installed from now on start with (ADR 0070): as it comes, [Use.ALWAYS], nothing is limited. Turned off, the list of the apps that were there goes. */
    var forNew: Use
        get() = Use.entries.getOrElse(store.long(FOR_NEW).toInt()) { Use.NEVER }
        set(value) {
            store.putLong(FOR_NEW, value.ordinal.toLong())
            if (value == Use.ALWAYS) {
                keepThere(null)
                settle()
            }
        }

    /** The apps that were there when the tunnel last looked, by the time each was installed; null where none were kept yet. */
    internal fun there(): Map<String, Long>? = if (memoryOnly()) inMemory else NewApps.read(store.strings(THERE))

    private fun keepThere(apps: Map<String, Long>?) {
        val memory = memoryOnly()
        inMemory = apps.takeIf { memory }
        val lines = apps?.takeIf { !memory }.orEmpty().entries.mapTo(HashSet(), NewApps::line)
        if (store.strings(THERE) != lines) store.putStrings(THERE, lines)
    }

    /** The profile was turned on or off ([memoryOnly] says which): the list goes to where it is kept now, and is on the disk no more under it. */
    internal fun moveThere() {
        val memory = memoryOnly()
        val there = NewApps.read(store.strings(THERE))
        val new = newcomersOf(store.strings(NEWCOMERS))
        keepThere(if (memory) there ?: inMemory else inMemory ?: there)
        keepNewcomers(if (memory) new + newInMemory else newInMemory + new)
        if (!memory) newInMemory = emptyMap()
    }

    /** The new apps that the user has not looked at yet, and why each stands there. */
    internal fun newcomers(): Map<String, NewApps.Why> = if (memoryOnly()) newInMemory else newcomersOf(store.strings(NEWCOMERS))

    private fun newcomersOf(lines: Set<String>): Map<String, NewApps.Why> = lines.mapNotNull { line ->
        val parts = line.split('\t')
        NewApps.Why.entries.firstOrNull { it.word == parts.getOrNull(1) }?.let { parts[0] to it }
    }.toMap()

    /**
     * Takes what was [found]: each new app gets the choice for new ones, but for those [opened] since, which are only told of; then the list of the apps that are there is kept. In this order, so that a
     * process that dies between the two finds them new again, with the same outcome.
     */
    internal fun welcome(found: NewApps.Found, opened: Set<String>) {
        val new = found.new.filter { it.name != self }
        if (new.isNotEmpty()) {
            val before = choices()
            val limited = new.filter { it.name !in opened }
            val names = limited.mapTo(HashSet()) { it.name }
            store.putStrings(CHOICES, store.strings(CHOICES).filterTo(HashSet()) { it.substringBefore('\t') !in names } + limited.map { InternetChoices.line(it.name, NewApps.start(forNew, before[it.name])) })
            // An hour that an app of this name was allowed before it was removed is not the new one's.
            again(names)
            keepNewcomers(newcomers() + new.associate { it.name to if (it.name in opened) NewApps.Why.OPENED else NewApps.Why.LIMITED })
        }
        // An app that is gone is no newcomer any more.
        val gone = newcomers().keys - found.keep.keys
        if (gone.isNotEmpty()) keepNewcomers(newcomers() - gone)
        if (there() != found.keep) keepThere(found.keep)
    }

    /** The user looked at [packages] among the new ones, or chose for them. */
    fun looked(packages: Collection<String>) {
        val now = newcomers()
        if (now.keys.any { it in packages }) keepNewcomers(now - packages.toSet())
    }

    /** "Allow internet for all of these": the new ones that were limited, and only they. */
    fun allowNew() = choose(newcomers().filterValues { it == NewApps.Why.LIMITED }.keys, InternetChoice.ALLOWED)

    private fun keepNewcomers(apps: Map<String, NewApps.Why>) {
        val memory = memoryOnly()
        if (memory) newInMemory = apps
        val lines = if (memory) emptySet() else apps.entries.mapTo(HashSet()) { "${it.key}\t${it.value.word}" }
        if (store.strings(NEWCOMERS) != lines) store.putStrings(NEWCOMERS, lines)
    }

    /** "Allow for an hour", from [now], for all of [packages]. */
    fun allow(packages: Collection<String>, now: Long) {
        val end = now + InternetHandover.HOUR_MS
        keep(ends() + packages.filter { it.isNotEmpty() && it != self }.associateWith { end })
    }

    /** "No internet again": the hour ends now. */
    fun again(packages: Collection<String>) {
        val ends = ends()
        if (ends.keys.any { it in packages }) keep(ends - packages.toSet())
    }

    /** The apps allowed for an hour now, each with its end on the phone's clock, brought back where a clock set back stretched it. */
    fun allowed(now: Long): Map<String, Long> {
        val ends = ends()
        val kept = ends.mapNotNull { (name, end) -> Allowances.clamp(end, now, InternetHandover.HOUR_MS)?.let { name to it } }.toMap()
        if (kept != ends) keep(kept)
        return kept
    }

    private fun keep(ends: Map<String, Long>) = store.putStrings(ALLOWED, ends.map { "${it.key}\t${it.value}" }.toSet())

    private fun ends(): Map<String, Long> = store.strings(ALLOWED).mapNotNull { line ->
        val parts = line.split('\t')
        val end = parts.getOrNull(1)?.toLongOrNull()
        if (parts.size == 2 && parts[0].isNotEmpty() && end != null) parts[0] to end else null
    }.toMap()

    companion object {
        private const val CHOICES = "internet"
        private const val ALLOWED = "internet_allowed"
        private const val UNNAMED = "internet_unnamed"
        private const val FOR_NEW = "internet_new"

        /** The list of the apps that are there, and the new ones not looked at: never in the copy that [Frozen] takes at a wipe. */
        internal const val THERE = "internet_there"
        internal const val NEWCOMERS = "internet_newcomers"

        /** The same two where they may not be on the disk, in this process alone. */
        @Volatile
        private var inMemory: Map<String, Long>? = null

        @Volatile
        private var newInMemory: Map<String, NewApps.Why> = emptyMap()

        /** A wipe takes what is in memory too; the running tunnel then takes the list anew at once ([org.visadahyu.datapavan.network.NetworkVpnService.newAppsAnew]). */
        internal fun forgetThere() {
            inMemory = null
            newInMemory = emptyMap()
        }

        /** The choices: after a wipe while the tunnel runs, as they were until it stops, as blocking's. */
        fun of(context: Context) = InternetSettings(
            BlockingSettings.Preferences(Frozen.blocking ?: SealedSettings.of(context).section(Stores.BLOCKING)), context.packageName,
        ) { Frozen.on || Profile.on(context) }
    }
}
