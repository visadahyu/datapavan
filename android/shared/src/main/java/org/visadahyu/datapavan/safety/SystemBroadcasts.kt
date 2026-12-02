package org.visadahyu.datapavan.safety

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Proxy
import android.os.Build

/**
 * The one way the editions register a receiver at run time (ADR 0049, decision 3, as the maintainer decided on
 * 2026-11-30): for protected system broadcasts only, which no app can send, and without AndroidX's
 * `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`, which the editions no longer define. A permission the app defines is one
 * its old signing key would have to keep through a key rotation (the rehearsal of 2026-11-30: Android refuses the
 * update otherwise), so with none, a rotation takes from a key that leaked every capability but installed data, on
 * each phone that installs the rotated release. From Android 13 the
 * receiver is registered not exported, or exported where the system's sender is another process (SystemUI's
 * USER_PRESENT); below 13, with no permission, which is safe only because every action here is protected.
 * `scripts/check-receivers.py` (part of `scripts/check.sh`) holds [PROTECTED] to AOSP's list and keeps every other
 * registration and action out of the sources.
 */
object SystemBroadcasts {
    /**
     * The actions a receiver may take, each a `protected-broadcast` in AOSP's `frameworks/base/core/res/AndroidManifest.xml`
     * (read on 2026-11-30; `scripts/testdata/aosp-protected-broadcasts.txt`).
     */
    val PROTECTED: Set<String> = setOf(
        Intent.ACTION_SCREEN_ON, // android.intent.action.SCREEN_ON
        Intent.ACTION_SCREEN_OFF, // android.intent.action.SCREEN_OFF
        Intent.ACTION_USER_PRESENT, // android.intent.action.USER_PRESENT
        Intent.ACTION_TIME_CHANGED, // android.intent.action.TIME_SET
        Intent.ACTION_PACKAGE_ADDED, // android.intent.action.PACKAGE_ADDED
        Intent.ACTION_PACKAGE_REMOVED, // android.intent.action.PACKAGE_REMOVED
        Intent.ACTION_PACKAGE_REPLACED, // android.intent.action.PACKAGE_REPLACED
        Proxy.PROXY_CHANGE_ACTION, // android.intent.action.PROXY_CHANGE
    )

    /** The actions of [actions] that are not in [PROTECTED]: none may be registered. */
    fun unprotected(actions: Collection<String>): List<String> = actions.filter { it !in PROTECTED }

    /**
     * Registers [receiver] for [filter], whose actions must all be in [PROTECTED]. [exported] only where the system
     * sends from another process than its own, as SystemUI sends USER_PRESENT.
     *
     * Lint cannot see the filter's actions here, and below Android 13 no flag exists: the receiver takes only
     * protected system broadcasts, which the `require` below and `scripts/check-receivers.py` hold to [PROTECTED].
     */
    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    fun register(context: Context, receiver: BroadcastReceiver, filter: IntentFilter, exported: Boolean = false) {
        val actions = (0 until filter.countActions()).map { filter.getAction(it) }
        require(actions.isNotEmpty() && unprotected(actions).isEmpty()) {
            "only protected system broadcasts may reach a receiver registered at run time: ${unprotected(actions)}"
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, if (exported) Context.RECEIVER_EXPORTED else Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
    }
}
