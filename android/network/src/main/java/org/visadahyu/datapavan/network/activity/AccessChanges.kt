package org.visadahyu.datapavan.network.activity

import android.content.Intent
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.visadahyu.datapavan.audit.UnreadOp

/**
 * When Android last told of a change to an access that it lets no app read, on Android 10 alone, while the network part ran (ADR 0059,
 * amended on 2026-12-27). Of each app and access the newest time, in this process's memory and nowhere else. What it became is not
 * told, so none of it says that an app was allowed anything.
 */
internal class AccessChanges {
    data class Change(val packageName: String, val access: UnreadOp, val at: Long)

    private val flow = MutableStateFlow<List<Change>>(emptyList())

    /** One for each app and access, the newest last. */
    val all: StateFlow<List<Change>> = flow.asStateFlow()

    fun heard(access: UnreadOp, packageName: String, at: Long) =
        flow.update { before -> before.filterNot { it.packageName == packageName && it.access == access } + Change(packageName, access, at) }

    /** The app is gone, or, for one [access], the user was on Android's own page and has seen what it is. */
    fun forget(packageName: String, access: UnreadOp? = null) =
        flow.update { before -> before.filterNot { it.packageName == packageName && (access == null || it.access == access) } }

    fun clear() {
        flow.value = emptyList()
    }

    companion object {
        /** The network part's process's own. */
        val current = AccessChanges()

        /** Later versions let an app read these, so nothing needs to be heard of them there. */
        fun toldAt(sdk: Int): Boolean = sdk == Build.VERSION_CODES.Q

        /** What is said of an app of [packages], the newest first. */
        fun of(all: List<Change>, packages: Collection<String>): List<Change> = all.filter { it.packageName in packages }.asReversed()

        /** Whether [action] says that an app is gone, and not that another version takes its place, which keeps its access. */
        fun gone(action: String?, replacing: Boolean): Boolean = action == Intent.ACTION_PACKAGE_REMOVED && !replacing
    }
}
