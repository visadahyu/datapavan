package org.visadahyu.datapavan.network

import org.junit.Assert.assertEquals
import org.junit.Test

/** W9 parts 3 and 3b's review, S2: the hold of the sealed settings ends only once the names and the proxy are the user's. */
class SettingsHoldTest {
    @Test
    fun the_names_and_the_proxy_are_handed_before_any_route() {
        for (n5 in listOf(false, true)) {
            val steps = mutableListOf<String>()
            var pending: (() -> Unit)? = null
            SettingsHold.release(
                handNames = { after ->
                    steps += "names"
                    pending = after
                },
                handProxy = { steps += "proxy" },
                n5Holding = { n5 },
                handRoutes = { steps += "routes" },
            )
            // Nothing more until the names' setting was handed off the main thread.
            assertEquals(listOf("names"), steps)
            pending?.invoke()
            // N5's hold goes on: its own release hands the routes, from stores now open.
            assertEquals(if (n5) listOf("names", "proxy") else listOf("names", "proxy", "routes"), steps)
        }
    }
}
