package org.visadahyu.datapavan.audit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What an install's record tells by the package source and the dates. */
class InstallRecordsTest {
    private val hour = 60 * 60 * 1000L
    private val day = 24 * hour

    /** 2022-01-01, on a phone of Android 11 or later. */
    private val then = 1_640_995_200_000L
    private val play = "com.android.vending"

    private fun app(
        name: String,
        installer: String? = null,
        initiating: String? = null,
        first: Long = then,
        last: Long = first,
        source: Int? = null,
        isSystem: Boolean = false,
    ) = AppFacts(
        packageName = name, label = null, isSystem = isSystem, enabled = true, installer = installer, firstInstall = first, lastUpdate = last,
        grantedDangerous = emptyList(), sensors = emptySet(), special = emptySet(), isVpnApp = false, vpnAuthorised = false,
        initiating = initiating, packageSource = source,
    )

    private fun named(name: String, last: Long) = app(name, play, play, first = then - 900 * day, last = last)

    @Test
    fun `a source with nobody named refutes the installer on record, on any version that keeps one`() {
        for (source in 1..4) assertEquals(Refuted.BY_SOURCE, InstallRecords.refuted(app("a", play, source = source), null))
        // No source, as an older Android left it, or none read before Android 13.
        assertNull(InstallRecords.refuted(app("a", play, source = 0), null))
        assertNull(InstallRecords.refuted(app("a", play, source = null), null))
        // Nothing on record to refute, and an app that is named needs none.
        assertNull(InstallRecords.refuted(app("a", null, source = 2), null))
        assertNull(InstallRecords.refuted(app("a", play, play, source = 2), null))
        assertNull(InstallRecords.refuted(app("a", play, PhoneInstalls.SHELL, source = 1), null))
    }

    @Test
    fun `the dates refute only an install after the phone named the apps of three others`() {
        // Updated from Android 10 at `then`: two old apps from Google Play that nobody is named for, then updates that name it.
        val old = listOf(app("old", play, first = then - 400 * day), app("older", play, first = then - 700 * day, last = then - 30 * day))
        val since = listOf(named("one", then + day), named("two", then + 2 * day), named("three", then + 3 * day))
        val between = app("between", play, first = then + 2 * day + hour)
        val after = app("after", play, first = then + 4 * day)
        val judged = InstallRecords.judged(old + since + between + after).associate { it.packageName to it.refuted }
        assertEquals(mapOf("old" to null, "older" to null, "one" to null, "two" to null, "three" to null, "between" to null, "after" to Refuted.BY_DATES), judged)
        // An app first installed under Android 10 and updated over adb since: the update is what the record is of.
        val updated = app("updated", play, first = then - 400 * day, last = then + 5 * day)
        assertEquals(Refuted.BY_DATES, InstallRecords.judged(since + updated).last().refuted)
        // Two are not enough.
        assertNull(InstallRecords.judged(since.take(2) + after).last().refuted)
        assertNull(InstallRecords.namedSince(old))
    }

    @Test
    fun `a clock that ran before Android 11 was out makes no old app look new`() {
        // Three installs named under a clock at 2019 must not refute what Android 10 installed in 2021.
        val wrong = listOf("a", "b", "c").map { named(it, 1_546_300_800_000L) }
        val old = app("old", play, first = 1_609_459_200_000L)
        assertNull(InstallRecords.namedSince(wrong))
        assertNull(InstallRecords.judged(wrong + old).last().refuted)
        assertEquals(then + 3 * day, InstallRecords.namedSince(wrong + listOf(named("d", then + day), named("e", then + 2 * day), named("f", then + 3 * day))))
    }

    @Test
    fun `only an app that came with the phone's first and was never updated is like its setup's`() {
        val firsts = listOf(app("first", play, play, first = then), app("later", play, play, first = then + 90 * day))
        val image = app("image", isSystem = true, first = 0)
        fun like(app: AppFacts) = InstallRecords.likeSetup(app, firsts + image + app)
        assertTrue(like(app("a", first = then + hour)))
        assertTrue(like(app("a", first = then - hour)))
        assertFalse(like(app("a", first = then + hour + 1)))
        assertFalse(like(app("a", first = then, last = then + 1)))
        assertFalse(like(app("a", play, first = then)))
        assertFalse(like(app("a", initiating = PhoneInstalls.SHELL, first = then)))
        assertFalse(like(app("a", first = then, isSystem = true)))
        // An app whose installer is gone keeps its source (the lab's store-gone rows, 2 on Android 13 and later).
        assertFalse(like(app("a", first = then, source = 2)))
        assertTrue(like(app("a", first = then, source = 0)))
        // The one app of its kind has nothing to be compared with: the image's apps carry their files' dates.
        val alone = app("a", first = then)
        assertFalse(InstallRecords.likeSetup(alone, listOf(alone, image)))
    }
}
