package org.visadahyu.datapavan.network.lock

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The page that asks for the code, on Android 10 and 11, where other apps' windows cannot be hidden: a touch counts only where none
 * lies over it. Android asks for that filter on the way of a touch through its own views; Compose's view takes the touch without
 * asking (androidx.compose.ui 1.12.1, its compiled class), so that a filter set on `LocalView` does nothing. Read in the sources.
 */
class CodePageFilterTest {
    private val sources = File("src/main/java").walk().filter { it.extension == "kt" }.associate { it.name to it.readText() }

    @Test
    fun theCodePageSetsTheFilterOnItsWindowsRootAtEachResume() {
        val page = sources.getValue("LockGate.kt").substringAfter("private fun GateScreens(").substringBefore("Surface(")
        val effect = page.substringAfter("if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {")
        assertTrue(page, effect.trimStart().startsWith("LifecycleResumeEffect(view) {"))
        assertTrue(page, "view.rootView.filterTouchesWhenObscured = true" in effect.substringBefore("onPauseOrDispose"))
        assertTrue(page, "view.rootView.filterTouchesWhenObscured = Profile.on(view.context)" in effect.substringAfter("onPauseOrDispose"))
    }

    @Test
    fun noFilterIsSetOnComposesOwnView() {
        val set = sources.flatMap { (name, text) -> text.lines().filter { "filterTouchesWhenObscured =" in it }.map { name to it.trim() } }
        assertEquals("$set", emptyList<Any>(), set.filter { (_, line) -> "rootView.filterTouches" !in line && "decorView.filterTouches" !in line })
    }
}
