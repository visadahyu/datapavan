package org.visadahyu.datapavan.network

/**
 * The end of the hold for the network part's sealed settings (W9, part 3b), as a function the JVM tests hold: a run that
 * started while the settings could not be opened handed the engine the empty sections' values, the names' setting and
 * the network's proxy choice among them, which no route's hand-over carries (W9 parts 3 and 3b's review, S2).
 */
internal object SettingsHold {
    /**
     * What the hold's end hands, in order: the names' setting ([handNames], which runs what follows once it ran, the
     * hold ended), then the network's proxy choice ([handProxy]), then, unless N5's hold of an unattended start goes on
     * ([n5Holding]), every app's route ([handRoutes]), so that no app goes its way before the names and the proxy are
     * the user's.
     */
    fun release(handNames: (after: () -> Unit) -> Unit, handProxy: () -> Unit, n5Holding: () -> Boolean, handRoutes: () -> Unit) {
        handNames {
            handProxy()
            if (!n5Holding()) handRoutes()
        }
    }
}
