package org.visadahyu.datapavan.network.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import org.visadahyu.datapavan.network.R
import org.visadahyu.datapavan.safety.Profile

/**
 * The words of the one-app and one-tool choice under ADR 0047's profile (W9, part 3, decision 1): there the log keeps
 * nothing and the switch of every app is off, so each string of the choice's screens that says "log" or "logged" is
 * replaced by its `_profile` form, which names the choice for what it does under the profile ("Show in full where APP
 * connects through a proxy", "Show where TOOL connects for itself"), says that it lasts until the screen turns off, and
 * that nothing is recorded. The screens pick by the switch ([pick], [profileString]); `proxy_app_log_switch_on` and
 * `tool_log_switch_on` are never shown under the profile, the switch being off there.
 */
internal object ProfileWords {
    /** Each string and its form under the profile. */
    val FORMS: Map<Int, Int> = mapOf(
        R.string.proxy_app_log to R.string.proxy_app_log_profile,
        R.string.proxy_app_log_link to R.string.proxy_app_log_link_profile,
        R.string.proxy_app_log_title to R.string.proxy_app_log_title_profile,
        R.string.proxy_app_log_body to R.string.proxy_app_log_body_profile,
        R.string.proxy_app_log_never to R.string.proxy_app_log_never_profile,
        R.string.proxy_app_log_ends to R.string.proxy_app_log_ends_profile,
        R.string.proxy_app_log_yes to R.string.proxy_app_log_yes_profile,
        R.string.proxy_app_stop_link to R.string.proxy_app_stop_link_profile,
        R.string.proxy_app_stopped to R.string.proxy_app_stopped_profile,
        R.string.proxy_app_ended_installed to R.string.proxy_app_ended_installed_profile,
        R.string.proxy_app_ended_shared to R.string.proxy_app_ended_shared_profile,
        R.string.proxy_app_ended_tool to R.string.proxy_app_ended_tool_profile,
        R.string.now_proxy_app_logged to R.string.now_proxy_app_logged_profile,
        R.string.now_proxy_live_only to R.string.now_proxy_live_only_profile,
        R.string.now_proxy_live_only_shared to R.string.now_proxy_live_only_shared_profile,
        R.string.now_proxy_live_only_switch to R.string.now_proxy_live_only_switch_profile,
        R.string.now_proxy_asked_off to R.string.now_proxy_asked_off_profile,
        R.string.now_proxy_past to R.string.now_proxy_past_profile,
        R.string.now_proxy_past_chosen to R.string.now_proxy_past_chosen_profile,
        R.string.now_proxy_asked_earlier to R.string.now_proxy_asked_earlier_profile,
        R.string.now_proxy_request_hidden to R.string.now_proxy_request_hidden_profile,
        R.string.now_through_tool_off to R.string.now_through_tool_off_profile,
        R.string.now_through_tunnel_off to R.string.now_through_tunnel_off_profile,
        R.string.now_tool_live_only to R.string.now_tool_live_only_profile,
        R.string.now_tool_left_out to R.string.now_tool_left_out_profile,
        R.string.now_tool_proxy_past to R.string.now_tool_proxy_past_profile,
        R.string.chain_proxy_open_unlogged to R.string.chain_proxy_open_unlogged_profile,
        R.string.chain_tool_servers_shown to R.string.chain_tool_servers_shown_profile,
        R.string.tool_log to R.string.tool_log_profile,
        R.string.tool_log_link to R.string.tool_log_link_profile,
        R.string.tool_log_title to R.string.tool_log_title_profile,
        R.string.tool_log_body to R.string.tool_log_body_profile,
        R.string.tool_log_unsure to R.string.tool_log_unsure_profile,
        R.string.tool_log_ends to R.string.tool_log_ends_profile,
        R.string.tool_stop_link to R.string.tool_stop_link_profile,
        R.string.tool_stopped to R.string.tool_stopped_profile,
    )

    /** The string [id] as the screens show it: its profile form while [profile] holds, itself otherwise. */
    @StringRes
    fun pick(@StringRes id: Int, profile: Boolean): Int = if (profile) FORMS[id] ?: id else id
}

/** [stringResource] of [id], in its form under ADR 0047's profile while the switch holds ([ProfileWords.pick]). */
@Composable
internal fun profileString(@StringRes id: Int, vararg args: Any): String {
    val profile by Profile.state.collectAsState()
    val picked = ProfileWords.pick(id, profile)
    return if (args.isEmpty()) stringResource(picked) else stringResource(picked, *args)
}

/** Whether ADR 0047's profile holds, as last read in this process, for the screens that draw by it. */
@Composable
internal fun profileOn(): Boolean {
    val profile by Profile.state.collectAsState()
    return profile
}
