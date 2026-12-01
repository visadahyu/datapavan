package org.visadahyu.datapavan.safety

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** ADR 0040 decision 1's notice of a recording, across the process's screens (the fix round's review, O m4). */
class ScreenWatchTest {
    @Test
    fun `a recording begun while no screen was shown is told on return`() {
        ScreenWatch.screenStarted()
        assertTrue("the first recording is told", ScreenWatch.recordingNoticed(true))
        assertFalse("and once", ScreenWatch.recordingNoticed(true))
        // Another screen of the process starts before the first stops: the same recording, not told again.
        ScreenWatch.screenStarted()
        ScreenWatch.screenStopped()
        assertFalse(ScreenWatch.recordingNoticed(true))
        // The process's last screen stops while the recording runs; another recording may begin meanwhile.
        ScreenWatch.screenStopped()
        assertFalse(ScreenWatch.recording.value)
        ScreenWatch.screenStarted()
        assertTrue("told again on return", ScreenWatch.recordingNoticed(true))
        ScreenWatch.screenStopped()
    }
}
