package org.visadahyu.datapavan.network.widget

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.visadahyu.datapavan.network.activity.NowRows
import org.visadahyu.datapavan.network.summary.Summary
import org.visadahyu.datapavan.network.tiles.TileModel
import org.visadahyu.datapavan.network.tiles.TileModel.Subtitle

/** The home-screen widget (ADR 0046, decisions 2 (b) and 3; ADR 0047, decision 3): what it shows and when, and that its receiver takes nothing from anybody. */
class WidgetTest {
    private fun source(name: String) = File("src/main/java/org/visadahyu/datapavan/network/$name").readText()
    private fun res(name: String) = File("src/main/res/$name").readText()

    private fun facts(running: Boolean = true, line: Summary.Line? = null, profile: Boolean = false, answered: Boolean = true, offSinceRestart: Boolean = false, locked: Boolean = false) =
        TileModel.Facts(running, locked, profile, answered, offSinceRestart, line, blockingOn = true, pausedUntil = 9, now = 1)

    private val sent = NowRows.Senders(3, 2_100_000)

    /** The state, and the summary's line while the tunnel runs; nothing of tracker blocking. */
    @Test
    fun itShowsTheStateAndTheSummarysCounts() {
        for (line in listOf(Summary.Line.TenMinutes(sent), Summary.Line.WhileOff(130, sent))) assertEquals(WidgetView(Subtitle.On, line), WidgetView.of(facts(line = line)))
        assertEquals("the apps' states are not known", WidgetView(Subtitle.On), WidgetView.of(facts()))
        assertEquals(WidgetView(Subtitle.Off), WidgetView.of(facts(running = false)))
        assertEquals(WidgetView(Subtitle.OffUntilTurnedOn), WidgetView.of(facts(running = false, offSinceRestart = true)))
    }

    /** Under the profile, and before its question is answered, the app's mark alone, whatever runs. */
    @Test
    fun underTheProfileItIsTheMarkAlone() {
        for (running in listOf(false, true)) {
            assertEquals(WidgetView(), WidgetView.of(facts(running, Summary.Line.TenMinutes(sent), profile = true)))
            assertEquals(WidgetView(), WidgetView.of(facts(running, Summary.Line.TenMinutes(sent), answered = false)))
        }
        val follow = source("widget/NowWidget.kt").substringAfter("fun follow(").substringBefore("\n    }\n")
        val at = listOf("if (!offered) draw(context)", "COMPONENT_ENABLED_STATE_DISABLED", "setComponentEnabledSetting(component, wanted, PackageManager.DONT_KILL_APP)", "if (offered) draw(context)").map(follow::indexOf)
        assertTrue("the mark is drawn before the provider goes: $at", at.all { it >= 0 } && at == at.sorted())
        assertTrue("Widget.follow(context)" in source("NetworkProcess.kt").substringAfter("fun apply(").substringBefore("\n    }\n"))
        assertTrue("the switch's screen asks for its removal", "if (on) Text(stringResource(R.string.widget_remove)" in source("ProfileActivity.kt"))
        assertTrue("Datapavan cannot remove it", "Datapavan cannot take it off your home screen" in res("values/strings_untranslated.xml"))
    }

    /** What it reads of the phone: the engine's memory only where a count may show, and never a mark, an app's name or a destination. */
    @Test
    fun itReadsNoMoreThanItMayShow() {
        val widget = source("widget/NowWidget.kt")
        assertTrue("val counts = running && !profile && answered" in widget && "line = if (counts) Snapshot.parse(Engine.nativeActivity())" in widget)
        for (never in listOf("Compared", "Baseline", "NoticeMarks", "SensorWatch", "AppNames", "Label", "BlockingSettings")) assertFalse(never, never in widget)
        // Its words are the tile's and the summary's own.
        assertEquals(listOf("Tiles.subtitle(context, it)", "SummaryNotice.words(context, it)"), Regex("(Tiles\\.subtitle|SummaryNotice\\.words)\\(context, it\\)").findAll(widget).map { it.value }.toList())
    }

    /** Its receiver is exported and reads nothing of what it is sent; and it is there only once the process enabled it. */
    @Test
    fun itsReceiverTakesNothingFromAnybody() {
        val widget = source("widget/NowWidget.kt").substringAfter("class NowWidget : BroadcastReceiver() {")
        assertEquals("the intent is named and never read", 1, Regex("\\bintent\\b").findAll(widget).count())
        val receiver = File("src/main/AndroidManifest.xml").readText().substringAfter("android:name=\".widget.NowWidget\"").substringBefore("</receiver>")
        for (part in listOf("android:enabled=\"false\"", "android:exported=\"true\"", "android:process=\":network\"", "android.appwidget.action.APPWIDGET_UPDATE", "@xml/now_widget")) assertTrue(part, part in receiver)
        assertTrue("\"org.visadahyu.datapavan.network.widget.NowWidget\" to \"\"," in File("../app/build.gradle.kts").readText().substringAfter("val allowedExportedAdvanced").substringBefore("\n)"))
    }

    /** For the home screen alone, never the lock screen, with no period of Android's, which would wake the phone; and before the first drawing it is the mark alone. */
    @Test
    fun itIsForTheHomeScreenAlone() {
        val info = res("xml/now_widget.xml")
        assertTrue(info, "android:widgetCategory=\"home_screen|not_keyguard\"" in info && "android:updatePeriodMillis=\"0\"" in info)
        val layout = res("layout/widget_now.xml")
        for (id in listOf("widget_state", "widget_counts")) assertTrue(id, "android:visibility=\"gone\"" in layout.substringAfter("@+id/$id").substringBefore("/>"))
    }

    /** ADR 0046's table: every five minutes at most, with the screen on, and once as it comes on; and at the tunnel's start and stop. */
    @Test
    fun itIsLookedAtSeldom() {
        assertEquals(300_000L, Widget.EVERY_MS)
        val widget = source("widget/NowWidget.kt")
        assertTrue("if (NetworkProcess.screen.value.on) draw(context)\n                main.postDelayed(this, EVERY_MS)" in widget)
        assertTrue("if (texts == shown && !again) return" in widget)
        val service = source("NetworkVpnService.kt")
        assertEquals(listOf(1, 1), listOf("widget\\.Widget\\.start\\(this\\)", "widget\\.Widget\\.stop\\(this\\)").map { Regex(it).findAll(service).count() })
        assertTrue("if (on) Widget.again(context)" in source("NetworkProcess.kt").substringAfter("private class ScreenWatch"))
    }
}
