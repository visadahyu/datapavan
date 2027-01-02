package org.visadahyu.datapavan.network.ui

import android.content.Context
import org.visadahyu.datapavan.network.R

/** Words with what stands in them: a [count], of which they are the plural; the [times] of day; or the name of the configuration that the app goes through. */
internal data class Words(val id: Int, val count: Int? = null, val times: List<Long> = emptyList(), val tunnel: String? = null) {
    fun text(context: Context): String = when {
        count != null -> context.resources.getQuantityString(id, count, count)
        tunnel != null -> context.getString(id, tunnel)
        else -> context.getString(id, *times.map { whenText(context, it) }.toTypedArray())
    }
}

/**
 * One line of what was seen: its [words], and the setting whose undo stands beneath it. [spoken], where a screen reader says it by itself once it changes, as after "Look again":
 * what is above the app's first sentence, that sentence, and the time. Nothing but a look changes them.
 */
internal data class AccountLine(val tag: String, val words: List<Words>, val spoken: Boolean, val undo: Cause? = null)

/** What was seen, in ADR 0073's order: the whole phone, what Datapavan refused, the app and the others, and what it cannot tell, with the settings where any stand [below]. */
internal fun accountLines(account: Account, below: Boolean): List<AccountLine> =
    account.phone.flatMap(::phoneWords).map { AccountLine("saw-phone", listOf(it), spoken = true) } +
        account.refused.map { AccountLine("saw-refused", listOf(Words(refusedWords(it))), spoken = true, it.undo) } +
        account.said.mapIndexed { at, said -> AccountLine("saw-app", saidWords(said), spoken = at == 0 || said is Said.TenMinutes || said is Said.Between || said == Said.Short) } +
        listOfNotNull(account.cannotTell(below)).map { AccountLine("saw-app", saidWords(it), spoken = false) }

/** What is said of what holds for the whole phone, in lines. */
internal fun phoneWords(fact: PhoneFact): List<Words> = when (fact) {
    PhoneFact.NoNetwork -> listOf(Words(R.string.saw_no_network))
    PhoneFact.OwnHeld -> listOf(Words(R.string.cut_off_title), Words(R.string.cut_off_text))
    PhoneFact.SignIn -> listOf(Words(R.string.saw_sign_in))
    PhoneFact.NoInternet -> listOf(Words(R.string.saw_no_internet))
    PhoneFact.Provider -> listOf(Words(R.string.saw_provider))
    is PhoneFact.Names -> listOf(Words(if (fact.all) R.string.saw_names_all else R.string.saw_names, times = listOf(fact.since)))
    // One that cannot be opened has no name to say.
    is PhoneFact.Tunnel -> listOf(if (fact.way.name == null) Words(R.string.saw_tunnel_closed) else Words(R.string.saw_tunnel, tunnel = fact.way.name), Words(kindWords(fact.kind)))
}

internal fun refusedWords(refused: Refused): Int = when (refused) {
    Refused.INTERNET -> R.string.saw_refused_internet
    Refused.TRACKERS -> R.string.saw_refused_trackers
    Refused.TRACKER_NAMES -> R.string.saw_refused_names
}

/** One sentence of the account, or two or three that belong together. */
internal fun saidWords(said: Said): List<Words> {
    fun tried(places: Int, local: Boolean) = Words(if (local) R.plurals.saw_addresses_near else R.plurals.saw_addresses, places)
    return when (said) {
        Said.Unasked -> listOf(Words(R.string.saw_unasked))
        is Said.From -> listOf(tried(said.places, said.local), Words(R.plurals.saw_silent, said.from))
        is Said.NoneOf -> listOf(tried(said.places, said.local), Words(if (said.places == 1) R.string.saw_none_of_one else R.string.saw_none_of_all))
        is Said.EachOf -> listOf(tried(said.places, said.local), Words(if (said.places == 1) R.string.saw_back_from_one else R.string.saw_back_from_each), Words(R.string.saw_not_works))
        Said.Back -> listOf(Words(R.string.saw_back), Words(R.string.saw_not_works))
        Said.NoneBack -> listOf(Words(R.string.saw_none_back))
        is Said.Nothing -> listOf(Words(if (said.beside) R.string.saw_nothing_beside else R.string.saw_nothing, times = listOf(said.since)))
        is Said.Datagrams -> listOf(Words(if (said.alone) R.string.saw_udp_alone else R.string.saw_udp))
        is Said.TenMinutes -> listOf(Words(R.string.saw_ten_minutes, times = listOf(said.at)))
        is Said.Between -> listOf(Words(R.string.saw_between, times = listOf(said.since, said.at)))
        Said.Short -> listOf(Words(R.string.saw_short))
        Said.Late -> listOf(Words(R.string.saw_late))
        Said.LateTunnel -> listOf(Words(R.string.saw_late_tunnel))
        Said.Together -> listOf(Words(R.string.saw_together))
        Said.OthersBack -> listOf(Words(R.string.saw_others_back))
        Said.OthersNone -> listOf(Words(R.string.saw_others_none))
        is Said.CannotTell -> listOf(
            Words(
                if (said.beside) {
                    if (said.below) R.string.saw_cannot_tell_beside_below else R.string.saw_cannot_tell_beside
                } else {
                    if (said.below) R.string.saw_cannot_tell_below else R.string.saw_cannot_tell
                },
            ),
        )
    }
}

/** The words of what helps; null for the VPN turned off, which the sentence on the settings says itself. */
internal fun helpWords(help: Help): Int? = when (help) {
    Help.NETWORK -> R.string.not_working_other_network
    Help.TOOL -> R.string.not_working_through_tool
    Help.LEAVE_OUT -> R.string.not_working_leave_out
    Help.VPN_OFF -> null
}
