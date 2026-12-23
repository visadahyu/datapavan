package org.visadahyu.datapavan.network.activity

import org.junit.Assert.assertEquals
import org.junit.Test
import org.visadahyu.datapavan.audit.Came
import org.visadahyu.datapavan.audit.RanBy

class AppNamesTest {
    /** A UID's apps: the label first in the alphabet names it, every package is listed, the first install counts. */
    @Test
    fun aUidIsNamedByItsPackages() {
        var asked = 0
        val names = AppNames(
            packagesFor = { uid ->
                asked++
                when (uid) {
                    1_000 -> listOf("com.android.settings", "android")
                    10_123 -> listOf("org.example.mail")
                    else -> emptyList()
                }
            },
            labelOf = { mapOf("android" to "Android System", "com.android.settings" to "Settings", "org.example.mail" to "mail").get(it) },
            installedAt = { mapOf("android" to 50L, "com.android.settings" to 10L, "org.example.mail" to 99L).get(it) },
        )
        assertEquals(AppNames.Named(1_000, "Android System", listOf("android", "com.android.settings"), 10L), names.of(1_000))
        assertEquals(AppNames.Named(10_123, "mail", listOf("org.example.mail"), 99L), names.of(10_123))
        // No package holds it: an app since removed, with no label; no UID: what Android named no app for.
        assertEquals(AppNames.Named(10_999, null, emptyList(), null), names.of(10_999))
        assertEquals(AppNames.Named(null, null, emptyList(), null), names.of(null))
        // Read once per UID while the view is open.
        names.of(1_000)
        assertEquals(3, asked)
    }

    /**
     * The label first in the alphabet without regard to case names a shared UID (review c1 of W5's third part,
     * screens, m5); a UID no package holds is Android's own below the first of apps', else an app since
     * removed; flows with no UID are no app Android named (nit 7).
     */
    @Test
    fun aUidIsNamedByItsKind() {
        val names = AppNames(
            packagesFor = { if (it == 10_200) listOf("a.b", "c.d") else emptyList() },
            labelOf = { mapOf("a.b" to "Zeta", "c.d" to "alpha")[it] },
            installedAt = { null },
        )
        assertEquals("alpha", names.of(10_200).label)
        assertEquals(AppNames.Kind.NAMED, names.of(10_200).kind)
        assertEquals(AppNames.Kind.SYSTEM, names.of(0).kind)
        assertEquals(AppNames.Kind.SYSTEM, names.of(9_999).kind)
        assertEquals(AppNames.Kind.REMOVED, names.of(10_000).kind)
        assertEquals(AppNames.Kind.UNNAMED, names.of(null).kind)
    }

    /** A package with no label is listed by its name. */
    @Test
    fun aPackageWithNoLabelIsNamedByItsName() {
        val names = AppNames({ listOf("org.example.quiet") }, { null }, { null })
        assertEquals("org.example.quiet", names.of(5).label)
    }

    private fun software(name: String) = Came(withPhone = false, by = RanBy.PhoneSoftware(name))

    /** How each package came goes with the names, by package, and an installer that is any other app with its own name. */
    @Test
    fun aUidKeepsHowItsPackagesCame() {
        val came = mapOf(
            "a.b" to software("com.example.agent"),
            "c.d" to Came(withPhone = true, by = RanBy.App("com.example.files")),
            "e.f" to Came(withPhone = true, by = RanBy.App("com.example.nameless")),
        )
        val names = AppNames(
            packagesFor = { if (it == 10_300) listOf("g.h", "e.f", "c.d", "a.b") else emptyList() },
            labelOf = { mapOf("com.example.files" to "Files", "com.example.nameless" to " ")[it] },
            installedAt = { null },
            newReader = { came::get },
        )
        assertEquals(
            mapOf(
                "a.b" to software("com.example.agent"),
                "c.d" to Came(withPhone = true, by = RanBy.App("com.example.files", "Files")),
                "e.f" to Came(withPhone = true, by = RanBy.App("com.example.nameless")),
            ),
            names.of(10_300).came,
        )
        assertEquals(emptyMap<String, Came>(), names.of(10_301).came)
        assertEquals(emptyMap<String, Came>(), names.of(null).came)
    }

    /** An app in the work profile: its UID is of another user of Android's, and it is read as any other. */
    @Test
    fun anAppOfTheWorkProfileIsReadByTheSameRule() {
        val withPhone = Came(withPhone = true)
        val names = AppNames(packagesFor = { listOf("a.b") }, labelOf = { "Mail" }, installedAt = { 1L }, newReader = { { withPhone } })
        assertEquals(names.of(10_123).copy(uid = 1_010_123), names.of(1_010_123))
        assertEquals(mapOf("a.b" to withPhone), names.of(1_010_123).came)
    }

    /** A phone whose apps change under the names: what each call answers now, and how often each was made. */
    private class Phone {
        val apps = mutableMapOf(10_300 to listOf("a.b"), 10_301 to listOf("c.d"))
        val updated = mutableMapOf("a.b" to 5L, "c.d" to 5L, "e.f" to 5L)
        var installer: String? = "com.example.agent"
        var labels = 0
        var installs = 0
        var readers = 0
        val names = AppNames(
            packagesFor = { apps[it].orEmpty() },
            labelOf = { labels++; "label of $it" },
            installedAt = { 1L },
            updatedAt = { updated[it] },
            newReader = { readers++; { installs++; installer?.let { Came(withPhone = false, by = RanBy.PhoneSoftware(it)) } } },
        )
    }

    /** What "Now" pays as it comes back, however many apps it has shown: no label and no install of an app that did not change. */
    @Test
    fun appsThatDidNotChangeAreNotReadAgain() {
        val phone = Phone()
        for (uid in 10_400 until 10_500) {
            phone.apps[uid] = listOf("app.$uid")
            phone.updated["app.$uid"] = 5L
            phone.names.of(uid)
        }
        phone.names.of(null)
        assertEquals(100 to 100, phone.labels to phone.installs)
        assertEquals(emptyMap<Int?, AppNames.Named>(), phone.names.renewed((10_400 until 10_500) + listOf(null)))
        assertEquals(100 to 100, phone.labels to phone.installs)
    }

    /** An app updated by another way: its mark goes, or comes, with the update, by a reader that keeps nothing from before. */
    @Test
    fun anUpdatedAppIsReadAgainAlone() {
        val phone = Phone()
        phone.names.of(10_300)
        phone.names.of(10_301)
        phone.installer = null
        phone.updated["a.b"] = 9L
        val renewed = phone.names.renewed(listOf(10_300, 10_301))
        assertEquals(setOf<Int?>(10_300), renewed.keys)
        assertEquals(emptyMap<String, Came>(), renewed.getValue(10_300).came)
        assertEquals(renewed.getValue(10_300), phone.names.of(10_300))
        assertEquals(3 to 2, phone.labels to phone.readers)
        phone.installer = "com.example.other"
        phone.updated["a.b"] = 10L
        assertEquals(software("com.example.other"), phone.names.renewed(listOf(10_300)).getValue(10_300).came["a.b"])
    }

    /** An app removed while its row shows: the row keeps its name, and says no more what holds of a version that is gone. */
    @Test
    fun aRemovedAppKeepsItsNameAndLosesItsMark() {
        val phone = Phone()
        val before = phone.names.of(10_300)
        phone.apps.remove(10_300)
        assertEquals(mapOf<Int?, AppNames.Named>(10_300 to before.copy(came = emptyMap())), phone.names.renewed(listOf(10_300)))
        assertEquals(AppNames.Kind.NAMED, phone.names.of(10_300).kind)
        // The next app to hold the UID is another one.
        phone.apps[10_300] = listOf("e.f")
        assertEquals("label of e.f", phone.names.renewed(listOf(10_300)).getValue(10_300).label)
    }

    /** A UID that no row showed, as of most of the packages Android tells of, is not read. */
    @Test
    fun anAppNotShownIsNotRead() {
        val phone = Phone()
        assertEquals(emptyMap<Int?, AppNames.Named>(), phone.names.renewed(listOf(10_300, -1, null)))
        assertEquals(0, phone.labels)
    }
}
