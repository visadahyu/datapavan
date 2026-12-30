package org.visadahyu.datapavan.network.internet

import android.content.Context
import org.visadahyu.datapavan.network.Frozen
import org.visadahyu.datapavan.network.SealedSettings
import org.visadahyu.datapavan.network.blocking.Allowances
import org.visadahyu.datapavan.network.blocking.BlockingSettings
import org.visadahyu.datapavan.safety.Stores

/**
 * The choices of internet per app (ADR 0067) and the undo's hour, kept in blocking's own section of the sealed settings, so that what is
 * decided there holds here: behind the lock, wiped by a wipe, and in memory until the tunnel stops where it runs on through one ([Frozen]).
 * The network part itself never has a choice: its engine's own connections carry every app's.
 */
class InternetSettings internal constructor(private val store: BlockingSettings.Store, private val self: String = "") {
    /** Each app's choice, by package; an app that is not here is allowed. */
    fun choices(): Map<String, InternetChoice> = InternetChoices.read(store.strings(CHOICES)) - self

    /** How many of the lines kept are no choice any more: the network screen says so, and never takes one for "allowed". */
    fun unread(): Int = InternetChoices.unread(store.strings(CHOICES))

    /**
     * Whether what Android names no app for goes through while an app's internet is limited (ADR 0067, decision 2 (e)): off until the user turns it
     * on, since a limited app's could be among it, and off again once no app is limited any more ([choose]).
     */
    var unnamedLet: Boolean
        get() = store.boolean(UNNAMED)
        set(value) = store.putBoolean(UNNAMED, value)

    /** Keeps [choice] for all of [packages], those that share a UID; an hour's allowance of theirs ends with it. */
    fun choose(packages: Collection<String>, choice: InternetChoice) {
        val those = packages.filterTo(sortedSetOf()) { it.isNotEmpty() && it != self }
        val others = store.strings(CHOICES).filterTo(mutableSetOf()) { it.substringBefore('\t') !in those }
        store.putStrings(CHOICES, if (choice.cuts) others + those.map { InternetChoices.line(it, choice) } else others)
        // Let through for the apps that were limited then: the next one is not limited with a hole that nobody sees.
        if (unnamedLet && choices().isEmpty()) unnamedLet = false
        again(those)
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

        /** The choices: after a wipe while the tunnel runs, as they were until it stops, as blocking's. */
        fun of(context: Context) = InternetSettings(
            BlockingSettings.Preferences(Frozen.blocking ?: SealedSettings.of(context).section(Stores.BLOCKING)), context.packageName,
        )
    }
}
