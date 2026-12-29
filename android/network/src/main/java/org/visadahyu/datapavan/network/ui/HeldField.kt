package org.visadahyu.datapavan.network.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/** The page that a field stands on, where its texts change by themselves ([HoldingPage]). */
private class FieldPage(val scroll: ScrollState) {
    /** What scrolls. A place in it changes by what stands above, and never as the user scrolls. */
    var content: LayoutCoordinates? = null
}

private val LocalFieldPage = staticCompositionLocalOf<FieldPage?> { null }

/**
 * A page that scrolls and whose texts change by themselves while the user types in one of its fields, each of which is [heldWhileTyped]. The network
 * screen is one: where names go now, said above the field for the user's own resolver, takes more lines at the first name that an app looks up.
 */
@Composable
internal fun HoldingPage(sections: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    val page = remember(scroll) { FieldPage(scroll) }
    CompositionLocalProvider(LocalFieldPage provides page) {
        Column(
            modifier = Modifier.safeDrawingPadding().verticalScroll(scroll).onPlaced { page.content = it }.padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            content = sections,
        )
    }
}

/**
 * Holds the text field it is given to where it stands on the screen while the user types in it, the keyboard showing: what grows or shrinks above it on
 * its [HoldingPage] scrolls the page by as much, a frame later. Compose scrolls to a field as the page loses room to the keyboard and at each letter,
 * never as what stands above it grows: a text that did so a second after the tap pushed the custom resolver's field under the keyboard, and it stayed
 * there until the next letter (docs/ci-flakes.md, 2026-12-28). On any other page it does nothing.
 */
@Composable
internal fun Modifier.heldWhileTyped(): Modifier {
    val page = LocalFieldPage.current ?: return this
    val held = remember(page) { HeldPlace() }
    val keyboard = WindowInsets.ime
    val density = LocalDensity.current
    return onFocusChanged { held.focused = it.hasFocus }.onGloballyPositioned { field ->
        val content = page.content?.takeIf { it.isAttached } ?: return@onGloballyPositioned
        val by = held.scrollFor(
            now = content.localPositionOf(field, Offset.Zero).y,
            shows = field.boundsInWindow().height > 0f,
            typing = keyboard.getBottom(density) > 0,
            scrolled = page.scroll.value,
            end = page.scroll.maxValue,
        )
        if (by != 0f) page.scroll.dispatchRawDelta(by)
    }
}

/** A field's last place on its page, and how far the page is to scroll for the field to stay where the user sees it. */
internal class HeldPlace {
    var focused = false
    private var place: Float? = null
    private var shown = false
    private var scrolledTo = 0

    /**
     * What the page is to scroll by now that the field stands [now] px down its page, where [shows] says whether any of it is on the screen, [typing]
     * whether the keyboard is, [scrolled] how far the page is scrolled and [end] how far it can be. Nothing for a field that is not typed in, nor for one
     * that the user had scrolled off the screen: what they look at then is not moved. A page that became too short for its scroll was scrolled back by
     * Compose already, which is left out.
     */
    fun scrollFor(now: Float, shows: Boolean, typing: Boolean, scrolled: Int, end: Int): Float {
        val moved = now - (place ?: now)
        val takenBack = (scrolledTo - end).coerceAtLeast(0)
        val by = if (focused && typing && shown && moved != 0f) moved + takenBack else 0f
        place = now
        scrolledTo = scrolled
        // Held, it is back in view once the page has scrolled, wherever the change had put it.
        shown = shows || by != 0f
        return by
    }
}
