package org.visadahyu.datapavan.ui

import androidx.annotation.StringRes
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.audit.Debugging
import org.visadahyu.datapavan.record.AndroidRecord
import org.visadahyu.datapavan.record.RecordChoice.State

/** What the page on Android's record goes by, of the phone and this copy; read again at each return to it. */
internal data class GuidePhone(
    val sdk: Int,
    /** `Build.MANUFACTURER`. */
    val maker: String,
    /** This copy's package, which the line for the computer names. */
    val packageName: String,
    val advanced: Boolean,
    /** Whether this is the phone's first user, whom alone a computer's `pm grant` reaches as the guide has it. */
    val firstUser: Boolean = true,
    val debugging: Debugging = Debugging(usb = false, options = false, wireless = false),
) {
    val untold: Boolean get() = debugging.untold(sdk)
}

/** One part of the page. */
internal sealed interface GuideItem {
    data class Heading(@StringRes val words: Int) : GuideItem

    /** A sentence; [labels], Android's own names in it by their key ([AndroidLabels]), after [text], what else it names. */
    data class Line(@StringRes val words: Int, val text: List<String> = emptyList(), val labels: List<String> = emptyList()) : GuideItem

    /** What is typed on the computer, in one line that can be selected. */
    data class Command(val line: String) : GuideItem

    data class Button(@StringRes val words: Int, val act: GuideAct, val main: Boolean = false) : GuideItem
}

internal enum class GuideAct { SHOW_STEPS, SHOW_BACK, CHECK, LEAVE_ON, LOOKED, SHOW_TROUBLE, SHOW, STOP }

/**
 * The page "Android's record of last use" (ADR 0060, decision 4), as a pure function that the JVM tests hold: the mode's state, what it
 * shows and opens and to whom, and the steps with a computer.
 *
 * **No step stands above the words for whoever may be watched, nor above what the permission opens.** The yes comes last, once debugging is
 * off again: who has what they came for stops there, and on Android 17 nothing will ever tell them that it is still on.
 */
internal object RecordGuide {
    /** Google's page for the tool that the computer needs. */
    const val TOOLS = "developer.android.com/tools/releases/platform-tools"

    /** What the person opened or answered on the page, for as long as it is open. */
    data class Asked(
        val steps: Boolean = false, val trouble: Boolean = false, val leftOn: Boolean = false, val looked: Boolean = false,
        /** The steps again, to take the permission back. */
        val back: Boolean = false,
    )

    fun page(state: State, phone: GuidePhone, asked: Asked = Asked()): List<GuideItem> = buildList {
        line(R.string.record_safety)
        if (!phone.firstUser) return@buildList line(R.string.record_what).also { line(R.string.record_other_space) }
        state(state, phone)
        // Who finds the permission held and did not give it reads so before anything can be tapped, whatever was chosen since.
        if (state in HELD) line(R.string.record_given_not_you)
        heading(R.string.record_what_title)
        line(R.string.record_what)
        if (phone.advanced) line(R.string.record_what_advanced)
        if (phone.sdk >= 31) line(R.string.record_dashboard)
        heading(R.string.record_who_title)
        line(R.string.record_who_sees)
        if (phone.advanced) line(R.string.record_who_sees_advanced)
        line(R.string.record_searched)
        heading(R.string.record_opens_title)
        line(R.string.record_opens)
        line(R.string.record_reads)
        line(R.string.record_stays)
        if (phone.advanced) line(R.string.record_internet)
        when (state) {
            State.NEVER, State.GONE -> steps(phone, asked)
            State.GIVEN -> {
                if (asked.back) takeBack(state, phone, asked)
                undo(phone)
                yes(phone, asked)
                if (!asked.back) takeBack(state, phone, asked)
            }
            State.ON -> {
                if (!asked.back && (phone.untold || phone.debugging.any)) undo(phone)
                line(R.string.record_stop_seen)
                button(R.string.record_turn_off, GuideAct.STOP)
                takeBack(state, phone, asked)
            }
            State.OFF -> {
                if (!asked.back && phone.debugging.any) undo(phone)
                button(R.string.record_use, GuideAct.SHOW)
                takeBack(state, phone, asked)
            }
            State.CLOSED -> {
                if (!asked.back && (phone.untold || phone.debugging.any)) undo(phone)
                takeBack(state, phone, asked)
            }
        }
    }

    private val HELD = setOf(State.GIVEN, State.ON, State.OFF, State.CLOSED)

    private fun MutableList<GuideItem>.state(state: State, phone: GuidePhone) {
        when (state) {
            State.NEVER -> line(R.string.record_none)
            State.GIVEN -> {
                heading(R.string.record_given_title)
                line(R.string.record_given)
            }
            State.ON -> {
                line(R.string.record_on)
                if (phone.advanced) line(R.string.record_on_advanced)
            }
            State.OFF -> {
                line(R.string.record_off_stays)
                if (phone.advanced) line(R.string.record_names_stay)
            }
            State.CLOSED -> line(R.string.record_not_here)
            State.GONE -> {
                line(R.string.record_gone)
                if (phone.advanced) line(R.string.record_names_stay)
            }
        }
    }

    private fun MutableList<GuideItem>.steps(phone: GuidePhone, asked: Asked) {
        heading(R.string.record_computer_title)
        line(R.string.record_computer)
        // Left half done: what was turned on is turned off again first.
        if (!asked.steps && (phone.debugging.any || phone.untold && asked.back)) undo(phone)
        if (!asked.steps) return button(R.string.record_show_steps, GuideAct.SHOW_STEPS)
        way(phone, asked, "grant")
        // The last steps, for who stops before the permission is there: once something is on, and from Android 17 always, which never tells.
        if (phone.untold || phone.debugging.any) undo(phone)
    }

    /** The way with the computer, to give the permission or to take it back ([what]), from the phone's settings to the line and what can go wrong. */
    private fun MutableList<GuideItem>.way(phone: GuidePhone, asked: Asked, what: String) {
        line(R.string.record_if_you_stop)
        heading(R.string.record_phone_title)
        line(R.string.record_phone_1, "build_number")
        line(R.string.record_phone_1_other)
        line(R.string.record_phone_2, "developer_options", "usb_debugging")
        for (words in maker(phone.maker)) line(words, *(if (words == R.string.record_samsung) arrayOf("usb_debugging") else emptyArray()))
        heading(R.string.record_on_computer_title)
        add(GuideItem.Line(R.string.record_computer_1, text = listOf(TOOLS)))
        line(R.string.record_computer_2)
        line(R.string.record_windows)
        line(R.string.record_mac)
        line(R.string.record_linux)
        commands(phone, what)
        line(R.string.record_asks, "usb_always", "usb_allow")
        line(R.string.record_silent)
        button(R.string.record_check, GuideAct.CHECK, main = true)
        if (asked.trouble) {
            heading(R.string.record_trouble)
            for (words in TROUBLE) line(words)
            line(R.string.record_blocked, "developer_options")
            for (words in TROUBLE_PHONE) line(words)
        } else {
            button(R.string.record_trouble, GuideAct.SHOW_TROUBLE)
        }
    }

    private val TROUBLE = listOf(R.string.record_not_found, R.string.record_not_requested, R.string.record_unknown_package, R.string.record_no_permissions)
    private val TROUBLE_PHONE = listOf(R.string.record_unauthorized, R.string.record_no_devices, R.string.record_more_devices)

    /** What a maker's phone needs besides, by its name; each but Samsung's from another app's guide or Google's page, and said to be. */
    private fun maker(name: String): List<Int> = when (name.lowercase(java.util.Locale.ROOT)) {
        "samsung" -> listOf(R.string.record_samsung)
        "xiaomi", "redmi", "poco" -> listOf(R.string.record_xiaomi, R.string.record_makers_untried)
        "oppo", "oneplus" -> listOf(R.string.record_oppo, R.string.record_makers_note)
        "meizu" -> listOf(R.string.record_meizu, R.string.record_makers_note)
        else -> emptyList()
    }

    /** Turning off what the steps turned on, and what of it the phone still says is on; from Android 17 that it does not tell. */
    private fun MutableList<GuideItem>.undo(phone: GuidePhone) {
        heading(R.string.record_undo_title)
        line(R.string.record_undo_1, "developer_options", "revoke_usb")
        when (maker(phone.maker).firstOrNull()) {
            null -> Unit
            R.string.record_samsung -> line(R.string.record_undo_2)
            else -> line(R.string.record_undo_2_maker)
        }
        line(R.string.record_undo_3, "developer_options", "usb_debugging")
        if (phone.debugging.usb) line(R.string.record_debugging_on, "usb_debugging")
        if (phone.debugging.options) line(R.string.record_options_on, "developer_options")
        if (phone.debugging.wireless) line(R.string.record_wireless_on, "wireless_debugging")
        if (phone.untold) {
            add(GuideItem.Line(R.string.record_cannot_tell, text = listOf(phone.sdk.toAndroid()), labels = listOf("developer_options")))
        } else if (!phone.debugging.any) {
            line(R.string.record_all_off)
        }
        line(R.string.record_rights_unseen)
    }

    /**
     * The yes, once debugging is off as far as the phone tells, or the person leaves it on; from Android 17 once they say that they looked, or
     * that they will not now.
     */
    private fun MutableList<GuideItem>.yes(phone: GuidePhone, asked: Asked) {
        when {
            phone.untold && !asked.looked && !asked.leftOn -> {
                button(R.string.record_looked, GuideAct.LOOKED)
                button(R.string.record_not_now, GuideAct.LEAVE_ON)
            }
            !phone.untold && phone.debugging.any && !asked.leftOn -> button(R.string.record_leave_on, GuideAct.LEAVE_ON)
            else -> {
                button(R.string.record_use, GuideAct.SHOW, main = true)
                button(R.string.record_use_not, GuideAct.STOP)
            }
        }
    }

    /**
     * How the permission is taken back: the line alone, and the steps to it on request, since they stood on the page only until it was given. What they
     * turn on is turned off below them: above them it would undo the first of them.
     */
    private fun MutableList<GuideItem>.takeBack(state: State, phone: GuidePhone, asked: Asked) {
        heading(R.string.record_take_back_title)
        line(R.string.record_take_back)
        if (!asked.back) {
            commands(phone, "revoke")
            return button(R.string.record_show_steps, GuideAct.SHOW_BACK)
        }
        line(R.string.record_computer)
        way(phone, asked, "revoke")
        // Before the yes it stands below in any case.
        if (state != State.GIVEN && (phone.untold || phone.debugging.any)) undo(phone)
    }

    /** The line for the computer, as each system's terminal takes it from the tool's own folder; with the package of the copy that shows it. */
    private fun MutableList<GuideItem>.commands(phone: GuidePhone, what: String) {
        val line = "adb shell pm $what ${phone.packageName} ${AndroidRecord.PERMISSION}"
        line(R.string.record_type_windows)
        add(GuideItem.Command(".\\$line"))
        line(R.string.record_type_other)
        add(GuideItem.Command("./$line"))
    }

    /** Android's version by its API level, from 13 on. */
    private fun Int.toAndroid() = (this - 20).toString()

    private fun MutableList<GuideItem>.heading(@StringRes words: Int) = add(GuideItem.Heading(words)).let {}
    private fun MutableList<GuideItem>.line(@StringRes words: Int, vararg labels: String) = add(GuideItem.Line(words, labels = labels.toList())).let {}
    private fun MutableList<GuideItem>.button(@StringRes words: Int, act: GuideAct, main: Boolean = false) = add(GuideItem.Button(words, act, main)).let {}
}
