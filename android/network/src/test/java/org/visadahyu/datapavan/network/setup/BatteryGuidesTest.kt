package org.visadahyu.datapavan.network.setup

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The makers' battery guides (data/battery/steps.tsv; W9, part 2): the choice by maker and version, and the refusals. */
class BatteryGuidesTest {
    private val data = File("../../data/battery/steps.tsv").readText()
    private val steps = BatteryGuides.parse(data)

    /** Every row of the file holds to its form: none is left out, so none is silently missing from a guide. */
    @Test
    fun every_row_of_the_data_parses() {
        val rows = data.lines().count { it.isNotBlank() && !it.startsWith("#") }
        assertEquals(rows, steps.size)
        for (step in steps) assertTrue(step.source, step.source.startsWith("https://"))
    }

    /** The guide by Build.MANUFACTURER, in any case, and the Android version; Samsung's names change with One UI. */
    @Test
    fun the_guide_is_chosen_by_maker_and_version() {
        val oneUi3 = BatteryGuides.of(steps, "samsung", 30)
        assertEquals((1..4).toList(), oneUi3.map { it.order })
        // The A40 (One UI 3.1) showed "Never auto sleeping apps"; Samsung's 2024 pages write "Never sleeping apps".
        assertEquals(listOf(listOf("Never auto sleeping apps"), listOf("Never sleeping apps")), oneUi3.single { it.string == "battery_step_add_either" }.labels)
        assertTrue(oneUi3.all { it.checkedOn == "SM-A405FN A405FNXXU4CWC3" })
        assertEquals(listOf("Battery and device care", "Battery", "Background usage limits"), oneUi3.first().labels.single())
        val oneUi7 = BatteryGuides.of(steps, "SAMSUNG", 35)
        assertEquals(listOf("Never auto sleeping apps"), oneUi7.single { it.string == "battery_step_add_either" }.labels.first())
        assertTrue(oneUi7.all { it.confirmOnA56 })
        assertEquals("App power management", BatteryGuides.of(steps, "samsung", 29).first().labels.single().last())
        assertEquals(BatteryGuides.Licence.CC_BY, BatteryGuides.of(steps, "samsung", 29).first().licence)
        // Google's Pixels and the emulators need none; a maker no source covers gets none, never a guessed one.
        assertTrue(BatteryGuides.of(steps, "Google", 35).isEmpty())
        assertTrue(BatteryGuides.of(steps, "OPPO", 33).isEmpty())
        // A maker whose sourced steps start at a later version gets none before it.
        assertTrue(BatteryGuides.of(steps, "Xiaomi", 30).isEmpty())
        assertEquals("No restrictions", BatteryGuides.of(steps, "Xiaomi", 35).last().labels.single().single())
        for (maker in listOf("samsung", "xiaomi", "huawei", "realme", "vivo")) {
            assertTrue(maker, BatteryGuides.of(steps, maker, 31).isNotEmpty())
            assertTrue(maker in BatteryGuides.NAMES)
            assertTrue(maker in BatteryGuides.SITES)
        }
    }

    /**
     * W9 part 2's review K3 and its minors: a range stops where its source stops. OnePlus has no guide, as Oppo has none
     * (no OxygenOS version named, steps of the OnePlus 6 era); Huawei's stops at Android 12, EMUI's last base; vivo's at
     * Android 13, the last Funtouch OS before its pages of 2022; Xiaomi's MIUI rows are MIUI 14's, Android 12 and 13.
     */
    @Test
    fun a_range_stops_where_its_source_stops() {
        for (sdk in 29..37) assertTrue("OnePlus $sdk", BatteryGuides.of(steps, "OnePlus", sdk).isEmpty())
        assertTrue(BatteryGuides.of(steps, "HUAWEI", 32).isNotEmpty())
        assertTrue(BatteryGuides.of(steps, "HUAWEI", 33).isEmpty())
        assertTrue(BatteryGuides.of(steps, "vivo", 33).isNotEmpty())
        assertTrue(BatteryGuides.of(steps, "vivo", 34).isEmpty())
        assertTrue(BatteryGuides.of(steps, "Xiaomi", 30).isEmpty())
        assertTrue(BatteryGuides.of(steps, "Xiaomi", 31).isNotEmpty())
        for (step in steps) assertTrue("${step.maker} ${step.apis}", step.apis.last != Int.MAX_VALUE || step.maker == "samsung" || step.maker == "xiaomi" || step.maker == "realme")
    }

    /** A step without its source or licence, or with a licence its source does not carry, is no step. */
    @Test
    fun a_step_without_a_source_is_refused() {
        val good = "samsung\t30-34\t1\tbattery_step_open\tBattery\thttps://www.samsung.com/x\tmaker\tunchecked"
        assertEquals(1, BatteryGuides.parse(good).size)
        val broken = listOf(
            good.replace("https://www.samsung.com/x", "-"),
            good.replace("https://www.samsung.com/x", "http://www.samsung.com/x"),
            good.replace("\tmaker\t", "\t-\t"),
            // dontkillmyapp.com's licence on a maker's page, and the maker's on dontkillmyapp.com's.
            good.replace("\tmaker\t", "\tCC-BY-4.0\t"),
            good.replace("https://www.samsung.com/x", "https://dontkillmyapp.com/samsung"),
            good.replace("\tunchecked", "\t-"),
            good.replace("battery_step_open", "battery_step_guess"),
            good.replace("\tBattery\t", "\tBattery|More\t"),
            good.replace("\tBattery\t", "\t-\t"),
            good.substringBeforeLast('\t'),
        )
        // A maker's row on another host than the maker's own sites, and dontkillmyapp.com's page of another maker.
        val elsewhere = listOf(
            good.replace("https://www.samsung.com/x", "https://example.com/samsung"),
            good.replace("https://www.samsung.com/x", "https://www.samsung.com.example.net/x"),
            "samsung\t29-29\t1\tbattery_step_open\tBattery\thttps://dontkillmyapp.com/xiaomi\tCC-BY-4.0\tunchecked",
        )
        for (line in broken + elsewhere) assertTrue(line, BatteryGuides.parse(line).isEmpty())
        // A range with a step missing is no guide.
        val gap = good + "\n" + good.replace("\t1\tbattery_step_open", "\t3\tbattery_step_open")
        assertTrue(BatteryGuides.of(BatteryGuides.parse(gap), "samsung", 30).isEmpty())
    }

    /** Every string a step names is one of the network part's, with as many places as the step fills. */
    @Test
    fun every_step_string_exists_with_its_places() {
        val strings = File("src/main/res/values/strings_untranslated.xml").readText()
        for ((name, places) in BatteryGuides.STRINGS) {
            val text = Regex("""<string name="$name">(.*?)</string>""").find(strings)?.groupValues?.get(1)
            assertTrue(name, text != null)
            assertEquals(name, places, Regex("""%\d\${'$'}s""").findAll(text!!).count())
        }
    }
}
