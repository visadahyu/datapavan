package org.visadahyu.datapavan.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.visadahyu.datapavan.audit.AppFacts
import org.visadahyu.datapavan.audit.AccessWatch
import org.visadahyu.datapavan.audit.Plan
import org.visadahyu.datapavan.audit.Screen
import org.visadahyu.datapavan.audit.UnreadOp

/** The op of an access that Android 10 lets no app read, by Android's page of it; null for every other page. */
internal fun opOf(screen: Screen): UnreadOp? = when (screen) {
    Screen.OVERLAY -> UnreadOp.OVERLAY
    Screen.USAGE_ACCESS -> UnreadOp.USAGE_ACCESS
    Screen.INSTALL_UNKNOWN_APPS -> UnreadOp.INSTALL_UNKNOWN_APPS
    Screen.VPN -> UnreadOp.VPN
    else -> null
}

/**
 * Whether Android told of a change to an access of an app while the user was on Android's own page of it, opened from here (ADR 0059,
 * point 8, amended on 2026-12-27). Only for an access that this phone refused to show; and only where something was heard is anything
 * said, since a silence can also mean that this process was ended meanwhile. Nothing of it is kept but in this process's memory, of the
 * app looked at last alone.
 */
internal class AccessPage(
    /** Listens for one access of one package, until what it returns is called. */
    private val watch: (UnreadOp, packageName: String, heard: () -> Unit) -> () -> Unit,
    /** Runs what is given a moment later. */
    private val later: (() -> Unit) -> Unit,
) {
    private var packageName: String? = null

    /**
     * What was heard, each with its app: the one state that [heard] reads, and always, so that a page drawn before the visit is drawn again.
     * While the app stood beside it, in no state, a page asked for the app first, never read what was heard, and said nothing (CI run
     * 52147373519, Android 10).
     */
    private var told by mutableStateOf(emptySet<Pair<String, UnreadOp>>())
    private var end: (() -> Unit)? = null

    /** The user goes to Android's page [screen] for [app]. */
    fun left(app: AppFacts, screen: Screen) {
        stop()
        if (app.packageName != packageName) told = emptySet()
        packageName = app.packageName
        val access = opOf(screen)?.takeIf { screen in Plan.unreadScreens(app) } ?: return
        val name = app.packageName
        told = told - (name to access)
        end = watch(access, name) { if (packageName == name) told = told + (name to access) }
    }

    /** The user is back: what was changed a moment before may still be on its way, and what comes later is of no visit. */
    fun back() {
        val now = end ?: return
        later { if (end === now) stop() }
    }

    fun heard(packageName: String?, screen: Screen): Boolean = told.any { (name, access) -> name == packageName && access == opOf(screen) }

    private fun stop() {
        end?.invoke()
        end = null
    }

    companion object {
        /** How long after the return a change is still told. */
        private const val MOMENT_MS = 2_000L
        private var made: AccessPage? = null

        /** This process's one, so that a screen made again behind Android's page still hears. On the main thread. */
        fun of(context: Context): AccessPage = made ?: context.applicationContext.let { app ->
            val main = Handler(Looper.getMainLooper())
            AccessPage(
                watch = { access, packageName, heard ->
                    val watching = AccessWatch(app) { _, _ -> main.post(heard) }
                    watching.begin(listOf(access), packageName)
                    watching::end
                },
                later = { main.postDelayed(it, MOMENT_MS) },
            ).also { made = it }
        }
    }
}

/** The page's state for a screen that opens Android's pages, told of the return. */
@Composable
internal fun rememberAccessPage(): AccessPage {
    val context = LocalContext.current
    val page = remember { AccessPage.of(context) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) page.back() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return page
}
