package org.visadahyu.datapavan.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import org.visadahyu.datapavan.R
import org.visadahyu.datapavan.audit.AppFacts
import org.visadahyu.datapavan.audit.PushBuild
import org.visadahyu.datapavan.audit.SpecialAccess

/** The card "Push messages and battery" on an app's page, in both editions (DESIGN §13.3, BH7). */
class PushSectionTest {
    private fun app(push: Set<PushBuild> = emptySet(), special: Set<SpecialAccess> = emptySet()) = AppFacts(
        packageName = "com.example.app", label = null, isSystem = false, enabled = true, installer = null, firstInstall = 0, lastUpdate = 0,
        grantedDangerous = emptyList(), sensors = emptySet(), special = special, isVpnApp = false, vpnAuthorised = false, push = push,
    )

    @Test
    fun theCardSaysBothFactsInBothEditions() {
        assertEquals(
            listOf(PushLine(R.string.push_none), PushLine(R.string.push_note), PushLine(R.string.push_own_basic), PushLine(R.string.push_battery_off)),
            pushLines(app(), advanced = false),
        )
        val both = app(setOf(PushBuild.HUAWEI, PushBuild.GOOGLE), setOf(SpecialAccess.OVERLAY, SpecialAccess.BATTERY_EXEMPT))
        assertEquals(
            listOf(
                PushLine(R.string.push_built, listOf(PushBuild.GOOGLE, PushBuild.HUAWEI)), PushLine(R.string.push_note), PushLine(R.string.push_own_advanced),
                PushLine(R.string.push_battery_on),
            ),
            pushLines(both, advanced = true),
        )
        for ((access, words) in listOf(SpecialAccess.BATTERY_EXEMPT to R.string.push_battery_on, SpecialAccess.OVERLAY to R.string.push_battery_off)) {
            assertEquals(words, pushLines(app(special = setOf(access)), advanced = false).last().words)
        }
        assertEquals(PushBuild.entries.size, PushBuild.entries.map(::pushName).toSet().size)
    }
}
